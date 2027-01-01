import asyncio
import json
import unittest
from uuid import uuid4

from backend.admin_policy import ConfigStaging, TOOLS
from backend.gateway import Candidate, Gateway, Part, Principal, Rejected, Task
from backend.staging_http import StagingHTTP
from backend.staging_sessions import StagingSessions


class HttpBoundaryTests(unittest.IsolatedAsyncioTestCase):
    async def asyncSetUp(self):
        self.now = 1000
        self.sessions = StagingSessions()
        self.a = self.issue("alice", "a", "farmer")
        self.b = self.issue("bob", "a", "farmer")
        self.c = self.issue("alice", "b", "farmer")
        self.owner = self.issue("owner", "a", "owner")
        self.editor = self.issue("editor", "a", "editor")
        self.reviewer = self.issue("reviewer", "a", "reviewer")
        self.other_owner = self.issue("owner", "b", "owner")
        async def provider(model, request):
            yield Part("text", "fixture answer")
        async def owns(principal, ref):
            return (principal.tenant, principal.user, ref) == ("a", "alice", "private-ref")
        self.gateway = Gateway((Candidate("fixture/model", frozenset(Task)),), provider, media_owns=owns)
        self.app = StagingHTTP(self.gateway, self.sessions, {"a": ConfigStaging("a"), "b": ConfigStaging("b")}, clock=lambda: self.now)

    def issue(self, user, tenant, role, **kwargs):
        return self.sessions.issue_after_verification(subject=user, tenant=tenant, role=role,
            audience="farmer" if role == "farmer" else "admin", now=self.now,
            mfa_at=None if role == "farmer" else self.now, **kwargs)

    async def request(self, path, method="GET", token=None, body=None, *, headers=None,
                      peer="127.0.0.1", csrf=True, raw=None, on_receive=None):
        pairs = [(b"host", b"127.0.0.1:8765")]
        if token:
            if path.startswith("/admin/"):
                pairs.append((b"cookie", f"ram_admin={token}".encode()))
                if method == "POST" and csrf:
                    # Read through the public session endpoint, as the browser does.
                    _, result, _ = await self.request("/admin/v1/session", token=token)
                    pairs.extend([(b"origin", b"http://127.0.0.1:8765"),
                                  (b"x-csrf-token", result.get("csrf", "").encode())])
            else:
                pairs.append((b"authorization", f"Bearer {token}".encode()))
        if method == "POST":
            pairs.append((b"content-type", b"application/json"))
        pairs.extend(headers or [])
        path, _, query = path.partition("?")
        scope = {"type": "http", "method": method, "path": path, "query_string": query.encode(),
                 "headers": pairs, "client": (peer, 1)}
        async def receive():
            if on_receive: on_receive()
            return {"type": "http.request", "body": raw if raw is not None else json.dumps(body).encode()}
        messages = []
        async def send(event): messages.append(event)
        await self.app(scope, receive, send)
        response = messages[1]["body"]
        try: value = json.loads(response)
        except (ValueError, UnicodeError): value = response
        return messages[0]["status"], value, dict(messages[0]["headers"])

    def config(self):
        return {"schemaVersion": 1, "minClientVersion": 57, "expiresAt": self.now + 600,
                "toolOrder": list(TOOLS), "banner": {"hi": "नमस्ते", "en": "Hello"}, "icon": "leaf"}

    def advice(self, **overrides):
        return dict(requestId=str(uuid4()), task="chat", locale="hi", question="private question", **overrides)

    async def test_no_session_or_client_supplied_role_can_authenticate(self):
        status, _, _ = await self.request("/admin/v1/session", headers=[(b"x-role", b"owner"), (b"x-tenant", b"a")])
        self.assertEqual(status, 401)
        p = self.advice(role="owner", tenant="a")
        self.assertEqual((await self.request("/v1/advice", "POST", self.a, p))[0], 400)
        self.assertEqual((await self.request("/admin/v1/session", token=self.a))[0], 401)
        self.assertEqual((await self.request("/v1/config", token=self.owner))[0], 401)

    async def test_farmer_b_cannot_read_cancel_or_export_farmer_a(self):
        p = self.advice()
        self.assertEqual((await self.request("/v1/advice", "POST", self.a, p))[0], 202)
        await self.gateway.wait_idle_for_test(Principal("a", "alice", "farmer"), p["requestId"])
        path = "/v1/advice/" + p["requestId"]
        self.assertEqual((await self.request(path, token=self.a))[1]["answer"], "fixture answer")
        for token in (self.b, self.c):
            self.assertEqual((await self.request(path, token=token))[:2], (404, {"error": "NOT_FOUND"}))
            self.assertEqual((await self.request(path + "/cancel", "POST", token, {}))[0], 404)
        for path in ("/v1/files/private-ref", "/v1/notifications/1", "/v1/export", "/admin/v1/chats"):
            self.assertEqual((await self.request(path, token=self.b if path.startswith("/v1") else self.owner))[0], 404)

    async def test_media_ownership_is_checked_on_server(self):
        p = self.advice()
        p.update(task="vision", approvedContext={"mediaRef": "private-ref"})
        self.assertEqual((await self.request("/v1/advice", "POST", self.b, p))[0], 404)
        self.assertEqual((await self.request("/v1/advice", "POST", self.c, p))[0], 404)
        self.assertEqual((await self.request("/v1/advice", "POST", self.a, p))[0], 202)
        await self.gateway.wait_idle_for_test(Principal("a", "alice", "farmer"), p["requestId"])

    async def test_owner_diagnostics_separate_tenants_and_no_private_content(self):
        p = self.advice()
        await self.request("/v1/advice", "POST", self.a, p)
        await self.gateway.wait_idle_for_test(Principal("a", "alice", "farmer"), p["requestId"])
        _, body, _ = await self.request("/admin/v1/ai/attempts", token=self.owner)
        self.assertEqual(len(body["attempts"]), 1)
        self.assertNotIn(p["question"], json.dumps(body))
        self.assertNotIn("alice", json.dumps(body))
        self.assertEqual((await self.request("/admin/v1/ai/attempts", token=self.other_owner))[1], {"attempts": []})
        self.assertEqual((await self.request("/admin/v1/ai/attempts", token=self.editor))[0], 403)

    async def test_model_observations_are_tenant_aggregates_not_live_health(self):
        p = self.advice()
        await self.request("/v1/advice", "POST", self.a, p)
        await self.gateway.wait_idle_for_test(Principal("a", "alice", "farmer"), p["requestId"])
        _, body, _ = await self.request("/admin/v1/ai/observations", token=self.owner)
        self.assertFalse(body["liveAvailabilityVerified"])
        self.assertEqual(body["models"][0]["successes"], 1)
        self.assertNotIn(p["requestId"], json.dumps(body))
        self.assertEqual((await self.request("/admin/v1/ai/observations", token=self.other_owner))[1]["models"], [])

    async def test_expired_revoked_and_stale_mfa_sessions_deny(self):
        short = self.issue("short", "a", "owner", lifetime=1)
        self.now += 1
        self.assertEqual((await self.request("/admin/v1/session", token=short))[0], 401)
        self.sessions.revoke(self.owner)
        self.assertEqual((await self.request("/admin/v1/session", token=self.owner))[0], 401)
        long = self.issue("long", "a", "owner", lifetime=3600)
        self.now += 900
        self.assertEqual((await self.request("/admin/v1/session", token=long))[0], 403)

    async def test_revocation_expiry_and_mfa_change_during_body_deny_mutation(self):
        path = "/admin/v1/config/drafts"
        payload = {"baseRevision": 0, "configuration": self.config()}
        status, _, _ = await self.request(path, "POST", self.owner, payload,
            on_receive=lambda: self.sessions.revoke(self.owner))
        self.assertEqual(status, 401)
        status, _, _ = await self.request(path, "POST", self.editor, payload,
            on_receive=lambda: setattr(self, "now", 1901))
        self.assertEqual(status, 401)
        long = self.issue("fresh", "a", "owner", lifetime=3600)
        status, _, _ = await self.request(path, "POST", long, payload,
            on_receive=lambda: setattr(self, "now", 2802))
        self.assertEqual(status, 403)
        # None of the three requests made even a draft/audit event.
        self.assertEqual(self.app.configurations["a"]._next_draft, 1)

    async def test_config_store_tenant_mismatch_is_rejected_at_startup(self):
        with self.assertRaises(ValueError):
            StagingHTTP(self.gateway, self.sessions, {"a": ConfigStaging("b")})

    async def test_mutations_require_origin_and_csrf(self):
        p = {"baseRevision": 0, "configuration": self.config()}
        path = "/admin/v1/config/drafts"
        self.assertEqual((await self.request(path, "POST", self.owner, p, csrf=False))[0], 403)
        self.assertEqual((await self.request(path, "POST", self.owner, p, csrf=False,
            headers=[(b"origin", b"http://evil.example"), (b"x-csrf-token", b"bad")]))[0], 403)
        self.assertEqual((await self.request(path, "POST", self.owner, p, csrf=False,
            headers=[(b"origin", b"http://127.0.0.1:8765"), (b"x-csrf-token", b"bad")]))[0], 403)
        self.assertEqual((await self.request(path, "POST", self.owner, p))[0], 201)

    async def publish(self, base=0):
        status, value, _ = await self.request("/admin/v1/config/drafts", "POST", self.editor,
                                          {"baseRevision": base, "configuration": self.config()})
        self.assertEqual(status, 201)
        ident = value["draftId"]
        path = f"/admin/v1/config/drafts/{ident}"
        self.assertEqual((await self.request(path + "/publish", "POST", self.owner, {}))[0], 409)
        self.assertEqual((await self.request(path + "/approve", "POST", self.owner, {}))[0], 403)
        self.assertEqual((await self.request(path + "/preview", token=self.other_owner))[0], 409)
        self.assertEqual((await self.request(path + "/preview", token=self.reviewer))[0], 200)
        self.assertEqual((await self.request(path + "/approve", "POST", self.reviewer, {}))[0], 200)
        return await self.request(path + "/publish", "POST", self.owner, {})

    async def test_full_config_workflow_etag_and_rollback(self):
        self.assertEqual((await self.publish())[:2], (200, {"configVersion": 1}))
        status, config, headers = await self.request("/v1/config", token=self.a)
        self.assertEqual(status, 200)
        self.assertEqual(config["banner"], "नमस्ते")
        self.assertNotIn("reviewer", json.dumps(config))
        self.assertEqual((await self.request("/v1/config", token=self.a,
            headers=[(b"if-none-match", headers[b"etag"])]))[:2], (304, b""))
        self.assertEqual((await self.request("/v1/config", token=self.c))[1], {"configuration": None, "useLocal": True})
        await self.publish(1)
        status, body, _ = await self.request("/admin/v1/config/rollback", "POST", self.owner,
            {"revision": 1, "expectedCurrent": 2, "expiresAt": self.now + 700})
        self.assertEqual((status, body), (200, {"configVersion": 3}))
        self.assertEqual(len((await self.request("/admin/v1/config/audit", token=self.owner))[1]["events"]), 7)

    async def test_logout_revokes_and_cookie_is_http_only(self):
        status, _, headers = await self.request("/admin/v1/logout", "POST", self.owner, {})
        self.assertEqual(status, 200)
        self.assertIn(b"HttpOnly", headers[b"set-cookie"])
        self.assertEqual((await self.request("/admin/v1/session", token=self.owner))[0], 401)

    async def test_payload_bounds_ambiguous_json_and_query_rejected(self):
        for raw in (b'{"requestId":"a","requestId":"b"}', b'{"x":NaN}', b'[]'):
            self.assertEqual((await self.request("/v1/advice", "POST", self.a, raw=raw))[0], 400)
        self.assertEqual((await self.request("/v1/advice", "POST", self.a, raw=b"x" * 32769))[0], 413)
        self.assertEqual((await self.request("/v1/config?tenant=b", token=self.a))[0], 400)
        self.assertEqual((await self.request("/v1/config?locale=hi&locale=en", token=self.a))[0], 400)
        self.assertEqual((await self.request("/v1/config", token=self.a, headers=[(b"authorization", b"Bearer fake")]))[0], 400)

    async def test_no_external_host_or_peer_or_cross_site_access(self):
        self.assertEqual((await self.request("/admin/", peer="192.0.2.1"))[0], 403)
        self.assertEqual((await self.request("/admin/", headers=[(b"sec-fetch-site", b"cross-site")]))[0], 403)
        with self.assertRaises(ValueError):
            StagingHTTP(self.gateway, self.sessions, {}, origin="https://public.example")

    async def test_static_dashboard_no_inline_code_and_no_secrets(self):
        status, body, headers = await self.request("/admin/")
        self.assertEqual(status, 200)
        self.assertIn(b"LOCAL STAGING ONLY", body)
        self.assertNotIn(b"unsafe-inline", headers[b"content-security-policy"])
        self.assertIn(b"no-store", headers[b"cache-control"])
        for path in ("/admin/app.js", "/admin/style.css"):
            self.assertEqual((await self.request(path))[0], 200)
        self.assertEqual((await self.request("/admin/../backend/gateway.py"))[0], 404)


class SessionTests(unittest.TestCase):
    def test_mfa_role_audience_expiry_validation(self):
        sessions = StagingSessions()
        common = dict(subject="owner", tenant="a", role="owner", audience="admin", now=1000)
        for changed in ({}, {"mfa_at": 1001}, {"mfa_at": 0}, {"mfa_at": True},
                        {"mfa_at": 1000, "role": "root"}, {"mfa_at": 1000, "audience": "farmer"}):
            with self.assertRaises(ValueError): sessions.issue_after_verification(**dict(common, **changed))

    def test_revalidation_checks_revocation_without_consuming_quota(self):
        sessions = StagingSessions(requests_per_minute=1)
        token = sessions.issue_after_verification(subject="a", tenant="a", role="farmer", audience="farmer", now=1000)
        sessions.resolve(token, "farmer", 1000)
        sessions.revalidate(token, "farmer", 1000)
        with self.assertRaises(Rejected): sessions.resolve(token, "farmer", 1000)
        sessions.revoke(token)
        with self.assertRaises(Rejected): sessions.revalidate(token, "farmer", 1000)

    def test_capacity_rate_limit_and_revocation(self):
        sessions = StagingSessions(capacity=1, requests_per_minute=1)
        args = dict(subject="a", tenant="a", role="farmer", audience="farmer", now=1000)
        token = sessions.issue_after_verification(**args)
        with self.assertRaises(Rejected): sessions.issue_after_verification(**args)
        sessions.resolve(token, "farmer", 1000)
        with self.assertRaises(Rejected): sessions.resolve(token, "farmer", 1001)
        sessions.resolve(token, "farmer", 1060)
        sessions.revoke(token)
        with self.assertRaises(Rejected): sessions.resolve(token, "farmer", 1060)
        self.assertNotEqual(sessions.issue_after_verification(**args), token)


if __name__ == "__main__": unittest.main()

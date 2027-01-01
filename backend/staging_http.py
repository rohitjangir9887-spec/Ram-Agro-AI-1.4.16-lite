"""Isolated local ASGI boundary; no listening socket, login or live provider.

Never mount on the phone's web server. The default loopback gate cannot be
turned off: production requires a separate reviewed deployment adapter.
"""
import asyncio
from dataclasses import asdict
from http.cookies import SimpleCookie, CookieError
import ipaddress
import json
from pathlib import Path
import re
import time
from urllib.parse import parse_qs, urlsplit

from backend.admin_policy import Actor, ConfigStaging, Conflict, Denied, Role
from backend.gateway import Principal, Rejected


class StagingHTTP:
    def __init__(self, gateway, sessions, configurations, *, origin="http://127.0.0.1:8765",
                 clock=lambda: int(time.time())):
        parsed = urlsplit(origin)
        if (parsed.scheme not in ("http", "https") or parsed.hostname not in ("127.0.0.1", "localhost", "::1")
                or parsed.username or parsed.password or parsed.path or parsed.query or parsed.fragment):
            raise ValueError("explicit loopback origin required")
        self.gateway, self.sessions = gateway, sessions
        self.configurations = dict(configurations)
        if any(type(tenant) is not str or not isinstance(stage, ConfigStaging) or stage.tenant != tenant
               for tenant, stage in self.configurations.items()):
            raise ValueError("configuration store tenant mismatch")
        self.origin, self.clock = origin, clock
        self._host = parsed.netloc
        self._assets = Path(__file__).resolve().parent.parent / "admin-web"

    async def __call__(self, scope, receive, send):
        if scope["type"] != "http":
            raise ValueError("HTTP only")
        try:
            status, body, extra = await self._request(scope, receive)
        except Rejected as error:
            status, body, extra = error.status, {"error": error.code}, []
        except Denied:
            status, body, extra = 403, {"error": "FORBIDDEN"}, []
        except Conflict:
            status, body, extra = 409, {"error": "CONFIG_CONFLICT"}, []
        except (ValueError, TypeError, KeyError, UnicodeError, CookieError):
            status, body, extra = 400, {"error": "INVALID_REQUEST"}, []
        except Exception:
            # Do not disclose cookies, prompts, identity-provider errors or tracebacks.
            status, body, extra = 503, {"error": "UNAVAILABLE"}, []
        raw = body if isinstance(body, bytes) else json.dumps(body, ensure_ascii=False).encode()
        headers = [(b"content-type", b"application/json; charset=utf-8"),
                   (b"cache-control", b"no-store"), (b"x-content-type-options", b"nosniff"),
                   (b"referrer-policy", b"no-referrer"), (b"x-frame-options", b"DENY"),
                   (b"content-security-policy", b"default-src 'none'; script-src 'self'; style-src 'self'; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'self'")]
        for key, value in extra:
            headers = [(k, v) for k, v in headers if k != key]
            headers.append((key, value))
        await send({"type": "http.response.start", "status": status, "headers": headers})
        await send({"type": "http.response.body", "body": raw})

    async def _request(self, scope, receive):
        peer = scope.get("client")
        if not peer or not ipaddress.ip_address(peer[0]).is_loopback:
            raise Rejected(403, "LOCAL_ONLY")
        pairs = scope.get("headers", [])
        headers = {}
        for key, value in pairs:
            name = key.decode("ascii").lower()
            if name in headers:  # Reject ambiguous duplicate auth, host, length and cookie headers.
                raise Rejected(400, "INVALID_REQUEST")
            headers[name] = value.decode("latin1")
        if headers.get("host") != self._host:
            raise Rejected(403, "FORBIDDEN")
        if headers.get("sec-fetch-site") == "cross-site":
            raise Rejected(403, "FORBIDDEN")
        path, method, now = scope["path"], scope["method"], self.clock()
        if method not in ("GET", "POST"):
            raise Rejected(405, "METHOD_NOT_ALLOWED")
        if method == "GET" and path in ("/admin/", "/admin/app.js", "/admin/style.css"):
            name, mime = {"/admin/": ("index.html", "text/html"),
                          "/admin/app.js": ("app.js", "text/javascript"),
                          "/admin/style.css": ("style.css", "text/css")}[path]
            return 200, (self._assets / name).read_bytes(), [(b"content-type", (mime + "; charset=utf-8").encode())]
        admin = path.startswith("/admin/v1/")
        if not admin and not path.startswith("/v1/"):
            raise Rejected(404, "NOT_FOUND")
        if admin:
            if "authorization" in headers:
                raise Rejected(401, "UNAUTHENTICATED")
            cookies = SimpleCookie()
            cookies.load(headers.get("cookie", ""))
            token = cookies["ram_admin"].value if "ram_admin" in cookies else ""
        else:
            authorization = headers.get("authorization", "")
            if not authorization.startswith("Bearer "):
                raise Rejected(401, "UNAUTHENTICATED")
            token = authorization[7:]
        session = self.sessions.resolve(token, "admin" if admin else "farmer", now)
        if method == "POST" and admin:
            if headers.get("origin") != self.origin:
                raise Rejected(403, "FORBIDDEN")
            self.sessions.require_csrf(session, headers.get("x-csrf-token"))
        body = await self._body(headers, receive) if method == "POST" else None
        # Reading a body yields: expiry, revocation or MFA freshness can change.
        # Authorize again immediately before dispatch without double charging quota.
        now = self.clock()
        session = self.sessions.revalidate(token, "admin" if admin else "farmer", now)
        if method == "POST" and admin:
            self.sessions.require_csrf(session, headers.get("x-csrf-token"))
        principal = Principal(session.tenant, session.subject, session.role)
        query = parse_qs(scope.get("query_string", b"").decode("ascii"), strict_parsing=True)
        if set(query) - {"locale"} or any(len(v) != 1 for v in query.values()):
            raise Rejected(400, "INVALID_REQUEST")
        locale = query.get("locale", ["hi"])[0]
        if locale not in ("hi", "en"):
            raise Rejected(400, "INVALID_REQUEST")
        if method == "POST" and path == "/v1/advice":
            return 202, await self.gateway.submit(principal, body), []
        match = re.fullmatch(r"/v1/advice/([0-9a-f-]{36})(/cancel)?", path)
        if match and ((method == "GET" and not match[2]) or (method == "POST" and match[2])):
            if match[2]:
                self._fields(body, set())
            value = await (self.gateway.cancel(principal, match[1]) if match[2]
                           else self.gateway.get(principal, match[1]))
            return 200, value, []
        if method == "GET" and path == "/admin/v1/session":
            return 200, {"role": session.role, "csrf": session.csrf, "expiresAt": session.expires_at,
                         "mode": "local-in-memory", "liveAvailabilityVerified": False}, []
        if method == "POST" and path == "/admin/v1/logout":
            self._fields(body, set())
            self.sessions.revoke(token)
            return 200, {"signedOut": True}, [(b"set-cookie", b"ram_admin=; Path=/admin; Max-Age=0; HttpOnly; SameSite=Strict; Secure")]
        if method == "GET" and path == "/admin/v1/ai/attempts":
            return 200, {"attempts": await self.gateway.admin_attempts(principal)}, []
        if method == "GET" and path == "/admin/v1/ai/observations":
            return 200, await self.gateway.admin_observations(principal), []
        stage = self.configurations.get(session.tenant)
        if stage is None:
            raise Rejected(404, "NOT_FOUND")
        if method == "GET" and path == "/v1/config":
            result = stage.farmer_config(locale, now)
            if result is None:
                return 200, {"configuration": None, "useLocal": True}, []
            value, etag = result
            if headers.get("if-none-match") == etag:
                return 304, b"", [(b"etag", etag.encode())]
            return 200, value, [(b"etag", etag.encode())]
        if not admin:
            raise Rejected(404, "NOT_FOUND")
        actor = Actor(session.subject, session.tenant, Role(session.role), True, session.expires_at)
        if method == "GET" and path == "/admin/v1/config/audit":
            return 200, {"events": [asdict(event) for event in stage.audit(actor, now)]}, []
        if method == "POST" and path == "/admin/v1/config/drafts":
            self._fields(body, {"configuration", "baseRevision"})
            draft = stage.draft(actor, body["configuration"], body["baseRevision"], now)
            return 201, {"draftId": draft.id, "baseRevision": draft.base_revision}, []
        match = re.fullmatch(r"/admin/v1/config/drafts/([1-9][0-9]{0,8})/(preview|approve|publish)", path)
        if match:
            ident, action = int(match[1]), match[2]
            if method == "GET" and action == "preview":
                return 200, stage.preview(actor, ident, locale, now), []
            if method == "POST" and action in ("approve", "publish"):
                self._fields(body, set())
                if action == "approve":
                    stage.approve(actor, ident, now)
                    return 200, {"draftId": ident, "approved": True}, []
                return 200, {"configVersion": stage.publish(actor, ident, now)}, []
        if method == "POST" and path == "/admin/v1/config/rollback":
            self._fields(body, {"revision", "expectedCurrent", "expiresAt"})
            revision = stage.rollback(actor, body["revision"], body["expectedCurrent"], body["expiresAt"], now)
            return 200, {"configVersion": revision}, []
        raise Rejected(404, "NOT_FOUND")

    @staticmethod
    def _fields(body, expected):
        if type(body) is not dict or set(body) != expected:
            raise Rejected(400, "INVALID_REQUEST")

    @staticmethod
    async def _body(headers, receive):
        if headers.get("content-type", "").split(";")[0].strip() != "application/json":
            raise Rejected(415, "JSON_REQUIRED")
        if headers.get("content-encoding", "identity") != "identity":
            raise Rejected(415, "JSON_REQUIRED")
        raw = bytearray()
        async def read():
            while True:
                event = await receive()
                if event["type"] != "http.request":
                    raise Rejected(400, "INVALID_REQUEST")
                raw.extend(event.get("body", b""))
                if len(raw) > 32768:
                    raise Rejected(413, "REQUEST_TOO_LARGE")
                if not event.get("more_body", False):
                    break
        try:
            await asyncio.wait_for(read(), 5)
        except asyncio.TimeoutError:
            raise Rejected(408, "REQUEST_TIMEOUT") from None
        def unique(pairs):
            value = {}
            for key, item in pairs:
                if key in value:
                    raise ValueError("duplicate JSON key")
                value[key] = item
            return value
        def invalid_constant(_):
            raise ValueError("non-finite JSON")
        value = json.loads(raw, object_pairs_hook=unique, parse_constant=invalid_constant)
        if type(value) is not dict:
            raise Rejected(400, "INVALID_REQUEST")
        return value

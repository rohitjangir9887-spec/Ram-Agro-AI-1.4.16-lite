import asyncio
import json
import unittest
from uuid import uuid4

from backend.gateway import (Advice, Candidate, Failure, Gateway, Part, Principal,
                             ProviderError, Rejected, Task)

A = Principal("tenant-a", "farmer-a", "farmer")
B = Principal("tenant-a", "farmer-b", "farmer")
C = Principal("tenant-b", "farmer-c", "farmer")
OWNER = Principal("tenant-a", "owner-a", "owner")
OTHER_OWNER = Principal("tenant-b", "owner-b", "owner")
TEXT = Candidate("fixture/text", frozenset({Task.CHAT}))
VISION = Candidate("fixture/vision", frozenset({Task.VISION, Task.OCR}))
BACKUP = Candidate("fixture/backup", frozenset(Task))
SECRET = "fixture-private-raw-error-NEVER-SHOW"


def payload(*, task="chat", locale="hi", ref=None):
    p = {"requestId": str(uuid4()), "task": task,
         "locale": locale, "question": "private fixture question"}
    if ref is not None:
        p["approvedContext"] = {"mediaRef": ref}
    return p


class GatewayTests(unittest.IsolatedAsyncioTestCase):
    async def test_fallback_holds_reasoning_and_redacts_model_ids(self):
        tried = []
        async def provider(model, request):
            tried.append(model.model_id)
            if model == TEXT:
                yield Part("reasoning", SECRET)
            else:
                yield Part("text", "सही उत्तर fixture/backup")
        gateway = Gateway((TEXT, BACKUP), provider)
        p = payload()
        await gateway.submit(A, p)
        await gateway.wait_idle_for_test(A, p["requestId"])
        result = await gateway.get(A, p["requestId"])
        self.assertEqual(result["state"], "completed")
        self.assertEqual(tried, [TEXT.model_id, BACKUP.model_id])
        self.assertEqual(result["answer"], "सही उत्तर Ram Agro AI")
        self.assertNotIn("fixture/", json.dumps(result))
        self.assertEqual(set(result), {"requestId", "state", "message", "answer"})
        attempts = await gateway.admin_attempts(OWNER)
        self.assertEqual([(x["outcome"], x["error"]) for x in attempts],
                         [("failed", "empty"), ("succeeded", None)])
        self.assertNotIn(SECRET, json.dumps(attempts))
        self.assertNotIn(p["question"], json.dumps(attempts))

    async def test_http_account_class_is_terminal_and_no_later_retry(self):
        for reason in (Failure.AUTH, Failure.LIMIT):
            tried = []
            async def provider(model, request):
                tried.append(model.model_id)
                raise ProviderError(reason)
                yield  # async generator
            gateway = Gateway((TEXT, BACKUP), provider)
            for _ in range(2):
                p = payload(locale="en")
                await gateway.submit(A, p)
                await gateway.wait_idle_for_test(A, p["requestId"])
                r = await gateway.get(A, p["requestId"])
                self.assertEqual(r["state"], "unavailable")
                self.assertNotIn(reason.value, r["message"])
            self.assertEqual(tried, [TEXT.model_id])
            self.assertEqual((await gateway.admin_attempts(OWNER))[0]["error"], reason.value)

    async def test_raw_error_never_exits_gateway(self):
        async def provider(model, request):
            raise RuntimeError(SECRET)
            yield
        gateway = Gateway((TEXT,), provider)
        p = payload()
        await gateway.submit(A, p)
        await gateway.wait_idle_for_test(A, p["requestId"])
        self.assertEqual((await gateway.get(A, p["requestId"]))["state"], "unavailable")
        self.assertNotIn(SECRET, json.dumps(await gateway.get(A, p["requestId"])))
        self.assertNotIn(SECRET, json.dumps(await gateway.admin_attempts(OWNER)))

    async def test_partial_output_is_never_replayed(self):
        tried = []
        async def provider(model, request):
            tried.append(model.model_id)
            yield Part("text", "actual partial")
            raise RuntimeError(SECRET)
        gateway = Gateway((TEXT, BACKUP), provider)
        p = payload()
        await gateway.submit(A, p)
        await gateway.wait_idle_for_test(A, p["requestId"])
        result = await gateway.get(A, p["requestId"])
        self.assertEqual(result["state"], "incomplete")
        self.assertEqual(result["answer"], "actual partial")
        self.assertEqual(tried, [TEXT.model_id])
        self.assertNotIn(SECRET, json.dumps(result))

    async def test_cancel_stops_late_reply_and_reconnect_is_idempotent(self):
        started = asyncio.Event()
        tried = []
        async def provider(model, request):
            tried.append(model.model_id)
            started.set()
            await asyncio.sleep(10)
            yield Part("text", "late answer")
        gateway = Gateway((TEXT, BACKUP), provider)
        p = payload()
        await gateway.submit(A, p)
        await asyncio.wait_for(started.wait(), 1)
        self.assertEqual((await gateway.cancel(A, p["requestId"]))["state"], "cancelled")
        await gateway.wait_idle_for_test(A, p["requestId"])
        self.assertEqual((await gateway.submit(A, p))["state"], "cancelled")
        self.assertNotIn("answer", await gateway.get(A, p["requestId"]))
        self.assertEqual(tried, [TEXT.model_id])
        self.assertEqual((await gateway.admin_attempts(OWNER))[0]["error"], "cancelled")

    async def test_same_request_conflict_and_cross_identity_denied(self):
        tried = []
        async def provider(model, request):
            tried.append(model.model_id)
            yield Part("text", "normal result")
        gateway = Gateway((TEXT,), provider)
        p = payload()
        await gateway.submit(A, p)
        await gateway.submit(A, p)
        await gateway.wait_idle_for_test(A, p["requestId"])
        self.assertEqual(tried, [TEXT.model_id])
        with self.assertRaises(Rejected) as conflict:
            await gateway.submit(A, dict(p, question="other"))
        self.assertEqual(conflict.exception.status, 409)
        for principal in (B, C):
            for call in (gateway.get, gateway.cancel):
                with self.assertRaises(Rejected) as denied:
                    await call(principal, p["requestId"])
                self.assertEqual(denied.exception.status, 404)
        with self.assertRaises(Rejected):
            await gateway.get(OWNER, p["requestId"])
        with self.assertRaises(Rejected):
            await gateway.admin_attempts(A)
        self.assertEqual(await gateway.admin_attempts(OTHER_OWNER), [])
        with self.assertRaises(Rejected):
            await gateway.submit(A, dict(p, role="owner", tenant="tenant-b"))

    async def test_vision_never_routes_text_or_unowned_reference(self):
        tried = []
        async def owns(principal, reference):
            return principal == A and reference == "opaque-fixture"
        async def provider(model, request):
            tried.append(model.model_id)
            self.assertEqual(dict(request.context)["mediaRef"], "opaque-fixture")
            yield Part("text", "visible label")
        gateway = Gateway((TEXT, VISION), provider, media_owns=owns)
        p = payload(task="ocr", ref="opaque-fixture")
        with self.assertRaises(Rejected):
            await gateway.submit(B, p)
        self.assertEqual(tried, [])
        await gateway.submit(A, p)
        await gateway.wait_idle_for_test(A, p["requestId"])
        self.assertEqual(tried, [VISION.model_id])
        self.assertNotIn("opaque-fixture", json.dumps(await gateway.admin_attempts(OWNER)))
        gateway2 = Gateway((TEXT,), provider, media_owns=owns)
        await gateway2.submit(A, p)
        await gateway2.wait_idle_for_test(A, p["requestId"])
        self.assertEqual((await gateway2.get(A, p["requestId"]))["state"], "unavailable")
        self.assertEqual(tried, [VISION.model_id])

    async def test_timeout_and_not_found_fallback_with_cooldown(self):
        tried = []
        missing = Candidate("fixture/missing", frozenset({Task.CHAT}))
        async def provider(model, request):
            tried.append(model.model_id)
            if model == missing:
                raise ProviderError(Failure.NOT_FOUND)
            if model == TEXT:
                await asyncio.sleep(1)
            yield Part("text", "validated reply")
        gateway = Gateway((missing, TEXT, BACKUP), provider,
                          first_seconds=.02, total_seconds=.2)
        for _ in range(2):
            p = payload()
            await gateway.submit(A, p)
            await gateway.wait_idle_for_test(A, p["requestId"])
            self.assertEqual((await gateway.get(A, p["requestId"]))["state"], "completed")
        self.assertEqual(tried, [missing.model_id, TEXT.model_id, BACKUP.model_id, BACKUP.model_id])
        self.assertEqual([a["error"] for a in await gateway.admin_attempts(OWNER)],
                         ["not_found", "timeout", None, None])

    async def test_unsupported_tool_is_never_executed_or_replayed(self):
        tried = []
        async def provider(model, request):
            tried.append(model.model_id)
            yield Part("tool", SECRET)
        gateway = Gateway((TEXT, BACKUP), provider)
        p = payload()
        await gateway.submit(A, p)
        await gateway.wait_idle_for_test(A, p["requestId"])
        self.assertEqual(tried, [TEXT.model_id])
        self.assertEqual((await gateway.get(A, p["requestId"]))["state"], "unavailable")
        self.assertNotIn(SECRET, json.dumps(await gateway.admin_attempts(OWNER)))

    async def test_capacity_fails_closed_without_evicting_accepted_idempotency(self):
        tried = []
        async def provider(model, request):
            tried.append(request.request_id)
            yield Part("text", "normal result")
        gateway = Gateway((TEXT,), provider, max_jobs=1)
        p = payload()
        await gateway.submit(A, p)
        await gateway.wait_idle_for_test(A, p["requestId"])
        self.assertEqual((await gateway.submit(A, p))["state"], "completed")
        with self.assertRaises(Rejected) as busy:
            await gateway.submit(A, payload())
        self.assertEqual(busy.exception.code, "BUSY")
        self.assertEqual(tried, [p["requestId"]])

    async def test_adapter_reported_cancellation_is_terminal_not_replayed(self):
        tried = []
        async def provider(model, request):
            tried.append(model.model_id)
            raise ProviderError(Failure.CANCELLED)
            yield
        gateway = Gateway((TEXT, BACKUP), provider)
        p = payload()
        await gateway.submit(A, p)
        await gateway.wait_idle_for_test(A, p["requestId"])
        self.assertEqual((await gateway.get(A, p["requestId"]))["state"], "cancelled")
        self.assertEqual(tried, [TEXT.model_id])
        self.assertEqual((await gateway.admin_attempts(OWNER))[0]["outcome"], "cancelled")

    def test_bounds_exact_role_and_request_shape(self):
        with self.assertRaises(ValueError):
            Candidate("nvapi-fixture-secret", frozenset({Task.CHAT}))
        with self.assertRaises(ValueError):
            Gateway((TEXT, TEXT), lambda *_: None)
        for change in ({"question": "x"*1201}, {"task": "unknown"}, {"locale": "fr"},
                       {"approvedContext": {"gps": "private"}}, {"requestId": "private"},
                       {"task": "vision"}, {"approvedContext": {"mediaRef": "opaque"}}):
            with self.assertRaises(Rejected) as error:
                Advice.parse(dict(payload(), **change))
            self.assertEqual(error.exception.code, "INVALID_REQUEST")


if __name__ == "__main__":
    unittest.main()

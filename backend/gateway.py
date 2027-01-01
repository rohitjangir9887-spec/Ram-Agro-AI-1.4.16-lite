"""In-memory staging contract, not deployed auth, storage or networking.

Only server-verified principals may reach this service. The injected adapter is
a fixture in the tests. Never bind it directly to an untrusted HTTP body.
"""
from __future__ import annotations

import asyncio
import hashlib
import json
import re
import time
from collections import deque
from dataclasses import dataclass
from enum import Enum
from typing import AsyncIterator, Awaitable, Callable, Mapping
from uuid import UUID


class Rejected(Exception):
    """Safe boundary error; no raw third-party detail or cross-tenant disclosure."""
    def __init__(self, status: int, code: str):
        super().__init__(code)
        self.status = status
        self.code = code


@dataclass(frozen=True)
class Principal:
    tenant: str
    user: str
    role: str  # From a verified server session, never the request JSON.


class Task(str, Enum):
    CHAT = "chat"
    VISION = "vision"
    OCR = "ocr"


class Failure(str, Enum):
    TIMEOUT = "timeout"
    EMPTY = "empty"
    UNAVAILABLE = "unavailable"
    NOT_FOUND = "not_found"
    AUTH = "auth"
    LIMIT = "limit"
    INTERRUPTED = "interrupted"
    CANCELLED = "cancelled"
    UNSUPPORTED = "unsupported"


class ProviderError(Exception):
    def __init__(self, reason: Failure):
        super().__init__(reason.value)
        self.reason = reason


@dataclass(frozen=True)
class Candidate:
    model_id: str
    tasks: frozenset[Task]

    def __post_init__(self):
        if (not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9_.:/-]{0,159}", self.model_id)
                or "://" in self.model_id
                or self.model_id.lower().startswith(("nvapi-", "sk-"))):
            raise ValueError("invalid model identifier")
        if not self.tasks or not self.tasks <= frozenset(Task):
            raise ValueError("invalid capabilities")


@dataclass(frozen=True)
class Advice:
    request_id: str
    task: Task
    locale: str
    question: str
    context: tuple[tuple[str, str], ...]

    @classmethod
    def parse(cls, body: Mapping[str, object]) -> "Advice":
        if not isinstance(body, Mapping) or not set(body) <= {
                "requestId", "task", "locale", "question", "approvedContext"}:
            raise Rejected(400, "INVALID_REQUEST")
        try:
            request_id = body["requestId"]
            if not isinstance(request_id, str) or str(UUID(request_id)) != request_id:
                raise ValueError()
            task = Task(body["task"])
            locale = body["locale"]
            question = body["question"]
            context = body.get("approvedContext", {})
            if (locale not in ("hi", "en") or not isinstance(question, str)
                    or not question.strip() or len(question) > 1200
                    or not isinstance(context, dict)
                    or not set(context) <= {"crop", "plantPart", "stage", "publicRegion",
                                            "symptoms", "mediaRef"}):
                raise ValueError()
            if any(not isinstance(value, str) or not value.strip() or len(value) > 256
                   for value in context.values()):
                raise ValueError()
            if (task in (Task.VISION, Task.OCR)) != ("mediaRef" in context):
                raise ValueError()
            return cls(request_id, task, locale, question.strip(), tuple(sorted(context.items())))
        except (KeyError, TypeError, ValueError, AttributeError):
            raise Rejected(400, "INVALID_REQUEST") from None

    def fingerprint(self) -> str:
        # In-memory only; never logged. Detect conflicting idempotency reuse.
        return hashlib.sha256(json.dumps([self.task.value, self.locale,
            self.question, self.context], ensure_ascii=False).encode()).hexdigest()


@dataclass(frozen=True)
class Part:
    kind: str  # text, reasoning, tool; only text can commit a visible answer.
    text: str = ""


@dataclass(frozen=True)
class Attempt:
    request_id: str
    tenant: str  # Used only for server-side authorization; not serialized.
    task: str
    model_id: str
    outcome: str
    error: str | None
    elapsed_ms: int


@dataclass
class _Job:
    owner: Principal
    request: Advice
    fingerprint: str
    created: float
    state: str = "queued"
    answer: str = ""
    selected: bool = False
    worker: asyncio.Task | None = None


_MESSAGES = {
    "queued": ("आपका सवाल देख रहे हैं…", "Looking at your question…"),
    "running": ("जवाब तैयार हो रहा है…", "Preparing your reply…"),
    "completed": ("जवाब तैयार है।", "Your reply is ready."),
    "unavailable": ("अभी जवाब नहीं मिल पाया। ऑफलाइन जानकारी देखें या बाद में कोशिश करें।",
                    "Online help is unavailable. Use the offline guide or try later."),
    "incomplete": ("जवाब अधूरा है।", "The reply is incomplete."),
    "cancelled": ("अनुरोध रोक दिया गया।", "Request stopped."),
}
_ACTIVE = {"queued", "running"}
_TERMINAL_ACCOUNT = {Failure.AUTH, Failure.LIMIT}
Adapter = Callable[[Candidate, Advice], AsyncIterator[Part]]
MediaOwns = Callable[[Principal, str], Awaitable[bool]]


class Gateway:
    """Bounded reference implementation with a replaceable authenticated adapter.

    One service-side retry policy. The test-only process store is deliberately
    not durable or a substitute for PostgreSQL/MongoDB/session authorization.
    """
    def __init__(self, candidates: tuple[Candidate, ...], adapter: Adapter, *,
                 media_owns: MediaOwns | None = None, total_seconds: float = 65,
                 first_seconds: float = 15, idle_seconds: float = 25,
                 max_attempts: int = 4, max_jobs: int = 100, max_events: int = 500):
        if len({candidate.model_id.lower() for candidate in candidates}) != len(candidates):
            raise ValueError("duplicate model identifiers")
        self._models = tuple(candidates)
        self._adapter = adapter
        self._media_owns = media_owns
        self._total = min(65.0, max(.001, total_seconds))
        self._first = min(22.0, max(.001, first_seconds))
        self._idle = min(25.0, max(.001, idle_seconds))
        self._attempts = min(4, max(1, max_attempts))
        self._max_jobs = min(1000, max(1, max_jobs))
        self._jobs: dict[tuple[str, str, str], _Job] = {}
        self._events: deque[Attempt] = deque(maxlen=min(5000, max(1, max_events)))
        self._health: dict[str, tuple[bool, float]] = {}
        self._cooldown: dict[str, float] = {}
        self._account_stop = False   # Requires a new explicitly configured account; no key rotation.
        self._lock = asyncio.Lock()
        self._slot = asyncio.Semaphore(1)

    @staticmethod
    def _farmer(principal: Principal):
        if (not isinstance(principal, Principal) or principal.role != "farmer"
                or type(principal.tenant) is not str or not principal.tenant
                or type(principal.user) is not str or not principal.user):
            raise Rejected(403, "FORBIDDEN")

    @staticmethod
    def _key(principal: Principal, request_id: str) -> tuple[str, str, str]:
        return principal.tenant, principal.user, request_id

    def _safe_text(self, text: str) -> str:
        # Exact registered IDs are technical routing metadata. No raw error body
        # is ever passed here. This is not a guarantee about arbitrary model prose.
        for model_id in sorted({model.model_id for model in self._models}, key=len, reverse=True):
            text = re.sub(re.escape(model_id), "Ram Agro AI", text, flags=re.IGNORECASE)
        return text

    def _snapshot(self, job: _Job) -> dict[str, str]:
        public = {"requestId": job.request.request_id, "state": job.state,
                  "message": _MESSAGES[job.state][0 if job.request.locale == "hi" else 1]}
        if job.answer and job.state in {"completed", "incomplete", "cancelled"}:
            public["answer"] = self._safe_text(job.answer)
        return public

    async def submit(self, principal: Principal, body: Mapping[str, object]) -> dict[str, str]:
        self._farmer(principal)
        advice = Advice.parse(body)
        fingerprint = advice.fingerprint()
        key = self._key(principal, advice.request_id)
        # Reconnects to already accepted work do not request another media upload.
        async with self._lock:
            existing = self._jobs.get(key)
            if existing:
                if existing.fingerprint != fingerprint:
                    raise Rejected(409, "REQUEST_CONFLICT")
                return self._snapshot(existing)
        ref = dict(advice.context).get("mediaRef")
        if ref is not None:
            try:
                owned = self._media_owns is not None and await self._media_owns(principal, ref)
            except asyncio.CancelledError:
                raise
            except Exception:
                raise Rejected(503, "UNAVAILABLE") from None
            if not owned:
                raise Rejected(404, "NOT_FOUND")
        async with self._lock:
            # Double-check after awaiting media authorization.
            existing = self._jobs.get(key)
            if existing:
                if existing.fingerprint != fingerprint:
                    raise Rejected(409, "REQUEST_CONFLICT")
                return self._snapshot(existing)
            if len(self._jobs) >= self._max_jobs or any(
                    self._key(principal, "")[:2] == (j.owner.tenant, j.owner.user)
                    and j.state in _ACTIVE for j in self._jobs.values()):
                raise Rejected(429, "BUSY")
            job = _Job(principal, advice, fingerprint, time.monotonic())
            self._jobs[key] = job
            job.worker = asyncio.create_task(self._run(job))
            return self._snapshot(job)

    async def get(self, principal: Principal, request_id: str) -> dict[str, str]:
        self._farmer(principal)
        async with self._lock:
            job = self._jobs.get(self._key(principal, request_id))
            if job is None:
                raise Rejected(404, "NOT_FOUND")
            return self._snapshot(job)

    async def cancel(self, principal: Principal, request_id: str) -> dict[str, str]:
        self._farmer(principal)
        async with self._lock:
            job = self._jobs.get(self._key(principal, request_id))
            if job is None:
                raise Rejected(404, "NOT_FOUND")
            if job.state in _ACTIVE:
                job.state = "cancelled"
                if job.worker:
                    job.worker.cancel()
            return self._snapshot(job)

    async def admin_attempts(self, principal: Principal) -> list[dict]:
        if (not isinstance(principal, Principal) or principal.role != "owner"
                or type(principal.tenant) is not str or not principal.tenant
                or type(principal.user) is not str or not principal.user):
            raise Rejected(403, "FORBIDDEN")
        # No question, photo/ref, context, user ID, private path or raw exception.
        return [{"requestId": a.request_id, "task": a.task, "modelId": a.model_id,
                 "outcome": a.outcome, "error": a.error, "elapsedMs": a.elapsed_ms}
                for a in self._events if a.tenant == principal.tenant]

    async def admin_observations(self, principal: Principal) -> dict:
        """Tenant-only attempt aggregates, NOT live availability or global health."""
        events = await self.admin_attempts(principal)
        models = {}
        for event in events:
            model = models.setdefault(event["modelId"], {
                "modelId": event["modelId"], "observedAttempts": 0,
                "successes": 0, "failures": 0, "lastOutcome": None})
            model["observedAttempts"] += 1
            model["successes" if event["outcome"] == "succeeded" else "failures"] += 1
            model["lastOutcome"] = event["outcome"]
        return {"liveAvailabilityVerified": False, "boundedHistory": True,
                "models": list(models.values())}

    async def wait_idle_for_test(self, principal: Principal, request_id: str):
        """Fixture harness only, NOT a public route."""
        await self.get(principal, request_id)
        worker = self._jobs[self._key(principal, request_id)].worker
        if worker is not None:
            try:
                await worker
            except asyncio.CancelledError:
                pass

    def _remaining(self, job: _Job) -> float:
        return self._total - (time.monotonic() - job.created)

    def _rank(self, task: Task) -> list[Candidate]:
        now = time.monotonic()
        def score(candidate: Candidate):
            health, checked = self._health.get(candidate.model_id, (None, 0.0))
            return 0 if health is True and now - checked < 300 else (
                   2 if health is False and now - checked < 300 else 1)
        return sorted((m for m in self._models
            if task in m.tasks and self._cooldown.get(m.model_id, 0) <= now), key=score)

    async def _run(self, job: _Job):
        acquired = False
        try:
            remaining = self._remaining(job)
            if remaining <= 0:
                raise TimeoutError()
            await asyncio.wait_for(self._slot.acquire(), remaining)
            acquired = True
            if job.state == "cancelled":
                return
            job.state = "running"
            if self._account_stop:
                job.state = "unavailable"
                return
            for model in self._rank(job.request.task)[:self._attempts]:
                if self._remaining(job) <= 0:
                    break
                reason = await self._attempt(job, model)
                if job.state == "cancelled":
                    return
                if reason is None:
                    job.state = "completed"
                    return
                if reason == Failure.CANCELLED:
                    job.state = "cancelled"
                    return
                if reason in _TERMINAL_ACCOUNT:
                    self._account_stop = True
                if job.selected:
                    job.state = "incomplete"
                    return
                if reason in _TERMINAL_ACCOUNT or reason == Failure.UNSUPPORTED:
                    break
            if job.state != "cancelled":
                job.state = "unavailable"
        except TimeoutError:
            if job.state in _ACTIVE:
                job.state = "incomplete" if job.selected else "unavailable"
        except asyncio.CancelledError:
            job.state = "cancelled"
            raise
        finally:
            if acquired:
                self._slot.release()

    async def _attempt(self, job: _Job, model: Candidate) -> Failure | None:
        started = time.monotonic()
        reason: Failure | None = None
        outcome = "failed"
        stream = None
        try:
            stream = self._adapter(model, job.request).__aiter__()
            first_deadline = started + self._first
            # No endless pre-answer stream of reasoning/empty frames.
            while job.state != "cancelled":
                remaining = self._remaining(job)
                if not job.selected:
                    remaining = min(remaining, first_deadline - time.monotonic())
                else:
                    remaining = min(remaining, self._idle)
                if remaining <= 0:
                    raise TimeoutError()
                try:
                    part = await asyncio.wait_for(anext(stream), remaining)
                except StopAsyncIteration:
                    break
                if job.state == "cancelled":
                    raise asyncio.CancelledError()
                if part.kind == "tool":
                    raise ProviderError(Failure.UNSUPPORTED)  # No action execution.
                if part.kind == "text" and (job.selected or part.text.strip()):
                    if len(job.answer) + len(part.text) > 20_000:
                        raise ProviderError(Failure.INTERRUPTED)
                    job.selected = True
                    job.answer += part.text
            if job.state == "cancelled":
                raise asyncio.CancelledError()
            if not job.selected:
                raise ProviderError(Failure.EMPTY)
            outcome = "succeeded"
            self._health[model.model_id] = (True, time.monotonic())
        except asyncio.CancelledError:
            outcome = "cancelled"
            reason = Failure.CANCELLED
            raise
        except TimeoutError:
            reason = Failure.TIMEOUT
        except ProviderError as failure:
            reason = failure.reason
            if reason == Failure.CANCELLED:
                outcome = "cancelled"
        except Exception:
            reason = Failure.UNAVAILABLE  # Never expose raw exception, key or URL.
        finally:
            if reason is not None and reason != Failure.CANCELLED:
                self._health[model.model_id] = (False, time.monotonic())
                if reason == Failure.NOT_FOUND:
                    self._cooldown[model.model_id] = time.monotonic()+300
            self._events.append(Attempt(job.request.request_id, job.owner.tenant,
                job.request.task.value, model.model_id, outcome,
                reason.value if reason else None,
                max(0, int((time.monotonic() - started) * 1000))))
            if stream is not None and hasattr(stream, "aclose"):
                try:
                    await asyncio.wait_for(stream.aclose(), .1)
                except (Exception, asyncio.CancelledError):
                    pass
        return reason

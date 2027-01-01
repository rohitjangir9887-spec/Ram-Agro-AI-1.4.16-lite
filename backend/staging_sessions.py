"""Bounded local session adapter. No login, password database or pretend MFA.

Only a trusted identity-provider callback may call issue_after_verification.
The callback must verify authentication, tenant membership, role and (for admin)
MFA before issuing. Nothing in the HTTP API can issue or elevate a session.
Restart revokes every local session. Use approved durable storage for deployment.
"""
from dataclasses import dataclass
from hashlib import sha256
from secrets import compare_digest, token_urlsafe
from threading import RLock

from backend.admin_policy import Role
from backend.gateway import Rejected


@dataclass(frozen=True)
class Session:
    subject: str
    tenant: str
    role: str
    audience: str
    expires_at: int
    mfa_at: int | None
    csrf: str


class StagingSessions:
    def __init__(self, *, capacity=256, requests_per_minute=60):
        if type(capacity) is not int or not 1 <= capacity <= 4096:
            raise ValueError("invalid session capacity")
        if type(requests_per_minute) is not int or not 1 <= requests_per_minute <= 600:
            raise ValueError("invalid request limit")
        self._capacity = capacity
        self._limit = requests_per_minute
        self._sessions = {}
        self._rates = {}
        self._lock = RLock()

    @staticmethod
    def _key(token):
        if type(token) is not str or not 32 <= len(token) <= 128 or not token.isascii():
            raise Rejected(401, "UNAUTHENTICATED")
        return sha256(token.encode()).digest()

    def issue_after_verification(self, *, subject, tenant, role, audience, now,
                                 lifetime=900, mfa_at=None):
        """Server-only callback; never expose this method as an HTTP endpoint."""
        if (any(type(x) is not str or not x.strip() or len(x) > 128 for x in (subject, tenant))
                or type(now) is not int or type(lifetime) is not int or not 1 <= lifetime <= 3600
                or audience not in ("farmer", "admin")
                or (audience == "farmer" and role != "farmer")
                or (audience == "admin" and role not in {r.value for r in Role})
                or (audience == "admin" and
                    (type(mfa_at) is not int or not now - 900 < mfa_at <= now))):
            raise ValueError("verified identity and recent admin MFA required")
        with self._lock:
            for key in [k for k, s in self._sessions.items() if s.expires_at <= now]:
                self._sessions.pop(key)
                self._rates.pop(key, None)
            if len(self._sessions) >= self._capacity:
                raise Rejected(503, "SESSION_CAPACITY")
            token = token_urlsafe(32)
            self._sessions[self._key(token)] = Session(
                subject, tenant, role, audience, now + lifetime, mfa_at, token_urlsafe(32))
            return token

    def resolve(self, token, audience, now):
        return self._resolve(token, audience, now, consume=True)

    def revalidate(self, token, audience, now):
        """Fresh authorization after awaits; does not spend a second request quota."""
        return self._resolve(token, audience, now, consume=False)

    def _resolve(self, token, audience, now, *, consume):
        key = self._key(token)
        with self._lock:
            session = self._sessions.get(key)
            if session is None or session.expires_at <= now or session.audience != audience:
                raise Rejected(401, "UNAUTHENTICATED")
            if audience == "admin" and (session.mfa_at is None or not now - 900 < session.mfa_at <= now):
                raise Rejected(403, "MFA_REQUIRED")
            if not consume:
                return session
            window, count = self._rates.get(key, (now // 60, 0))
            if window != now // 60:
                window, count = now // 60, 0
            if count >= self._limit:
                raise Rejected(429, "RATE_LIMITED")
            self._rates[key] = (window, count + 1)
            return session

    def revoke(self, token):
        key = self._key(token)
        with self._lock:
            self._sessions.pop(key, None)
            self._rates.pop(key, None)

    @staticmethod
    def require_csrf(session, provided):
        if (type(provided) is not str or not provided.isascii()
                or not compare_digest(session.csrf, provided)):
            raise Rejected(403, "FORBIDDEN")

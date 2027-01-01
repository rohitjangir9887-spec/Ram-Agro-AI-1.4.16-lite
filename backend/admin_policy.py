"""Local staging policy only. No HTTP service, live auth, DB, secrets or farmer data."""
from dataclasses import dataclass, replace
from enum import Enum
from hashlib import sha256
from threading import RLock
import json

TOOLS = ("weather", "scan", "markets", "crops", "schemes", "expenses", "map", "help")
ICONS = frozenset(("leaf", "sun", "crop", "map", "calendar", "help"))
LOCALES = frozenset(("hi", "en"))
MAX_TTL = 30 * 86400


class Role(str, Enum):
    OWNER = "owner"
    EDITOR = "editor"
    REVIEWER = "reviewer"
    SUPPORT = "support"
    ANALYST = "analyst"


@dataclass(frozen=True)
class Actor:
    """Construct only from the server-authenticated session, never a request body."""
    subject: str
    tenant: str
    role: Role
    mfa_verified: bool
    expires_at: int
    revoked: bool = False


class Denied(PermissionError):
    pass


class Conflict(ValueError):
    pass


def _require(actor, tenant, roles, now):
    if (not isinstance(actor, Actor) or not actor.subject or actor.tenant != tenant
            or type(actor.subject) is not str or not isinstance(actor.role, Role) or actor.role not in roles
            or actor.mfa_verified is not True or actor.revoked is not False
            or type(actor.expires_at) is not int or actor.expires_at <= now):
        raise Denied("admin access denied")


def _text(value):
    if (type(value) is not str or not value.strip() or len(value) > 180
            or any(ord(ch) < 32 for ch in value) or "<" in value or ">" in value or "://" in value
            or any(marker in value.casefold() for marker in ("nvapi-", "api_key", "bearer ", "private key"))):
        raise ValueError("invalid plain localized copy")
    return value.strip()


@dataclass(frozen=True)
class Config:
    schema_version: int
    min_client_version: int
    expires_at: int
    tool_order: tuple
    banner_hi: str
    banner_en: str
    icon: str

    @classmethod
    def parse(cls, raw, now):
        if type(raw) is not dict or set(raw) != {
            "schemaVersion", "minClientVersion", "expiresAt", "toolOrder", "banner", "icon"
        }:
            raise ValueError("unknown or missing configuration fields")
        schema, minimum, expiry = (raw["schemaVersion"], raw["minClientVersion"], raw["expiresAt"])
        if type(schema) is not int or schema != 1 or type(minimum) is not int or not 1 <= minimum <= 10**9:
            raise ValueError("unsupported configuration schema or minimum version")
        if type(expiry) is not int or not now < expiry <= now + MAX_TTL:
            raise ValueError("configuration expiry outside permitted bounds")
        order, banner, icon = raw["toolOrder"], raw["banner"], raw["icon"]
        if (type(order) is not list or len(order) != len(TOOLS)
                or any(type(item) is not str for item in order) or set(order) != set(TOOLS)):
            raise ValueError("use approved tools exactly once")
        if type(banner) is not dict or set(banner) != LOCALES:
            raise ValueError("Hindi and English copy required")
        if type(icon) is not str or icon not in ICONS:
            raise ValueError("unapproved icon")
        return cls(schema, minimum, expiry, tuple(order), _text(banner["hi"]), _text(banner["en"]), icon)

    def public(self, locale):
        if type(locale) is not str or locale not in LOCALES:
            raise ValueError("unsupported locale")
        return {"schemaVersion": self.schema_version, "minClientVersion": self.min_client_version,
                "expiresAt": self.expires_at, "locale": locale, "toolOrder": list(self.tool_order),
                "banner": self.banner_hi if locale == "hi" else self.banner_en, "icon": self.icon}


@dataclass(frozen=True)
class Draft:
    id: int
    base_revision: int
    config: Config
    author: str
    reviewer: str | None = None


@dataclass(frozen=True)
class AuditEvent:
    action: str
    actor: str
    revision: int
    draft_id: int | None
    at: int
    source_revision: int | None = None


class ConfigStaging:
    """One tenant's in-memory staging workflow. Not a production session store or audit DB."""
    def __init__(self, tenant, *, max_drafts=256, max_events=1024):
        if not isinstance(tenant, str) or not tenant:
            raise ValueError("tenant required")
        if (type(max_drafts) is not int or not 1 <= max_drafts <= 4096
                or type(max_events) is not int or not 1 <= max_events <= 16384):
            raise ValueError("invalid staging capacity")
        self._max_drafts, self._max_events = max_drafts, max_events
        self._tenant = tenant
        self._lock = RLock()
        self._revision = 0
        self._next_draft = 1
        self._drafts = {}
        self._published = {}
        self._audit = []

    @property
    def tenant(self):
        return self._tenant

    def _room_for_event(self):
        # Fail closed; never silently evict an audit event or approved revision.
        if len(self._audit) >= self._max_events:
            raise Conflict("staging audit capacity reached")

    def draft(self, actor, raw, base_revision, now):
        _require(actor, self._tenant, {Role.OWNER, Role.EDITOR}, now)
        config = Config.parse(raw, now)
        with self._lock:
            if type(base_revision) is not int or base_revision != self._revision:
                raise Conflict("configuration changed; refresh before editing")
            self._room_for_event()
            if len(self._drafts) >= self._max_drafts:
                raise Conflict("staging draft capacity reached")
            item = Draft(self._next_draft, base_revision, config, actor.subject)
            self._next_draft += 1
            self._drafts[item.id] = item
            self._audit.append(AuditEvent("draft", actor.subject, self._revision, item.id, now))
            return item

    def preview(self, actor, draft_id, locale, now):
        _require(actor, self._tenant, {Role.OWNER, Role.EDITOR, Role.REVIEWER}, now)
        with self._lock:
            item = self._drafts.get(draft_id) if type(draft_id) is int else None
            if item is None or item.base_revision != self._revision or item.config.expires_at <= now:
                raise Conflict("current unexpired draft required")
            return item.config.public(locale)

    def approve(self, actor, draft_id, now):
        _require(actor, self._tenant, {Role.REVIEWER}, now)
        with self._lock:
            item = self._drafts.get(draft_id) if type(draft_id) is int else None
            if (item is None or item.base_revision != self._revision or item.reviewer is not None
                    or item.config.expires_at <= now):
                raise Conflict("draft expired, stale, or already reviewed")
            if actor.subject == item.author:
                raise Denied("separate reviewer required")
            self._room_for_event()
            item = replace(item, reviewer=actor.subject)
            self._drafts[item.id] = item
            self._audit.append(AuditEvent("approve", actor.subject, self._revision, item.id, now))
            return item

    def publish(self, actor, draft_id, now):
        _require(actor, self._tenant, {Role.OWNER}, now)
        with self._lock:
            item = self._drafts.get(draft_id) if type(draft_id) is int else None
            if (item is None or item.base_revision != self._revision or item.reviewer is None
                    or item.config.expires_at <= now):
                raise Conflict("reviewed current draft required")
            if actor.subject == item.reviewer:
                raise Denied("review and publish must be separate")
            self._room_for_event()
            self._revision += 1
            self._published[self._revision] = item.config
            self._audit.append(AuditEvent("publish", actor.subject, self._revision, item.id, now))
            return self._revision

    def rollback(self, actor, revision, expected_current, expires_at, now):
        _require(actor, self._tenant, {Role.OWNER}, now)
        with self._lock:
            if (type(revision) is not int or type(expected_current) is not int
                    or expected_current != self._revision or revision not in self._published
                    or revision == self._revision):
                raise Conflict("choose an existing earlier published revision")
            if type(expires_at) is not int or not now < expires_at <= now + MAX_TTL:
                raise ValueError("invalid rollback expiry")
            self._room_for_event()
            self._revision += 1
            self._published[self._revision] = replace(self._published[revision], expires_at=expires_at)
            self._audit.append(AuditEvent("rollback", actor.subject, self._revision, None, now, revision))
            return self._revision

    def farmer_config(self, locale, now):
        """Only farmer-safe fields; None means use bundled/last valid local configuration."""
        with self._lock:
            item = self._published.get(self._revision)
            if item is None or item.expires_at <= now:
                return None
            body = item.public(locale)
            body["configVersion"] = self._revision
            # Public release revision, no admin user or draft IDs; deterministic ETag.
            etag = '"' + sha256(json.dumps(body, ensure_ascii=False, sort_keys=True,
                                            separators=(",", ":")).encode()).hexdigest() + '"'
            return body, etag

    def audit(self, actor, now):
        _require(actor, self._tenant, {Role.OWNER, Role.REVIEWER}, now)
        with self._lock:
            return tuple(self._audit)

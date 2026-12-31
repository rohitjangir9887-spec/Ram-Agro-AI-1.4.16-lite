# Ram Agro AI: isolated gateway contract (local staging only)

This folder is an executable **test-only, in-memory reference contract**, not a
production backend or an enabled Android feature. It sends no network requests,
contains no secrets, has no real users, and does not claim any NVIDIA model is
available. The repository's old embedded Android web server is unrelated and
must **not** be exposed as an internet-facing owner panel.

Run the deterministic standard-library tests from the repository root:

```sh
python3 -B -m unittest discover -s backend/tests -v
```

## Implemented reference behavior

- Server-verified principal is a required internal argument. A mobile request
  cannot set role, tenant, or user ID in its JSON. Farmer advice/status/cancel
  use (tenant, user, request UUID) and return indistinguishable NOT_FOUND for
  an unowned resource. Owner diagnostics are separately gated per tenant;
  there is no owner endpoint to read farmer chats/photos.
- Strict bounded request and explicit context allowlist. Vision/OCR requires
  an opaque media reference approved by an injected ownership resolver. The
  fake media resolver in the tests contains no real file or credentials.
- The only adapter in test executions is a deterministic fake async iterator.
  A single inference runs at a time; at most four compatible candidates total,
  one 65-second deadline from acceptance (including queue wait), shorter
  first-visible/idle deadlines, health preference and temporary 404 cooldown.
- Hidden reasoning and empty content never count as successful replies.
  Unsupported tool calls never execute. Once visible text arrives, any error
  produces an incomplete reply and never automatically replays an attempt.
  Account auth/rate/quota error stops the configured account; there is no key
  rotation or alternate provider. Explicit Stop cancels the current job and
  suppresses late delivery. Duplicate request UUID + identical body reads
  the same accepted job; differing body on that UUID returns conflict.
- Farmer response has only requestId, state, localized message and (only
  completed/incomplete/cancelled) answer. No provider ID, retry list, raw
  exception, key, tokens, media reference or status-specific account code.
  Exact registered model IDs in answer are redacted. This does not guarantee
  arbitrary LLM prose cannot reveal other names; production prompting,
  response schema and leakage tests are still required.
- Owner attempt metadata is bounded and lists request ID, task, validated
  model ID, safe error enum, outcome, elapsed milliseconds. No prompt, user
  ID, media URL, GPS, key, tool input or raw exception payload in this ledger.

## Proposed transport contract, not mounted

| Route | Server checks and response |
| --- | --- |
| POST /v1/advice | Authenticated farmer principal; bounded typed body: requestId UUID, task chat/vision/ocr, locale hi/en, question <= 1200, approvedContext allowlist. Reject extra fields. Returns queued/running/completed/incomplete/unavailable/cancelled status. |
| GET /v1/advice/{requestId} | Same user and tenant as request; return safe status/result, never model details. |
| POST /v1/advice/{requestId}/cancel | Same owner; cancel once; reconnect does not restart. |
| GET /admin/v1/ai/attempts | Verified owner role, scoped tenant, sanitized attempt metadata only. No raw body/log exports. |
| POST /v1/media | **Not implemented**: must authenticate, validate/sanitize and make private, bounded, expiring media; return opaque scoped reference. |
| GET /v1/config | **Not implemented here**: versioned safe public presentation data, schema+expiry+ETag. Admin policy may be implemented independently. |

## Owner configuration staging

`admin_policy.py` implements an independent, non-networked policy fixture. It
accepts only server-verified, tenant-scoped, unexpired, non-revoked admin actors
with MFA verified. Owner/editor draft a typed bilingual configuration, a separate
reviewer approves, and an owner publishes the reviewed revision using a
compare-and-set check. Rollback makes a new revision of an earlier approved
configuration; it does not delete historical versions. Farmer-facing data is
an allowlisted schema with locale, expiry, minClientVersion, version and ETag.
The in-memory audit includes change metadata only. No farm data, chat, photos,
provider credentials or production user identity is present here.

Proposed admin transport (not mounted): `/admin/v1/config/drafts`,
`/admin/v1/config/drafts/{id}/preview`, `/approve`, `/publish`,
`/admin/v1/config/rollback`, `/admin/v1/config/audit`. Every mutating operation
requires independently verified server session and role. The server must persist
approved revisions and audit history transactionally; the Android client should
validate schema, expiry and minimum build, preserve bundled/last-good settings,
and never load executable code from config. An actual dashboard, HTTP endpoint,
session/MFA provider, production database and Android client integration are
not implemented by this fixture.

The staging implementation returns typed Rejected(status, code) exceptions,
not upstream errors. A production ASGI adapter must map these to safe status
responses and verify a real revocable session before constructing Principal.
The class must never be bound to a raw HTTP principal/role supplied by a client.
Current staging status retrieval is polling-like; no HTTP or SSE route exists.
Running replies expose progress status only, not partial text; partial text is
returned only after interruption/cancellation. The owner diagnostics never
receive partial text. The fixture has no real authentication/MFA boundary.
Its in-memory store intentionally refuses new jobs at capacity instead of
evicting previously accepted idempotency keys or silently replaying them.
Restarting the fixture loses that state; production must use durable retention
and idempotency policy before enabling real calls.
A future SSE adapter can stream sanitized events correlated to the same persisted
request without resending prompts or duplicating provider calls.

## Deployment blockers / required interfaces

1. Select approved hosting and persistent DB (document suggests PostgreSQL,
   previous conversation mentioned MongoDB; both need deny-by-default
   tenant/user ownership, atomic idempotency and request state transitions).
   Replace the in-memory job store with transactional persistence and a durable
   queue; process crash in this fixture loses all state. Implement retention,
   deletion, opt-in media upload, expiring private objects and recovery.
2. Implement real HTTPS authentication/authorization, per-session rate limits,
   MFA for administrators, access/immutable config audit trail, CSRF protection
   for web/admin, revocation, least privilege and service boundaries. Never
   use the Principal constructor directly on untrusted input. Add cross-user
   tests to the actual HTTP and DB layers, not merely this reference contract.
3. Implement server-only provider secret store and authorized NVIDIA transport.
   Discover actual account catalog and capabilities with credential-revision
   cache, blocked specialist endpoints, bounded timeouts, health probes,
   account budget/limits, explicit cost caps, and no automatic paid provider.
   Never put owner credentials in APK, web bundle, remote config or logs. The
   fixture's injected candidate list is not a real catalog or a working count.
4. Implement privacy-aware Android farmer mode behind an explicit release
   configuration: no embedded API key setup, model/technical history or
   developer panel for farmers, no silent fallback to client credentials;
   consent for private media, local offline tools available without gateway.
   Preserve existing locally-owned key/chat data. Do not silently upload any
   personal key or private file. Owner dashboard is separately authenticated,
   not a hidden Android screen or a public phone web service.
5. Verify real backend status, authorized live inference and measured costs
   only after server credentials and deployment are separately approved. This
   fixture cannot supply actual background execution through device/process
   termination, durable idempotency, live image storage, push or production
   server authentication.

The existing Android client routing checks remain intact; this folder does
not enable a second retry loop. Wire authoritative server routing only when
the farmer gateway account and secure deployment exist.

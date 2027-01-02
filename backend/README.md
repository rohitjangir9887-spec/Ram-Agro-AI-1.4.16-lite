# Ram Agro AI: isolated gateway and owner staging workspace

The core services are **in-memory reference contracts**. The separate local-only
ASGI boundary and `../admin-web/` owner workspace are implemented for isolated
review, not production. Android includes a fail-closed owner dashboard entry;
no server is exposed or login enabled by that entry. There is no listener or
login enabled by default. Tests use fake identities and a deterministic provider;
they send no network requests, contain no secrets or real users, and do not claim
any NVIDIA model is available. The repository's old embedded Android web server is unrelated and
must **not** be exposed as an internet-facing owner panel.

Run the deterministic standard-library tests from the repository root:

```sh
python3 -B -m unittest discover -s backend/tests -v
```

## Android owner entry

The stable Settings page has a separate Admin Dashboard link. It reports
"Owner dashboard not connected" by default. It cannot provision an owner, grant
access, connect to the phone's embedded web server, or send login credentials.

After an owner-approved HTTPS admin service is deployed, a trusted release
builder can provision the exact public HTTPS /admin/ address with
`-Pramagro.ownerDashboardUrl=https://approved-host.example.com/admin/`
(the shown domain is an example only; use the actual approved host). The app
validates the address, displays its host and uses an explicit external browser
action. No URL is editable in farmer Settings, and no token or farmer information
is put in the intent. The server remains solely responsible for identity, role,
tenant isolation, recent MFA, session expiry, CSRF, and authorization. This
entry point does not deploy or convert the loopback staging server to a
production service. Until actual approved hosting and IdP are available,
no live dashboard is claimed.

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

## Transport routes (local ASGI adapter only, not deployed)

| Route | Server checks and response |
| --- | --- |
| POST /v1/advice | Authenticated farmer principal; bounded typed body: requestId UUID, task chat/vision/ocr, locale hi/en, question <= 1200, approvedContext allowlist. Reject extra fields. Returns queued/running/completed/incomplete/unavailable/cancelled status. |
| GET /v1/advice/{requestId} | Same user and tenant as request; return safe status/result, never model details. |
| POST /v1/advice/{requestId}/cancel | Same owner; cancel once; reconnect does not restart. |
| GET /admin/v1/ai/attempts | Verified owner role, scoped tenant, sanitized attempt metadata only. No raw body/log exports. |
| POST /v1/media | **Not implemented**: must authenticate, validate/sanitize and make private, bounded, expiring media; return opaque scoped reference. |
| GET /v1/config | Session tenant selects published safe config with schema, expiry and ETag/304; unpublished or expired returns `useLocal: true`. |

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

Implemented local-only admin transport (not started or deployed): `/admin/v1/config/drafts`,
`/admin/v1/config/drafts/{id}/preview`, `/approve`, `/publish`,
`/admin/v1/config/rollback`, `/admin/v1/config/audit`. Every mutating operation
requires independently verified server session and role. The server must persist
approved revisions and audit history transactionally; the Android client should
validate schema, expiry and minimum build, preserve bundled/last-good settings,
and never load executable code from config. The separate `admin-web` dashboard
and ASGI endpoints are implemented; actual identity-provider login/MFA enrollment,
production database and Android client integration remain blocked.

`staging_http.py` maps safe service errors into bounded JSON responses. It only
accepts loopback peers and the configured exact loopback Host; there is no switch
to enable remote access. It ignores forwarded identity headers and never accepts
roles, tenant IDs, user IDs or MFA assertions from request JSON. The trusted login
callback must supply verified identity to the server-side session issuer.

`staging_sessions.py` provides bounded in-process opaque sessions, hashed token
lookup, expiry, explicit revocation, admin/farmer audience separation, recent
admin MFA requirement and per-session request limits. No password or fake MFA
login exists. Admin requests use a separate HttpOnly cookie issued by the trusted
login callback; farmers use bearer sessions, never that cookie. Admin mutations
also need exact same-origin and session CSRF proof. The callback must set the
cookie with `Path=/admin; HttpOnly; SameSite=Strict; Secure` through approved HTTPS
local/staging authentication; do not paste bearer/provider keys into the UI.
`/admin/v1/session` returns role, expiry and CSRF only after resolving the cookie.
`/admin/v1/logout` revokes it. The UI stores no tokens in localStorage and has no
third-party scripts/CDN. CSP forbids inline/external scripts and framing.

`GET /admin/v1/ai/observations` reports only the session tenant's bounded aggregate
attempt counts. Empty means unknown, not healthy; the response explicitly says
live availability is unverified. It is not a live model-health probe. The separate
owner-only attempts endpoint retains previously allowlisted redacted metadata.
No admin route retrieves farmer messages, photos, files or exports. No inbox,
media-upload, subscription or record-export endpoint is implemented; those return
NOT_FOUND. Tests prove denial, not implementation of those missing features.

POST bodies are limited to 32 KiB and five seconds, JSON objects only; ambiguous
duplicate keys/headers, non-finite JSON, extra fields and unsupported content
encoding are rejected. Draft/audit storage is bounded and fails closed without
silently dropping audit or accepted configuration history. The local HTTP guard
is an additional restriction, not a substitute for production TLS/edge controls.

Current status retrieval is polling; no SSE route exists. Running replies expose
progress status only, not partial text; partial text is returned only after
interruption/cancellation. Owner diagnostics never receive that partial text.
Its in-memory store intentionally refuses new jobs at capacity instead of
evicting previously accepted idempotency keys or silently replaying them.
Restarting the fixture loses that state; production must use durable retention
and idempotency policy before enabling real calls.
A future SSE adapter can stream sanitized events correlated to the same persisted
request without resending prompts or duplicating provider calls.

## Deployment blockers / required interfaces

1. Select approved hosting and persistent DB. **MongoDB is the owner's explicit
   preference for a new deployment.** The earlier PostgreSQL suggestion is an
   alternative only; reuse approved equivalent infrastructure rather than create
   a second database. Neither is provisioned. Require deny-by-default tenant/user
   ownership, atomic idempotency and request state transitions.
   Replace the in-memory job store with transactional persistence and a durable
   queue; process crash in this fixture loses all state. Implement retention,
   deletion, opt-in media upload, expiring private objects and recovery.
2. Connect and test the real HTTPS identity provider, MFA enrollment/challenge,
   role/tenant membership administration and durable revocable sessions. Existing
   local session expiry, revocation, least-privilege checks, MFA assertion freshness,
   CSRF and per-session limits do not provide an identity provider. Add edge abuse
   limits and durable access/immutable config audit trail before deployment. Never
   use the Principal constructor directly on untrusted input. Local ASGI cross-user tests now exist; repeat against the approved live HTTP
   and database layers, not merely the in-memory adapter.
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

## Exact local verification and remaining boundaries

At base `8c087de6f399511ef882757df41af43e94c7b774`, the original 19 tests remain.
The local owner increment adds 18 tests (37 total) covering HTTP ownership,
media-reference ownership, wrong audience/role, expired/revoked sessions, stale
MFA, origin/CSRF denial, config preview/approve/publish/ETag/rollback, input bounds,
local-only access, redacted tenant aggregates, capacity failure without data
loss, session revocation/expiry/MFA changes during body receipt and mismatched
tenant-store rejection. `node --check admin-web/app.js` validates JavaScript syntax.
`node admin-web/test-ui.cjs` additionally verifies form/metadata clearing and that
stale session/diagnostics responses cannot repopulate a locked or changed identity. These are actual
in-process HTTP-protocol tests, not a browser login, live NVIDIA test, MongoDB
restore drill, Android run or production security certification. A temporary Uvicorn listener on **127.0.0.1 only** also passed six real HTTP
checks: three static assets 200, unauthenticated admin/farmer APIs 401, and foreign
Host 403. It was stopped immediately; no session was issued or provider called.
No externally reachable listener, database migration or publishing was performed.

See `../admin-web/README.md` for the separate dashboard and integration boundary.

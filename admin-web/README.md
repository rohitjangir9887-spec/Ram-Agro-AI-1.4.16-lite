# Owner workspace — isolated local review

Separate static dashboard for `backend.staging_http.StagingHTTP`. This directory
is not bundled in Android or the embedded phone `web-ui` server. It changes no
Home UI, animation, farmer data or APK dependency.

The dashboard supports server-gated draft creation, bilingual preview, independent
review, owner publication, rollback, safe aggregate model observations and config
audit. Blank inputs and unknown health are intentional; no screenshot values or
invented uptime/model counts are seeded. Content is rendered using `textContent`,
not interpreted HTML or executable remote UI. Support/analyst roles cannot edit
or inspect owner diagnostics.

## Integration boundary

The ASGI application has no default deployment or sign-in. An approved local
ASGI host may instantiate `StagingHTTP` with the gateway, session adapter and
per-tenant config stores, and must bind **127.0.0.1** only. The adapter itself also
rejects non-loopback clients and unexpected hosts. Serve this UI at `/admin/`;
three allowlisted assets are served by the adapter, with CSP and no-store headers.
Do not use the Android phone web server, public tunnel or `0.0.0.0`.

A trusted identity-provider callback must verify the user, tenant, admin role and
real MFA before calling `StagingSessions.issue_after_verification`; this is a
server-only API and not a web route. It then issues the separate `ram_admin`
HttpOnly/SameSite=Strict/Secure cookie, scoped `/admin`, through HTTPS. The page
never asks for provider credentials or accepts role/MFA claims. No default owner,
password, bypass, auto-login or simulated MFA has been included. Until this
integration exists, the visible dashboard correctly shows UNAUTHENTICATED and
keeps all mutation controls disabled. Tests exercise this boundary with clearly
labeled server-side fixtures, not real accounts.

For actual production: approved hosting + MongoDB/equivalent persistence,
identity provider and MFA, durable unique jobs/audit/sessions, live server-only
provider credentials, approved media consent/storage and restore drills are
still required. No production deployment is authorized or performed here.

Verification:

```sh
python3 -B -m unittest discover -s backend/tests -v
node --check admin-web/app.js
node admin-web/test-ui.cjs
```

The dashboard's browser interaction/layout has not been manually validated yet.
A Node DOM fixture verifies old data clearing and stale response rejection after
logout/identity change. A temporary loopback-only Uvicorn server passed six actual
HTTP checks (assets 200; unauthenticated APIs 401; foreign Host 403) and was stopped
without issuing a session. The ASGI tests verify the complete config workflow and all three static assets,
but are not evidence of actual login, real MFA or a deployed owner service.

# Ram Agro AI runtime review — candidate build 53

Base: `4290206181e1ee41fddb46f778b675a4e825447c` (main). Existing user data, application identity, black/dark-green main design and prior user changes are preserved. The branch had no pending changes in the checked-out source. The older chat's reported successful build was independently rechecked before making this candidate, after that chat stopped working.

## Baseline evidence (not this candidate)

- Stable Actions run [53097325107](https://github.com/rohitjangir9887-spec/Ram-Agro-AI-1.4.16-lite/actions/runs/53097325107), all jobs successful. Downloaded exact artifact 18384784217: ZIP SHA-256 `4b2fceffdcacb22134c3a461e25f798578c52f048909ec4672ccbde353c48ec3`; inner APK 41,128,055 bytes, SHA-256 `b67705ddde12aea291331f46acd2d9a82b2eed780cf5fdcb0c4d0fbe01941615`. Package and ABI match ARM64, version code 52, min SDK 28, target SDK 36. Signing certificate is Android Debug `5483b986cb94d8054312a74310733c6cbbf8a4f84e839ab0a28bbbc5a5fa25ff`, independently verified RSA and signed content digest; it differs from earlier CI debug signers. Do not advise deleting or clearing existing user data.
- Exact report XML: 905 JVM tests, 0 failures/errors/skips. API 35 x86_64 clean startup: 18 Android instrumentation tests and 48 UI stages passed, three empty captured crash logs. Native Farm Tools validation [53097325128](https://github.com/rohitjangir9887-spec/Ram-Agro-AI-1.4.16-lite/actions/runs/53097325128): 127 JVM and 22 Android assertions passed, 19 distinct runtime PNG screenshots. Native suite is the isolated module test APK, not stable ARM64 device execution.
- Backend standard-library suite independently repeated: 19/19 tests passed. It remains an in-memory reference only; no deployed transport, user login, durable production database, managed farmer mode, media or push service.

## Candidate repairs and regression checks

1. OEM/system failure paths: guard cosmetic haptic exceptions so an input can complete; typed UI preference readers fail to the normal default on wrong types without rewriting saved records; malformed map consent stays off.
2. Onboarding and Settings: reflect actual Android runtime grant, disabled master Location and channel/group states; distinguish previously granted and revoked from unasked/Skip; use explicit battery settings review with fallback, not a promised exemption popup; show independent online-map consent; use narrow photo/document picker visibility queries.
3. Photo handoff: reserve the existing private draft with a persistent request ID; record the validated user turn and attachment references in a Room transaction before provider dispatch, reconcile an accepted receipt without automatic retry, keep the source on preaccept failure.
4. Navigation: bind picker callback to initiating chat/route and drop abandoned results; reset Scanner input on new unrelated entry; leave existing Home layout and images intact.
5. Forecast and AQI: persisted selection revision rejects stale/contradictory work before a network call and blocks old cache writes, with generation-scoped loading and retries.
6. NVIDIA: discovery, preparation and fallback use one monotonic 65/55-second budget; keep account stop, candidate ceiling, media isolation and no replay after visible output.
7. Safe update metadata: explicit opt-in, visible foreground only, manual check and official history in About; no direct APK download/install or untrusted URL; remove stable install/exemption-popup declarations; build 53 distinguishes candidate from build 52. Public releases are a separate delivery decision; no release published as part of this audit.
8. CI: actual bottom navigation click and hardware Back checks for Reports, Scan, Tools and Profile from real Home, mandatory About update actions, explicit layout-warning crash guard and regression test selectors; both workflows include main.

Local checks on candidate source: shell syntax/UI parser fixtures (including negative controls), Android resource XML parse/duplicate names, Git diff whitespace validation, 16 independent Java release-policy assertions. New Kotlin/JVM and Android runtime tests require a new exact-SHA CI run. No local SDK, emulator or connected physical ARM64 handset was available; no fake device results.

## Open acceptance and validation limits

An owner-provided physical-phone recording demonstrates two exits to Android Home after reaching the Ram Agro Home screen, while the OS location master switch is disabled. Without a redacted device crash/ANR trace the exact causal exception is unknown; source-confirmed risk fixes and emulator tests are not proof that this physical behavior is solved. Continue to test actual device and real permission Settings return, no network, timeouts, rotation, denied channels, stable signing/migration and full button traversal. No user data deletion or automatic runtime permission grant is permitted.

Issues #1–#5 stay open until acceptance tests pass. Production MongoDB/auth/MFA/backend/admin integration, fully non-modal scope-aware floating multi-turn conversation, live account-specific NVIDIA entitlement/quota, actual notification receipt, reliable scheduled weather alerts, distant reference-town confirmation, map redo, full local farm backup and all API-level/physical runtime checks remain not fully verified. Do not claim 100% completion.

## Follow-up on build 53 validation

Exact candidate stable run 53102716412 completed successfully: 18 instrumentation tests and 54 recorded UI PASS stages, no tested-app crash in its captured crash buffer. Native run 53102716405 recorded 24 Android tests passing and 19 unique PNGs, but the gate still expected 22 tests. Update the gate to the observed exact 24, without removing any assertion. Add a user-triggered, local-only Android 11+ About action showing a recent previous main-process exit category, when available; it does not access report traces, upload data, or establish the actual physical-device cause. Verify the action in the new end-to-end smoke flow. Both workflows must pass on the new exact commit before delivering the APK.

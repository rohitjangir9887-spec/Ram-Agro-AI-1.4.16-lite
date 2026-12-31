# Ram Agro AI — issue repair and validation ledger (31 December 2026)

Baseline source: `8e8325e3e54ef7cdacec22dc248edc1b7b44d1cf`.
This is a source-level engineering record. A proposed repair is **not** evidence
that a physical Android phone or a live NVIDIA account passed a test. Keep issues
open until acceptance tests are independently verified.

## Baseline evidence before this repair

- [Stable ARM64 validation 52986988646](https://github.com/rohitjangir9887-spec/Ram-Agro-AI-1.4.16-lite/actions/runs/52986988646), attempt 2: build succeeded; startup gate failed. Exact report ZIP verified: app 553 / AI 144 / workspace 6 / speech 13 / TTS 40 JVM cases passed, no failures/errors/skips within those XML reports. Other modules not represented in that ZIP are not counted.
- Exact ARM64 APK artifact 18340544846: 37,907,455 bytes, SHA-256 `031b63a2ce03ce89e0d864a20cdbcea22f938718f702316bb0f310b4c517229e`, package `lastchat.rikkafork.cocolal`, versionCode 52, Android debug certificate. This is an interim baseline, not a fully verified production release. Release-runtime backend instrumentation: 15/18; two Kotlin default dispatch linkage failures and one inlined launcher helper failure. Startup UI reached optional name, but smoke allowlist rejected visible Skip; process alive, no tested-app crash.
- [Farm Tools native run 52983134285](https://github.com/rohitjangir9887-spec/Ram-Agro-AI-1.4.16-lite/actions/runs/52983134285) on previous `9577bc68`: 108 JVM + 13 instrumented tests; 19 verified genuine standalone Farm Tools PNGs. This is not the host Home screenshot.

## Confirmed issues and repair direction

| Issue | Source root cause | Source repair / acceptance |
|---|---|---|
| [#1](https://github.com/rohitjangir9887-spec/Ram-Agro-AI-1.4.16-lite/issues/1) | Missing NVIDIA setup discarded staged photo; capture/gallery directly invoked send. | Local review first; explicit crop/part/mode; bounded private draft; key saved without upload; atomic explicit send; resume and discard; corrupt photos and no-key flow tests. |
| [#2](https://github.com/rohitjangir9887-spec/Ram-Agro-AI-1.4.16-lite/issues/2) | Picker capability counted as a runtime grant (always true); no action. | Real Photo Picker and document chooser tests without retaining/uploading the test file; separate runtime core count from availability; denial and cancellation handling. |
| [#3](https://github.com/rohitjangir9887-spec/Ram-Agro-AI-1.4.16-lite/issues/3) | Embedded permission recovery always directed to settings, even after Skip. | Shared requested/skipped/denied ledger; explicit request when unasked, rationale retry, settings when already requested/blocked; optional advanced access out of normal setup. |
| [#4](https://github.com/rohitjangir9887-spec/Ram-Agro-AI-1.4.16-lite/issues/4) | Saveable weather busy state lacked cancellation cleanup. | Foreground job ownership/token, cancel on leaving/pausing and release claim, manual town preserved and explicit public geocoding, no background location. |
| [#5](https://github.com/rohitjangir9887-spec/Ram-Agro-AI-1.4.16-lite/issues/5) | Map and battery readiness shared misleading status; OS notification suppression not visible. | Separate setup steps, actual Android permission/app/channel state, local inbox vs Android delivery, transactional dedup, refresh-based weather alerts labeled truthfully. |

Additional source fixes: direct NVIDIA empty/reasoning-only result no longer
recorded as success; HTTP 504/socket timeout classified consistently; legacy
subscription-backed provider cannot receive ordinary NVIDIA key or block setup;
separate precise GPS request for field measurement and valid polygon required
before transferring area to calculators; new saved observation photos are
durable sanitized app-private copies with failed/cancelled save cleanup. Existing
records and legacy images are retained. No new dangerous permission or storage
scope; main Home style and navigation are retained. All draft and new-note
changes are subject to compile and runtime acceptance.

## Permission checks

The first-launch flow: language → optional name → notification → approximate
weather location/manual town → camera → photo/document picker → battery →
independent public OSM map consent → NVIDIA direct Save/Skip → summary and
Continue. Runtime grant count is separate from picker availability and key
saved/not verified. Optional legacy phone control and notification reader remain
in Settings, not normal first-launch choices. No background GPS or automatic
permission grants. Final summary is required before completing a fresh setup.
Existing successful setup must not be restarted.

## Data and external connections

| Feature / client | Data transmitted and scope | Status / offline behavior |
|---|---|---|
| NVIDIA catalog and chat / OpenAIProvider, NvidiaAutoRouting, NvidiaCatalogCache | Authenticated NVIDIA `/v1/models`, `/v1/chat/completions`; only compatible input, explicit selected photo strips EXIF/GPS before send | Dynamic actual catalog; brief same-connection cache; bounded fallback, auth/quota stop; live user key not tested. |
| NVIDIA media / CosmosMediaClient | Separate documented `https://ai.api.nvidia.com/v1/cosmos/nvidia/cosmos3-nano`, opt-in | Not interchangeable with text chat; no live quota or generated-output claim. |
| Home/Weather / WeatherRepository, OpenWeatherTransport | Public coarse town or rounded foreground area; HTTPS Open-Meteo forecast and public name search | Cached/stale label, manual town retained; previous endpoint connectivity checked, final device runtime pending. |
| Farm weather / ZeroCostApiService | Public selected town, Open-Meteo | Room cache and offline state; no background GPS. |
| Farm map / LiveMapScreen, PublicMapViewport | OSM public tile XYZ only when consent enabled; exact boundary stays local | Offline sketch, no cadastral/satellite guarantee; previous one tile fetched, another timed out. |
| Crop references / FarmPublicReference | Allowed public scientific name only, GBIF species match and Commons reference metadata | Licensed public image only if found/verified; Google images is a browser URL, not scraped/live embedded result. |
| Schemes / FarmSchemeGuide, ExtraScreens | Official scheme/directory links on user tap | No live open/expired feed or fabricated deadline; date/source labels and honest unknown. |
| Mandi / eNAM, Agmarknet | Public portal links | No verified live price API, no invented prices. |
| GitHub / UpdateChecker | Public release info | Version display/update link; no forced install; latest runtime wiring to verify. |

Farm documents, photos, crop/diary/report, calculator and boundaries are
device-local using Room/DataStore/private storage. Host Room schema v41 and
Farm schema v2 use migration paths, not destructive fallback. Reopen tests exist;
complete historical upgrade matrix and physical-device checks remain pending.
Manual host WebDAV backup is not evidence of full farm backup.

## Validation policy

Run source review, independent cross-review, targeted and full relevant Gradle
JVM tests, actual Android instrumented tests, connection/recovery mocks, and final
stable build/startup UI evidence. Record actual counts and exact source/run.
The native workflow requires all test results and genuine route screenshot
files; do not weaken it. No mockup presented as device runtime evidence. A device
API matrix, actual user-key/model connectivity, verified scheme live feeds,
background alert scheduling, and full farm backup are not automatically proven
by code or by a successful APK build.

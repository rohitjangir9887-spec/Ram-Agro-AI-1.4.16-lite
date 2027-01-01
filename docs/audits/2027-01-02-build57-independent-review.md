# Independent Build57 release review

Review target: `8c087de6f399511ef882757df41af43e94c7b774`, PR #6 head `LastChat_dev`. Review checkout clean before isolated CI edits. This is a baseline independent review, not a report of the final candidate. Main target from owner is separate from current AGENTS development-branch instruction. PR body is stale Build55 material, not Build57 evidence.

## Source requirements actually read

Actual Library original is **109 pages**, 18,564,892 bytes, `Ram_Agro_AI_8_Hour_Chat_History_With_Photos.pdf`. Located same-size duplicate `(1).pdf`; no separate 101-page archive established. Read msg096 pp53–68, msg104 appendix pp95–104, msg109 appendix pp105–109, subsequent correction text msgs108–143 pp77–94. Original screenshots are not newly generated runtime evidence.

- Msg096: preserve main design, repair #1–5, true permission states, durable reviewed photos, bounded NVIDIA routing, maps/data persistence, 110MB deliverable, measured tests. Optional grants remain optional.
- Msg104: source-backed knowledge first; actual training separate and conditional; owner-only server credentials; real authenticated admin/gateway and durable DB; no fake production values; encrypted farm backup; explicit source/expiry; local tools if backend unavailable. Owner's MongoDB instruction takes precedence over the alternative PostgreSQL suggestion.
- Msg109: four sizes of the *same owned conversation*, non-modal sheet, explicit selected context, one request per send, hide does not cancel, no blind replay on process death. Critical sequence: Reports record → Hindi ask → minimize while streaming → Weather → Full Chat → review photo → follow-up → return. Opening a floating UI alone does not fulfill this.
- Later corrections: Back exit, unified permission UI, no automatic fake grants, bottom strip/insets, natural-farming detail, readable chat, notifications, single weather page, silent farmer motion, original Home identity.

## Independent CI evidence

| Exact source/run | Verified result | Artifact IDs |
|---|---|---|
| `d7b2647502bfd184e9a0bbca6664bfcfe7224119`, stable 53020515268 | build success; startup failure. Log says 18 ART tests, 4 `Boxing.boxBoolean` failures; 21 UI PASS/1 FAIL background-replies | startup18353767863, ARM6418354486181, tests18354861244 |
| `abbbc3e11c3a0cc38f7b8c814837101494e8c592`, stable53030548971 | build success; startup failure; 18 ART pass;21 UI PASS/1 FAIL background-replies | startup18357653508, ARM6418358123296, reports18358535966 |
| `1b4ba69f8cba5dee00c834fde02cd8c7335f3a46`, source build53177415038 | build success, startup failure. Independently downloaded XML962 JVM,0 failures/errors/skips: app696,ai150,common8,local-llm49,workspace6,speech13,tts40 | reports18418760142; ARM6418416994521; provenance18417549995; x8618417593066; instrumentation18417504997; mapping18418256169; startup18419196217 |
| `8c087de6...`, stable53184519816 | build skipped; reuses source run53177415038.19 ART pass.65 UI PASS/1 FAIL. Failure `Exact local question not entered`, stage farm-ai-draft. Process alive/no app crash in captured buffer is not Nothing OS verification | startup18420216500 |
| `8c087de6...`, Farm Tools53184524263 | native successful,26 instrumentation and19 genuine route PNGs. This is self-targeting test APK, not ARM64 install | farmtools-test-evidence18419222430 |

Reused binaries are source-equivalent to head: full git diff excluding workflow and `check-farm-ai-draft.py` is empty; the original build job is unchanged. Never label source APK as compiled from head. App changes in new integrated checkout require a fresh build.

Source ARM64 provenance: version57/1.4.16-lite,41,408,643 bytes, SHA256 `5826240d2c90960785efe42383348a61d79da95ba4df0ce7bebc6f366717592b`, debug cert SHA256 `62f770b1d3d1546b479e82febb05bd4d9d80fabb789cc459173f67bfca2fcdb9`. Different from older build signer; do not uninstall/clear data as workaround. Root must verify final re-signed APK and actual upgrade compatibility separately.

Downloaded x86 ZIP artifact18417593066 digest matches `3f66d540d559c7f06fb05658227ed7c5ab5c42c2715d9c8a7b56533822b2d80e`. Extracted APK SHA `e23d93b0a84e88ba61d872eb3b67d34ca27e68e67297500079fde374f223b447`.

## Coverage ledger: do not overclaim

| Requirement | Implemented/source evidence | Acceptance still required |
|---|---|---|
| #1 photo recovery | FarmAskHostActivity uses pending vision draft and bounded expiry; release19 ART includes real photo encoder/import test. | Rotation/process kill/missing-key return/explicit send once on real final app; no auto-upload; actual NVIDIA vision not proved. |
| #2 picker vs grant | DevicePermissionPrefs162 now actual picker-or-document capability, no `||true`; first-run flow has picker stage. | Physical provider cancel/success/missing handler and no unintended retention/upload. |
| #3 Skip/deny/recovery | CI Hindi first-install paths + independent permission parser controls pass; camera/location/key separate. | API28/32/33/36 and Nothing OS permission/reset/Settings return; no universal battery popup promise. |
| #4 weather busy | RamAgroPermissionWizard160 non-saveable busy flag;284–327 bounded owned foreground job/generation + finally clears/relinquishes claim. | Rotation/offline/late fix/manual-town protection and simultaneous Home/Weather. |
| #5 map/battery/notification | Independent map consent/battery screens and background-replies gate now pass in57, unlike old run. | Actual receipt of notification; disabled app/channel; duplicate/stale/opt-out controls; battery state is not delivery proof. |
| Update app | New AppReleaseChecker + AppReleaseForegroundEffect called RouteActivity767; About manual update/history passes. Legacy UpdateDialog unused is not absence of integration. | Opt-in foreground only, new version response/outage/rate cap/official link via controlled test. |
| UI/weather | All unified Weather sections traversed on source57 CI, original Home preservation stated. | Native screenshot review with real fixture data and animations enabled; no radar connection claim. CI uses animations disabled. |
| Context/floating | Actual farm-ai-draft gate remains failed at reviewed head. | Other agent fixing. Same-thread multiturm/media/background sequence of msg109 remains broader than text draft handoff. |
| Admin/server/data/training | backend README explicitly in-memory reference, no mounted HTTP, real auth/MFA/DB, Android managed mode or durable jobs.19 deterministic tests pass independently. | Full deployable server/admin and real data integrations unresolved, not implemented by fixture. No trained model claim. |
| Backup/upgrade | Existing local data schemas and guarded storage retained. | Complete encrypted farm export/restore and historical migration/restore matrix not established. |
| Physical crash | Source hardening and old/new emulator passes exist. | Original Nothing OS error cause unknown without redacted trace/exact installed version. Not fixed merely because emulator process alive. |

## Isolated CI patch

The scoped CI review changes only two workflows + direct-command checker + new pure reuse-policy checker. No contextual farm-draft script, app code, release optimization, or optional grants changed.

1. Add LastChat_dev to stable push trigger so authorized development commits get exact fresh CI before final main delivery.
2. Before reuse, compare complete top-level workflow header and exact build job. Prior blanket workflow exclusion allowed changed SDK/Gradle init/signing/test build commands to reuse old binaries. New guard conservatively requests a fresh build on global/build changes; mode/startup-only tests may still reuse identical code/build settings.
3. Replace Element truthiness predicate in direct-app receipt checker (observed deprecation warning) with explicit Boolean; preserve exact receipt root for capture. Add positive and six negative fixtures, no empty/foreign/hidden/wrong receipt success.
4. Include new FarmTalkMotionTest and FarmShortcutPreferencesTest in selected stable JVM suite.
5. Farm Android expected count26→30 at parent's request:26 existing +1 contextual composer test +3 identity tests; runner has no class filter so all are discovered.19 PNG checks remain unchanged. Confirm actual integrated test count before CI.

Independent local checks run: parser fixtures (positive and negative), reuse-policy fixtures, bash syntax, git diff whitespace, backend19 tests. No new Gradle/device pass claimed by this reviewer.

## Eight distinct acceptance rounds (plan, not eight completed passes)

1. **Provenance/build**: record exact commit/dirty files/variant; fresh compile/JVM/backend/lint and minified release; inspect ARM64 size, manifest, cert, hash, version; expected failure/skip counts zero. Match instrumentation APK and source.
2. **Fresh optional setup**: separate clean disposable profiles, Hindi/English; all Skip/denial paths, actual camera/location prompts, master GPS off, picker cancel, map consent off/on/off, battery Settings fallback, resume real states; cold reopen without repeated onboarding. No user-phone data clearing.
3. **Motion/layout/lifecycle**: animations ON on320dp/360dp/tablet/landscape,200% text, IME and gesture/3-button nav; mascot actually advances frames; sheet/bubble/minimize/back; reduced motion/battery saver pauses; rotation/process recreation. Save continuous video+screens.
4. **Local persistence**: test-owned farm/diary/report/calc/map records survive edits/back/restart; report selection stable IDs; Save/Cancel/confirmed-delete; upgrade with actual predecessor signer; export/restore wrong password/damaged/duplicates/low space only where implemented.
5. **AI/photo/context**: no-key exact editable unsent fallback; selected crop/part/OCR photo survives config; explicit consent/send once; mock401/429/5xx/stall/empty/reasoning-only/partial/cancel; no text-only downgrade. Run archive critical same-thread Reports→Weather→full-chat+photo sequence. Live inference only approved credentials/quota.
6. **Weather/maps/data**: same-name village/district confirmation, independent manual places, late GPS, stale cache, timezone/day roll, source outage, offline; all weather cards scroll, modeled soil labels, map zoom/pan/undo/redo/reopen; opt-out captures zero tile requests; missing mandi/radar/scheme data honestly unavailable.
7. **Alerts/background/security**: actual foreground/background completion notifications, disabled app/channel/opt-out/screen lock/reboot/Doze and stale/dedup; no delivery promise after force-stop. Cross-owner jobs/files/notifications/config denied against real service if available; otherwise blocked, not a fixture pass.
8. **Final end-to-end regression**: run every reachable page/action from Home, screenshots both languages, re-run every failure+negative control and tests on final exact source; real ARM64/OEM smoke if available; final signer-compatible upgrade and handoff manifest. Label candidate rather than final if mandatory checks blocked.

No inherited pass counts may stand in for any unexecuted round. UI stages are checks, not independent complete testing rounds. Keep issues#1–5 open until their actual acceptance is met.

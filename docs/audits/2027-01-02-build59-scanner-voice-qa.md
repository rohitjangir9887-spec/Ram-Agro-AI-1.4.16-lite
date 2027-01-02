# Build 59 — universal smart scanner, speech and visual references

Scope: today's owner prompts extend the existing GPS/weather Build59 work rather than replace the app. Base of the assembled working changes is d41efc2dfc542bcf9a25bffb74368ddca62e1a39 on LastChat_dev. The existing Natural Farming local, device-credential-protected lesson editor (and its tests) is preserved independently from the optional owner dashboard entry.

## Ordered acceptance checklist

| Order | Requirement | Implementation / evidence |
|---|---|---|
| 1 | Review all owner prompts, screenshots and actual code | Compare user updates and earlier staged weather/GPS/AI patch against actual base; no destructive rewrite. |
| 2 | Preserve Home UI2, mascot, icon, navigation, animation; keep user Natural Farming/editor | Original Home-scope static guard passes; four Natural Farming/editor sources/tests identical to d41efc2. |
| 3 | One shared public weather location, consent, cache, retry, background refresh/alerts | See Build59 30-scenario QA and regional-crop audit. Android execution pending. |
| 4 | Weather cards, direct navigation, day/night/rain and forecast borders | Home artwork scoped to explicitly selected cards; actual release UI smoke required. |
| 5 | Location and season relevant crop suggestions | Real geographically sourced town catalog and advisory profile, not fake forecasts. |
| 6 | Native AI chat and voice | Inline chat composer; genuine streaming, stop/hide, editable native Android SpeechRecognizer panel, optional installed offline TTS. No silent mic, no background microphone, no network speech without per-attempt review. |
| 7 | Universal local scanner | Existing CameraX/gallery, explicit AI action starts local-only capture-to-chat; original sanitized chat photo/receipt, separate ordinary attachments, unique scan/revision, recoverable WorkManager job, stop/retry, report review and saved report action. |
| 8 | AI overview and reference cards | Actual OCR/labels first; reviewed text-only isolated provider request mirrored back into original scan, no original photograph, prior answer kept for reviewed follow-up, optional TTS. Public-name GBIF/Wikimedia references via explicit request; matching photos carousel and licensed attribution; never claim semantic match from generic labels. Optional PlantNet BYOK only after separate one-photo review. |
| 9 | Security, admin and settings | Device-credential local scanner limits (timeout, retention, 3–6 public references), history scoped deletion, no fake remote admin role, strict photo receipt and provider gate. |
| 10 | Review round 1, correct defects | Inspection of accepted source: found and addressed local scan store read failures in chat, orphan/undo-safe history cleanup, scheduling wait before chat, stale voice manifest and runtime permission assertions. |
| 11 | Review round 2 and tests | Rerun exact compiled host logic and inspect final source/manifest/workflows; actual Android CI pending. |
| 12 | Install stable APK/manual page verification | Run exact branch CI Android35, all existing native routes/screenshots and new real OCR/voice UI fixtures. Physical phone and full Android 9–16 matrix not yet available. |
| 13 | Correct CI/device failures and deliver validated artifact | No release claim until both exact stable/farm workflow gates pass; preserve signing compatibility or disclose signer mismatch. |

## Real components and limits
- Bundled Google ML Kit Devanagari OCR 16.0.1 supports Latin + Devanagari; generic image labeling 17.0.9. No provider request fee and no initial model download requirement. Generic labels do not establish species, pests, crop disease, soil nutrients, dosage or safe treatment. Decoded pixels only; canonical owned attachment, bounded dimensions, sRGB, no input EXIF. Google ML Kit may collect SDK/device/usage and performance telemetry: https://developers.google.com/ml-kit/terms and https://developers.google.com/ml-kit/android-data-disclosure. The SDK/model is not an owner-trained or open-source crop model.
- Official plant identification optional: https://my.plantnet.org/pricing, https://my.plantnet.org/terms_of_use, https://my.plantnet.org/doc/api/identify. The free account quota reported by provider is 500 identifications/day; key necessary, user takes explicit consent for one sanitized plant photo sent to provider. No key bundled, default local only, no auto account, no retry storm, no automatic billing, no live key/provider test. JSON candidates and reference citations are actual provider fields; no guaranteed identity.
- Sources: https://www.gbif.org/developer/summary, https://commons.wikimedia.org/wiki/Commons:Licensing. Exact allowlisted name-only lookup, strict bounded thumbnail bytes and verified attribution; images are name-based, not visual embedding matches. Optional Android sharing when Lens is installed: https://developer.android.com/develop/ui/compose/sharing/send; https://support.google.com/websearch/answer/1325808. No undocumented Lens API, scraping, automatic public image upload or returned Lens-result claim.
- No verified commercial-redistributable crop-classifier weights + licensed calibrated reference corpus included. No invented species, confidence percentages or embeddings. MediaPipe Image Embedder can be evaluated later with a curated licensed corpus; model alone does not perform broad web similarity lookup.
- Android native dictation may use on-device recognition only where supported/installed; system recognizer requires user-reviewed attempt. Audio not stored by app or passed to NVIDIA. Native output is editable draft, not auto-send. Read-aloud uses installed offline voice only. Android service/voice availability varies.
- Existing NVIDIA optional text/vision modes use distinct review; provider may quota-limit or be unavailable. Text-only overview never sends photo, original chat context, farm records or device GPS; optional OCR/prior-answer snippets unchecked by default. No credential supplied for actual live endpoint verification.

## Results to measure on disposable Android device or CI
- Time capture-ready to chat/preview and local OCR/label duration measured; targets are not guarantees.
- Actual bilingual OCR with synthetic fixture; real camera/gallery, denied permission, offline and low-memory scenarios; wrong-chat/duplicates/cancel/retry/restart; exact report copy; private URI/gate; admin authentication and controls; installed offline speech/voice and real response.
- Verify permissions, signed package/ABI/size/alignment, no background microphone or GPS, and full baseline tests. A native UI fixture that checks editable voice text is not proof of physical speech recognition.
- Local shell lacks Android SDK/adb/KVM, so no physical-device or local runtime claim. CI Android35 tests and instrumented screenshots are actual execution when resulting logs exist; full physical OEM and signing-upgrade checks remain separate.

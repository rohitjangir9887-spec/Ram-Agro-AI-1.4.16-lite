# Build59 independent release/manual test review

Read the owner’s 2 January implementation prompt (30 scenarios), staged tree based on f617a6ad (new patches evolving). This is source/test inventory, not Build59 executed tests. Farm runner unfiltered, currently counts 32 @Test methods; CI gate was corrected to 32 during integration. Check final actual inventory before CI.

Legend: **ART Existing** = existing mandatory actual Android API35 smoke design, needs re-execution on final exact SHA; **Fixture** = deterministic JVM/Compose/isolated ART design, not physical-system acceptance; **Gap** = no actual acceptance evidence identified. No manual handset available in agent environment (only cloud listed, no adb/emulator in PATH, no /dev/kvm).

|#|Requested scenario|Existing/proposed evidence and gap|
|--:|---|---|
|1|Fresh install|ART existing Hindi permission workflow and English all-Skip, actual named Home/summary.|
|2|GPS granted|Fixture grant consent boundaries `InitialWeatherConsentStoreTest`; actual CI Hindi denies location; no true successful OS GPS path.|
|3|Approximate granted|Fixture accepted rounded weather fix; no actual approximate OS grant or provider test.|
|4|Precise granted|Fixture precise separate ledger in `Farm*` tests; typed map ART confirms no new permission on map entry, not successful precise capture.|
|5|Denied|ART existing actual OS location deny, verify ACCESS_COARSE_LOCATION=false; recoverable Skip; camera deny→allow.|
|6|Permanently denied|Fixture requested ledger branches; no actual two-denial Settings return case.|
|7|One-time|Gap actual `Only this time` grant+background expiry.|
|8|GPS disabled|Fixture provider denied/disabled/no provider; UI fallback disclosures; no explicit Android master switch disable/restore acceptance with saved town.|
|9|Internet disabled|WeatherRepositoryTest network error/cache fixtures; FarmForecastPrivacyTest persistent cache hydration; no actual system airplane/wifi/data off with cached app data.|
|10|Slow network|Fixture bounded concurrent providers timeout/cancel; delayed transport fixture and backoff; no actual throttled emulator run.|
|11|Restart|ART existing cold reopen in both first-run and Home; native record reopen tests. Add selected-town + cache continuity to loaded state.|
|12|Reboot|Gap actual device reboot and credential/storage/worker restore. WorkManager supported reschedule reason not observed.|
|13|Background refresh|WeatherBackgroundSyncTest registers unique periodic work with consent; Worker implementation and stale guards; need actual authenticated test-worker against deterministic transport, actual scheduled execution not demonstrated.|
|14|Battery saver|MotionPolicyTest+source pause; ART Settings review no exemption; no actual battery saver background refresh behavior.|
|15|Doze|Gap actual controlled idle/maintenance/recovery; no exact delivery promise.|
|16|Village change|WeatherRepositoryTest contradictory town, same-place revisions, stale write, consent revoke fixtures; actual picker only opens/cancels; no real town selection.|
|17|Saved farm change|FarmSharedWeatherPolicyTest independent town remains; map data local; need real selection switch preserving saved place.|
|18|Multiple saved farms|FarmSaveDurability/FarmReportIdentity ART test records and IDs; no full cross-page weather+multiple-farm selection sequence specified.|
|19|Location timeout|Fixture bounded deadline, cancellation, timeout/revoked never delivers stale fix; check nonblocking onboarding progress.|
|20|Weather API failure|Repository failure/cache/invalid data fixtures; no live external service requested by smoke.|
|21|429 rate limiting|New rateLimitPreventsImmediateRetriesAndNoNewLocationBypass fixture; actual service not hammered.|
|22|Revoke via Settings|Fixture revocation during fix, stop/cancel; actual OS revoke+saved cache recovery gap.|
|23|Return Settings|ART existing battery and app-info actual Settings foreground/Back; direct typed Settings launch; location-specific settings recovery gap.|
|24|Cached recovery|Repository tests no network on fresh cache, timestamp/failure, stale/wrong city rejection; native hydration fixture; no actual device cached Home→Weather fixture state.|
|25|Background consent revoked|WeatherBackgroundSyncTest old grant/write/post rejected, work cancellation; need UI off→on→off with known public test town and no live inference.|
|26|Duplicate worker prevention|Robolectric WorkManager real registry unique periodic request check; actual Android JobScheduler/reboot queue gap.|
|27|Notification delivery/dedup|FarmNoticeDeduplication ART reservation tests; ScheduledWeatherAlertPolicy category/quiet/freshness fixtures; actual OS delivery and duplicate suppression not yet verified.|
|28|Home & Weather consistency|New share repository coordinator tests; FarmSharedWeatherPolicyTest; direct canonical routing but smoke only drawer; add direct Home tap and loaded same-place snapshot UI assertions.|
|29|AI context/privacy|ART farm-ai-draft keyless unsent transfer + selected optional summary fixtures, photo review/consent tests; no actual live model/response language with shared authorized weather context.|
|30|Build58 upgrade no data loss|Gap actual upgrade: Build58 debug cert differs across runner builds. Can create disposable pair signed with same temporary cert for migration test only, never claim original user signer compatibility or distribute re-signed test APK. No uninstall/clear user data.|

## Safe immediate smoke additions

1. Right after `capture_named_scroll_section home-quick @farmer_quick @home` add guarded actual `View forecast` navigation: `tap_from @farmer_quick "View forecast" && show home-direct-weather @weather_home || die ...`; require no `@weather_picker`, verify Back→`@home` then restore Home scroll/current section. Add literal `View forecast` in tap_here allowlist **only** under `@farmer_quick` guard. Keep existing drawer Weather route and all current tests. `View forecast` is exact actual English UI label, not `See details` guessed from screenshot. Optionally prefer `home_weather_open` Compose semantics test for exact card. Test this on release, not merely checking existence of label. Monitor the 20-minute startup budget. Existing owner-dashboard stage is already strong: disconnected/MFA text, unique disabled secure browser button, verified Back. Do not open network portal.
2. Current external weather smoke captures no data deliberately. Do not seed production secret/config/cache or use real private GPS. Improve loaded consistency with test-only deterministic shared repository fixture: one public-town identifier, matching snapshot timestamp, same observed temp in Home and Weather and returning through Farm Tools. Change selected town while first response delayed and prove old response cannot overwrite. Airplane/offline fixture should keep saved last update + explicit stale label. Record fixture as Compose/JVM, not physical cache recovery. True release no-network/loaded UI would require a separate debuggable instrumentation fixture or approved public-town real request, neither needed to keep current startup gate safe.
3. After new background/settings UI lands, assert default-off status in keyless no-town smoke, unique controls and explanatory disabled or no-town state without toggling. No schedule created on default-off: compare `adb shell dumpsys jobscheduler` app target (not generic total job count; WorkManager other jobs allowed) if clear uniquely tagged state can be read, otherwise test worker registry fixture. Real opt-in/alerts should remain deterministic test-only, not schedule live traffic in CI.
4. Ensure `--tests me.rerere.rikkahub.weather.*` includes new WorkManager test; `work-testing:2.11.2` matches production version. All new Android tests discovered unfiltered; update exact count and preserve 19 distinct required real screenshots.

## Exact test limitations

No tool-visible attached user's Nothing phone. Cloud environment one managed computer; `test -c /dev/kvm` false. Prior TCG official boot failed. Do not fake run locally by changing CI environment guards. Use hosted GitHub emulator native gates and genuine screenshot review on exact commit. CI emulator `disable-animations:true`; actual visual animation frame runtime and reduced motion tests are distinct source/fixture evidence. State clearly that physical phone, Android API28–34/36, actual Doze/reboot/background deliveries, signed upgrade, full shared-location all-page live paths not yet proven.

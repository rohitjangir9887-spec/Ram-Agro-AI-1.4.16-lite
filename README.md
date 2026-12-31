# Ram Agro AI (`1.4.16-lite`)

**Ram Agro AI** is a lightweight, agriculture-first Android AI assistant built with **Kotlin** and **Jetpack Compose**, maintained by **Rohit Jangir** (`rohitjangir9887-spec`), India.

## Highlights

- **Agriculture-First Home & UI:** Farmer greeting mascot, AGRO AI profile, light & AMOLED dark themes, bilingual Hindi/English support, and consolidated native Farm Tools.
- **NVIDIA NIM Automatic Model Router:** Masked in-app API key storage, connection-revision guarded health checks, fast catalog caching, capability-aware text/vision routing, and safe Hinglish media handling.
- **Smart Weather & Foreground Location:** Opt-in coarse location, Open-Meteo forecasts with offline cache labeling, sunrise/sunset arc, humidity, wind, rain, and agricultural insights.
- **Native Farm Map & Records:** OpenStreetMap online tiles with attribution, clearly labeled offline sketch fallback, geodesic area validation, plots/diary/reports persistence via Room & DataStore.
- **Crop Scanner & Public References:** Camera/gallery crop photo picker with EXIF/GPS stripping, symptom guide, and clearly labeled public ICAR/KVK/IMD/PM-KISAN/eNAM/Raj Kisan links.

> **Disclaimer:** Ram Agro AI is an independent community project and is **not** affiliated with or endorsed by the Government of India or any state government.

## App UI gallery

**Latest native recheck (31 Dec):** [source 9577bc68](https://github.com/rohitjangir9887-spec/Ram-Agro-AI-1.4.16-lite/commit/9577bc682ebca8d9795c77cfdd191a894bdc4af2), [CI run 52983134285](https://github.com/rohitjangir9887-spec/Ram-Agro-AI-1.4.16-lite/actions/runs/52983134285) passed 108 JVM and 13 Android emulator tests. All 19 captured PNGs are byte-for-byte identical to the existing `edb43075` gallery below, so no duplicate images are stored. Evidence ZIP SHA-256: `c3368edb1a969b2082bae03c58e923771b38c0ccfe8ee3c77c1e3db7dd24ec79`. This confirms native Farm Tools only; not the full host Home UI or final APK.

Native Farm Tools Android emulator screenshots first captured from source commit [edb43075](https://github.com/rohitjangir9887-spec/Ram-Agro-AI-1.4.16-lite/commit/edb430753956ec67e2251f8250ae5c60fe416583). Hindi test fixtures at 320 × 640 px; not live user data, host chat UI, or design mockups. [View all 19 verified captures](docs/screenshots/edb43075/README.md). Source-matched [CI run](https://github.com/rohitjangir9887-spec/Ram-Agro-AI-1.4.16-lite/actions/runs/52977198677): 102 unit tests and 12 Android instrumentation tests passed.

| Farm Home | Crop Scanner | Agricultural Tools |
| --- | --- | --- |
| <img src="docs/screenshots/edb43075/farm/home.png" width="220" alt="Farm home emulator screenshot"> | <img src="docs/screenshots/edb43075/farm/scanner.png" width="220" alt="Crop scanner emulator screenshot"> | <img src="docs/screenshots/edb43075/farm/services.png" width="220" alt="Farm tools emulator screenshot"> |

### Earlier gallery (6fd8b022)

Native Farm Tools Android emulator screenshots from source commit [6fd8b022](https://github.com/rohitjangir9887-spec/Ram-Agro-AI-1.4.16-lite/commit/6fd8b0229f4733ef09d02db06fa337e015c19026). Hindi test fixtures at 320 × 640 px; not live user data, host chat UI, or design mockups. [View all 19 verified captures](docs/screenshots/6fd8b022/README.md). Source-matched [CI run](https://github.com/rohitjangir9887-spec/Ram-Agro-AI-1.4.16-lite/actions/runs/52971785283): 97 unit tests and 11 Android instrumentation tests passed.

| Farm Home | Crop Scanner | Agricultural Tools |
| --- | --- | --- |
| <img src="docs/screenshots/6fd8b022/farm/home.png" width="220" alt="Farm home emulator screenshot"> | <img src="docs/screenshots/6fd8b022/farm/scanner.png" width="220" alt="Crop scanner emulator screenshot"> | <img src="docs/screenshots/6fd8b022/farm/services.png" width="220" alt="Farm tools emulator screenshot"> |

### Previous gallery

Native Android test screenshots captured on source commit [32a47592](https://github.com/rohitjangir9887-spec/Ram-Agro-AI-1.4.16-lite/commit/32a47592a90bbe3ec0883523f363d579c02ea77a). Test fixtures, not live user data. [View all 20 verified farm screens](docs/screenshots/32a47592/README.md).

| Farm Home | Crop Scanner | Agricultural Tools |
| --- | --- | --- |
| <img src="docs/screenshots/32a47592/farm/home.png" width="220" alt="Farm home emulator screenshot"> | <img src="docs/screenshots/32a47592/farm/scanner.png" width="220" alt="Crop scanner emulator screenshot"> | <img src="docs/screenshots/32a47592/farm/services.png" width="220" alt="Farm tools emulator screenshot"> |

## Build & Validation

```bash
cd web-ui && npm ci && npm run build && cd ..
./gradlew :app:assembleStableRelease
```

CI workflows run unit tests, ART runtime regressions, ARM64 APK size checks (~37.7 MB minified), and Android emulator UI smoke tests on GitHub Actions.

## License & Attribution

Licensed under the **GNU Affero General Public License v3.0 (AGPL-3.0)** — see [`LICENSE`](LICENSE) (preserved unmodified) and [`NOTICE.md`](NOTICE.md).

- **Modifications (Ram Agro AI):** Copyright (C) 2026 **Rohit Jangir** (`rohitjangir9887-spec`), India.
- **Upstream Projects:** [LastChat](https://github.com/Cocolalilal/LastChat) and [RikkaHub](https://github.com/re-ovo/RikkaHub).
- **Data Sources:** © OpenStreetMap contributors · Open-Meteo · ICAR public references.

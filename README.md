# Ram Agro AI (`1.4.16-lite`)

**Ram Agro AI** is a lightweight, agriculture-first Android AI assistant built with **Kotlin** and **Jetpack Compose**, maintained by **Rohit Jangir** (`rohitjangir9887-spec`), India.

## Highlights

- **Agriculture-First Home & UI:** Farmer greeting mascot, Generical animated avatar, light & AMOLED dark themes, bilingual Hindi/English support, and 23 native Farm Tools screens.
- **NVIDIA NIM Automatic Model Router:** Masked in-app API key storage, connection-revision guarded health checks, fast catalog caching, capability-aware text/vision routing, and safe Hinglish media handling.
- **Smart Weather & Foreground Location:** Opt-in coarse location, Open-Meteo forecasts with offline cache labeling, sunrise/sunset arc, humidity, wind, rain, and agricultural insights.
- **Native Farm Map & Records:** OpenStreetMap online tiles with attribution, clearly labeled offline sketch fallback, geodesic area validation, plots/diary/reports persistence via Room & DataStore.
- **Crop Scanner & Public References:** Camera/gallery crop photo picker with EXIF/GPS stripping, symptom guide, and clearly labeled public ICAR/KVK/IMD/PM-KISAN/eNAM/Raj Kisan links.

> **Disclaimer:** Ram Agro AI is an independent community project and is **not** affiliated with or endorsed by the Government of India or any state government.

## App UI gallery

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

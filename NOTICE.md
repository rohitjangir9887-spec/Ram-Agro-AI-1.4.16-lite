# NOTICE — Ram Agro AI

**Ram Agro AI** (`1.4.16-lite`, Android agriculture-first AI assistant) is a modified derivative work built and maintained by:

- **Maintainer / Modification Author:** Rohit Jangir (`rohitjangir9887-spec`), India
- **Repository:** https://github.com/rohitjangir9887-spec/Ram-Agro-AI-1.4.16-lite (branch: `main`)
- **Modifications Copyright:** Copyright (C) 2026 Rohit Jangir — licensed under GNU AGPL v3.0

## Upstream Software & License Compliance

This project preserves the original [`LICENSE`](LICENSE) (GNU Affero General Public License v3.0 and Segmented Dual Licensing notice) unmodified and credits upstream open-source projects:

- **LastChat:** https://github.com/Cocolalilal/LastChat
- **RikkaHub:** https://github.com/re-ovo/RikkaHub (`re_dev@qq.com`)
- **LavenderPhotos** (image cropper base): https://github.com/kaii-lb/LavenderPhotos

## Public Data Sources & Attribution

- **Maps:** Map tiles © [OpenStreetMap](https://www.openstreetmap.org/copyright) contributors (offline sketch fallback is clearly labeled non-survey-grade).
- **Weather:** Forecast data from [Open-Meteo](https://open-meteo.com/) (non-official public API; IMD warnings link to https://mausam.imd.gov.in/).
- **Agricultural References:** Publicly linked portals include ICAR (https://icar.org.in/), PM-KISAN (https://pmkisan.gov.in/), eNAM (https://enam.gov.in/), and Raj Kisan Sathi (https://rajkisan.rajasthan.gov.in/). Ram Agro AI is an independent community project and is **not** affiliated with or endorsed by the Government of India or any state government.

## Consolidated License and Copyright Inventory

This is the project-wide index for licenses and data attribution. It does not replace the full license texts, component copyright notices, or provider terms.

| Component or material | License / rights notice | Source in this repository or upstream |
| --- | --- | --- |
| Ram Agro AI original contributions and modifications | Copyright (C) 2026 Rohit Jangir; GNU AGPL v3.0 | [LICENSE](LICENSE) |
| LastChat and RikkaHub derivative code | Original upstream licenses and copyright notices retained | [LastChat](https://github.com/Cocolalilal/LastChat), [RikkaHub](https://github.com/re-ovo/RikkaHub) |
| LavenderPhotos image cropper base | Upstream copyright and applicable license retained; consult upstream for terms | [LavenderPhotos](https://github.com/kaii-lb/LavenderPhotos) |
| MuPDF Java bindings | Copyright (C) Artifex Software, Inc.; GNU Affero General Public License as stated in source headers | [MuPDF source](document/src/main/java/com/artifex/mupdf/fitz) |
| Gradle wrapper | Apache License, Version 2.0 | [gradlew](gradlew), [gradlew.bat](gradlew.bat) |
| Google Sans Code font | Copyright 2025 The Google Sans Code Project Authors; SIL Open Font License 1.1 | [font](app/src/main/res/font/google_sans_code.ttf), [OFL](https://openfontlicense.org/) |
| Google Sans Flex font | Copyright 2015 Google LLC; SIL Open Font License 1.1 | [font](app/src/main/res/font/google_sans_flex.ttf), [OFL](https://openfontlicense.org/) |
| Offline settlement directory | GeoNames, CC BY 4.0; derived public settlement centres | [Data notice](farmtools/src/main/res/raw/farm_public_data_attribution.txt) |
| Commons Suncalc 3.11 lunar calculations | Copyright Richard "Shred" Körber; Apache License 2.0 | [Project](https://github.com/shred/commons-suncalc), [APK license copy](app/src/main/assets/licenses/commons-suncalc-3.11.txt) |
| Weather forecast data | Open-Meteo, CC BY 4.0; hosted API terms and limits apply | [Weather terms](docs/weather-data.md), [Data notice](farmtools/src/main/res/raw/farm_public_data_attribution.txt) |
| Online maps | © OpenStreetMap contributors; applicable data and tile usage terms | [OpenStreetMap copyright](https://www.openstreetmap.org/copyright) |
| Optional Hindi speech model | Henil1/indic-lekhan, CC BY 4.0, as documented | [Local voice packs](docs/local-live-voice-packs.md) |
| Optional English keyword spotting weights | Apache License 2.0, as documented for the pinned Sherpa-ONNX archive | [Live voice](docs/live-voice.md) |

The font binaries include their OFL license metadata. The separate complete OFL redistribution notices and any remaining transitive dependency licenses should be checked as part of the release license audit. This index is a source audit, not certification of every packaged dependency.

## Government and Public Agricultural Reference Index

| Official reference | Purpose |
| --- | --- |
| [ICAR](https://icar.org.in/) | Agricultural research and public farmer references |
| [India Meteorological Department](https://mausam.imd.gov.in/) | Official weather warnings and advisories |
| [PM-KISAN](https://pmkisan.gov.in/) | Official scheme information |
| [eNAM](https://enam.gov.in/) | Agricultural market information |
| [Raj Kisan Sathi](https://rajkisan.rajasthan.gov.in/) | Rajasthan agricultural services |

These are public reference links, not a claim of government affiliation or a guarantee of permission to redistribute every dataset. Any imported government dataset must be checked for its specific license, attribution, update date, and reuse conditions. Live API data is only described as live after a successful retrieval; links alone do not constitute a verified live feed.

Further details: [Farm tools public data](docs/farm-tools/public-data.md), [Farm tools documentation](docs/farm-tools/README.md), [Weather data](docs/weather-data.md).

## Revision History and Current Distribution

- Repointed runtime update checks (`UpdateChecker.kt`) and model/icon catalog URLs (`ModelCatalog.kt`, `AIIcon.kt`, `WebApi.kt`) from upstream `Cocolalilal/LastChat` to `rohitjangir9887-spec/LastChat-new-rohit-` (historical change; legacy icon matchers are retained for backward compatibility).
- Current Ram Agro AI 1.4.16-lite source, update checks and catalog are hosted at the repository listed above. All upstream license notices and credits are preserved.
- Updated `setting_page_share_text` across all 7 localized `strings.xml` files from `rikka-ai.com` to this repository.
- Updated `README.md`, added this `NOTICE.md`, bumped `versionCode` to `51`, and renamed APK output files to `RamAgroAI_1.4.16-lite_*.apk`.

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

## Revision History and Current Distribution

- Repointed runtime update checks (`UpdateChecker.kt`) and model/icon catalog URLs (`ModelCatalog.kt`, `AIIcon.kt`, `WebApi.kt`) from upstream `Cocolalilal/LastChat` to `rohitjangir9887-spec/LastChat-new-rohit-` (historical change; legacy icon matchers are retained for backward compatibility).
- Current Ram Agro AI 1.4.16-lite source, update checks and catalog are hosted at the repository listed above. All upstream license notices and credits are preserved.
- Updated `setting_page_share_text` across all 7 localized `strings.xml` files from `rikka-ai.com` to this repository.
- Updated `README.md`, added this `NOTICE.md`, bumped `versionCode` to `51`, and renamed APK output files to `RamAgroAI_1.4.16-lite_*.apk`.

# Agriculture AI knowledge and validation sources

Ram Agro AI uses NVIDIA NIM hosted inference, source-linked local agricultural reference cards and capability-aware routing. This is grounded inference, **not model-weight training**. No private farmer image, precise location, diary or API key is uploaded to public reference services. Public plant-name image enrichment requires the separate reviewed scan consent and a verified scientific name. Reference photos are not diagnostic confirmation.

| Source | Recommended use | License / limits to verify before reuse |
| --- | --- | --- |
| [PlantVillage](https://github.com/spMohanty/PlantVillage-Dataset) · [Dataset](https://huggingface.co/datasets/mohanty/PlantVillage) | 54,306 controlled leaf images; offline disease-model evaluation | CC BY-SA 3.0; controlled backgrounds differ from field photos; verify model and redistribution obligations. |
| [PlantDoc](https://github.com/pratikkayal/PlantDoc-Dataset) · [Detection annotations](https://github.com/pratikkayal/PlantDoc-Object-Detection-Dataset) | In-field crop disease and localization QA | CC BY 4.0 repository; verify individual image provenance and reuse rights before bundling. |
| [PlantCLEF](https://www.imageclef.org/PlantCLEF2025) | Plant identification evaluation, not guaranteed diagnosis | Competition-specific data terms; check each edition and commercial permission. |
| [iNaturalist Open Data](https://github.com/inaturalist/inaturalist-open-data) | Taxonomic reference and evaluation | Licenses vary by photo; use individually verified permitted images with attribution. |
| [GBIF API](https://techdocs.gbif.org/en/openapi/) · [pygbif](https://github.com/gbif/pygbif) | Public taxonomy/occurrence verification | Media and occurrence data have distinct licenses; do not send private field data. |
| [FAO AGROVOC](https://www.fao.org/agrovoc/) | Agricultural terminology and synonyms | Check language-specific reuse terms, especially Hindi. |
| [ICAR Farmers Corner](https://icar.gov.in/en/farmers-corner/) | Official agricultural guidance and KVK advice | Link to official guidance; check reproduction permissions; do not claim official endorsement. |
| [IP102](https://github.com/xpwu95/IP102) · [PlantSeg](https://github.com/tqwei05/PlantSeg) | Potential pest/lesion research benchmarks | Exact provenance and reuse terms not established; research references only, not bundled. |

The app keeps data small and uses targeted local authored knowledge, not a huge image dataset bundled into the APK. Before claiming a vision diagnosis, evaluate on consented, rights-cleared distinct Indian field photos; report uncertain candidates and recommend regional expert verification. Never infer exact pesticide doses or official outbreak status from an AI photo alone.

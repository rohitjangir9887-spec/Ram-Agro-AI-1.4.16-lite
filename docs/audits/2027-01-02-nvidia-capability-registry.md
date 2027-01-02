# Restricted NVIDIA model capability inventory — 2 January 2027

Base: `01ccebd5c846ed912b60877a4794f3aef614ff4a`.

This is an official public catalogue/schema review, **not** an authenticated inference test or proof of production entitlement. The application has an existing encrypted NVIDIA credential and Automatic provider; this change adds a single typed registry of the requested deployments, not another API key store, cloud provider or chat system. The existing account-scoped routing and health checks must prove actual compatibility; a listed model is not necessarily working. No authenticated key was available to the build helper; no fresh account request, quota consumed, or latency measured.

## Requested models (exact selector)

| NVIDIA selector (prefix all rows with `nvidia/`) | Capability / documented route | Public free endpoint | Runtime status in this change |
|---|---|---|---|
| [nemotron-3.5-bolt-e4b](https://build.nvidia.com/nvidia/nemotron-3.5-bolt-e4b) | Text chat / chat completions | Advertised trial | Candidate only after account discovery / applicable verification |
| [nemotron-3.5-super-vl-120b-a12b](https://build.nvidia.com/nvidia/nemotron-3.5-super-vl-120b-a12b) | Text/image/video / chat completions | Advertised trial | Candidate only after verification |
| [nemotron-3-ultra-550b-a55b](https://build.nvidia.com/nvidia/nemotron-3-ultra-550b-a55b) | Text complex reasoning / chat completions | Advertised trial | Candidate only after verification |
| [nemotron-3.5-decision-8b](https://build.nvidia.com/nvidia/nemotron-3.5-decision-8b) | Typed classification / systemone | Advertised trial | Disabled specialty adapter; local task classification |
| [nemotron-3.5-lightning-30b-a3b](https://build.nvidia.com/nvidia/nemotron-3.5-lightning-30b-a3b) | Text chat / chat completions | Advertised trial | Candidate only after verification |
| [nemotron-3-nano-omni-30b-a3b-reasoning](https://build.nvidia.com/nvidia/nemotron-3-nano-omni-30b-a3b-reasoning) | Text/image/video/audio / chat completions | Advertised trial | Candidate only after verification |
| [nemotron-3.5-parse](https://build.nvidia.com/nvidia/nemotron-3.5-parse) | Document page extraction / parse | Not available | Disabled; explicit on-device OCR |
| [nemotron-3.5-embed-1b](https://build.nvidia.com/nvidia/nemotron-3_5-embed-1b) | Document embedding / embeddings | Not available | Disabled; no hosted image matching |
| [nemotron-3.5-embed-8b](https://build.nvidia.com/nvidia/nemotron-3_5-embed-8b) | Document embedding / embeddings | Not available | Disabled; no incompatible vector mixing |
| [nemotron-3.5-rerank-1b](https://build.nvidia.com/nvidia/nemotron-3_5-rerank-1b) | Document passages / reranking | Not available | Disabled |
| [nemotron-3.5-rerank-8b](https://build.nvidia.com/nvidia/nemotron-3_5-rerank-8b) | Document passages / reranking | Not available | Disabled |
| [nemotron-3.5-content-safety](https://build.nvidia.com/nvidia/nemotron-3.5-content-safety) | Text/image moderation | Deprecated | Disabled |
| [llama-3.1-nemotron-safety-guard-8b-v3](https://build.nvidia.com/nvidia/llama-3_1-nemotron-safety-guard-8b-v3) | Text moderation / dedicated parsing over chat completions | Advertised trial | Disabled specialty adapter; labels not farmer answers |
| [nemotron-3-embed-1b](https://build.nvidia.com/nvidia/nemotron-3-embed-1b) | Legacy text embedding / embeddings | Deprecated | Disabled |

Seven advertised trial, five explicitly unavailable as free hosted endpoints, two deprecated. Official Build pages display documentation even when the bottom availability badge says unavailable. Inspect the current badge and actual authenticated endpoint, not just the prototype sample. Bolt API reference discusses a staging-prefix variation; do not invent a fallback selector, use only exact IDs discovered and verified with that account. For current request contracts see the [Decision API](https://build.nvidia.com/nvidia/nemotron-3.5-decision-8b/apireference), [Parse multipart schema](https://docs.api.nvidia.com/nim/reference/nvidia-nemotron-3_5-parse-infer), [Embed1B schema](https://docs.api.nvidia.com/nim/reference/nvidia-nemotron-3_5-embed-1b-infer), [Embed8B schema](https://docs.api.nvidia.com/nim/reference/nvidia-nemotron-3_5-embed-8b-infer), [Rerank1B schema](https://build.nvidia.com/nvidia/nemotron-3_5-rerank-1b/apireference), and [Rerank8B schema](https://docs.api.nvidia.com/nim/reference/nvidia-nemotron-3_5-rerank-8b-infer).

The 3.5 Embedders are designed/evaluated for document retrieval and accept images in passage/indexing mode, with text queries. They do not provide a licensed agriculture corpus nor proven image-to-image crop reference retrieval. A vector index must track its model and version; neither cross-model comparison nor a related taxon's downloaded reference image establishes an exact visual match.

## Cost, access, privacy

[NVIDIA API Trial Terms](https://assets.ngc.nvidia.com/products/api-catalog/legal/NVIDIA%20API%20Trial%20Terms%20of%20Service.pdf), sections 1.2–1.4: hosted trial is restricted to evaluation, not production; a separate entitlement/subscription is necessary for production. The free endpoint badge is not an unlimited quota or license for a public commercial deployment. Account and model-tier limits vary; without approved production terms the developer prototype must remain limited to permitted internal testing. No subscription/billing enabled. The model-weight license does not determine hosted-service permission. Sections 2.6, 3.3 and 4.3 also restrict confidential/personal data and permit content collection and security monitoring. Use synthetic or expressly permitted, non-sensitive inputs for tests; never send GPS, user records, credentials, private diary, unreviewed farm photo or identifiable personal data. For a real farmer production deployment, separate documented terms and data-handling approval are required.

## Validation status

The registry unit tests check exact count, model IDs, capability split, endpoint routing, special-case moderation blocking and media restrictions. They do not call the cloud and are not a live model health or latency report. Actual NVIDIA outputs, per-modality five-run success, account rate limits and P50/P95 are not verified from this environment. Existing CI, a valid user-controlled account test and relevant terms remain required. There is no substitute of fake health values or mock production report.

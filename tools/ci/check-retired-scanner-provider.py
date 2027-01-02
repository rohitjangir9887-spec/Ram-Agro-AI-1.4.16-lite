"""Release regression guard for retired scanner upload path and evidence presentation."""
from pathlib import Path
import re

ROOT = Path(__file__).resolve().parents[2]
# Scope to runtime source, not historical QA records or user data. The only allowed
# old provider string is the exact encrypted credential slot being retired.
runtime_paths = [
    "app/src/main", "farmtools/src/main", "ai/src", "search/src",
    "web-ui/app", "admin-web", "backend",
]
suffixes = {".kt", ".java", ".xml", ".js", ".ts", ".tsx", ".py", ".html", ".json", ".kts"}
retired = re.compile(r"plantnet|pl@ntnet", re.IGNORECASE)
legacy_slot = "plantnet_api_key_v1"
secure_store = ROOT / "app/src/main/java/me/rerere/rikkahub/data/datastore/SecureStore.kt"
for part in runtime_paths:
    for path in (ROOT / part).rglob("*"):
        if not path.is_file() or path.suffix not in suffixes or "test" in path.parts or "tests" in path.parts:
            continue
        assert not retired.search(path.name), f"Retired provider runtime file: {path.relative_to(ROOT)}"
        text = path.read_text(encoding="utf-8")
        if path == secure_store:
            assert text.count(legacy_slot) == 1
            text = text.replace(legacy_slot, "")
        assert not retired.search(text), f"Retired provider runtime reference: {path.relative_to(ROOT)}"
card = (ROOT / "app/src/main/java/me/rerere/rikkahub/ui/pages/chat/SmartScanChatCard.kt").read_text(encoding="utf-8")
ordered = ["smart_scan_photo_ai_review", "SmartScanTextReview(scan)", "PublicTaxonReferencePicker(!en)", "SmartScanOcrEvidence(scan.ocrText, en)"]
positions = [card.index(marker) for marker in ordered]
assert positions == sorted(positions), "AI and public reference controls must precede OCR"
assert 'else Text(scan.ocrText' not in card
assert 'if (expanded) AlertDialog(' in card
assert 'mutableStateOf(false)' in card[card.index("internal fun SmartScanOcrEvidence"):card.index("if (expanded) AlertDialog(")]
vision = (ROOT / "farmtools/src/main/java/com/ramagro/ai/FarmLocalVision.kt").read_text(encoding="utf-8")
worker = (ROOT / "app/src/main/java/me/rerere/rikkahub/service/scanner/SmartScanWorker.kt").read_text(encoding="utf-8")
assert "mode: FarmLocalVisionMode = FarmLocalVisionMode.VisualOnly" in vision
assert "if (!readText) null else safe" in vision
assert "if (ocrOnly) FarmLocalVisionMode.OcrOnly else FarmLocalVisionMode.VisualOnly" in worker
assert "smart_scan_ocr_request" in card
assert "store.ocrInput(job)" in worker and "currentCoroutineContext().ensureActive()" in worker
jobs = (ROOT / "app/src/main/java/me/rerere/rikkahub/service/scanner/SmartScanJobs.kt").read_text(encoding="utf-8")
ocr_input = jobs[jobs.index("internal suspend fun ocrInput"):jobs.index("internal suspend fun finish(job")]
assert ocr_input.count("SmartScanPolicy.currentOcrClaim") == 2 and "receipt(current)" in ocr_input
print("Retired provider absent; visual-only default, separate explicit OCR, AI/references precede OCR")

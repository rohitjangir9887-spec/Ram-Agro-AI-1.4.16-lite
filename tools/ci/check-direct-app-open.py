"""Tap the actual typed-chat entry point, on the project's disposable API 35 CI emulator only."""
import os
import pathlib
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

APP = "lastchat.rikkafork.cocolal"
SETTINGS = "com.android.settings"
PROMPT = "open android settings"
RECEIPT = "Opening Android Settings on your phone."
if sys.argv[1:] == ["--self-test"]:
    # Extract only pure selector functions. The emulator entry point must never
    # run while exercising parser fixtures on the host.
    import ast
    module = ast.parse(pathlib.Path(__file__).read_text())
    names = {"center", "local_nodes", "has_receipt"}
    selected = ast.Module(body=[node for node in module.body
                               if isinstance(node, ast.FunctionDef) and node.name in names], type_ignores=[])
    scope = {"re": re, "APP": APP}
    exec(compile(selected, __file__, "exec"), scope)
    def fixture(prompt=PROMPT, receipt=RECEIPT, package=APP, visible="true"):
        root = ET.Element("hierarchy")
        for value in (prompt, receipt):
            ET.SubElement(root, "node", {"text": value, "package": package,
                "enabled": "true", "visible-to-user": visible, "bounds": "[0,0][100,100]"})
        return root
    has_receipt = scope["has_receipt"]
    assert has_receipt(fixture(), PROMPT, RECEIPT) is True
    assert has_receipt(fixture(receipt="Open: Settings"), PROMPT, RECEIPT) is False
    assert has_receipt(fixture(prompt="another question"), PROMPT, RECEIPT) is False
    assert has_receipt(fixture(package=SETTINGS), PROMPT, RECEIPT) is False
    assert has_receipt(fixture(visible="false"), PROMPT, RECEIPT) is False
    assert has_receipt(None, PROMPT, RECEIPT) is False
    assert has_receipt(ET.Element("hierarchy"), PROMPT, RECEIPT) is False
    print("PASS: direct command receipt positive + six negative selector fixtures")
    raise SystemExit(0)

SERIAL, package, dest = sys.argv[1:]
if not (os.getenv("GITHUB_ACTIONS") == "true" and os.getenv("RUNNER_OS") == "Linux"
        and re.fullmatch(r"emulator-[0-9]+", SERIAL) and package == APP):
    raise SystemExit("Refusing to operate outside the stable disposable GitHub CI emulator")
out = pathlib.Path(dest)
out.mkdir(parents=True, exist_ok=True)

def adb(*args, binary=False):
    data = subprocess.check_output(["adb", "-s", SERIAL, *args], timeout=22)
    return data if binary else data.decode("utf-8", "replace").strip()

def top(pkg):
    text = adb("shell", "dumpsys", "activity", "activities")
    return any(re.search(r"\b(?:topResumedActivity|mResumedActivity)\s*[:=].*?\b" +
                         re.escape(pkg) + r"/[\w.$]+", l) for l in text.splitlines())

def tree():
    if not top(APP):
        return None
    path = "/data/local/tmp/lastchat-direct-command.xml"
    adb("shell", "rm", "-f", path)
    adb("shell", "uiautomator", "dump", path)
    data = adb("exec-out", "cat", path, binary=True)
    if not top(APP):
        return None
    return ET.fromstring(data)

def wait(fn, label, limit=36):
    deadline = time.monotonic() + limit
    while time.monotonic() < deadline:
        result = fn()
        if result is not None and result is not False:
            return result
        time.sleep(0.5)
    raise RuntimeError(label)

def center(e):
    m = re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", e.get("bounds", ""))
    if m:
        x, y, X, Y = map(int, m.groups())
        if X > x and Y > y:
            return ((x + X) // 2, (y + Y) // 2)
    return None

def local_nodes(root):
    return [] if root is None else [
        n for n in root.iter("node") if n.get("package") == APP and n.get("enabled", "true") == "true"
        and n.get("visible-to-user", "true") == "true" and center(n)]

def editor(root):
    candidates = [n for n in local_nodes(root) if n.get("class") == "android.widget.EditText"
                  and not n.get("text") and n.get("password") != "true"]
    return center(candidates[0]) if len(candidates) == 1 else False

def send_point(root, prompt):
    nodes = local_nodes(root)
    if not any(n.get("class") == "android.widget.EditText" and n.get("text") == prompt for n in nodes):
        return False
    parents = {c: p for p in root.iter() for c in p}
    points = set()
    for n in nodes:
        if n.get("content-desc") != "Send" and n.get("text") != "Send":
            continue
        anchor = n
        while anchor is not None and (anchor.get("package") != APP or anchor.get("clickable") != "true"):
            anchor = parents.get(anchor)
        if anchor is not None and anchor.get("enabled", "true") == "true":
            points.add(center(n))
    return next(iter(points)) if len(points) == 1 else False

def type_and_send(prompt):
    if prompt not in [PROMPT, "youtub open karo"]:
        raise RuntimeError("Only two hardcoded non-communicating test inputs are allowed")
    x, y = wait(lambda: editor(tree()), "Cannot find the real empty LastChat composer")
    adb("shell", "input", "tap", str(x), str(y))
    adb("shell", "input", "text", prompt.replace(" ", "%s"))
    x, y = wait(lambda: send_point(tree(), prompt), "Typed prompt or enabled accessible Send was not verified")
    if not top(APP):
        raise RuntimeError("Composer is no longer foreground")
    adb("shell", "input", "tap", str(x), str(y))

def has_receipt(root, prompt, receipt):
    values = [n.get("text", "") for n in local_nodes(root)]
    return any(prompt in v for v in values) and any(receipt in v for v in values)

def ime_visible():
    # Only Back out of a confirmed on-screen keyboard. Never send Back when
    # the app's navigation, rather than the IME, would receive it.
    state = adb("shell", "dumpsys", "input_method")
    return re.search(r"\b(?:mInputShown|mIsInputViewShown)\s*=\s*true\b", state) is not None

def scroll_to_bottom_point(root):
    if root is None:
        return False
    parents = {c: p for p in root.iter() for c in p}
    anchors = set()
    for n in local_nodes(root):
        if n.get("content-desc") != "Scroll to Bottom":
            continue
        anchor = n
        while anchor is not None and (anchor.get("package") != APP or anchor.get("clickable") != "true"):
            anchor = parents.get(anchor)
        if anchor is not None and anchor.get("enabled", "true") == "true" and center(anchor):
            anchors.add(anchor)
    return center(next(iter(anchors))) if len(anchors) == 1 else False

def reveal_chat_receipt(prompt, receipt):
    # The receipt is a separate assistant turn. On this small-screen emulator
    # it can be below the composer/IME after returning from Android Settings.
    # A user-message "Open: Settings" shortcut is NOT the action receipt.
    def ready():
        root = tree()
        return root if any(prompt in n.get("text", "") and n.get("class") != "android.widget.EditText"
                           for n in local_nodes(root)) else False
    root = wait(ready, "Command did not appear in the foreground chat")
    if has_receipt(root, prompt, receipt):
        return root
    if ime_visible() and top(APP):
        adb("shell", "input", "keyevent", "KEYCODE_BACK")
        wait(lambda: top(APP) and not ime_visible(), "Keyboard did not close in LastChat")
        root = wait(ready, "Command disappeared after dismissing the keyboard")
        if has_receipt(root, prompt, receipt):
            return root
    # Tap only the accessible app-owned unique scroll control; never click
    # the UI shortcut or any other action. It can appear one frame after layout.
    def receipt_or_scroll():
        root = tree()
        if has_receipt(root, prompt, receipt):
            return ("receipt", root)
        point = scroll_to_bottom_point(root)
        if point:
            return ("scroll", point)
        return False
    kind, value = wait(receipt_or_scroll, "Neither the command receipt nor a unique Scroll to Bottom control appeared")
    if kind == "receipt":
        return value
    if not top(APP):
        raise RuntimeError("Scroll target is no longer foreground")
    adb("shell", "input", "tap", str(value[0]), str(value[1]))
    def visible_receipt():
        root = tree()
        return root if has_receipt(root, prompt, receipt) else False
    return wait(visible_receipt, "Command and local receipt did not appear after revealing latest turn")

def capture_chat(prompt, receipt, name):
    root = reveal_chat_receipt(prompt, receipt)
    (out / (name + ".xml")).write_bytes(ET.tostring(root, encoding="utf-8"))
    image = adb("exec-out", "screencap", "-p", binary=True)
    if not image.startswith(b"\x89PNG\r\n\x1a\n") or not top(APP):
        raise RuntimeError("Chat screenshot did not match LastChat foreground")
    (out / (name + ".png")).write_bytes(image)

if adb("shell", "getprop", "ro.kernel.qemu") != "1" or adb("shell", "getprop", "ro.build.version.sdk") != "35":
    raise SystemExit("Expected the known API 35 emulator")
# Always installed on a stock emulator, non-communicating, needs no permissions to view.
type_and_send(PROMPT)
wait(lambda: top(SETTINGS), "Chat returned text but did not actually open Android Settings")
(out / "foreground-settings.txt").write_text("The resumed package after typed Send was com.android.settings.\n")
adb("shell", "input", "keyevent", "KEYCODE_BACK")
wait(lambda: top(APP), "Back did not return from Settings to LastChat")
capture_chat(PROMPT, RECEIPT, "accepted-command")
print("PASS: foreground typed app opening, Android Settings actually resumed, Back, local receipt")
# Google service apps aren't required for CI. When YouTube is missing, exercise the exact
# screenshot typo: the website is offered, never auto-opened or visited.
if not adb("shell", "pm", "list", "packages", "com.google.android.youtube").splitlines().count("package:com.google.android.youtube"):
    type_and_send("youtub open karo")
    capture_chat("youtub open karo", "The YouTube app isn’t available", "youtube-unavailable")
    print("PASS: exact missing-YouTube typo path stayed local, with an honest web fallback")
else:
    print("SKIP: YouTube is installed; real networked apps aren't opened during CI")

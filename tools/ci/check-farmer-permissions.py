"""Exercise real permission prompts on a disposable Actions emulator only."""
from pathlib import Path
import os
import re
import subprocess
import sys
import time
import unicodedata
import xml.etree.ElementTree as ET

APP = "lastchat.rikkafork.cocolal"
CONTROLLERS = {"com.android.permissioncontroller", "com.google.android.permissioncontroller"}
REMOTE = "/data/local/tmp/ram-agro-permissions.xml"
MAP_LABEL = "ऑनलाइन सार्वजनिक नक्शा"
BATTERY_STEP = "चरण 7 / 10"
MAP_STEP = "चरण 8 / 10"
BATTERY_STATUS = "Android द्वारा सीमित"
MAP_OFF = "ऑनलाइन नक्शा बंद · ऑफ़लाइन रेखाचित्र उपलब्ध"
MAP_ON = "ऑनलाइन नक्शा आपने चालू किया"
BATTERY_REVIEW = "Android बैटरी सेटिंग खोलें"
BATTERY_DIALOG = "बैटरी सेटिंग की समीक्षा"
MAP_DIALOG = "ऑनलाइन सार्वजनिक नक्शा चालू करें?"


def norm(s):
    s = "".join(str(unicodedata.decimal(c)) if c.isdecimal() else c for c in s)
    return " ".join(unicodedata.normalize("NFC", s).split())


def bounds(node):
    xy = [int(n) for n in re.findall(r"-?\d+", node.get("bounds", ""))]
    if len(xy) == 4 and 0 <= xy[0] < xy[2] and 0 <= xy[1] < xy[3]:
        return (xy[0] + xy[2]) // 2, (xy[1] + xy[3]) // 2


def select(root, screen, action=None, system=False):
    # A unique visible action in the expected window only. Never tap by fixed coordinates.
    nodes = [n for n in root.iter("node") if n.get("visible-to-user") != "false"
             and n.get("enabled") == "true" and bounds(n)]
    valid = CONTROLLERS if system else {APP}
    nodes = [n for n in nodes if n.get("package") in valid]
    def labels(n):
        return [norm(n.get(k, "")) for k in ("text", "content-desc")]
    if system:
        # The Google PermissionController ships AOSP resource IDs on API 35.
        # Restrict BOTH the window package and the exact resource namespace.
        ids = {controller + ":id/" + action for controller in CONTROLLERS}
        matches = [n for n in nodes if n.get("resource-id") in ids
                   and n.get("clickable") == "true"]
    else:
        if not any(any(norm(screen) in label for label in labels(n)) for n in nodes):
            return None
        if not action:
            return True
        matches = [n for n in nodes if norm(action) in labels(n)]
    return bounds(matches[0]) if len(matches) == 1 else None


def node_ancestors(node, parents):
    while node is not None:
        yield node
        node = parents.get(node)


def select_map_switch(root, checked):
    if not select(root, MAP_STEP):
        return None
    parents = {child: parent for parent in root.iter() for child in parent}
    def viable(n):
        return (n.get("package") == APP and n.get("visible-to-user") != "false"
                and n.get("enabled", "true") == "true" and bounds(n) is not None)
    candidates = set()
    for node in root.iter("node"):
        if not viable(node) or norm(MAP_LABEL) not in [norm(node.get(k, "")) for k in ("text", "content-desc")]:
            continue
        current = node
        while current is not None and viable(current):
            if current.get("checkable") == "true":
                candidates.add(current)
                break
            if current.get("clickable") == "true":
                break
            current = parents.get(current)
    if len(candidates) != 1:
        return None
    target = next(iter(candidates))
    if target.get("clickable") != "true" or target.get("checked") != str(checked).lower():
        return None
    if any(parent.get("visible-to-user") == "false" or parent.get("enabled") == "false"
           for parent in node_ancestors(target, parents)):
        return None
    return bounds(target)


def main(serial, directory):
    if not (os.environ.get("GITHUB_ACTIONS") == "true" and os.environ.get("RUNNER_OS") == "Linux"
            and re.fullmatch(r"emulator-[0-9]+", serial)):
        raise RuntimeError("Disposable Actions Android emulator required")
    def adb(*args):
        return subprocess.check_output(["adb", "-s", serial, *map(str, args)], timeout=18)
    def shell(*args):
        return adb("shell", *args).decode().strip()
    if shell("getprop", "ro.kernel.qemu") != "1" or shell("getprop", "ro.build.version.sdk") != "35":
        raise RuntimeError("Unexpected device")
    directory.mkdir(exist_ok=True, parents=True)
    def inspect(name, screen, action=None, system=False, *, switch_checked=None, switch_tap=False, required=None):
        for _ in range(5):
            time.sleep(.5)
            shell("rm", "-f", REMOTE)
            status = shell("uiautomator", "dump", REMOTE)
            if "dumped to" not in status.lower():
                continue
            data = adb("exec-out", "cat", REMOTE)
            root = ET.fromstring(data)
            hit = (select_map_switch(root, switch_checked) if switch_checked is not None
                   else select(root, screen, action, system))
            if required and not select(root, required):
                hit = None
            (directory / "last.xml").write_bytes(data)
            if not hit:
                continue
            (directory / (name + ".xml")).write_bytes(data)
            (directory / (name + ".png")).write_bytes(adb("exec-out", "screencap", "-p"))
            if action or switch_tap:
                shell("input", "tap", *hit)
            print("Verified", name, flush=True)
            return
        raise RuntimeError("Permission flow did not reach " + name)

    def cold_reopen():
        shell("am", "force-stop", APP)
        shell("am", "start", "-W", "-n", APP + "/me.rerere.rikkahub.LauncherActivity")

    def battery_exempt():
        output = shell("cmd", "deviceidle", "whitelist")
        return any(APP in [part.strip() for part in line.split(",")] for line in output.splitlines())

    def return_from_settings(name):
        for _ in range(8):
            time.sleep(.5)
            activities = shell("dumpsys", "activity", "activities")
            (directory / (name + "-activities.txt")).write_text(activities, encoding="utf-8")
            if not re.search(r"\b(?:topResumedActivity|mResumedActivity)\s*[:=].*?\bcom\.android\.settings/", activities):
                continue
            shell("rm", "-f", REMOTE)
            if "dumped to" not in shell("uiautomator", "dump", REMOTE).lower():
                continue
            data = adb("exec-out", "cat", REMOTE)
            root = ET.fromstring(data)
            if not any(n.get("package") == "com.android.settings" and bounds(n)
                       and n.get("visible-to-user") != "false" for n in root.iter("node")):
                continue
            (directory / (name + ".xml")).write_bytes(data)
            (directory / (name + ".png")).write_bytes(adb("exec-out", "screencap", "-p"))
            shell("input", "keyevent", "KEYCODE_BACK")
            inspect(name + "-returned", BATTERY_STEP, required=BATTERY_STATUS)
            print("Verified external Settings round-trip", name, flush=True)
            return
        raise RuntimeError("Expected actual Android Settings foreground: " + name)

    def check_grant(permission, granted):
        data = shell("dumpsys", "package", APP)
        flag = re.search(r"android\.permission\." + permission + r": granted=(true|false)", data)
        if flag is None or (flag.group(1) == "true") != granted:
            raise RuntimeError("Unexpected OS state for " + permission)

    inspect("language", "English", "हिंदी")
    inspect("name", "हम आपको", "छोड़ें")
    inspect("notifications", "चरण 3 / 10", "अनुमति दें और आगे बढ़ें")
    inspect("notifications-os", None, "permission_allow_button", True)
    inspect("location", "चरण 4 / 10", "अनुमति दें")
    check_grant("POST_NOTIFICATIONS", True)
    inspect("location-os", None, "permission_deny_button", True)
    inspect("location-denied", "चरण 4 / 10", "छोड़ें")
    check_grant("ACCESS_COARSE_LOCATION", False)
    inspect("before-reopen", "चरण 5 / 10")
    shell("am", "force-stop", APP)
    shell("am", "start", "-W", "-n", APP + "/me.rerere.rikkahub.LauncherActivity")
    inspect("reopen-camera", "चरण 5 / 10", "अनुमति दें और आगे बढ़ें")
    inspect("camera-deny-os", None, "permission_deny_button", True)
    inspect("camera-retry", "चरण 5 / 10", "अनुमति दें और आगे बढ़ें")
    check_grant("CAMERA", False)
    inspect("camera-os", None, "permission_allow_foreground_only_button", True)
    inspect("photo-picker", "चरण 6 / 10", "छोड़ें")
    check_grant("CAMERA", True)
    battery_before = battery_exempt()
    if battery_before:
        raise RuntimeError("Fresh fixture unexpectedly exempt from battery optimization")
    inspect("battery", BATTERY_STEP, BATTERY_REVIEW, required=BATTERY_STATUS)
    inspect("battery-review-decline", BATTERY_DIALOG, "अभी नहीं")
    inspect("battery-declined", BATTERY_STEP, BATTERY_REVIEW, required=BATTERY_STATUS)
    inspect("battery-review-confirm", BATTERY_DIALOG, "सेटिंग खोलें")
    return_from_settings("battery-settings")
    if battery_exempt() != battery_before:
        raise RuntimeError("Battery review changed exemption")
    inspect("battery-app-info", BATTERY_STEP, "इसके बजाय Ram Agro AI ऐप की जानकारी खोलें")
    return_from_settings("battery-app-info-settings")
    if battery_exempt() != battery_before:
        raise RuntimeError("App-info review changed exemption")
    cold_reopen()
    inspect("battery-reopen", BATTERY_STEP, "आगे", required=BATTERY_STATUS)
    # No map screen or network tile action is opened in this setup-only check.
    inspect("map", MAP_STEP, switch_checked=False, switch_tap=True, required=MAP_OFF)
    inspect("map-review-decline", MAP_DIALOG, "अभी नहीं")
    inspect("map-declined", MAP_STEP, switch_checked=False, switch_tap=True, required=MAP_OFF)
    inspect("map-review-confirm", MAP_DIALOG, "नक्शा चालू करें")
    inspect("map-enabled", MAP_STEP, switch_checked=True, required=MAP_ON)
    cold_reopen()
    inspect("map-enabled-reopen", MAP_STEP, switch_checked=True, switch_tap=True, required=MAP_ON)
    inspect("map-disabled", MAP_STEP, switch_checked=False, required=MAP_OFF)
    cold_reopen()
    inspect("map-disabled-reopen", MAP_STEP, "पीछे", required=MAP_OFF)
    inspect("map-back-battery", BATTERY_STEP, "आगे", required=BATTERY_STATUS)
    inspect("map-next-return", MAP_STEP, switch_checked=False, required=MAP_OFF)
    inspect("map-next", MAP_STEP, "आगे", required=MAP_OFF)
    inspect("nvidia", "चरण 9 / 10")
    shell("rm", "-f", REMOTE)


def self_test():
    action = "permission_allow_button"
    root = ET.Element("hierarchy")
    attrs = {"package": "com.google.android.permissioncontroller", "clickable": "true",
             "enabled": "true", "bounds": "[10,10][30,30]",
             "resource-id": "com.android.permissioncontroller:id/" + action}
    button = ET.SubElement(root, "node", attrs)
    assert select(root, None, action, True) == (20, 20)
    for key, value in (("package", APP), ("resource-id", APP + ":id/" + action),
                       ("enabled", "false"), ("clickable", "false")):
        button.set(key, value)
        assert select(root, None, action, True) is None
        button.set(key, attrs[key])
    ET.SubElement(root, "node", attrs)
    assert select(root, None, action, True) is None

    map_root = ET.Element("hierarchy")
    def node(parent, **attrs):
        return ET.SubElement(parent, "node", {"package": APP, "enabled":"true", "bounds":"[10,10][30,30]", **attrs})
    node(map_root, text=MAP_STEP)
    node(map_root, text=MAP_LABEL)
    toggle = node(map_root, **{"checkable":"true", "clickable":"true", "checked":"false", "bounds":"[100,100][150,140]"})
    child = node(toggle, **{"content-desc":MAP_LABEL})
    assert select_map_switch(map_root, False) == (125,120)
    assert select_map_switch(map_root, True) is None
    toggle.set("checked", "true")
    assert select_map_switch(map_root, True) == (125,120)
    for key, bad in (("enabled","false"), ("clickable","false"), ("visible-to-user","false"), ("package","com.android.settings")):
        previous = toggle.get(key)
        toggle.set(key,bad)
        assert select_map_switch(map_root,True) is None
        if previous is None:
            del toggle.attrib[key]
        else:
            toggle.set(key,previous)
    child.set("content-desc","Incorrect map")
    assert select_map_switch(map_root,True) is None
    child.set("content-desc",MAP_LABEL)
    node(map_root, **{"checkable":"true","clickable":"true","checked":"true","content-desc":MAP_LABEL})
    assert select_map_switch(map_root,True) is None


if __name__ == "__main__":
    if sys.argv[1:] == ["--self-test"]:
        self_test()
    else:
        main(sys.argv[1], Path(sys.argv[2]))

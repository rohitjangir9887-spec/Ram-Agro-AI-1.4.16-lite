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
    def inspect(name, screen, action=None, system=False):
        for _ in range(5):
            time.sleep(.5)
            shell("rm", "-f", REMOTE)
            status = shell("uiautomator", "dump", REMOTE)
            if "dumped to" not in status.lower():
                continue
            data = adb("exec-out", "cat", REMOTE)
            root = ET.fromstring(data)
            hit = select(root, screen, action, system)
            (directory / "last.xml").write_bytes(data)
            if not hit:
                continue
            (directory / (name + ".xml")).write_bytes(data)
            (directory / (name + ".png")).write_bytes(adb("exec-out", "screencap", "-p"))
            if action:
                shell("input", "tap", *hit)
            print("Verified", name, flush=True)
            return
        raise RuntimeError("Permission flow did not reach " + name)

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
    inspect("battery", "चरण 7 / 10", "छोड़ें")
    inspect("map", "चरण 8 / 10")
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


if __name__ == "__main__":
    if sys.argv[1:] == ["--self-test"]:
        self_test()
    else:
        main(sys.argv[1], Path(sys.argv[2]))

"""Fresh keyless emulator: explicit question-only Ask must fall back to a genuine unsent local draft. Private-context review is covered by the hermetic Compose test."""
import os
import pathlib
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

APP = "lastchat.rikkafork.cocolal"
ROUTE = "me.rerere.rikkahub.RouteActivity"
FARM = "com.ramagro.ai.FarmToolsActivity"
QUESTION = "FarmDraftSmoke1414"
EXACT = QUESTION
INLINE_ASK = ("Ask here", "यहीं पूछें")
INLINE_DISCLOSURE = "Only your question will be sent; the reply opens on this page."
DIRECT_ASK = {"Ask in chat", "चैट में पूछें", *INLINE_ASK}
OPEN_DRAFT = ("Open chat draft", "चैट ड्राफ्ट खोलें")
NEEDS_SETUP = ("AI setup is required. The question has not been sent.",
               "AI सेटअप बाकी है। सवाल अभी भेजा नहीं गया।")
# Ordinary navigation remains non-communicating. Only the verified fresh-keyless check may use the distinct question-only Ask action. Send is never allowed.
ALLOWED = {
    "Messages", "All AGRO AI Features", "English", "Skip", "छोड़ें", "All farm tools", "सभी औज़ार",
    "Ask in Ram Agro AI", "Ram Agro AI में पूछें", "Review exact text", "पूरा पाठ देखें",
    "Open chat draft", "चैट ड्राफ्ट खोलें", "AGRO AI", "Default Character",
}

def bounds(node):
    m = re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.get("bounds", ""))
    if not m:
        return None
    x, y, X, Y = map(int, m.groups())
    return (x, y, X, Y) if X-x >= 4 and Y-y >= 4 and X <= 10000 and Y <= 10000 else None


def local(node):
    return node.get("package") == APP and node.get("visible-to-user", "true") != "false" and bounds(node) is not None


def values(node):
    return (node.get("text", ""), node.get("content-desc", ""))


def contains(root, label):
    return any(label in value for n in root.iter("node") if local(n) for value in values(n))


def matches(node, labels):
    # Clickable Compose container may merge its title and subtitle; only match exact title/prefix delimiter.
    return any(v == l or v.startswith((l + "\n", l + ", ")) for v in values(node) for l in labels)


def target(root, labels, keyless_question=False):
    allowed = ALLOWED | (DIRECT_ASK if keyless_question else set())
    if not set(labels) <= allowed:
        raise ValueError("Disallowed navigation label")
    parents = {child: parent for parent in root.iter() for child in parent}
    positions = set()
    for n in root.iter("node"):
        if not local(n) or not matches(n, labels):
            continue
        chain = []
        x = n
        while x is not None:
            chain.append(x)
            x = parents.get(x)
        if any(x.get("enabled", "true") == "false" or x.get("visible-to-user", "true") == "false" for x in chain):
            continue
        anchor = next((x for x in chain if local(x) and x.get("clickable") == "true"), None)
        if anchor is None:
            continue
        a,b,A,B = bounds(anchor)
        x,y,X,Y = bounds(n)
        x,y,X,Y = max(x,a),max(y,b),min(X,A),min(Y,B)
        if X-x >= 4 and Y-y >= 4:
            positions.add(((x+X)//2,(y+Y)//2))
    return next(iter(positions)) if len(positions) == 1 else None


def edit_node(root):
    nodes = [n for n in root.iter("node") if local(n) and n.get("class") == "android.widget.EditText"
             and n.get("enabled", "true") != "false" and n.get("password") != "true"]
    return nodes[0] if len(nodes) == 1 else None


def has_question(root):
    field = edit_node(root)
    return field is not None and field.get("text", "") == QUESTION


def inline_question_only(root):
    return (has_question(root) and contains(root, INLINE_DISCLOSURE)
            and not contains(root, "Review exact text")
            and target(root, INLINE_ASK, keyless_question=True) is not None)


def keyless_unsent_overlay(root):
    # The keyless floating path must explicitly remain local before opening a draft.
    nodes = [n for n in root.iter("node") if local(n)]
    question = [n for n in nodes if n.get("class") == "android.widget.TextView"
                and n.get("text") == QUESTION]
    if len(question) != 1 or any(n.get("class") == "android.widget.EditText" for n in nodes):
        return False
    if not any(any(v in NEEDS_SETUP for v in values(n)) for n in nodes):
        return False
    if any(matches(n, ("Replying…", "जवाब आ रहा है…", "Preparing AI chat…", "AI चैट तैयार हो रही है…",
                       "Waiting for AI to start replying…", "AI के पहले जवाब का इंतज़ार…", "Full chat", "पूरी चैट",
                       "Stop", "रोकें")) for n in nodes):
        return False
    return target(root, OPEN_DRAFT) is not None


def draft_in_composer(root):
    # A genuine unsent editable composer, not a chat bubble or assistant answer.
    field = edit_node(root)
    if contains(root, "Share with character") or field is None or field.get("text", "") != EXACT:
        return False
    if any(QUESTION in v for n in root.iter("node") if n is not field and local(n)
           and n.get("class") != "android.widget.EditText" for v in values(n)):
        return False
    return True


def append_question_marker(send_input, marker, verify_focused):
    # The known short directory topic wraps across at most three visible lines
    # on this fixture (the composer has maxLines=3). MOVE_END alone stops at
    # a wrapped line, and Ctrl+End did not move the Compose cursor in CI.
    # Traverse to the bottom visual line, then use its end. Never replace the
    # existing topic, and verify the original focused text before every step.
    if not re.fullmatch(r"[A-Za-z0-9]+", marker):
        raise ValueError("Expected a synthetic alphanumeric question marker")
    for key in ("KEYCODE_DPAD_DOWN", "KEYCODE_DPAD_DOWN", "KEYCODE_MOVE_END"):
        verify_focused()
        send_input("shell", "input", "keyevent", key)
    verify_focused()
    send_input("shell", "input", "text", "%s" + marker)


def self_test():
    xml = f'''<hierarchy><node package="{APP}" bounds="[0,0][320,640]">
       <node package="{APP}" bounds="[10,100][300,160]" clickable="true"><node package="{APP}" text="Ask in Ram Agro AI, Review selected local context and prepare a draft" bounds="[20,105][295,155]"/></node>
       <node package="{APP}" text="Review exact text" bounds="[50,300][280,350]" clickable="true" enabled="true"/>
       <node package="{APP}" text="Ask in chat" bounds="[50,355][280,400]" clickable="true" enabled="true"/>
       <node package="{APP}" text="Send" bounds="[230,500][310,560]" clickable="true"/>
       <node package="{APP}" class="android.widget.EditText" text="{EXACT}" bounds="[12,400][300,500]"/>
       <node package="com.android.systemui" text="{QUESTION}" bounds="[0,0][100,30]"/>
       </node></hierarchy>'''
    root = ET.fromstring(xml)
    assert target(root, ("Ask in Ram Agro AI",)) == (157,130)
    assert target(root, ("Review exact text",)) == (165,325)
    try:
        target(root, ("Ask in chat",))
        raise AssertionError("Direct Ask not guarded")
    except ValueError:
        pass
    assert target(root, ("Ask in chat",), keyless_question=True) == (165,377)
    assert draft_in_composer(root)
    here = ET.fromstring(xml.replace('text="Ask in chat"', 'text="Ask here"')
                         .replace("Review exact text", INLINE_DISCLOSURE))
    assert inline_question_only(here)
    try:
        target(here, INLINE_ASK)
        raise AssertionError("Inline action must be restricted to a verified keyless fixture")
    except ValueError:
        pass
    edit_node(here).set("text", EXACT + " extra")
    assert not inline_question_only(here)
    for keyless in (False, True):
        try:
            target(root, ("Send",), keyless_question=keyless)
            raise AssertionError("Send not rejected")
        except ValueError:
            pass
    ET.SubElement(root, "node", {"package":APP,"bounds":"[10,30][300,60]","class":"android.widget.TextView","text":EXACT})
    assert not draft_in_composer(root)
    assert has_question(root) and not draft_in_composer(root)
    field = edit_node(root)
    field.set("text", "Help me choose a " + QUESTION + " farming tool.")
    assert not has_question(root) and not draft_in_composer(root)
    field.set("text", EXACT)
    commands = []
    append_question_marker(lambda *args: commands.append(args), "FarmDraftSmoke1414", lambda: commands.append("focused"))
    assert commands == [
        "focused", ("shell", "input", "keyevent", "KEYCODE_DPAD_DOWN"),
        "focused", ("shell", "input", "keyevent", "KEYCODE_DPAD_DOWN"),
        "focused", ("shell", "input", "keyevent", "KEYCODE_MOVE_END"),
        "focused", ("shell", "input", "text", "%sFarmDraftSmoke1414"),
    ]
    for invalid_marker in ("", "x y", "x;reboot", "%s"):
        try:
            append_question_marker(lambda *args: commands.append(args), invalid_marker, lambda: commands.append("focused"))
            raise AssertionError("Unsafe smoke input accepted")
        except ValueError:
            pass
    assert len(commands) == 8
    # Losing focus after a cursor movement must prevent all later input,
    # especially the marker. The helper cannot tap or activate Send.
    lost_focus = []
    def fail_after_first_move():
        if lost_focus:
            raise RuntimeError("Editor lost focus")
    try:
        append_question_marker(lambda *args: lost_focus.append(args), "FarmDraftSmoke1414", fail_after_first_move)
        raise AssertionError("Continued after losing focus")
    except RuntimeError:
        pass
    assert lost_focus == [("shell", "input", "keyevent", "KEYCODE_DPAD_DOWN")]
    for n in list(root):
        if n.get("text") == EXACT: root.remove(n)
    field = edit_node(root); field.set("text", "Farm question: " + QUESTION)
    assert not draft_in_composer(root)
    overlay_xml = f'''<hierarchy><node package="{APP}" bounds="[0,0][320,640]">
       <node package="{APP}" class="android.widget.TextView" text="{QUESTION}" bounds="[15,300][280,322]"/>
       <node package="{APP}" class="android.widget.TextView" text="{NEEDS_SETUP[0]}" bounds="[15,330][300,390]"/>
       <node package="{APP}" text="{OPEN_DRAFT[0]}" clickable="true" enabled="true" bounds="[20,455][170,505]"/>
       </node></hierarchy>'''
    overlay = ET.fromstring(overlay_xml)
    assert keyless_unsent_overlay(overlay)
    assert target(overlay, OPEN_DRAFT) == (95,480)
    assert keyless_unsent_overlay(ET.fromstring(overlay_xml.replace(NEEDS_SETUP[0],NEEDS_SETUP[1]).replace(OPEN_DRAFT[0],OPEN_DRAFT[1])))
    assert not keyless_unsent_overlay(ET.fromstring(overlay_xml.replace(NEEDS_SETUP[0],"AI setup is required.")))
    assert not keyless_unsent_overlay(ET.fromstring(overlay_xml.replace(QUESTION,QUESTION+" extra")))
    assert not keyless_unsent_overlay(ET.fromstring(overlay_xml.replace('enabled="true"', 'enabled="false"')))
    assert not keyless_unsent_overlay(ET.fromstring(overlay_xml.replace('class="android.widget.TextView" text="'+QUESTION,'class="android.widget.EditText" text="'+QUESTION)))
    for status in ("Replying…", "Preparing AI chat…", "Waiting for AI to start replying…",
                   "जवाब आ रहा है…", "AI चैट तैयार हो रही है…", "AI के पहले जवाब का इंतज़ार…"):
        extra = ET.SubElement(overlay[0], "node", {"package":APP,"text":status,"bounds":"[15,395][280,425]"})
        assert not keyless_unsent_overlay(overlay)
        overlay[0].remove(extra)
    ET.SubElement(overlay[0], "node", {"package":APP,"text":OPEN_DRAFT[0],"clickable":"true","bounds":"[180,455][310,505]"})
    assert not keyless_unsent_overlay(overlay)
    print("Farm AI host UI parser fixtures passed: guarded keyless Ask, unsent overlay, exact editable fallback, sent-bubble rejection, Send prohibition")


if sys.argv[1:] == ["--self-test"]:
    self_test()
    raise SystemExit(0)

if len(sys.argv) != 5 or sys.argv[4] != "--fresh-keyless":
    raise SystemExit("Run only after the stable smoke has skipped NVIDIA key setup on a fresh emulator")
serial, package, destination = sys.argv[1:4]
if not (os.getenv("GITHUB_ACTIONS") == "true" and os.getenv("RUNNER_OS") == "Linux" and
        package == APP and re.fullmatch(r"emulator-[0-9]+", serial)):
    raise SystemExit("Requires the isolated stable GitHub Android emulator")
out = pathlib.Path(destination); out.mkdir(parents=True, exist_ok=True)
remote = "/data/local/tmp/lastchat-farm-ai-draft.xml"

def adb(*args, binary=False):
    data = subprocess.check_output(["adb", "-s", serial, *args], timeout=22)
    return data if binary else data.decode("utf-8", "replace").strip()


def top(activity):
    text = adb("shell", "dumpsys", "activity", "activities")
    for line in text.splitlines():
        m = re.search(r"\b(?:topResumedActivity|mResumedActivity)\s*[:=].*?\b" + re.escape(APP) + r"/([\w.$]+)(?=\s|[}])", line)
        if m:
            component = m.group(1)
            if component.startswith("."):
                component = APP + component
            if component == activity:
                return True
    return False


def tree(activity):
    if not top(activity):
        return None
    adb("shell", "rm", "-f", remote)
    adb("shell", "uiautomator", "dump", remote)
    data = adb("exec-out", "cat", remote, binary=True)
    if not top(activity):
        return None
    try:
        return ET.fromstring(data)
    except ET.ParseError:
        return None


def wait(activity, predicate, error, limit=35):
    deadline = time.monotonic() + limit
    r = None
    while time.monotonic() < deadline:
        try:
            r = tree(activity)
            if r is not None and predicate(r):
                return r
        except (subprocess.CalledProcessError, subprocess.TimeoutExpired, ET.ParseError):
            pass
        time.sleep(.5)
    # Failure evidence must survive even when a predicate never matched.
    if r is not None:
        (out / "failed-wait.xml").write_bytes(ET.tostring(r, encoding="utf-8"))
    try:
        (out / "failed-wait.png").write_bytes(adb("exec-out", "screencap", "-p", binary=True))
    except (subprocess.CalledProcessError, subprocess.TimeoutExpired):
        pass
    raise RuntimeError(error)


def click(activity, labels, predicate=lambda r: True, *, keyless_question=False):
    r = wait(activity, lambda r: predicate(r) and target(r, labels, keyless_question) is not None, "Could not identify local control: " + "/".join(labels))
    x,y = target(r,labels,keyless_question)
    if not top(activity):
        raise RuntimeError("Activity changed before local navigation")
    adb("shell", "input", "tap", str(x), str(y))


def stable_signature(root):
    return sorted((n.get("class",""),*values(n),n.get("bounds","")) for n in root.iter("node") if local(n) and any(values(n)))


def capture(activity, predicate, name):
    for _ in range(3):
        before = wait(activity,predicate,"Missing expected screen for " + name)
        time.sleep(.45)
        png = adb("exec-out", "screencap", "-p", binary=True)
        after = tree(activity)
        if after is not None and predicate(after) and stable_signature(before) == stable_signature(after) and png.startswith(b"\x89PNG\r\n\x1a\n"):
            (out / (name + ".png")).write_bytes(png)
            (out / (name + ".xml")).write_bytes(ET.tostring(after,encoding="utf-8"))
            return
    raise RuntimeError("Unstable actual screenshot: " + name)


if adb("shell","getprop","ro.kernel.qemu") != "1" or adb("shell","getprop","ro.build.version.sdk") != "35":
    raise SystemExit("Expected API35 hardware emulator")
try:
    click(ROUTE,("Messages",))
    click(ROUTE,("All AGRO AI Features",),lambda r: contains(r,"Weather") and contains(r,"Search chats and messages"))
    # Main-host first-launch language and permissions have already been reviewed.
    # Canonical Tools entry must open the real directory directly, without duplicate onboarding.
    wait(FARM,lambda r: contains(r,"Farm tools") and contains(r,"Find a tool") and contains(r,"Ask in Ram Agro AI") and not contains(r,"Choose Your Language"),"Duplicate farm onboarding or missing native directory")
    click(FARM,("Ask in Ram Agro AI","Ram Agro AI में पूछें"),lambda r: contains(r,"Find a tool") or contains(r,"औज़ार खोजें"))
    def directory_prompt(root):
        field = edit_node(root)
        return field is not None and (
            (field.get("text") == "Help me choose a farming tool." and contains(root, "Speak")) or
            (field.get("text") == "खेती का सही उपकरण चुनने में मदद करें।" and contains(root, "बोलें"))
        )
    r = wait(FARM, directory_prompt, "Missing directory topic or voice/text editor")
    x,y,X,Y=bounds(edit_node(r)); adb("shell","input","tap",str(x+(X-x)//4),str((y+Y)//2))
    wait(FARM, lambda r: directory_prompt(r) and edit_node(r).get("focused") == "true", "Editor not focused")
    # Exercise adding farmer input to the page topic and verify the entire
    # combined question at every handoff, including the unsent composer.
    marker = QUESTION
    QUESTION = EXACT = edit_node(r).get("text") + " " + marker
    def verify_topic_still_focused():
        wait(FARM, lambda r: directory_prompt(r) and edit_node(r).get("focused") == "true",
             "Page topic changed or editor lost focus before marker input")
    append_question_marker(adb, marker, verify_topic_still_focused)
    wait(FARM,has_question,"Exact local question not entered")
    keyboard = adb("shell","dumpsys","input_method")
    if re.search(r"\b(?:mInputShown|mIsInputViewShown)=true\b",keyboard):
        adb("shell","input","keyevent","KEYCODE_BACK")
    before = inline_question_only
    capture(FARM,before,"01-question-only-keyless")
    # check-release-ui.sh has already verified the fresh install and selected “Set up later”
    # on the NVIDIA key page. No API key was entered or imported. The non-exported host
    # checks the missing key before calling ChatService. First verify the explicit
    # unsent local panel, then tap its draft action; neither is an inference request.
    click(FARM,INLINE_ASK,before,keyless_question=True)
    capture(FARM,keyless_unsent_overlay,"01b-keyless-unsent-overlay")
    click(FARM,OPEN_DRAFT,keyless_unsent_overlay)
    capture(ROUTE,draft_in_composer,"02-unsent-editable-main-composer")
    (out/"result.txt").write_text("PASS: Explicit question-only Ask on the fresh keyless emulator showed the local unsent setup panel; Open chat draft opened the exact editable unsent fallback. No character chooser, Send, provider setup, API key, GPS permission or inference request. Optional-context exact review is covered separately by the Compose fixture.\n",encoding="utf-8")
    print((out/"result.txt").read_text())
finally:
    adb("shell","rm","-f",remote)

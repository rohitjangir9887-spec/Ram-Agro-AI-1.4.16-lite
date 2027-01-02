#!/usr/bin/env bash
# Post-install UI smoke on a fresh disposable GitHub API35 emulator only.
# Run after tools/ci/check-release-startup.sh.
# bash tools/ci/check-release-ui.sh stable [evidence-directory]
# bash tools/ci/check-release-ui.sh --self-test
set -Eeuo pipefail

ui() {
  PYTHONUTF8=1 python3 - "$@" <<'PY'
import re, sys, xml.etree.ElementTree as ET
cmd=sys.argv[1]
def box(e):
    m=re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]",e.get("bounds",""))
    if not m: return None
    x,y,X,Y=map(int,m.groups())
    return (x,y,X,Y) if X-x>=4 and Y-y>=4 and X<=10000 and Y<=10000 else None
def local(e,p):
    return e.get("package")==p and e.get("visible-to-user","true")!="false" and box(e)!=None
def chain(e,parents):
    while e is not None:
        yield e
        e=parents.get(e)
def enabled(nodes):
    return all(e.get("enabled","true")!="false" and e.get("visible-to-user","true")!="false" for e in nodes)
def matches(e,labels):
    # Compose can flatten the caption and description of a single clickable row.
    def hit(v,l):
        if l=="@history_count": return bool(re.fullmatch(r"View model history \([0-9]+\)",v))
        if l in ("@permission_row","@permissions_hub","@farmer_ai_entry","@farmer_display_entry","@farmer_storage_entry","@farmer_notification_row","@farmer_connection_row","@owner_dashboard_entry","@prompt_row","@style_anchor"):
            title={"@permission_row":"Accessibility permission","@permissions_hub":"Permissions & Connections","@farmer_ai_entry":"AI service","@farmer_display_entry":"Display & theme","@farmer_storage_entry":"Chat storage","@farmer_notification_row":"Notifications","@farmer_connection_row":"AI connection","@owner_dashboard_entry":"Admin Dashboard","@prompt_row":"Prompt","@style_anchor":"Adaptive"}[l]
            return v==title or v.startswith((title+"\n",title+", "))
        return v==l
    return any(hit(v,l) for v in (e.get("text",""),e.get("content-desc","")) for l in labels)
def find(root,p,labels):
    def has(*wanted):
        return any(local(e,p) and matches(e,wanted) for e in root.iter("node"))
    vals=[v for e in root.iter("node") if local(e,p)
          for v in (e.get("text",""),e.get("content-desc","")) if v]
    phone_card=(has("@permission_row") and any(
        re.search(r"Ram Agro AI Phone Control[^\w]*(?:Off|On)\b",v) for v in vals))
    def legacy_row(title):
        return any(v==title or v.startswith((title+"\n",title+", ")) for v in vals)
    farmer_rows=("@owner_dashboard_entry","@permissions_hub","All AGRO AI Features","@farmer_ai_entry","Language & appearance","@farmer_display_entry","Data & storage","@farmer_storage_entry","About")
    farmer_root=has("Settings") and sum(has(v) for v in farmer_rows)>=2 and not any(legacy_row(v) for v in ("Default Models","Providers","Characters","Add-ons","Plugins","Web Access","Skills","Lorebooks","Advanced Settings"))
    for l in labels:
        if l=="@settings_root":
            rows=("Advanced Settings","Characters","Add-ons","Default Models","Providers","Plugins","Web Access","@permissions_hub","Workspace","Data Management","Chat Storage","About")
            if farmer_root or (has("Settings","General Settings","Models & Services","Data Settings") and (sum(has(v) for v in rows)>=2 or (phone_card and has("Settings")))): return True
        elif l=="@farmer_settings_root":
            if farmer_root: return True
        elif l=="@phone_card":
            if phone_card: return True
        elif l=="@owner_dashboard_unconfigured":
            # A visible Settings entry is not owner privilege. Require locked
            # unconfigured route + explicit disabled browser action and sign-in.
            parents={child:owner for owner in root.iter() for child in owner}
            buttons=[e for e in root.iter("node") if local(e,p) and matches(e,["Open secure dashboard"])]
            if (has("Admin Dashboard") and has("Owner dashboard not connected") and
                has("Owner sign-in and multi-factor authentication are required on the separate dashboard.") and
                not has("Settings") and len(buttons)==1 and not enabled(chain(buttons[0],parents))): return True
        elif l=="@farmer_permissions":
            if has("@permissions_hub") and has("Core permissions") and has("Choose only what you need. Photos use the Android chooser; no broad storage permission.") and not phone_card and not has("Accessibility permission","Legacy notification access"): return True
        elif l=="@farmer_permission_channels":
            if has("@permissions_hub") and has("Notification channels") and all(any(v.startswith(prefix) for v in vals) for prefix in ("Farm alerts: ","Background replies: ","Reply completed: ")) and not phone_card and not has("Legacy notification access"): return True
        elif l=="@farmer_permission_ai":
            if has("@permissions_hub") and has("AI connection") and has("Manage connection") and has("No key saved · set up later if needed") and not phone_card and not has("Legacy notification access"): return True
        elif l=="@previous_exit_result":
            if has("About") and has("Previous app process: Java crash.","Previous app process: native crash.","Previous app process: stopped responding.","Previous app process: low memory.","Previous app process: user-requested stop.","Previous app process: terminated by a signal.","No recent app process-exit reason available.","Android reported another process-exit reason."): return True
        elif l=="@farmer_display":
            if has("Advanced Settings") and has("Theme Settings","Color Mode","UI Customization"): return True
        elif l=="@farmer_chat_storage":
            if has("Chat Storage") and has("App storage","Memory embeddings"): return True
        elif l=="@phone_disclosure":
            if has("Accessibility permission") and has("Open accessibility settings") and has("Cancel"): return True
        elif l=="@characters":
            if has("Characters") and has("Search characters...","AGRO AI"): return True
        elif l=="@character_home":
            if has("Export") and has("AGRO AI","Configuration","Profile","@prompt_row","Context Management","Models","Capabilities"): return True
        elif l=="@prompt_page":
            if has("AGRO AI") and not has("Export","Search characters...") and (
                has("System Prompt","Intros","Add intro to this character","Available Variables","Reply style")): return True
        elif l=="@reply_style":
            if has("Reply style") and has("@style_anchor"): return True
        elif l=="@style_menu":
            if all(has(t) for t in ("Concise","Detailed","Model default")): return True
        elif l=="@integration":
            if has("@permissions_hub") and not has("Settings") and (
                has("One place for connections. Allow only what you need; normal chat works without optional access.") or
                has("Core connections") and has("Notifications","Camera","Approximate location","Photos & Storage")): return True
        elif l=="@app_notices":
            if has("App notifications") and has("Current active Ram Agro AI notifications only (up to 100). Dismissed notifications are not retained here. Other apps are never read.") and has("No active app notifications.","Notifications are turned off in Android. Results may still be available in your chats or scheduled tasks.") and has("Notification settings"): return True
        elif l=="@farmer_home":
            if all(has(v) for v in ("Messages","Ram Agro AI","Weather","App notifications")) and has("Good Morning!","Good Afternoon!","Good Evening!","Good Night!","Rise and shine!","Lunch time!","Winding down?","Still up? Get some rest"): return True
        elif l=="@farmer_quick":
            if all(has(v) for v in ("Messages","App notifications","Speak","Type","Scan Field / Ask AI","View forecast")): return True
        elif l=="@farmer_tools":
            if all(has(v) for v in ("Messages","App notifications","Crop Calendar","Farm Tools")): return True
        elif l=="@home":
            # Persistent toolbar identity on compact screens where actual farm tiles are offscreen.
            if all(has(v) for v in ("Messages","App notifications","More Options")) and not has("Search chats and messages"): return True
            if has("Temporary Chat","Make Normal Chat","New Message") or (has("Messages") and has("Chat Model")): return True
        elif l=="@drawer":
            if has("Search chats and messages") and all(has(t) for t in ("Weather","All AGRO AI Features")): return True
        elif l=="@farm_sidebar":
            if has("Search chats and messages") and all(has(t) for t in ("Weather","All AGRO AI Features")): return True
        elif l=="@farm_onboarding":
            if has("Ram Agro AI") and has("Choose Your Language","अपनी भाषा चुनें") and has("Skip","छोड़ें","Continue","आगे बढ़ें"): return True
        elif l=="@lite_language":
            if has("Ram Agro AI") and has("Choose your language") and has("English") and has("हिंदी"): return True
        elif l=="@farm_embedded_tools":
            def row(label):
                return any(v==label or v.startswith((label+"\n",label+", ")) for v in vals)
            if has("Farm tools","खेती के औज़ार") and (row("Find a tool") or row("औज़ार खोजें")) and (row("Ask in Ram Agro AI") or row("Ram Agro AI में पूछें")) and not has("Choose Your Language","Skip","छोड़ें"): return True
        elif l=="@weather_home":
            if has("Weather & Farm Tools") and has("Weather options") and has("Ram Agro AI Weather","Hourly Forecast","4-Day Forecast","7-Day Forecast","Farm Tools","Next 12 hours","Next 24 hours","Forecast at a glance"): return True
        elif l=="@weather_scaffold":
            # The persistent canonical toolbar identifies the same scrolling page.
            # Modal selectors and detail routes must not pass this guard.
            if all(has(v) for v in ("Weather & Farm Tools","Weather options")) and not has("Search places","Enter a town instead"): return True
        elif l.startswith("@weather_section_"):
            section_titles={
                "@weather_section_sun":"Sun, moon & UV", "@weather_section_dayparts":"Today by time of day",
                "@weather_section_week":"7-Day Forecast", "@weather_section_selected":"Selected day",
                "@weather_section_water":"Rain, evaporation & irrigation", "@weather_section_soil":"Soil profile",
                "@weather_section_crops":"Planting readiness", "@weather_section_guidance":"Smart farm guidance",
                "@weather_section_radar":"90-minute forecast / Radar"}
            title=section_titles.get(l)
            if title and all(has(v) for v in ("Weather & Farm Tools","Weather options",title)) and not has("Search places","Enter a town instead"):
                if l!="@weather_section_radar" or has("Not connected"): return True
        elif l=="@weather_background_menu":
            # Compose Popup has its own accessibility window. The toolbar is behind it.
            if all(has(v) for v in ("Change location", "Background weather & alerts", "Data & sources")) and not has("Close"): return True
        elif l=="@weather_background_off":
            if (all(has(v) for v in ("Background weather & alerts","Unavailable · choose a public town first","Choose public town","Close")) and
                any("No background GPS" in v and "Open-Meteo" in v for v in vals) and
                not has("Enable background forecasts","Background forecast schedule registered","Stop background forecasts","Automatic farm weather notices")): return True
        elif l=="@weather_picker":
            if has("Choose a location") and has("Town or village") and has("Search places") and has("Cancel"): return True
        elif l=="@weather_device_consent":
            if has("Use my location") and has("Use once") and has("Enter a town instead") and any(
                "rounds the coordinates" in v and "Open-Meteo" in v for v in vals): return True
        elif l=="@weather_calendar":
            if has("Crop Calendar") and all(has(t) for t in ("Kharif","Rabi","Zaid")): return True
        elif l=="@chat_options":
            # Clickable Compose rows may merge title and disabled hint in one text node.
            def row(title):
                return any(local(e,p) and any(v==title or v.startswith((title+"\n",title+", ",title+". ",title+" ")) for v in (e.get("text",""),e.get("content-desc",""))) for e in root.iter("node"))
            if has("AI Power") and row("Search") and not any(row(t) for t in ("Live voice","Scheduled tasks","Share")): return True
        elif l=="@ai_power":
            if has("AI Power") and has("Choose speed or deeper reasoning. Available modes depend on your AI model and provider; Max may be slower.","This model does not expose adjustable reasoning power.","Choose a chat model first."): return True
        elif l=="@onboarding_name":
            if all(has(t) for t in ("What should we call you?","Your name (optional)","Skip")): return True
        elif l in ("@wizard_notifications","@wizard_location","@wizard_camera","@wizard_storage","@wizard_battery","@wizard_map"):
            number,title={
                "@wizard_notifications":(3,"Alerts"), "@wizard_location":(4,"Local weather"),
                "@wizard_camera":(5,"Camera for crop scan"), "@wizard_storage":(6,"Photos & files"),
                "@wizard_battery":(7,"Background reliability"), "@wizard_map":(8,"Online public map")
            }[l]
            if all(has(t) for t in (f"Step {number} of 10",title,"Skip","Skip all")): return True
        elif l=="@final_summary":
            if all(has(t) for t in ("Step 10 of 10","Final permission summary","Continue")): return True
        elif l=="@lite_setup_key":
            if has("Connect NVIDIA NIM") and has("NVIDIA API key") and has("Set up later"): return True
        elif l=="@lite_models":
            if has("Default Models") and has("Automatic · NVIDIA") and has("AI Power"): return True
        elif l=="@lite_media":
            if has("Default Models") and has("Automatic image and video creation") and has("Not allowed"): return True
        elif l=="@farmer_models":
            if all(has(t) for t in ("AI service","Automatic help","Manage connection")) and not has("AI Power","Default Models"): return True
        elif l=="@farmer_media":
            if all(has(t) for t in ("AI service","Image and video creation","Not allowed")): return True
        elif l=="@farmer_provider":
            if all(has(t) for t in ("AI connection details","NVIDIA NIM account","Manage key and diagnostics")): return True
        elif l=="@lite_provider":
            if has("NVIDIA NIM") and has("Automatic · NVIDIA") and has("Manage key and connection diagnostics"): return True
        elif l in ("@background_replies","@background_replies_off"):
            title="Keep replies running when minimized"
            detail="With notifications allowed, keep user-started replies active for up to 10 minutes. No background microphone."
            vals=[v for e in root.iter("node") if local(e,p) for v in (e.get("text",""),e.get("content-desc",""))]
            if any(title in v for v in vals) and any(detail in v for v in vals):
                if l=="@background_replies": return True
                # API 35 can expose the label as a child of the Material switch.
                # Accept only an exact unique label in the same accessible control.
                parents={child:owner for owner in root.iter() for child in owner}
                described=[e for e in root.iter("node") if local(e,p) and e.get("content-desc")==title]
                if len(described)!=1: continue
                path=[]
                for e in chain(described[0],parents):
                    if not local(e,p): break
                    path.append(e)
                    if e.get("checkable")=="true" or e.get("clickable")=="true": break
                named=[path[-1]] if path and enabled(path) and path[-1].get("checkable")=="true" else []
                if len(named)==1 and named[0].get("checked")=="false" and named[0].get("enabled")=="true" and has("Background reply readiness") and has("Off. The app will not request background reply protection."): return True
        elif l=="@background_replies_near":
            if has("Keep replies running when minimized","With notifications allowed, keep user-started replies active for up to 10 minutes. No background microphone.","Background reply readiness","Off. The app will not request background reply protection."): return True
        elif has(l): return True
    return False
def signature(root,p):
    # Ignore status bar/battery/clock and unlabeled purely decorative animation.
    return sorted((e.get("text",""),e.get("content-desc",""),e.get("class",""),e.get("bounds",""),e.get("enabled","true"))
                  for e in root.iter("node") if local(e,p) and (e.get("text","") or e.get("content-desc","")))
def point(root,p,labels,scroll=False):
    parents={c:e for e in root.iter() for c in e}
    found=set()
    for e in root.iter("node"):
        if not local(e,p): continue
        ancestors=list(chain(e,parents))
        if not enabled(ancestors): continue
        x,y,X,Y=box(e)
        if scroll:
            if e.get("scrollable")=="true" and X-x>=100 and Y-y>=160:
                mid=(x+X)//2
                found.add((mid,y+int((Y-y)*.8),mid,y+int((Y-y)*.28)))
            continue
        if not matches(e,labels): continue
        target=next((q for q in ancestors if local(q,p) and q.get("clickable")=="true"),None)
        if target is None: continue
        a,b,A,B=box(target)
        x,y,X,Y=max(x,a),max(y,b),min(X,A),min(Y,B)
        if X-x>=4 and Y-y>=4: found.add(((x+X)//2,(y+Y)//2))
    return next(iter(found)) if len(found)==1 else None
def foreground(text,p,activity=None):
    pattern=r"\b(?:topResumedActivity|mResumedActivity)\s*[:=].*?\b"+re.escape(p)+r"/([\w.$]+)(?=\s|[}])"
    for line in text.splitlines():
        match=re.search(pattern,line)
        if not match: continue
        component=match.group(1)
        if component.startswith("."): component=p+component
        if not activity or component==activity: return True
    return False
if cmd=="self-test":
    p="lastchat.rikkafork.cocolal"
    r=ET.fromstring(f"""<hierarchy><node package="{p}" bounds="[0,0][1080,2200]">
      <node package="{p}" bounds="[16,100][1040,1960]" scrollable="true">
        <node package="{p}" text="Settings" bounds="[20,220][300,300]" clickable="true"/>
        <node package="{p}" bounds="[20,400][1000,530]" clickable="true"><node package="{p}" text="Providers" bounds="[40,420][240,490]"/></node>
        <node package="{p}" text="Live voice" bounds="[10,540][500,620]" clickable="true" enabled="false"/>
        <node package="{p}" text="View model history (0)" bounds="[20,640][700,720]" clickable="true"/>
        <node package="{p}" content-desc="Messages" bounds="[20,740][120,840]" clickable="true"/>
        <node package="{p}" text="Hidden" bounds="[0,0][0,0]" clickable="true"/>
        <node package="{p}" text="Hidden2" bounds="[20,850][100,950]" clickable="true" visible-to-user="false"/>
        <node package="com.android.permissioncontroller" text="Settings" bounds="[0,1200][160,1380]" clickable="true"/>
      </node></node></hierarchy>""")
    assert point(r,p,["Settings"])==(160,260)
    assert point(r,p,["Providers"])==(140,455)
    assert point(r,p,["Messages"])==(70,790)
    assert point(r,p,["@history_count"])==(360,680)
    assert point(r,p,["Live voice"]) is None
    assert point(r,p,["Hidden"]) is None
    assert point(r,p,["Hidden2"]) is None
    assert point(r,p,["Provider"]) is None
    assert point(r,p,["Settings","Providers"]) is None
    assert find(r,p,["Live voice"])
    assert point(r,p,[],True)==(528,1588,528,620)
    assert foreground("topResumedActivity=ActivityRecord{a u0 "+p+"/.RouteActivity t9}",p)
    assert not foreground("mResumedActivity: ActivityRecord{a u0 "+p+".dev/.RouteActivity t9}",p)
    assert not foreground("mResumedActivity: ActivityRecord{a u0 com.android.settings/.Settings t9}",p)
    assert not foreground("Hist #0: "+p+"/.RouteActivity",p)
    farm="com.ramagro.ai.FarmToolsActivity"
    route="me.rerere.rikkahub.RouteActivity"
    assert foreground("topResumedActivity=ActivityRecord{a u0 "+p+"/"+farm+" t9}",p,farm)
    assert not foreground("topResumedActivity=ActivityRecord{a u0 "+p+"/"+farm+"Preview t9}",p,farm)
    assert not foreground("topResumedActivity=ActivityRecord{a u0 "+p+"/"+route+" t9}",p,farm)
    assert not foreground("Hist #0: "+p+"/"+farm,p,farm)
    assert foreground("mResumedActivity: ActivityRecord{a u0 "+p+"/"+route+" t9}",p,route)
    def fixture(*labels):
        tree=ET.Element("hierarchy")
        for i,label in enumerate(labels):
            ET.SubElement(tree,"node",{"text":label,"package":p,"bounds":"[0,"+str(i*50)+"][280,"+str((i+1)*50)+"]"})
        return tree
    root_settings=fixture("Settings","General Settings","Providers","Default Models")
    root_home=fixture("Messages","Chat Model")
    root_drawer=fixture("Search chats and messages","Weather","All AGRO AI Features")
    assert find(root_settings,p,["@settings_root"])
    assert not find(fixture("Settings","Providers"),p,["@settings_root"])
    assert find(fixture("Settings","Permissions & Connections","AI service","Language & appearance"),p,["@farmer_settings_root"])
    assert not find(fixture("Settings","AI service","Language & appearance","Providers"),p,["@farmer_settings_root"])
    assert find(fixture("AI service","Automatic help","Manage connection"),p,["@farmer_models"])
    assert not find(fixture("AI service","Automatic help"),p,["@farmer_models"])
    assert find(fixture("AI service","Image and video creation","Not allowed"),p,["@farmer_media"])
    assert not find(fixture("AI service","Image and video creation","Allowed for this account"),p,["@farmer_media"])
    core_note="Choose only what you need. Photos use the Android chooser; no broad storage permission."
    assert find(fixture("Permissions & Connections","Core permissions",core_note),p,["@farmer_permissions"])
    assert not find(fixture("Permissions & Connections","Core permissions",core_note,"Legacy notification access"),p,["@farmer_permissions"])
    assert find(fixture("Permissions & Connections","Notification channels","Farm alerts: Enabled","Background replies: Not created yet","Reply completed: Enabled"),p,["@farmer_permission_channels"])
    assert not find(fixture("Permissions & Connections","Notification channels","Farm alerts: Enabled"),p,["@farmer_permission_channels"])
    assert find(fixture("Permissions & Connections","AI connection","Manage connection","No key saved · set up later if needed"),p,["@farmer_permission_ai"])
    assert not find(fixture("Permissions & Connections","AI connection","Manage connection"),p,["@farmer_permission_ai"])
    assert find(fixture("Advanced Settings","Theme Settings"),p,["@farmer_display"])
    assert find(fixture("Chat Storage","App storage"),p,["@farmer_chat_storage"])
    assert find(fixture("AI connection details","NVIDIA NIM account","Manage key and diagnostics"),p,["@farmer_provider"])
    assert find(fixture("Messages","Ram Agro AI","Good Morning!","Weather","App notifications"),p,["@farmer_home"])
    for greeting in ("Rise and shine!","Lunch time!","Winding down?","Still up? Get some rest"):
        assert find(fixture("Messages","Ram Agro AI",greeting,"Weather","App notifications"),p,["@farmer_home"])
    assert find(fixture("Messages","App notifications","Speak","Type","Scan Field / Ask AI","View forecast"),p,["@farmer_quick"])
    assert not find(fixture("Messages","App notifications","Speak","Scan Field / Ask AI","View forecast"),p,["@farmer_quick"])
    assert find(fixture("Messages","App notifications","Crop Calendar","Farm Tools"),p,["@farmer_tools"])
    assert not find(fixture("Messages","App notifications","Farm Tools"),p,["@farmer_tools"])
    assert not find(fixture("Messages","Ram Agro AI","Weather","App notifications"),p,["@farmer_home"])
    assert find(fixture("Messages","App notifications","More Options"),p,["@home"])
    assert not find(root_home,p,["@farmer_home"])
    assert find(root_home,p,["@home"]) and not find(fixture("Messages"),p,["@home"])
    assert find(root_drawer,p,["@drawer"]) and not find(root_drawer,p,["@home"])
    assert find(fixture("Search chats and messages","Weather","All AGRO AI Features"),p,["@farm_sidebar"])
    assert not find(fixture("Search chats and messages","Weather"),p,["@farm_sidebar"])
    assert not find(fixture("Ram Agro AI Weather","Farm Tools"),p,["@farm_sidebar"])
    assert find(fixture("Ram Agro AI","Choose Your Language","Skip"),p,["@farm_onboarding"])
    assert find(fixture("Ram Agro AI","अपनी भाषा चुनें","छोड़ें"),p,["@farm_onboarding"])
    assert not find(fixture("Ram Agro AI","Choose Your Language"),p,["@farm_onboarding"])
    assert find(fixture("Ram Agro AI","Choose your language","English","हिंदी"),p,["@lite_language"])
    assert not find(fixture("Ram Agro AI","Choose your language","English"),p,["@lite_language"])
    assert find(fixture("Farm tools","Find a tool","Ask in Ram Agro AI"),p,["@farm_embedded_tools"])
    assert not find(fixture("Farm tools","Find a tool","Ask in Ram Agro AI","Choose Your Language"),p,["@farm_embedded_tools"])
    assert not find(fixture("Farm tools","Find a tool"),p,["@farm_embedded_tools"])
    assert signature(root_settings,p)!=signature(root_home,p)
    assert signature(root_drawer,p)==signature(fixture("Search chats and messages","Weather","All AGRO AI Features"),p)
    assert find(fixture("Weather & Farm Tools","Weather options","Farm Tools"),p,["@weather_home"])
    assert not find(fixture("Ram Agro AI Weather","Hourly Forecast"),p,["@weather_home"])
    assert find(fixture("Weather & Farm Tools","Weather options","Soil profile"),p,["@weather_scaffold","@weather_section_soil"])
    assert find(fixture("Weather & Farm Tools","Weather options","Soil profile"),p,["@weather_section_soil"])
    assert not find(fixture("Weather & Farm Tools","Soil profile"),p,["@weather_section_soil"])
    assert not find(fixture("Weather & Farm Tools","Weather options","Search places","Soil profile"),p,["@weather_section_soil"])
    assert not find(fixture("Weather & Farm Tools","Weather options","Soil profile"),p,["@weather_section_radar"])
    assert not find(fixture("Weather & Farm Tools","Weather options","Search places"),p,["@weather_scaffold"])
    assert find(fixture("Use my location","Use once","Enter a town instead",
                "Ram Agro AI rounds the coordinates before sending them to Open-Meteo."),p,["@weather_device_consent"])
    assert not find(fixture("Use my location","Town or village","Search places","Cancel"),p,["@weather_device_consent"])
    assert find(fixture("Choose a location","Search places","Town or village","Cancel"),p,["@weather_picker"])
    assert find(fixture("Change location","Background weather & alerts","Data & sources"),p,["@weather_background_menu"])
    assert not find(fixture("Background weather & alerts","Close"),p,["@weather_background_menu"])
    bgweather=("Background weather & alerts","Unavailable · choose a public town first","Choose public town","Close","Only the selected public town coordinates are sent to Open-Meteo. No background GPS.")
    assert find(fixture(*bgweather),p,["@weather_background_off"])
    assert not find(fixture(*bgweather,"Background forecast schedule registered"),p,["@weather_background_off"])
    assert not find(fixture(*bgweather[:-1]),p,["@weather_background_off"])
    assert not find(fixture("Choose a location","Cancel"),p,["@weather_picker"])
    assert find(fixture("Crop Calendar","Kharif","Rabi","Zaid"),p,["@weather_calendar"])
    other=ET.SubElement(root_drawer,"node",{"package":"com.android.systemui","text":"01:01","bounds":"[0,0][100,20]"})
    assert signature(root_drawer,p)==signature(fixture("Search chats and messages","Weather","All AGRO AI Features"),p)
    assert not signature(fixture(),p)
    menu=fixture("AI Power","Search")
    assert find(menu,p,["@chat_options"])
    assert not find(fixture("AI Power","Live voice"),p,["@chat_options"])
    assert not find(fixture("AI Power","Search","Scheduled tasks"),p,["@chat_options"])
    assert not find(fixture("AI Power","Search","Live voice"),p,["@chat_options"])
    assert not find(fixture("AI Power","Search","Share"),p,["@chat_options"])
    assert find(fixture("What should we call you?","Your name (optional)","Skip"),p,["@onboarding_name"])
    assert not find(fixture("What should we call you?","Skip"),p,["@onboarding_name"])
    for mark,step,title in (
        ("@wizard_notifications",3,"Alerts"), ("@wizard_location",4,"Local weather"),
        ("@wizard_camera",5,"Camera for crop scan"), ("@wizard_storage",6,"Photos & files"),
        ("@wizard_battery",7,"Background reliability"), ("@wizard_map",8,"Online public map")
    ):
        assert find(fixture(f"Step {step} of 10",title,"Skip","Skip all"),p,[mark])
        assert not find(fixture(f"Step {step-1} of 10",title,"Skip","Skip all"),p,[mark])
        assert not find(fixture(f"Step {step} of 10",title,"Skip all"),p,[mark])
        assert not find(fixture(f"Step {step} of 10","Unexpected permission title","Skip","Skip all"),p,[mark])
    assert find(fixture("Step 10 of 10","Final permission summary","Continue"),p,["@final_summary"])
    assert not find(fixture("Step 9 of 10","Final permission summary","Continue"),p,["@final_summary"])
    assert find(fixture("Connect NVIDIA NIM","NVIDIA API key","Set up later"),p,["@lite_setup_key"])
    assert find(fixture("Default Models","Automatic · NVIDIA","AI Power"),p,["@lite_models"])
    assert not find(fixture("Default Models","AI Power","Automatic image and video creation"),p,["@lite_models"])
    assert find(fixture("Default Models","Automatic image and video creation","Not allowed"),p,["@lite_media"])
    assert not find(fixture("Default Models","Automatic image and video creation","Allowed for this NVIDIA account"),p,["@lite_media"])
    assert find(fixture("NVIDIA NIM","Automatic · NVIDIA","Manage key and connection diagnostics"),p,["@lite_provider"])
    assert find(fixture("AI Power","Choose a chat model first."),p,["@ai_power"])
    assert not find(fixture("AI Power"),p,["@ai_power"])
    bg_title="Keep replies running when minimized"
    bg_desc="With notifications allowed, keep user-started replies active for up to 10 minutes. No background microphone."
    assert find(fixture(bg_title,bg_desc),p,["@background_replies"])
    assert find(fixture(bg_title+"\n"+bg_desc),p,["@background_replies"])
    assert not find(fixture(bg_title),p,["@background_replies"])
    bg_off=fixture(bg_title,bg_desc,"Background reply readiness","Off. The app will not request background reply protection.")
    bg_switch=ET.SubElement(bg_off,"node",{"content-desc":bg_title,"package":p,"bounds":"[240,0][280,40]","checkable":"true","checked":"false","enabled":"true"})
    assert find(bg_off,p,["@background_replies_off"])
    bg_switch.set("enabled","false")
    assert not find(bg_off,p,["@background_replies_off"])
    bg_switch.set("enabled","true")
    duplicate=ET.SubElement(bg_off,"node",dict(bg_switch.attrib))
    assert not find(bg_off,p,["@background_replies_off"])
    bg_off.remove(duplicate)
    assert find(bg_off,p,["@background_replies_near"])
    assert not find(fixture("Advanced Settings"),p,["@background_replies_near"])
    bg_switch.set("checked","true")
    assert not find(bg_off,p,["@background_replies_off"])
    assert not find(fixture(bg_title,bg_desc),p,["@background_replies_off"])
    nested=fixture(bg_title,bg_desc,"Background reply readiness","Off. The app will not request background reply protection.")
    control=ET.SubElement(nested,"node",{"package":p,"bounds":"[236,132][288,180]","checkable":"true","checked":"false","enabled":"true","clickable":"true"})
    desc=ET.SubElement(control,"node",{"package":p,"bounds":"[236,140][288,172]","content-desc":bg_title})
    assert find(nested,p,["@background_replies_off"])
    for e,k,bad,good in [(control,"checked","true","false"), (control,"enabled","false","true"),
            (desc,"package","other",p), (desc,"visible-to-user","false","true")]:
        e.set(k,bad)
        assert not find(nested,p,["@background_replies_off"])
        e.set(k,good)
    duplicate=ET.SubElement(control,"node",dict(desc.attrib))
    assert not find(nested,p,["@background_replies_off"])
    control.remove(duplicate)
    control.remove(desc)
    nested.append(desc)
    assert not find(nested,p,["@background_replies_off"])
    card=fixture("Accessibility permission","Ram Agro AI Phone Control · Off")
    assert find(card,p,["@phone_card"])
    assert not find(fixture("Accessibility permission","Not connected"),p,["@phone_card"])
    assert find(fixture("Accessibility permission\nDescription","Ram Agro AI Phone Control · Off"),p,["@phone_card"])
    assert not find(card,p,["@phone_disclosure"])
    assert find(fixture("Accessibility permission","Open accessibility settings","Cancel"),p,["@phone_disclosure"])
    assert find(fixture("Settings","Accessibility permission","Ram Agro AI Phone Control · Off"),p,["@settings_root"])
    assert not find(fixture("Settings","Accessibility permission","Ram Agro AI Phone Control · Off"),p,["@integration"])
    assert find(fixture("Permissions & Connections","Core connections","Notifications"),p,["@integration"])
    assert find(fixture("Permissions & Connections",'One place for connections. Allow only what you need; normal chat works without optional access.'),p,["@integration"])
    assert not find(fixture("Settings","Permissions & Connections",'One place for connections. Allow only what you need; normal chat works without optional access.'),p,["@integration"])
    assert not find(fixture("Permissions & Connections","Core connections"),p,["@integration"])
    assert find(fixture("Permissions & Connections\n0 of 3 core ready"),p,["@permissions_hub"])
    owner=fixture("Admin Dashboard","Owner dashboard not connected","Owner sign-in and multi-factor authentication are required on the separate dashboard.","Open secure dashboard")
    owner_button=next(e for e in owner.iter("node") if e.get("text")=="Open secure dashboard")
    owner_button.set("enabled","false")
    assert find(owner,p,["@owner_dashboard_unconfigured"])
    owner_button.set("enabled","true")
    assert not find(owner,p,["@owner_dashboard_unconfigured"])
    owner_button.set("enabled","false")
    assert not find(fixture("Settings","Admin Dashboard","Owner dashboard not connected"),p,["@owner_dashboard_unconfigured"])
    assert find(fixture("Settings","Admin Dashboard\nOwner dashboard not connected","@permissions_hub","Permissions & Connections"),p,["@farmer_settings_root"])
    assert find(fixture("App notifications","Current active Ram Agro AI notifications only (up to 100). Dismissed notifications are not retained here. Other apps are never read.","No active app notifications.","Notification settings"),p,["@app_notices"])
    assert not find(fixture("App notifications"),p,["@app_notices"])
    assert find(fixture("Characters","AGRO AI"),p,["@characters"])
    assert find(fixture("Export","Prompt\nSystem prompts, quick messages, presets"),p,["@character_home"])
    assert find(fixture("AGRO AI","Add intro to this character"),p,["@prompt_page"])
    assert not find(fixture("Export","AGRO AI","System Prompt"),p,["@prompt_page"])
    assert find(fixture("Reply style","Adaptive"),p,["@reply_style"])
    assert not find(fixture("Reply style","Expand"),p,["@reply_style"])
    assert find(fixture("Concise","Detailed","Model default"),p,["@style_menu"])
    assert not find(fixture("Concise","Detailed"),p,["@style_menu"])
    print("UI XML parser fixtures passed (including hotfix pages and negative controls)")
    sys.exit(0)
path=sys.argv[2]
if cmd=="png":
    with open(path,"rb") as f: ok=f.read(8)==bytes([137,80,78,71,13,10,26,10])
    sys.exit(0 if ok else 1)
p=sys.argv[3]
if cmd=="foreground":
    activity=sys.argv[4] if len(sys.argv)>4 and sys.argv[4] else None
    sys.exit(0 if foreground(open(path,encoding="utf-8",errors="replace").read(),p,activity) else 1)
try: root=ET.parse(path).getroot()
except (OSError,ET.ParseError): sys.exit(1)
labels=sys.argv[4:]
if cmd=="same":
    try: other=ET.parse(labels[0]).getroot()
    except (OSError,ET.ParseError,IndexError): sys.exit(1)
    sig=signature(root,p)
    sys.exit(0 if sig and sig==signature(other,p) else 1)
if cmd=="find": sys.exit(0 if find(root,p,labels) else 1)
q=point(root,p,labels,cmd=="scroll")
if q is None: sys.exit(1)
print(*q)
PY
}
if [[ "${1:-}" == --self-test ]]; then ui self-test; python3 "$(dirname "$0")/check-farmer-permissions.py" --self-test; python3 "$(dirname "$0")/check-farm-ai-draft.py" --self-test; exit 0; fi
flavor="${1:-stable}"
case "$flavor" in stable) app=lastchat.rikkafork.cocolal;; dev) app=lastchat.rikkafork.cocolal.dev;; *) exit 2;; esac
out="${2:-release-ui-smoke-logs/$flavor}"
[[ "${GITHUB_ACTIONS:-}" == true && "${RUNNER_OS:-}" == Linux ]] || { echo "Fresh disposable GitHub CI emulator required."; exit 2; }
for cmd in adb timeout python3 awk grep; do command -v "$cmd" >/dev/null || exit 2; done
mapfile -t devices < <(timeout 15s adb devices | awk 'NR>1 && NF>=2 {print $1" "$2}')
[[ ${#devices[@]} -eq 1 && "${devices[0]}" =~ ^(emulator-[0-9]+)[[:space:]]device$ ]] || { echo "Expected exactly one online emulator."; exit 2; }
serial="${BASH_REMATCH[1]}"
ad() { timeout --kill-after=2s 20s adb -s "$serial" "$@"; }
[[ "$(ad shell getprop ro.kernel.qemu | tr -d '\r')" == 1 ]] || exit 2
[[ "$(ad shell getprop ro.build.version.sdk | tr -d '\r')" == 35 ]] || exit 2
mkdir -p -- "$out/pages"
scratch=$(mktemp -d)
printf 'page\timage\taccessibility_tree\n' > "$out/pages.tsv"
printf 'stage\tresult\tdetail\n' > "$out/status.tsv"
record() { printf '%s\t%s\t%s\n' "$1" "$2" "$3" | tee -a "$out/status.tsv"; }
skip() { record "$1" "NOT FOUND" "$2"; }
die() { record "$1" FAIL "$2"; exit 1; }
deadline=$((SECONDS+690))
budget() { (( SECONDS < deadline )); }
remote="/data/local/tmp/lastchat-ui-smoke-$flavor.xml"
started=0
cleanup() {
  local rc=$?
  trap - EXIT
  set +e
  rm -rf -- "$scratch"
  if (( started )); then
    ad logcat -d -b crash > "$out/final-crash.txt" 2>&1
    local report_rc=$?
    ad logcat -d -b main -s LastChatApp:W > "$out/ui-layout-warnings.txt" 2>&1
    local layout_rc=$?
    ad shell dumpsys activity activities > "$out/final-activities.txt" 2>&1
    ad shell pidof "$app" > "$out/final-pid.txt" 2>&1
    ad exec-out screencap -p > "$out/final-screen.png" 2>/dev/null
    if (( report_rc != 0 )); then record process FAIL "Crash log inaccessible"; rc=1
    elif grep -Fq "Process: $app," "$out/final-crash.txt" || grep -Fq "Process: $app:" "$out/final-crash.txt"; then record process FAIL "Crash log names tested app"; rc=1
    elif (( layout_rc != 0 )); then record process FAIL "App layout warning log inaccessible"; rc=1
    elif grep -Fq "Suppressed Haze LayoutCoordinate crash after detach" "$out/ui-layout-warnings.txt"; then record process FAIL "App suppressed an uncaught layout crash"; rc=1
    elif ! grep -Eq '^[[:space:]]*[0-9]+([[:space:]][0-9]+)*[[:space:]]*$' "$out/final-pid.txt"; then record process FAIL "Process not alive at final observation"; rc=1
    else record process PASS "Process alive and no tested-app crash in captured crash buffer"; fi
    ad shell rm -f "$remote" >/dev/null 2>&1
    ad shell am force-stop "$app" >/dev/null 2>&1
  fi
  exit "$rc"
}
trap cleanup EXIT
ad shell pm path "$app" | grep -q '^package:' || die install "APK not installed by startup smoke"
ad shell am force-stop "$app" >/dev/null
# Isolated emulator only; no account or provider is configured by this script.
ad logcat -b crash -c >/dev/null
# Disposable emulator only. Clear the main buffer too so a swallowed fatal
# layout exception during this suite cannot be mistaken for a clean result.
ad logcat -b main -c >/dev/null
started=1
ad shell am start -W -n "$app/me.rerere.rikkahub.LauncherActivity" > "$out/launch.txt" 2>&1 || die startup "ADB launch failed"
grep -Eq 'Status:[[:space:]]*ok' "$out/launch.txt" || die startup "Android did not return Status: ok"


# Capture XML first: UIAutomator waits for idle whereas screencap does not.
# Keep unproven pixels outside the uploaded evidence; only publish a PNG when
# the expected app labels and foreground match on both sides of the capture.
read_ui() {
  local target="$1"
  budget || return 1
  ad shell rm -f "$remote" >/dev/null || return 1
  ad shell uiautomator dump "$remote" > "$scratch/dump.log" 2>&1 || return 1
  ad exec-out cat "$remote" > "$target" 2>/dev/null || return 1
  [[ -s "$target" ]] || return 1
  ad shell dumpsys activity activities > "$scratch/activities.txt" 2>&1 &&
    ui foreground "$scratch/activities.txt" "$app" "${expected_activity:-}"
}
observe() {
  read_ui "$scratch/current.xml" || return 1
  LAST="$scratch/current.xml"
}
expect() {
  local i
  for i in 1 2 3; do
    if observe && ui find "$LAST" "$app" "$@"; then return 0; fi
    budget || return 1
  done
  return 1
}
show() {
  local name="$1" i; shift
  for i in 1 2 3; do
    budget || return 1
    if read_ui "$scratch/before.xml" && ui find "$scratch/before.xml" "$app" "$@"; then
      sleep 0.35
      ad exec-out screencap -p > "$scratch/frame.png" 2>/dev/null && ui png "$scratch/frame.png" || continue
      if read_ui "$scratch/after.xml" && ui find "$scratch/after.xml" "$app" "$@" &&
        ui same "$scratch/before.xml" "$app" "$scratch/after.xml"; then
        cp -- "$scratch/frame.png" "$out/pages/$name.png" &&
        cp -- "$scratch/after.xml" "$out/pages/$name.xml" || return 1
        LAST="$out/pages/$name.xml"
        printf '%s\tpages/%s.png\tpages/%s.xml\n' "$name" "$name" "$name" >> "$out/pages.tsv"
        record "$name" PASS "Verified foreground, matching named UI trees before/after PNG"
        return 0
      fi
    fi
  done
  return 1
}
tap_here() {
  local l="$1" p x y
  # Exhaustive allow-list of passive navigation. Never allow Connect, Generate,
  # Send, Test, grants, purchases, logins, entering API credentials or external links.
  case "$l" in
    "Skip") ui find "$LAST" "$app" @onboarding_name @wizard_notifications @wizard_location @wizard_camera @wizard_storage @wizard_battery @wizard_map || return 1 ;;
    "Continue") ui find "$LAST" "$app" @final_summary || return 1 ;;
    "Check previous app exit") ui find "$LAST" "$app" "About" || return 1 ;;
    "View forecast") ui find "$LAST" "$app" @farmer_quick || return 1 ;;
    "Background weather & alerts") ui find "$LAST" "$app" @weather_background_menu || return 1 ;;
    "Close") ui find "$LAST" "$app" @weather_background_off || return 1 ;;
    "@farmer_notification_row"|"@farmer_connection_row") ui find "$LAST" "$app" @permissions_hub || return 1 ;;
    "English"|"Skip intro"|"@permissions_hub"|"@farmer_ai_entry"|"@farmer_display_entry"|"@farmer_storage_entry"|"@owner_dashboard_entry"|"Manage connection"|"Manage key and diagnostics"|"Set up later"|"Manage key and connection diagnostics"|"Messages"|"Settings"|"Providers"|"NVIDIA NIM"|"@history_count"|"More Options"|"AI Power"|"Cancel"|"App notifications"|\
    "Advanced Settings"|"Characters"|"Add-ons"|"Default Models"|"Plugins"|"Web Access"|\
    "Workspace"|"Chat Storage"|"About"|"Statistics"|"Imagine"|"Weather"|"Farm Tools"|"All AGRO AI Features"|"Reports"|"Scan"|"Tools"|"Profile"|"Choose a location"|"Weather options"|"Change location"|"Use my location"|"Enter a town instead"|"Next 12 hours"|"Next 24 hours"|"@permission_row"|"AGRO AI"|"@prompt_row"|"@style_anchor") ;;
    *) return 1;;
  esac
  p=$(ui tap "$LAST" "$app" "$l") || return 1
  read -r x y <<< "$p"
  [[ "$x" =~ ^[0-9]+$ && "$y" =~ ^[0-9]+$ ]] || return 1
  ad shell input tap "$x" "$y" >/dev/null
}
tap_from() { local marker="$1" label="$2"; expect "$marker" && tap_here "$label"; }
back_expect() {
  # Called only after clicking a named, app-owned page entry.
  ad shell dumpsys activity activities > "$scratch/back-activities.txt" 2>&1 &&
    ui foreground "$scratch/back-activities.txt" "$app" || return 1
  ad shell input keyevent KEYCODE_BACK >/dev/null && expect "$@"
}
seek_tap() {
  local section="$1" l="$2" dir p a b c d
  expect "$section" || return 1
  if tap_here "$l"; then return 0; fi
  # Swipe only the one identified app scroll container. Row labels can start
  # above after Back restores a LazyColumn; search both directions, bounded.
  for dir in down down down up up up up; do
    p=$(ui scroll "$LAST" "$app") || return 1
    read -r a b c d <<< "$p"
    if [[ "$dir" == up ]]; then ad shell input swipe "$c" "$d" "$a" "$b" 350 >/dev/null || return 1
    else ad shell input swipe "$a" "$b" "$c" "$d" 350 >/dev/null || return 1; fi
    observe && ui find "$LAST" "$app" "$section" || return 1
    if tap_here "$l"; then return 0; fi
  done
  return 1
}
capture_named_scroll_section() {
  local name="$1" marker="$2" section="$3" dir p a b c d
  expect "$section" || return 1
  if show "$name" "$marker"; then return 0; fi
  # Keep the permission buttons untouched. Scroll only the permission list
  # and prove the actual named card exists on this same first-launch page.
  for dir in down down down down down up up up up up; do
    p=$(ui scroll "$LAST" "$app") || return 1
    read -r a b c d <<< "$p"
    if [[ "$dir" == up ]]; then ad shell input swipe "$c" "$d" "$a" "$b" 350 >/dev/null || return 1
    else ad shell input swipe "$a" "$b" "$c" "$d" 350 >/dev/null || return 1; fi
    observe && ui find "$LAST" "$app" "$section" || return 1
    if show "$name" "$marker"; then return 0; fi
  done
  return 1
}
# Traverse the canonical page once, gathering actual native viewport PNGs. This
# remains a fresh keyless, no-location install: absent-data states are expected.
# A deterministic loaded test-only fixture is separately exercised by the JVM suite.
# Never use a screenshot of a different route or an Android permission dialog.
capture_unified_weather_sections() {
  local i entry marker name captured=" " point a b c d count=0
  local -a sections=(sun dayparts week selected water soil crops guidance radar)
  expect @weather_scaffold || return 1
  # The range menu may have scrolled past the first section; return to real top.
  for i in 1 2 3 4 5 6; do
    if ui find "$LAST" "$app" "Ram Agro AI Weather"; then break; fi
    point=$(ui scroll "$LAST" "$app") || return 1
    read -r a b c d <<< "$point"
    ad shell input swipe "$c" "$d" "$a" "$b" 350 >/dev/null || return 1
    observe && ui find "$LAST" "$app" @weather_scaffold || return 1
  done
  ui find "$LAST" "$app" "Ram Agro AI Weather" || return 1
  for i in $(seq 0 22); do
    for entry in "${sections[@]}"; do
      [[ "$captured" == *" $entry "* ]] && continue
      marker="@weather_section_$entry"
      if ui find "$LAST" "$app" "$marker"; then
        name="weather-unified-$entry"
        show "$name" "$marker" || return 1
        captured+="$entry "
        count=$((count+1))
      fi
    done
    if (( count == ${#sections[@]} )); then
      record weather-unified-scroll PASS "All native Weather sections shown on the same toolbar, no location request"
      return 0
    fi
    budget || return 1
    point=$(ui scroll "$LAST" "$app") || return 1
    read -r a b c d <<< "$point"
    ad shell input swipe "$a" "$b" "$c" "$d" 350 >/dev/null || return 1
    observe && ui find "$LAST" "$app" @weather_scaffold || return 1
  done
  echo "Weather sections captured:$captured" >&2
  return 1
}
capture_background_replies() {
  local i p a b c d mid span marker="@background_replies"
  if [[ "$flavor" == stable ]]; then marker="@background_replies_off"; fi
  local near=0 fine=0
  for i in 0 1 2 3 4 5 6 7 8 9 10; do
    budget || break
    observe && ui find "$LAST" "$app" "Advanced Settings" || break
    cp -- "$LAST" "$out/background-replies-last.xml"
    if ui find "$LAST" "$app" "$marker"; then
      if show background-replies "$marker"; then
        rm -f -- "$out/background-replies-last.xml"
        return 0
      fi
    fi
    [[ "$i" == 10 ]] && break
    p=$(ui scroll "$LAST" "$app") || break
    read -r a b c d <<< "$p"
    if [[ "$near" == 0 ]] && ui find "$LAST" "$app" @background_replies_near; then near=1; fi
    if (( near )); then
      mid=$(((b+d)/2)); span=$(((b-d)/6))
      (( span >= 12 )) || span=12
      if (( fine < 2 )); then
        ad shell input swipe "$a" "$((mid-span))" "$c" "$((mid+span))" 700 >/dev/null || break
      else
        ad shell input swipe "$a" "$((mid+span))" "$c" "$((mid-span))" 700 >/dev/null || break
      fi
      fine=$((fine+1))
    else
      if (( i < 5 )); then
        ad shell input swipe "$a" "$b" "$c" "$d" 650 >/dev/null || break
      else
        ad shell input swipe "$c" "$d" "$a" "$b" 650 >/dev/null || break
      fi
    fi
  done
  if [[ "$flavor" == stable ]]; then
    die background-replies "Fresh farmer install must expose the unique named, enabled, unchecked consent switch, help and off readiness; no toggle changed"
  fi
  skip background-replies "The named switch and help text were not both verified; no toggle changed"
}

# Capture passive proof. Never tap 'Open accessibility settings', grant service access,
# change a style, send a message, add a key, or contact an inference endpoint.
capture_phone_permission() {
  local page="$1"
  if ! expect "$page" || ! ui find "$LAST" "$app" @phone_card; then
    skip phone-control-permission "Card not identifiable on this page; no permission requested"
    return 0
  fi
  show phone-control-permission @phone_card || { skip phone-control-permission "Named card did not settle"; return 0; }
  if tap_here @permission_row; then
    if expect @phone_disclosure; then
      show phone-control-disclosure @phone_disclosure || skip phone-control-disclosure "Disclosure verified but not stable for capture"
      back_expect "$page" || die permission-return "Could not dismiss disclosure without leaving approved app UI"
    elif expect "$page"; then skip phone-control-disclosure "Tap did not open the named disclosure"
    else die permission-route "Unexpected destination; no system settings or permissions touched"; fi
  else skip phone-control-disclosure "Permission card not uniquely clickable"; fi
}
capture_reply_style() {
  local i p a b c d
  if ! tap_from @characters "AGRO AI"; then skip reply-style "Default character is not uniquely actionable"; return 0; fi
  if ! expect @character_home; then
    expect @characters && { skip reply-style "Default profile did not open"; return 0; }
    die style-route "Cannot identify the opened profile"
  fi
  if seek_tap @character_home @prompt_row; then
    if expect @prompt_page; then
      for i in 0 1 2 3 4 5; do
        if ui find "$LAST" "$app" @reply_style; then break; fi
        [[ "$i" == 5 ]] && break
        p=$(ui scroll "$LAST" "$app") || break
        read -r a b c d <<< "$p"
        ad shell input swipe "$a" "$b" "$c" "$d" 350 >/dev/null || break
        observe && ui find "$LAST" "$app" "AGRO AI" || break
      done
      if ui find "$LAST" "$app" @reply_style && show reply-style @reply_style; then
        if tap_here @style_anchor; then
          if expect @style_menu; then
            show reply-style-options @style_menu || skip reply-style-options "Open style menu did not settle"
            back_expect @reply_style || die style-options-return "Did not return from dropdown; no option selected"
          elif expect @reply_style; then skip reply-style-options "Style menu did not open"
          else die style-options-route "Unrecognized style dropdown tree"; fi
        else skip reply-style-options "Default selector not uniquely clickable"; fi
      else skip reply-style "Did not verify both the style label and default; no style changed"; fi
      back_expect @character_home || die style-prompt-return "Could not return to character editor"
    elif expect @character_home; then skip reply-style "Prompt page did not open"
    else die style-prompt-route "Unrecognized page after opening Prompt"; fi
  else skip reply-style "Prompt row not safely actionable"; fi
  back_expect @characters || die style-character-return "Could not return to Characters"
}
settings_page() {
  local name="$1" row="$2"; shift 2
  if ! seek_tap @settings_root "$row"; then
    skip "$name" "Named row absent, ambiguous or not safely actionable"
    return 0
  fi
  if show "$name" "$@"; then
    if [[ "$name" == advanced-settings ]]; then capture_background_replies; fi
    if [[ "$name" == characters ]]; then capture_reply_style; fi
    if [[ "$name" == android-integration && ! -s "$out/pages/phone-control-permission.png" ]]; then
      capture_phone_permission @integration
    fi
    back_expect @settings_root || die "$name-return" "Settings did not return after Back"
  elif expect @settings_root; then
    skip "$name" "Tap did not leave Settings"
  else
    skip "$name" "Destination markers or matching screenshot unavailable"
    back_expect @settings_root || die "$name-return" "Could not safely return to Settings"
  fi
}
providers() {
  if [[ "$flavor" == stable ]]; then
    tap_from @farmer_models "Manage connection" && show providers @farmer_provider ||
      die providers "NVIDIA-only connection route from AI service was not verified"
    tap_here "Manage key and diagnostics" && show nvidia-detail "Configuration" "NVIDIA model history" ||
      die nvidia-detail "NVIDIA detail did not open"
  else
    seek_tap @settings_root "Providers" && show providers @lite_provider ||
      die providers "NVIDIA-only provider route was not verified"
    tap_here "Manage key and connection diagnostics" && show nvidia-detail "Configuration" "NVIDIA model history" ||
      die nvidia-detail "NVIDIA detail did not open"
  fi
  seek_tap "NVIDIA NIM" "@history_count" &&
    show model-history "No model attempts recorded yet." "Clear history" ||
      die model-history "Model history must open even without an API key"
  tap_here "Cancel" || back_expect "Configuration" || die model-history-return "History dialog did not close"
  if [[ "$flavor" == stable ]]; then
    back_expect @farmer_provider || die provider-return "Could not return to AI connection details"
    back_expect @farmer_models || die providers-return "AI service did not return"
  else
    back_expect @lite_provider || die provider-return "Could not return to NVIDIA-only provider route"
  fi
  back_expect @settings_root || die providers-return "Settings did not return"
}

# This job starts with the preinstalled, empty stable APK on a fresh API 35 emulator.
# Exercise actual OS decisions before the independent clean-install English Skip sweep.
# Preserve failure status and crash logs even if the second sweep passes.
permissions_rc=0
if [[ "$flavor" == stable ]]; then
  if python3 tools/ci/check-farmer-permissions.py "$serial" "$out/first-install-hi"; then
    record first-install-hi PASS "Hindi runtime permission paths, battery Settings round-trips, map consent decline/allow/off and cold reopen"
  else
    record first-install-hi FAIL "First-install permission flow failed. Inspect first-install-hi evidence."
    permissions_rc=1
  fi
  # Only discard the test data created above. No real device can pass this script's guard.
  ad shell pm clear "$app" | grep -q Success || die test-reset "Failed to reset disposable fixture"
  ad shell am start -W -n "$app/me.rerere.rikkahub.LauncherActivity" > "$out/english-start.txt" 2>&1 || die english-start "Fresh launch failed"
  deadline=$((SECONDS+690))
fi

# Fresh disposable setup: capture all six permission screens, decline each
# separately, skip key setup and acknowledge the truthful final summary.
# No permission request, map toggle, battery exception or provider call is tapped.
show onboarding @lite_language || die onboarding "No stable unified language capture"
tap_from @lite_language "English" || die onboarding-language "English choice not uniquely actionable"
show onboarding-name @onboarding_name || die onboarding-name "Optional display-name screen unavailable"
tap_from @onboarding_name "Skip" || die onboarding-name "Could not skip the optional display name"
for step in "setup-notifications:@wizard_notifications" "setup-location:@wizard_location" "setup-camera:@wizard_camera" "setup-storage:@wizard_storage" "setup-background-reliability:@wizard_battery" "setup-online-map:@wizard_map"; do
  page_name="${step%%:*}"; page_marker="${step#*:}"
  show "$page_name" "$page_marker" || die "$page_name" "Named optional permission screen not found"
  tap_from "$page_marker" "Skip" || die "$page_name" "Could not skip this optional permission without a grant"
done
show first-launch-nvidia @lite_setup_key || die onboarding-nvidia "NVIDIA direct-save screen missing"
tap_from @lite_setup_key "Set up later" || die onboarding-later "Could not continue without API key"
show final-permission-summary @final_summary || die final-permission-summary "Final permission summary missing"
tap_from @final_summary "Continue" || die final-permission-summary "Could not continue without granting optional permissions"
show home-chat @farmer_home || die home-chat "Combined branded farming greeting and weather were not verified"
# Retain the farmer's profile, force a new process through the real launcher, and check
# that startup neither crashes nor falls back to onboarding after a skipped setup.
ad shell am force-stop "$app" || die reopen "Could not stop the emulator app"
ad shell am start -W -n "$app/me.rerere.rikkahub.LauncherActivity" > "$out/reopen.txt" 2>&1 || die reopen "Second launch failed"
show reopen-home @farmer_home || die reopen "Home did not survive a cold restart with existing data"

# Verify the four actual Home navigation controls in the release host, not
# merely their UI labels or the library-only native test activity. On this
# disposable skipped-permissions fixture, opening Scanner must not request
# or grant a runtime permission, import media, or call NVIDIA.
host_bottom_sweep() {
  local entry label marker expected_activity="me.rerere.rikkahub.RouteActivity"
  for entry in "Reports:Reports & History" "Scan:Crop Scanner" "Tools:Farm tools" "Profile:Farm profile"; do
    label="${entry%%:*}"; marker="${entry#*:}"
    expected_activity="me.rerere.rikkahub.RouteActivity"
    tap_from @farmer_home "$label" ||
      die "host-bottom-${label,,}" "Original Home tab was not uniquely actionable: $label"
    expected_activity="com.ramagro.ai.FarmToolsActivity"
    show "host-bottom-${label,,}" "$marker" ||
      die "host-bottom-${label,,}" "Wrong screen, permission modal or crash after tapping $label"
    ad shell input keyevent KEYCODE_BACK >/dev/null ||
      die "host-bottom-${label,,}-return" "Hardware Back failed"
    expected_activity="me.rerere.rikkahub.RouteActivity"
    expect @farmer_home ||
      die "host-bottom-${label,,}-return" "Back did not restore the original Home"
    if ! ad shell pidof "$app" | grep -Eq '^[[:space:]]*[0-9]+([[:space:]]+[0-9]+)*[[:space:]]*$'; then
      die "host-bottom-${label,,}-return" "App process missing after navigation"
    fi
  done
}
if [[ "$flavor" == stable ]]; then host_bottom_sweep; fi
capture_named_scroll_section home-quick @farmer_quick @home || die home-quick "Both question modes, crop scanner and forecast required on Home"
if [[ "$flavor" == stable ]]; then
  deadline=$((deadline+25))
  tap_from @farmer_quick "View forecast" && show home-direct-weather @weather_home ||
    die home-direct-weather "Home forecast did not reach canonical Weather"
  if ui find "$LAST" "$app" @weather_picker; then
    die home-direct-weather "Home forecast opened an unsolicited GPS picker"
  fi
  back_expect @home || die home-direct-weather-return "Back did not return to original Home"
fi
capture_named_scroll_section home-scanner-tools @farmer_tools @home || die home-scanner-tools "Farm tools and crop calendar required after scrolling Home"
# Restore Home's actual top without opening or transmitting anything.
for home_up in 1 2 3 4 5; do
  if expect @farmer_home; then break; fi
  expect @home || die home-scroll "Lost Home while restoring top"
  home_point=$(ui scroll "$LAST" "$app") || die home-scroll "Home not scrollable"
  read -r home_a home_b home_c home_d <<< "$home_point"
  ad shell input swipe "$home_c" "$home_d" "$home_a" "$home_b" 350 >/dev/null || die home-scroll "Cannot scroll back to greeting"
done
expect @farmer_home || die home-scroll "Top greeting/Weather not restored"
tap_from @home "App notifications" && show app-notifications @app_notices || die app-notifications "Home must expose active app-owned alerts without reading device messages"
back_expect @home || die app-notifications-return "Could not return from app alerts"
# New chats expose the overflow as well. Record the actual menu now so a later
# optional settings page cannot consume the entire evidence budget.
tap_from @home "More Options" && show chat-options @chat_options ||
  die chat-options "Fresh chat must expose AI Power and Search without Scheduled tasks, Share or voice"
record schedule PASS "Scheduled tasks removed from toolbar overflow as requested; no task queued"
record live-voice PASS "Removed voice entry not present"
tap_here "AI Power" && show ai-power @ai_power ||
  die ai-power "AI Power must open its explanatory sheet on the fresh installation"
back_expect @home || die ai-power-return "Could not return to fresh chat"
tap_from @home "Messages" && show conversation-drawer @drawer || die conversation-drawer "Verified drawer required"
if [[ "$flavor" == stable ]]; then
  tap_here "Settings" && show settings @farmer_settings_root || die settings "Simplified farmer Settings were not verified"
  deadline=$((deadline+25)) # bounded time for new passive owner route
  seek_tap @farmer_settings_root "@owner_dashboard_entry" && show owner-dashboard @owner_dashboard_unconfigured || die owner-dashboard "Owner portal not connected or browser action not disabled"
  back_expect @farmer_settings_root || die owner-dashboard-return "Owner dashboard Back did not return to Settings"
  seek_tap @farmer_settings_root "@farmer_display_entry" && show display-theme @farmer_display || die display-theme "Display & theme did not open"
  capture_background_replies
  back_expect @farmer_settings_root || die display-theme-return "Could not return to farmer Settings"
  seek_tap @farmer_settings_root "@farmer_ai_entry" && show automatic-models @farmer_models || die automatic-models "Automatic AI service was not verified"
  capture_named_scroll_section automatic-media @farmer_media "AI service" || die automatic-media "Separate consent-off media card missing after scrolling AI service"
  for ai_up in 1 2 3 4; do
    if expect @farmer_models; then break; fi
    expect "AI service" || die automatic-models-return "Lost AI service while scrolling"
    ai_point=$(ui scroll "$LAST" "$app") || die automatic-models-return "AI service not scrollable"
    read -r ai_a ai_b ai_c ai_d <<< "$ai_point"
    ad shell input swipe "$ai_c" "$ai_d" "$ai_a" "$ai_b" 350 >/dev/null || die automatic-models-return "Cannot scroll to automatic help"
  done
  expect @farmer_models || die automatic-models-return "Automatic help card did not return"
  providers
  seek_tap @farmer_settings_root "@permissions_hub" && show android-integration @farmer_permissions || die android-integration "Farmer core Permissions & Connections settings hub not verified"
  seek_tap @permissions_hub "@farmer_notification_row" || die permission-notification-channels "Could not expand notification review without granting"
  capture_named_scroll_section permission-notification-channels @farmer_permission_channels "Permissions & Connections" || die permission-notification-channels "Separate farm/reply notification channels not verified"
  seek_tap @permissions_hub "@farmer_connection_row" || die permission-ai-connection "Could not expand AI status without setting a key"
  capture_named_scroll_section permission-ai-connection @farmer_permission_ai "Permissions & Connections" || die permission-ai-connection "Truthful missing-key connection card was not verified"
  record legacy-permissions PASS "Farmer settings hide legacy permission and reader cards on verified pages; manifest and full composition separately tested"
  back_expect @farmer_settings_root || die android-integration-return "Could not return to farmer Settings"
  seek_tap @farmer_settings_root "@farmer_storage_entry" && show chat-storage @farmer_chat_storage || die chat-storage "Chat storage did not open"
  back_expect @farmer_settings_root || die chat-storage-return "Could not return to farmer Settings"
else
  tap_here "Settings" && show settings @settings_root || die settings "Release must expose its drawer Settings button"
  capture_phone_permission @settings_root
  # The root LazyColumn is traversed in source order (SettingPage.kt). Only inspect
  # the named entry pages; never touch their configuration switches, external links,
  # backup/import/export buttons, device permissions, server or generation buttons.
  settings_page advanced-settings "Advanced Settings" "Theme Settings" "Color Mode" "UI Customization"
  seek_tap @settings_root "Default Models" && show automatic-models @lite_models ||
    die automatic-models "Single Automatic NVIDIA route and global power not verified"
  capture_named_scroll_section automatic-media @lite_media "Default Models" ||
    die automatic-media "Separate consent-off media card missing after scrolling the same Default Models page"
  back_expect @settings_root || die automatic-models-return "Could not return to Settings"
  providers
  seek_tap @settings_root "@permissions_hub" && show android-integration @integration || die android-integration "Permissions & Connections settings hub not verified"
  capture_named_scroll_section setup-accessibility @phone_card "Permissions & Connections" || die setup-accessibility "Accessibility review card missing in Settings"
  back_expect @settings_root || die android-integration-return "Could not return to Settings"
  settings_page chat-storage "Chat Storage" "App storage" "Memory embeddings"
fi
if [[ "$flavor" == stable ]]; then
  seek_tap @farmer_settings_root "About" && show about "Source Code" ||
    die about "Stable About entry did not open"
  capture_named_scroll_section about-update "Check app updates" "About" ||
    die about-update "Manual update check was not visible on About"
  capture_named_scroll_section about-release-history "Open official release history" "About" ||
    die about-release-history "Official release history action unavailable"
  seek_tap "About" "Check previous app exit" ||
    die about-exit-diagnostic "Previous app exit local check unavailable"
  capture_named_scroll_section about-exit-diagnostic @previous_exit_result "About" ||
    die about-exit-diagnostic "No local recent-exit category shown"
  back_expect @farmer_settings_root || die about-return "Could not return to farmer Settings"
else
  settings_page about "About" "Source Code" "Architecture" "Device"
fi
back_expect @home @drawer || die settings-return "Cannot safely return to the original chat or drawer"

# The module-only navigation test cannot prove that LastChat actually exposes
# Farm Tools in the original drawer. Enter it from the real host, never from
# an explicit ADB Activity launch. First-run capture must stop before any
# Skip/Continue/location action; Back must return to LastChat's own Activity.
farm_host_entry() {
  local expected_activity="me.rerere.rikkahub.RouteActivity"
  if ! ui find "$LAST" "$app" @drawer; then
    tap_from @home "Messages" && expect @drawer ||
      die farm-host-sidebar "Could not open the original LastChat drawer"
  fi
  show farm-tools-sidebar @farm_sidebar ||
    die farm-host-sidebar "Weather and All AGRO AI Features were not both verified in the original drawer"
  tap_here "All AGRO AI Features" || die farm-host-tap "All AGRO AI Features drawer row was not uniquely actionable"
  expected_activity="com.ramagro.ai.FarmToolsActivity"
  show farm-tools-entry @farm_embedded_tools ||
    die farm-host-entry "Drawer did not foreground the already-configured native tools directory"
  # Capture named screens and exact component names, without duplicate setup.
  ad shell dumpsys activity activities > "$out/farm-entry-activities.txt" 2>&1 &&
    ui foreground "$out/farm-entry-activities.txt" "$app" "$expected_activity" ||
    die farm-host-entry "Native Farm Tools component not resumed"
  ad shell input keyevent KEYCODE_BACK >/dev/null || die farm-host-return "Hardware Back failed"
  expected_activity="me.rerere.rikkahub.RouteActivity"
  show farm-tools-return @home @drawer ||
    die farm-host-return "Back did not return to original LastChat Activity"
  record farm-host-route PASS "Original drawer opened embedded FarmToolsActivity directly, no duplicate onboarding; Back resumed RouteActivity; no permission/location action"
}
if [[ "$flavor" == stable ]]; then farm_host_entry; fi

for row in "Weather"; do
  if ! ui find "$LAST" "$app" @drawer; then
    if ! tap_from @home "Messages" || ! expect @drawer; then die "$row" "Drawer unavailable"; fi
  fi
  if ! tap_here "$row"; then die "$row" "Drawer entry not uniquely actionable"; fi
  if [[ "$row" == Weather ]]; then
    # First launch attempts an opted-in area in the foreground. A real saved area
    # or an actionable no-fix fallback is acceptable on this no-GPS emulator.
    # Never expect a modal to reappear without a user tap.
    show weather-home-initial @weather_home || die weather-home-initial "First visit did not show the forecast dashboard"
    if ui find "$LAST" "$app" @weather_picker; then
      die weather-auto-modal "Weather opened a location dialog without a location-action tap"
    fi
    if ui find "$LAST" "$app" "Choose a location"; then
      ui find "$LAST" "$app" "Choose a town or village for a local forecast." ||
        die weather-no-fix "Unresolved weather location has no visible fallback hint"
      tap_here "Choose a location" && show weather-location @weather_picker ||
        die weather-picker "Explicit fallback button did not open the location choices"
      record weather-first-visit PASS "No automatic fix available on emulator; explicit location fallback opened on tap, never a repeated modal"
    else
      tap_here "Weather options" && expect "Remove saved location" ||
        die weather-saved-area "Weather displayed no choose action, but a real saved-area state could not be verified"
      tap_here "Change location" && show weather-location @weather_picker ||
        die weather-picker "Saved-location change action did not open the location choices"
      record weather-first-visit PASS "Verified accessible saved-area removal control; location picker opened only through explicit Change location"
    fi
    # The location picker discloses the public approximate area up front; the
    # explicit Use my location tap now starts acquisition without a second
    # confirmation. This disposable UI sweep must not send location to a live
    # provider; fake-location Compose regressions exercise the actual tap.
    ui find "$LAST" "$app" "Approximate area only, sent to Open-Meteo for weather. No movement tracking." ||
      die weather-device-consent "Single-step approximate location disclosure was not visible"
    ui tap "$LAST" "$app" "Use my location" >/dev/null ||
      die weather-device-action "Explicit location action was not uniquely actionable"
    show weather-device-consent @weather_picker || die weather-device-consent "Could not capture the disclosed one-step location picker"
    record weather-device-action PASS "Disclosed and uniquely actionable location button; no real location request from smoke test"
    tap_here Cancel && show weather-home @weather_home || die weather-picker-back "Could not return to native forecast without a location request"
    if [[ "$flavor" == stable ]]; then
      deadline=$((deadline+30))
      tap_here "Weather options" && expect @weather_background_menu && tap_here "Background weather & alerts" &&
        show weather-background-off @weather_background_off || die weather-background-off "Default-off consent panel or no-GPS disclosure was not verified"
      tap_here Close && expect @weather_home || die weather-background-return "Could not close background forecast consent without side effects"
    fi
    # The scroll traverses the canonical page, including viewports without
    # the initial brand/hourly anchors. Keep the persistent toolbar guard.
    seek_tap @weather_scaffold "Next 12 hours" && expect "Next 24 hours" && tap_here "Next 24 hours" &&
      show weather-hour-range "Next 24 hours" || die weather-range "12/24 hour selector did not change"
    if [[ "$flavor" == stable ]]; then
      deadline=$((deadline+120)) # bounded additional viewport captures
      capture_unified_weather_sections || die weather-unified-scroll "The full native unified Weather page was not captured; inspect section evidence"
    fi
  fi
  back_expect @home @drawer || die drawer-page-return "Could not return after a passive drawer page"
done
if ui find "$LAST" "$app" @drawer; then back_expect @home || die drawer-return "Drawer did not close"; fi


# On this disposable emulator only, exercise an actually typed local command after the
# passive screen sweep. No API key, network provider, Accessibility service or Gmail send.
if [[ "$flavor" == stable ]]; then
  python3 tools/ci/check-direct-app-open.py "$serial" "$app" "$out/direct-open" ||
    die direct-app-open "Foreground typed command did not launch or return its local receipt"
  record direct-app-open PASS "Real composer opened Android Settings; Back returned to the local receipt"
  # Last test: allow the unsent draft to remain open for evidence; never send it or configure a model.
  python3 tools/ci/check-farm-ai-draft.py "$serial" "$app" "$out/farm-ai-draft" --fresh-keyless ||
    die farm-ai-draft "Fresh keyless Farm Ask did not produce the real editable unsent fallback"
  record farm-ai-draft PASS "Question-only Ask opened the exact editable unsent fallback on the fresh keyless emulator; private-summary review covered separately by Compose"
fi
exit "$permissions_rc"

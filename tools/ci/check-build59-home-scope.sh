#!/usr/bin/env bash
# Build 59 owner explicitly chose design 01 for the map and weather cards only.
# All other Home UI, assets, font, navigation and real farmer animations stay exact.
set -euo pipefail
base=${1:-f617a6ad4b1da6ba07f0b87269ec26a5da6f84df}
cd "$(git rev-parse --show-toplevel)"
git cat-file -e "$base^{commit}"
paths=(
  app/src/main/java/me/rerere/rikkahub/ui/components/chat/NewChatContent.kt
  app/src/main/java/me/rerere/rikkahub/ui/components/chat/HostFarmBottomNavigation.kt
  app/src/main/java/me/rerere/rikkahub/ui/components/chat/AgroLogoOrbit.kt
  app/src/main/res/drawable-nodpi/farmer_greeting.webp
  app/src/main/res/drawable-nodpi/farmer_greeting_still.webp
  app/src/main/res/font/google_sans_flex.ttf
  app/src/main/res/mipmap-anydpi-v26
  app/src/main/res/mipmap-hdpi
  app/src/main/res/mipmap-mdpi
  app/src/main/res/mipmap-xhdpi
  app/src/main/res/mipmap-xxhdpi
  app/src/main/res/mipmap-xxxhdpi
  farmtools/src/main/res/drawable-nodpi/farmer_mascot.webp
  farmtools/src/main/res/drawable-nodpi/farmer_omni_idle.webp
  farmtools/src/main/res/drawable-nodpi/farmer_omni_tap.webp
  farmtools/src/main/res/drawable-nodpi/farmer_omni_weather.webp
  farmtools/src/main/res/drawable-nodpi/farmer_omni_welcome.webp
)
git diff --exit-code "$base" -- "${paths[@]}"
python3 - "$base" <<'PY'
from pathlib import Path
import subprocess,sys
p="app/src/main/java/me/rerere/rikkahub/ui/components/chat/FarmerHomeDashboard.kt"
before=subprocess.check_output(["git","show",f"{sys.argv[1]}:{p}"],text=True)
after=Path(p).read_text()
def protected(text):
    # Only imports, reviewed shared forecast state hook, and two authorized cards can differ.
    markers=("@Composable private fun HomeMapShortcut(", "private data class HomeTile(", "@Composable private fun HomeWeatherMetricTable(")
    assert all(text.count(m)==1 for m in markers), "Home structure missing/ambiguous"
    i,j,k=(text.index(m) for m in markers)
    assert i<j<k
    prefix="\n".join(x for x in text[:i].splitlines() if not x.startswith("import "))
    start="    val refreshRequests = remember { Channel<Unit>(Channel.CONFLATED) }"
    end="    val animationEnabled = LocalChatAnimationsEnabled.current"
    assert prefix.count(start)==1 and prefix.count(end)==1 and prefix.index(start)<prefix.index(end)
    prefix=prefix[:prefix.index(start)] + prefix[prefix.index(end):]
    return prefix,text[j:k]
assert protected(before)==protected(after), "Unauthorized changes outside Home map/weather cards"
print("PASS: approved Home UI unchanged outside two selected weather/map cards, original artwork intact")
PY

#!/usr/bin/env bash
# Build 55 scoped release review. Baseline is the exact verified Build 54 checkout.
# This script is a local integration gate, not a permanent ban on future Home work.
set -euo pipefail
base=${1:-3ef70455f2e73486ccc189cfd4fda2e28e6ce4c6}
cd "$(git rev-parse --show-toplevel)"
git cat-file -e "$base^{commit}"
# No change to layout, original greeting/art, weather-card metrics/glyph, logo,
# shared font/theme, bottom navigation or input UI, including resource translations.
# Weather route wiring in RouteActivity/FarmToolsActivity is intentionally checked
# separately by real navigation tests. Weather data may gain provider capabilities.
paths=(
  app/src/main/java/me/rerere/rikkahub/ui/components/chat/FarmerHomeDashboard.kt
  app/src/main/java/me/rerere/rikkahub/ui/components/chat/NewChatContent.kt
  app/src/main/java/me/rerere/rikkahub/ui/components/chat/HostFarmBottomNavigation.kt
  app/src/main/java/me/rerere/rikkahub/ui/components/chat/AgroLogoOrbit.kt
  app/src/main/java/me/rerere/rikkahub/ui/components/ai/MinimalChatInput.kt
  app/src/main/java/me/rerere/rikkahub/ui/pages/weather/WeatherStyle.kt
  app/src/main/java/me/rerere/rikkahub/ui/pages/weather/WeatherDisplayPlace.kt
  app/src/main/java/me/rerere/rikkahub/weather/HomeDaylight.kt
  app/src/main/java/me/rerere/rikkahub/ui/theme
  app/src/main/res/values/farmer_home.xml
  app/src/main/res/values-hi/farmer_home.xml
  app/src/main/res/values/home_weather_metrics.xml
  app/src/main/res/values-hi/home_weather_metrics.xml
  app/src/main/res/values/home_app_notices.xml
  app/src/main/res/values-hi/home_app_notices.xml
  app/src/main/res/drawable-nodpi/farmer_greeting.webp
  app/src/main/res/drawable-nodpi/farmer_greeting_still.webp
  app/src/main/res/font/google_sans_flex.ttf
  app/src/main/res/mipmap-anydpi-v26
  app/src/main/res/mipmap-hdpi
  app/src/main/res/mipmap-ldpi
  app/src/main/res/mipmap-mdpi
  app/src/main/res/mipmap-xhdpi
  app/src/main/res/mipmap-xxhdpi
  app/src/main/res/mipmap-xxxhdpi
  farmtools/src/main/java/com/ramagro/ai/ui/screens/HomeScreen.kt
)
git diff --exit-code "$base" -- "${paths[@]}"
# These helpers are shared with Home. Additional Weather-only code can live in
# the same file, but pre-existing number/time/measure formatting must be exact.
python3 - "$base" <<'PY'
import pathlib, subprocess, sys
base=sys.argv[1]
p='app/src/main/java/me/rerere/rikkahub/ui/pages/weather/WeatherPresentation.kt'
old=subprocess.check_output(['git','show',f'{base}:{p}'],text=True)
new=pathlib.Path(p).read_text()
start=old.index('internal fun number(')
end=old.index('internal fun forecastAtHour(')
assert old[start:end] in new, 'Home-shared number, measure or time formatting changed'
PY
printf 'PASS: Build 54 Home visual source, artwork, theme, navigation and shared formatting unchanged.\n'
printf 'NOTE: actual Android Home pixel/semantics/navigation proof still required.\n'

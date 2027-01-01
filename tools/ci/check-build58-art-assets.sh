#!/usr/bin/env bash
# Build 58 preserves the user-approved Build 57 Home UI 2 and farmer artwork.
# Playback/visibility code may improve; do not require animation when Android
# requests reduced motion or when a screen is hidden.
set -euo pipefail
base=${1:-8c087de6f399511ef882757df41af43e94c7b774}
cd "$(git rev-parse --show-toplevel)"
git cat-file -e "$base^{commit}"
paths=(
  app/src/main/java/me/rerere/rikkahub/ui/components/chat/FarmerHomeDashboard.kt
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
printf 'PASS: approved Build 57 Home layout and original farmer artwork preserved. Actual runtime motion checks remain separate.\n'

# Farmer mascot animation assets

The existing clean artwork `farmtools/src/main/res/drawable-nodpi/farmer_mascot.webp` remains the static fallback across Home and Weather. Four compact animated WebP files are derived from distinct Google Vids (Omni) 720p free-allocation videos of the original mascot artwork. The 1080p model setting was unavailable. No voice or audio is included. The original generated videos are preserved separately; initial inherited tooth-visible poses were trimmed and the original character was isolated using transparent matte processing. The extended weather pointer arm and fingers are preserved.

| Asset | Dimensions | Frames | Runtime | Bytes | SHA-256 |
|---|---:|---:|---:|---:|---|
| Open-palms welcome (`farmer_omni_welcome.webp`) | 320×281 | 85 | 8.5s | 820,558 | `93c8cb413e4c2cf5065153df5e9b4f587acd976d897aeab70f0c75856386d02c` |
| Calm idle (`farmer_omni_idle.webp`) | 320×281 | 82 | 8.2s | 786,736 | `45d2eb6ec2b9eee3fc065c1a8447c038547198addafce0cd14644ed8e9d02c61` |
| One-hand wave (`farmer_omni_tap.webp`) | 320×281 | 90 | 9.0s | 897,304 | `c799f48edb84ccc92d220b3641ea35aed39c3e699c7fc05ea29705873f18f776` |
| Weather pointer (`farmer_omni_weather.webp`) | 360×262 | 87 | 8.7s | 872,188 | `d505dad8d306bea121af22eab9c339cb51a79371d4e4a925a179904d5a47e832` |

Total source asset size: 3,376,786 bytes (3.22 MiB); compressed APK size must be measured after build. All four WebPs are RGBA, 10 fps, finite loop count, and local to a single shared FarmTools resource set. There is no new media player or network dependency. Home plays welcome→idle→still, taps wave→still; Weather plays pointing→still and taps may replay it. Both stop when no longer visible or reduced motion/disabled. The player reads only the bundled 100 ms replacement frames, decodes each as a still WebP off the UI thread and draws an immutable snapshot in Compose. Unsupported frames fall back to the still. Test on physical devices as well as the emulator.

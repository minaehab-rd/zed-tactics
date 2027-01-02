# Zed Tactics (MVP)
Kotlin, SurfaceView + Canvas. No art or audio assets.

## Build
Android Studio (JDK 17): open the folder, then Run. CLI: `./gradlew assembleDebug`
APK: `app/build/outputs/apk/debug/`. GitHub Actions also builds it on push.

## Controls
- Tap a card to select; tap the map to move. Tap the lower card edge for AUTOFIRE.
- Tap the APC to select and drive it. Its cannon fires automatically.
- TLAM-C, then tap the map. Drag to pan, pinch to zoom.
- ABORT or timer end calls the helicopter; stand on the white circle to extract.

## Code
World.kt: simulation, pooling, spatial grid. GameView.kt: loop, rendering, HUD, input. Sfx.kt: tones.

## Limits
Zombies steer and slide around walls (no A*). Not yet tested on a device.

# Battle Companion for Pokémon GO

An unofficial Android overlay that reads visible Trainer Battle screens and offers compact suggestions for keeping or switching Pokémon. Screen recognition runs on the device using Android MediaProjection and Google ML Kit text recognition. The app does not modify Pokémon GO.

## Preview

![Compact battle HUD showing KEEP and move estimates](docs/battle-hud.png)

![Expanded HUD showing the detected team](docs/team-hud.png)

## Features

- Detects visible Pokémon names and the active matchup using OCR and repeated observations.
- Shows KEEP or SWITCH advice using the detected team, type effectiveness and move data.
- Displays fast and charged move estimates for both sides. A question mark indicates a prediction and a check mark indicates a move observed on screen.
- Measures visible HP bar changes after charged attacks and shows observed HP loss when available. Otherwise the HUD labels matchup values as effective power, which is not exact HP damage.
- Gives one shield verdict at an incoming attack: use a shield if the available damage estimate would leave the active Pokémon below 30% HP. Estimated and observed evidence are distinguished.
- Infers fast hits from stable HP bar changes and tracks energy as a range because a fast move's identity may be unknown. Switch advice considers stored energy and a tracked switch cooldown.
- Saves observed battle events locally and offers a step-through event replay. A win or loss is shown only when the result banner is recognized.
- Expands on tap to show the detected team and more details. Drag the header to reposition the HUD and tap × to close the expanded panel.
- Supports correcting fainted status from the expanded battle panel. Reset clears the current battle state and Stop ends capture.
- Returns to a small Battle Companion Mode control outside active battles.

## Use on Android

1. Build and install the app on an Android device.
2. Open Battle Companion and tap **Launch HUD Overlay**.
3. Grant display over other apps permission if prompted, then launch again and approve screen capture.
4. Open Pokémon GO and select your team. Tap the HUD to inspect detected names.
5. During a Trainer Battle, read the compact recommendation or tap to expand it.

Screen capture and overlay permissions are required. Stop capture using the app or the expanded HUD when finished.

## Build from source

Requirements include JDK 17, Android SDK with platform 36, and Gradle 8.11.1. Android 8.0 or newer is required by the app.

Open the project in Android Studio, or set `ANDROID_HOME` to your SDK and run the following from the project root.

```sh
gradle :app:assembleDebug
```

The debug APK is generated at `app/build/outputs/apk/debug/app-debug.apk`. Install it with `adb install -r app/build/outputs/apk/debug/app-debug.apk`.

## Project structure

- `Main.java` handles permissions and capture startup.
- `Capture.java` captures frames, runs OCR and displays the movable overlay.
- `BattleState.java` tracks names, team state and observed moves.
- `Dex.java` reads local move and type data and scores matchups.
- `CombatInsights.java` tracks observed HP loss, energy ranges, and shield advice.
- `SessionStore.java` and `SessionActivity.java` save and replay local battle events.
- `app/src/main/assets` contains the local reference tables.
- `capture_frames.py` captures local diagnostic screenshots through ADB. Adjust its ADB path for your machine before use.

## Limitations

OCR can miss names, moves, and result banners during animations or on different screen layouts. Fast hits inferred from HP bars may be missed or merged, so energy is a range rather than an exact counter. CP alone does not reveal level, IVs, or battle stat changes; unobserved move damage remains an estimate. A result that was not seen is labeled unknown. Event replay is a timeline of observations, not a video recording. Recognition and latency vary by device. Check the game’s terms before using third-party overlays.

Battle Companion is unofficial and is not affiliated with Pokémon GO or its rights holders. Pokémon names and related marks belong to their respective owners.

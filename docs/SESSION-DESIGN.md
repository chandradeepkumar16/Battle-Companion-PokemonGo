# Observed battle sessions

Battle Companion starts a local session after OCR confirms both active Pokémon. It records confirmed identity changes, inferred fainting, and recognized opponent charged moves. Sessions end when battle labels leave the screen. The history screen replays stored events. Screen frames are not saved.

The HUD reads Pokémon names and move announcements with on-device ML Kit OCR. The local move and type tables provide matchup estimates. No MCP server is connected to the Android app.

## Shield guidance

During an incoming charged attack, the HUD shows **USE SHIELD** or **TAKE HIT**. It compares current visible HP with damage learned from a previous unshielded hit by the same opponent move against the same player Pokémon. If no matching hit has been observed, it uses a lower-confidence projection from local move power and type effectiveness. Shield icons are read from the captured frame. An attack already in progress is not retroactively identified before its announcement appears.

The health bar detector searches the player side of the portrait battle screen for the bar outline and reads green, yellow, or red fill. Damage learning requires a confirmed charged move, readable HP before and after, and no observed player shield loss. Learned losses are stored locally in app preferences. A move can have different damage in another battle because levels, stats, buffs, and other conditions vary. The HUD is decision support rather than an exact damage calculator.

## Energy limits

Opponent energy is bounded after a confirmed charged move. Since individual fast attacks are not reliably visible to OCR, both sides' energy may remain unknown or uncertain. The app does not present a precise energy total without evidence.

## Build

The debug APK builds with `gradle :app:assembleDebug` and appears at `app/build/outputs/apk/debug/app-debug.apk`. Screen capture needs fresh Android MediaProjection consent after an install or service restart.

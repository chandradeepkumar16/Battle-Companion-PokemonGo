# Battle Companion for Pokémon GO

**An Android assistant for clearer decisions during Trainer Battles.**

Battle Companion reads visible battle screens, tracks the active matchup and presents concise guidance in a movable overlay. Recognition and battle analysis run on the device. The app is unofficial and does not modify Pokémon GO.

## Experience

### Live guidance

<table>
  <tr>
    <td align="center" width="50%"><strong>Battle recommendation</strong></td>
    <td align="center" width="50%"><strong>App dashboard</strong></td>
  </tr>
  <tr>
    <td align="center" valign="top"><img src="docs/battle-hud.png" alt="Compact battle recommendation" width="260"></td>
    <td align="center" valign="top"><img src="docs/app-dashboard.jpg" alt="Battle Companion dashboard" width="260"></td>
  </tr>
  <tr>
    <td align="center" valign="top">See KEEP or SWITCH while the matchup changes.</td>
    <td align="center" valign="top">Launch the overlay or open battle history from the dashboard.</td>
  </tr>
  <tr>
    <td align="center" width="50%"><strong>Team overview</strong></td>
    <td align="center" width="50%"><strong>Shield guidance</strong></td>
  </tr>
  <tr>
    <td align="center" valign="top"><img src="docs/team-selection.jpg" alt="Detected team during party selection" width="260"></td>
    <td align="center" valign="top"><img src="docs/shield-prompt.jpg" alt="HUD showing shield guidance and uncertainty" width="260"></td>
  </tr>
  <tr>
    <td align="center" valign="top">Expand the HUD to inspect the detected team.</td>
    <td align="center" valign="top">The HUD shows shield guidance and indicates when damage or energy is uncertain.</td>
  </tr>
</table>

### After a Pokémon faints

<p align="center"><img src="docs/replacement-keep.png" alt="Battle Companion recognizes Simisear after Hitmontop faints and recommends KEEP" width="300"></p>

The HUD reads the replacement from the battle screen, clears its stale fainted state and waits for the matchup to settle before suggesting another switch. In this live check, the game and HUD both show Simisear, and the advice is **KEEP**.

### After the battle

<table>
  <tr>
    <td align="center" width="50%"><strong>Battle history</strong></td>
    <td align="center" width="50%"><strong>Event timeline</strong></td>
  </tr>
  <tr>
    <td align="center" valign="top"><img src="docs/battle-history.jpg" alt="Saved battle history list" width="260"></td>
    <td align="center" valign="top"><img src="docs/battle-timeline.jpg" alt="Battle event timeline with replay controls" width="260"></td>
  </tr>
  <tr>
    <td align="center" valign="top">Browse battles saved on the device.</td>
    <td align="center" valign="top">Review recorded events and step through the matchup.</td>
  </tr>
</table>

## Capabilities

| Capability | Experience |
| --- | --- |
| Battle recognition | Tracks visible Pokémon names and active matchups across frames. |
| Switch guidance | Suggests KEEP or SWITCH using matchup data, estimated energy and tracked cooldown. Waits for confirmed names and avoids marginal voluntary switches or immediate repeat switches after a faint. |
| Move information | Shows fast and charged move names and effective power for both sides. ✓ marks observed charged moves, ? marks predictions and ~ marks estimated fast moves. |
| Shield guidance | Suggests USE SHIELD or TAKE HIT using estimated remaining HP and the 30% threshold. |
| Battle history | Stores observed events locally and offers a step-through timeline. Results appear when recognized. |
| Adaptive overlay | Adjusts to move text, supports dragging and expands for additional details. Its background opacity cycles through 70%, 55% and 85% while text remains fully visible. |

## Architecture

```mermaid
flowchart TD
    A[Visible battle screen] --> B[Android screen capture]
    B --> C[On-device text and visual recognition]
    C --> D[Battle state tracking]
    E[Local move and type data] --> F[Battle analysis]
    D --> F
    F --> G[Movable battle overlay]
    D --> H[Local event history]
    H --> I[Battle timeline]
```

Screen capture supplies frames to the recognition layer. The state tracker combines observations across frames to reduce transient errors. Battle analysis uses the tracked state and local reference data to produce move, switch and shield guidance. Observed events are saved for later review.

## How it works

```mermaid
sequenceDiagram
    participant Game as Game screen
    participant Reader as Recognition
    participant State as Battle state
    participant HUD as Overlay
    Game->>Reader: Visible screen frames
    Reader->>State: Names, moves and visual signals
    State->>State: Confirm changes across frames
    State->>HUD: Updated matchup guidance
    HUD-->>HUD: Resize to visible information
```

1. **Capture** — Grant screen capture and overlay permission when launching the assistant.
2. **Recognize** — Read visible names, moves, health bars and other battle indicators.
3. **Analyze** — Compare type effectiveness and available move information. Track estimated energy and switch availability.
4. **Guide** — Display a compact recommendation and show shield advice during an incoming charged attack.
5. **Review** — Open battle history to explore recorded events and recognized results.

## Using the assistant

Open Battle Companion, launch the HUD and approve the Android permission prompts. Open Pokémon GO and select your team. Drag the overlay to a convenient position and tap it to expand details. Use the dismissal control or stop capture when finished.

To change transparency, expand the HUD and tap **HUD BACKGROUND**. The control cycles through three opacity levels.

## Privacy and accuracy

Recognition and battle analysis run locally. History stores event observations on the device. Screen text can be obscured during animations, and fast hits can be missed or merged. Move predictions, energy ranges and damage estimates reflect these limits. Effective power is a matchup measure and does not represent exact HP damage. Results remain unknown when the outcome banner cannot be read.

## Project requirements

The Android app supports Android 8.0 and newer. Building from source requires JDK 17, Android SDK platform 36 and Gradle 8.11.1.

## Attribution

Battle Companion is unofficial and is not affiliated with Pokémon GO or its rights holders. Pokémon names and related marks belong to their respective owners. Review the game’s terms before using third-party overlays.

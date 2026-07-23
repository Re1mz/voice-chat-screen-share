# Art

Drawn by Reimz. All 16×16 RGBA except the mod icon, pixel art with hard edges — Minecraft
scales the interface by whole numbers, so soft edges turn to mush at 2× and 3×.

## In place

| File | Meaning |
|---|---|
| `assets/voice-chat-screen-share/icon.png` | Mod icon, 256×256. A monitor with a recording dot |
| `textures/gui/button_broadcast.png` | Go live publicly — white monitor |
| `textures/gui/button_broadcast_on.png` | Currently live — red monitor |
| `textures/gui/button_group.png` | Go live to the group — monitor with a head |
| `textures/gui/button_group_on.png` | Currently live to the group — red |
| `textures/gui/button_display_mode_eye.png` | Eye mode |
| `textures/gui/button_display_mode_cinema.png` | Cinema mode |
| `textures/gui/button_placement.png` | Placement — arrows |
| `textures/gui/head_icon.png` | The icon beside a streaming player, clicked to watch |
| `textures/gui/head_icon_watching.png` | Same struck through: you are watching, click to stop |

GUI textures live in `src/client/resources` since only the client draws them. The mod icon
lives in `src/main/resources` beside `fabric.mod.json`, which points at it.

## Not needed

Nothing further. Everything else is drawn in code:

- The red outline and dot on the live preview.
- The muted state of a head icon: the same texture drawn grey and not clickable.
- The two wide buttons, which carry text rather than artwork.
- Placement has no "on" state by design — pressing it closes the menu and takes over input
  entirely, so there is no menu left on which to show a lit button.

Player heads under the preview come from the players' own skins.

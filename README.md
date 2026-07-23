# Voice Chat Screen Share

Share your screen with other players in Minecraft - as a screen floating in the world in front
of you, or as a window inside the game.

An **unofficial** add-on for [Simple Voice Chat](https://modrinth.com/plugin/simple-voice-chat).
Not affiliated with, endorsed by, or supported by its author; please do not send bug reports
about this mod to them.

Fabric, Minecraft 26.2.

## What it does

- **Share your whole screen** to everyone nearby, or only to your voice chat group.
- **Watch as a hologram** - a screen floating in front of the streamer that turns with their
  head, or pinned to a fixed spot in the world.
- **Watch fullscreen or in a corner window** while you keep playing.
- **Desktop audio**, so viewers hear what you hear.
- Nothing is ever shown to anyone who did not click to watch it.

## Requirements

| | |
|---|---|
| Minecraft | 26.2, Fabric |
| Simple Voice Chat | 2.6.20 or newer, on both client and server |
| Sharing your screen | **Windows only** for now |
| Watching | any operating system |
| Server | needs this mod installed and one extra port open |

Linux and macOS players can watch other people's broadcasts normally; only sharing their own
screen is unavailable, and the mod says so rather than breaking.

## For server operators

Video does not travel over the Minecraft connection - pushing megabytes of picture through it
would stall the server tick for everyone, including players watching nothing. It uses a separate
port instead, the same arrangement Simple Voice Chat uses for voice.

Install the mod, start the server once, then edit
`config/voice-chat-screen-share.properties`:

```properties
# Turn the whole mod off. Players keep the mod installed; nothing can be shared.
enabled=true

# Only allow broadcasting to a voice chat group, never to the whole server.
# Worth considering on public servers: a group is people you chose to talk to.
group-broadcasts-only=false

# Port for the relay that carries video. Must be open, like the voice chat port.
port=24455

# Address players should connect to. Leave empty to use the one they joined on,
# which is right unless the relay runs on a different machine.
public-host=

# Largest picture height a player may broadcast: 480, 720 or 1080.
max-height=1080

# How many broadcasts one player may watch at the same time.
max-subscriptions-per-viewer=2
```

Most hosting panels assign the extra port for you rather than letting you pick one; put whatever
they gave you in `port`.

## Controls

All rebindable, under **Voice Chat Screen Share** in the controls screen.

| Key | |
|---|---|
| `G` | Open the menu |
| `B` | Start or stop sharing publicly |
| `Delete` | Panic - stop sharing immediately |

Right click the icon beside a broadcasting player's name to watch them; click again to stop.
Sneak and right click to hide a streamer entirely.

While a cinema screen is being placed, the scroll wheel moves it along your view, `Shift` scales,
`Ctrl` rotates, `Alt` tilts, and `Escape` finishes. A pinned window is dragged and resized while
the inventory is open.

## Privacy

Sharing a whole screen to strangers is the riskiest thing this mod does - notifications, private
messages and passwords all pass through the capture. So:

- Nothing is ever broadcast without a deliberate action. There is no autostart.
- Going public asks for confirmation **every time**.
- A live preview of exactly what is going out sits in the corner, with the faces of everyone
  watching beneath it.
- One key stops everything instantly.
- Viewers can hide any streamer, and operators can disable the mod or restrict it to groups.

## Performance and limits

Screen capture on Windows runs through GDI, which is paced against the desktop compositor and
tops out around **30 frames per second**. Capture and compression run on separate threads so a
frame costs the slower of the two rather than their sum, but 30 is the ceiling until the capture
is rewritten on the Desktop Duplication API.

Bandwidth, measured on a real desktop under use rather than estimated:

| Setting | Bitrate |
|---|---|
| 480p 15fps | ~2.4 Mbit/s |
| 720p 30fps | ~4.3 Mbit/s |
| 1080p 30fps | ~7.9 Mbit/s |

The screen is cut into 64 pixel tiles and only changed tiles are sent, which is what keeps these
numbers reasonable - an idle desktop costs almost nothing. Fullscreen video still saturates, and
no amount of tiling fixes that.

## Building

```
./gradlew build
```

Needs JDK 25. The jar lands in `build/libs/`.

## Licence

MIT. Simple Voice Chat itself is proprietary and is **not** bundled - this mod only compiles
against its published API, and players install it themselves.

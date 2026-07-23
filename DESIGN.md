# Voice Chat Screen Share — design

Living spec. Written down so decisions survive outside chat history.

## What it is

A Fabric client/server mod for Minecraft 26.2 that lets a player share their screen with
other players, either as a hologram rendered in the world or as a window inside the game.
An unofficial add-on to Simple Voice Chat, used for its group membership; **not** affiliated
with its author.

## Capture

- **Whole screen only**, never individual windows. Window capture brings minimised windows,
  hardware-accelerated browsers, and fullscreen games — all avoided by not doing it.
- Windows first, via JNA. Linux/macOS players can watch but not share; the mod must not
  break for them, it reports the limitation when they try to go live.

## Broadcast modes

Public and group broadcasts are **mutually exclusive** — one is active at a time.

**Public** — anyone in the world can watch. An icon appears next to the streamer's head;
clicking it opens the stream. Clicking again closes it.

**Group** — visible only to members of the streamer's Simple Voice Chat group, and only
through the streamer list in the mod menu. No head icon, no world hologram.

Enhanced Groups needs no integration: it manages ordinary Simple Voice Chat groups, which
the mod already sees through the voice chat API.

## Display modes (public broadcasts)

Toggled with a single button.

**Eye mode** (default) — the hologram sits 1 block in front of the streamer and follows
their head, as if projected from their eyes. It faces the people standing in front of them,
not the streamer. 1.5 blocks tall, 16:9, so 2.67 blocks wide.

The streamer never sees their own hologram — from behind it there is nothing. They get a
small preview in the top right corner instead, next to the live indicator.

Non-16:9 monitors are letterboxed with black bars rather than stretched.

**Cinema mode** — the hologram is placed at a fixed spot in the world and stays there
regardless of where the streamer looks.

### Placement (cinema mode only)

While placement is active the hologram pulses white, and the scroll wheel is taken over:

| Input | Effect |
|---|---|
| Scroll | Move along the look direction — up pushes away, down pulls closer |
| Shift + scroll | Scale |
| Ctrl + scroll | Rotate |
| Alt + scroll | Tilt |

Scrolling moves the hologram both away and closer along the look direction, depending on
which way the wheel turns. This is the same convention Litematica and Axiom use, so it should
already feel familiar.

**Placement is modal.** Choosing it closes the menu, and until Escape ends it nothing else
opens — not another menu, not the inventory. Placing a screen means aiming the whole body, so
anything that steals the view or the scroll wheel halfway through loses the placement. Escape
ends it and hands the scroll wheel back to the hotbar.

There is no lit state for the placement button, because pressing it leaves no menu on which to
show one. The hologram pulsing white is what says placement is running.

## Menu

Opened with a key bind. Small square buttons: go live, go live to group, toggle display
mode, placement. Wide buttons below: group streamer list, quality. Placement also gets its
own key bind.

### Group streamer list

Per streamer: avatar, name, and two buttons — watch fullscreen (closes on Esc), or pin to a
corner of the screen. The pinned window's position and size are adjusted from the inventory
screen, with a hint line under the window explaining this while the inventory is open.

### Quality

480p / 720p / 1080p, paired with 15 or 30 fps. The menu shows the expected bandwidth next to
each, because the honest numbers matter (see Bandwidth). Servers may cap the maximum.

**60 fps is not offered.** Measured on real hardware, GDI capture tops out at 33.5 ms per
frame — Windows paces screen copies against the desktop compositor, so there is no faster
answer to ask for. Reaching 60 would mean the Desktop Duplication API, which from Java means
hand-written COM and DXGI bindings; parked unless 30 proves too slow in practice.

## Live indicator

Top-right corner: the self-preview itself, outlined in bright red with a small dot in its
corner. Beneath it, the heads of the players currently watching, so the streamer always knows
who is on the other side.

Being live and seeing what is being shared are the same element rather than three competing
ones, which keeps the corner from filling up next to the vanilla potion effects.

## Bandwidth

Sending whole JPEG frames does not work at the higher settings, so the transport is
tile-based. The screen is cut into 64×64 tiles; each tile is hashed and only changed tiles
are sent, packed together and compressed as one image.

Measured on a real desktop under active use — a moving cursor, scrolling text, a terminal
printing — rather than estimated:

| Setting | Whole frames | **Measured, tiled** | Saving |
|---|---|---|---|
| 480p @ 15fps | ~5 Mbit/s | **2.4 Mbit/s** | 2× |
| 720p @ 30fps | ~24 Mbit/s | **4.3 Mbit/s** | 5.6× |
| 1080p @ 30fps | ~48 Mbit/s | **7.9 Mbit/s** | 6.1× |

For comparison, Discord delivers 720p30 in roughly 3 Mbit/s with a real video codec, so
tiling lands within striking distance of it without one. An idle desktop costs far less
again; fullscreen video still saturates, and no amount of tiling fixes that.

Round trip error measured at 1.2–1.9 of 255 per channel, which is invisible.

Every 60 frames the whole screen is sent, so a viewer arriving mid-broadcast starts from a
complete picture rather than a slowly filling mosaic.

## Privacy

Sharing the whole screen to strangers is the riskiest thing this mod does. Notifications,
private messages, and passwords all pass through the capture.

- Nothing is ever broadcast without a deliberate action. No autostart, ever.
- Going public always shows a confirmation first: what is about to be shared, and two
  buttons — go ahead, or think better of it. Every time, not just the first.
- A panic key that freezes the broadcast instantly — one key, not a menu.
- Stopping is the same button that started it.
- The live indicator, the self-preview, and the viewer heads, so being watched is never a
  surprise.
- Viewers can hide a specific streamer. Someone will broadcast something vile; this is when,
  not if. A hidden streamer's icon goes grey and stops responding to clicks, so it is obvious
  the mute is deliberate rather than the mod being broken.
- Server operators can disable the mod entirely or restrict it to group broadcasts, and cap
  quality.

Group broadcasting exists partly as the answer to all this: sharing with four people you are
already talking to is a very different risk from sharing with a public server.

## Relay

The relay runs inside the server-side mod on its own port, the same shape Simple Voice Chat
already has. Operators only have to open a port, which is a step they have taken before.

**TCP, not UDP.** Voice chat uses UDP because a lost 20 ms of speech is barely noticed. A lost
tile is different: it stays wrong on screen until the next keyframe, so a corrupt square would
sit there for up to two seconds. Screen sharing tolerates latency far better than it tolerates
damage, and TCP means no hand-rolled retransmission to get wrong.

**A slow viewer must not slow anyone else.** Every connection has its own outbound queue and
writer thread. When a queue fills, ordinary frames are dropped; keyframes clear the backlog and
take its place, since they are what recovery depends on. Someone on bad wifi falls behind and
catches up alone.

**Identity.** The relay port is open to the internet, so it cannot take a client's word for who
they are. The server mod issues each player a random secret over the already-authenticated game
connection, and the relay accepts only secrets it issued. Without this, anyone who found the
port could claim to be any player and watch group broadcasts they were never shown.

**Hostile input.** Every length arriving off the wire is checked against a limit before a byte
is allocated. A packet claiming a two-gigabyte frame is refused rather than believed.

## Build order

A vertical slice first: capture to encode to transport to one viewer seeing a picture, thin
but complete end to end. Everything else grows from a working chain rather than landing as
finished parts that have never met.

## Deferred

- **Desktop audio.** Wanted, but after the slice works. Viewers watch a silent picture for
  now and the streamer narrates over voice chat. The transport reserves timestamps and room
  for an audio track from the start, so adding it later is not a rewrite — synchronising
  audio bolted on afterwards is exactly the thing that cannot be fixed cheaply.
- Linux and macOS capture backends.
- Desktop Duplication capture, if 30 fps proves too slow.

## Settled

- A cinema hologram disappears when its streamer leaves.
- Icon and hologram are visible within 32 blocks.
- At most 2 streams watched at once.
- Six menu buttons: four square, two wide.
- "Group streamer list" means members of the streamer's voice chat group.

## Open questions

- Whether 1 block is too close for the eye-mode hologram; needs trying in game.

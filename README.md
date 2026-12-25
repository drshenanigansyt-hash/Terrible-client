# Terrible-client

A Fabric client-side ESP mod for Minecraft 1.21.11 (Java 21, Fabric Loader 0.20.1+, Fabric API 0.141.7+).

## Features

- **Right Shift menu** — animated Click GUI with a sidebar page per feature (Player ESP, Player Trails, Entity ESP, Freecam, Containers, Block ESP, Item ESP, Spawners, Structures, Base Finder, Sign Reader, Settings), grouped into Players, World, Base hunting and Client, each with its own accent colour, smooth toggles, sliders and colour swatches. Drag it by the top edge. Settings persist in `config/terribleclient.properties` (modules have their own config files).
- **Player ESP** — boxes, crosshair tracers, through-wall rendering, filled volume, health bars, name tags with distance/health, held + offhand items, armor pieces with enchantment names, facing arrows, an optional horizontal range ring, and health-based or smooth distance colours. Range and glow are horizontal, so from the surface you still see players deep underground (all the way to bedrock) inside loaded chunks.
- **Player Trails** — remembers where players were seen (local-only, zero packets): fading trail lines with jump breaks, last-seen marker boxes, and `Name (seen Ns ago)` labels after they leave range. 256m default record range (32–512m slider), 90s trail length, optional local action-bar seen/left alerts, on by default, own config (`terribleclient-trail.properties`).
- **Nearby Players HUD** — compact on-screen panel listing loaded players within horizontal range (default 256m) sorted by distance, with vertical offset, health/absorption, held item, and remembered last-seen players from Player Trails (`seen Ns ago`). Optional header, background, accent colour and max rows; own config (`terribleclient-hud.properties`), off by default.
- **Entity ESP** — boxes, crosshair tracers and name tags (name, distance, health) for non-player living entities (mobs, animals, armor stands, etc.); through-walls, range 16–256m (default 128m), colour, own config file.
- **Container ESP** — boxes/tracers for chests, barrels, shulkers, ender chests, dispensers/droppers/crafters, hoppers, furnaces, brewing stands.
- **Base Finder** — scores clues to player bases (storage, player-made blocks, dug tunnels) and shows places above a minimum score, with through-wall boxes, labels, and chat and sound alerts. Its range is horizontal and it scans every Y section of loaded chunks, so bases all the way down at bedrock are found and drawn through terrain while standing on the surface. Smarter rules: a lone ender chest or only a few chests is not a base; 6+ real chests or 9+ redstone components qualify as a base; common blocks and natural structure loot (villages, dungeons, trial chambers) are discounted so they don't false-flag.
- **Sign Reader** — shows the text of written signs from a distance and through walls, with optional alerts.
- **Spawners** — finds mob spawners (with the mob's name) and trial spawners.
- **Structures** — finds Ancient Cities, Trial Chambers, Bastion Remnants, End Cities, Nether Fortresses, Ocean Monuments, Desert Pyramids, Strongholds, Woodland Mansions, Ruined Portals, Villages, Trail Ruins, Ocean Ruins, Igloos, Pillager Outposts, Jungle Temples and Desert Wells using multi-block composition checks (single placed blocks such as a lone bell, crying obsidian, blue terracotta or end portal frame are ignored). Pick exactly which structure types to hunt on the Structures page; Trail Ruins and Ocean Ruins share a master toggle and also have individual toggles.
- **Keybind editor & config profiles** — open them from the menu's **Client → Settings** page. The keybind editor lists every module hotkey: click it, press a key or mouse button to bind, Backspace clears. Config profiles save every module's settings/selected blocks under a name (`config/terribleclient-profiles/<name>`) and load or delete them live.
- **Block ESP** — pick any block in the game from a searchable picker (`Block ESP` page → `Choose blocks...`), then highlight boxes/tracers around it in loaded chunks, with through-walls, range (8–256m, default 96m) and colour controls.
- **Item ESP** — highlight dropped items with boxes, crosshair tracers and name tags showing item name, stack count and distance; through-walls, range (8–256m, default 128m) and colour controls on its own menu page.
- **Freecam** — detaches the camera; look around anywhere in already-loaded chunks. Purely local; does not move the player or send extra packets.
- **Extended ranges** - raised defaults and slider caps: Player ESP 256m default / 512m max, Base Finder 256m / 512m, Containers 128m / 512m, Item ESP 128m / 256m, Block ESP 96m / 256m, Spawners 128m / 256m, Entity ESP 128m / 256m, Sign Reader 64m / 256m, Nearby HUD 256m / 32–512m, Structures 12 / 32 chunks. Every range is horizontal-only, so standing on the surface you still see targets all the way down at bedrock; actual reach is still capped by loaded chunks and the server's entity tracking range. Old saved configs are migrated up automatically.
- **Packet-clean** — no packets beyond vanilla; all ESP is local rendering of data the client already has.

## Packet-clean / anticheat visibility

Terrible Client deliberately never sends anything of its own:
- **No networking code**: no outgoing chat, commands, interactions, inventory clicks, movement changes, custom payloads or plugin channels. A full source audit finds zero packet/network API calls.
- **Build-time audit**: `./gradlew build` runs the `packetAudit` task, which fails the build if any packet/network/interaction API or a `getChunk(..., true)` chunk request is added under `src/`.
- **Local data only**: players, entities, block entities, signs, spawners and chunks come from data the server already sent to the client. Chunk lookups always use `getChunk(..., false)`, so no chunk requests are made.
- **Local feedback only**: alerts, action-bar toggles and menu sounds use `LocalPlayer.displayClientMessage` and the local `SoundManager` only.
- **Freecam is visual**: it moves only the local camera and zeroes local movement input; the player's position is unchanged and look rotation behaves like vanilla looking around.
- **Glow is local**: entity glow flags are set on the client-side entity object only.
- **Server-visible caveat**: Fabric Loader itself exposes the usual modded Fabric handshake/brand; nothing in this mod adds to it. Server-side anticheats only see the same packets a vanilla client sends, so detection would only be visual/behavioural (e.g. acting on hidden info or screenshots).

When adding features, keep this rule: **if it needs a packet, it doesn't belong in this client.**

## Controls

Every module has its own hotkey that **you** assign: open **Options → Controls → Key Binds** and look under **Terrible Client** (Player ESP, Freecam, Container ESP, Base Finder, Block ESP toggle, Block ESP picker, Item ESP, Sign Reader, Nearby HUD) and **Terrible Client Detectors** (Entity ESP, Spawner Detector, Structure Detector, Player Trails). All module hotkeys are unbound by default — nothing is bound until you pick a button. Toggling with a hotkey shows a short action-bar ON/OFF message.

| Key | Action |
| --- | --- |
| Right Shift | Open / close menu (always) |
| Unbound — choose in Controls | Toggle any module on/off |
| WASD / Space / Shift / Ctrl | Freecam move / up / down / boost (while Freecam is active) |

## Build

```
./gradlew build
```

Output jar: `build/libs/terribleclient-1.0.0.jar` (also `terribleclient-1.0.0.jar` in the repo root).

## Automatic updates (Windows)

Download `auto-update.bat` and `auto-update.ps1` into the same folder and double-click `auto-update.bat`. The first time, drag your profile's `mods` folder into the window and press Enter. Leave the window open: it checks GitHub every 2 minutes and installs new versions once Minecraft is closed.

## 3D menu models

Each of the 11 original menu pages has a model that turns as you move the pointer across the top of the page. Each model uses a texture with 16 views. Blender is only needed to change the art. To regenerate the set with Blender 4.2 and a JDK, run these commands from the project root before building.

```sh
blender -b -t 8 --python-exit-code 1 -P art/menu.py -- build/menu
java art/Pack.java build/menu
```

The first command also saves an editable `build/menu/Terrible-Models.blend`.

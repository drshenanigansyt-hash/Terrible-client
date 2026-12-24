# Terrible-client

A Fabric client-side ESP mod for Minecraft 1.21.11 (Java 21, Fabric Loader 0.20.1+, Fabric API 0.141.7+).

## Features

- **Right Shift menu** — animated Click GUI with a sidebar page per feature (Player ESP, Containers, Base Finder, Block ESP, Item ESP, Spawners, Structures, Sign Reader, Freecam), grouped into Players, World and Base hunting, each with its own accent colour, smooth toggles, sliders and colour swatches. Drag it by the top edge. Settings persist in `config/terribleclient.properties` (Block ESP in `config/terribleclient-blockesp.properties`).
- **Player ESP** — boxes, crosshair tracers, through-wall rendering, filled volume, health bars, name tags with distance/health/held item, and health-based or smooth distance colours.
- **Container ESP** — boxes/tracers for chests, barrels, shulkers, ender chests, dispensers/droppers/crafters, hoppers, furnaces, brewing stands.
- **Base Finder** — scores clues to player bases (storage, player-made blocks, dug tunnels) and shows places above a minimum score, with boxes, labels, and chat and sound alerts. Common blocks count for less near natural structures such as villages and dungeons.
- **Sign Reader** — shows the text of written signs from a distance and through walls, with optional alerts.
- **Spawners** — finds mob spawners (with the mob's name) and trial spawners.
- **Structures** — guesses at villages, trial chambers, ancient cities and more from their signature blocks.
- **Block ESP** — pick any block in the game from a searchable picker (`Block ESP` page → `Choose blocks...`), then highlight boxes/tracers around it in loaded chunks, with through-walls, range (8–128m) and colour controls.
- **Item ESP** — highlight dropped items with boxes, crosshair tracers and name tags showing item name, stack count and distance; through-walls, range (8–128m) and colour controls on its own menu page.
- **Freecam** — detaches the camera; look around anywhere in already-loaded chunks. Purely local; does not move the player or send extra packets.
- **Packet-clean** — no packets beyond vanilla; all ESP is local rendering of data the client already has.

## Controls

| Key | Action |
| --- | --- |
| Right Shift | Open / close menu |
| Unbound (set in Controls → Terrible Client) | Toggle Player ESP / Freecam / Block ESP picker |
| WASD / Space / Shift / Ctrl | Freecam move / up / down / boost (while Freecam is active) |

## Build

```
./gradlew build
```

Output jar: `build/libs/terribleclient-1.0.0.jar` (also `terribleclient-1.0.0.jar` in the repo root).

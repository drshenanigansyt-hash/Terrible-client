# Terrible-client

A Fabric client-side ESP mod for Minecraft 1.21.11 (Java 21, Fabric Loader 0.20.1+, Fabric API 0.141.7+).

## Features

- **Right Shift menu** — animated Click GUI with a sidebar page per feature (Player ESP, Containers, Base Finder, Freecam), each with its own accent colour, smooth toggles, sliders and colour swatches. Drag it by the top edge. Settings persist in `config/terribleclient.properties`.
- **Player ESP** (toggle with `P`) — boxes, tracers, through-wall rendering, filled volume, name tags with distance and health, distance-based colours.
- **Container ESP** — boxes/tracers for chests, barrels, shulkers, ender chests, dispensers/droppers/crafters, hoppers, furnaces, brewing stands.
- **Base Finder** — clusters of base-type block entities (storage, beds, enchanting tables, beacons, lecterns, conduits, jukeboxes, pots).
- **Freecam** (toggle with `F8`) — detaches the camera; look around anywhere in already-loaded chunks. Purely local; does not move the player or send extra packets.
- **Packet-clean** — no packets beyond vanilla; all ESP is local rendering of data the client already has.

## Controls

| Key | Action |
| --- | --- |
| Right Shift | Open / close menu |
| P | Toggle Player ESP |
| F8 | Toggle Freecam |
| WASD / Space / Shift / Ctrl | Freecam move / up / down / boost |

## Build

```
./gradlew build
```

Output jar: `build/libs/terribleclient-1.0.0.jar` (also `terribleclient-1.0.0.jar` in the repo root).

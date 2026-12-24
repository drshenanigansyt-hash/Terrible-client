# Terrible-client

A Fabric client-side ESP mod for Minecraft 1.21.11 (Java 21, Fabric Loader 0.20.1+, Fabric API 0.141.7+).

## Features

- **Right Shift menu** — tabbed Click GUI (Player ESP, Containers, Base Finder, Freecam) with switch toggles, sliders, colour pickers and draggable title bar. Settings persist in `config/terribleclient.properties`.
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

## Blender menu

Press Right Shift and move the pointer horizontally over a tab to turn its model.
Click anywhere in the tab to select it. The helmet, vault, relay station and
camera drone use 16 transparent views each. Minecraft draws a single textured
quad per tab. Blender is only needed to regenerate the art.

The tested build used Gradle 9.8.1 with `gradle -Ploom_version=1.19.7 build`
and Java 21 bytecode. To regenerate the textures from the project root using
Blender 4.2 and a JDK, run these commands before building.

```sh
blender -b -t 8 --python-exit-code 1 -P art/menu.py -- build/menu
java art/Pack.java build/menu
```

The first command also saves an editable `build/menu/Terrible-Models.blend`
and a lineup render. Use a background Blender process as shown because the
script starts with an empty scene. The packer checks each frame for clipping
and writes the four atlas textures under `src/client/resources/assets/terribleclient/textures/gui`.

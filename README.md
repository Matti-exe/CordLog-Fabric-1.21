# CordLog

A **Paper plugin** for Minecraft **1.21.11** that logs the position of every online player and
shows where everyone has been on a **built-in web map** of your world, like BlueMap, Dynmap or
squaremap do for terrain. Drop the jar into `plugins`, restart, open the map in your browser.

It is an updated, server-side take on the Fabric mod
[WAT (Where are they?)](https://github.com/AIP21/WAT-mod) by AIP21 and writes the same log format,
so the [Player Tracker Decoder app](https://github.com/AIP21/TrackerDecoderApp) can still read the
files.

Only player names and block positions are logged. Nothing is sent anywhere: the files and the map
stay on your server. Only use this on a server you run, or with the owner's permission.

## Installation

1. Download `CordLog-<version>.jar` (or build it, see below).
2. Put it into your server's `plugins` folder.
3. Restart the server. The logs appear in `plugins/CordLog/logs/`.
4. Open `http://<your server's address>:8150` in a browser (`http://localhost:8150` if the
   server runs on your own computer). If your host has a firewall, open port 8150 like you did for
   the Minecraft port, or pick another port with `web.port` in `config.yml`.

Needs Paper 1.21.11 (or a fork of it, e.g. Purpur) and Java 21. Nothing else to install: the web
server is built into the plugin.

## The web map

- **2D map** of the real terrain (rendered from your world, with shading like vanilla maps) with
  every logged path on top. Zoom from single blocks out to the whole world.
- **2.5D terrain** view: switch with the button at the top to see the terrain in 3D with every path
  at its real height. Drag to rotate, right-drag to move, scroll to zoom, double-click to look at
  another spot. A line from each player down to the ground shows how far above (or below, in red)
  the surface they are. The *Height* slider stretches the terrain so hills and caves stand out.
- **Show as** paths, points or a heatmap; **color by** player, height (Y) or time.
- **Timeline** at the bottom: drag it or press play (or the space bar) to replay what happened, with
  a trail of the last minutes or hours. The bars show when players were online.
- **Players online now** move live on the map (every 2 seconds).
- **Player list** with distance, lowest and highest Y; click a player to see their stats and a chart
  of their height over time, or use the target button to zoom to them.
- Hover a path for the exact time and position, right-click the map to copy a `/tp` command.
- The link in the address bar always points at what you're looking at, so you can share it.
- Works on phones too.

Terrain is drawn only from chunks that already exist: the map never generates new land. It is
rendered in the background around online players and spawn, and when you zoom in on the map.
`/cordlog render <radius>` renders a bigger area around you right away.

To keep the map private, set `web.password`. Your browser then asks for a password (any user name
works). Players with the `cordlog.exempt` permission are neither logged nor shown live.

## Log files and the Decoder app

One file per world and day, for example:

```
plugins/CordLog/logs/world-overworld-log-2026-12-19.txt
plugins/CordLog/logs/world_nether-nether-log-2026-12-19.txt
plugins/CordLog/logs/world_the_end-end-log-2026-12-19.txt
```

Each line is one player at one moment:

```
14:03:25; Steve; (-120, 64, 3500);
```

The web map reads these files. You can also still open them in the Player Tracker Decoder app;
load the files of **one dimension at a time**, since the app draws everything it loads on one map.

## Commands

All commands need the `cordlog.admin` permission (ops have it by default). `/wat` works as an alias.

| Command | What it does |
| --- | --- |
| `/cordlog` or `/cordlog status` | Show whether logging is on, the interval, the folder and counters |
| `/cordlog on` / `/cordlog off` | Turn logging on or off |
| `/cordlog interval <ticks>` | Change how often positions are logged (20 ticks = 1 second, minimum 20) |
| `/cordlog render [radius]` | Render the map terrain around you (default radius from the config, max 4096 blocks) |
| `/cordlog render cancel` | Stop rendering the tiles that are still waiting |
| `/cordlog reload` | Reload `config.yml` |

`/cordlog status` also shows the web map address.

## Permissions

| Permission | Default | Meaning |
| --- | --- | --- |
| `cordlog.admin` | op | Use `/cordlog` |
| `cordlog.exempt` | nobody | Players with this permission are never logged and never shown on the map |

## Config

`plugins/CordLog/config.yml`:

| Option | Default | Meaning |
| --- | --- | --- |
| `enabled` | `true` | Turn logging on or off |
| `interval-ticks` | `100` | How often positions are logged, in ticks (100 = every 5 seconds) |
| `log-folder` | `logs` | Folder for the log files inside `plugins/CordLog/` |
| `only-when-moved` | `false` | Only log a player again after they moved to another block (saves space with AFK players) |
| `log-spectators` | `true` | Also log players in spectator mode |
| `delete-after-days` | `0` | Delete logs older than this many days (`0` = keep forever) |
| `notify-players.enabled` | `false` | Show players a message on join that positions are logged |
| `notify-players.message` | | The message, in [MiniMessage](https://docs.advntr.dev/minimessage/format.html) format |
| `web.enabled` | `true` | Run the web map |
| `web.port` | `8150` | Port of the web map |
| `web.bind-address` | `""` | Network address to listen on; empty = all, `127.0.0.1` = only this computer |
| `web.password` | `""` | Password for the web map; empty = no password |
| `web.show-live-players` | `true` | Show where players are right now |
| `web.render.on-request` | `true` | Render terrain where someone zooms in on the map |
| `web.render.around-players` | `true` | Keep the terrain around online players and spawn up to date |
| `web.render.radius` | `256` | How far around players and spawn to render, in blocks |
| `web.render.refresh-after-minutes` | `30` | Re-render terrain that is older than this when someone looks at it |

Rendered terrain is stored in `plugins/CordLog/tiles/`. You can delete that folder at any time; it
is rendered again when needed.

## What's different from WAT

- Runs on Paper/Spigot-style servers instead of needing Fabric.
- Tracks every player in every world, including extra worlds (e.g. from Multiverse); each world
  gets its own files.
- Files are written on a background thread, so logging never lags the server.
- In-game `/cordlog` command, exempt permission, AFK filter, automatic deletion of old logs and an
  optional join notice.
- Timestamps always include seconds.
- A built-in web map instead of a separate desktop app, with real terrain, a 2.5D view, a timeline
  and live players.

## Building

Requires Java 21.

```bash
./gradlew build
```

The plugin jar ends up in `build/libs/`.

To work on the web map without a Minecraft server, `./gradlew runDevMap` starts it on
http://localhost:8150 with made-up terrain and players. The web app lives in
`src/main/resources/web/`.

## Credits and license

The log format and the idea come from [WAT](https://github.com/AIP21/WAT-mod) by AIP21
(MIT license). CordLog is its own code, released under CC0-1.0, see [LICENSE](LICENSE).

The web map includes [Leaflet](https://leafletjs.com) (BSD-2-Clause),
[Leaflet.heat](https://github.com/Leaflet/Leaflet.heat) (BSD-2-Clause) and
[three.js](https://threejs.org) (MIT). Their licenses are in
`src/main/resources/web/vendor/LICENSES.txt` and inside the jar.

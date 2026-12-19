# CordLog

A **Paper plugin** for Minecraft **1.21.11** that logs the position of every online player to
text files. It is an updated, server-side take on the Fabric mod
[WAT (Where are they?)](https://github.com/AIP21/WAT-mod) by AIP21 and writes the same file format,
so you can open the logs with the
[Player Tracker Decoder app](https://github.com/AIP21/TrackerDecoderApp) to see heatmaps, hotspots
and the paths players take around your world.

Only player names and block positions are logged. Nothing is sent anywhere: the files stay on your
server. Only use this on a server you run, or with the owner's permission.

## Installation

1. Download `CordLog-<version>.jar` (or build it, see below).
2. Put it into your server's `plugins` folder.
3. Restart the server. The logs appear in `plugins/CordLog/logs/`.

Needs Paper 1.21.11 (or a fork of it, e.g. Purpur) and Java 21.

## Log files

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

To look at the data, open the files in the Player Tracker Decoder app. Load the files of
**one dimension at a time**, since the app draws everything it loads on one map.

## Commands

All commands need the `cordlog.admin` permission (ops have it by default). `/wat` works as an alias.

| Command | What it does |
| --- | --- |
| `/cordlog` or `/cordlog status` | Show whether logging is on, the interval, the folder and counters |
| `/cordlog on` / `/cordlog off` | Turn logging on or off |
| `/cordlog interval <ticks>` | Change how often positions are logged (20 ticks = 1 second, minimum 20) |
| `/cordlog reload` | Reload `config.yml` |

## Permissions

| Permission | Default | Meaning |
| --- | --- | --- |
| `cordlog.admin` | op | Use `/cordlog` |
| `cordlog.exempt` | nobody | Players with this permission are never logged |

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

## What's different from WAT

- Runs on Paper/Spigot-style servers instead of needing Fabric.
- Tracks every player in every world, including extra worlds (e.g. from Multiverse); each world
  gets its own files.
- Files are written on a background thread, so logging never lags the server.
- In-game `/cordlog` command, exempt permission, AFK filter, automatic deletion of old logs and an
  optional join notice.
- Timestamps always include seconds.

## Building

Requires Java 21.

```bash
./gradlew build
```

The plugin jar ends up in `build/libs/`.

## Credits and license

The log format and the idea come from [WAT](https://github.com/AIP21/WAT-mod) by AIP21
(MIT license). CordLog is its own code, released under CC0-1.0, see [LICENSE](LICENSE).

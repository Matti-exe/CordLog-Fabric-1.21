# Cord Log

A small **client-side** Fabric mod for Minecraft **1.21.3** (also works on 1.21.2) that logs your coordinates.

- Press a key (default **J**) to save your current position with dimension and time.
- Your death position is saved automatically.
- Positions are stored **per world / per server**, so every save and server has its own list.
- A small HUD in the top-left corner shows your coordinates, facing direction and the
  matching Nether / Overworld position (toggle with **H**).
- Click any logged position in chat to copy its coordinates to the clipboard. Hover it to see
  the dimension, the date and the Nether / Overworld conversion.

Because it only runs on the client, it works on any server, including vanilla ones.

## Installation

1. Install [Fabric Loader](https://fabricmc.net/use/) for Minecraft 1.21.3.
2. Put [Fabric API](https://modrinth.com/mod/fabric-api) for 1.21.3 into your `mods` folder.
3. Put `cord-log-<version>.jar` into your `mods` folder.

## Controls

All keys can be changed in *Options → Controls → Key Binds → Cord Log*.

| Key | Action |
| --- | --- |
| `J` | Log the current position |
| `H` | Toggle the coordinate HUD |
| *(unbound)* | Show the list of logged positions |

## Commands

| Command | What it does |
| --- | --- |
| `/cordlog` | Show help |
| `/cordlog save [name]` | Log your current position, optionally with a name |
| `/cordlog list [page]` | List logged positions (newest first) |
| `/cordlog remove <id>` | Delete one entry |
| `/cordlog rename <id> <name>` | Rename an entry |
| `/cordlog clear` | Delete all entries of the current world (asks for confirmation) |
| `/cordlog hud` | Toggle the coordinate HUD |
| `/cordlog deaths` | Toggle automatic death logging |
| `/cordlog folder` | Open the folder containing the log files |

## Files

- `.minecraft/cordlog/<world>.json`: the logged positions, one file per singleplayer world
  (`singleplayer_<folder>`) or server (`multiplayer_<address>`). Plain JSON, so you can read,
  back up or share it.
- `.minecraft/config/cord-log.json`: settings (`hudEnabled`, `logDeaths`).

## Building

Requires Java 21.

```bash
./gradlew build
```

The mod jar ends up in `build/libs/`. Use `./gradlew runClient` to start a development client.

## License

CC0-1.0, see [LICENSE](LICENSE).

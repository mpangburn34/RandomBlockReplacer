# Random Block Replacer

A Fabric mod for Minecraft 1.21.11 that replaces random blocks within defined regions on a configurable timer.

Uses **official Mojang mappings** (required for 1.21.11, the last obfuscated version).

## Setup

1. JDK 21+ required
2. Run `./gradlew build` in the project root
3. Mod jar → `build/libs/`
4. Requires Fabric Loader 0.18.1+ and Fabric API 0.141.3+1.21.11

## Commands

All commands require OP level 2. Base command: `/rbr`

| Command | Description |
|---|---|
| `/rbr region add <name> <pos1> <pos2>` | Define a region between two block positions |
| `/rbr region remove <name>` | Remove a named region (tab-completion supported) |
| `/rbr region list` | List all defined regions |
| `/rbr reload` | Force-reload the config file |
| `/rbr status` | Show current status |

### Examples

```
/rbr region add myarena 100 64 100 200 80 200
/rbr region add tower ~ ~-5 ~ ~10 ~20 ~10
/rbr region list
/rbr region remove myarena
/rbr reload
```

## Configuration

Config file: `config/random-block-replacer.json` (auto-created on first run)

```json
{
  "interval_ticks": 20,
  "enabled": true,
  "replacement_blocks": [
    "minecraft:stone",
    "minecraft:dirt",
    "minecraft:cobblestone",
    "minecraft:oak_planks",
    "minecraft:glass",
    "minecraft:bricks",
    "minecraft:sandstone",
    "minecraft:obsidian",
    "minecraft:glowstone",
    "minecraft:diamond_block",
    "minecraft:gold_block",
    "minecraft:iron_block",
    "minecraft:emerald_block",
    "minecraft:tnt",
    "minecraft:sponge"
  ]
}
```

- **interval_ticks**: How often a random block is replaced per region. 20 ticks = 1 second.
- **enabled**: Master on/off switch.
- **replacement_blocks**: Block IDs to randomly choose from.

### Hot Reload

The config file is automatically checked for changes every ~5 seconds. Just edit and save — no restart needed. Or use `/rbr reload` for instant reload.

## How It Works

1. Define regions with `/rbr region add`
2. Every `interval_ticks` ticks, per region: a random non-air block in a loaded chunk is replaced with a random block from your config list
3. Up to 10 retries if the randomly chosen position is air
4. Regions persist across restarts in `config/random-block-replacer-regions.json`

## Version Info

- **Minecraft**: 1.21.11
- **Fabric Loader**: 0.18.1+
- **Fabric API**: 0.141.3+1.21.11
- **Loom**: 1.14
- **Mappings**: Official Mojang (note: `ResourceLocation` → `Identifier` in 1.21.11)

# Random Block Replacer

A Fabric mod for Minecraft 1.21.11 that picks a random block type from within a region and replaces every occurrence of it with a weighted-random replacement block.

Uses **official Mojang mappings** (required for 1.21.11, the last obfuscated version).

## Setup

1. JDK 21+ required
2. Run `./gradlew build` in the project root
3. Mod jar in `build/libs/`
4. Requires Fabric Loader 0.18.1+ and Fabric API 0.141.3+1.21.11

## Commands

All commands require OP level 2. Base command: `/rbr`

| Command | Description |
|---|---|
| `/rbr region add <name> <pos1> <pos2>` | Define a region between two block positions |
| `/rbr region remove <name>` | Remove a named region (tab-completion supported) |
| `/rbr region list` | List all defined regions |
| `/rbr blocks list` | Show replacement blocks with weights and percentages |
| `/rbr blocks weight <blockId> <weight>` | Set a block's weight (adds it if not present) |
| `/rbr autoregion` | Toggle auto region mode on/off |
| `/rbr enable` / `/rbr disable` | Enable or disable the mod |
| `/rbr reload` | Force-reload the config file |
| `/rbr status` | Show current status |

### Examples

```
/rbr region add myarena 100 64 100 200 80 200
/rbr region add tower ~ ~-5 ~ ~10 ~20 ~10
/rbr region list
/rbr region remove myarena
/rbr blocks weight minecraft:tnt 5
/rbr blocks list
/rbr autoregion
/rbr status
```

## Configuration

Config file: `config/random-block-replacer.json` (auto-created on first run)

```json
{
  "interval_ticks": 200,
  "blocks_per_tick": 4096,
  "enabled": true,
  "broadcast": true,
  "auto_region": false,
  "auto_region_radius": 100,
  "replacement_blocks": [
    { "block": "minecraft:stone", "weight": 10 },
    { "block": "minecraft:dirt", "weight": 10 },
    { "block": "minecraft:cobblestone", "weight": 10 },
    { "block": "minecraft:oak_planks", "weight": 8 },
    { "block": "minecraft:glass", "weight": 6 },
    { "block": "minecraft:diamond_block", "weight": 1 },
    { "block": "minecraft:tnt", "weight": 1 }
  ]
}
```

| Option | Description |
|---|---|
| `interval_ticks` | Ticks between replacements per region (20 ticks = 1 second) |
| `blocks_per_tick` | Max blocks to replace per tick during async operations. Lower = less lag, higher = faster replacements |
| `enabled` | Master on/off switch |
| `broadcast` | Send chat messages when blocks are replaced |
| `auto_region` | When true, ignores defined regions and targets a cube around the longest-online player |
| `auto_region_radius` | Half-side-length of the auto region cube in blocks |
| `replacement_blocks` | Weighted block list. Higher weight = more likely to be chosen |

### Hot Reload

The config file is automatically checked for changes every ~5 seconds. Just edit and save -- no restart needed. Or use `/rbr reload` for instant reload.

## How It Works

1. Define regions with `/rbr region add`, or enable `auto_region` to dynamically target the area around the longest-online player
2. Every `interval_ticks` ticks, per region:
   - The region is scanned asynchronously (off the main thread) to collect all non-air block types
   - One block type is chosen at random
   - Every occurrence of that block type is replaced with a weighted-random replacement from your config
3. Replacements are batched across ticks (`blocks_per_tick` per tick) to avoid lag spikes
4. Regions persist across restarts in `config/random-block-replacer-regions.json`

## Auto Region

When `auto_region` is enabled (via config or `/rbr autoregion`), the mod ignores manually defined regions. Instead, it finds the player who has been online the longest in the current session and creates a temporary region centered on them with the configured radius. This region is recalculated each interval.

## Version Info

- **Minecraft**: 1.21.11
- **Fabric Loader**: 0.18.1+
- **Fabric API**: 0.141.3+1.21.11
- **Loom**: 1.14
- **Mappings**: Official Mojang (note: `ResourceLocation` -> `Identifier` in 1.21.11)

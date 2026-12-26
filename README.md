# Snow Accumulation

Minecraft's own snow ticking places and grows snow naturally during snowfall.
This mod only raises the maximum snow layer depth configured by the player.

## Behavior

- **1.19.3+ (1.20.1, 1.21.1, 1.21.4, 1.21.8, 1.21.11)**: sets the vanilla
  `snowAccumulationHeight` gamerule (renamed `max_snow_accumulation_height` in
  1.21.11) to `clamp(maxSnowHeight, 1, 8)`. The mod does **not** place or grow
  any snow itself: vanilla decides where and when snow starts and how fast it
  deepens, while the gamerule lets it exceed the default 1 / 3 layer cap.
- **Before 1.19.3 (1.16.5, 1.17.1, 1.18.2, 1.19.2)**: these versions have no
  snow gamerule (vanilla caps natural snow at 1 layer). Vanilla still decides
  where and when snow starts; the mod only grows **existing** `minecraft:snow`
  columns up to `maxSnowHeight` layers.

## Configuration

`config/snowaccumulation/config.txt` (created on first run, reloaded while the
server is running):

- `maxSnowHeight=16` — target snow depth in layers; effective cap is `1..8` on
  1.19.3+ via the vanilla gamerule, and up to 16 on older versions.
- Other keys on older versions control the growth scan (`chunkRadius`,
  `accumulationSpeed`, `blocksPerChunk`, `chunksPerTick`, `debug`).

## Variants

17 variants: 1.16.5, 1.17.1, 1.18.2, 1.19.2, 1.20.1, 1.21.1, 1.21.4, 1.21.8,
1.21.11 on Forge and Fabric (1.18.2 Forge only).

## Verification

All builds and in-game tests run on GitHub Actions (`.github/workflows/game-test.yml`
and `.github/workflows/natural-snow-sim.yml`). The in-game probe never places snow
itself: it teleports the player to a cold sky-exposed column, forces rain, and
counts layers produced by vanilla snow ticking.

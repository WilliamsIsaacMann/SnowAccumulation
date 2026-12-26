# Snow Accumulation

Minecraft's own snow ticking places and grows snow naturally during snowfall.
This mod only raises the maximum snow layer depth configured by the player.

## Behavior

- **1.19.3+ (1.20.1, 1.21.1, 1.21.4, 1.21.8, 1.21.11)**: sets the vanilla
  `snowAccumulationHeight` gamerule (renamed `max_snow_accumulation_height` in
  1.21.11) to `clamp(maxSnowHeight, 1, 8)`. The mod does **not** place or grow
  any snow itself: vanilla decides where and when snow starts, which chunks
  tick, and how fast snow deepens. The gamerule lets snow exceed the default
  1-layer cap up to vanilla's 8-layer (one full snow block) limit.
- **Before 1.19.3 (1.16.5, 1.17.1, 1.18.2, 1.19.2)**: these versions have no
  snow gamerule (vanilla caps natural snow at 1 layer). Vanilla still decides
  where and when snow starts across all ticked chunks; the mod only grows
  **existing** `minecraft:snow` columns up to `maxSnowHeight`, spread uniformly
  across the player's chunk radius (default 8 chunks) at a gentle default pace
  (`accumulationSpeed=4`, `blocksPerChunk=8`, `chunksPerTick=4`).

## Coverage and rate

With default `randomTickSpeed=3`, vanilla ticks precipitation in every ticked
chunk around players (1/16 chance per chunk per tick on 1.20.1; `randomTickSpeed/48`
attempts per chunk per tick on 1.21.11, i.e. also 1/16 at the default). Snow is
not confined to the player's own chunk, and the mod never accelerates vanilla's
placement rate. In-game CI measurements over 8000 ticks (~6.7 min) of continuous
snowfall (`coverage-rate-sim.yml`):

| Variant | Cap | Coverage 0-1 chunks | Coverage 5-7 chunks | Coverage 8-10 chunks | Avg layers / snowy column | Max column |
|---|---|---|---|---|---|---|
| 1.21.11-forge | 8 | 85.5% | 85.7% | 85.7% | 2.27–2.29 | 8 |
| 1.20.1-forge | 8 | 86.0% | 66.5% | 0.8% (outside 1.20.1 tick radius) | 2.27–2.35 | 8 |
| 1.20.1-forge control | 1 | 86.6% | 66.6% | 0.8% | 1.00 | 1 |
| 1.19.2-forge (legacy) | 16 | 87.5% | 66.7% | 0.8% | 1.53–1.57 | 5–8 |

The cap-1 control has identical coverage to cap-8, proving the mod adds no
snow placement or rate beyond raising the layer cap.

## Configuration

`config/snowaccumulation/config.txt` (created on first run, reloaded while the
server is running):

- `maxSnowHeight=16` — target snow depth in layers; effective cap is `1..8` on
  1.19.3+ via the vanilla gamerule, and up to 16 on older versions.
- `chunkRadius=8`, `accumulationSpeed`, `blocksPerChunk`, `chunksPerTick`,
  `debug` — legacy growth-scan controls (ignored on 1.19.3+).

## Variants

17 variants: 1.16.5, 1.17.1, 1.18.2, 1.19.2, 1.20.1, 1.21.1, 1.21.4, 1.21.8,
1.21.11 on Forge and Fabric (1.18.2 Forge only).

## Verification

All builds and in-game tests run on GitHub Actions:
- `.github/workflows/game-test.yml` — 17-leg build and in-game probe.
- `.github/workflows/natural-snow-sim.yml` — natural snowfall simulation.
- `.github/workflows/coverage-rate-sim.yml` — distance-bucketed coverage/rate
  with default `randomTickSpeed` and a cap-1 vanilla-equivalent control.

The in-game probe never places snow itself: it teleports the player to a cold
sky-exposed column, forces rain, and counts layers produced by vanilla snow
ticking (with `randomTickSpeed=100` only in the fast CI probe).

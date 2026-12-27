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
snowfall with the shipped default config (`coverage-rate-sim.yml`, run
`51949933906`; coverage percentages vary slightly run to run with random ticks):

| Variant | Cap | Coverage 0-1 chunks | Coverage 5-7 chunks | Coverage 8-10 chunks | Avg layers / snowy column | Max column |
|---|---|---|---|---|---|---|
| 1.21.11-forge | 8 | 85.8% | 85.8% | 77.3% | 2.19–2.30 | 8 |
| 1.20.1-forge | 8 | 78.9% | 65.3% | 0.8% (outside 1.20.1 tick radius) | 2.26–2.29 | 8 |
| 1.20.1-forge control | 1 | 86.0% | 66.9% | 0.8% | 1.00 | 1 |
| 1.19.2-forge (legacy) | 16 | 84.1% | 66.6% | 1.2% | 1.48–1.59 | 6–13 |

The cap-1 control has the same coverage as cap-8 with avg 1.00 / max 1 layer,
proving the mod adds no snow placement or rate beyond raising the layer cap.

## How the rate compares to other snow mods

Primary-source comparison (sources read 2026-12-26). Base = the vanilla
`ServerLevel.tickChunk` → `tickPrecipitation` cadence (1/16 per ticked chunk
per tick on 1.20.1; `randomTickSpeed/48` on 1.21.11, i.e. also 1/16 at the
default `3`) verified by disassembling the vanilla server jars (javap of 1.20.1
`aif.class` and 1.21.11 `axf.class`) and in-game CI runs `51933795604`,
`51937872939`, `51949933906`, `51951175330`:

| Mod | Precipitation cadence | Extra attempts | Max layers |
|---|---|---|---|
| **Snow Accumulation (ours, 1.19.3+)** | 1× vanilla | none | 8 (vanilla gamerule cap) |
| Snow! Real Magic! (`snow-real-magic`) | 1× vanilla (`ServerLevelMixin` replaces `tickPrecipitation` body with `WorldTickHandler.tick`, same cadence) | default-on `blockSnowAccumulation=true` leaf snow + `blockSnowSpread=true` (`80%` chance) probes, max 256 probes × 16 ticks, gated by `CommonProxy.snowAccumulationNow` (default thunderstorms only: `accumulatesDuringSnowfall=false`, `accumulatesDuringSnowstorm=true`) | 6 default (`accumulation.maxLayers`) |
| Snow (`IMB11`, formerly Snow Under Trees Fabric) | 1× vanilla (`ServerLevelMixin` wraps `Biome.shouldSnow` inside `tickPrecipitation`) | per-biome `accumulation_rate`: 1× default, 1.5× snowy taiga, 2× snowy plains, 3× ice spikes | profile `max_layers` 2 (cold/frozen), 4 (taiga), 8 (snowy plains), 12 (ice spikes), further clamped by vanilla gamerule and `SnowColumn.MAX_LAYERS=12` |
| Snow Accumulation 3.0.0 (original Itamio mod) | custom scheduler, not vanilla precipitation | `accumulationSpeed=20`, `chunksPerTick=1`, `blocksPerChunk=1`, `chunkRadius=8` (0.05 attempts/tick near player, places bare-ground snow) | 16 (own counter) |

So on 1.19.3+ our rate uses the same base precipitation cadence as Snow!
Real Magic! and IMB11 Snow (within their 1–3× per-biome extra-attempt band),
with cap 8 (above SRM's default 6, matching IMB11's snowy plains 8), and no
custom extra placement.

For pre-1.19.3, `Snownee/SnowRealMagic` branch `1.19.2-forge` mirrors vanilla
`ServerLevel.tickChunk` in `WorldTickHandler.tick` (`weatherTickSlowness=16`,
i.e. 1/16 per ticked chunk per tick), adding one layer per precipitation call
up to `snowAccumulationMaxLayers=8`, gated by `accumulatesDuringSnowstorm=true`
/ `accumulatesDuringSnowfall=false` (thunderstorms only by default). Our legacy
variants keep vanilla's own 1-layer snowfall plus 8 growth attempts/tick spread
over `chunkRadius=8` (~0.03 attempts/chunk/tick ≈ 0.45× vanilla precipitation
cadence), calibrated to our own modern depth (~1.55 avg layers after 8000 ticks
vs ~2.27 modern; max 6–13 vs 8) rather than tuned to any third-party legacy
mod. Both exceed vanilla's 1-layer pre-1.19.3 cap without bare-ground placement.

## Configuration

`config/snowaccumulation/config.txt` (created on first run, reloaded while the
server is running):

- `maxSnowHeight=16` — target snow depth in layers; effective cap is `1..8` on
  1.19.3+ via the vanilla gamerule, and up to 16 on older versions.
- `chunkRadius=8`, `accumulationSpeed=4`, `blocksPerChunk=8`,
  `chunksPerTick=4`, `debug` — legacy growth-scan controls (ignored on 1.19.3+).
  `configVersion=2` migrations rewrite an older untouched default
  (`20/1/1`) to the tuned `4/8/4` defaults while preserving custom values.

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

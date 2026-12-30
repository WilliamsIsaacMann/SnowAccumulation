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
  across all loaded chunks (default `chunkRadius=8`) at a global total of
  **1 single-column layer increment per second** (`accumulationSpeed=20`,
  `blocksPerChunk=1`, `chunksPerTick=1` = 0.05 attempts/tick = 1 layer/s;
  set `blocksPerChunk=2` for ~2 layers/s). Each increment is one column +1
  layer, chosen uniformly at random across loaded chunks.

## Coverage and rate

With default `randomTickSpeed=3`, vanilla ticks precipitation in every ticked
chunk around players (1/16 chance per chunk per tick on 1.20.1; `randomTickSpeed/48`
attempts per chunk per tick on 1.21.11, i.e. also 1/16 at the default). Snow is
not confined to the player's own chunk, and the mod never accelerates vanilla's
placement rate. In-game CI measurements over 8000 ticks (~6.7 min) of continuous
snowfall with the shipped default config (`coverage-rate-sim.yml`, run
`52032202960`; coverage percentages vary slightly run to run with random ticks):

| Variant | Cap | Coverage 0-1 chunks | Coverage 5-7 chunks | Coverage 8-10 chunks | Avg layers / snowy column | Max column |
|---|---|---|---|---|---|---|
| 1.21.11-forge | 8 | 85.8% | 85.8% | 84.7% | 2.23–2.30 | 8 |
| 1.20.1-forge | 8 | 85.9% | 66.9% | 0.8% (outside 1.20.1 tick radius) | 2.22–2.28 | 8 |
| 1.20.1-forge control | 1 | 86.5% | 66.8% | 0.8% | 1.00 | 1 |
| 1.19.2-forge (legacy) | 16 | 75.2% | 66.0% | 0.8% | 2.29–2.36 | 9–12 |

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
/ `accumulatesDuringSnowfall=false` (thunderstorms only by default). As of 4.1.5, our legacy variants keep vanilla's own 1-layer snowfall plus a
much slower, player-controlled default of **1 growth increment per second in
total** (`20/1/1` = 0.05 attempts/tick, uniformly spread across all loaded
chunks; `blocksPerChunk=2` gives ~2/s). Raise `blocksPerChunk` /
`chunksPerTick` or lower `accumulationSpeed` to match SRM's 1/16-per-chunk
cadence if desired.

## One layer at a time (no area batches)

Snow never appears in large-area batches or multi-layer jumps:

- **1.19.3+**: the mod has **zero** snow placement/growth calls — it only sets
  the vanilla gamerule. Vanilla `ServerLevel.tickChunk` handles one random
  column per `iceandsnow` section (1/16 chance per ticked chunk per tick on
  1.20.1; `randomTickSpeed` × 1/48 attempts on 1.21.11, i.e. ~3 attempts/tick
  at default 3), and `SnowLayerBlock` increments `LAYERS` by exactly **+1**
  per call, up to `min(snowAccumulationHeight, 8)`.
- **Before 1.19.3**: `growSnowColumn` modifies **one** column per call —
  `LAYERS + 1`, or when the top layer reaches 8 it places one fresh
  `LAYERS=1` snow block one Y level above it. At the shipped default
  `accumulationSpeed=20`, `blocksPerChunk=1`, `chunksPerTick=1`,
  `chunkRadius=8`, fractional credit adds **1 layer per second in total**
  (one random column, spread evenly across all loaded chunks), never a burst.

The cap-1 vanilla control confirms there is no batch growth: with
`snowAccumulationHeight=1`, mean depth stays ~1.00–1.05 layers per snowy
column in every distance ring (vanilla occasionally stacks separate 1-layer
snow blocks one Y level above another on a repeatedly ticked column, never a
multi-layer block placement).

## Configuration

`config/snowaccumulation/config.txt` (created on first run, reloaded while the
server is running):

- `maxSnowHeight=16` — target snow depth in layers; effective cap is `1..8` on
  1.19.3+ via the vanilla gamerule, and up to 16 on older versions.
- `chunkRadius=8`, `accumulationSpeed=20`, `blocksPerChunk=1`,
  `chunksPerTick=1`, `debug` — growth pacing controls: effective rate =
  `blocksPerChunk * chunksPerTick / accumulationSpeed` single-column layer
  increments per tick (default 0.05 = 1 layer/second globally across all loaded
  chunks; `blocksPerChunk=2` = ~2/s). On 1.19.3+ this same value paces the
  gradual unlock of the vanilla `snowAccumulationHeight` gamerule; the mod
  never places snow itself there. `configVersion=5` migrations rewrite untouched
  older default rate combos (`20/1/1`, `4/8/4`, `1/1/28`, `1/1/8`) to the 1/s
  default while preserving custom rates, `maxSnowHeight` and `debug`.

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

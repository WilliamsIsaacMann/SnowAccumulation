package com.itamio.snowaccumulation.forge;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Random;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

public final class SnowAccumulationHandler {
    private static final Random RANDOM = new Random();
    private static final int CONFIG_CHECK_INTERVAL = 20;

    private static final int MAX_ATTEMPTS_PER_TICK = 256;
    private static double accumulationCredit = 0.0D;
    private static int configCheckCounter = 0;
    private static boolean startupLogged = false;

    // In-game probe (GitHub Actions): -Dsnowaccumulation.testTicks=6000
    private static final int TEST_TICKS = Integer.getInteger("snowaccumulation.testTicks", 0);
    private static final boolean COVERAGE_PROBE = Boolean.getBoolean("snowaccumulation.coverageProbe");
    private static boolean testSetupDone = false;
    private static boolean testFinished = false;
    private static int testElapsed = 0;
    private static int testBaseline = -1;
    private static int testLast = -1;
    private static int originLogs = 0;
    private static int accumulationPasses = 0;
    private static int placedCount = 0;

    private SnowAccumulationHandler() {
    }

    public static void onServerTick(Object serverObject) {
        if (!(serverObject instanceof MinecraftServer)) {
            return;
        }

        MinecraftServer server = (MinecraftServer) serverObject;
        ServerLevel world = server.overworld();
        if (world == null) {
            return;
        }

        if (!startupLogged) {
            startupLogged = true;
            System.out.println("[Snow Accumulation] vanilla snow ticking enabled: growth cap maxSnowHeight="
                    + SnowAccumulationConfig.getMaxSnowHeight() + " (no snow gamerule before 1.19.3)");
        }

        if (TEST_TICKS > 0 && !testFinished) {
            runTestProbe(world);
        }

        configCheckCounter++;
        if (configCheckCounter >= CONFIG_CHECK_INTERVAL) {
            configCheckCounter = 0;
            SnowAccumulationConfig.reloadIfChanged();
        }

        // Fractional credit paces single-column increments smoothly instead of firing
        // a burst of blocksPerChunk * chunksPerTick columns every accumulationSpeed ticks.
        // Every increment touches exactly ONE column and adds exactly ONE layer.
        accumulationCredit += SnowAccumulationConfig.getEffectiveAttemptsPerTick();
        int attempts = (int) accumulationCredit;
        if (attempts <= 0) {
            return;
        }
        accumulationCredit -= attempts;
        if (attempts > MAX_ATTEMPTS_PER_TICK) {
            attempts = MAX_ATTEMPTS_PER_TICK;
        }

        if (!world.isRaining()) {
            return;
        }

        List<ServerPlayer> players = world.players();
        if (players.isEmpty()) {
            return;
        }

        accumulationPasses++;
        if (accumulationPasses % 200 == 0) {
            System.out.println("[Snow Accumulation][test] passes=" + accumulationPasses + " placed=" + placedCount
                    + " raining=" + world.isRaining() + " players=" + players.size());
        }

        int chunkRadius = SnowAccumulationConfig.getChunkRadius();
        for (int attempt = 0; attempt < attempts; attempt++) {
            ServerPlayer player = players.get(RANDOM.nextInt(players.size()));
            BlockPos playerPos = player.blockPosition();
            int playerChunkX = playerPos.getX() >> 4;
            int playerChunkZ = playerPos.getZ() >> 4;
            int chunkX = playerChunkX + RANDOM.nextInt(chunkRadius * 2 + 1) - chunkRadius;
            int chunkZ = playerChunkZ + RANDOM.nextInt(chunkRadius * 2 + 1) - chunkRadius;
            if (!world.hasChunk(chunkX, chunkZ)) {
                continue;
            }
            int x = (chunkX << 4) + RANDOM.nextInt(16);
            int z = (chunkZ << 4) + RANDOM.nextInt(16);
            processColumn(world, x, z);
        }
    }

    private static void processColumn(ServerLevel world, int x, int z) {
        // WORLD_SURFACE includes snow layers, leaves and everything non-air: the top
        // non-air block is what we must examine. MOTION_BLOCKING missed existing snow
        // layers in places, which made the mod never grow snow that was already there.
        int topY = world.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
        if (topY <= world.getMinBuildHeight()) {
            return;
        }

        BlockPos surfacePos = new BlockPos(x, topY - 1, z);
        BlockState surfaceState = world.getBlockState(surfacePos);

        if (SnowAccumulationConfig.isDebug()) {
            debugColumn(world, x, z, topY, surfacePos, surfaceState);
        }

        if (isSnow(surfaceState)) {
            BlockPos topSnowPos = findTopSnowBlock(world, surfacePos);
            BlockPos precipitationPos = topSnowPos.above();
            if (shouldAccumulateAt(world, precipitationPos)) {
                growSnowColumn(world, topSnowPos);
            }
            return;
        }
    }

    private static void debugColumn(ServerLevel world, int x, int z, int topY, BlockPos surfacePos, BlockState surfaceState) {
        float temperature = getBiomeTemperature(world, surfacePos);
        System.out.println("[Snow Accumulation][debug] column x=" + x + " z=" + z
                + " worldSurfaceY=" + topY
                + " motionBlockingY=" + world.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z)
                + " surface=" + surfaceState
                + " above=" + world.getBlockState(surfacePos.above())
                + " raining=" + world.isRaining()
                + " canSeeSky=" + world.canSeeSky(surfacePos.above())
                + " temperature=" + temperature
                + " biome=" + world.getBiome(surfacePos));
    }

    private static boolean shouldAccumulateAt(ServerLevel world, BlockPos pos) {
        if (!world.isRaining()) {
            return false;
        }
        if (!world.canSeeSky(pos)) {
            return false;
        }
        return coldEnoughToSnow(world, pos);
    }

    private static void growSnowColumn(ServerLevel world, BlockPos topSnowPos) {
        int currentTotalLayers = countSnowLayers(world, topSnowPos);
        if (currentTotalLayers >= SnowAccumulationConfig.getMaxSnowHeight()) {
            return;
        }

        BlockState topState = world.getBlockState(topSnowPos);
        int layers = topState.getValue(SnowLayerBlock.LAYERS);
        if (layers < 8) {
            world.setBlockAndUpdate(topSnowPos, topState.setValue(SnowLayerBlock.LAYERS, layers + 1));
            placedCount++;
            return;
        }

        // Vanilla before 1.19.3 unconditionally resets the top snow block to
        // LAYERS=1 in its 1/16 ice-and-snow tick. Locking a completed 8-layer
        // snow block in as a solid SNOW_BLOCK and putting a fresh 1-layer snow
        // cap above it means vanilla's reset only touches the fresh cap (a
        // no-op), so accumulated snow is never wiped and slow configs work.
        BlockPos newSnowPos = topSnowPos.above();
        if (!world.getBlockState(newSnowPos).isAir()) {
            return;
        }
        if (!Blocks.SNOW.defaultBlockState().canSurvive(world, newSnowPos)) {
            return;
        }

        world.setBlockAndUpdate(topSnowPos, Blocks.SNOW_BLOCK.defaultBlockState());
        world.setBlockAndUpdate(newSnowPos, Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS, 1));
        placedCount++;
    }

    private static BlockPos findTopSnowBlock(ServerLevel world, BlockPos startPos) {
        BlockPos current = startPos;
        while (isSnow(world.getBlockState(current.above()))) {
            current = current.above();
        }
        return current;
    }

    private static int countSnowLayers(ServerLevel world, BlockPos topSnowPos) {
        int totalLayers = 0;
        BlockPos current = topSnowPos;
        while (current.getY() > world.getMinBuildHeight()) {
            int blockLayers = layerCount(world.getBlockState(current));
            if (blockLayers == 0) {
                break;
            }
            totalLayers += blockLayers;
            current = current.below();
        }
        return totalLayers;
    }

    private static boolean isSnow(BlockState state) {
        return state.is(Blocks.SNOW);
    }

    /** Layers from a snow layer block (1-8), a solid snow block (8), or nothing (0). */
    private static int layerCount(BlockState state) {
        if (isSnow(state)) {
            return state.getValue(SnowLayerBlock.LAYERS);
        }
        return state.is(Blocks.SNOW_BLOCK) ? 8 : 0;
    }

    private static float getBiomeTemperature(ServerLevel world, BlockPos pos) {
        // Direct call - no reflection. In production Forge the runtime is SRG-remapped,
        // so reflective lookups by Mojang names silently failed and the fallback 1.0F
        // rejected every column: snow never accumulated. The positional temperature is
        // private, so use the public base temperature for display and the vanilla
        // coldEnoughToSnow check for the actual decision.
        return world.getBiome(pos).value().getBaseTemperature();
    }

    private static boolean coldEnoughToSnow(ServerLevel world, BlockPos pos) {
        return world.getBiome(pos).value().coldEnoughToSnow(pos);
    }

    // ------------------------------------------------------------------
    // In-game probe for GitHub Actions. It never places snow itself: it
    // only teleports the player, forces rain, and COUNTS snow layers, so
    // a PASS means the normal accumulation path really produced snow.
    // ------------------------------------------------------------------
    private static void runTestProbe(ServerLevel world) {
        List<ServerPlayer> players = world.players();
        if (players.isEmpty()) {
            return;
        }
        ServerPlayer player = players.get(0);

        if (!testSetupDone) {
            BlockPos snowyPos = findSnowyColumn(world, player.blockPosition());
            if (snowyPos == null) {
                System.out.println("[Snow Accumulation][test] no snowy biome found near spawn yet");
                return;
            }
            player.teleportTo(snowyPos.getX() + 0.5D, snowyPos.getY() + 1.0D, snowyPos.getZ() + 0.5D);
            world.setWeatherParameters(0, TEST_TICKS + 4000, true, false);
            if (!world.isRaining()) {
                // rainLevel lerps toward 1 over a few ticks - retry on the next tick
                return;
            }
            testBaseline = countSnowInArea(world, snowyPos, 3);
            testLast = testBaseline;
            testElapsed = 0;
            testSetupDone = true;
            System.out.println("[Snow Accumulation][test] started at " + snowyPos + " biome=" + world.getBiome(snowyPos)
                    + " temperature=" + getBiomeTemperature(world, snowyPos)
                    + " baseline=" + testBaseline);
            return;
        }

        testElapsed++;
        if (testElapsed % 600 == 0) {
            testLast = countSnowInArea(world, player.blockPosition(), 3);
            System.out.println("[Snow Accumulation][test] tick=" + testElapsed + " layers=" + testLast);
            if (COVERAGE_PROBE) {
                logCoverageBuckets(world, player.blockPosition(), testElapsed);
            }
        }

        if (testElapsed >= TEST_TICKS) {
            int finalCount = countSnowInArea(world, player.blockPosition(), 3);
            boolean pass = finalCount > testBaseline;
            System.out.println("SNOW_ACCUMULATION_TEST_RESULT: " + (pass ? "PASS" : "FAIL")
                    + " baseline=" + testBaseline
                    + " final=" + finalCount
                    + " ticks=" + testElapsed
                    + " rain=" + world.isRaining()
                    + " biome=" + world.getBiome(player.blockPosition()));
            if (COVERAGE_PROBE) {
                logCoverageBuckets(world, player.blockPosition(), testElapsed);
            }
            testFinished = true;
        }
    }

    private static BlockPos findSnowyColumn(ServerLevel world, BlockPos origin) {
        int originChunkX = origin.getX() >> 4;
        int originChunkZ = origin.getZ() >> 4;
        for (int radius = 0; radius <= 16; radius++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    int x = ((originChunkX + dx) << 4) + 8;
                    int z = ((originChunkZ + dz) << 4) + 8;
                    int y = world.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
                    BlockPos pos = new BlockPos(x, y, z);
                    float temperature = getBiomeTemperature(world, pos);
                    if (radius == 0 && dx == 0 && dz == 0 && originLogs < 3) {
                        originLogs++;
                        System.out.println("[Snow Accumulation][test] origin x=" + x + " z=" + z + " y=" + y
                                + " temp=" + temperature + " sky=" + world.canSeeSky(pos)
                                + " biome=" + world.getBiome(pos)
                                + " surface=" + world.getBlockState(pos.below()));
                    }
                    if (coldEnoughToSnow(world, pos) && world.canSeeSky(pos)) {
                        return pos;
                    }
                }
            }
        }
        return null;
    }

    private static int countSnowInArea(ServerLevel world, BlockPos center, int chunkRadius) {
        int centerChunkX = center.getX() >> 4;
        int centerChunkZ = center.getZ() >> 4;
        int total = 0;
        int minY = Math.max(world.getMinBuildHeight(), center.getY() - 40);
        int maxY = Math.min(world.getMaxBuildHeight(), center.getY() + 40);
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int chunkX = centerChunkX - chunkRadius; chunkX <= centerChunkX + chunkRadius; chunkX++) {
            if (!world.hasChunk(chunkX, centerChunkZ)) {
                continue;
            }
            for (int chunkZ = centerChunkZ - chunkRadius; chunkZ <= centerChunkZ + chunkRadius; chunkZ++) {
                if (!world.hasChunk(chunkX, chunkZ)) {
                    continue;
                }
                for (int x = (chunkX << 4); x < (chunkX << 4) + 16; x++) {
                    for (int z = (chunkZ << 4); z < (chunkZ << 4) + 16; z++) {
                        for (int y = minY; y < maxY; y++) {
                            BlockState state = world.getBlockState(cursor.set(x, y, z));
                            int blockLayers = layerCount(state);
                            if (blockLayers > 0) {
                                total += blockLayers;
                            }
                        }
                    }
                }
            }
        }
        return total;
    }

    // Test-only coverage/rate probe across loaded chunks in the simulation square.
    private static void logCoverageBuckets(ServerLevel world, BlockPos center, int tick) {
        int pcx = center.getX() >> 4;
        int pcz = center.getZ() >> 4;
        int radius = 10;
        int[][] buckets = new int[4][5];
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                int dist = Math.max(Math.abs(dx), Math.abs(dz));
                int ring = dist <= 1 ? 0 : dist <= 4 ? 1 : dist <= 7 ? 2 : 3;
                int cx = pcx + dx;
                int cz = pcz + dz;
                if (!world.hasChunk(cx, cz)) {
                    continue;
                }
                buckets[ring][4]++;
                for (int x = cx << 4; x < (cx << 4) + 16; x++) {
                    for (int z = cz << 4; z < (cz << 4) + 16; z++) {
                        buckets[ring][0]++;
                        int topY = Math.min(world.getMaxBuildHeight() - 1, world.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) + 2);
                        int minY = Math.max(world.getMinBuildHeight(), topY - 10);
                        int column = 0;
                        int best = 0;
                        for (int y = topY; y >= minY; y--) {
                            BlockState state = world.getBlockState(cursor.set(x, y, z));
                            int blockLayers = layerCount(state);
                            if (blockLayers > 0) {
                                column += blockLayers;
                            } else if (column > 0) {
                                best = Math.max(best, column);
                                column = 0;
                            }
                        }
                        best = Math.max(best, column);
                        if (best > 0) {
                            buckets[ring][1]++;
                            buckets[ring][2] += best;
                            buckets[ring][3] = Math.max(buckets[ring][3], best);
                        }
                    }
                }
            }
        }
        System.out.println("SNOW_COVERAGE_SUMMARY tick=" + tick + " maxSnowHeight=" + SnowAccumulationConfig.getMaxSnowHeight()
                + " chunkRadius=" + SnowAccumulationConfig.getChunkRadius()
                + " accumulationSpeed=" + SnowAccumulationConfig.getAccumulationSpeed());
        String[] names = {"0-1", "2-4", "5-7", "8-10"};
        for (int r = 0; r < 4; r++) {
            double pct = buckets[r][0] > 0 ? 100.0 * buckets[r][1] / buckets[r][0] : 0.0;
            double avg = buckets[r][1] > 0 ? (double) buckets[r][2] / buckets[r][1] : 0.0;
            System.out.println("SNOW_COVERAGE_BUCKET tick=" + tick + " ringChunks=" + names[r]
                    + " loadedChunks=" + buckets[r][4] + " columns=" + buckets[r][0]
                    + " snowyColumns=" + buckets[r][1] + " coveragePct=" + String.format("%.1f", pct)
                    + " totalLayers=" + buckets[r][2] + " avgLayersPerSnowyColumn=" + String.format("%.2f", avg)
                    + " maxColumnLayers=" + buckets[r][3]);
        }
    }
}

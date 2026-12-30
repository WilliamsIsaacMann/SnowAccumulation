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
    private static boolean testSetupDone = false;
    private static boolean testFinished = false;
    private static int testElapsed = 0;
    private static int testBaseline = -1;
    private static int testLast = -1;
    private static int originLogs = 0;
    private static int tickLogs = 0;

    private SnowAccumulationHandler() {
    }

    public static void onServerTick(Object serverObject) {
        if (!(serverObject instanceof MinecraftServer)) {
            return;
        }
        onWorldTick(((MinecraftServer) serverObject).overworld());
    }

    public static void onWorldTick(ServerLevel world) {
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
        int topY = world.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
        if (topY <= world.getMinBuildHeight()) {
            return;
        }

        BlockPos surfacePos = new BlockPos(x, topY - 1, z);
        BlockState surfaceState = world.getBlockState(surfacePos);

        if (isSnow(surfaceState)) {
            BlockPos topSnowPos = findTopSnowBlock(world, surfacePos);
            BlockPos precipitationPos = topSnowPos.above();
            if (shouldAccumulateAt(world, precipitationPos)) {
                growSnowColumn(world, topSnowPos);
            }
            return;
        }
    }

    private static boolean shouldAccumulateAt(ServerLevel world, BlockPos pos) {
        if (!world.isRaining()) {
            return false;
        }
        if (!world.canSeeSky(pos)) {
            return false;
        }
        return getBiomeTemperature(world, pos) <= 0.15F;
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
        // Direct call - no reflection (production runs SRG-remapped and Mojang-named
        // reflective lookups silently fail).
        return world.getBiome(pos).value().getBaseTemperature();
    }

    private static boolean coldEnoughToSnow(ServerLevel world, BlockPos pos) {
        return world.getBiome(pos).value().coldEnoughToSnow(pos);
    }

    private static Object unwrapBiome(Object biomeReference) throws ReflectiveOperationException {
        if (biomeReference == null) {
            return null;
        }
        try {
            Method valueMethod = biomeReference.getClass().getMethod("value");
            return valueMethod.invoke(biomeReference);
        } catch (NoSuchMethodException ignored) {
            return biomeReference;
        }
    }

    private static Float invokeTemperatureMethod(Object biome, BlockPos pos) throws ReflectiveOperationException {
        Method[] methods = biome.getClass().getMethods();
        for (int index = 0; index < methods.length; index++) {
            Method method = methods[index];
            if (!"getTemperature".equals(method.getName())) {
                continue;
            }
            Class<?> returnType = method.getReturnType();
            if (returnType != Float.TYPE && returnType != Float.class) {
                continue;
            }
            Class<?>[] parameterTypes = method.getParameterTypes();
            if (parameterTypes.length == 1 && pos != null && parameterTypes[0].isAssignableFrom(pos.getClass())) {
                Object result = method.invoke(biome, pos);
                return result instanceof Float ? (Float) result : Float.valueOf(((Number) result).floatValue());
            }
            if (parameterTypes.length == 0) {
                Object result = method.invoke(biome);
                return result instanceof Float ? (Float) result : Float.valueOf(((Number) result).floatValue());
            }
        }
        return null;
    }

    private static void runTestProbe(ServerLevel world) {
        if (tickLogs < 3) {
            tickLogs++;
            System.out.println("[Snow Accumulation][test] tick reached, players=" + world.players().size()
                    + " raining=" + world.isRaining() + " ticks=" + TEST_TICKS);
        }
        List<ServerPlayer> players = world.players();
        if (players.isEmpty()) {
            return;
        }
        ServerPlayer player = players.get(0);

        if (!testSetupDone) {
            BlockPos snowyPos = scanForSnowyColumn(world, player.blockPosition());
            if (snowyPos == null) {
                if (scanExhausted && !scanExhaustedLogged) {
                    scanExhaustedLogged = true;
                    System.out.println("[Snow Accumulation][test] no snowy biome found within scan radius "
                            + SCAN_RADIUS);
                }
                return;
            }
            player.teleportTo(snowyPos.getX() + 0.5D, snowyPos.getY() + 1.0D, snowyPos.getZ() + 0.5D);
            world.getLevelData().setRaining(true);
            ((net.minecraft.world.level.storage.ServerLevelData) world.getLevelData())
                    .setRainTime(TEST_TICKS + 4000);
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
            testFinished = true;
        }
    }

    // Resumable biome scan: the old blocking ring loop ran getHeight/getBiome on up to
    // ~4200 unloaded positions inside ONE tick - on 1.17.1 each far lookup synchronously
    // generates the chunk, a single tick passed 60 s and the ServerHangWatchdog killed
    // the server. The scan now walks a distance-sorted offset list, SCAN_PER_TICK
    // positions per tick, so chunk generation is spread across ticks.
    private static final int SCAN_RADIUS = 128;
    private static final int SCAN_PER_TICK = 16;
    private static final int[] SCAN_OFFSETS = buildScanOffsets(SCAN_RADIUS);
    private static int scanCursor = 0;
    private static boolean scanExhausted = false;
    private static boolean scanExhaustedLogged = false;
    private static boolean scanFirstLogged = false;

    private static int[] buildScanOffsets(int radius) {
        java.util.List<int[]> list = new java.util.ArrayList<>();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                list.add(new int[] { dx, dz });
            }
        }
        list.sort(java.util.Comparator.<int[]>comparingInt(o -> Math.max(Math.abs(o[0]), Math.abs(o[1])))
                .thenComparingInt(o -> Math.abs(o[0]) + Math.abs(o[1])));
        int[] flat = new int[list.size() * 2];
        for (int i = 0; i < list.size(); i++) {
            flat[2 * i] = list.get(i)[0];
            flat[2 * i + 1] = list.get(i)[1];
        }
        return flat;
    }

    private static BlockPos scanForSnowyColumn(ServerLevel world, BlockPos origin) {
        int originChunkX = origin.getX() >> 4;
        int originChunkZ = origin.getZ() >> 4;
        int chunkGenBudget = 2;
        int budget = SCAN_PER_TICK;
        while (budget-- > 0 && scanCursor < SCAN_OFFSETS.length / 2) {
            int dx = SCAN_OFFSETS[scanCursor * 2];
            int dz = SCAN_OFFSETS[scanCursor * 2 + 1];
            int x = ((originChunkX + dx) << 4) + 8;
            int z = ((originChunkZ + dz) << 4) + 8;
            // 1. biome prefilter - pure biome math, no chunk access, cheap everywhere
            BlockPos probePos = new BlockPos(x, 64, z);
            if (getBiomeTemperature(world, probePos) > 0.15F) {
                scanCursor++;
                continue;
            }
            // 2. cold candidate: the chunk must exist before getHeight/canSeeSky mean
            //    anything - on 1.17.1 an ungenerated chunk reports y=0 and poisons the
            //    probe (the old scan teleported the player onto ungenerated ocean).
            //    Generate at most 2 chunks per tick; rewind and retry later.
            int chunkX = x >> 4;
            int chunkZ = z >> 4;
            if (!world.hasChunk(chunkX, chunkZ)) {
                if (chunkGenBudget-- > 0) {
                    world.getChunk(chunkX, chunkZ);
                } else {
                    break;
                }
            }
            scanCursor++;
            int y = world.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
            BlockPos pos = new BlockPos(x, y, z);
            if (!scanFirstLogged) {
                scanFirstLogged = true;
                System.out.println("[Snow Accumulation][test] origin x=" + x + " z=" + z + " y=" + y
                        + " temp=" + getBiomeTemperature(world, pos) + " sky=" + world.canSeeSky(pos)
                        + " biome=" + world.getBiome(pos)
                        + " surface=" + world.getBlockState(pos.below()));
            }
            // 3. land check - snow cannot survive on water, a frozen-ocean hit would
            //    strand the probe with final=0
            BlockState surfaceState = world.getBlockState(pos.below());
            if (surfaceState.is(Blocks.WATER) || surfaceState.is(Blocks.ICE)
                    || surfaceState.is(Blocks.PACKED_ICE) || surfaceState.is(Blocks.BLUE_ICE)) {
                continue;
            }
            if (getBiomeTemperature(world, pos) <= 0.15F && world.canSeeSky(pos)) {
                System.out.println("[Snow Accumulation][test] snowy land found at scan index " + (scanCursor - 1)
                        + " x=" + x + " z=" + z + " y=" + y
                        + " temp=" + getBiomeTemperature(world, pos)
                        + " surface=" + world.getBlockState(pos.below()));
                return pos;
            }
        }
        if (scanCursor >= SCAN_OFFSETS.length / 2) {
            scanExhausted = true;
        }
        return null;
    }

    private static int countSnowInArea(ServerLevel world, BlockPos center, int chunkRadius) {
        int centerChunkX = center.getX() >> 4;
        int centerChunkZ = center.getZ() >> 4;
        int total = 0;
        int minY = Math.max(world.getMinBuildHeight(), center.getY() - 40);
        int maxY = Math.min(world.getMinBuildHeight() + world.getHeight(), center.getY() + 40);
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
}

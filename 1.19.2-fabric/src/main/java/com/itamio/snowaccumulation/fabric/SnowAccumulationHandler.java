package com.itamio.snowaccumulation.fabric;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Random;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.SnowBlock;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.Heightmap;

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

    private SnowAccumulationHandler() {
    }

    public static void onServerTick(MinecraftServer server) {
        ServerWorld world = server.getOverworld();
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

        List<ServerPlayerEntity> players = world.players();
        if (players.isEmpty()) {
            return;
        }

        int chunkRadius = SnowAccumulationConfig.getChunkRadius();
        for (int attempt = 0; attempt < attempts; attempt++) {
            ServerPlayerEntity player = players.get(RANDOM.nextInt(players.size()));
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

    private static void processColumn(ServerWorld world, int x, int z) {
        int topY = world.getTopY(Heightmap.Type.WORLD_SURFACE, x, z);
        if (topY <= world.getBottomY()) {
            return;
        }

        BlockPos surfacePos = new BlockPos(x, topY - 1, z);
        BlockState surfaceState = world.getBlockState(surfacePos);

        if (isSnow(surfaceState)) {
            BlockPos topSnowPos = findTopSnowBlock(world, surfacePos);
            BlockPos precipitationPos = topSnowPos.up();
            if (shouldAccumulateAt(world, precipitationPos)) {
                growSnowColumn(world, topSnowPos);
            }
            return;
        }
    }

    private static boolean shouldAccumulateAt(ServerWorld world, BlockPos pos) {
        if (!world.isRaining()) {
            return false;
        }
        if (!world.isSkyVisible(pos)) {
            return false;
        }
        return getBiomeTemperature(world, pos) <= 0.15F;
    }

    private static void growSnowColumn(ServerWorld world, BlockPos topSnowPos) {
        int currentTotalLayers = countSnowLayers(world, topSnowPos);
        if (currentTotalLayers >= SnowAccumulationConfig.getMaxSnowHeight()) {
            return;
        }

        BlockState topState = world.getBlockState(topSnowPos);
        int layers = topState.get(SnowBlock.LAYERS);
        if (layers < 8) {
            world.setBlockState(topSnowPos, topState.with(SnowBlock.LAYERS, layers + 1), 3);

            return;
        }

        // Vanilla before 1.19.3 unconditionally resets the top snow block to
        // LAYERS=1 in its 1/16 ice-and-snow tick. Locking a completed 8-layer
        // snow block in as a solid SNOW_BLOCK and putting a fresh 1-layer snow
        // cap above it means vanilla's reset only touches the fresh cap (a
        // no-op), so accumulated snow is never wiped and slow configs work.
        BlockPos newSnowPos = topSnowPos.up();
        if (!world.getBlockState(newSnowPos).isAir()) {
            return;
        }
        if (!Blocks.SNOW.getDefaultState().canPlaceAt(world, newSnowPos)) {
            return;
        }

        world.setBlockState(topSnowPos, Blocks.SNOW_BLOCK.getDefaultState(), 3);
        world.setBlockState(newSnowPos, Blocks.SNOW.getDefaultState().with(SnowBlock.LAYERS, 1), 3);

    }

    private static BlockPos findTopSnowBlock(ServerWorld world, BlockPos startPos) {
        BlockPos current = startPos;
        while (isSnow(world.getBlockState(current.up()))) {
            current = current.up();
        }
        return current;
    }

    private static int countSnowLayers(ServerWorld world, BlockPos topSnowPos) {
        int totalLayers = 0;
        BlockPos current = topSnowPos;
        while (current.getY() > world.getBottomY()) {
            int blockLayers = layerCount(world.getBlockState(current));
            if (blockLayers == 0) {
                break;
            }
            totalLayers += blockLayers;
            current = current.down();
        }
        return totalLayers;
    }

    private static boolean isSnow(BlockState state) {
        return state.getBlock() == Blocks.SNOW;
    }

    /** Layers from a snow layer block (1-8), a solid snow block (8), or nothing (0). */
    private static int layerCount(BlockState state) {
        if (isSnow(state)) {
            return state.get(SnowBlock.LAYERS);
        }
        return state.is(Blocks.SNOW_BLOCK) ? 8 : 0;
    }

    private static float getBiomeTemperature(ServerWorld world, BlockPos pos) {
        // Direct call - no reflection. Production runtimes remap Minecraft names,
        // so reflective lookups by dev names silently failed and every column
        // was rejected as too warm: snow never accumulated.
        return world.getBiome(pos).value().getTemperature();
    }

    private static Object invokeWorldBiome(ServerWorld world, BlockPos pos) throws ReflectiveOperationException {
        Method[] methods = world.getClass().getMethods();
        for (int index = 0; index < methods.length; index++) {
            Method method = methods[index];
            if (!"getBiome".equals(method.getName())) {
                continue;
            }
            Class<?>[] parameterTypes = method.getParameterTypes();
            if (parameterTypes.length == 1 && parameterTypes[0].isAssignableFrom(pos.getClass())) {
                return method.invoke(world, pos);
            }
        }

        try {
            Method storedBiome = world.getClass().getMethod("getGeneratorStoredBiome", int.class, int.class, int.class);
            return storedBiome.invoke(world, pos.getX() >> 2, pos.getY() >> 2, pos.getZ() >> 2);
        } catch (NoSuchMethodException ignored) {
        }

        try {
            Object biomeAccess = world.getClass().getMethod("getBiomeAccess").invoke(world);
            return biomeAccess.getClass().getMethod("getBiome", pos.getClass()).invoke(biomeAccess, pos);
        } catch (NoSuchMethodException ignored) {
        }

        return null;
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

    private static void runTestProbe(ServerWorld world) {
        java.util.List<net.minecraft.server.network.ServerPlayerEntity> players = world.getPlayers();
        if (players.isEmpty()) {
            return;
        }
        net.minecraft.server.network.ServerPlayerEntity player = players.get(0);

        if (!testSetupDone) {
            BlockPos snowyPos = findSnowyColumn(world, player.getBlockPos());
            if (snowyPos == null) {
                return;
            }
            player.requestTeleport(snowyPos.getX() + 0.5D, snowyPos.getY() + 1.0D, snowyPos.getZ() + 0.5D);
            world.setWeather(0, TEST_TICKS + 4000, true, false);
            if (!world.isRaining()) {
                return;
            }
            testBaseline = countSnowInArea(world, snowyPos, 3);
            testElapsed = 0;
            testSetupDone = true;
            System.out.println("[Snow Accumulation][test] started at " + snowyPos
                    + " temperature=" + getBiomeTemperature(world, snowyPos) + " baseline=" + testBaseline);
            return;
        }

        testElapsed++;
        if (testElapsed >= TEST_TICKS) {
            int finalCount = countSnowInArea(world, player.getBlockPos(), 3);
            boolean pass = finalCount > testBaseline;
            System.out.println("SNOW_ACCUMULATION_TEST_RESULT: " + (pass ? "PASS" : "FAIL")
                    + " baseline=" + testBaseline + " final=" + finalCount
                    + " ticks=" + testElapsed + " rain=" + world.isRaining());
            testFinished = true;
        }
    }

    private static BlockPos findSnowyColumn(ServerWorld world, BlockPos origin) {
        int originChunkX = origin.getX() >> 4;
        int originChunkZ = origin.getZ() >> 4;
        for (int radius = 0; radius <= 16; radius++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    int x = ((originChunkX + dx) << 4) + 8;
                    int z = ((originChunkZ + dz) << 4) + 8;
                    int y = world.getTopY(Heightmap.Type.WORLD_SURFACE, x, z);
                    BlockPos pos = new BlockPos(x, y, z);
                    if (getBiomeTemperature(world, pos) <= 0.15F && world.isSkyVisible(pos)) {
                        return pos;
                    }
                }
            }
        }
        return null;
    }

    private static int countSnowInArea(ServerWorld world, BlockPos center, int chunkRadius) {
        int centerChunkX = center.getX() >> 4;
        int centerChunkZ = center.getZ() >> 4;
        int total = 0;
        int minY = Math.max(world.getBottomY(), center.getY() - 40);
        int maxY = Math.min(world.getTopY(), center.getY() + 40);
        BlockPos.Mutable cursor = new BlockPos.Mutable();
        for (int chunkX = centerChunkX - chunkRadius; chunkX <= centerChunkX + chunkRadius; chunkX++) {
            for (int chunkZ = centerChunkZ - chunkRadius; chunkZ <= centerChunkZ + chunkRadius; chunkZ++) {
                if (!world.isChunkLoaded(chunkX, chunkZ)) {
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

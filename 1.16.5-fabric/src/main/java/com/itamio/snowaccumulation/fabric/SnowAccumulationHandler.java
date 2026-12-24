package com.itamio.snowaccumulation.fabric;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Random;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.server.level.ServerLevel;

public final class SnowAccumulationHandler {
    private static final Random RANDOM = new Random();
    private static final int CONFIG_CHECK_INTERVAL = 200;

    private static int accumulationTickCounter = 0;
    private static int configCheckCounter = 0;

    // In-game probe (GitHub Actions): -Dsnowaccumulation.testTicks=6000
    private static final int TEST_TICKS = Integer.getInteger("snowaccumulation.testTicks", 0);
    private static boolean testSetupDone = false;
    private static boolean testFinished = false;
    private static int testElapsed = 0;
    private static int testBaseline = -1;
    private static int originLogs = 0;
    private static int columnLogs = 0;

    private SnowAccumulationHandler() {
    }

    public static void onServerTick(Object serverObject) {
        if (!(serverObject instanceof MinecraftServer)) {
            return;
        }

        ServerLevel world = resolveOverworld((MinecraftServer) serverObject);
        if (world == null) {
            return;
        }

        if (TEST_TICKS > 0 && !testFinished) {
            runTestProbe(world);
        }

        configCheckCounter++;
        if (configCheckCounter >= CONFIG_CHECK_INTERVAL) {
            configCheckCounter = 0;
            SnowAccumulationConfig.reloadIfChanged();
        }

        accumulationTickCounter++;
        if (accumulationTickCounter < SnowAccumulationConfig.getAccumulationSpeed()) {
            return;
        }
        accumulationTickCounter = 0;

        if (!world.isRaining()) {
            return;
        }

        List<ServerPlayer> players = world.players();
        if (players.isEmpty()) {
            return;
        }

        // Direct call - the old reflective player-position lookup fails under
        // production remapping, which silently disabled all accumulation.
        ServerPlayer player = players.get(RANDOM.nextInt(players.size()));
        BlockPos playerPos = player.blockPosition();
        if (playerPos == null) {
            return;
        }

        int playerChunkX = playerPos.getX() >> 4;
        int playerChunkZ = playerPos.getZ() >> 4;
        int chunkRadius = SnowAccumulationConfig.getChunkRadius();
        int chunksPerTick = SnowAccumulationConfig.getChunksPerTick();

        for (int chunkIndex = 0; chunkIndex < chunksPerTick; chunkIndex++) {
            int chunkX = playerChunkX + RANDOM.nextInt(chunkRadius * 2 + 1) - chunkRadius;
            int chunkZ = playerChunkZ + RANDOM.nextInt(chunkRadius * 2 + 1) - chunkRadius;
            if (!world.hasChunk(chunkX, chunkZ)) {
                continue;
            }

            for (int blockIndex = 0; blockIndex < SnowAccumulationConfig.getBlocksPerChunk(); blockIndex++) {
                int x = (chunkX << 4) + RANDOM.nextInt(16);
                int z = (chunkZ << 4) + RANDOM.nextInt(16);
                processColumn(world, x, z);
            }
        }
    }

    private static void processColumn(ServerLevel world, int x, int z) {
        int topY = world.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
        if (topY <= 0) {
            return;
        }

        BlockPos surfacePos = new BlockPos(x, topY - 1, z);
        BlockState surfaceState = world.getBlockState(surfacePos);

        if (columnLogs < 20) {
            columnLogs++;
            System.out.println("[Snow Accumulation][debug] column x=" + x + " z=" + z
                    + " topY=" + topY + " surface=" + surfaceState
                    + " above=" + world.getBlockState(surfacePos.above())
                    + " raining=" + world.isRaining()
                    + " sky=" + world.canSeeSky(surfacePos.above())
                    + " temp=" + getBiomeTemperature(world, surfacePos)
                    + " maxHeight=" + SnowAccumulationConfig.getMaxSnowHeight());
        }

        if (isSnow(surfaceState)) {
            BlockPos topSnowPos = findTopSnowBlock(world, surfacePos);
            BlockPos precipitationPos = topSnowPos.above();
            if (shouldAccumulateAt(world, precipitationPos)) {
                growSnowColumn(world, topSnowPos);
            }
            return;
        }

        BlockPos placementPos = surfacePos.above();
        if (!shouldAccumulateAt(world, placementPos)) {
            return;
        }
        if (!world.getBlockState(placementPos).isAir()) {
            return;
        }
        if (!Blocks.SNOW.defaultBlockState().canSurvive(world, placementPos)) {
            return;
        }
        if (SnowAccumulationConfig.getMaxSnowHeight() < 1) {
            return;
        }

        world.setBlockAndUpdate(placementPos, Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS, 1));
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

        BlockPos newSnowPos = topSnowPos.above();
        if (!world.getBlockState(newSnowPos).isAir()) {
            return;
        }
        if (!Blocks.SNOW.defaultBlockState().canSurvive(world, newSnowPos)) {
            return;
        }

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
        while (current.getY() > 0) {
            BlockState state = world.getBlockState(current);
            if (!isSnow(state)) {
                break;
            }
            totalLayers += state.getValue(SnowLayerBlock.LAYERS);
            current = current.below();
        }
        return totalLayers;
    }

    private static boolean isSnow(BlockState state) {
        return state.is(Blocks.SNOW);
    }

    private static ServerLevel resolveOverworld(MinecraftServer server) {
        try {
            Method method = server.getClass().getMethod("overworld");
            Object world = method.invoke(server);
            if (world instanceof ServerLevel) {
                return (ServerLevel) world;
            }
        } catch (ReflectiveOperationException ignored) {
        }

        for (Method method : server.getClass().getMethods()) {
            if (method.getParameterCount() == 0 && ServerLevel.class.isAssignableFrom(method.getReturnType())) {
                try {
                    Object world = method.invoke(server);
                    if (world instanceof ServerLevel) {
                        return (ServerLevel) world;
                    }
                } catch (ReflectiveOperationException ignored) {
                }
            }
        }

        return null;
    }

    private static BlockPos extractPlayerPos(Object player) {
        try {
            Method method = player.getClass().getMethod("blockPosition");
            Object pos = method.invoke(player);
            if (pos instanceof BlockPos) {
                return (BlockPos) pos;
            }
        } catch (ReflectiveOperationException ignored) {
        }

        try {
            Method method = player.getClass().getMethod("getBlockPos");
            Object pos = method.invoke(player);
            if (pos instanceof BlockPos) {
                return (BlockPos) pos;
            }
        } catch (ReflectiveOperationException ignored) {
        }

        return null;
    }

    private static float getBiomeTemperature(ServerLevel world, BlockPos pos) {
        // Direct call - no reflection (production runtimes remap MC names).
        return world.getBiome(pos).getTemperature(pos);
    }

    private static Object invokeWorldBiome(ServerLevel world, BlockPos pos) throws ReflectiveOperationException {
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

    private static void runTestProbe(ServerLevel world) {
        java.util.List<ServerPlayer> players = world.getPlayers(p -> true);
        if (players.isEmpty()) {
            return;
        }
        ServerPlayer player = players.get(0);

        if (!testSetupDone) {
            BlockPos snowyPos = findSnowyColumn(world, player.blockPosition());
            if (snowyPos == null) {
                return;
            }
            player.teleportTo(snowyPos.getX() + 0.5D, snowyPos.getY() + 1.0D, snowyPos.getZ() + 0.5D);
            world.getLevelData().setRaining(true);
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
            int finalCount = countSnowInArea(world, player.blockPosition(), 3);
            boolean pass = finalCount > testBaseline;
            System.out.println("SNOW_ACCUMULATION_TEST_RESULT: " + (pass ? "PASS" : "FAIL")
                    + " baseline=" + testBaseline + " final=" + finalCount
                    + " ticks=" + testElapsed + " rain=" + world.isRaining());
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
                                + " biome=" + world.getBiome(pos) + " surface=" + world.getBlockState(pos.offset(0, -1, 0)));
                    }
                    if (temperature <= 0.15F && world.canSeeSky(pos)
                            && isSnowyNeighborhood(world, originChunkX + dx, originChunkZ + dz)) {
                        return pos;
                    }
                }
            }
        }
        return null;
    }

    private static boolean isSnowyNeighborhood(ServerLevel world, int chunkX, int chunkZ) {
        // At least 5 of the 9 chunk centers around the candidate must be cold:
        // interior-quality placement without requiring a perfect ring.
        int cold = 0;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                int x = ((chunkX + dx) << 4) + 8;
                int z = ((chunkZ + dz) << 4) + 8;
                int y = world.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
                if (getBiomeTemperature(world, new BlockPos(x, y, z)) <= 0.15F) {
                    cold++;
                }
            }
        }
        return cold >= 5;
    }

    private static int countSnowInArea(ServerLevel world, BlockPos center, int chunkRadius) {
        int centerChunkX = center.getX() >> 4;
        int centerChunkZ = center.getZ() >> 4;
        int total = 0;
        int minY = Math.max(0, center.getY() - 40);
        int maxY = Math.min(world.getHeight(), center.getY() + 40);
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int chunkX = centerChunkX - chunkRadius; chunkX <= centerChunkX + chunkRadius; chunkX++) {
            for (int chunkZ = centerChunkZ - chunkRadius; chunkZ <= centerChunkZ + chunkRadius; chunkZ++) {
                if (!world.hasChunk(chunkX, chunkZ)) {
                    continue;
                }
                for (int x = (chunkX << 4); x < (chunkX << 4) + 16; x++) {
                    for (int z = (chunkZ << 4); z < (chunkZ << 4) + 16; z++) {
                        for (int y = minY; y < maxY; y++) {
                            BlockState state = world.getBlockState(cursor.set(x, y, z));
                            if (isSnow(state)) {
                                total += state.getValue(SnowLayerBlock.LAYERS);
                            }
                        }
                    }
                }
            }
        }
        return total;
    }
}

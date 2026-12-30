package com.itamio.snowaccumulation.fabric;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Snow Accumulation 4.1.0+: Minecraft's own snow ticking places and grows snow
 * naturally during snowfall. This mod only raises the vanilla layer cap from
 * config/snowaccumulation/config.txt (maxSnowHeight) via the vanilla
 * snowAccumulationHeight gamerule (clamped to the vanilla maximum of 8).
 */
public final class SnowAccumulationHandler {
    private static final int CONFIG_CHECK_INTERVAL = 20;
    private static final int VANILLA_MAX_LAYERS = 8;
    private static final double CAP_UNLOCK_CREDITS = 16.0D;

    private static int configCheckCounter = 0;
    private static int appliedCap = -1;
    private static int rampCap = 1;
    private static double capCredit = 0.0D;

    // In-game probe (GitHub Actions): -Dsnowaccumulation.testTicks=6000
    private static final int TEST_TICKS = Integer.getInteger("snowaccumulation.testTicks", 0);
    private static boolean testSetupDone = false;
    private static boolean testFinished = false;
    private static int testElapsed = 0;
    private static int testBaseline = -1;
    private static int originLogs = 0;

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

        configCheckCounter++;
        if (configCheckCounter >= CONFIG_CHECK_INTERVAL || appliedCap < 0) {
            configCheckCounter = 0;
            SnowAccumulationConfig.reloadIfChanged();
        }

        // Vanilla still decides WHERE and WHEN snow grows; we only unlock the
        // layer cap gradually at the configured rate, one cap step at a time.
        int targetCap = Math.max(1, Math.min(SnowAccumulationConfig.getMaxSnowHeight(), VANILLA_MAX_LAYERS));
        if (rampCap > targetCap) {
            rampCap = targetCap;
        }
        capCredit += SnowAccumulationConfig.getEffectiveAttemptsPerTick();
        if (capCredit >= CAP_UNLOCK_CREDITS && rampCap < targetCap) {
            int gained = (int) (capCredit / CAP_UNLOCK_CREDITS);
            capCredit -= gained * CAP_UNLOCK_CREDITS;
            rampCap = Math.min(targetCap, rampCap + gained);
        }
        syncVanillaSnowCap(world, server);

        if (TEST_TICKS > 0 && !testFinished) {
            runTestProbe(world, server);
        }
    }

    private static void syncVanillaSnowCap(ServerLevel world, MinecraftServer server) {
        int cap = Math.max(1, Math.min(rampCap,
                Math.min(SnowAccumulationConfig.getMaxSnowHeight(), VANILLA_MAX_LAYERS)));
        if (cap == appliedCap) {
            return;
        }
        appliedCap = cap;
        ((GameRules.IntegerValue) world.getGameRules().getRule(GameRules.RULE_SNOW_ACCUMULATION_HEIGHT))
                .set(cap, server);
        System.out.println("[Snow Accumulation] vanilla snow ticking enabled: snowAccumulationHeight=" + cap
                + " (config maxSnowHeight=" + SnowAccumulationConfig.getMaxSnowHeight()
                + ", capUnlockRate=" + String.format("%.4f", SnowAccumulationConfig.getEffectiveAttemptsPerTick())
                + " units/tick)");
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

    private static boolean isSnow(BlockState state) {
        return state.is(Blocks.SNOW);
    }

    // ------------------------------------------------------------------
    // In-game probe for GitHub Actions. It never places snow itself: it
    // only teleports the player, forces rain, and COUNTS snow layers, so
    // a PASS means vanilla's natural snowfall really produced the snow.
    // ------------------------------------------------------------------
    private static void runTestProbe(ServerLevel world, MinecraftServer server) {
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
            // Raise randomTickSpeed for the test server only: since 1.20.2 vanilla
            // paces natural snow accumulation with this gamerule.
            ((GameRules.IntegerValue) world.getGameRules().getRule(GameRules.RULE_RANDOMTICKING))
                    .set(100, server);
            if (!world.isRaining()) {
                // rainLevel lerps toward 1 over a few ticks - retry on the next tick
                return;
            }
            testBaseline = countSnowInArea(world, snowyPos, 3);
            testElapsed = 0;
            testSetupDone = true;
            System.out.println("[Snow Accumulation][test] started at " + snowyPos + " biome=" + world.getBiome(snowyPos)
                    + " temperature=" + getBiomeTemperature(world, snowyPos)
                    + " snowAccumulationHeight=" + appliedCap
                    + " baseline=" + testBaseline);
            return;
        }

        testElapsed++;
        if (testElapsed % 600 == 0) {
            System.out.println("[Snow Accumulation][test] tick=" + testElapsed
                    + " layers=" + countSnowInArea(world, player.blockPosition(), 3)
                    + " maxColumnLayers=" + maxColumnLayers(world, player.blockPosition(), 3));
        }

        if (testElapsed >= TEST_TICKS) {
            int finalCount = countSnowInArea(world, player.blockPosition(), 3);
            int maxColumn = maxColumnLayers(world, player.blockPosition(), 3);
            boolean pass = finalCount > testBaseline && maxColumn > 3;
            System.out.println("SNOW_ACCUMULATION_TEST_RESULT: " + (pass ? "PASS" : "FAIL")
                    + " baseline=" + testBaseline
                    + " final=" + finalCount
                    + " maxColumnLayers=" + maxColumn
                    + " snowAccumulationHeight=" + appliedCap
                    + " ticks=" + testElapsed
                    + " rain=" + world.isRaining()
                    + " biome=" + world.getBiome(player.blockPosition()));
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

    private static int maxColumnLayers(ServerLevel world, BlockPos center, int chunkRadius) {
        int centerChunkX = center.getX() >> 4;
        int centerChunkZ = center.getZ() >> 4;
        int best = 0;
        int minY = Math.max(world.getMinBuildHeight(), center.getY() - 40);
        int maxY = Math.min(world.getMaxBuildHeight(), center.getY() + 40);
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int chunkX = centerChunkX - chunkRadius; chunkX <= centerChunkX + chunkRadius; chunkX++) {
            for (int chunkZ = centerChunkZ - chunkRadius; chunkZ <= centerChunkZ + chunkRadius; chunkZ++) {
                if (!world.hasChunk(chunkX, chunkZ)) {
                    continue;
                }
                for (int x = (chunkX << 4); x < (chunkX << 4) + 16; x++) {
                    for (int z = (chunkZ << 4); z < (chunkZ << 4) + 16; z++) {
                        int column = 0;
                        for (int y = minY; y < maxY; y++) {
                            BlockState state = world.getBlockState(cursor.set(x, y, z));
                            if (isSnow(state)) {
                                column += state.getValue(SnowLayerBlock.LAYERS);
                            } else if (column > 0) {
                                best = Math.max(best, column);
                                column = 0;
                            }
                        }
                        best = Math.max(best, column);
                    }
                }
            }
        }
        return best;
    }
}

package com.itamio.snowaccumulation.forge;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;

/** Keeps vanilla's pre-1.19.3 ice-and-snow tick from wiping accumulated snow layers. */
public final class SnowVanillaResetGuard {
    private static boolean logged = false;
    private static int skippedResets = 0;
    private static final boolean[] traced = new boolean[10];

    private SnowVanillaResetGuard() {
    }

    private static final long[] calls = new long[2];
    private static final long[] snowCurrent = new long[2];
    private static final long[] deepCurrent = new long[2];
    static {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> System.out.println(
                "[Snow Accumulation][trace-summary] ordinal0 calls=" + calls[0]
                + " snowCurrent=" + snowCurrent[0] + " deepCurrent=" + deepCurrent[0]
                + " skipped=" + skippedResets
                + " | ordinal1 calls=" + calls[1]
                + " snowCurrent=" + snowCurrent[1] + " deepCurrent=" + deepCurrent[1])));
    }

    public static void trace(int ordinal, BlockPos pos, BlockState newState, BlockState current) {
        if (ordinal < 2) {
            calls[ordinal]++;
            if (current.is(Blocks.SNOW)) {
                snowCurrent[ordinal]++;
                if (current.getValue(SnowLayerBlock.LAYERS) > 1) deepCurrent[ordinal]++;
            }
        }
        if (!traced[ordinal]) {
            traced[ordinal] = true;
            System.out.println("[Snow Accumulation][trace] ordinal=" + ordinal + " pos=" + pos
                    + " new=" + newState + " current=" + current);
        }
        if (current.is(Blocks.SNOW) && current.getValue(SnowLayerBlock.LAYERS) > 1 && !traced[ordinal + 5]) {
            traced[ordinal + 5] = true;
            System.out.println("[Snow Accumulation][trace-DEEP] ordinal=" + ordinal + " pos=" + pos
                    + " new=" + newState + " current=" + current);
        }
    }

    public static boolean shouldReplace(Level world, BlockPos pos, BlockState newState) {
        if (newState.is(Blocks.SNOW)
                && newState.getValue(SnowLayerBlock.LAYERS) == 1) {
            BlockState current = world.getBlockState(pos);
            if (current.is(Blocks.SNOW)) {
                skippedResets++;
                if (!logged) {
                    logged = true;
                    System.out.println("[Snow Accumulation] vanilla snow reset guard active"
                            + " (keeps snow layers on pre-1.19.3, currentLayers="
                            + current.getValue(SnowLayerBlock.LAYERS) + ")");
                }
                if (skippedResets % 500 == 0) {
                    System.out.println("[Snow Accumulation] vanilla snow reset guard skipped " + skippedResets + " resets");
                }
                return false;
            }
        }
        return true;
    }
}

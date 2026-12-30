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

    private SnowVanillaResetGuard() {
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

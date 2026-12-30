package com.itamio.snowaccumulation.fabric;

import net.minecraft.block.Blocks;
import net.minecraft.block.SnowBlock;
import net.minecraft.block.BlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

/** Keeps vanilla's pre-1.19.3 ice-and-snow tick from wiping accumulated snow layers. */
public final class SnowVanillaResetGuard {
    private static boolean logged = false;
    private static int skippedResets = 0;

    private SnowVanillaResetGuard() {
    }

    public static boolean shouldReplace(World world, BlockPos pos, BlockState newState) {
        if (newState.getBlock() == Blocks.SNOW
                && newState.get(SnowBlock.LAYERS) == 1) {
            BlockState current = world.getBlockState(pos);
            if (current.getBlock() == Blocks.SNOW) {
                skippedResets++;
                if (!logged) {
                    logged = true;
                    System.out.println("[Snow Accumulation] vanilla snow reset guard active"
                            + " (keeps snow layers on pre-1.19.3, currentLayers="
                            + current.get(SnowBlock.LAYERS) + ")");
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

package com.itamio.snowaccumulation.mixin;

import com.itamio.snowaccumulation.fabric.SnowVanillaResetGuard;
import net.minecraft.block.BlockState;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Vanilla's ice-and-snow pass in ServerWorld.tickChunk unconditionally replaces
 * the top snow block with a 1-layer snow block, wiping accumulated layers. Skip
 * only that specific replacement when deeper snow is already present; vanilla
 * still decides where and when snow starts and all other block changes proceed.
 */
@Mixin(ServerWorld.class)
public abstract class SnowTickChunkMixin {
    @Redirect(
            method = "tickChunk",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/server/world/ServerWorld;setBlockState"
                            + "(Lnet/minecraft/util/math/BlockPos;Lnet/minecraft/block/BlockState;)Z",
                    ordinal = 0
            )
    )
    private boolean snow$keepDeepSnow(ServerWorld world, BlockPos pos, BlockState state) {
        if (!SnowVanillaResetGuard.shouldReplace(world, pos, state)) {
            return false;
        }
        return world.setBlockState(pos, state);
    }
}

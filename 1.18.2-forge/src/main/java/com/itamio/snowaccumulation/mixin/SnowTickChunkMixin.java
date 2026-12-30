package com.itamio.snowaccumulation.mixin;

import com.itamio.snowaccumulation.forge.SnowVanillaResetGuard;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Vanilla's ice-and-snow pass in ServerLevel.tickChunk unconditionally replaces
 * the top snow block with a 1-layer snow block, wiping accumulated layers. Skip
 * only that specific replacement when deeper snow is already present; vanilla
 * still decides where and when snow starts and all other block changes proceed.
 */
@Mixin(ServerLevel.class)
public abstract class SnowTickChunkMixin {
    @Redirect(
            method = "tickChunk",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/server/level/ServerLevel;setBlockAndUpdate"
                            + "(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Z",
                    ordinal = 1
            )
    )
    private boolean snow$keepDeepSnow(ServerLevel world, BlockPos pos, BlockState state) {
        if (!SnowVanillaResetGuard.shouldReplace(world, pos, state)) {
            return false;
        }
        return world.setBlockAndUpdate(pos, state);
    }
}

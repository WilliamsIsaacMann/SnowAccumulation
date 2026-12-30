package com.itamio.snowaccumulation.mixin;

import com.itamio.snowaccumulation.forge.SnowVanillaResetGuard;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Diagnostic: sweep ordinals to locate the snow reset callsite in Forge's patched tickChunk. */
@Mixin(ServerLevel.class)
public abstract class SnowTickChunkMixin {
    @Redirect(method = "tickChunk", require = 0,
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/server/level/ServerLevel;setBlockAndUpdate"
                            + "(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Z",
                    ordinal = 0))
    private boolean snow$guard0(ServerLevel world, BlockPos pos, BlockState state) {
        SnowVanillaResetGuard.trace(0, pos, state, world.getBlockState(pos));
        return SnowVanillaResetGuard.shouldReplace(world, pos, state)
                ? world.setBlockAndUpdate(pos, state) : false;
    }

    @Redirect(method = "tickChunk", require = 0,
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/server/level/ServerLevel;setBlockAndUpdate"
                            + "(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Z",
                    ordinal = 1))
    private boolean snow$guard1(ServerLevel world, BlockPos pos, BlockState state) {
        SnowVanillaResetGuard.trace(1, pos, state, world.getBlockState(pos));
        return SnowVanillaResetGuard.shouldReplace(world, pos, state)
                ? world.setBlockAndUpdate(pos, state) : false;
    }

    @Redirect(method = "tickChunk", require = 0,
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/server/level/ServerLevel;setBlockAndUpdate"
                            + "(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Z",
                    ordinal = 2))
    private boolean snow$guard2(ServerLevel world, BlockPos pos, BlockState state) {
        SnowVanillaResetGuard.trace(2, pos, state, world.getBlockState(pos));
        return SnowVanillaResetGuard.shouldReplace(world, pos, state)
                ? world.setBlockAndUpdate(pos, state) : false;
    }

    @Redirect(method = "tickChunk", require = 0,
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/server/level/ServerLevel;setBlockAndUpdate"
                            + "(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Z",
                    ordinal = 3))
    private boolean snow$guard3(ServerLevel world, BlockPos pos, BlockState state) {
        SnowVanillaResetGuard.trace(3, pos, state, world.getBlockState(pos));
        return SnowVanillaResetGuard.shouldReplace(world, pos, state)
                ? world.setBlockAndUpdate(pos, state) : false;
    }

    @Redirect(method = "tickChunk", require = 0,
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/server/level/ServerLevel;setBlockAndUpdate"
                            + "(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Z",
                    ordinal = 4))
    private boolean snow$guard4(ServerLevel world, BlockPos pos, BlockState state) {
        SnowVanillaResetGuard.trace(4, pos, state, world.getBlockState(pos));
        return SnowVanillaResetGuard.shouldReplace(world, pos, state)
                ? world.setBlockAndUpdate(pos, state) : false;
    }
}

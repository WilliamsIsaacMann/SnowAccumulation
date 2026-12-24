package com.itamio.snowaccumulation.forge;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.fml.LogicalSide;
import net.minecraftforge.fml.common.Mod;

@Mod(SnowAccumulationForgeMod.MOD_ID)
public final class SnowAccumulationForgeMod {
    public static final String MOD_ID = "snowaccumulation";

    public SnowAccumulationForgeMod() {
        SnowAccumulationConfig.load();
        MinecraftForge.EVENT_BUS.addListener(this::onWorldTick);
        System.out.println("[Snow Accumulation] Forge server logic loaded (WorldTickEvent pattern).");
    }

    // Forge 1.17.1 has no ServerTickEvent#getServer()/server field and no
    // ServerLifecycleHooks at either legacy package (the 1.17 FML rewrite moved
    // it), so the old reflection chain always resolved to null and the mod never
    // ticked despite loading fine. WorldTickEvent carries the Level itself - no
    // reflection needed on any Forge version.
    private void onWorldTick(TickEvent.WorldTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.side != LogicalSide.SERVER) {
            return;
        }
        if (!(event.world instanceof ServerLevel)) {
            return;
        }
        ServerLevel world = (ServerLevel) event.world;
        if (!world.dimension().equals(Level.OVERWORLD)) {
            return;
        }
        SnowAccumulationHandler.onWorldTick(world);
    }
}

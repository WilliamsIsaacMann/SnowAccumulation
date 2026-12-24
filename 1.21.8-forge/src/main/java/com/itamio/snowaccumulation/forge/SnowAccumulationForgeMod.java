package com.itamio.snowaccumulation.forge;

import net.minecraftforge.event.TickEvent;
import net.minecraftforge.fml.common.Mod;

@Mod(SnowAccumulationForgeMod.MOD_ID)
public final class SnowAccumulationForgeMod {
    public static final String MOD_ID = "snowaccumulation";

    public SnowAccumulationForgeMod() {
        SnowAccumulationConfig.load();
        TickEvent.ServerTickEvent.Post.BUS.addListener(event -> SnowAccumulationHandler.onServerTick(event.getServer()));
        System.out.println("[Snow Accumulation] Forge server logic loaded.");
    }
}

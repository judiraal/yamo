package com.judiraal.yammo;

import com.judiraal.yammo.mods.minecraft.FixUnionFileSystemProvider;
import com.mojang.logging.LogUtils;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import org.slf4j.Logger;

@Mod(Yammo.MOD_ID)
public class Yammo {
    public static final Logger LOGGER = LogUtils.getLogger();
    public static final String MOD_ID = "yammo";

    public Yammo(ModContainer container, IEventBus modBus) {
        modBus.addListener(YammoConfig::configure);
        modBus.addListener(FixUnionFileSystemProvider::setup);
        container.registerConfig(ModConfig.Type.COMMON, YammoConfig.SPEC);
    }
}

package com.judiraal.yammo.mods;

import net.neoforged.fml.loading.FMLLoader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

public class ConditionalMixin implements IMixinConfigPlugin {
    private static boolean present(String id) {
        return FMLLoader.getLoadingModList().getModFileById(id) != null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        return switch (mixinClassName.substring(mixinClassName.lastIndexOf('.') + 1)) {
            case "DataFixersMixin", "RegistrationMixin" -> StartupOptions.current().deferDfu(present("structurize"));
            case "StructureTemplateManagerMixin" -> StartupOptions.current().lazyDFU();
            case "CurioInventoryCapabilityMixin" -> present("curios");
            case "InvisibilityRingMixin" -> present("curios") && present("irons_spellbooks");
            default -> true;
        };
    }

    @Override public void onLoad(String mixinPackage) {}
    @Override public String getRefMapperConfig() { return null; }
    @Override public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String target, ClassNode node, String name, IMixinInfo info) {}
    @Override public void postApply(String target, ClassNode node, String name, IMixinInfo info) {}
}

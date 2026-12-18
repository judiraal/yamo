package com.judiraal.yammo.mixin.minecraft;

import com.judiraal.yammo.YammoConfig;
import com.judiraal.yammo.mods.minecraft.LazyDataFixerBuilder;
import com.judiraal.yammo.mods.minecraft.StructureTemplateCache;
import com.mojang.datafixers.DataFixer;
import com.mojang.datafixers.DataFixerUpper;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Optional;

@Mixin(StructureTemplateManager.class)
public abstract class StructureTemplateManagerMixin implements StructureTemplateCache.Access {
    @Unique private volatile StructureTemplateCache yammo$storage;

    @Shadow protected abstract Optional<StructureTemplate> tryLoad(ResourceLocation id);

    @Override public StructureTemplateCache yammo$cache() { return yammo$storage; }
    @Override public Optional<StructureTemplate> yammo$tryLoad(ResourceLocation id) { return tryLoad(id); }

    @ModifyArg(method = "readStructure(Lnet/minecraft/nbt/CompoundTag;)Lnet/minecraft/world/level/levelgen/structure/templatesystem/StructureTemplate;",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/util/datafix/DataFixTypes;updateToCurrentVersion(Lcom/mojang/datafixers/DataFixer;Lnet/minecraft/nbt/CompoundTag;I)Lnet/minecraft/nbt/CompoundTag;"), index = 0, require = 1)
    private DataFixer yammo$cacheConversions(DataFixer original) {
        if (!YammoConfig.options().structures()) return original;
        // Structurize keeps the concrete Minecraft fixer. Never cache a mod's private fixer.
        if (!(original instanceof LazyDataFixerBuilder)
                && !(original instanceof DataFixerUpper && original == DataFixers.getDataFixer())) return original;
        var cache = yammo$storage;
        if (cache == null) {
            synchronized (this) {
                cache = yammo$storage;
                if (cache == null) yammo$storage = cache = new StructureTemplateCache(original);
            }
        }
        return cache;
    }

    @Inject(method = "onResourceManagerReload", at = @At("HEAD"), require = 1)
    private synchronized void yammo$invalidate(CallbackInfo ci) {
        if (yammo$storage != null) yammo$storage.close();
        yammo$storage = null;
    }
}

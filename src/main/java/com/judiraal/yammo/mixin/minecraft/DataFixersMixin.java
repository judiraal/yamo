package com.judiraal.yammo.mixin.minecraft;

import com.judiraal.yammo.mods.minecraft.LazyDataFixerBuilder;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.datafixers.DataFixerBuilder;
import net.minecraft.util.datafix.DataFixers;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(DataFixers.class)
public class DataFixersMixin {
    // Defer the transformed vanilla factory, including other mods' additions to its builder.
    @WrapOperation(method = "<clinit>", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/util/datafix/DataFixers;createFixerUpper()Lcom/mojang/datafixers/DataFixerBuilder$Result;"), require = 1)
    private static DataFixerBuilder.Result yammo$deferFactory(Operation<DataFixerBuilder.Result> original) {
        return new LazyDataFixerBuilder(() -> original.call()).build();
    }
}

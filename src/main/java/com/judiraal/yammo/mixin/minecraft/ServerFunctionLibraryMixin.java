package com.judiraal.yammo.mixin.minecraft;

import com.judiraal.yammo.util.DataPackUtil;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.functions.CommandFunction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.ServerFunctionLibrary;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Collection;

@Mixin(ServerFunctionLibrary.class)
public class ServerFunctionLibraryMixin {
    @Inject(method = "getTag", at = @At("RETURN"), cancellable = true)
    private void yammo$disableModFunctions(ResourceLocation location, CallbackInfoReturnable<Collection<CommandFunction<CommandSourceStack>>> cir) {
        var result = DataPackUtil.limitFunctions(cir.getReturnValue());
        if (result != cir.getReturnValue()) cir.setReturnValue(result);
    }
}

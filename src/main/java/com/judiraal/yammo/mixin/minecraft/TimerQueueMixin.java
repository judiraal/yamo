package com.judiraal.yammo.mixin.minecraft;

import com.judiraal.yammo.util.DataPackUtil;
import net.minecraft.world.level.timers.FunctionCallback;
import net.minecraft.world.level.timers.TimerCallback;
import net.minecraft.world.level.timers.TimerQueue;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(TimerQueue.class)
public class TimerQueueMixin {
    @Inject(method = "schedule", at = @At("HEAD"), cancellable = true)
    private void yammo$disableModFunctions(String id, long triggerTime, TimerCallback<?> callback, CallbackInfo ci) {
        if (callback instanceof FunctionCallback functionCallback && DataPackUtil.isFunctionLimited(functionCallback.functionId)) {
            ci.cancel();
        }
    }
}

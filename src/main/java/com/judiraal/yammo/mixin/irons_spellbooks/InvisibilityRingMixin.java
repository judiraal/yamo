package com.judiraal.yammo.mixin.irons_spellbooks;

import com.judiraal.yammo.YammoConfig;
import io.redspace.ironsspellbooks.item.curios.CurioBaseItem;
import io.redspace.ironsspellbooks.item.curios.InvisibiltyRing;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import top.theillusivec4.curios.api.CuriosApi;

@Mixin(CurioBaseItem.class)
public abstract class InvisibilityRingMixin {
    // Never retain an equipment result on the singleton item across inventory or player changes.
    @Inject(method = "isEquippedBy", at = @At("HEAD"), cancellable = true, require = 0)
    private void yammo$checkRing(LivingEntity entity, CallbackInfoReturnable<Boolean> cir) {
        if ((Object)this instanceof InvisibiltyRing ring && entity instanceof LocalPlayer && YammoConfig.options().ring()) {
            var inventory = CuriosApi.getCuriosInventory(entity);
            cir.setReturnValue(inventory.isPresent() && inventory.get().findFirstCurio(stack -> stack.getItem() == ring).isPresent());
        }
    }
}

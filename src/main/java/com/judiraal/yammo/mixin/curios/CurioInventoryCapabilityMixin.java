package com.judiraal.yammo.mixin.curios;

import com.judiraal.yammo.YammoConfig;
import net.minecraft.world.item.Item;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import top.theillusivec4.curios.api.SlotResult;
import top.theillusivec4.curios.common.capability.CurioInventoryCapability;

import java.util.Optional;

@Mixin(CurioInventoryCapability.class)
public abstract class CurioInventoryCapabilityMixin {
    // Match Curios' item predicate without constructing a default stack and serializing its components.
    // The predicate overload consults the current inventory, including changes earlier in this tick.
    @Inject(method = "findFirstCurio(Lnet/minecraft/world/item/Item;)Ljava/util/Optional;", at = @At("HEAD"), cancellable = true, require = 0)
    private void yammo$findFirst(Item item, CallbackInfoReturnable<Optional<SlotResult>> cir) {
        if (item != null && YammoConfig.options().curios()) {
            cir.setReturnValue(((CurioInventoryCapability)(Object)this).findFirstCurio(stack -> stack.getItem() == item));
        }
    }
}

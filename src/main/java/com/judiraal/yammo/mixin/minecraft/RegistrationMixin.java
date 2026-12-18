package com.judiraal.yammo.mixin.minecraft;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.datafixers.DSL;
import com.mojang.datafixers.types.Type;
import net.minecraft.SharedConstants;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Skip only optional bootstrap checks. Direct Util.fetchChoiceType calls must still see real types. */
@Mixin({EntityType.Builder.class, BlockEntityType.class})
public abstract class RegistrationMixin {
    @WrapOperation(method = {"build", "register"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/Util;fetchChoiceType(Lcom/mojang/datafixers/DSL$TypeReference;Ljava/lang/String;)Lcom/mojang/datafixers/types/Type;"), require = 0)
    private static Type<?> yammo$skipBootstrapCheck(DSL.TypeReference type, String key, Operation<Type<?>> original) {
        return SharedConstants.IS_RUNNING_IN_IDE ? original.call(type, key) : null;
    }
}

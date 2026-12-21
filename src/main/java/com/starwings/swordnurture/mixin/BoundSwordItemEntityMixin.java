package com.starwings.swordnurture.mixin;

import com.starwings.swordnurture.registry.ModComponents;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.tag.DamageTypeTags;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 已血契本命剑掉落物免疫火焰、岩浆、爆炸与仙人掌等常规销毁伤害。
 */
@Mixin(ItemEntity.class)
public abstract class BoundSwordItemEntityMixin {
    @Shadow
    public abstract ItemStack getStack();

    @Inject(method = "damage", at = @At("HEAD"), cancellable = true)
    private void swordnurture$protectBoundSword(DamageSource source, float amount, CallbackInfoReturnable<Boolean> cir) {
        ItemStack stack = this.getStack();
        if (!stack.isEmpty() && stack.contains(ModComponents.SWORD_DATA)
                && !source.isIn(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            cir.setReturnValue(false);
        }
    }
}

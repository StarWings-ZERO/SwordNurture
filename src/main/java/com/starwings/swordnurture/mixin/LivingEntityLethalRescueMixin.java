package com.starwings.swordnurture.mixin;

import com.starwings.swordnurture.combat.BloodArtsManager;
import com.starwings.swordnurture.combat.CrossDimRescueManager;
import com.starwings.swordnurture.combat.SwordArrayManager;
import com.starwings.swordnurture.combat.VoidWalkManager;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.server.network.ServerPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LivingEntity.class)
public class LivingEntityLethalRescueMixin {
    @Inject(method = "tryUseTotem", at = @At("HEAD"), cancellable = true)
    private void swordnurture$tryCrossDimRescue(DamageSource source, CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this instanceof ServerPlayerEntity player) {
            if (VoidWalkManager.isVoidDeathBypass(player)) {
                return;
            }
            if (BloodArtsManager.trySymbiosisLethalRescue(player, source)) {
                cir.setReturnValue(true);
                return;
            }
            if (CrossDimRescueManager.tryRescueOnDeath(player, source)) {
                cir.setReturnValue(true);
            }
        }
    }

    @Inject(method = "canTarget(Lnet/minecraft/entity/LivingEntity;)Z", at = @At("HEAD"), cancellable = true)
    private void swordnurture$preventTargetingVoidWalker(LivingEntity target, CallbackInfoReturnable<Boolean> cir) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (!self.getWorld().isClient && target != null && VoidWalkManager.isVoidWalking(target)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "takeKnockback", at = @At("HEAD"), cancellable = true)
    private void swordnurture$negateKnockbackInsideSwordSanctuary(double strength, double x, double z, CallbackInfo ci) {
        if ((Object) this instanceof ServerPlayerEntity sp && SwordArrayManager.isPlayerInsideOwnSanctuary(sp)) {
            ci.cancel();
        }
    }
}

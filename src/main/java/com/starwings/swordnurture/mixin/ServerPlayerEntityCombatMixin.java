package com.starwings.swordnurture.mixin;

import com.starwings.swordnurture.combat.SwordCombatHelper;
import com.starwings.swordnurture.combat.VoidWalkManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.screen.NamedScreenHandlerFactory;
import net.minecraft.server.network.ServerPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.OptionalInt;

@Mixin(ServerPlayerEntity.class)
public class ServerPlayerEntityCombatMixin {
    @Inject(method = "getDamageAgainst", at = @At("RETURN"), cancellable = true)
    private void swordnurture$applyTemperamentBonus(Entity target, float baseDamage, DamageSource damageSource,
                                                    CallbackInfoReturnable<Float> cir) {
        ServerPlayerEntity player = (ServerPlayerEntity) (Object) this;
        float updated = SwordCombatHelper.modifyConditionalDamage(player, target, cir.getReturnValue());
        cir.setReturnValue(updated);
    }

    @Inject(method = "dropSelectedItem", at = @At("HEAD"), cancellable = true)
    private void swordnurture$preventDropBoundVoidSword(boolean entireStack, CallbackInfoReturnable<Boolean> cir) {
        ServerPlayerEntity player = (ServerPlayerEntity) (Object) this;
        if (VoidWalkManager.isVoidWalking(player) || VoidWalkManager.isBoundVoidSword(player, player.getMainHandStack())) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "openHandledScreen", at = @At("HEAD"), cancellable = true)
    private void swordnurture$blockContainerDuringVoidWalk(
            NamedScreenHandlerFactory factory,
            CallbackInfoReturnable<OptionalInt> cir
    ) {
        ServerPlayerEntity player = (ServerPlayerEntity) (Object) this;
        if (VoidWalkManager.isVoidWalking(player)) {
            cir.setReturnValue(OptionalInt.empty());
        }
    }
}
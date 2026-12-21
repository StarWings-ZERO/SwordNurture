package com.starwings.swordnurture.mixin;

import com.starwings.swordnurture.combat.SkyCleaveManager;
import com.starwings.swordnurture.combat.SpaceArtsManager;
import com.starwings.swordnurture.combat.VoidWalkManager;
import com.starwings.swordnurture.entity.SwordMountEntity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 「裂穹一剑」、空间系神通（瞬身斩/斩破虚空）及御剑飞行途中免疫摔落伤害（不改动收剑落地等逻辑）。
 */
@Mixin(PlayerEntity.class)
public class SkyCleaveFallMixin {
    @Inject(method = "handleFallDamage", at = @At("HEAD"), cancellable = true)
    private void swordnurture$negateSkyCleaveFallDamage(
            float fallDistance,
            float damageMultiplier,
            DamageSource damageSource,
            CallbackInfoReturnable<Boolean> cir
    ) {
        if ((Object) this instanceof ServerPlayerEntity serverPlayer
                && (SkyCleaveManager.hasFallImmunity(serverPlayer)
                        || SpaceArtsManager.hasFallImmunity(serverPlayer)
                        || VoidWalkManager.hasFallImmunity(serverPlayer)
                        || serverPlayer.getVehicle() instanceof SwordMountEntity)) {
            serverPlayer.fallDistance = 0.0f;
            cir.setReturnValue(false);
        }
    }
}

package com.starwings.swordnurture.mixin;

import com.starwings.swordnurture.combat.VoidWalkManager;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.MobEntity;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * 阻止任何生物在服务端将处于「虚空行走」状态的玩家设为攻击目标。
 */
@Mixin(MobEntity.class)
public abstract class VoidWalkMobTargetMixin {
    @ModifyVariable(method = "setTarget", at = @At("HEAD"), argsOnly = true)
    private @Nullable LivingEntity swordnurture$ignoreVoidWalkingTarget(@Nullable LivingEntity target) {
        MobEntity self = (MobEntity) (Object) this;
        if (!self.getWorld().isClient && target != null && VoidWalkManager.isVoidWalking(target)) {
            return null;
        }
        return target;
    }
}

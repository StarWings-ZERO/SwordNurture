package com.starwings.swordnurture.mixin;

import com.starwings.swordnurture.combat.SwordArrayManager;
import com.starwings.swordnurture.combat.VoidWalkManager;
import com.starwings.swordnurture.entity.SwordMountEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityPose;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.GameMode;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 服务端「虚空行走」物理与交互控制：
 * <ul>
 *     <li>在 {@code PlayerEntity.tick} 中 {@code super.tick()} 之前维持 {@code noClip = true}，实现类观察者无碰撞穿墙。</li>
 *     <li>虚空行走期间免疫常规伤害与窒息，并禁止攻击实体、破坏方块与丢弃护持本命剑。</li>
 * </ul>
 */
@Mixin(PlayerEntity.class)
public abstract class VoidWalkPlayerMixin {
    @Inject(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/entity/LivingEntity;tick()V"))
    private void swordnurture$maintainServerVoidNoClip(CallbackInfo ci) {
        PlayerEntity self = (PlayerEntity) (Object) this;
        if (!self.getWorld().isClient && VoidWalkManager.isVoidWalking(self)) {
            self.noClip = true;
            self.setNoGravity(true);
            self.setOnGround(false);
            self.setSwimming(false);
            if (self.getPose() != EntityPose.STANDING) {
                self.setPose(EntityPose.STANDING);
            }
        }
    }

    @Inject(method = "updatePose", at = @At("HEAD"), cancellable = true)
    private void swordnurture$lockStandingPoseDuringVoidWalkServer(CallbackInfo ci) {
        PlayerEntity self = (PlayerEntity) (Object) this;
        if (!self.getWorld().isClient && VoidWalkManager.isVoidWalking(self)) {
            self.setSwimming(false);
            self.setPose(EntityPose.STANDING);
            ci.cancel();
        }
    }

    @Inject(method = "collideWithEntity", at = @At("HEAD"), cancellable = true)
    private void swordnurture$skipEntityCollisionDuringVoidWalk(Entity entity, CallbackInfo ci) {
        PlayerEntity self = (PlayerEntity) (Object) this;
        if (!self.getWorld().isClient && VoidWalkManager.isVoidWalking(self)) {
            ci.cancel();
        }
    }

    @ModifyVariable(method = "damage", at = @At("HEAD"), argsOnly = true)
    private float swordnurture$reduceDamageInsideSwordSanctuary(float amount) {
        if ((Object) this instanceof ServerPlayerEntity sp && amount > 0.0f) {
            float mult = SwordArrayManager.getSanctuaryDamageMultiplier(sp);
            if (mult < 1.0f) {
                return amount * mult;
            }
        }
        return amount;
    }

    @Inject(method = "damage", at = @At("HEAD"), cancellable = true)
    private void swordnurture$immuneDuringVoidWalk(DamageSource source, float amount, CallbackInfoReturnable<Boolean> cir) {
        PlayerEntity self = (PlayerEntity) (Object) this;
        if (!self.getWorld().isClient && VoidWalkManager.isVoidWalking(self)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "attack", at = @At("HEAD"), cancellable = true)
    private void swordnurture$blockAttackDuringVoidWalk(Entity target, CallbackInfo ci) {
        PlayerEntity self = (PlayerEntity) (Object) this;
        if (!self.getWorld().isClient && VoidWalkManager.isVoidWalking(self)) {
            ci.cancel();
        }
    }

    @Inject(method = "shouldDismount", at = @At("HEAD"), cancellable = true)
    private void swordnurture$preventSneakDismountOnSword(CallbackInfoReturnable<Boolean> cir) {
        PlayerEntity self = (PlayerEntity) (Object) this;
        if (self.getVehicle() instanceof SwordMountEntity) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "isBlockBreakingRestricted", at = @At("HEAD"), cancellable = true)
    private void swordnurture$blockMiningDuringVoidWalk(World world, BlockPos pos, GameMode gameMode, CallbackInfoReturnable<Boolean> cir) {
        PlayerEntity self = (PlayerEntity) (Object) this;
        if (!world.isClient && VoidWalkManager.isVoidWalking(self)) {
            cir.setReturnValue(true);
        }
    }
}

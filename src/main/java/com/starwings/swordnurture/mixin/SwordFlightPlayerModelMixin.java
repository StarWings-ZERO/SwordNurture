package com.starwings.swordnurture.mixin;

import com.starwings.swordnurture.client.SkyCleaveAnimator;
import com.starwings.swordnurture.entity.SwordMountEntity;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.render.entity.model.BipedEntityModel;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.MathHelper;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 取消御剑骑乘时的原版弯腿坐姿，改以双腿微岔踏剑、右手略扬御剑、左手微背身后的侧身立剑姿态，
 * 并保持头部回正朝向玩家真实视角。
 */
@Mixin(PlayerEntityModel.class)
public abstract class SwordFlightPlayerModelMixin<T extends LivingEntity> extends BipedEntityModel<T> {
    @Shadow
    @Final
    public ModelPart leftSleeve;
    @Shadow
    @Final
    public ModelPart rightSleeve;
    @Shadow
    @Final
    public ModelPart leftPants;
    @Shadow
    @Final
    public ModelPart rightPants;
    @Shadow
    @Final
    public ModelPart jacket;

    protected SwordFlightPlayerModelMixin(ModelPart root) {
        super(root);
    }

    @Inject(method = "setAngles(Lnet/minecraft/entity/LivingEntity;FFFFF)V", at = @At("HEAD"))
    private void swordnurture$clearRidingBeforeSetAngles(
            T livingEntity,
            float limbAngle,
            float limbDistance,
            float animationProgress,
            float headYaw,
            float headPitch,
            CallbackInfo ci
    ) {
        if (livingEntity instanceof PlayerEntity && livingEntity.getVehicle() instanceof SwordMountEntity) {
            this.riding = false;
            this.sneaking = false;
        }
    }

    @Inject(method = "setAngles(Lnet/minecraft/entity/LivingEntity;FFFFF)V", at = @At("TAIL"))
    private void swordnurture$poseStandingOnSword(
            T livingEntity,
            float limbAngle,
            float limbDistance,
            float animationProgress,
            float headYaw,
            float headPitch,
            CallbackInfo ci
    ) {
        if (!(livingEntity instanceof PlayerEntity) || !(livingEntity.getVehicle() instanceof SwordMountEntity)) {
            return;
        }
        if (livingEntity instanceof AbstractClientPlayerEntity acp && SkyCleaveAnimator.isPlaying(acp)) {
            return;
        }

        // 由于 setupTransforms 将身体完全侧转 -90°，头部向左回正 -90° 以凝视飞行正前方（其余四肢/屈膝/负手动作由 SwordFlightAnimator 驱动）
        this.head.yaw -= 90.0f * MathHelper.RADIANS_PER_DEGREE;
        this.hat.copyTransform(this.head);
    }
}

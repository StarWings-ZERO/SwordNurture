package com.starwings.swordnurture.mixin;

import com.starwings.swordnurture.entity.SwordMountEntity;
import net.minecraft.client.render.entity.LivingEntityRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 玩家踩剑御空时，先在世界脚底坐标系中按飞剑同一航向施加俯仰（pitch）与左右压弯（bankRoll），
 * 再在姿态变换末尾旋转 -62° 形成侧身稳立飞剑的仙侠站姿，确保人剑同轴同步倾斜、不会脱脚。
 */
@Mixin(LivingEntityRenderer.class)
public abstract class SwordFlightLivingRendererMixin {
    @Inject(
            method = "setupTransforms(Lnet/minecraft/entity/LivingEntity;Lnet/minecraft/client/util/math/MatrixStack;FFFF)V",
            at = @At("HEAD")
    )
    private void swordnurture$syncWorldTiltWithSword(
            LivingEntity entity,
            MatrixStack matrices,
            float animationProgress,
            float bodyYaw,
            float tickDelta,
            float scale,
            CallbackInfo ci
    ) {
        if (entity instanceof PlayerEntity && entity.getVehicle() instanceof SwordMountEntity mount) {
            float mountYaw = MathHelper.lerpAngleDegrees(tickDelta, mount.prevYaw, mount.getYaw());
            float pitch = mount.getBladePitch(tickDelta);
            float bankRoll = mount.getBankRoll(tickDelta);

            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-mountYaw - 90.0f));
            matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(pitch * 0.85f));
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(bankRoll));
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(mountYaw + 90.0f));
        }
    }

    @Inject(
            method = "setupTransforms(Lnet/minecraft/entity/LivingEntity;Lnet/minecraft/client/util/math/MatrixStack;FFFF)V",
            at = @At("TAIL")
    )
    private void swordnurture$applySidewaysSwordStance(
            LivingEntity entity,
            MatrixStack matrices,
            float animationProgress,
            float bodyYaw,
            float tickDelta,
            float scale,
            CallbackInfo ci
    ) {
        if (entity instanceof PlayerEntity && entity.getVehicle() instanceof SwordMountEntity) {
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-90.0f));
        }
    }
}

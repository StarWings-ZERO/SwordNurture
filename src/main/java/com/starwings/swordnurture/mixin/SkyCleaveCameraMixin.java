package com.starwings.swordnurture.mixin;

import com.starwings.swordnurture.client.SkyCleaveClientState;
import com.starwings.swordnurture.client.SkyCleaveVfxController;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.Camera;
import net.minecraft.entity.Entity;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.BlockView;
import net.minecraft.world.RaycastContext;
import org.joml.Quaternionf;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 「裂穹一剑」相机控制：
 * <ul>
 *     <li>蓄势与挥斩期强制第三人称右越肩视角（含地形防穿墙裁剪）；</li>
 *     <li>出剑后叠加两段式镜头震动（Pitch / Yaw / Roll 滚转角），切回第一人称后仍平滑延续余震直至归零。</li>
 * </ul>
 */
@Mixin(Camera.class)
public abstract class SkyCleaveCameraMixin {
    @Shadow
    private float yaw;

    @Shadow
    private float pitch;

    @Shadow
    @Final
    private Quaternionf rotation;

    @Shadow
    protected abstract void setRotation(float yaw, float pitch);

    @Shadow
    protected abstract void setPos(double x, double y, double z);

    @Inject(method = "update", at = @At("TAIL"))
    private void swordnurture$applySkyCleaveOverShoulderAndShake(
            BlockView area,
            Entity focusedEntity,
            boolean thirdPerson,
            boolean inverseView,
            float tickDelta,
            CallbackInfo ci
    ) {
        if (area == null || focusedEntity == null) {
            return;
        }
        MinecraftClient client = MinecraftClient.getInstance();
        if (focusedEntity != client.player) {
            return;
        }

        if (thirdPerson && !inverseView && SkyCleaveClientState.isOverShoulderCameraActive()) {
            float blend = SkyCleaveClientState.getShoulderCameraBlend();
            if (blend > 0.01f) {
                Vec3d eyePos = new Vec3d(
                        MathHelper.lerp(tickDelta, focusedEntity.prevX, focusedEntity.getX()),
                        MathHelper.lerp(tickDelta, focusedEntity.prevY, focusedEntity.getY()) + focusedEntity.getStandingEyeHeight(),
                        MathHelper.lerp(tickDelta, focusedEntity.prevZ, focusedEntity.getZ())
                );

                Vec3d forward = Vec3d.fromPolar(this.pitch, this.yaw);
                Vec3d right = forward.crossProduct(new Vec3d(0.0, 1.0, 0.0));
                if (right.lengthSquared() < 1.0e-4) {
                    right = Vec3d.fromPolar(0.0f, this.yaw + 90.0f);
                } else {
                    right = right.normalize();
                }
                Vec3d up = right.crossProduct(forward).normalize();

                // 右边越肩视角：后退 2.55 格、向右肩偏移 0.95 格、微抬 0.26 格
                double backDist = MathHelper.lerp(blend, 1.85, 2.55);
                double rightOffset = 0.95 * blend;
                double upOffset = 0.26 * blend;
                Vec3d desiredPos = eyePos
                        .subtract(forward.multiply(backDist))
                        .add(right.multiply(rightOffset))
                        .add(up.multiply(upOffset));

                HitResult hit = area.raycast(new RaycastContext(
                        eyePos,
                        desiredPos,
                        RaycastContext.ShapeType.VISUAL,
                        RaycastContext.FluidHandling.NONE,
                        focusedEntity
                ));
                if (hit.getType() != HitResult.Type.MISS) {
                    double hitDist = eyePos.distanceTo(hit.getPos());
                    double fullDist = eyePos.distanceTo(desiredPos);
                    double safeT = fullDist > 1.0e-4
                            ? MathHelper.clamp((hitDist - 0.18) / fullDist, 0.10, 1.0)
                            : 1.0;
                    desiredPos = eyePos.lerp(desiredPos, safeT);
                }

                this.setPos(desiredPos.x, desiredPos.y, desiredPos.z);
            }
        }

        // 两段式震动与 Roll 滚转（在一/三人称下均生效，确保切回原视角后余震仍平滑延续）
        if (!inverseView) {
            float[] shake = SkyCleaveVfxController.sampleCameraShake(focusedEntity);
            if (shake != null) {
                this.setRotation(this.yaw + shake[0], MathHelper.clamp(this.pitch + shake[1], -89.9f, 89.9f));
                if (Math.abs(shake[2]) > 0.001f) {
                    this.rotation.rotateZ(shake[2] * MathHelper.RADIANS_PER_DEGREE);
                }
            }
        }
    }
}

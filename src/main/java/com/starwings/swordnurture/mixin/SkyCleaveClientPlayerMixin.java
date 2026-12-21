package com.starwings.swordnurture.mixin;

import com.starwings.swordnurture.client.SkyCleaveClientState;
import com.starwings.swordnurture.client.SpaceArtsClientRenderer;
import com.starwings.swordnurture.client.VoidWalkClientState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.EntityPose;
import net.minecraft.entity.MovementType;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 客户端「裂穹一剑」凌空拔升微调、「瞬身斩」轨迹跟进及「斩破虚空」御剑同款三维穿行控制。
 */
@Mixin(PlayerEntity.class)
public class SkyCleaveClientPlayerMixin {
    @Inject(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/entity/LivingEntity;tick()V"))
    private void swordnurture$maintainClientVoidNoClip(CallbackInfo ci) {
        PlayerEntity self = (PlayerEntity) (Object) this;
        if (self.getWorld().isClient && VoidWalkClientState.isVoidWalking(self.getId())) {
            self.noClip = true;
            self.setNoGravity(true);
            self.setOnGround(false);
            self.setSwimming(false);
            if (self.getPose() != EntityPose.STANDING) {
                self.setPose(EntityPose.STANDING);
            }
            // 平滑归零四肢摆动与步态晃动，避免虚空飘行时动作抽搐
            self.limbAnimator.updateLimbs(0.0f, 0.45f);
            self.prevStrideDistance = 0.0f;
            self.strideDistance = 0.0f;
        }
    }

    @Inject(method = "updatePose", at = @At("HEAD"), cancellable = true)
    private void swordnurture$lockStandingPoseDuringVoidWalkClient(CallbackInfo ci) {
        PlayerEntity self = (PlayerEntity) (Object) this;
        if (self.getWorld().isClient && VoidWalkClientState.isVoidWalking(self.getId())) {
            self.setSwimming(false);
            self.setPose(EntityPose.STANDING);
            ci.cancel();
        }
    }

    @Inject(method = "travel", at = @At("HEAD"), cancellable = true)
    private void swordnurture$skyCleaveHoverTravel(Vec3d movementInput, CallbackInfo ci) {
        if (!((Object) this instanceof ClientPlayerEntity clientPlayer) || !clientPlayer.getWorld().isClient) {
            return;
        }
        if (VoidWalkClientState.isLocalVoidWalking()) {
            MinecraftClient mc = MinecraftClient.getInstance();
            float fwd = clientPlayer.input.movementForward;
            float side = clientPlayer.input.movementSideways;
            boolean jumping = clientPlayer.input.jumping;
            boolean sneaking = clientPlayer.input.sneaking;
            boolean sprinting = mc.options.sprintKey.isPressed();

            // 与御剑完全一致的操作方式（W/S 沿视角 3D 方向前进/后退，A/D 横移，空格上升，Shift 下降，疾跑键微幅加速），移速显著低于御剑
            double speed = sprinting ? 0.36 : 0.25;
            Vec3d look = clientPlayer.getRotationVec(1.0f);
            Vec3d horizLook = new Vec3d(look.x, 0.0, look.z);
            if (horizLook.lengthSquared() < 1.0e-4) {
                float yawRad = clientPlayer.getYaw() * MathHelper.RADIANS_PER_DEGREE;
                horizLook = new Vec3d(-MathHelper.sin(yawRad), 0.0, MathHelper.cos(yawRad));
            } else {
                horizLook = horizLook.normalize();
            }
            Vec3d horizRight = new Vec3d(-horizLook.z, 0.0, horizLook.x);

            boolean hasInput = Math.abs(fwd) > 0.05f || Math.abs(side) > 0.05f || jumping || sneaking;
            Vec3d targetVel = Vec3d.ZERO;
            if (Math.abs(fwd) > 0.05f) {
                targetVel = targetVel.add(look.multiply(fwd * speed));
            }
            if (Math.abs(side) > 0.05f) {
                targetVel = targetVel.add(horizRight.multiply(-side * speed * 0.68));
            }
            if (jumping) {
                targetVel = targetVel.add(0.0, speed * 0.55, 0.0);
            }
            if (sneaking) {
                targetVel = targetVel.add(0.0, -speed * 0.55, 0.0);
            }

            Vec3d vel = clientPlayer.getVelocity();
            if (hasInput) {
                vel = vel.lerp(targetVel, sprinting ? 0.16 : 0.12);
            } else {
                vel = new Vec3d(vel.x * 0.86, vel.y * 0.84, vel.z * 0.86);
                if (vel.lengthSquared() < 1.0e-5) {
                    vel = Vec3d.ZERO;
                }
            }

            clientPlayer.noClip = true;
            clientPlayer.setNoGravity(true);
            clientPlayer.setOnGround(false);
            clientPlayer.setVelocity(vel);
            clientPlayer.move(MovementType.SELF, vel);
            clientPlayer.fallDistance = 0.0f;
            ci.cancel();
            return;
        }
        if (SpaceArtsClientRenderer.handleLocalDashTravel(clientPlayer)) {
            ci.cancel();
            return;
        }
        if (!SkyCleaveClientState.isCharging(clientPlayer.getId())) {
            return;
        }

        float elapsedTicks = SkyCleaveClientState.getElapsedTicks(clientPlayer.getId());
        int ascendTicks = SkyCleaveClientState.getAscendTicks(clientPlayer.getId());

        double vy;
        if (elapsedTicks < ascendTicks) {
            float u = MathHelper.clamp(elapsedTicks / ascendTicks, 0.0f, 1.0f);
            vy = (1.0 - u) * 1.42;
        } else {
            vy = MathHelper.sin(elapsedTicks * 0.22f) * 0.004;
            if (clientPlayer.input.jumping) {
                vy += 0.032;
            }
            if (clientPlayer.input.sneaking) {
                vy -= 0.032;
            }
        }

        // 超缓慢水平微调位移（约 0.045 格/tick）
        double side = movementInput.x;
        double fwd = movementInput.z;
        double len = Math.hypot(side, fwd);
        double vx = 0.0;
        double vz = 0.0;
        if (len > 1.0e-4) {
            double scale = Math.min(1.0, len) * 0.045 / len;
            double nx = side * scale;
            double nz = fwd * scale;
            float yawRad = clientPlayer.getYaw() * MathHelper.RADIANS_PER_DEGREE;
            double sinY = MathHelper.sin(yawRad);
            double cosY = MathHelper.cos(yawRad);
            vx = nx * cosY - nz * sinY;
            vz = nz * cosY + nx * sinY;
        }

        Vec3d desired = new Vec3d(vx, vy, vz);
        clientPlayer.setVelocity(desired);
        clientPlayer.move(MovementType.SELF, desired);
        clientPlayer.fallDistance = 0.0f;
        ci.cancel();
    }
}

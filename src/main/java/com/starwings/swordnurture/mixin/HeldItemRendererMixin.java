package com.starwings.swordnurture.mixin;

import com.starwings.swordnurture.client.BloodArtsClientRenderer;
import com.starwings.swordnurture.client.ElementWipeClientState;
import com.starwings.swordnurture.client.SkyCleaveClientState;
import com.starwings.swordnurture.client.VoidWalkClientState;
import com.starwings.swordnurture.client.render.ElementVisualHelper;
import com.starwings.swordnurture.component.SwordArt;
import com.starwings.swordnurture.component.SwordNurtureData;
import com.starwings.swordnurture.registry.ModComponents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.EntityRenderDispatcher;
import net.minecraft.client.render.entity.PlayerEntityRenderer;
import net.minecraft.client.render.item.HeldItemRenderer;
import net.minecraft.client.render.model.json.ModelTransformationMode;
import net.minecraft.client.util.SkinTextures;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.LivingEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Arm;
import net.minecraft.util.Hand;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 第一人称与手持剑五灵特效控制：
 * <ul>
 *     <li>抑制属性模式持续耗灵引起的“举剑重置/收剑重抬”动画抖动。</li>
 *     <li>在「左手抚过剑刃」开启仪式期间渲染第一人称真实右手持剑、左手贴刃沿剑身平滑抚过（支持剑巡当空抚刃）。</li>
 *     <li>在 {@code renderItem} 后为已激活属性模式的佩剑叠加贴合剑身轮廓的五灵流光。</li>
 * </ul>
 */
@Mixin(HeldItemRenderer.class)
public abstract class HeldItemRendererMixin {
    @Shadow
    @Final
    private MinecraftClient client;

    @Shadow
    @Final
    private EntityRenderDispatcher entityRenderDispatcher;

    @Shadow
    private ItemStack mainHand;

    @Shadow
    public abstract void renderItem(
            LivingEntity entity,
            ItemStack stack,
            ModelTransformationMode renderMode,
            boolean leftHanded,
            MatrixStack matrices,
            VertexConsumerProvider vertexConsumers,
            int light
    );

    @Inject(method = "updateHeldItems", at = @At("HEAD"))
    private void swordnurture$preventEquipResetDuringEnergyDrain(CallbackInfo ci) {
        ClientPlayerEntity player = this.client.player;
        if (player == null) {
            return;
        }
        ItemStack current = player.getMainHandStack();
        if (this.mainHand.isEmpty() || current.isEmpty() || this.mainHand.getItem() != current.getItem()) {
            return;
        }
        SwordNurtureData prevData = this.mainHand.get(ModComponents.SWORD_DATA);
        SwordNurtureData currData = current.get(ModComponents.SWORD_DATA);
        if (prevData != null && currData != null && prevData.swordId().equals(currData.swordId())) {
            this.mainHand = current;
        }
    }

    @Inject(method = "renderFirstPersonItem", at = @At("HEAD"), cancellable = true)
    private void swordnurture$renderWipeBladeFirstPerson(
            AbstractClientPlayerEntity player,
            float tickDelta,
            float pitch,
            Hand hand,
            float swingProgress,
            ItemStack item,
            float equipProgress,
            MatrixStack matrices,
            VertexConsumerProvider vertexConsumers,
            int light,
            CallbackInfo ci
    ) {
        if (VoidWalkClientState.isLocalVoidWalking()) {
            ci.cancel();
            return;
        }
        if (this.client.currentScreen instanceof com.starwings.swordnurture.client.screen.SwordManualScreen) {
            if (hand == Hand.OFF_HAND) {
                ci.cancel();
                return;
            }
            float t = (player.age + tickDelta) * 0.08f;
            float breathY = MathHelper.sin(t) * 0.012f;

            // 左手实臂托住《养剑录》左下书页
            matrices.push();
            matrices.translate(-0.46f, -0.30f + breathY, -0.58f);
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(26.0f));
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(24.0f));
            matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(-14.0f));
            renderDirectArm(matrices, vertexConsumers, light, player, Arm.LEFT);
            matrices.pop();

            // 右手实臂托住《养剑录》右下书页
            matrices.push();
            matrices.translate(0.46f, -0.30f + breathY, -0.58f);
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-26.0f));
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(24.0f));
            matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(14.0f));
            renderDirectArm(matrices, vertexConsumers, light, player, Arm.RIGHT);
            matrices.pop();

            ci.cancel();
            return;
        }
        if (SkyCleaveClientState.isCharging(player.getId())) {
            if (hand == Hand.OFF_HAND) {
                ci.cancel();
                return;
            }
            if (hand == Hand.MAIN_HAND && !item.isEmpty()) {
                boolean rightMain = player.getMainArm() == Arm.RIGHT;
                float sideSign = rightMain ? 1.0f : -1.0f;
                float vertBlend = SkyCleaveClientState.getVisualRollDeg(player.getId()) / 90.0f;
                float chargeRatio = SkyCleaveClientState.getChargeRatio(player.getId());
                float elapsed = SkyCleaveClientState.getElapsedTicks(player.getId());
                float tremor = MathHelper.sin(elapsed * 2.2f) * 0.006f * chargeRatio;

                // 1. 双手持剑剑身（以刃锋朝向正前方/斩击平面的立体立刃姿态，横劈更水平侧引）
                matrices.push();
                float sx = MathHelper.lerp(vertBlend, 0.36f * sideSign, 0.0f) + tremor;
                float sy = MathHelper.lerp(vertBlend, -0.14f, 0.14f) + tremor * 0.5f;
                float sz = MathHelper.lerp(vertBlend, -0.58f, -0.62f);
                matrices.translate(sx, sy, sz);
                matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(MathHelper.lerp(vertBlend, -74.0f * sideSign, 0.0f)));
                matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-90.0f * sideSign));
                matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(rightMain ? -24.0f : -66.0f));
                matrices.scale(0.85f, 0.85f, 0.85f);
                this.renderItem(
                        player,
                        item,
                        ModelTransformationMode.FIXED,
                        false,
                        matrices,
                        vertexConsumers,
                        light
                );
                matrices.pop();

                // 2. 主手实臂握持上段剑柄
                matrices.push();
                matrices.translate(
                        MathHelper.lerp(vertBlend, 0.25f, 0.05f) * sideSign + tremor * 0.5f,
                        MathHelper.lerp(vertBlend, -0.16f, -0.14f),
                        MathHelper.lerp(vertBlend, -0.58f, -0.60f)
                );
                matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(MathHelper.lerp(vertBlend, 22.0f, 28.0f) * sideSign));
                matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(MathHelper.lerp(vertBlend, 12.0f, 14.0f)));
                renderDirectArm(matrices, vertexConsumers, light, player, player.getMainArm());
                matrices.pop();

                // 3. 副手实臂共握剑柄下段（双手持剑）
                matrices.push();
                matrices.translate(
                        MathHelper.lerp(vertBlend, 0.14f, -0.05f) * sideSign + tremor * 0.5f,
                        MathHelper.lerp(vertBlend, -0.19f, -0.21f),
                        MathHelper.lerp(vertBlend, -0.56f, -0.58f)
                );
                matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(MathHelper.lerp(vertBlend, -36.0f, -28.0f) * sideSign));
                matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(MathHelper.lerp(vertBlend, 14.0f, 14.0f)));
                renderDirectArm(matrices, vertexConsumers, light, player, player.getMainArm().getOpposite());
                matrices.pop();

                ci.cancel();
            }
            return;
        }

        float t = ElementWipeClientState.getProgress(player.getId());
        if (t < 0.0f) {
            return;
        }

        boolean patrolMode = ElementWipeClientState.isPatrolMode(player.getId());
        float enter = MathHelper.clamp(t / 0.18f, 0.0f, 1.0f);
        float exit = t > 0.84f ? MathHelper.clamp((1.0f - t) / 0.16f, 0.0f, 1.0f) : 1.0f;
        float weight = enter * exit;
        float poseEase = weight * weight * (3.0f - 2.0f * weight);
        float wipeT = MathHelper.clamp((t - 0.14f) / 0.70f, 0.0f, 1.0f);
        float wipeEase = wipeT * wipeT * (3.0f - 2.0f * wipeT);

        // 剑巡模式：飞剑在身前正中水平略斜悬停，第一人称渲染左手直接贴住剑刃自右向左抚过
        if (patrolMode) {
            if (hand == Hand.OFF_HAND) {
                float yEnter = MathHelper.lerp(poseEase, -0.30f, 0.0f);
                float palmX = MathHelper.lerp(wipeEase, 0.36f, -0.22f);
                float palmY = MathHelper.lerp(wipeEase, -0.20f, -0.11f) + yEnter;
                float palmZ = -0.68f;

                matrices.push();
                matrices.translate(palmX, palmY, palmZ);
                matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(MathHelper.lerp(wipeEase, -36.0f, -14.0f)));
                matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(18.0f));
                renderDirectArm(matrices, vertexConsumers, light, player, Arm.LEFT);
                matrices.pop();
                ci.cancel();
            }
            return;
        }

        // 手持模式：隐藏副手原占位，在主手通道同时渲染右手握剑与左手贴刃抚过
        if (hand == Hand.OFF_HAND) {
            ci.cancel();
            return;
        }

        if (hand == Hand.MAIN_HAND && !item.isEmpty()) {
            boolean rightMain = player.getMainArm() == Arm.RIGHT;
            float sideSign = rightMain ? 1.0f : -1.0f;
            float enterDrop = MathHelper.lerp(poseEase, -0.26f, 0.0f);

            // 1. 以 FIXED 模式渲染剑身横陈于胸前视野正中（拉远至 Z=-0.80f 留出左手抚刃空间，避免穿模）
            matrices.push();
            matrices.translate(0.08f * sideSign, -0.14f + enterDrop, -0.80f);
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(12.0f * sideSign));
            matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(35.0f * sideSign));
            matrices.scale(0.88f, 0.88f, 0.88f);
            this.renderItem(
                    player,
                    item,
                    ModelTransformationMode.FIXED,
                    false,
                    matrices,
                    vertexConsumers,
                    light
            );
            matrices.pop();

            // 2. 右手实臂从右下伸入紧握剑柄
            matrices.push();
            matrices.translate(0.36f * sideSign, -0.21f + enterDrop, -0.75f);
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(34.0f * sideSign));
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(18.0f));
            renderDirectArm(matrices, vertexConsumers, light, player, player.getMainArm());
            matrices.pop();

            // 3. 左手实臂严格保持在剑面相机一侧（Z=-0.64f > -0.80f），贴着剑刃前方/下缘自右向左滑过不穿模
            matrices.push();
            float palmX = MathHelper.lerp(wipeEase, 0.25f * sideSign, -0.22f * sideSign);
            float palmY = MathHelper.lerp(wipeEase, -0.21f, -0.12f) + enterDrop;
            float palmZ = -0.64f;
            matrices.translate(palmX, palmY, palmZ);
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(MathHelper.lerp(wipeEase, -16.0f * sideSign, -6.0f * sideSign)));
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(18.0f));
            renderDirectArm(matrices, vertexConsumers, light, player, player.getMainArm().getOpposite());
            matrices.pop();

            ci.cancel();
        }
    }

    /**
     * 以手掌末端作为局部原点直接绘制玩家手臂（避开原版 renderArm 的偏斜角，便于精准对齐剑身）。
     */
    @Unique
    private void renderDirectArm(
            MatrixStack matrices,
            VertexConsumerProvider vertexConsumers,
            int light,
            AbstractClientPlayerEntity player,
            Arm arm
    ) {
        if (!(this.entityRenderDispatcher.getRenderer(player) instanceof PlayerEntityRenderer playerRenderer)) {
            return;
        }
        boolean slim = player.getSkinTextures().model() == SkinTextures.Model.SLIM;
        float centerX = slim ? 0.34375f : 0.375f;
        float offsetX = (arm == Arm.LEFT) ? -centerX : centerX;

        matrices.push();
        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-90.0f));
        matrices.translate(offsetX, -0.72f, 0.0f);

        ElementWipeClientState.renderingFirstPersonArm = true;
        try {
            if (arm == Arm.RIGHT) {
                playerRenderer.renderRightArm(matrices, vertexConsumers, light, player);
            } else {
                playerRenderer.renderLeftArm(matrices, vertexConsumers, light, player);
            }
        } finally {
            ElementWipeClientState.renderingFirstPersonArm = false;
        }
        matrices.pop();
    }

    @Inject(method = "renderItem", at = @At("TAIL"))
    private void swordnurture$renderElementAuraOnHeldItem(
            LivingEntity entity,
            ItemStack stack,
            ModelTransformationMode renderMode,
            boolean leftHanded,
            MatrixStack matrices,
            VertexConsumerProvider vertexConsumers,
            int light,
            CallbackInfo ci
    ) {
        if (entity == null || stack.isEmpty()) {
            return;
        }
        float wipeReveal = -1.0f;
        if (ElementWipeClientState.isWiping(entity.getId()) && !ElementWipeClientState.isPatrolMode(entity.getId())) {
            ModelTransformationMode mainThirdPerson = entity.getMainArm() == Arm.RIGHT
                    ? ModelTransformationMode.THIRD_PERSON_RIGHT_HAND
                    : ModelTransformationMode.THIRD_PERSON_LEFT_HAND;
            if (renderMode == ModelTransformationMode.FIXED || renderMode == mainThirdPerson) {
                SwordNurtureData data = stack.get(ModComponents.SWORD_DATA);
                SwordArt elem = SwordArt.getSwordElement(data);
                if (elem != null && elem.getId().equals(ElementWipeClientState.getElementId(entity.getId()))) {
                    wipeReveal = ElementWipeClientState.getWipeReveal(entity.getId());
                }
            }
        }
        ElementVisualHelper.renderSwordElementAura(
                stack,
                renderMode,
                leftHanded,
                matrices,
                vertexConsumers,
                entity.getWorld(),
                entity.getId() + renderMode.ordinal(),
                wipeReveal
        );
        BloodArtsClientRenderer.renderHeldBladeInkSmoke(
                entity,
                stack,
                renderMode,
                leftHanded,
                matrices,
                vertexConsumers
        );
    }
}

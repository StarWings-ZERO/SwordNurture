package com.starwings.swordnurture.client.render;

import com.starwings.swordnurture.client.ElementWipeClientState;
import com.starwings.swordnurture.entity.AutoAttackSwordEntity;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.render.item.ItemRenderer;
import net.minecraft.client.render.model.json.ModelTransformationMode;
import net.minecraft.client.texture.SpriteAtlasTexture;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.List;

/**
 * 「剑巡」常驻巡护灵剑渲染器：
 * <ul>
 *     <li>使用 {@link ModelTransformationMode#FIXED} 渲染真实佩剑实体模型，保证深度排序与剑身质感完全清晰。</li>
 *     <li>待机态（{@code HOVER}）剑尖朝下灵动悬停于视野右前方，带视角转向与移动惯性延迟。</li>
 *     <li>出招态（{@code STRIKE}）支持穿刺、下坠与剑柄枢轴挥砍（横斩/上挑），并伴随剑尖/剑尾白色剑气拖尾。</li>
 * </ul>
 */
public class AutoAttackSwordEntityRenderer extends EntityRenderer<AutoAttackSwordEntity> {
    private static final Identifier WHITE_TEX = Identifier.ofVanilla("textures/misc/white.png");
    private static final int FULLBRIGHT = 0x00F000F0;

    private final ItemRenderer itemRenderer;

    public AutoAttackSwordEntityRenderer(EntityRendererFactory.Context context) {
        super(context);
        this.itemRenderer = context.getItemRenderer();
    }

    @Override
    public void render(
            AutoAttackSwordEntity entity,
            float yaw,
            float tickDelta,
            MatrixStack matrices,
            VertexConsumerProvider vertexConsumers,
            int light
    ) {
        ItemStack stack = entity.getSwordStack();
        if (stack.isEmpty()) {
            return;
        }

        double lerpedX = MathHelper.lerp(tickDelta, entity.prevX, entity.getX());
        double lerpedY = MathHelper.lerp(tickDelta, entity.prevY, entity.getY());
        double lerpedZ = MathHelper.lerp(tickDelta, entity.prevZ, entity.getZ());
        Vec3d lerpedPos = new Vec3d(lerpedX, lerpedY, lerpedZ);

        int state = entity.getPatrolState();
        boolean hasSpirit = entity.hasSpirit();
        float time = entity.age + tickDelta;

        matrices.push();

        float yawDeg;
        float pitchDeg;
        float rollDeg = 0.0f;
        boolean swingPivot = false;

        if (state == AutoAttackSwordEntity.STATE_RITUAL_WIPE) {
            if (entity.hasClientHoverLag()) {
                Vec3d hoverPos = entity.getLerpedHoverPos(tickDelta);
                matrices.translate(hoverPos.x - lerpedX, hoverPos.y - lerpedY, hoverPos.z - lerpedZ);
                yawDeg = entity.getLerpedHoverYaw(tickDelta);
            } else {
                yawDeg = 0.0f;
            }
            // 纯正横陈于胸前正前方（右柄左尖、微向上扬），方便左手紧贴直线抚过
            pitchDeg = 9.0f;
            rollDeg = 0.0f;
        } else if (state == AutoAttackSwordEntity.STATE_HOVER) {
            float turnTilt = 0.0f;
            if (entity.hasClientHoverLag()) {
                Vec3d hoverPos = entity.getLerpedHoverPos(tickDelta);
                matrices.translate(hoverPos.x - lerpedX, hoverPos.y - lerpedY, hoverPos.z - lerpedZ);
                yawDeg = 90.0f + entity.getLerpedHoverYaw(tickDelta) - 24.0f + MathHelper.sin(time * 0.06f) * 12.0f;
                turnTilt = entity.getLerpedHoverTurnTilt(tickDelta);
            } else {
                yawDeg = 90.0f - 24.0f + MathHelper.sin(time * 0.06f) * 12.0f;
            }
            pitchDeg = -84.0f + MathHelper.sin(time * 0.095f) * 5.5f + Math.abs(turnTilt) * 0.25f;
            rollDeg = MathHelper.sin(time * 0.048f) * 22.0f + turnTilt;
        } else if (entity.isSwingMode()) {
            swingPivot = true;
            renderWhiteTrail(entity, lerpedPos, tickDelta, 0.95f, true, matrices, vertexConsumers);
            yawDeg = entity.getLerpedSwingYaw(tickDelta);
            pitchDeg = entity.getLerpedSwingPitch(tickDelta);
            rollDeg = entity.getBladeRoll();
        } else {
            renderWhiteTrail(entity, lerpedPos, tickDelta, 0.95f, false, matrices, vertexConsumers);

            Vec3d vel = entity.getVelocity();
            if (vel.lengthSquared() < 1.0e-5) {
                vel = new Vec3d(1.0, 0.0, 0.0);
            }
            double horiz = Math.sqrt(vel.x * vel.x + vel.z * vel.z);
            yawDeg = (float) (Math.atan2(vel.z, vel.x) * MathHelper.DEGREES_PER_RADIAN);
            pitchDeg = (float) (Math.atan2(vel.y, horiz) * MathHelper.DEGREES_PER_RADIAN);
            rollDeg = entity.getBladeRoll();
        }

        matrices.translate(0.0, 0.12, 0.0);
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-yawDeg));
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(pitchDeg));
        if (Math.abs(rollDeg) > 0.01f) {
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(rollDeg));
        }
        // ModelTransformationMode.FIXED 默认剑尖朝 (-X, +Y)，旋转 -135° 使剑尖精准沿 +X
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(-135.0f));
        if (swingPivot) {
            matrices.scale(AutoAttackSwordEntity.SWING_SCALE, AutoAttackSwordEntity.SWING_SCALE, AutoAttackSwordEntity.SWING_SCALE);
            matrices.translate(0.32f, 0.0f, 0.0f);
        } else {
            matrices.scale(1.06f, 1.06f, 1.06f);
        }

        int renderLight = (hasSpirit || ElementVisualHelper.getActiveElementRgb(stack) != null) ? FULLBRIGHT : light;
        this.itemRenderer.renderItem(
                stack,
                ModelTransformationMode.FIXED,
                renderLight,
                OverlayTexture.DEFAULT_UV,
                matrices,
                vertexConsumers,
                entity.getWorld(),
                entity.getId()
        );
        float wipeReveal = -1.0f;
        int ownerId = entity.getOwnerEntityId();
        if (ownerId >= 0
                && (state == AutoAttackSwordEntity.STATE_RITUAL_WIPE || ElementWipeClientState.isWiping(ownerId))
                && ElementWipeClientState.isPatrolMode(ownerId)) {
            wipeReveal = ElementWipeClientState.getWipeReveal(ownerId);
        }
        ElementVisualHelper.renderSwordElementAura(
                stack,
                ModelTransformationMode.FIXED,
                false,
                matrices,
                vertexConsumers,
                entity.getWorld(),
                entity.getId(),
                wipeReveal
        );

        matrices.pop();
        super.render(entity, yaw, tickDelta, matrices, vertexConsumers, light);
    }

    private void renderWhiteTrail(
            AutoAttackSwordEntity entity,
            Vec3d lerpedPos,
            float tickDelta,
            float alphaScale,
            boolean swingTipTrail,
            MatrixStack matrices,
            VertexConsumerProvider vertexConsumers
    ) {
        List<Vec3d> recorded = entity.getClientTrailPoints();
        List<Vec3d> points = new ArrayList<>(recorded.size() + 1);
        points.addAll(recorded);

        Vec3d headWorld = swingTipTrail
                ? entity.getLerpedBladeTip(lerpedPos, tickDelta)
                : lerpedPos.add(0.0, 0.12, 0.0);
        if (points.isEmpty() || points.get(points.size() - 1).squaredDistanceTo(headWorld) > 1.0e-4) {
            points.add(headWorld);
        }
        if (points.size() < 2) {
            return;
        }

        VertexConsumer vc = vertexConsumers.getBuffer(RenderLayer.getEntityTranslucent(WHITE_TEX, false));
        MatrixStack.Entry entry = matrices.peek();

        float[] elemRgb = ElementVisualHelper.getActiveElementRgb(entity.getSwordStack());
        int trailR0 = elemRgb != null ? MathHelper.clamp((int) (elemRgb[0] * 255.0f), 0, 255) : 225;
        int trailG0 = elemRgb != null ? MathHelper.clamp((int) (elemRgb[1] * 255.0f), 0, 255) : 250;
        int trailB0 = elemRgb != null ? MathHelper.clamp((int) (elemRgb[2] * 255.0f), 0, 255) : 255;
        int trailR1 = elemRgb != null ? MathHelper.clamp((int) (MathHelper.lerp(0.35f, elemRgb[0], 1.0f) * 255.0f), 0, 255) : 255;
        int trailG1 = elemRgb != null ? MathHelper.clamp((int) (MathHelper.lerp(0.35f, elemRgb[1], 1.0f) * 255.0f), 0, 255) : 255;
        int trailB1 = elemRgb != null ? MathHelper.clamp((int) (MathHelper.lerp(0.35f, elemRgb[2], 1.0f) * 255.0f), 0, 255) : 255;

        float maxHalfWidth = swingTipTrail ? 0.026f : 0.018f;
        int count = points.size();
        for (int i = 0; i < count - 1; i++) {
            Vec3d p0 = points.get(i).subtract(lerpedPos);
            Vec3d p1 = points.get(i + 1).subtract(lerpedPos);
            Vec3d seg = p1.subtract(p0);
            if (seg.lengthSquared() < 1.0e-6) {
                continue;
            }
            Vec3d dir = seg.normalize();

            float t0 = (float) i / (count - 1);
            float t1 = (float) (i + 1) / (count - 1);
            float w0 = maxHalfWidth * t0;
            float w1 = maxHalfWidth * t1;
            int a0 = MathHelper.clamp((int) (200 * alphaScale * t0 * t0), 0, 255);
            int a1 = MathHelper.clamp((int) (235 * alphaScale * t1 * t1), 0, 255);

            Vec3d ref = Math.abs(dir.y) < 0.9 ? new Vec3d(0.0, 1.0, 0.0) : new Vec3d(1.0, 0.0, 0.0);
            Vec3d right = dir.crossProduct(ref).normalize();
            Vec3d up = right.crossProduct(dir).normalize();

            emitDoubleSidedRibbon(vc, entry, p0, p1, right, w0, w1, trailR0, trailG0, trailB0, a0, trailR1, trailG1, trailB1, a1);
            emitDoubleSidedRibbon(vc, entry, p0, p1, up, w0, w1, trailR0, trailG0, trailB0, a0, trailR1, trailG1, trailB1, a1);
        }
    }

    private void emitDoubleSidedRibbon(
            VertexConsumer vc,
            MatrixStack.Entry entry,
            Vec3d p0,
            Vec3d p1,
            Vec3d axis,
            float w0,
            float w1,
            int r0,
            int g0,
            int b0,
            int a0,
            int r1,
            int g1,
            int b1,
            int a1
    ) {
        float x0a = (float) (p0.x - axis.x * w0), y0a = (float) (p0.y - axis.y * w0), z0a = (float) (p0.z - axis.z * w0);
        float x0b = (float) (p0.x + axis.x * w0), y0b = (float) (p0.y + axis.y * w0), z0b = (float) (p0.z + axis.z * w0);
        float x1b = (float) (p1.x + axis.x * w1), y1b = (float) (p1.y + axis.y * w1), z1b = (float) (p1.z + axis.z * w1);
        float x1a = (float) (p1.x - axis.x * w1), y1a = (float) (p1.y - axis.y * w1), z1a = (float) (p1.z - axis.z * w1);

        vc.vertex(entry, x0a, y0a, z0a).color(r0, g0, b0, a0).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
        vc.vertex(entry, x0b, y0b, z0b).color(r0, g0, b0, a0).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
        vc.vertex(entry, x1b, y1b, z1b).color(r1, g1, b1, a1).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
        vc.vertex(entry, x1a, y1a, z1a).color(r1, g1, b1, a1).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);

        vc.vertex(entry, x1a, y1a, z1a).color(r1, g1, b1, a1).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, -1f, 0f);
        vc.vertex(entry, x1b, y1b, z1b).color(r1, g1, b1, a1).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, -1f, 0f);
        vc.vertex(entry, x0b, y0b, z0b).color(r0, g0, b0, a0).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, -1f, 0f);
        vc.vertex(entry, x0a, y0a, z0a).color(r0, g0, b0, a0).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, -1f, 0f);
    }

    @Override
    public Identifier getTexture(AutoAttackSwordEntity entity) {
        return SpriteAtlasTexture.BLOCK_ATLAS_TEXTURE;
    }
}

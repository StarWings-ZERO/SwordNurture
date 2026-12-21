package com.starwings.swordnurture.client.render;

import com.starwings.swordnurture.component.SwordArt;
import com.starwings.swordnurture.entity.SwordArrayEntity;
import net.minecraft.client.render.LightmapTextureManager;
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

/**
 * 「插剑成阵」3D 阵眼实剑与剑气界域渲染器：
 * <ul>
 *     <li>阵眼实剑：剑尖垂直向下直插大地，保留五灵属性流光与铭刻剑纹。</li>
 *     <li>贴地阵纹：严格分层单面朝上绘制（避开 Z-fighting），双层反向旋转剑气环 + 八方剑锋刻度 + 几何连接纹。</li>
 *     <li>界域光幕：边界通透渐隐柱状光幕与旋转升腾剑气弧，色彩自动与五灵属性共鸣。</li>
 * </ul>
 */
public class SwordArrayEntityRenderer extends EntityRenderer<SwordArrayEntity> {
    private static final Identifier WHITE_TEX = Identifier.ofVanilla("textures/misc/white.png");
    private static final int FULLBRIGHT = LightmapTextureManager.MAX_LIGHT_COORDINATE;

    private final ItemRenderer itemRenderer;

    public SwordArrayEntityRenderer(EntityRendererFactory.Context context) {
        super(context);
        this.itemRenderer = context.getItemRenderer();
    }

    @Override
    public void render(
            SwordArrayEntity entity,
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

        float time = entity.age + tickDelta;
        float expand = entity.getExpandProgress(tickDelta);
        float plant = entity.getPlantProgress(tickDelta);
        float radius = entity.getArrayRadius() * expand;

        // 1. 渲染直插大地的阵眼本命剑（含五灵流光与剑纹）
        float plantY = MathHelper.lerp(plant, 1.35f, 0.56f);
        float tremor = (1.0f - plant) * 0.02f + MathHelper.sin(time * 0.45f) * 0.004f;

        matrices.push();
        matrices.translate(0.0, plantY, 0.0);
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-entity.getFacingYaw()));
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(135.0f + tremor * 120.0f));
        matrices.scale(1.35f, 1.35f, 1.35f);

        this.itemRenderer.renderItem(
                stack,
                ModelTransformationMode.FIXED,
                FULLBRIGHT,
                OverlayTexture.DEFAULT_UV,
                matrices,
                vertexConsumers,
                entity.getWorld(),
                entity.getId()
        );
        ElementVisualHelper.renderSwordElementAura(
                stack,
                ModelTransformationMode.FIXED,
                false,
                matrices,
                vertexConsumers,
                entity.getWorld(),
                entity.getId()
        );
        matrices.pop();

        // 2. 渲染剑气阵纹与界域光幕（颜色联动五灵属性）
        if (radius <= 0.15f) {
            return;
        }

        float[] primary = resolvePrimaryColor(entity.getActiveElementId());
        float[] secondary = resolveSecondaryColor(entity.getActiveElementId());
        int pr = MathHelper.clamp((int) (primary[0] * 255.0f), 0, 255);
        int pg = MathHelper.clamp((int) (primary[1] * 255.0f), 0, 255);
        int pb = MathHelper.clamp((int) (primary[2] * 255.0f), 0, 255);
        int sr = MathHelper.clamp((int) (secondary[0] * 255.0f), 0, 255);
        int sg = MathHelper.clamp((int) (secondary[1] * 255.0f), 0, 255);
        int sb = MathHelper.clamp((int) (secondary[2] * 255.0f), 0, 255);

        float pulse = 0.86f + 0.14f * MathHelper.sin(time * 0.18f);
        VertexConsumer vc = vertexConsumers.getBuffer(RenderLayer.getEntityTranslucent(WHITE_TEX, false));
        MatrixStack.Entry entry = matrices.peek();

        // 2a. 阵底柔和渐变光盘（单面朝上 y = 0.045）
        renderGroundGradientDisc(entry, vc, radius, 0.045f, pr, pg, pb,
                MathHelper.clamp((int) (18 * expand * pulse), 0, 60),
                MathHelper.clamp((int) (58 * expand * pulse), 0, 120));

        // 2b. 外层双环 + 八方剑锋刻度（单面朝上 y = 0.056，顺时针缓转）
        float outerRot = time * 0.018f;
        renderGroundRing(entry, vc, radius - 0.14f, radius, 0.056f, 48, outerRot,
                pr, pg, pb, MathHelper.clamp((int) (205 * expand * pulse), 0, 240));
        renderGroundRing(entry, vc, radius - 0.34f, radius - 0.27f, 0.056f, 48, outerRot,
                sr, sg, sb, MathHelper.clamp((int) (155 * expand * pulse), 0, 210));
        renderSwordNotches(entry, vc, radius - 0.32f, radius + 0.22f, 0.058f, 8, outerRot,
                sr, sg, sb, MathHelper.clamp((int) (195 * expand * pulse), 0, 235));

        // 2c. 内层反向法环 + 八角剑阵连线（单面朝上 y = 0.066，逆时针缓转）
        float innerR = radius * 0.62f;
        float innerRot = -time * 0.026f;
        renderGroundRing(entry, vc, innerR - 0.08f, innerR, 0.066f, 40, innerRot,
                sr, sg, sb, MathHelper.clamp((int) (175 * expand * pulse), 0, 225));
        renderOctagramLines(entry, vc, innerR - 0.05f, 0.067f, innerRot,
                pr, pg, pb, MathHelper.clamp((int) (125 * expand * pulse), 0, 185));

        // 阵心莲锋小环（紧贴剑身底部 y = 0.072）
        float coreR = Math.min(1.05f, radius * 0.24f);
        renderGroundRing(entry, vc, coreR - 0.06f, coreR, 0.072f, 24, outerRot * 2.2f,
                255, 250, 235, MathHelper.clamp((int) (210 * expand * pulse), 0, 245));

        // 2d. 界域边界通透柱状剑气光幕（外侧与内侧微偏移 ±0.006 避免深度冲突）
        float veilHeight = 2.10f * expand;
        int veilBottomAlpha = MathHelper.clamp((int) (78 * expand * pulse), 0, 115);
        renderBoundaryVeil(entry, vc, radius + 0.006f, 0.05f, veilHeight, 44, true, pr, pg, pb, veilBottomAlpha);
        renderBoundaryVeil(entry, vc, radius - 0.006f, 0.05f, veilHeight, 44, false, pr, pg, pb, (int) (veilBottomAlpha * 0.75f));

        // 2e. 4 道环绕阵域边界缓缓升腾旋转的飘逸剑气弧光 + 6 柄悬空护阵灵剑虚影
        renderOrbitingSwordArcs(entry, vc, radius, veilHeight, time, expand, sr, sg, sb, pulse);
        renderOrbitingSpiritSwords(matrices, vc, radius, time, expand, pr, pg, pb, sr, sg, sb, pulse);

        super.render(entity, yaw, tickDelta, matrices, vertexConsumers, light);
    }

    /**
     * 在阵域边界凌空公转的 6 柄半透明护阵灵剑虚影（剑尖朝下轻浮，营造纯正修仙剑阵氛围）。
     */
    private static void renderOrbitingSpiritSwords(
            MatrixStack matrices,
            VertexConsumer vc,
            float radius,
            float time,
            float expand,
            int pr, int pg, int pb,
            int sr, int sg, int sb,
            float pulse
    ) {
        int count = 6;
        int bladeAlpha = MathHelper.clamp((int) (185 * expand * pulse), 0, 225);
        int coreAlpha = MathHelper.clamp((int) (230 * expand * pulse), 0, 250);
        for (int i = 0; i < count; i++) {
            float ang = -time * 0.032f + i * (MathHelper.TAU / count);
            float bx = MathHelper.cos(ang) * (radius - 0.12f);
            float bz = MathHelper.sin(ang) * (radius - 0.12f);
            float by = 1.25f + MathHelper.sin(time * 0.14f + i * 1.15f) * 0.18f;

            matrices.push();
            matrices.translate(bx, by, bz);
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-ang * MathHelper.DEGREES_PER_RADIAN + 90.0f));
            MatrixStack.Entry e = matrices.peek();

            // 灵剑主刃（剑尖朝下，上下菱形光刃）
            float halfW = 0.068f;
            float tipY = -0.58f;
            float guardY = 0.24f;
            float pommelY = 0.44f;

            // 正面微偏 +0.004
            vc.vertex(e, 0f, tipY, 0.004f).color(255, 255, 255, coreAlpha).texture(0.5f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, 0f, 0f, 1f);
            vc.vertex(e, halfW, guardY, 0.004f).color(pr, pg, pb, bladeAlpha).texture(1f, 0.7f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, 0f, 0f, 1f);
            vc.vertex(e, 0f, pommelY, 0.004f).color(sr, sg, sb, bladeAlpha).texture(0.5f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, 0f, 0f, 1f);
            vc.vertex(e, -halfW, guardY, 0.004f).color(pr, pg, pb, bladeAlpha).texture(0f, 0.7f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, 0f, 0f, 1f);

            // 背面微偏 -0.004
            vc.vertex(e, -halfW, guardY, -0.004f).color(pr, pg, pb, bladeAlpha).texture(0f, 0.7f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, 0f, 0f, -1f);
            vc.vertex(e, 0f, pommelY, -0.004f).color(sr, sg, sb, bladeAlpha).texture(0.5f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, 0f, 0f, -1f);
            vc.vertex(e, halfW, guardY, -0.004f).color(pr, pg, pb, bladeAlpha).texture(1f, 0.7f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, 0f, 0f, -1f);
            vc.vertex(e, 0f, tipY, -0.004f).color(255, 255, 255, coreAlpha).texture(0.5f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, 0f, 0f, -1f);

            // 横向剑格亮纹
            float gw = 0.16f;
            float gh = 0.025f;
            vc.vertex(e, -gw, guardY - gh, 0.006f).color(sr, sg, sb, coreAlpha).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, 0f, 0f, 1f);
            vc.vertex(e, gw, guardY - gh, 0.006f).color(sr, sg, sb, coreAlpha).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, 0f, 0f, 1f);
            vc.vertex(e, gw, guardY + gh, 0.006f).color(255, 255, 255, coreAlpha).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, 0f, 0f, 1f);
            vc.vertex(e, -gw, guardY + gh, 0.006f).color(255, 255, 255, coreAlpha).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, 0f, 0f, 1f);

            matrices.pop();
        }
    }

    private static void renderGroundGradientDisc(
            MatrixStack.Entry entry,
            VertexConsumer vc,
            float radius,
            float y,
            int r, int g, int b,
            int centerAlpha,
            int edgeAlpha
    ) {
        int segs = 40;
        float innerR = radius * 0.22f;
        for (int i = 0; i < segs; i++) {
            float a0 = (i / (float) segs) * MathHelper.TAU;
            float a1 = ((i + 1) / (float) segs) * MathHelper.TAU;
            float c0 = MathHelper.cos(a0), s0 = MathHelper.sin(a0);
            float c1 = MathHelper.cos(a1), s1 = MathHelper.sin(a1);

            vc.vertex(entry, c0 * innerR, y, s0 * innerR).color(r, g, b, centerAlpha).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
            vc.vertex(entry, c1 * innerR, y, s1 * innerR).color(r, g, b, centerAlpha).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
            vc.vertex(entry, c1 * radius, y, s1 * radius).color(r, g, b, edgeAlpha).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
            vc.vertex(entry, c0 * radius, y, s0 * radius).color(r, g, b, edgeAlpha).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
        }
    }

    private static void renderGroundRing(
            MatrixStack.Entry entry,
            VertexConsumer vc,
            float innerR,
            float outerR,
            float y,
            int segs,
            float rotOffset,
            int r, int g, int b, int a
    ) {
        if (outerR <= innerR || innerR < 0.0f) {
            return;
        }
        for (int i = 0; i < segs; i++) {
            float a0 = rotOffset + (i / (float) segs) * MathHelper.TAU;
            float a1 = rotOffset + ((i + 1) / (float) segs) * MathHelper.TAU;
            float c0 = MathHelper.cos(a0), s0 = MathHelper.sin(a0);
            float c1 = MathHelper.cos(a1), s1 = MathHelper.sin(a1);

            vc.vertex(entry, c0 * innerR, y, s0 * innerR).color(r, g, b, a).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
            vc.vertex(entry, c1 * innerR, y, s1 * innerR).color(r, g, b, a).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
            vc.vertex(entry, c1 * outerR, y, s1 * outerR).color(r, g, b, a).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
            vc.vertex(entry, c0 * outerR, y, s0 * outerR).color(r, g, b, a).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
        }
    }

    private static void renderSwordNotches(
            MatrixStack.Entry entry,
            VertexConsumer vc,
            float baseR,
            float tipR,
            float y,
            int count,
            float rotOffset,
            int r, int g, int b, int a
    ) {
        float halfW = 0.09f;
        for (int i = 0; i < count; i++) {
            float ang = rotOffset + (i / (float) count) * MathHelper.TAU;
            float cx = MathHelper.cos(ang);
            float sz = MathHelper.sin(ang);
            float tx = -sz * halfW;
            float tz = cx * halfW;

            float x0 = cx * baseR - tx, z0 = sz * baseR - tz;
            float x1 = cx * baseR + tx, z1 = sz * baseR + tz;
            float xt = cx * tipR, zt = sz * tipR;

            vc.vertex(entry, x0, y, z0).color(r, g, b, a).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
            vc.vertex(entry, x1, y, z1).color(r, g, b, a).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
            vc.vertex(entry, xt, y, zt).color(255, 255, 255, a).texture(0.5f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
            vc.vertex(entry, xt, y, zt).color(255, 255, 255, a).texture(0.5f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
        }
    }

    private static void renderOctagramLines(
            MatrixStack.Entry entry,
            VertexConsumer vc,
            float radius,
            float y,
            float rotOffset,
            int r, int g, int b, int a
    ) {
        // 两组错位 45° 的正方形交叠构成八角剑阵几何纹
        float halfW = 0.032f;
        for (int sq = 0; sq < 2; sq++) {
            float baseAng = rotOffset + sq * (MathHelper.PI * 0.25f);
            for (int i = 0; i < 4; i++) {
                float a0 = baseAng + i * MathHelper.HALF_PI;
                float a1 = baseAng + (i + 1) * MathHelper.HALF_PI;
                float x0 = MathHelper.cos(a0) * radius;
                float z0 = MathHelper.sin(a0) * radius;
                float x1 = MathHelper.cos(a1) * radius;
                float z1 = MathHelper.sin(a1) * radius;
                float dx = x1 - x0;
                float dz = z1 - z0;
                float len = MathHelper.sqrt(dx * dx + dz * dz);
                if (len < 1.0e-4f) {
                    continue;
                }
                float nx = -dz / len * halfW;
                float nz = dx / len * halfW;

                vc.vertex(entry, x0 - nx, y, z0 - nz).color(r, g, b, a).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
                vc.vertex(entry, x0 + nx, y, z0 + nz).color(r, g, b, a).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
                vc.vertex(entry, x1 + nx, y, z1 + nz).color(r, g, b, a).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
                vc.vertex(entry, x1 - nx, y, z1 - nz).color(r, g, b, a).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
            }
        }
    }

    private static void renderBoundaryVeil(
            MatrixStack.Entry entry,
            VertexConsumer vc,
            float radius,
            float baseY,
            float height,
            int segs,
            boolean outward,
            int r, int g, int b, int bottomAlpha
    ) {
        float topY = baseY + height;
        for (int i = 0; i < segs; i++) {
            float a0 = (i / (float) segs) * MathHelper.TAU;
            float a1 = ((i + 1) / (float) segs) * MathHelper.TAU;
            float x0 = MathHelper.cos(a0) * radius;
            float z0 = MathHelper.sin(a0) * radius;
            float x1 = MathHelper.cos(a1) * radius;
            float z1 = MathHelper.sin(a1) * radius;

            if (outward) {
                vc.vertex(entry, x0, baseY, z0).color(r, g, b, bottomAlpha).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
                vc.vertex(entry, x1, baseY, z1).color(r, g, b, bottomAlpha).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
                vc.vertex(entry, x1, topY, z1).color(r, g, b, 0).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
                vc.vertex(entry, x0, topY, z0).color(r, g, b, 0).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
            } else {
                vc.vertex(entry, x0, topY, z0).color(r, g, b, 0).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
                vc.vertex(entry, x1, topY, z1).color(r, g, b, 0).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
                vc.vertex(entry, x1, baseY, z1).color(r, g, b, bottomAlpha).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
                vc.vertex(entry, x0, baseY, z0).color(r, g, b, bottomAlpha).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
            }
        }
    }

    private static void renderOrbitingSwordArcs(
            MatrixStack.Entry entry,
            VertexConsumer vc,
            float radius,
            float veilHeight,
            float time,
            float expand,
            int r, int g, int b,
            float pulse
    ) {
        int arcCount = 4;
        int segsPerArc = 10;
        float arcSpan = 0.72f;
        float bandHalfH = 0.065f;

        for (int k = 0; k < arcCount; k++) {
            float baseAng = time * 0.055f + k * (MathHelper.TAU / arcCount);
            float baseY = 0.35f + ((k * 0.42f + time * 0.025f) % Math.max(0.6f, veilHeight * 0.75f));

            for (int i = 0; i < segsPerArc; i++) {
                float u0 = i / (float) segsPerArc;
                float u1 = (i + 1) / (float) segsPerArc;
                float a0 = baseAng + u0 * arcSpan;
                float a1 = baseAng + u1 * arcSpan;
                float y0 = baseY + u0 * 0.36f;
                float y1 = baseY + u1 * 0.36f;
                float fade0 = MathHelper.sin(u0 * MathHelper.PI);
                float fade1 = MathHelper.sin(u1 * MathHelper.PI);
                int alpha0 = MathHelper.clamp((int) (175 * fade0 * expand * pulse), 0, 220);
                int alpha1 = MathHelper.clamp((int) (175 * fade1 * expand * pulse), 0, 220);

                float rr = radius + 0.02f;
                float x0 = MathHelper.cos(a0) * rr, z0 = MathHelper.sin(a0) * rr;
                float x1 = MathHelper.cos(a1) * rr, z1 = MathHelper.sin(a1) * rr;

                vc.vertex(entry, x0, y0 - bandHalfH, z0).color(r, g, b, alpha0).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
                vc.vertex(entry, x1, y1 - bandHalfH, z1).color(r, g, b, alpha1).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
                vc.vertex(entry, x1, y1 + bandHalfH, z1).color(255, 255, 255, alpha1).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
                vc.vertex(entry, x0, y0 + bandHalfH, z0).color(255, 255, 255, alpha0).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
            }
        }
    }

    private static float[] resolvePrimaryColor(String elemId) {
        float[] rgb = ElementVisualHelper.getElementRgb(elemId);
        if (rgb != null) {
            return rgb;
        }
        return new float[]{0.44f, 0.90f, 1.00f}; // 清雅青蓝剑气
    }

    private static float[] resolveSecondaryColor(String elemId) {
        if (SwordArt.ELEMENT_METAL.getId().equals(elemId)) return new float[]{1.00f, 0.96f, 0.68f};
        if (SwordArt.ELEMENT_WOOD.getId().equals(elemId)) return new float[]{0.68f, 1.00f, 0.72f};
        if (SwordArt.ELEMENT_WATER.getId().equals(elemId)) return new float[]{0.76f, 0.96f, 1.00f};
        if (SwordArt.ELEMENT_FIRE.getId().equals(elemId)) return new float[]{1.00f, 0.78f, 0.34f};
        if (SwordArt.ELEMENT_EARTH.getId().equals(elemId)) return new float[]{1.00f, 0.88f, 0.56f};
        return new float[]{0.96f, 0.86f, 0.52f}; // 清金剑印
    }

    @Override
    public Identifier getTexture(SwordArrayEntity entity) {
        return SpriteAtlasTexture.BLOCK_ATLAS_TEXTURE;
    }
}

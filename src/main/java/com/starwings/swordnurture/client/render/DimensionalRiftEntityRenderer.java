package com.starwings.swordnurture.client.render;

import com.starwings.swordnurture.entity.DimensionalRiftEntity;
import com.starwings.swordnurture.entity.DimensionalRiftEntity.RiftTheme;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.texture.Sprite;
import net.minecraft.client.texture.SpriteAtlasTexture;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;

/**
 * 空间裂缝渲染器：
 * - {@link RiftTheme#NETHER_PORTAL}：地狱传送门动态漩涡纹理 + 紫白裂隙光晕
 * - {@link RiftTheme#END_PORTAL}：原版末地传送门深邃视差着色器 + 青白裂隙光晕
 * - {@link RiftTheme#STARFIELD}：未知维度专用深空星幕 + 闪烁星辰 + 蓝白裂隙光晕
 */
public class DimensionalRiftEntityRenderer extends EntityRenderer<DimensionalRiftEntity> {
    private static final Identifier WHITE_TEX = Identifier.ofVanilla("textures/misc/white.png");
    private static final int FULLBRIGHT = 0x00F000F0;

    private static final int SEGMENTS = 14;
    private static final float HALF_HEIGHT = 1.40f;
    private static final float MAX_HALF_WIDTH = 0.58f;

    public DimensionalRiftEntityRenderer(EntityRendererFactory.Context context) {
        super(context);
    }

    @Override
    public void render(
            DimensionalRiftEntity entity,
            float yaw,
            float tickDelta,
            MatrixStack matrices,
            VertexConsumerProvider vertexConsumers,
            int light
    ) {
        float open = entity.getOpenProgress(tickDelta);
        if (open <= 0.01f) {
            return;
        }

        RiftTheme theme = entity.getTheme();
        float time = entity.age + tickDelta;
        float seed = (entity.getId() * 1.37f) % 10.0f;

        // 计算锯齿状纺锤形裂缝的左右边界轮廓
        float[] ys = new float[SEGMENTS + 1];
        float[] leftX = new float[SEGMENTS + 1];
        float[] rightX = new float[SEGMENTS + 1];

        for (int i = 0; i <= SEGMENTS; i++) {
            float t = (float) i / SEGMENTS;
            ys[i] = MathHelper.lerp(t, -HALF_HEIGHT, HALF_HEIGHT);

            if (i == 0 || i == SEGMENTS) {
                float tipX = MathHelper.sin(seed + i * 1.7f) * 0.04f;
                leftX[i] = tipX;
                rightX[i] = tipX;
                continue;
            }

            float spindle = (float) Math.pow(Math.sin(Math.PI * t), 0.72);
            float centerZig = (MathHelper.sin(i * 2.15f + seed) * 0.13f
                    + MathHelper.sin(i * 4.35f + seed * 0.7f) * 0.055f) * spindle;

            float pulse = 1.0f + 0.035f * MathHelper.sin(time * 0.22f + t * 5.0f);
            float hw = MAX_HALF_WIDTH * open * spindle * pulse;
            float leftJag = 0.85f + 0.30f * Math.abs(MathHelper.sin(i * 3.1f + seed));
            float rightJag = 0.85f + 0.30f * Math.abs(MathHelper.cos(i * 2.7f + seed));

            leftX[i] = centerZig - hw * leftJag;
            rightX[i] = centerZig + hw * rightJag;
        }

        matrices.push();
        matrices.translate(0.0, 1.40, 0.0);
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-entity.getFacingYaw()));

        MatrixStack.Entry entry = matrices.peek();

        switch (theme) {
            case NETHER_PORTAL -> renderNetherInterior(entry, vertexConsumers, ys, leftX, rightX, time);
            case END_PORTAL -> renderEndInterior(entry, vertexConsumers, ys, leftX, rightX);
            case STARFIELD -> renderStarfieldInterior(entry, vertexConsumers, ys, leftX, rightX, open, time, seed);
        }

        renderRiftEdges(entry, vertexConsumers, theme, ys, leftX, rightX, open);

        matrices.pop();
        super.render(entity, yaw, tickDelta, matrices, vertexConsumers, light);
    }

    private void renderNetherInterior(
            MatrixStack.Entry entry,
            VertexConsumerProvider vertexConsumers,
            float[] ys,
            float[] leftX,
            float[] rightX,
            float time
    ) {
        Sprite sprite = MinecraftClient.getInstance()
                .getBlockRenderManager()
                .getModels()
                .getModelParticleSprite(Blocks.NETHER_PORTAL.getDefaultState());

        VertexConsumer vc = vertexConsumers.getBuffer(RenderLayer.getEntityTranslucent(SpriteAtlasTexture.BLOCK_ATLAS_TEXTURE, false));
        float minU = sprite.getMinU();
        float maxU = sprite.getMaxU();
        float minV = sprite.getMinV();
        float maxV = sprite.getMaxV();

        for (int i = 0; i < SEGMENTS; i++) {
            float t0 = (float) i / SEGMENTS;
            float t1 = (float) (i + 1) / SEGMENTS;
            float v0 = MathHelper.lerp((t0 * 2.0f) % 1.0f, minV, maxV);
            float v1 = MathHelper.lerp(((t0 * 2.0f) % 1.0f) + (t1 - t0) * 2.0f, minV, maxV);
            if (v1 > maxV) {
                v1 = maxV;
            }

            float lx0 = leftX[i], rx0 = rightX[i], y0 = ys[i];
            float lx1 = leftX[i + 1], rx1 = rightX[i + 1], y1 = ys[i + 1];

            // 轻微紫光闪烁
            int r = 230, g = 160 + (int) (25 * MathHelper.sin(time * 0.15f)), b = 255, a = 235;

            emitQuadBothSides(vc, entry,
                    lx0, y0, 0f, minU, v0,
                    rx0, y0, 0f, maxU, v0,
                    rx1, y1, 0f, maxU, v1,
                    lx1, y1, 0f, minU, v1,
                    r, g, b, a);
        }
    }

    private void renderEndInterior(
            MatrixStack.Entry entry,
            VertexConsumerProvider vertexConsumers,
            float[] ys,
            float[] leftX,
            float[] rightX
    ) {
        // RenderLayer.getEndPortal() 使用 VertexFormats.POSITION，仅提交空间坐标即可触发原版末地传送门深邃视差着色器
        VertexConsumer vc = vertexConsumers.getBuffer(RenderLayer.getEndPortal());
        for (int i = 0; i < SEGMENTS; i++) {
            float lx0 = leftX[i], rx0 = rightX[i], y0 = ys[i];
            float lx1 = leftX[i + 1], rx1 = rightX[i + 1], y1 = ys[i + 1];

            // 正面
            vc.vertex(entry, lx0, y0, 0.0f);
            vc.vertex(entry, rx0, y0, 0.0f);
            vc.vertex(entry, rx1, y1, 0.0f);
            vc.vertex(entry, lx1, y1, 0.0f);

            // 背面
            vc.vertex(entry, lx1, y1, 0.0f);
            vc.vertex(entry, rx1, y1, 0.0f);
            vc.vertex(entry, rx0, y0, 0.0f);
            vc.vertex(entry, lx0, y0, 0.0f);
        }
    }

    private void renderStarfieldInterior(
            MatrixStack.Entry entry,
            VertexConsumerProvider vertexConsumers,
            float[] ys,
            float[] leftX,
            float[] rightX,
            float open,
            float time,
            float seed
    ) {
        VertexConsumer vc = vertexConsumers.getBuffer(RenderLayer.getEntityTranslucent(WHITE_TEX, false));

        // 1. 深邃夜空背景 + 微弱星云辉光
        for (int i = 0; i < SEGMENTS; i++) {
            float lx0 = leftX[i], rx0 = rightX[i], y0 = ys[i];
            float lx1 = leftX[i + 1], rx1 = rightX[i + 1], y1 = ys[i + 1];

            emitQuadBothSides(vc, entry,
                    lx0, y0, 0f, 0f, 0f,
                    rx0, y0, 0f, 1f, 0f,
                    rx1, y1, 0f, 1f, 1f,
                    lx1, y1, 0f, 0f, 1f,
                    5, 8, 24, 245);

            // 裂缝中心柔光星云带
            float cx0 = (lx0 + rx0) * 0.5f, hw0 = (rx0 - lx0) * 0.30f;
            float cx1 = (lx1 + rx1) * 0.5f, hw1 = (rx1 - lx1) * 0.30f;
            emitDoubleOffsetQuad(vc, entry,
                    cx0 - hw0, y0,
                    cx0 + hw0, y0,
                    cx1 + hw1, y1,
                    cx1 - hw1, y1,
                    0.004f,
                    38, 62, 130, (int) (75 * open));
        }

        // 2. 严格裁剪在裂缝多边形内部的闪烁星辰
        int starCount = 44;
        for (int s = 0; s < starCount; s++) {
            float h1 = hash(s * 17.3f + seed);
            float h2 = hash(s * 31.7f + seed * 1.9f);
            float h3 = hash(s * 53.1f);

            float t = 0.08f + 0.84f * ((h1 + time * 0.0018f * (0.4f + h3)) % 1.0f);
            float u = 0.14f + 0.72f * h2;

            float fIdx = t * SEGMENTS;
            int idx = MathHelper.clamp((int) fIdx, 0, SEGMENTS - 1);
            float frac = fIdx - idx;

            float lx = MathHelper.lerp(frac, leftX[idx], leftX[idx + 1]);
            float rx = MathHelper.lerp(frac, rightX[idx], rightX[idx + 1]);
            float width = rx - lx;
            if (width < 0.05f) {
                continue;
            }

            float sx = MathHelper.lerp(u, lx, rx);
            float sy = MathHelper.lerp(frac, ys[idx], ys[idx + 1]);

            float twinkle = 0.45f + 0.55f * MathHelper.sin(time * (0.14f + h3 * 0.25f) + s * 2.1f);
            float size = Math.min(width * 0.22f, (0.011f + 0.018f * h3) * twinkle * open);
            int alpha = MathHelper.clamp((int) ((150 + 105 * twinkle) * open), 0, 255);

            int sr, sg, sb;
            if (h3 < 0.55f) {
                sr = 245; sg = 250; sb = 255; // 清白星辰
            } else if (h3 < 0.82f) {
                sr = 155; sg = 220; sb = 255; // 青蓝星辰
            } else {
                sr = 255; sg = 235; sb = 180; // 浅金星辰
            }

            emitDoubleOffsetQuad(vc, entry,
                    sx - size, sy - size,
                    sx + size, sy - size,
                    sx + size, sy + size,
                    sx - size, sy + size,
                    0.008f,
                    sr, sg, sb, alpha);
        }
    }

    private void renderRiftEdges(
            MatrixStack.Entry entry,
            VertexConsumerProvider vertexConsumers,
            RiftTheme theme,
            float[] ys,
            float[] leftX,
            float[] rightX,
            float open
    ) {
        VertexConsumer vc = vertexConsumers.getBuffer(RenderLayer.getEntityTranslucent(WHITE_TEX, false));

        int glowR, glowG, glowB;
        switch (theme) {
            case NETHER_PORTAL -> { glowR = 205; glowG = 85; glowB = 255; }
            case END_PORTAL -> { glowR = 85; glowG = 240; glowB = 220; }
            default -> { glowR = 135; glowG = 195; glowB = 255; }
        }

        float innerRim = 0.024f * Math.max(0.45f, open);
        float outerGlow = 0.075f * Math.max(0.45f, open);
        int whiteAlpha = (int) (240 * open);
        int glowAlpha = (int) (175 * open);

        for (int i = 0; i < SEGMENTS; i++) {
            float y0 = ys[i], y1 = ys[i + 1];
            float lx0 = leftX[i], lx1 = leftX[i + 1];
            float rx0 = rightX[i], rx1 = rightX[i + 1];

            // 左边缘外晕（渐隐至 0）
            emitGradientDoubleOffsetQuad(vc, entry,
                    lx0 - outerGlow, y0, 0,
                    lx0, y0, glowAlpha,
                    lx1, y1, glowAlpha,
                    lx1 - outerGlow, y1, 0,
                    0.003f, glowR, glowG, glowB);

            // 左边缘炽白裂隙亮线
            emitDoubleOffsetQuad(vc, entry,
                    lx0 - innerRim, y0,
                    lx0 + innerRim * 0.45f, y0,
                    lx1 + innerRim * 0.45f, y1,
                    lx1 - innerRim, y1,
                    0.006f, 255, 255, 255, whiteAlpha);

            // 右边缘外晕（渐隐至 0）
            emitGradientDoubleOffsetQuad(vc, entry,
                    rx0, y0, glowAlpha,
                    rx0 + outerGlow, y0, 0,
                    rx1 + outerGlow, y1, 0,
                    rx1, y1, glowAlpha,
                    0.003f, glowR, glowG, glowB);

            // 右边缘炽白裂隙亮线
            emitDoubleOffsetQuad(vc, entry,
                    rx0 - innerRim * 0.45f, y0,
                    rx0 + innerRim, y0,
                    rx1 + innerRim, y1,
                    rx1 - innerRim * 0.45f, y1,
                    0.006f, 255, 255, 255, whiteAlpha);
        }
    }

    private void emitDoubleOffsetQuad(
            VertexConsumer vc,
            MatrixStack.Entry entry,
            float x0, float y0,
            float x1, float y1,
            float x2, float y2,
            float x3, float y3,
            float zOffset,
            int r, int g, int b, int a
    ) {
        emitQuadBothSides(vc, entry,
                x0, y0, zOffset, 0f, 0f,
                x1, y1, zOffset, 1f, 0f,
                x2, y2, zOffset, 1f, 1f,
                x3, y3, zOffset, 0f, 1f,
                r, g, b, a);
        emitQuadBothSides(vc, entry,
                x0, y0, -zOffset, 0f, 0f,
                x1, y1, -zOffset, 1f, 0f,
                x2, y2, -zOffset, 1f, 1f,
                x3, y3, -zOffset, 0f, 1f,
                r, g, b, a);
    }

    private void emitGradientDoubleOffsetQuad(
            VertexConsumer vc,
            MatrixStack.Entry entry,
            float x0, float y0, int a0,
            float x1, float y1, int a1,
            float x2, float y2, int a2,
            float x3, float y3, int a3,
            float zOffset,
            int r, int g, int b
    ) {
        // 正侧
        vc.vertex(entry, x0, y0, zOffset).color(r, g, b, a0).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, 1f);
        vc.vertex(entry, x1, y1, zOffset).color(r, g, b, a1).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, 1f);
        vc.vertex(entry, x2, y2, zOffset).color(r, g, b, a2).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, 1f);
        vc.vertex(entry, x3, y3, zOffset).color(r, g, b, a3).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, 1f);

        // 背侧
        vc.vertex(entry, x3, y3, -zOffset).color(r, g, b, a3).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, -1f);
        vc.vertex(entry, x2, y2, -zOffset).color(r, g, b, a2).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, -1f);
        vc.vertex(entry, x1, y1, -zOffset).color(r, g, b, a1).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, -1f);
        vc.vertex(entry, x0, y0, -zOffset).color(r, g, b, a0).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, -1f);
    }

    private void emitQuadBothSides(
            VertexConsumer vc,
            MatrixStack.Entry entry,
            float x0, float y0, float z0, float u0, float v0,
            float x1, float y1, float z1, float u1, float v1,
            float x2, float y2, float z2, float u2, float v2,
            float x3, float y3, float z3, float u3, float v3,
            int r, int g, int b, int a
    ) {
        vc.vertex(entry, x0, y0, z0).color(r, g, b, a).texture(u0, v0).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, 1f);
        vc.vertex(entry, x1, y1, z1).color(r, g, b, a).texture(u1, v1).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, 1f);
        vc.vertex(entry, x2, y2, z2).color(r, g, b, a).texture(u2, v2).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, 1f);
        vc.vertex(entry, x3, y3, z3).color(r, g, b, a).texture(u3, v3).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, 1f);

        vc.vertex(entry, x3, y3, z3).color(r, g, b, a).texture(u3, v3).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, -1f);
        vc.vertex(entry, x2, y2, z2).color(r, g, b, a).texture(u2, v2).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, -1f);
        vc.vertex(entry, x1, y1, z1).color(r, g, b, a).texture(u1, v1).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, -1f);
        vc.vertex(entry, x0, y0, z0).color(r, g, b, a).texture(u0, v0).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, -1f);
    }

    private float hash(float x) {
        float v = (float) Math.sin(x * 12.9898) * 43758.5453f;
        return v - MathHelper.floor(v);
    }

    @Override
    public Identifier getTexture(DimensionalRiftEntity entity) {
        return SpriteAtlasTexture.BLOCK_ATLAS_TEXTURE;
    }
}

package com.starwings.swordnurture.client.render;

import com.starwings.swordnurture.entity.VoidRiftEntity;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;

/**
 * 「斩破虚空」空间裂隙渲染器：
 * 内部采用原版末地传送门深邃虚空视差着色器，边缘采用紫青/星蓝双侧偏移发光刃纹（避免同面 Z-fighting）。
 */
public class VoidRiftEntityRenderer extends EntityRenderer<VoidRiftEntity> {
    private static final Identifier WHITE_TEX = Identifier.ofVanilla("textures/misc/white.png");
    private static final int FULLBRIGHT = 0x00F000F0;

    private static final int SEGMENTS = 14;
    private static final float HALF_HEIGHT = 1.42f;
    private static final float MAX_HALF_WIDTH = 0.62f;

    public VoidRiftEntityRenderer(EntityRendererFactory.Context context) {
        super(context);
    }

    @Override
    public void render(
            VoidRiftEntity entity,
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

        float time = entity.age + tickDelta;
        float seed = (entity.getId() * 1.73f) % 10.0f;

        float[] ys = new float[SEGMENTS + 1];
        float[] leftX = new float[SEGMENTS + 1];
        float[] rightX = new float[SEGMENTS + 1];

        for (int i = 0; i <= SEGMENTS; i++) {
            float t = (float) i / SEGMENTS;
            ys[i] = MathHelper.lerp(t, -HALF_HEIGHT, HALF_HEIGHT);

            if (i == 0 || i == SEGMENTS) {
                float tipX = MathHelper.sin(seed + i * 1.9f) * 0.05f;
                leftX[i] = tipX;
                rightX[i] = tipX;
                continue;
            }

            float spindle = (float) Math.pow(Math.sin(Math.PI * t), 0.70);
            float centerZig = (MathHelper.sin(i * 2.25f + seed) * 0.14f
                    + MathHelper.sin(i * 4.5f + seed * 0.8f) * 0.06f) * spindle;

            float pulse = 1.0f + 0.045f * MathHelper.sin(time * 0.28f + t * 5.5f);
            float hw = MAX_HALF_WIDTH * open * spindle * pulse;
            float leftJag = 0.84f + 0.32f * Math.abs(MathHelper.sin(i * 3.3f + seed));
            float rightJag = 0.84f + 0.32f * Math.abs(MathHelper.cos(i * 2.9f + seed));

            leftX[i] = centerZig - hw * leftJag;
            rightX[i] = centerZig + hw * rightJag;
        }

        matrices.push();
        matrices.translate(0.0, 1.42, 0.0);
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-entity.getFacingYaw()));

        MatrixStack.Entry entry = matrices.peek();

        // 1. 深邃虚空内部（深空星幕 + 虚空星辉，使用 EntityTranslucent 确保 Iris 光影与原版均可清晰渲染）
        VertexConsumer voidVc = vertexConsumers.getBuffer(RenderLayer.getEntityTranslucent(WHITE_TEX, false));
        boolean exitRift = entity.isExitRift();
        int coreA = (int) (238 * open);
        for (int i = 0; i < SEGMENTS; i++) {
            float lx0 = leftX[i], rx0 = rightX[i], y0 = ys[i];
            float lx1 = leftX[i + 1], rx1 = rightX[i + 1], y1 = ys[i + 1];
            float tMid = (i + 0.5f) / SEGMENTS;
            float swirl = 0.5f + 0.5f * MathHelper.sin(time * 0.22f + tMid * 7.0f + seed);
            int bgR = exitRift ? (int) (10 + 18 * swirl) : (int) (18 + 26 * swirl);
            int bgG = exitRift ? (int) (16 + 28 * swirl) : (int) (8 + 14 * swirl);
            int bgB = (int) (36 + 38 * swirl);
            emitDoubleOffsetQuad(voidVc, entry, lx0, y0, rx0, y0, rx1, y1, lx1, y1, 0.002f, bgR, bgG, bgB, coreA);
        }

        // 1B. 裂缝内部闪烁虚空星点与流丝
        for (int s = 0; s < 16; s++) {
            float ft = 0.10f + 0.80f * (((s * 0.37f + seed * 0.13f) % 1.0f + 1.0f) % 1.0f);
            int seg = Math.min(SEGMENTS - 1, (int) (ft * SEGMENTS));
            float sub = ft * SEGMENTS - seg;
            float ly = MathHelper.lerp(sub, ys[seg], ys[seg + 1]);
            float lx = MathHelper.lerp(sub, leftX[seg], leftX[seg + 1]);
            float rx = MathHelper.lerp(sub, rightX[seg], rightX[seg + 1]);
            float span = rx - lx;
            if (span < 0.08f) continue;
            float frac = 0.18f + 0.64f * (((MathHelper.sin(s * 5.13f + seed) * 0.5f + 0.5f) + time * 0.008f) % 1.0f);
            float sx = lx + span * frac;
            float twinkle = 0.35f + 0.65f * Math.abs(MathHelper.sin(time * 0.18f + s * 1.7f));
            float starHalf = (0.018f + 0.014f * twinkle) * open;
            int starA = (int) (235 * twinkle * open);
            int sr = exitRift ? 160 : 210;
            int sg = exitRift ? 245 : 185;
            emitDoubleOffsetQuad(voidVc, entry,
                    sx - starHalf, ly - starHalf,
                    sx + starHalf, ly - starHalf,
                    sx + starHalf, ly + starHalf,
                    sx - starHalf, ly + starHalf,
                    0.004f, sr, sg, 255, starA);
        }

        // 2. 裂隙边缘虚空紫青光晕与炽白裂锋
        VertexConsumer edgeVc = voidVc;
        int glowR = exitRift ? 110 : 175;
        int glowG = exitRift ? 235 : 105;
        int glowB = 255;

        float innerRim = 0.026f * Math.max(0.45f, open);
        float outerGlow = 0.095f * Math.max(0.45f, open);
        int whiteAlpha = (int) (245 * open);
        int glowAlpha = (int) (185 * open);

        for (int i = 0; i < SEGMENTS; i++) {
            float y0 = ys[i], y1 = ys[i + 1];
            float lx0 = leftX[i], lx1 = leftX[i + 1];
            float rx0 = rightX[i], rx1 = rightX[i + 1];

            // 左边缘外晕与白锋
            emitGradientDoubleOffsetQuad(edgeVc, entry,
                    lx0 - outerGlow, y0, 0,
                    lx0, y0, glowAlpha,
                    lx1, y1, glowAlpha,
                    lx1 - outerGlow, y1, 0,
                    0.005f, glowR, glowG, glowB);
            emitDoubleOffsetQuad(edgeVc, entry,
                    lx0 - innerRim, y0,
                    lx0 + innerRim * 0.45f, y0,
                    lx1 + innerRim * 0.45f, y1,
                    lx1 - innerRim, y1,
                    0.008f, 248, 245, 255, whiteAlpha);

            // 右边缘外晕与白锋
            emitGradientDoubleOffsetQuad(edgeVc, entry,
                    rx0, y0, glowAlpha,
                    rx0 + outerGlow, y0, 0,
                    rx1 + outerGlow, y1, 0,
                    rx1, y1, glowAlpha,
                    0.005f, glowR, glowG, glowB);
            emitDoubleOffsetQuad(edgeVc, entry,
                    rx0 - innerRim * 0.45f, y0,
                    rx0 + innerRim, y0,
                    rx1 + innerRim, y1,
                    rx1 - innerRim * 0.45f, y1,
                    0.008f, 248, 245, 255, whiteAlpha);
        }

        matrices.pop();
        super.render(entity, yaw, tickDelta, matrices, vertexConsumers, light);
    }

    private static void emitDoubleOffsetQuad(
            VertexConsumer vc,
            MatrixStack.Entry entry,
            float x0, float y0,
            float x1, float y1,
            float x2, float y2,
            float x3, float y3,
            float zOffset,
            int r, int g, int b, int a
    ) {
        vc.vertex(entry, x0, y0, zOffset).color(r, g, b, a).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, 1f);
        vc.vertex(entry, x1, y1, zOffset).color(r, g, b, a).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, 1f);
        vc.vertex(entry, x2, y2, zOffset).color(r, g, b, a).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, 1f);
        vc.vertex(entry, x3, y3, zOffset).color(r, g, b, a).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, 1f);

        vc.vertex(entry, x3, y3, -zOffset).color(r, g, b, a).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, -1f);
        vc.vertex(entry, x2, y2, -zOffset).color(r, g, b, a).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, -1f);
        vc.vertex(entry, x1, y1, -zOffset).color(r, g, b, a).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, -1f);
        vc.vertex(entry, x0, y0, -zOffset).color(r, g, b, a).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, -1f);
    }

    private static void emitGradientDoubleOffsetQuad(
            VertexConsumer vc,
            MatrixStack.Entry entry,
            float x0, float y0, int a0,
            float x1, float y1, int a1,
            float x2, float y2, int a2,
            float x3, float y3, int a3,
            float zOffset,
            int r, int g, int b
    ) {
        vc.vertex(entry, x0, y0, zOffset).color(r, g, b, a0).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, 1f);
        vc.vertex(entry, x1, y1, zOffset).color(r, g, b, a1).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, 1f);
        vc.vertex(entry, x2, y2, zOffset).color(r, g, b, a2).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, 1f);
        vc.vertex(entry, x3, y3, zOffset).color(r, g, b, a3).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, 1f);

        vc.vertex(entry, x3, y3, -zOffset).color(r, g, b, a3).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, -1f);
        vc.vertex(entry, x2, y2, -zOffset).color(r, g, b, a2).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, -1f);
        vc.vertex(entry, x1, y1, -zOffset).color(r, g, b, a1).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, -1f);
        vc.vertex(entry, x0, y0, -zOffset).color(r, g, b, a0).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, -1f);
    }

    @Override
    public Identifier getTexture(VoidRiftEntity entity) {
        return WHITE_TEX;
    }
}

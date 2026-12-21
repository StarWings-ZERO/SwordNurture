package com.starwings.swordnurture.client;

import net.minecraft.client.render.Camera;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import org.joml.Vector3f;

/**
 * 3D 悬浮修仙八卦道符阵盘共享绘制工具（供 R 神通轮盘与 V 召剑轮盘复用）。
 */
public final class XianxiaWheel3DRenderer {
    public static final Identifier WHITE_TEX = Identifier.ofVanilla("textures/misc/white.png");
    public static final int MAX_LIGHT = LightmapTextureManager.MAX_LIGHT_COORDINATE;

    public static final float DEADZONE_RADIUS = 15.0f;
    public static final float CURSOR_MAX_RADIUS = 76.0f;

    public static final float BAGUA_OUTER_R = 0.39f;
    public static final float BAGUA_INNER_R = 0.32f;
    public static final float SECTOR_OUTER_R = 0.30f;
    public static final float SECTOR_INNER_R = 0.132f;
    public static final float TALISMAN_R = 0.215f;
    public static final float SEAL_R = 0.095f;
    public static final float POINTER_MAX_R = 0.24f;

    private XianxiaWheel3DRenderer() {
    }

    public static int computeHoveredSector(double cursorX, double cursorY, int count) {
        double dist = Math.hypot(cursorX, cursorY);
        if (dist < DEADZONE_RADIUS || count <= 0) {
            return -1;
        }
        double angle = Math.atan2(cursorY, cursorX);
        float sectorSpan = (float) (Math.PI * 2.0 / count);
        float firstStart = (float) (-Math.PI / 2.0) - sectorSpan * 0.5f;

        double normalized = angle - firstStart;
        double twoPi = Math.PI * 2.0;
        normalized = ((normalized % twoPi) + twoPi) % twoPi;
        int idx = (int) Math.floor(normalized / sectorSpan);
        return MathHelper.clamp(idx, 0, count - 1);
    }

    public static void pushRightFrontTransform(MatrixStack matrices, Camera camera, float elapsedTime, float scale) {
        Vector3f fwd = new Vector3f(camera.getHorizontalPlane());
        Vector3f up = new Vector3f(camera.getVerticalPlane());
        Vector3f right = new Vector3f(fwd).cross(up).normalize();

        float bob = MathHelper.sin(elapsedTime * 2.2f) * 0.014f;
        float distFwd = 1.25f;
        float offsetRight = 0.50f;
        float offsetUp = -0.02f + bob;

        matrices.push();
        matrices.translate(
                fwd.x * distFwd + right.x * offsetRight + up.x * offsetUp,
                fwd.y * distFwd + right.y * offsetRight + up.y * offsetUp,
                fwd.z * distFwd + right.z * offsetRight + up.z * offsetUp
        );
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(180.0f - camera.getYaw()));
        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-camera.getPitch()));
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-18.0f));
        matrices.scale(scale, scale, scale);
    }

    public static void renderBaguaAura(MatrixStack.Entry entry, VertexConsumer vc, float alphaScale) {
        drawAuraArc3D(entry, vc, 0.0f, BAGUA_OUTER_R + 0.03f, 0.0f, MathHelper.TAU, 32, 0.0f,
                235, 195, 115, (int) (36 * alphaScale));
    }

    public static void renderBaguaRings(MatrixStack.Entry entry, VertexConsumer vc, float outerRingAngle, float alphaScale) {
        int goldA = (int) (185 * alphaScale);
        drawArc3D(entry, vc, BAGUA_OUTER_R - 0.008f, BAGUA_OUTER_R, 0.0f, MathHelper.TAU, 40, 0.001f,
                238, 196, 102, goldA);
        drawArc3D(entry, vc, BAGUA_INNER_R, BAGUA_INNER_R + 0.007f, 0.0f, MathHelper.TAU, 36, 0.001f,
                218, 174, 86, (int) (155 * alphaScale));

        int[] trigrams = {7, 3, 5, 1, 6, 2, 4, 0};
        for (int i = 0; i < 8; i++) {
            float angle = outerRingAngle + i * (MathHelper.TAU / 8.0f);
            float cos = MathHelper.cos(angle);
            float sin = MathHelper.sin(angle);
            float tx = -sin;
            float tz = cos;

            int pattern = trigrams[i];
            int barA = (int) (175 * alphaScale);
            for (int yao = 0; yao < 3; yao++) {
                float rad = BAGUA_INNER_R + 0.018f + yao * 0.017f;
                float cx = cos * rad;
                float cy = sin * rad;
                boolean isYang = ((pattern >> yao) & 1) == 1;
                if (isYang) {
                    drawBar3D(entry, vc, cx - tx * 0.036f, cy - tz * 0.036f, cx + tx * 0.036f, cy + tz * 0.036f,
                            0.0042f, 0.002f, 245, 212, 125, barA);
                } else {
                    drawBar3D(entry, vc, cx - tx * 0.036f, cy - tz * 0.036f, cx - tx * 0.008f, cy - tz * 0.008f,
                            0.0042f, 0.002f, 245, 212, 125, barA);
                    drawBar3D(entry, vc, cx + tx * 0.008f, cy + tz * 0.008f, cx + tx * 0.036f, cy + tz * 0.036f,
                            0.0042f, 0.002f, 245, 212, 125, barA);
                }
            }
        }

        float innerRot = -outerRingAngle * 1.4f;
        int glyphA = (int) (170 * alphaScale);
        drawArc3D(entry, vc, SEAL_R + 0.012f, SEAL_R + 0.018f, 0.0f, MathHelper.TAU, 28, 0.001f,
                224, 184, 96, (int) (135 * alphaScale));
        for (int i = 0; i < 4; i++) {
            float angle = innerRot + i * MathHelper.HALF_PI;
            float cos = MathHelper.cos(angle);
            float sin = MathHelper.sin(angle);
            float tx = -sin;
            float ty = cos;
            float rOut = SEAL_R + 0.038f;
            float rIn = SEAL_R + 0.014f;
            drawBar3D(entry, vc, cos * rOut, sin * rOut, cos * rIn, sin * rIn,
                    0.0038f, 0.002f, 248, 224, 150, glyphA);
            float guardR = SEAL_R + 0.030f;
            drawBar3D(entry, vc, cos * guardR - tx * 0.014f, sin * guardR - ty * 0.014f,
                    cos * guardR + tx * 0.014f, sin * guardR + ty * 0.014f,
                    0.0030f, 0.002f, 210, 82, 52, glyphA);
        }
    }

    public static void renderTalismanSectorAura(
            MatrixStack matrices,
            VertexConsumer vc,
            float centerAngle,
            float aStart,
            float aEnd,
            float talismanR,
            float halfW,
            float halfH,
            boolean unlocked,
            boolean hovered,
            float alphaScale
    ) {
        int secR = unlocked ? (hovered ? 245 : 210) : 95;
        int secG = unlocked ? (hovered ? 210 : 178) : 88;
        int secB = unlocked ? (hovered ? 120 : 108) : 76;
        int secA = (int) ((hovered ? 78 : 38) * alphaScale);
        drawAuraArc3D(matrices.peek(), vc, SECTOR_INNER_R, SECTOR_OUTER_R, aStart, aEnd, 18, 0.0005f, secR, secG, secB, secA);

        if (hovered && unlocked) {
            float lx = MathHelper.cos(centerAngle) * talismanR;
            float ly = MathHelper.sin(centerAngle) * talismanR;
            matrices.push();
            matrices.translate(lx, ly, 0.022f);
            matrices.scale(1.13f, 1.13f, 1.13f);
            drawAuraRect3D(matrices.peek(), vc, 0.0f, 0.0f, halfW + 0.016f, halfH + 0.014f, -0.002f,
                    255, 218, 105, (int) (95 * alphaScale));
            matrices.pop();
        }
    }

    public static void renderTalismanCardBody(
            MatrixStack matrices,
            VertexConsumer vc,
            float centerAngle,
            float aStart,
            float aEnd,
            float talismanR,
            float halfW,
            float halfH,
            boolean unlocked,
            boolean hovered,
            boolean activeHighlight,
            float alphaScale
    ) {
        if (hovered && unlocked) {
            drawArc3D(matrices.peek(), vc, SECTOR_OUTER_R - 0.005f, SECTOR_OUTER_R + 0.003f, aStart, aEnd, 18, 0.003f,
                    252, 218, 118, (int) (210 * alphaScale));
        }

        float lx = MathHelper.cos(centerAngle) * talismanR;
        float ly = MathHelper.sin(centerAngle) * talismanR;
        float lz = hovered ? 0.022f : 0.006f;
        float cardScale = hovered ? 1.13f : 1.0f;

        matrices.push();
        matrices.translate(lx, ly, lz);
        matrices.scale(cardScale, cardScale, cardScale);

        MatrixStack.Entry cardEntry = matrices.peek();
        int paperR = unlocked ? (hovered ? 255 : 244) : 112;
        int paperG = unlocked ? (hovered ? 246 : 230) : 102;
        int paperB = unlocked ? (hovered ? 202 : 182) : 88;
        int paperA = (int) ((unlocked ? (hovered ? 228 : 178) : 130) * alphaScale);
        drawRect3D(cardEntry, vc, 0.0f, 0.0f, halfW, halfH, 0.0f, paperR, paperG, paperB, paperA);

        int trimR = unlocked ? (activeHighlight ? 205 : 212) : 132;
        int trimG = unlocked ? (activeHighlight ? 64 : 168) : 118;
        int trimB = unlocked ? (activeHighlight ? 42 : 76) : 95;
        int trimA = (int) (220 * alphaScale);
        drawRect3D(cardEntry, vc, 0.0f, halfH + 0.004f, halfW + 0.014f, 0.006f, 0.002f, trimR, trimG, trimB, trimA);
        drawRect3D(cardEntry, vc, 0.0f, -halfH - 0.002f, halfW + 0.006f, 0.003f, 0.002f, 222, 182, 92, trimA);
        drawRect3D(cardEntry, vc, -halfW + 0.003f, 0.0f, 0.0025f, halfH, 0.002f, 215, 174, 86, (int) (165 * alphaScale));
        drawRect3D(cardEntry, vc, halfW - 0.003f, 0.0f, 0.0025f, halfH, 0.002f, 215, 174, 86, (int) (165 * alphaScale));

        matrices.pop();
    }

    public static void renderCenterSealAndPointer(
            MatrixStack.Entry entry,
            VertexConsumer vc,
            int count,
            int hoveredIndex,
            boolean wheelOpen,
            double cursorX,
            double cursorY,
            float alphaScale
    ) {
        drawArc3D(entry, vc, 0.0f, SEAL_R - 0.006f, 0.0f, MathHelper.TAU, 24, 0.002f,
                244, 228, 178, (int) (188 * alphaScale));
        drawArc3D(entry, vc, SEAL_R - 0.007f, SEAL_R + 0.005f, 0.0f, MathHelper.TAU, 28, 0.004f,
                192, 58, 38, (int) (225 * alphaScale));

        if (count > 0 && hoveredIndex >= 0 && hoveredIndex < count) {
            float sectorSpan = MathHelper.TAU / count;
            float centerAngle = MathHelper.HALF_PI - hoveredIndex * sectorSpan;
            drawArc3D(entry, vc, SEAL_R + 0.008f, SEAL_R + 0.020f, centerAngle - 0.36f, centerAngle + 0.36f, 8, 0.005f,
                    255, 224, 110, (int) (240 * alphaScale));
        }

        if (wheelOpen) {
            float px = (float) (cursorX / CURSOR_MAX_RADIUS) * POINTER_MAX_R;
            float py = (float) (-cursorY / CURSOR_MAX_RADIUS) * POINTER_MAX_R;
            if (Math.hypot(px, py) > 0.03f) {
                drawBar3D(entry, vc, 0.0f, 0.0f, px, py, 0.0025f, 0.031f,
                        245, 206, 108, (int) (135 * alphaScale));
            }
            float dotSize = 0.016f;
            int dotA = (int) (245 * alphaScale);
            drawDiamond3D(entry, vc, px, py, dotSize, 0.033f, 255, 238, 155, dotA);
        }
    }

    public static void drawArc3D(
            MatrixStack.Entry entry, VertexConsumer vc,
            float rIn, float rOut, float startAngle, float endAngle,
            int segments, float zOffset, int r, int g, int b, int a
    ) {
        for (int s = 0; s < segments; s++) {
            float a0 = MathHelper.lerp((float) s / segments, startAngle, endAngle);
            float a1 = MathHelper.lerp((float) (s + 1) / segments, startAngle, endAngle);
            float c0 = MathHelper.cos(a0);
            float s0 = MathHelper.sin(a0);
            float c1 = MathHelper.cos(a1);
            float s1 = MathHelper.sin(a1);
            emitQuad3D(entry, vc, c0 * rIn, s0 * rIn, c0 * rOut, s0 * rOut, c1 * rOut, s1 * rOut, c1 * rIn, s1 * rIn,
                    zOffset, r, g, b, a);
        }
    }

    public static void drawRect3D(
            MatrixStack.Entry entry, VertexConsumer vc,
            float cx, float cy, float halfW, float halfH, float zOffset, int r, int g, int b, int a
    ) {
        emitQuad3D(entry, vc,
                cx - halfW, cy - halfH,
                cx + halfW, cy - halfH,
                cx + halfW, cy + halfH,
                cx - halfW, cy + halfH,
                zOffset, r, g, b, a);
    }

    public static void drawDiamond3D(
            MatrixStack.Entry entry, VertexConsumer vc,
            float cx, float cy, float radius, float zOffset, int r, int g, int b, int a
    ) {
        emitQuad3D(entry, vc,
                cx, cy - radius,
                cx + radius, cy,
                cx, cy + radius,
                cx - radius, cy,
                zOffset, r, g, b, a);
    }

    public static void drawBar3D(
            MatrixStack.Entry entry, VertexConsumer vc,
            float x0, float y0, float x1, float y1, float halfWidth, float zOffset, int r, int g, int b, int a
    ) {
        float dx = x1 - x0;
        float dy = y1 - y0;
        float len = MathHelper.sqrt(dx * dx + dy * dy);
        if (len < 0.0001f) {
            return;
        }
        float nx = (-dy / len) * halfWidth;
        float ny = (dx / len) * halfWidth;
        emitQuad3D(entry, vc, x0 + nx, y0 + ny, x0 - nx, y0 - ny, x1 - nx, y1 - ny, x1 + nx, y1 + ny,
                zOffset, r, g, b, a);
    }

    public static void drawAuraArc3D(
            MatrixStack.Entry entry, VertexConsumer vc,
            float rIn, float rOut, float startAngle, float endAngle,
            int segments, float zOffset, int r, int g, int b, int a
    ) {
        for (int s = 0; s < segments; s++) {
            float a0 = MathHelper.lerp((float) s / segments, startAngle, endAngle);
            float a1 = MathHelper.lerp((float) (s + 1) / segments, startAngle, endAngle);
            float c0 = MathHelper.cos(a0);
            float s0 = MathHelper.sin(a0);
            float c1 = MathHelper.cos(a1);
            float s1 = MathHelper.sin(a1);
            emitAuraQuad3D(entry, vc, c0 * rIn, s0 * rIn, c0 * rOut, s0 * rOut, c1 * rOut, s1 * rOut, c1 * rIn, s1 * rIn,
                    zOffset, r, g, b, a);
        }
    }

    public static void drawAuraRect3D(
            MatrixStack.Entry entry, VertexConsumer vc,
            float cx, float cy, float halfW, float halfH, float zOffset, int r, int g, int b, int a
    ) {
        emitAuraQuad3D(entry, vc,
                cx - halfW, cy - halfH,
                cx + halfW, cy - halfH,
                cx + halfW, cy + halfH,
                cx - halfW, cy + halfH,
                zOffset, r, g, b, a);
    }

    private static void emitQuad3D(
            MatrixStack.Entry entry, VertexConsumer vc,
            float x0, float y0, float x1, float y1, float x2, float y2, float x3, float y3,
            float zOffset, int r, int g, int b, int a
    ) {
        vc.vertex(entry, x0, y0, zOffset).color(r, g, b, a).texture(0f, 0f).light(MAX_LIGHT);
        vc.vertex(entry, x1, y1, zOffset).color(r, g, b, a).texture(0f, 1f).light(MAX_LIGHT);
        vc.vertex(entry, x2, y2, zOffset).color(r, g, b, a).texture(1f, 1f).light(MAX_LIGHT);
        vc.vertex(entry, x3, y3, zOffset).color(r, g, b, a).texture(1f, 0f).light(MAX_LIGHT);
    }

    private static void emitAuraQuad3D(
            MatrixStack.Entry entry, VertexConsumer vc,
            float x0, float y0, float x1, float y1, float x2, float y2, float x3, float y3,
            float zOffset, int r, int g, int b, int a
    ) {
        vc.vertex(entry, x0, y0, zOffset).color(r, g, b, a).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(MAX_LIGHT).normal(entry, 0f, 0f, 1f);
        vc.vertex(entry, x1, y1, zOffset).color(r, g, b, a).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(MAX_LIGHT).normal(entry, 0f, 0f, 1f);
        vc.vertex(entry, x2, y2, zOffset).color(r, g, b, a).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(MAX_LIGHT).normal(entry, 0f, 0f, 1f);
        vc.vertex(entry, x3, y3, zOffset).color(r, g, b, a).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(MAX_LIGHT).normal(entry, 0f, 0f, 1f);
    }
}

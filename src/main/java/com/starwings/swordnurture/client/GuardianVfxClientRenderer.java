package com.starwings.swordnurture.client;

import com.starwings.swordnurture.network.GuardianVfxPayload;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * 守护系修仙 3D 剑气特效渲染器（纯几何绘制，零粒子拼凑）：
 * <ul>
 *     <li>「剑罡震锋」：双层反向八卦剑气罡环 + 八柄半透明护体灵剑虚影向八方齐发冲刺斩出；</li>
 *     <li>「破甲重剑」：炽金重锋斜劈月牙剑芒 + 崩裂扩散的金色碎甲菱片；</li>
 *     <li>「插剑成阵」：阵眼引动的纤细剑气灵丝 + 目标身周双道凌厉交叉弧形月牙剑芒。</li>
 * </ul>
 */
public final class GuardianVfxClientRenderer {
    private static final Identifier WHITE_TEX = Identifier.ofVanilla("textures/misc/white.png");
    private static final int FULLBRIGHT = LightmapTextureManager.MAX_LIGHT_COORDINATE;

    private static final List<VfxEvent> ACTIVE = new ArrayList<>();

    private GuardianVfxClientRenderer() {
    }

    public static void register() {
        WorldRenderEvents.LAST.register(GuardianVfxClientRenderer::onWorldRenderLast);
    }

    public static void spawnVfx(GuardianVfxPayload payload) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.world == null) {
            return;
        }
        float duration = switch (payload.kind()) {
            case GuardianVfxPayload.KIND_AEGIS_BURST -> 0.58f;
            case GuardianVfxPayload.KIND_ARMOR_BREAKER -> 0.42f;
            default -> 0.34f;
        };
        ACTIVE.add(new VfxEvent(
                payload.kind(),
                new Vec3d(payload.x(), payload.y(), payload.z()),
                new Vec3d(payload.tx(), payload.ty(), payload.tz()),
                payload.r(), payload.g(), payload.b(),
                payload.scale(),
                duration,
                System.nanoTime()
        ));
    }

    private static void onWorldRenderLast(WorldRenderContext context) {
        if (ACTIVE.isEmpty()) {
            return;
        }
        MinecraftClient client = MinecraftClient.getInstance();
        MatrixStack matrices = context.matrixStack();
        VertexConsumerProvider consumers = context.consumers();
        if (client.world == null || matrices == null || consumers == null) {
            ACTIVE.clear();
            return;
        }

        Camera camera = context.camera();
        Vec3d camPos = camera.getPos();
        long now = System.nanoTime();
        VertexConsumer vc = consumers.getBuffer(RenderLayer.getEntityTranslucent(WHITE_TEX, false));

        boolean drewAny = false;
        Iterator<VfxEvent> it = ACTIVE.iterator();
        while (it.hasNext()) {
            VfxEvent ev = it.next();
            float ageSec = (float) ((now - ev.startNano) / 1_000_000_000.0);
            if (ageSec >= ev.durationSec) {
                it.remove();
                continue;
            }
            if (ev.to.squaredDistanceTo(camPos) > 96.0 * 96.0) {
                continue;
            }
            float t = MathHelper.clamp(ageSec / ev.durationSec, 0.0f, 1.0f);
            switch (ev.kind) {
                case GuardianVfxPayload.KIND_AEGIS_BURST -> renderAegisBurst(matrices, vc, camPos, ev, t);
                case GuardianVfxPayload.KIND_ARMOR_BREAKER -> renderArmorBreaker(matrices, vc, camPos, ev, t);
                case GuardianVfxPayload.KIND_ARRAY_SLASH -> renderArraySlash(matrices, vc, camPos, ev, t);
            }
            drewAny = true;
        }

        if (drewAny && consumers instanceof VertexConsumerProvider.Immediate immediate) {
            immediate.draw(RenderLayer.getEntityTranslucent(WHITE_TEX, false));
        }
    }

    /**
     * 「剑罡震锋」：双层反向护体道纹罡环 + 八柄半透明凌空灵剑虚影向八方疾射而出。
     */
    private static void renderAegisBurst(
            MatrixStack matrices,
            VertexConsumer vc,
            Vec3d camPos,
            VfxEvent ev,
            float t
    ) {
        float ease = 1.0f - (1.0f - t) * (1.0f - t) * (1.0f - t);
        float fade = t < 0.12f ? (t / 0.12f) : MathHelper.clamp((1.0f - t) / 0.88f, 0.0f, 1.0f);
        int r = MathHelper.clamp((int) (ev.r * 255), 0, 255);
        int g = MathHelper.clamp((int) (ev.g * 255), 0, 255);
        int b = MathHelper.clamp((int) (ev.b * 255), 0, 255);

        matrices.push();
        matrices.translate(ev.from.x - camPos.x, ev.from.y - camPos.y, ev.from.z - camPos.z);

        // 1. 地面单面外扩剑罡法环（y = 0.06）
        float maxR = Math.max(2.0f, ev.scale);
        float curR = MathHelper.lerp(ease, 0.55f, maxR);
        float thick = MathHelper.lerp(t, 0.36f, 0.07f);
        int ringAlpha = MathHelper.clamp((int) (220 * fade), 0, 240);
        drawFlatRing(matrices.peek(), vc, Math.max(0.1f, curR - thick), curR, 0.06f, 48, t * 0.9f, r, g, b, ringAlpha);

        // 内层反向青白剑气环（y = 0.08）
        float innerR = MathHelper.lerp(ease, 0.30f, maxR * 0.72f);
        drawFlatRing(matrices.peek(), vc, Math.max(0.08f, innerR - 0.14f), innerR, 0.08f, 40, -t * 1.4f, 245, 252, 255, (int) (ringAlpha * 0.78f));

        // 2. 八柄半透明护体灵剑虚影，在腰际高度呈八方放射状齐射冲刺
        float bladeDist = MathHelper.lerp(ease, 0.75f, maxR * 0.95f);
        float bladeLen = MathHelper.lerp(t, 1.15f, 0.70f);
        int bladeAlpha = MathHelper.clamp((int) (235 * fade), 0, 245);
        for (int i = 0; i < 8; i++) {
            float yawDeg = i * 45.0f + t * 28.0f;
            matrices.push();
            matrices.translate(0.0, 0.95 + MathHelper.sin(t * MathHelper.PI) * 0.18, 0.0);
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-yawDeg));
            matrices.translate(0.0, 0.0, bladeDist);
            // 绘制修仙菱形剑锋虚影（沿 +Z 指向外侧）
            drawSpiritBlade3D(matrices.peek(), vc, bladeLen, 0.14f, r, g, b, bladeAlpha);
            matrices.pop();
        }

        matrices.pop();
    }

    /**
     * 「破甲重剑」：目标身前炽金斜劈重剑芒 + 崩裂扩散的菱形碎甲金片。
     */
    private static void renderArmorBreaker(
            MatrixStack matrices,
            VertexConsumer vc,
            Vec3d camPos,
            VfxEvent ev,
            float t
    ) {
        float ease = 1.0f - (1.0f - t) * (1.0f - t);
        float fade = t < 0.10f ? (t / 0.10f) : MathHelper.clamp((1.0f - t) / 0.90f, 0.0f, 1.0f);
        int r = MathHelper.clamp((int) (ev.r * 255), 0, 255);
        int g = MathHelper.clamp((int) (ev.g * 255), 0, 255);
        int b = MathHelper.clamp((int) (ev.b * 255), 0, 255);

        Vec3d dir = ev.to.subtract(ev.from);
        float yawDeg = (float) (Math.atan2(-dir.x, dir.z) * MathHelper.DEGREES_PER_RADIAN);

        matrices.push();
        matrices.translate(ev.to.x - camPos.x, ev.to.y - camPos.y, ev.to.z - camPos.z);
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-yawDeg));

        // 1. 主炽金重剑斜劈弧光（大开大合的斜斩月牙刃）
        matrices.push();
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(-34.0f));
        float slashR = (0.75f + 0.55f * ease) * ev.scale;
        drawCrescentSlash(matrices.peek(), vc, slashR, 0.24f * (1.0f - t * 0.4f), r, g, b, MathHelper.clamp((int) (245 * fade), 0, 255));
        matrices.pop();

        // 2. 6 枚自命中点向四周崩裂飞溅的金色菱形碎甲光片
        int shardAlpha = MathHelper.clamp((int) (220 * fade), 0, 240);
        for (int i = 0; i < 6; i++) {
            float ang = i * (MathHelper.TAU / 6.0f) + 0.35f;
            float dist = (0.25f + 0.95f * ease) * ev.scale;
            float sx = MathHelper.cos(ang) * dist;
            float sy = MathHelper.sin(ang) * dist * 0.85f;
            float sz = -0.15f - 0.35f * ease;

            matrices.push();
            matrices.translate(sx, sy, sz);
            matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(ang * MathHelper.DEGREES_PER_RADIAN + t * 90.0f));
            drawDiamondShard(matrices.peek(), vc, 0.16f * ev.scale, 0.08f * ev.scale, r, g, b, shardAlpha);
            matrices.pop();
        }

        matrices.pop();
    }

    /**
     * 「插剑成阵」剑气攻击特效：阵眼引动的纤细剑气灵丝 + 目标身周 2 道凌厉交叉弧形月牙剑芒。
     */
    private static void renderArraySlash(
            MatrixStack matrices,
            VertexConsumer vc,
            Vec3d camPos,
            VfxEvent ev,
            float t
    ) {
        float ease = 1.0f - (1.0f - t) * (1.0f - t);
        float fade = t < 0.12f ? (t / 0.12f) : MathHelper.clamp((1.0f - t) / 0.88f, 0.0f, 1.0f);
        int r = MathHelper.clamp((int) (ev.r * 255), 0, 255);
        int g = MathHelper.clamp((int) (ev.g * 255), 0, 255);
        int b = MathHelper.clamp((int) (ev.b * 255), 0, 255);

        // 1. 自阵眼实剑射向目标的纤细剑气灵丝（前 60% 时间存在）
        if (t < 0.65f) {
            float beamFade = 1.0f - t / 0.65f;
            Vec3d p0 = ev.from.subtract(camPos);
            Vec3d p1 = ev.to.subtract(camPos);
            Vec3d seg = p1.subtract(p0);
            if (seg.lengthSquared() > 0.04) {
                Vec3d dir = seg.normalize();
                Vec3d ref = Math.abs(dir.y) < 0.9 ? new Vec3d(0.0, 1.0, 0.0) : new Vec3d(1.0, 0.0, 0.0);
                Vec3d side = dir.crossProduct(ref).normalize();
                float w = 0.045f * beamFade;
                int a = MathHelper.clamp((int) (185 * beamFade), 0, 220);
                MatrixStack.Entry e = matrices.peek();
                vc.vertex(e, (float) (p0.x - side.x * w), (float) (p0.y - side.y * w), (float) (p0.z - side.z * w)).color(r, g, b, a).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, 0f, 1f, 0f);
                vc.vertex(e, (float) (p0.x + side.x * w), (float) (p0.y + side.y * w), (float) (p0.z + side.z * w)).color(r, g, b, a).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, 0f, 1f, 0f);
                vc.vertex(e, (float) (p1.x + side.x * w * 0.4f), (float) (p1.y + side.y * w * 0.4f), (float) (p1.z + side.z * w * 0.4f)).color(255, 255, 255, a).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, 0f, 1f, 0f);
                vc.vertex(e, (float) (p1.x - side.x * w * 0.4f), (float) (p1.y - side.y * w * 0.4f), (float) (p1.z - side.z * w * 0.4f)).color(255, 255, 255, a).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, 0f, 1f, 0f);
            }
        }

        // 2. 目标身周 2 道交错凌厉的 3D 月牙剑气斩痕
        Vec3d dir = ev.to.subtract(ev.from);
        float yawDeg = (float) (Math.atan2(-dir.x, dir.z) * MathHelper.DEGREES_PER_RADIAN);
        float slashR = (0.58f + 0.42f * ease) * ev.scale;
        int alpha = MathHelper.clamp((int) (240 * fade), 0, 255);

        matrices.push();
        matrices.translate(ev.to.x - camPos.x, ev.to.y - camPos.y, ev.to.z - camPos.z);
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-yawDeg));

        matrices.push();
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(38.0f));
        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(18.0f));
        drawCrescentSlash(matrices.peek(), vc, slashR, 0.16f * (1.0f - t * 0.35f), r, g, b, alpha);
        matrices.pop();

        matrices.push();
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(-42.0f));
        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-16.0f));
        drawCrescentSlash(matrices.peek(), vc, slashR * 0.90f, 0.14f * (1.0f - t * 0.35f), r, g, b, (int) (alpha * 0.88f));
        matrices.pop();

        matrices.pop();
    }

    private static void drawCrescentSlash(
            MatrixStack.Entry entry,
            VertexConsumer vc,
            float radius,
            float maxWidth,
            int r, int g, int b, int alpha
    ) {
        int segs = 14;
        float startA = -1.22f;
        float endA = 1.22f;
        for (int i = 0; i < segs; i++) {
            float u0 = i / (float) segs;
            float u1 = (i + 1) / (float) segs;
            float a0 = MathHelper.lerp(u0, startA, endA);
            float a1 = MathHelper.lerp(u1, startA, endA);
            float w0 = maxWidth * MathHelper.sin(u0 * MathHelper.PI);
            float w1 = maxWidth * MathHelper.sin(u1 * MathHelper.PI);
            int al0 = MathHelper.clamp((int) (alpha * MathHelper.sin(u0 * MathHelper.PI)), 0, 255);
            int al1 = MathHelper.clamp((int) (alpha * MathHelper.sin(u1 * MathHelper.PI)), 0, 255);

            float c0 = MathHelper.cos(a0), s0 = MathHelper.sin(a0);
            float c1 = MathHelper.cos(a1), s1 = MathHelper.sin(a1);

            // 外缘彩色剑气 + 内缘炽白剑锋（单面微偏移避免 Z-fighting）
            vc.vertex(entry, c0 * (radius - w0), s0 * (radius - w0), 0.004f).color(r, g, b, al0).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, 1f);
            vc.vertex(entry, c1 * (radius - w1), s1 * (radius - w1), 0.004f).color(r, g, b, al1).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, 1f);
            vc.vertex(entry, c1 * radius, s1 * radius, 0.004f).color(255, 255, 255, al1).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, 1f);
            vc.vertex(entry, c0 * radius, s0 * radius, 0.004f).color(255, 255, 255, al0).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, 1f);

            vc.vertex(entry, c0 * radius, s0 * radius, -0.004f).color(255, 255, 255, al0).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, -1f);
            vc.vertex(entry, c1 * radius, s1 * radius, -0.004f).color(255, 255, 255, al1).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, -1f);
            vc.vertex(entry, c1 * (radius - w1), s1 * (radius - w1), -0.004f).color(r, g, b, al1).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, -1f);
            vc.vertex(entry, c0 * (radius - w0), s0 * (radius - w0), -0.004f).color(r, g, b, al0).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, -1f);
        }
    }

    private static void drawSpiritBlade3D(
            MatrixStack.Entry entry,
            VertexConsumer vc,
            float length,
            float halfW,
            int r, int g, int b, int alpha
    ) {
        float backZ = -length * 0.45f;
        float midZ = length * 0.05f;
        float tipZ = length * 0.55f;

        // 水平剑面（朝上单面）
        vc.vertex(entry, 0f, 0.004f, backZ).color(r, g, b, (int) (alpha * 0.45f)).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
        vc.vertex(entry, -halfW, 0.004f, midZ).color(r, g, b, alpha).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
        vc.vertex(entry, 0f, 0.004f, tipZ).color(255, 255, 255, alpha).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
        vc.vertex(entry, halfW, 0.004f, midZ).color(r, g, b, alpha).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);

        // 竖直剑脊（立刃视觉）
        float spineH = halfW * 0.85f;
        vc.vertex(entry, 0.004f, 0f, backZ).color(r, g, b, (int) (alpha * 0.45f)).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 1f, 0f, 0f);
        vc.vertex(entry, 0.004f, -spineH, midZ).color(r, g, b, alpha).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 1f, 0f, 0f);
        vc.vertex(entry, 0.004f, 0f, tipZ).color(255, 255, 255, alpha).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 1f, 0f, 0f);
        vc.vertex(entry, 0.004f, spineH, midZ).color(r, g, b, alpha).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 1f, 0f, 0f);
    }

    private static void drawDiamondShard(
            MatrixStack.Entry entry,
            VertexConsumer vc,
            float halfLen,
            float halfW,
            int r, int g, int b, int alpha
    ) {
        vc.vertex(entry, -halfLen, 0f, 0.003f).color(r, g, b, alpha).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, 1f);
        vc.vertex(entry, 0f, -halfW, 0.003f).color(255, 252, 230, alpha).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, 1f);
        vc.vertex(entry, halfLen, 0f, 0.003f).color(r, g, b, alpha).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, 1f);
        vc.vertex(entry, 0f, halfW, 0.003f).color(255, 252, 230, alpha).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, 1f);
    }

    private static void drawFlatRing(
            MatrixStack.Entry entry,
            VertexConsumer vc,
            float innerR,
            float outerR,
            float y,
            int segs,
            float rot,
            int r, int g, int b, int a
    ) {
        for (int i = 0; i < segs; i++) {
            float a0 = rot + (i / (float) segs) * MathHelper.TAU;
            float a1 = rot + ((i + 1) / (float) segs) * MathHelper.TAU;
            float c0 = MathHelper.cos(a0), s0 = MathHelper.sin(a0);
            float c1 = MathHelper.cos(a1), s1 = MathHelper.sin(a1);

            vc.vertex(entry, c0 * innerR, y, s0 * innerR).color(r, g, b, a).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
            vc.vertex(entry, c1 * innerR, y, s1 * innerR).color(r, g, b, a).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
            vc.vertex(entry, c1 * outerR, y, s1 * outerR).color(r, g, b, a).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
            vc.vertex(entry, c0 * outerR, y, s0 * outerR).color(r, g, b, a).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
        }
    }

    private record VfxEvent(
            int kind,
            Vec3d from,
            Vec3d to,
            float r, float g, float b,
            float scale,
            float durationSec,
            long startNano
    ) {
    }
}

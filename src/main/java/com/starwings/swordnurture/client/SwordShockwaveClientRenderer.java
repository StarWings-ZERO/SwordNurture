package com.starwings.swordnurture.client;

import com.starwings.swordnurture.network.SwordShockwavePayload;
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
 * 灵威冲击波 3D 绘制圆环渲染器（不使用原版粒子，纯几何绘制修仙灵威圆环扩散）。
 */
public class SwordShockwaveClientRenderer {
    private static final Identifier WHITE_TEX = Identifier.ofVanilla("textures/misc/white.png");
    private static final float DURATION_SEC = 0.58f;
    private static final List<ShockwaveInstance> ACTIVE = new ArrayList<>();

    public static void register() {
        WorldRenderEvents.LAST.register(SwordShockwaveClientRenderer::onWorldRenderLast);
    }

    public static void spawnShockwave(SwordShockwavePayload payload) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.world == null) {
            return;
        }
        ACTIVE.add(new ShockwaveInstance(payload.x(), payload.y(), payload.z(), payload.maxRadius()));
    }

    private static void onWorldRenderLast(WorldRenderContext context) {
        if (ACTIVE.isEmpty()) {
            return;
        }
        float frameTicks = context.tickCounter().getLastFrameDuration();
        float deltaSec = MathHelper.clamp(frameTicks * 0.05f, 0.0f, 0.1f);

        Iterator<ShockwaveInstance> it = ACTIVE.iterator();
        while (it.hasNext()) {
            ShockwaveInstance wave = it.next();
            wave.ageSec += deltaSec;
            if (wave.ageSec >= DURATION_SEC) {
                it.remove();
            }
        }
        if (ACTIVE.isEmpty()) {
            return;
        }

        MinecraftClient client = MinecraftClient.getInstance();
        MatrixStack matrices = context.matrixStack();
        VertexConsumerProvider consumers = context.consumers();
        if (client.world == null || matrices == null || consumers == null) {
            return;
        }

        Camera camera = context.camera();
        Vec3d camPos = camera.getPos();
        VertexConsumer vc = consumers.getBuffer(RenderLayer.getEntityTranslucent(WHITE_TEX, false));

        for (ShockwaveInstance wave : ACTIVE) {
            double relX = wave.x - camPos.x;
            double relY = wave.y - camPos.y;
            double relZ = wave.z - camPos.z;
            if (relX * relX + relY * relY + relZ * relZ > 64.0 * 64.0) {
                continue;
            }

            float t = MathHelper.clamp(wave.ageSec / DURATION_SEC, 0.0f, 1.0f);
            float easeOut = 1.0f - (1.0f - t) * (1.0f - t) * (1.0f - t);
            float fade = t < 0.08f
                    ? MathHelper.lerp(t / 0.08f, 0.60f, 1.0f)
                    : MathHelper.clamp((1.0f - t) / 0.92f, 0.0f, 1.0f);

            // 主灵威外圆环：金青光晕疾速向外震荡扩散
            float outerR = MathHelper.lerp(easeOut, 0.55f, wave.maxRadius);
            float outerThick = MathHelper.lerp(t, 0.42f, 0.08f);
            int outerAlpha = MathHelper.clamp((int) (225.0f * fade), 0, 255);

            // 副清灵内环：略滞后于主波的青金护体余韵
            float innerT = MathHelper.clamp((t - 0.08f) / 0.92f, 0.0f, 1.0f);
            float innerEase = 1.0f - (1.0f - innerT) * (1.0f - innerT);
            float innerR = MathHelper.lerp(innerEase, 0.35f, wave.maxRadius * 0.76f);
            float innerThick = MathHelper.lerp(innerT, 0.24f, 0.05f);
            int innerAlpha = MathHelper.clamp((int) (185.0f * (1.0f - innerT)), 0, 255);

            matrices.push();
            matrices.translate(relX, relY + 0.06, relZ);

            if (outerAlpha > 2) {
                drawArc(matrices.peek(), vc, Math.max(0.05f, outerR - outerThick), outerR,
                        0.0f, MathHelper.TAU, 64, 255, 224, 108, outerAlpha);

                // 八道顺旋剑气断弧外缘
                matrices.push();
                matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(t * 72.0f));
                for (int i = 0; i < 8; i++) {
                    float a = i * (MathHelper.TAU / 8.0f);
                    drawArc(matrices.peek(), vc, outerR + 0.06f, outerR + 0.14f,
                            a - 0.17f, a + 0.17f, 6, 135, 240, 255, (int) (outerAlpha * 0.85f));
                }
                matrices.pop();
            }

            if (innerAlpha > 2 && innerT > 0.0f) {
                drawArc(matrices.peek(), vc, Math.max(0.05f, innerR - innerThick), innerR,
                        0.0f, MathHelper.TAU, 56, 115, 235, 255, innerAlpha);
            }

            // 腰际高度护体光环，确保第一人称也能直观看到环形灵威波
            if (outerAlpha > 4) {
                float haloR = MathHelper.lerp(easeOut, 0.65f, wave.maxRadius * 0.86f);
                matrices.push();
                matrices.translate(0.0, 0.88, 0.0);
                drawArc(matrices.peek(), vc, Math.max(0.05f, haloR - 0.10f), haloR,
                        0.0f, MathHelper.TAU, 56, 255, 238, 155, (int) (outerAlpha * 0.62f));
                matrices.pop();
            }

            matrices.pop();
        }

        if (consumers instanceof VertexConsumerProvider.Immediate immediate) {
            immediate.draw();
        }
    }

    private static void drawArc(
            MatrixStack.Entry entry,
            VertexConsumer vc,
            float innerR,
            float outerR,
            float startAngle,
            float endAngle,
            int segments,
            int r,
            int g,
            int b,
            int a
    ) {
        int light = LightmapTextureManager.MAX_LIGHT_COORDINATE;
        for (int i = 0; i < segments; i++) {
            float a0 = MathHelper.lerp((float) i / segments, startAngle, endAngle);
            float a1 = MathHelper.lerp((float) (i + 1) / segments, startAngle, endAngle);
            float c0 = MathHelper.cos(a0);
            float s0 = MathHelper.sin(a0);
            float c1 = MathHelper.cos(a1);
            float s1 = MathHelper.sin(a1);

            vc.vertex(entry, c0 * innerR, 0f, s0 * innerR).color(r, g, b, a).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, 0f, 1f, 0f);
            vc.vertex(entry, c0 * outerR, 0f, s0 * outerR).color(r, g, b, a).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, 0f, 1f, 0f);
            vc.vertex(entry, c1 * outerR, 0f, s1 * outerR).color(r, g, b, a).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, 0f, 1f, 0f);
            vc.vertex(entry, c1 * innerR, 0f, s1 * innerR).color(r, g, b, a).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, 0f, 1f, 0f);
        }
    }

    private static class ShockwaveInstance {
        final double x;
        final double y;
        final double z;
        final float maxRadius;
        float ageSec;

        ShockwaveInstance(double x, double y, double z, float maxRadius) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.maxRadius = maxRadius;
            this.ageSec = 0.0f;
        }
    }
}

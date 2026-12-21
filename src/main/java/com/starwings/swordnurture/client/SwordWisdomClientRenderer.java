package com.starwings.swordnurture.client;

import com.starwings.swordnurture.network.SwordWisdomPayload;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * 「灵智」3D 原地悬浮金色半透明传音文字渲染器：
 * <ul>
 *     <li>传音到达瞬间在当前世界坐标定格生成，不再随玩家移动或转头而跟随，保留在原地缓缓浮升淡隐。</li>
 *     <li>无纸卷背景框，纯以悬浮金色半透明书法文字呈现在 3D 世界空间中。</li>
 * </ul>
 */
public class SwordWisdomClientRenderer {
    private static final int MAX_LIGHT = LightmapTextureManager.MAX_LIGHT_COORDINATE;
    private static final int MAX_ENTRIES = 3;

    private static final List<WhisperEntry> ENTRIES = new ArrayList<>();

    public static void register() {
        WorldRenderEvents.LAST.register(SwordWisdomClientRenderer::onWorldRenderLast);
    }

    public static void showWhisper(SwordWisdomPayload payload) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null || client.world == null) {
            return;
        }
        client.player.playSound(SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, 0.26f, payload.urgent() ? 1.72f : 1.42f);

        Camera camera = client.gameRenderer.getCamera();
        Vec3d camPos = camera.getPos();
        Vector3f fwd = new Vector3f(camera.getHorizontalPlane());
        Vector3f up = new Vector3f(camera.getVerticalPlane());
        Vector3f right = new Vector3f(fwd).cross(up).normalize();

        // 若近期已有一条相近位置传音，稍微错开初始高度避免文字重叠
        float stackLift = 0.0f;
        for (WhisperEntry existing : ENTRIES) {
            if (existing.ageSec < 1.2f) {
                stackLift += 0.14f;
            }
        }

        double distFwd = 1.55;
        double offRight = -0.36;
        double offUp = 0.10 + Math.min(0.28, stackLift);

        double worldX = camPos.x + fwd.x * distFwd + right.x * offRight + up.x * offUp;
        double worldY = camPos.y + fwd.y * distFwd + right.y * offRight + up.y * offUp;
        double worldZ = camPos.z + fwd.z * distFwd + right.z * offRight + up.z * offUp;

        String header = "【" + payload.swordName() + " · " + payload.temperament() + "】";
        float duration = payload.urgent() ? 4.4f : 3.6f;

        ENTRIES.add(0, new WhisperEntry(header, payload.message(), payload.urgent(), worldX, worldY, worldZ, duration));
        while (ENTRIES.size() > MAX_ENTRIES) {
            ENTRIES.remove(ENTRIES.size() - 1);
        }
    }

    private static void onWorldRenderLast(WorldRenderContext context) {
        if (ENTRIES.isEmpty()) {
            return;
        }
        float frameTicks = context.tickCounter().getLastFrameDuration();
        float deltaSec = MathHelper.clamp(frameTicks * 0.05f, 0.0f, 0.1f);

        Iterator<WhisperEntry> it = ENTRIES.iterator();
        while (it.hasNext()) {
            WhisperEntry entry = it.next();
            entry.ageSec += deltaSec;
            if (entry.ageSec >= entry.totalSec) {
                it.remove();
            }
        }
        if (ENTRIES.isEmpty()) {
            return;
        }

        MinecraftClient client = MinecraftClient.getInstance();
        MatrixStack matrices = context.matrixStack();
        VertexConsumerProvider consumers = context.consumers();
        if (client.player == null || client.world == null || client.currentScreen != null
                || matrices == null || consumers == null) {
            return;
        }

        Camera camera = context.camera();
        Vec3d camPos = camera.getPos();
        TextRenderer textRenderer = client.textRenderer;

        for (WhisperEntry item : ENTRIES) {
            float alpha = computeAlpha(item);
            if (alpha <= 0.04f) {
                continue;
            }

            // 停留在生成时的世界坐标原地，仅随时间极其轻柔地上浮消散，不跟随玩家
            double relX = item.worldX - camPos.x;
            double relY = (item.worldY + item.ageSec * 0.05) - camPos.y;
            double relZ = item.worldZ - camPos.z;
            if (relX * relX + relY * relY + relZ * relZ > 1024.0) {
                continue;
            }

            float enterT = MathHelper.clamp(item.ageSec / 0.22f, 0.0f, 1.0f);
            float enterEase = 1.0f - (1.0f - enterT) * (1.0f - enterT);
            float scale = MathHelper.lerp(enterEase, 0.82f, 1.0f);

            int alphaBits = MathHelper.clamp((int) (alpha * 215.0f), 8, 255) << 24;
            int headerColor = alphaBits | (item.urgent ? 0xFFB454 : 0xF5D076);
            int msgColor = alphaBits | (item.urgent ? 0xFFD966 : 0xFFE993);

            matrices.push();
            matrices.translate(relX, relY, relZ);
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(180.0f - camera.getYaw()));
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-camera.getPitch()));
            matrices.scale(scale, scale, scale);

            matrices.push();
            matrices.scale(0.0048f, -0.0048f, 0.0048f);
            textRenderer.draw(
                    item.header,
                    -textRenderer.getWidth(item.header) * 0.5f,
                    -11.0f,
                    headerColor,
                    true,
                    matrices.peek().getPositionMatrix(),
                    consumers,
                    TextRenderer.TextLayerType.NORMAL,
                    0,
                    MAX_LIGHT
            );
            matrices.pop();

            matrices.push();
            matrices.scale(0.0062f, -0.0062f, 0.0062f);
            textRenderer.draw(
                    item.message,
                    -textRenderer.getWidth(item.message) * 0.5f,
                    1.0f,
                    msgColor,
                    true,
                    matrices.peek().getPositionMatrix(),
                    consumers,
                    TextRenderer.TextLayerType.NORMAL,
                    0,
                    MAX_LIGHT
            );
            matrices.pop();

            matrices.pop();
        }

        if (consumers instanceof VertexConsumerProvider.Immediate immediate) {
            immediate.draw();
        }
    }

    private static float computeAlpha(WhisperEntry item) {
        if (item.ageSec < 0.25f) {
            return MathHelper.clamp(item.ageSec / 0.25f, 0.0f, 1.0f);
        }
        float remaining = item.totalSec - item.ageSec;
        if (remaining < 0.70f) {
            return MathHelper.clamp(remaining / 0.70f, 0.0f, 1.0f);
        }
        return 1.0f;
    }

    private static class WhisperEntry {
        final String header;
        final String message;
        final boolean urgent;
        final double worldX;
        final double worldY;
        final double worldZ;
        final float totalSec;
        float ageSec = 0.0f;

        WhisperEntry(
                String header,
                String message,
                boolean urgent,
                double worldX,
                double worldY,
                double worldZ,
                float totalSec
        ) {
            this.header = header;
            this.message = message;
            this.urgent = urgent;
            this.worldX = worldX;
            this.worldY = worldY;
            this.worldZ = worldZ;
            this.totalSec = totalSec;
        }
    }
}

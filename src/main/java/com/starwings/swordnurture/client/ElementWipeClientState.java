package com.starwings.swordnurture.client;

import com.starwings.swordnurture.network.SyncElementWipePayload;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.util.math.MathHelper;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * 客户端「左手抚过剑刃」属性启封仪式动作状态表：
 * 使用纳秒级高精度时间差推进，确保第一人称与第三人称动画全程满帧顺滑无卡顿。
 */
public class ElementWipeClientState {
    private static final Map<Integer, WipeAnim> ACTIVE = new HashMap<>();
    public static boolean renderingFirstPersonArm = false;

    public static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.world == null) {
                ACTIVE.clear();
                return;
            }
            long now = System.nanoTime();
            Iterator<Map.Entry<Integer, WipeAnim>> it = ACTIVE.entrySet().iterator();
            while (it.hasNext()) {
                WipeAnim anim = it.next().getValue();
                if (now - anim.startNano >= anim.durationNano) {
                    it.remove();
                }
            }
        });
    }

    public static void startWipe(SyncElementWipePayload payload) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.world == null) {
            return;
        }
        long durationNano = Math.max(1, payload.durationTicks()) * 50_000_000L;
        ACTIVE.put(
                payload.entityId(),
                new WipeAnim(payload.elementId(), payload.patrolMode(), System.nanoTime(), durationNano)
        );
        if (client.world.getEntityById(payload.entityId()) instanceof AbstractClientPlayerEntity acp) {
            ElementWipeAnimator.startWipe(acp, payload.patrolMode(), payload.durationTicks());
        }
    }

    public static boolean isWiping(int entityId) {
        return getProgress(entityId) >= 0.0f;
    }

    public static boolean isPatrolMode(int entityId) {
        WipeAnim anim = ACTIVE.get(entityId);
        return anim != null && anim.patrolMode;
    }

    public static String getElementId(int entityId) {
        WipeAnim anim = ACTIVE.get(entityId);
        return anim != null ? anim.elementId : "";
    }

    public static float getProgress(int entityId) {
        WipeAnim anim = ACTIVE.get(entityId);
        if (anim == null) {
            return -1.0f;
        }
        double elapsed = (double) (System.nanoTime() - anim.startNano) / (double) anim.durationNano;
        if (elapsed >= 1.0) {
            return -1.0f;
        }
        return MathHelper.clamp((float) elapsed, 0.0f, 1.0f);
    }

    public static float getProgress(int entityId, float tickDelta) {
        return getProgress(entityId);
    }

    /**
     * 计算左手自剑格顺剑刃抚至剑尖的渐亮进度（0.0 -> 1.0）。
     * 未处于抹刃动画中时返回 -1.0f。
     */
    public static float getWipeReveal(int entityId) {
        float t = getProgress(entityId);
        if (t < 0.0f) {
            return -1.0f;
        }
        float wipeT = MathHelper.clamp((t - 0.14f) / 0.70f, 0.0f, 1.0f);
        return wipeT * wipeT * (3.0f - 2.0f * wipeT);
    }

    private static class WipeAnim {
        final String elementId;
        final boolean patrolMode;
        final long startNano;
        final long durationNano;

        WipeAnim(String elementId, boolean patrolMode, long startNano, long durationNano) {
            this.elementId = elementId;
            this.patrolMode = patrolMode;
            this.startNano = startNano;
            this.durationNano = durationNano;
        }
    }
}

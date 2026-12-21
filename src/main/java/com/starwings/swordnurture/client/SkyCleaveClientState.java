package com.starwings.swordnurture.client;

import com.starwings.swordnurture.network.SyncSkyCleaveStatePayload;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.option.Perspective;
import net.minecraft.util.math.MathHelper;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * 客户端「裂穹一剑」蓄势状态表：
 * <ul>
 *     <li>驱动凌空拔升、超缓慢悬停微调移动、强制第三人称右越肩视角切换与恢复、第一/三人称剑姿与三维预瞄插值。</li>
 * </ul>
 */
public class SkyCleaveClientState {
    private static final Map<Integer, ChargeInfo> ACTIVE = new HashMap<>();
    private static boolean rightClickHoldLocked = false;
    private static Perspective savedPerspective = null;
    private static long releaseCameraUntilNano = 0L;
    private static float shoulderCameraBlend = 0.0f;

    public static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.world == null) {
                ACTIVE.clear();
                SkyCleaveVfxController.clear();
                SkyCleaveWorldVfx.clear();
                rightClickHoldLocked = false;
                releaseCameraUntilNano = 0L;
                shoulderCameraBlend = 0.0f;
                if (savedPerspective != null) {
                    client.options.setPerspective(savedPerspective);
                    savedPerspective = null;
                }
                return;
            }
            if (!client.options.useKey.isPressed()) {
                rightClickHoldLocked = false;
            }
            long now = System.nanoTime();
            Iterator<Map.Entry<Integer, ChargeInfo>> it = ACTIVE.entrySet().iterator();
            while (it.hasNext()) {
                ChargeInfo info = it.next().getValue();
                double elapsedSec = (now - info.startNano) / 1_000_000_000.0;
                if (elapsedSec > (info.maxHoldTicks + 10) * 0.05) {
                    it.remove();
                    continue;
                }
                float targetAngle = info.vertical ? 90.0f : 0.0f;
                info.visualRollDeg = MathHelper.lerp(0.32f, info.visualRollDeg, targetAngle);
            }

            boolean camActive = isLocalPlayerCharging() || now < releaseCameraUntilNano;
            if (camActive) {
                if (savedPerspective == null) {
                    savedPerspective = client.options.getPerspective();
                }
                if (client.options.getPerspective() != Perspective.THIRD_PERSON_BACK) {
                    client.options.setPerspective(Perspective.THIRD_PERSON_BACK);
                }
                shoulderCameraBlend = MathHelper.lerp(0.36f, shoulderCameraBlend, 1.0f);
            } else {
                if (savedPerspective != null) {
                    client.options.setPerspective(savedPerspective);
                    savedPerspective = null;
                }
                shoulderCameraBlend = 0.0f;
            }
            for (AbstractClientPlayerEntity worldPlayer : client.world.getPlayers()) {
                boolean charging = isCharging(worldPlayer.getId());
                SkyCleaveAnimator.syncChargeState(
                        worldPlayer,
                        charging,
                        isVertical(worldPlayer.getId())
                );
                if (charging || SkyCleaveAnimator.isPlaying(worldPlayer)) {
                    worldPlayer.bodyYaw = worldPlayer.getYaw();
                    worldPlayer.prevBodyYaw = worldPlayer.prevYaw;
                }
            }
        });

        WorldRenderEvents.START.register(context -> {
            MinecraftClient client = MinecraftClient.getInstance();
            if (client.world == null) {
                return;
            }
            for (AbstractClientPlayerEntity worldPlayer : client.world.getPlayers()) {
                if (isCharging(worldPlayer.getId()) || SkyCleaveAnimator.isPlaying(worldPlayer)) {
                    // 蓄力及释放期间让身体朝向实时锁定准星航向，消除左右转头时与巨大剑魄虚影的滞后脱节
                    worldPlayer.bodyYaw = worldPlayer.getYaw();
                    worldPlayer.prevBodyYaw = worldPlayer.prevYaw;
                }
            }
        });
    }

    /**
     * 释放剑气波时延长右越肩视角至顿帧与挥斩收剑（0.76 秒）再恢复原视角。
     */
    public static void onLocalWaveLaunched() {
        releaseCameraUntilNano = System.nanoTime() + 760_000_000L;
    }

    public static boolean isOverShoulderCameraActive() {
        return isLocalPlayerCharging() || System.nanoTime() < releaseCameraUntilNano;
    }

    public static float getShoulderCameraBlend() {
        return shoulderCameraBlend;
    }

    /**
     * 右键按下边沿锁：防止单次点击或略微长按在多个 Tick 内重复触发横/纵切换。
     */
    public static boolean tryConsumeRightClickToggle() {
        if (rightClickHoldLocked) {
            return false;
        }
        rightClickHoldLocked = true;
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player != null) {
            ChargeInfo info = ACTIVE.get(client.player.getId());
            if (info != null) {
                info.vertical = !info.vertical;
            }
        }
        return true;
    }

    public static void onSyncState(SyncSkyCleaveStatePayload payload) {
        MinecraftClient client = MinecraftClient.getInstance();
        boolean isLocal = client.player != null && payload.entityId() == client.player.getId();
        if (!payload.active()) {
            ChargeInfo removed = ACTIVE.remove(payload.entityId());
            if (client.world != null && client.world.getEntityById(payload.entityId()) instanceof AbstractClientPlayerEntity acp) {
                SkyCleaveAnimator.syncChargeState(acp, false, false);
            }
            if (isLocal && removed != null && System.nanoTime() >= releaseCameraUntilNano) {
                // 留出短暂衔接缓冲，避免 SyncSkyCleaveState 与 SkyCleaveWavePayload 跨帧到达时视角闪烁
                releaseCameraUntilNano = System.nanoTime() + 150_000_000L;
            }
            return;
        }
        if (isLocal && savedPerspective == null) {
            savedPerspective = client.options.getPerspective();
            client.options.setPerspective(Perspective.THIRD_PERSON_BACK);
        }
        ChargeInfo existing = ACTIVE.get(payload.entityId());
        if (existing != null) {
            existing.vertical = payload.vertical();
            existing.r = payload.r();
            existing.g = payload.g();
            existing.b = payload.b();
        } else {
            ACTIVE.put(payload.entityId(), new ChargeInfo(
                    payload.vertical(),
                    System.nanoTime(),
                    Math.max(0, payload.ascendTicks()),
                    Math.max(1, payload.fullChargeTicks()),
                    Math.max(20, payload.maxHoldTicks()),
                    payload.r(), payload.g(), payload.b()
            ));
        }
        if (client.world != null && client.world.getEntityById(payload.entityId()) instanceof AbstractClientPlayerEntity acp) {
            SkyCleaveAnimator.syncChargeState(acp, true, payload.vertical());
        }
    }

    public static boolean isCharging(int entityId) {
        return ACTIVE.containsKey(entityId);
    }

    public static boolean isLocalPlayerCharging() {
        MinecraftClient client = MinecraftClient.getInstance();
        return client.player != null && isCharging(client.player.getId());
    }

    public static boolean isVertical(int entityId) {
        ChargeInfo info = ACTIVE.get(entityId);
        return info != null && info.vertical;
    }

    public static float getVisualRollDeg(int entityId) {
        ChargeInfo info = ACTIVE.get(entityId);
        return info != null ? info.visualRollDeg : 0.0f;
    }

    public static float getElapsedTicks(int entityId) {
        ChargeInfo info = ACTIVE.get(entityId);
        if (info == null) {
            return -1.0f;
        }
        return (float) ((System.nanoTime() - info.startNano) / 50_000_000.0);
    }

    public static float getChargeRatio(int entityId) {
        ChargeInfo info = ACTIVE.get(entityId);
        if (info == null) {
            return 0.0f;
        }
        float elapsedTicks = (float) ((System.nanoTime() - info.startNano) / 50_000_000.0);
        return MathHelper.clamp(elapsedTicks / info.fullChargeTicks, 0.0f, 1.0f);
    }

    public static int getAscendTicks(int entityId) {
        ChargeInfo info = ACTIVE.get(entityId);
        return info != null ? info.ascendTicks : 11;
    }

    public static Map<Integer, ChargeInfo> getAllActive() {
        return ACTIVE;
    }

    public static class ChargeInfo {
        public boolean vertical;
        public final long startNano;
        public final int ascendTicks;
        public final int fullChargeTicks;
        public final int maxHoldTicks;
        public float r;
        public float g;
        public float b;
        public float visualRollDeg;

        ChargeInfo(
                boolean vertical,
                long startNano,
                int ascendTicks,
                int fullChargeTicks,
                int maxHoldTicks,
                float r,
                float g,
                float b
        ) {
            this.vertical = vertical;
            this.startNano = startNano;
            this.ascendTicks = ascendTicks;
            this.fullChargeTicks = fullChargeTicks;
            this.maxHoldTicks = maxHoldTicks;
            this.r = r;
            this.g = g;
            this.b = b;
            this.visualRollDeg = vertical ? 90.0f : 0.0f;
        }
    }
}

package com.starwings.swordnurture.client;

import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * 「裂穹一剑」镜头与视效时间轴控制器（第一阶段：顿帧 + FOV 顿挫 + 两段式带 Roll 镜头震动）：
 * <ul>
 *     <li>{@code 0.00 ~ 0.10 s}：局部顿帧凝滞，画面 FOV 瞬时收紧制造极强张力；</li>
 *     <li>{@code 0.10 ~ 0.26 s}：解冻爆发 + 第一段高频锐震（Pitch / Yaw 为主，表现剑锋锋利）；</li>
 *     <li>{@code 0.28 ~ 1.50 s}：第二段低频沉重余震（重点叠加 Roll 滚转倾角，按距离衰减并平滑归零）。</li>
 * </ul>
 */
public final class SkyCleaveVfxController {
    public static final float HITSTOP_SEC = 0.10f;
    private static final float STAGE1_START_SEC = 0.10f;
    private static final float STAGE1_DURATION_SEC = 0.16f;
    private static final float STAGE2_START_SEC = 0.26f;
    private static final float STAGE2_DURATION_SEC = 1.24f;
    private static final float TOTAL_VFX_SEC = 1.55f;
    private static final double MAX_SHAKE_RANGE = 160.0;

    private static final List<VfxEvent> ACTIVE_EVENTS = new ArrayList<>();

    private SkyCleaveVfxController() {
    }

    public static void clear() {
        ACTIVE_EVENTS.clear();
    }

    public static void onWaveLaunched(Vec3d origin, Vec3d aimDir, boolean vertical, int ownerEntityId) {
        long now = System.nanoTime();
        pruneExpired(now);
        float seed = (float) ((now & 0xFFFFL) * 0.0001);
        ACTIVE_EVENTS.add(new VfxEvent(origin, aimDir, vertical, ownerEntityId, now, seed));
    }

    /**
     * 采样当前帧叠加在相机上的震动角度偏移，返回 {@code float[]{yawDeg, pitchDeg, rollDeg}}。
     */
    public static float[] sampleCameraShake(Entity focusedEntity) {
        if (ACTIVE_EVENTS.isEmpty() || focusedEntity == null) {
            return null;
        }
        long now = System.nanoTime();
        pruneExpired(now);
        if (ACTIVE_EVENTS.isEmpty()) {
            return null;
        }

        Vec3d camEntityPos = focusedEntity.getPos();
        float totalYaw = 0.0f;
        float totalPitch = 0.0f;
        float totalRoll = 0.0f;

        for (VfxEvent ev : ACTIVE_EVENTS) {
            float t = (float) ((now - ev.startNano) / 1_000_000_000.0);
            if (t < 0.0f || t > TOTAL_VFX_SEC) {
                continue;
            }

            double dist = camEntityPos.distanceTo(ev.origin);
            if (dist >= MAX_SHAKE_RANGE) {
                continue;
            }
            float linearAtten = MathHelper.clamp(1.0f - (float) (dist / MAX_SHAKE_RANGE), 0.0f, 1.0f);
            float distAtten = linearAtten * (0.35f + 0.65f * linearAtten);

            // 1. 顿帧期微幅蓄势颤振（0 ~ 0.10 s）
            if (t < HITSTOP_SEC) {
                float buzz = MathHelper.sin(t * 190.0f + ev.seed);
                totalPitch += buzz * 0.18f * distAtten;
                totalYaw += MathHelper.cos(t * 230.0f + ev.seed) * 0.16f * distAtten;
                continue;
            }

            // 2. 第一段：解冻锐震（0.10 ~ 0.26 s，高频小幅快衰减，表现“利刃斩裂”）
            if (t >= STAGE1_START_SEC && t <= STAGE1_START_SEC + STAGE1_DURATION_SEC) {
                float u = (t - STAGE1_START_SEC) / STAGE1_DURATION_SEC;
                float env1 = (1.0f - u) * (1.0f - u) * distAtten;
                float s1 = MathHelper.sin(t * 175.0f + ev.seed) + 0.45f * MathHelper.sin(t * 290.0f + ev.seed * 1.7f);
                float c1 = MathHelper.cos(t * 155.0f + ev.seed * 1.3f) + 0.45f * MathHelper.cos(t * 265.0f);
                float axisBiasPitch = ev.vertical ? 1.25f : 0.72f;
                float axisBiasYaw = ev.vertical ? 0.70f : 1.25f;
                totalPitch += s1 * 1.45f * axisBiasPitch * env1;
                totalYaw += c1 * 1.25f * axisBiasYaw * env1;
                totalRoll += MathHelper.sin(t * 135.0f + ev.seed * 0.7f) * (ev.vertical ? 0.95f : 1.65f) * env1;
            }

            // 3. 第二段：沉重余震（0.26 ~ 1.50 s，低频大滚转缓衰减，表现“大地倾覆震颤”）
            if (t >= STAGE2_START_SEC && t <= STAGE2_START_SEC + STAGE2_DURATION_SEC) {
                float v = (t - STAGE2_START_SEC) / STAGE2_DURATION_SEC;
                float fadeIn = MathHelper.clamp(v / 0.08f, 0.0f, 1.0f);
                float env2 = fadeIn * (float) Math.pow(1.0f - v, 1.65) * distAtten;

                float lowPitch = 0.70f * MathHelper.sin(t * 29.0f + ev.seed)
                        + 0.30f * MathHelper.sin(t * 47.0f + ev.seed * 2.1f);
                float lowYaw = 0.68f * MathHelper.cos(t * 23.0f + ev.seed * 1.4f)
                        + 0.32f * MathHelper.sin(t * 41.0f + ev.seed * 0.9f);
                float heavyRoll = 0.74f * MathHelper.sin(t * 18.5f + ev.seed * 0.6f)
                        + 0.26f * MathHelper.cos(t * 31.0f + ev.seed * 1.8f);

                totalPitch += lowPitch * 1.95f * env2;
                totalYaw += lowYaw * 1.35f * env2;
                totalRoll += heavyRoll * 3.85f * env2;
            }
        }

        if (Math.abs(totalYaw) < 0.001f && Math.abs(totalPitch) < 0.001f && Math.abs(totalRoll) < 0.001f) {
            return null;
        }
        return new float[]{
                MathHelper.clamp(totalYaw, -8.0f, 8.0f),
                MathHelper.clamp(totalPitch, -8.0f, 8.0f),
                MathHelper.clamp(totalRoll, -9.0f, 9.0f)
        };
    }

    /**
     * 顿帧期间 FOV 瞬时收紧、解冻瞬间回弹外扩的动态视角张力（度）。
     */
    public static double getFovDelta() {
        if (ACTIVE_EVENTS.isEmpty()) {
            return 0.0;
        }
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null) {
            return 0.0;
        }
        long now = System.nanoTime();
        pruneExpired(now);

        double maxDelta = 0.0;
        Vec3d playerPos = client.player.getPos();
        for (VfxEvent ev : ACTIVE_EVENTS) {
            float t = (float) ((now - ev.startNano) / 1_000_000_000.0);
            if (t < 0.0f || t > 0.34f) {
                continue;
            }
            double dist = playerPos.distanceTo(ev.origin);
            if (dist >= MAX_SHAKE_RANGE) {
                continue;
            }
            float atten = MathHelper.clamp(1.0f - (float) (dist / MAX_SHAKE_RANGE), 0.0f, 1.0f);
            atten *= atten;

            double delta;
            if (t < HITSTOP_SEC) {
                float u = MathHelper.clamp(t / 0.035f, 0.0f, 1.0f);
                delta = -5.5 * (u * u * (3.0f - 2.0f * u));
            } else {
                float u = MathHelper.clamp((t - HITSTOP_SEC) / 0.22f, 0.0f, 1.0f);
                // 由 -5.5° 快速越过 0° 回弹至 +3.6° 后归零
                delta = MathHelper.sin(u * MathHelper.PI) * 3.6 - (1.0 - u) * (1.0 - u) * 5.5;
            }
            delta *= atten;
            if (Math.abs(delta) > Math.abs(maxDelta)) {
                maxDelta = delta;
            }
        }
        return maxDelta;
    }

    private static void pruneExpired(long nowNano) {
        Iterator<VfxEvent> it = ACTIVE_EVENTS.iterator();
        while (it.hasNext()) {
            double ageSec = (nowNano - it.next().startNano) / 1_000_000_000.0;
            if (ageSec > TOTAL_VFX_SEC + 0.1) {
                it.remove();
            }
        }
    }

    private record VfxEvent(
            Vec3d origin,
            Vec3d aimDir,
            boolean vertical,
            int ownerEntityId,
            long startNano,
            float seed
    ) {
    }
}

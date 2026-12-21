package com.starwings.swordnurture.client;

import com.starwings.swordnurture.network.SyncBloodArtsStatePayload;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.Collection;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 客户端缓存所有附近玩家的血魔系实时状态（煞气层数、共生血契、血海修罗领域），
 * 驱动 3D 特效渲染器、轮盘状态文案与阵法内血红色雾气。
 */
public final class BloodArtsClientState {
    private static final Map<Integer, PlayerBloodState> STATES = new ConcurrentHashMap<>();

    private BloodArtsClientState() {
    }

    public static void register() {
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> STATES.clear());
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.world == null) {
                STATES.clear();
                return;
            }
            for (PlayerBloodState st : STATES.values()) {
                if (st.domainActive && st.domainRemainingTicks > 0) {
                    st.domainRemainingTicks--;
                }
            }
        });
    }

    public static void onSyncState(SyncBloodArtsStatePayload payload) {
        PlayerBloodState existing = STATES.get(payload.playerEntityId());
        boolean wasDomain = existing != null && existing.domainActive;

        if (payload.auraStacks() <= 0 && !payload.symbiosisActive() && !payload.domainActive()) {
            if (wasDomain) {
                // 血海修罗刚结束：保留坐标与半径进入 1.15 秒平滑消散过渡，不瞬间硬切消失
                existing.auraStacks = 0;
                existing.symbiosisActive = false;
                existing.symbiosisRealm = 0;
                existing.domainActive = false;
                existing.domainRemainingTicks = 0;
                existing.domainFadingOut = true;
                existing.domainFadeOutStartNano = System.nanoTime();
                return;
            }
            if (existing != null && existing.domainFadingOut) {
                existing.auraStacks = 0;
                existing.symbiosisActive = false;
                existing.symbiosisRealm = 0;
                return;
            }
            STATES.remove(payload.playerEntityId());
            return;
        }

        PlayerBloodState st = STATES.computeIfAbsent(payload.playerEntityId(), id -> new PlayerBloodState(id));
        st.auraStacks = payload.auraStacks();
        st.symbiosisActive = payload.symbiosisActive();
        st.symbiosisRealm = payload.symbiosisRealm();

        if (payload.domainActive()) {
            st.domainActive = true;
            st.domainFadingOut = false;
            st.domainX = payload.domainX();
            st.domainY = payload.domainY();
            st.domainZ = payload.domainZ();
            st.domainRadius = payload.domainRadius();
            st.domainRemainingTicks = payload.domainRemainingTicks();
            st.domainMaxTicks = Math.max(1, payload.domainMaxTicks());
            if (!wasDomain) {
                st.domainStartNano = System.nanoTime();
            }
        } else if (wasDomain) {
            st.domainActive = false;
            st.domainRemainingTicks = 0;
            st.domainFadingOut = true;
            st.domainFadeOutStartNano = System.nanoTime();
        }
    }

    public static Collection<PlayerBloodState> getAllStates() {
        return STATES.values();
    }

    public static PlayerBloodState getState(int playerEntityId) {
        return STATES.get(playerEntityId);
    }

    public static boolean isLocalSymbiosisActive() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null) return false;
        PlayerBloodState st = STATES.get(mc.player.getId());
        return st != null && st.symbiosisActive;
    }

    public static boolean isLocalCrimsonDomainActive() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null) return false;
        PlayerBloodState st = STATES.get(mc.player.getId());
        return st != null && st.domainActive;
    }

    /**
     * 计算指定相机位置当前所处的「血海修罗」血红雾气浓度（0.0 ~ 1.0），
     * 在阵法半径内稳定满载，边缘 5 格与开启/收阵前后 0.6 秒平滑过渡。
     */
    public static float getLocalCrimsonFogStrength(Vec3d cameraPos) {
        if (STATES.isEmpty() || cameraPos == null) {
            return 0.0f;
        }
        long now = System.nanoTime();
        float maxStrength = 0.0f;
        for (PlayerBloodState st : STATES.values()) {
            float timeAlpha = st.getDomainAlpha(now);
            if (timeAlpha <= 0.005f) {
                continue;
            }
            double dx = cameraPos.x - st.domainX;
            double dz = cameraPos.z - st.domainZ;
            double dy = cameraPos.y - st.domainY;
            if (dy < -12.0 || dy > 26.0) {
                continue;
            }
            double horizDist = Math.hypot(dx, dz);
            double r = st.domainRadius;
            if (horizDist >= r + 4.0) {
                continue;
            }
            float spatialFactor = horizDist <= r - 4.0
                    ? 1.0f
                    : (float) MathHelper.clamp((r + 4.0 - horizDist) / 8.0, 0.0, 1.0);
            float heightFactor = dy > 18.0 ? (float) MathHelper.clamp((26.0 - dy) / 8.0, 0.0, 1.0) : 1.0f;

            float strength = spatialFactor * heightFactor * timeAlpha;
            if (strength > maxStrength) {
                maxStrength = strength;
            }
        }
        return maxStrength;
    }

    public static final class PlayerBloodState {
        public final int playerEntityId;
        public int auraStacks;
        public boolean symbiosisActive;
        public int symbiosisRealm;
        public boolean domainActive;
        public double domainX;
        public double domainY;
        public double domainZ;
        public float domainRadius;
        public int domainRemainingTicks;
        public int domainMaxTicks = 440;
        public long domainStartNano = System.nanoTime();
        public boolean domainFadingOut = false;
        public long domainFadeOutStartNano = 0L;

        public PlayerBloodState(int playerEntityId) {
            this.playerEntityId = playerEntityId;
        }

        /**
         * 返回血海修罗领域当前的平滑淡入/淡出系数（0.0 ~ 1.0），取消或到期均平滑过渡 1.15 秒。
         */
        public float getDomainAlpha(long nowNano) {
            if (domainActive) {
                float elapsedSec = (float) ((nowNano - domainStartNano) / 1_000_000_000.0);
                return MathHelper.clamp(elapsedSec / 0.70f, 0.0f, 1.0f);
            }
            if (domainFadingOut) {
                float fadeSec = (float) ((nowNano - domainFadeOutStartNano) / 1_000_000_000.0);
                if (fadeSec >= 1.15f) {
                    domainFadingOut = false;
                    return 0.0f;
                }
                float p = MathHelper.clamp(1.0f - fadeSec / 1.15f, 0.0f, 1.0f);
                return p * p;
            }
            return 0.0f;
        }
    }
}

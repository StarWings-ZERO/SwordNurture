package com.starwings.swordnurture.client;

import com.starwings.swordnurture.combat.MyriadSwordsManager;
import com.starwings.swordnurture.network.MyriadSwordsActionPayload;
import com.starwings.swordnurture.network.SyncMyriadSwordsPayload;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.HashMap;
import java.util.Map;

/**
 * 「万剑归宗」客户端状态与输入控制器：
 * <ul>
 *     <li>管理本地与远程玩家的万剑会话同步状态；</li>
 *     <li>处理飞剑群/巨剑模式下的左键推远、右键拉近、准星角速度拉扯向量，以及 C 键点按/长按边沿判定。</li>
 * </ul>
 */
public final class MyriadSwordsClientState {
    public static final int LONG_PRESS_TICKS = 7; // 0.35 秒判长按汇聚巨剑

    private static final Map<Integer, ClientSession> SESSIONS = new HashMap<>();

    private static float localControlDist = 8.5f;
    private static float prevYaw = 0.0f;
    private static float prevPitch = 0.0f;
    private static boolean hasPrevLook = false;
    private static float smoothedAngSpeedDeg = 0.0f;
    private static Vec3d localFlickVec = Vec3d.ZERO;

    private static boolean cKeyWasDown = false;
    private static int cHoldTicks = 0;
    private static boolean cLongPressFired = false;
    private static int syncTickCounter = 0;

    private MyriadSwordsClientState() {
    }

    public static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(MyriadSwordsClientState::onClientTick);
    }

    public static void clear() {
        SESSIONS.clear();
        MyriadSwordsClientRenderer.clear();
        localControlDist = 8.5f;
        hasPrevLook = false;
        smoothedAngSpeedDeg = 0.0f;
        localFlickVec = Vec3d.ZERO;
        cKeyWasDown = false;
        cHoldTicks = 0;
        cLongPressFired = false;
    }

    public static void onSyncState(SyncMyriadSwordsPayload payload) {
        MinecraftClient client = MinecraftClient.getInstance();
        int id = payload.ownerEntityId();
        boolean isLocal = client.player != null && client.player.getId() == id;

        if (payload.mode() == SyncMyriadSwordsPayload.MODE_INACTIVE) {
            ClientSession ending = SESSIONS.remove(id);
            if (ending != null) {
                MyriadSwordsClientRenderer.beginDissolve(ending);
            } else {
                MyriadSwordsClientRenderer.removeSession(id);
            }
            if (isLocal) {
                hasPrevLook = false;
                smoothedAngSpeedDeg = 0.0f;
                localFlickVec = Vec3d.ZERO;
                cKeyWasDown = false;
                cHoldTicks = 0;
                cLongPressFired = false;
            }
            return;
        }

        ClientSession existing = SESSIONS.get(id);
        int prevMode = existing != null ? existing.mode : SyncMyriadSwordsPayload.MODE_INACTIVE;
        if (existing == null) {
            existing = new ClientSession(id);
            SESSIONS.put(id, existing);
        }
        existing.mode = payload.mode();
        existing.arrayCenter = new Vec3d(payload.arrayX(), payload.arrayY(), payload.arrayZ());
        existing.lockedTargetId = payload.lockedTargetId();
        existing.forceLocked = payload.forceLocked();
        existing.controlDist = payload.controlDist();
        existing.swordItemRawId = payload.swordItemRawId();
        existing.r = payload.r();
        existing.g = payload.g();
        existing.b = payload.b();
        existing.arrayTargetIds = payload.arrayTargetIds() != null ? payload.arrayTargetIds() : new int[0];
        existing.hostedHasFlight = payload.hostedHasFlight();
        existing.hostedElementId = payload.hostedElementId() != null ? payload.hostedElementId() : "";
        existing.hostedElementActive = payload.hostedElementActive();
        existing.hostileOnly = payload.hostileOnly();

        if (payload.giantSlashSeq() > existing.giantSlashSeq) {
            existing.giantSlashSeq = payload.giantSlashSeq();
            Vec3d sDir = new Vec3d(payload.giantSlashDirX(), payload.giantSlashDirY(), payload.giantSlashDirZ());
            if (sDir.lengthSquared() > 1.0e-4) {
                MyriadSwordsClientRenderer.onGiantSlash(id, sDir.normalize());
            }
        }

        if (prevMode != payload.mode()) {
            existing.modeStartNano = System.nanoTime();
            if (isLocal) {
                localControlDist = payload.controlDist();
            }
            MyriadSwordsClientRenderer.onModeChanged(existing, prevMode);
        }
    }

    public static Map<Integer, ClientSession> getAllSessions() {
        return SESSIONS;
    }

    public static boolean isLocalActive() {
        return getLocalSession() != null;
    }

    public static int getLocalMode() {
        ClientSession s = getLocalSession();
        return s != null ? s.mode : SyncMyriadSwordsPayload.MODE_INACTIVE;
    }

    public static boolean localHostedHasFlight() {
        ClientSession s = getLocalSession();
        return s != null && s.hostedHasFlight;
    }

    public static String getLocalHostedElementId() {
        ClientSession s = getLocalSession();
        return s != null ? s.hostedElementId : "";
    }

    public static boolean isLocalHostedElementActive() {
        ClientSession s = getLocalSession();
        return s != null && s.hostedElementActive;
    }

    public static boolean isLocalHostileOnly() {
        ClientSession s = getLocalSession();
        return s == null || s.hostileOnly;
    }

    /**
     * 飞剑群与巨剑模式下接管左右键用于推远/拉近，屏蔽原版攻击与物品使用。
     */
    public static boolean isLocalControllingBlades() {
        int mode = getLocalMode();
        return mode == SyncMyriadSwordsPayload.MODE_SWARM || mode == SyncMyriadSwordsPayload.MODE_GIANT_SWORD;
    }

    public static float getLocalControlDist() {
        return localControlDist;
    }

    public static Vec3d getLocalFlickVec() {
        return localFlickVec;
    }

    public static float getSmoothedAngSpeedDeg() {
        return smoothedAngSpeedDeg;
    }

    private static ClientSession getLocalSession() {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null) {
            return null;
        }
        return SESSIONS.get(client.player.getId());
    }

    /**
     * 由 {@link SwordNurtureClient} 在客户端 Tick 统一喂入 C 键按压状态，精确区分点按与长按。
     */
    public static void handleLocalCKey(boolean cDown, boolean canCast) {
        ClientSession session = getLocalSession();
        if (session == null || !canCast) {
            cKeyWasDown = false;
            cHoldTicks = 0;
            cLongPressFired = false;
            return;
        }

        if (cDown) {
            if (!cKeyWasDown) {
                cHoldTicks = 0;
                cLongPressFired = false;
                if (session.mode == SyncMyriadSwordsPayload.MODE_ARRAY
                        || session.mode == SyncMyriadSwordsPayload.MODE_GIANT_SWORD) {
                    // 剑阵按 C 立即起剑成群；巨剑点按 C 立即散剑回群
                    ClientPlayNetworking.send(new MyriadSwordsActionPayload(
                            MyriadSwordsActionPayload.ACTION_TO_SWARM, localControlDist, 0.0f));
                    cLongPressFired = true;
                }
            } else if ((session.mode == SyncMyriadSwordsPayload.MODE_SWARM
                    || session.mode == SyncMyriadSwordsPayload.MODE_ORBIT) && !cLongPressFired) {
                cHoldTicks++;
                if (cHoldTicks >= LONG_PRESS_TICKS) {
                    cLongPressFired = true;
                    ClientPlayNetworking.send(new MyriadSwordsActionPayload(
                            MyriadSwordsActionPayload.ACTION_TO_GIANT, localControlDist, 0.0f));
                }
            }
        } else {
            if (cKeyWasDown && session.mode == SyncMyriadSwordsPayload.MODE_SWARM && !cLongPressFired) {
                // 短按松手：强制锁定 / 取消锁定当前目标
                ClientPlayNetworking.send(new MyriadSwordsActionPayload(
                        MyriadSwordsActionPayload.ACTION_TOGGLE_LOCK, localControlDist, 0.0f));
            }
            cHoldTicks = 0;
            cLongPressFired = false;
        }
        cKeyWasDown = cDown;
    }

    private static void onClientTick(MinecraftClient client) {
        if (client.world == null || client.player == null) {
            if (!SESSIONS.isEmpty()) {
                clear();
            }
            return;
        }
        ClientSession session = SESSIONS.get(client.player.getId());
        if (session == null) {
            hasPrevLook = false;
            localFlickVec = Vec3d.ZERO;
            smoothedAngSpeedDeg = 0.0f;
            return;
        }

        ClientPlayerEntity player = client.player;
        float yaw = player.getYaw();
        float pitch = player.getPitch();

        // 计算鼠标甩动角速度与世界空间拉扯向量（驱动“耍飞剑”与巨剑挥舞）
        if (hasPrevLook) {
            float dyaw = MathHelper.wrapDegrees(yaw - prevYaw);
            float dpitch = pitch - prevPitch;
            float angSpeed = MathHelper.sqrt(dyaw * dyaw + dpitch * dpitch);
            smoothedAngSpeedDeg = MathHelper.lerp(0.45f, smoothedAngSpeedDeg, angSpeed);

            Vec3d look = player.getRotationVec(1.0f).normalize();
            Vec3d right = look.crossProduct(new Vec3d(0.0, 1.0, 0.0));
            if (right.lengthSquared() < 1.0e-4) {
                float rad = yaw * MathHelper.RADIANS_PER_DEGREE;
                right = new Vec3d(-MathHelper.cos(rad), 0.0, -MathHelper.sin(rad));
            } else {
                right = right.normalize();
            }
            Vec3d up = right.crossProduct(look).normalize();
            Vec3d targetFlick = right.multiply(dyaw * 0.085).add(up.multiply(-dpitch * 0.085));
            localFlickVec = localFlickVec.lerp(targetFlick, 0.42);
        } else {
            hasPrevLook = true;
            localFlickVec = Vec3d.ZERO;
            smoothedAngSpeedDeg = 0.0f;
        }
        prevYaw = yaw;
        prevPitch = pitch;

        // 飞剑群 / 巨剑模式下，按住左键推远、按住右键拉近
        boolean canControl = client.currentScreen == null
                && !AbilityWheelHandler.isWheelOpen()
                && !SpaceWheelHandler.isWheelOpen()
                && !RecallWheelHandler.isWheelOpen();
        if (canControl && (session.mode == SyncMyriadSwordsPayload.MODE_SWARM
                || session.mode == SyncMyriadSwordsPayload.MODE_GIANT_SWORD)) {
            boolean pushOut = client.options.attackKey.isPressed();
            boolean pullIn = client.options.useKey.isPressed();
            float minD = session.mode == SyncMyriadSwordsPayload.MODE_GIANT_SWORD
                    ? MyriadSwordsManager.GIANT_MIN_DIST : MyriadSwordsManager.SWARM_MIN_DIST;
            float maxD = session.mode == SyncMyriadSwordsPayload.MODE_GIANT_SWORD
                    ? MyriadSwordsManager.GIANT_MAX_DIST : MyriadSwordsManager.SWARM_MAX_DIST;
            if (pushOut && !pullIn) {
                localControlDist = Math.min(maxD, localControlDist + 0.52f);
            } else if (pullIn && !pushOut) {
                localControlDist = Math.max(minD, localControlDist - 0.52f);
            }
            session.controlDist = localControlDist;

            syncTickCounter++;
            if (syncTickCounter % 2 == 0) {
                ClientPlayNetworking.send(new MyriadSwordsActionPayload(
                        MyriadSwordsActionPayload.ACTION_CONTROL_SYNC,
                        localControlDist,
                        smoothedAngSpeedDeg
                ));
            }
        }
    }

    public static final class ClientSession {
        public final int ownerEntityId;
        public int mode = SyncMyriadSwordsPayload.MODE_ARRAY;
        public Vec3d arrayCenter = Vec3d.ZERO;
        public int lockedTargetId = -1;
        public boolean forceLocked = false;
        public float controlDist = 8.5f;
        public int swordItemRawId = 0;
        public float r = 0.56f, g = 0.92f, b = 1.00f;
        public int[] arrayTargetIds = new int[0];
        public boolean hostedHasFlight = false;
        public String hostedElementId = "";
        public boolean hostedElementActive = false;
        public boolean hostileOnly = true;
        public int giantSlashSeq = 0;
        public long modeStartNano = System.nanoTime();

        ClientSession(int ownerEntityId) {
            this.ownerEntityId = ownerEntityId;
        }
    }
}

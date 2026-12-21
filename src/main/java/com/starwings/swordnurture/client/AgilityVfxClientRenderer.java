package com.starwings.swordnurture.client;

import com.starwings.swordnurture.combat.AgilityArtsManager;
import com.starwings.swordnurture.component.SwordArt;
import com.starwings.swordnurture.component.SwordNurtureData;
import com.starwings.swordnurture.network.AgilityVfxPayload;
import com.starwings.swordnurture.network.CloudDanceActionPayload;
import com.starwings.swordnurture.registry.ModComponents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.item.ItemRenderer;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.render.model.BakedQuad;
import net.minecraft.client.texture.SpriteAtlasTexture;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.random.Random;

import java.util.ArrayList;
import java.util.List;

/**
 * 身法系客户端控制器与立体修仙 3D 特效渲染器：
 * <ul>
 *     <li>客户端监听「剑舞流云」WASD 定向地面腾挪、空中三段踏剑、保持初速的定速流云滑翔、以及空中潜行左键「云坠下劈」；</li>
 *     <li>全立体 3D 几何 + 原剑模型虚影渲染修仙特效：
 *         <ul>
 *             <li><b>踏剑腾挪</b>：脚下真实原剑虚影踏刃 + 8 瓣上扬青白云莲 + 3 条 3D 螺旋上升流云绸带；</li>
 *             <li><b>踏流云突刺</b>：3D 双螺旋流云剑龙 + 立体双层星见雅式斜劈剑芒 + 3 柄伴飞虚影分剑；</li>
 *             <li><b>追风连斩</b>：双柄原剑虚影交叉飞掠 + 3D 交叉星芒剑痕；</li>
 *             <li><b>滞空连斩</b>：双股 3D 螺旋盘升玉白云气丝带 + 立体斜斩弧芒；</li>
 *             <li><b>云坠下劈</b>：斜贯 3D 螺旋剑龙气柱 + 12 瓣立体绽放流云剑莲 + 8 柄虚影灵剑八方破地冲天；</li>
 *             <li><b>流云滑翔 / 俯冲</b>：脚下实时双股 3D 流云气带拖尾。</li>
 *         </ul>
 *     </li>
 * </ul>
 */
public final class AgilityVfxClientRenderer {
    private static final Identifier WHITE_TEX = Identifier.ofVanilla("textures/misc/white.png");
    private static final int FULLBRIGHT = LightmapTextureManager.MAX_LIGHT_COORDINATE;
    private static final int GLIDE_TRAIL_LEN = 16;

    private static final List<VfxEvent> ACTIVE = new ArrayList<>();

    // 本地「剑舞流云」输入、动作锁定与滑翔速度锁定状态
    private static boolean prevJumpDown = false;
    private static boolean glidingActive = false;
    private static boolean localDivingSlam = false;
    private static int localDiveTicks = 0;
    private static int localThrustLockTicks = 0;
    private static double glideLockedVx = 0.0;
    private static double glideLockedVz = 0.0;
    private static double glideLockedSpeed = 0.0;
    private static int localAirStepsLeft = AgilityArtsManager.MAX_AIR_STEPS;
    private static int localAirStepCdTicks = 0;
    private static int localGroundStepCdTicks = 0;
    private static int localSlamCdTicks = 0;
    private static int glideSyncCounter = 0;

    // 实时滑翔 / 俯冲双股 3D 流云尾流缓冲
    private static final Vec3d[] GLIDE_TRAIL_L = new Vec3d[GLIDE_TRAIL_LEN];
    private static final Vec3d[] GLIDE_TRAIL_R = new Vec3d[GLIDE_TRAIL_LEN];
    private static int glideTrailCount = 0;
    private static long lastGlideTrailNano = 0L;

    // 联机状态同步：仅在状态翻转时上报，避免额外网络开销
    private static boolean lastSentGlide = false;
    private static boolean lastSentDive = false;

    private static final class RemoteAgilityState {
        boolean gliding = false;
        boolean diving = false;
        int thrustTicks = 0;
        final Vec3d[] trailL = new Vec3d[GLIDE_TRAIL_LEN];
        final Vec3d[] trailR = new Vec3d[GLIDE_TRAIL_LEN];
        int trailCount = 0;
        long lastTrailNano = 0L;
    }

    private static final java.util.Map<Integer, RemoteAgilityState> REMOTE_AGILITY = new java.util.HashMap<>();

    public static void onRemoteAnimState(net.minecraft.client.network.AbstractClientPlayerEntity remote, int animCode, boolean active) {
        if (remote == null) return;
        RemoteAgilityState st = REMOTE_AGILITY.computeIfAbsent(remote.getId(), k -> new RemoteAgilityState());
        switch (animCode) {
            case com.starwings.swordnurture.network.SyncPlayerAnimStatePayload.ANIM_CLOUD_GLIDE -> {
                st.gliding = active;
                AgilityAnimator.setGlideActive(remote, active);
            }
            case com.starwings.swordnurture.network.SyncPlayerAnimStatePayload.ANIM_CLOUD_DIVE -> {
                boolean wasDiving = st.diving;
                st.diving = active;
                AgilityAnimator.setDiveSlamActive(remote, active);
                if (wasDiving && !active) {
                    AgilityAnimator.playDiveSlamImpact(remote);
                }
            }
            case com.starwings.swordnurture.network.SyncPlayerAnimStatePayload.ANIM_CLOUD_STEP -> {
                st.gliding = false;
                AgilityAnimator.setGlideActive(remote, false);
                AgilityAnimator.playCloudStep(remote);
            }
            case com.starwings.swordnurture.network.SyncPlayerAnimStatePayload.ANIM_CLOUD_THRUST -> {
                st.gliding = false;
                st.diving = false;
                st.thrustTicks = 13;
                AgilityAnimator.setGlideActive(remote, false);
                AgilityAnimator.setDiveSlamActive(remote, false);
                AgilityAnimator.playCloudThrust(remote);
            }
            default -> {}
        }
    }

    private static void sendLocalAnim(int animCode, boolean active) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player != null && mc.getNetworkHandler() != null) {
            ClientPlayNetworking.send(new com.starwings.swordnurture.network.SyncPlayerAnimStatePayload(
                    mc.player.getId(), animCode, active));
        }
    }

    private static void syncLocalLoopStates() {
        if (glidingActive != lastSentGlide) {
            lastSentGlide = glidingActive;
            sendLocalAnim(com.starwings.swordnurture.network.SyncPlayerAnimStatePayload.ANIM_CLOUD_GLIDE, glidingActive);
        }
        if (localDivingSlam != lastSentDive) {
            lastSentDive = localDivingSlam;
            sendLocalAnim(com.starwings.swordnurture.network.SyncPlayerAnimStatePayload.ANIM_CLOUD_DIVE, localDivingSlam);
        }
    }

    private AgilityVfxClientRenderer() {
    }

    public static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(AgilityVfxClientRenderer::onClientTick);
        WorldRenderEvents.LAST.register(AgilityVfxClientRenderer::onWorldRenderLast);
    }

    public static boolean isLocalBlockingVanillaAttack() {
        return localDivingSlam || localThrustLockTicks > 0;
    }

    public static boolean tryTriggerCloudSlamOnAttack(MinecraftClient client) {
        ClientPlayerEntity player = client.player;
        if (player == null || client.world == null || client.currentScreen != null) {
            return false;
        }
        if (localDivingSlam || localSlamCdTicks > 0 || player.isOnGround() || player.isTouchingWater()
                || !player.isSneaking() || player.hasVehicle() || player.getAbilities().flying
                || player.isFallFlying() || player.isClimbing()
                || VoidWalkClientState.isLocalVoidWalking() || SkyCleaveClientState.isCharging(player.getId())
                || MyriadSwordsClientState.isLocalActive()) {
            return false;
        }
        ItemStack mainHand = player.getMainHandStack();
        SwordNurtureData mainData = mainHand.get(ModComponents.SWORD_DATA);
        boolean holdingCloudDance = mainData != null && mainData.isAwakened() && mainData.isOwnedBy(player)
                && mainData.arts().contains(SwordArt.CLOUD_DANCE.getId())
                && !mainData.isSpiritOverdrafted() && mainData.spiritEnergy() > 0;
        if (!holdingCloudDance) {
            return false;
        }

        localSlamCdTicks = 44;
        localDivingSlam = true;
        localDiveTicks = 0;
        glidingActive = false;
        AgilityAnimator.setGlideActive(player, false);
        AgilityAnimator.setDiveSlamActive(player, true);

        Vec3d look = player.getRotationVec(1.0f).normalize();
        Vec3d diveDir = new Vec3d(look.x, Math.min(look.y, -0.42), look.z).normalize();
        player.setVelocity(diveDir.multiply(2.15));
        ClientPlayNetworking.send(new CloudDanceActionPayload(
                CloudDanceActionPayload.ACTION_CLOUD_SLAM, 0.0f, 0.0f));
        return true;
    }

    public static void spawnVfx(AgilityVfxPayload payload) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.world == null) {
            return;
        }
        float duration = switch (payload.kind()) {
            case AgilityVfxPayload.KIND_CLOUD_THRUST -> 0.52f;
            case AgilityVfxPayload.KIND_SWIFT_FOLLOW -> 0.48f;
            case AgilityVfxPayload.KIND_CLOUD_STEP -> 0.72f;
            case AgilityVfxPayload.KIND_CLOUD_COMBO -> 0.46f;
            case AgilityVfxPayload.KIND_CLOUD_SLAM -> 0.78f;
            default -> 0.48f;
        };
        if (client.player != null) {
            if (payload.kind() == AgilityVfxPayload.KIND_CLOUD_COMBO
                    && client.player.getPos().squaredDistanceTo(payload.x(), payload.y(), payload.z()) < 16.0) {
                localAirStepsLeft = Math.min(AgilityArtsManager.MAX_AIR_STEPS, localAirStepsLeft + 1);
            } else if (payload.kind() == AgilityVfxPayload.KIND_CLOUD_THRUST
                    && client.player.getEyePos().squaredDistanceTo(payload.x(), payload.y(), payload.z()) < 9.0) {
                localThrustLockTicks = 13;
                localDivingSlam = false;
                glidingActive = false;
                AgilityAnimator.setGlideActive(client.player, false);
                AgilityAnimator.setDiveSlamActive(client.player, false);
                AgilityAnimator.playCloudThrust(client.player);
                sendLocalAnim(com.starwings.swordnurture.network.SyncPlayerAnimStatePayload.ANIM_CLOUD_THRUST, true);
                syncLocalLoopStates();
            } else if (payload.kind() == AgilityVfxPayload.KIND_CLOUD_SLAM
                    && client.player.getPos().squaredDistanceTo(payload.tx(), payload.ty(), payload.tz()) < 12.0) {
                localDivingSlam = false;
                localDiveTicks = 0;
                AgilityAnimator.setDiveSlamActive(client.player, false);
                AgilityAnimator.playDiveSlamImpact(client.player);
            }
        }
        ACTIVE.add(new VfxEvent(
                payload.kind(),
                new Vec3d(payload.x(), payload.y(), payload.z()),
                new Vec3d(payload.tx(), payload.ty(), payload.tz()),
                payload.swordItemRawId(),
                payload.r(), payload.g(), payload.b(),
                payload.scale(),
                duration,
                System.nanoTime()
        ));
    }

    private static void onClientTick(MinecraftClient client) {
        ClientPlayerEntity player = client.player;
        if (player == null || client.world == null) {
            prevJumpDown = false;
            glidingActive = false;
            localDivingSlam = false;
            lastSentGlide = false;
            lastSentDive = false;
            REMOTE_AGILITY.clear();
            localDiveTicks = 0;
            localThrustLockTicks = 0;
            glideTrailCount = 0;
            localAirStepsLeft = AgilityArtsManager.MAX_AIR_STEPS;
            return;
        }
        REMOTE_AGILITY.values().forEach(r -> {
            if (r.thrustTicks > 0) r.thrustTicks--;
        });
        if (localAirStepCdTicks > 0) localAirStepCdTicks--;
        if (localGroundStepCdTicks > 0) localGroundStepCdTicks--;
        if (localSlamCdTicks > 0) localSlamCdTicks--;
        if (localThrustLockTicks > 0) localThrustLockTicks--;

        if (localDivingSlam) {
            localDiveTicks++;
            if (player.isOnGround() || player.isTouchingWater() || player.horizontalCollision || localDiveTicks >= 32) {
                localDivingSlam = false;
                localDiveTicks = 0;
                AgilityAnimator.setDiveSlamActive(player, false);
            }
        }

        boolean noScreen = client.currentScreen == null
                && !AbilityWheelHandler.isWheelOpen()
                && !SpaceWheelHandler.isWheelOpen()
                && !RecallWheelHandler.isWheelOpen();
        boolean jumpDown = noScreen && client.options.jumpKey.isPressed();
        boolean jumpEdge = jumpDown && !prevJumpDown;
        prevJumpDown = jumpDown;

        if (player.getAbilities().flying || player.isFallFlying() || player.isClimbing() || player.hasVehicle()
                || VoidWalkClientState.isLocalVoidWalking() || SkyCleaveClientState.isCharging(player.getId())
                || MyriadSwordsClientState.isLocalActive()) {
            if (glidingActive) {
                glidingActive = false;
                AgilityAnimator.setGlideActive(player, false);
            }
            glideLockedVx = 0.0;
            glideLockedVz = 0.0;
            glideLockedSpeed = 0.0;
            if (localDivingSlam) {
                localDivingSlam = false;
                localDiveTicks = 0;
                AgilityAnimator.setDiveSlamActive(player, false);
            }
            localThrustLockTicks = 0;
            if (player.isOnGround() || player.isTouchingWater() || player.hasVehicle()) {
                localAirStepsLeft = AgilityArtsManager.MAX_AIR_STEPS;
            }
            syncLocalLoopStates();
            return;
        }

        ItemStack mainHand = player.getMainHandStack();
        SwordNurtureData mainData = mainHand.get(ModComponents.SWORD_DATA);
        boolean holdingCloudDance = mainData != null && mainData.isAwakened() && mainData.isOwnedBy(player)
                && mainData.arts().contains(SwordArt.CLOUD_DANCE.getId())
                && !mainData.isSpiritOverdrafted() && mainData.spiritEnergy() > 0;

        float fwdIn = player.input.movementForward;
        float strafeIn = player.input.movementSideways;
        boolean hasWasd = (fwdIn * fwdIn + strafeIn * strafeIn) > 0.01f;

        if (player.isOnGround() || player.isTouchingWater()) {
            localAirStepsLeft = AgilityArtsManager.MAX_AIR_STEPS;
            if (glidingActive) {
                glidingActive = false;
                AgilityAnimator.setGlideActive(player, false);
            }
            if (holdingCloudDance && player.isOnGround() && jumpEdge && hasWasd && localGroundStepCdTicks <= 0) {
                localGroundStepCdTicks = 10;
                Vec3d dir = AgilityArtsManager.computeWasdHorizontalDir(player.getYaw(), fwdIn, strafeIn);
                player.setVelocity(dir.x * 0.68, 0.54, dir.z * 0.68);
                AgilityAnimator.playCloudStep(player);
                sendLocalAnim(com.starwings.swordnurture.network.SyncPlayerAnimStatePayload.ANIM_CLOUD_STEP, true);
                ClientPlayNetworking.send(new CloudDanceActionPayload(
                        CloudDanceActionPayload.ACTION_GROUND_STEP, fwdIn, strafeIn));
            }
            syncLocalLoopStates();
            return;
        }

        if (!holdingCloudDance || localDivingSlam) {
            if (glidingActive) {
                glidingActive = false;
                AgilityAnimator.setGlideActive(player, false);
            }
            syncLocalLoopStates();
            return;
        }

        if (jumpEdge && localAirStepsLeft > 0 && localAirStepCdTicks <= 0) {
            localAirStepsLeft--;
            localAirStepCdTicks = 6;
            if (glidingActive) {
                glidingActive = false;
                AgilityAnimator.setGlideActive(player, false);
            }
            Vec3d dir = AgilityArtsManager.computeWasdHorizontalDir(player.getYaw(), fwdIn, strafeIn);
            double horizSpd = hasWasd ? 0.88 : 0.36;
            player.setVelocity(dir.x * horizSpd, 0.64, dir.z * horizSpd);
            AgilityAnimator.playCloudStep(player);
            sendLocalAnim(com.starwings.swordnurture.network.SyncPlayerAnimStatePayload.ANIM_CLOUD_STEP, true);
            ClientPlayNetworking.send(new CloudDanceActionPayload(
                    CloudDanceActionPayload.ACTION_AIR_STEP, fwdIn, strafeIn));
            syncLocalLoopStates();
            return;
        }

        if (jumpDown && player.getVelocity().y < -0.10 && localThrustLockTicks <= 0) {
            Vec3d v = player.getVelocity();
            if (!glidingActive) {
                glidingActive = true;
                AgilityAnimator.setGlideActive(player, true);
                glideLockedVx = v.x;
                glideLockedVz = v.z;
                glideLockedSpeed = Math.hypot(v.x, v.z);
                if (glideLockedSpeed < 0.28 && hasWasd) {
                    Vec3d d = AgilityArtsManager.computeWasdHorizontalDir(player.getYaw(), fwdIn, strafeIn);
                    glideLockedSpeed = 0.32;
                    glideLockedVx = d.x * glideLockedSpeed;
                    glideLockedVz = d.z * glideLockedSpeed;
                }
            } else if (hasWasd && glideLockedSpeed > 0.05) {
                Vec3d steerDir = AgilityArtsManager.computeWasdHorizontalDir(player.getYaw(), fwdIn, strafeIn);
                double nx = MathHelper.lerp(0.14, glideLockedVx, steerDir.x * glideLockedSpeed);
                double nz = MathHelper.lerp(0.14, glideLockedVz, steerDir.z * glideLockedSpeed);
                double nLen = Math.hypot(nx, nz);
                if (nLen > 1.0e-4) {
                    glideLockedVx = (nx / nLen) * glideLockedSpeed;
                    glideLockedVz = (nz / nLen) * glideLockedSpeed;
                }
            }
            player.setVelocity(glideLockedVx, -0.14, glideLockedVz);
            glideSyncCounter++;
            if (glideSyncCounter % 2 == 0) {
                ClientPlayNetworking.send(new CloudDanceActionPayload(
                        CloudDanceActionPayload.ACTION_GLIDE_TICK, (float) glideLockedVx, (float) glideLockedVz));
            }
        } else if (glidingActive) {
            glidingActive = false;
            AgilityAnimator.setGlideActive(player, false);
        }
        syncLocalLoopStates();
    }

    private static void onWorldRenderLast(WorldRenderContext context) {
        MinecraftClient client = MinecraftClient.getInstance();
        MatrixStack matrices = context.matrixStack();
        VertexConsumerProvider consumers = context.consumers();
        if (client.world == null || matrices == null || consumers == null) {
            ACTIVE.clear();
            glideTrailCount = 0;
            return;
        }

        Camera camera = context.camera();
        Vec3d camPos = camera.getPos();
        float tickDelta = context.tickCounter().getTickDelta(false);
        long now = System.nanoTime();

        updateLocalGlideTrail(client.player, tickDelta, now);
        boolean anyRemoteTrail = updateRemoteGlideTrails(client, tickDelta, now);

        ACTIVE.removeIf(ev -> (now - ev.startNano) / 1_000_000_000.0f >= ev.durationSec);
        if (ACTIVE.isEmpty() && glideTrailCount < 2 && !anyRemoteTrail) {
            return;
        }

        // Pass 1: 所有 3D 立体流云绸带、云莲、螺旋剑龙与斜劈剑芒（WHITE_TEX）
        VertexConsumer vc = consumers.getBuffer(RenderLayer.getEntityTranslucent(WHITE_TEX, false));
        if (glideTrailCount >= 2) {
            renderLocalGlideTrail(matrices, vc, camPos, client.player);
        }
        if (anyRemoteTrail) {
            renderRemoteGlideTrails(matrices, vc, camPos);
        }
        for (VfxEvent ev : ACTIVE) {
            float age = (float) ((now - ev.startNano) / 1_000_000_000.0);
            float t = MathHelper.clamp(age / ev.durationSec, 0.0f, 1.0f);
            switch (ev.kind) {
                case AgilityVfxPayload.KIND_CLOUD_THRUST -> renderCloudThrustVfx(matrices, vc, camPos, ev, t);
                case AgilityVfxPayload.KIND_SWIFT_FOLLOW -> renderSwiftFollowSlashes(matrices, vc, camPos, ev, t);
                case AgilityVfxPayload.KIND_CLOUD_STEP -> renderCloudStepVfx(matrices, vc, camPos, ev, t);
                case AgilityVfxPayload.KIND_CLOUD_COMBO -> renderCloudComboVfx(matrices, vc, camPos, ev, t);
                case AgilityVfxPayload.KIND_CLOUD_SLAM -> renderCloudSlamVfx(matrices, vc, camPos, ev, t);
            }
        }
        if (consumers instanceof VertexConsumerProvider.Immediate immediate) {
            immediate.draw(RenderLayer.getEntityTranslucent(WHITE_TEX, false));
        }

        // Pass 2: 所有立体原剑 BakedModel 半透明虚影（踏剑脚下灵剑、突刺伴飞剑、追风双影剑、下劈八方破地剑）
        if (!ACTIVE.isEmpty()) {
            VertexConsumer itemVc = consumers.getBuffer(
                    RenderLayer.getEntityTranslucent(SpriteAtlasTexture.BLOCK_ATLAS_TEXTURE, false)
            );
            ItemRenderer itemRenderer = client.getItemRenderer();
            Random random = Random.create(77L);
            for (VfxEvent ev : ACTIVE) {
                float age = (float) ((now - ev.startNano) / 1_000_000_000.0);
                float t = MathHelper.clamp(age / ev.durationSec, 0.0f, 1.0f);
                switch (ev.kind) {
                    case AgilityVfxPayload.KIND_SWIFT_FOLLOW ->
                            renderSwiftFollowPhantomBlades(client, itemRenderer, itemVc, random, matrices, camPos, ev, t);
                    case AgilityVfxPayload.KIND_CLOUD_STEP ->
                            renderCloudStepPhantomBlade(client, itemRenderer, itemVc, random, matrices, camPos, ev, t);
                    case AgilityVfxPayload.KIND_CLOUD_THRUST ->
                            renderCloudThrustPhantomBlades(client, itemRenderer, itemVc, random, matrices, camPos, ev, t);
                    case AgilityVfxPayload.KIND_CLOUD_SLAM ->
                            renderCloudSlamPhantomBlades(client, itemRenderer, itemVc, random, matrices, camPos, ev, t);
                }
            }
            if (consumers instanceof VertexConsumerProvider.Immediate immediate) {
                immediate.draw(RenderLayer.getEntityTranslucent(SpriteAtlasTexture.BLOCK_ATLAS_TEXTURE, false));
            }
        }
    }

    private static void updateLocalGlideTrail(ClientPlayerEntity player, float tickDelta, long nowNano) {
        boolean active = player != null && (glidingActive || localDivingSlam || localThrustLockTicks > 0);
        if (!active) {
            if (glideTrailCount > 0 && nowNano - lastGlideTrailNano >= 22_000_000L) {
                System.arraycopy(GLIDE_TRAIL_L, 1, GLIDE_TRAIL_L, 0, glideTrailCount - 1);
                System.arraycopy(GLIDE_TRAIL_R, 1, GLIDE_TRAIL_R, 0, glideTrailCount - 1);
                glideTrailCount--;
                lastGlideTrailNano = nowNano;
            }
            return;
        }
        if (nowNano - lastGlideTrailNano < 18_000_000L && glideTrailCount > 0) {
            return;
        }
        lastGlideTrailNano = nowNano;
        Vec3d p = new Vec3d(
                MathHelper.lerp(tickDelta, player.prevX, player.getX()),
                MathHelper.lerp(tickDelta, player.prevY, player.getY()) + (localDivingSlam ? 0.55 : 0.12),
                MathHelper.lerp(tickDelta, player.prevZ, player.getZ())
        );
        float yawRad = player.getYaw() * MathHelper.RADIANS_PER_DEGREE;
        Vec3d side = new Vec3d(MathHelper.cos(yawRad), 0.0, MathHelper.sin(yawRad)).multiply(localDivingSlam ? 0.52 : 0.42);
        Vec3d pL = p.add(side);
        Vec3d pR = p.subtract(side);

        if (glideTrailCount < GLIDE_TRAIL_LEN) {
            GLIDE_TRAIL_L[glideTrailCount] = pL;
            GLIDE_TRAIL_R[glideTrailCount] = pR;
            glideTrailCount++;
        } else {
            System.arraycopy(GLIDE_TRAIL_L, 1, GLIDE_TRAIL_L, 0, GLIDE_TRAIL_LEN - 1);
            System.arraycopy(GLIDE_TRAIL_R, 1, GLIDE_TRAIL_R, 0, GLIDE_TRAIL_LEN - 1);
            GLIDE_TRAIL_L[GLIDE_TRAIL_LEN - 1] = pL;
            GLIDE_TRAIL_R[GLIDE_TRAIL_LEN - 1] = pR;
        }
    }

    private static void renderLocalGlideTrail(MatrixStack matrices, VertexConsumer vc, Vec3d camPos, ClientPlayerEntity player) {
        float[] rgb = resolveLocalColor(player);
        int r = toByte(rgb[0]), g = toByte(rgb[1]), b = toByte(rgb[2]);
        float baseW = localDivingSlam ? 0.22f : 0.14f;
        draw3DRibbon(matrices.peek(), vc, camPos, GLIDE_TRAIL_L, glideTrailCount, baseW, r, g, b, 210);
        draw3DRibbon(matrices.peek(), vc, camPos, GLIDE_TRAIL_R, glideTrailCount, baseW, r, g, b, 210);
    }

    private static boolean updateRemoteGlideTrails(MinecraftClient client, float tickDelta, long nowNano) {
        if (REMOTE_AGILITY.isEmpty() || client.world == null) {
            return false;
        }
        boolean anyVisible = false;
        java.util.Iterator<java.util.Map.Entry<Integer, RemoteAgilityState>> it = REMOTE_AGILITY.entrySet().iterator();
        while (it.hasNext()) {
            java.util.Map.Entry<Integer, RemoteAgilityState> entry = it.next();
            net.minecraft.entity.Entity e = client.world.getEntityById(entry.getKey());
            RemoteAgilityState st = entry.getValue();
            if (!(e instanceof net.minecraft.client.network.AbstractClientPlayerEntity remote) || remote == client.player || !remote.isAlive()) {
                it.remove();
                continue;
            }
            boolean active = st.gliding || st.diving || st.thrustTicks > 0;
            if (!active) {
                if (st.trailCount > 0 && nowNano - st.lastTrailNano >= 22_000_000L) {
                    System.arraycopy(st.trailL, 1, st.trailL, 0, st.trailCount - 1);
                    System.arraycopy(st.trailR, 1, st.trailR, 0, st.trailCount - 1);
                    st.trailCount--;
                    st.lastTrailNano = nowNano;
                }
                if (st.trailCount >= 2) {
                    anyVisible = true;
                }
                continue;
            }
            if (nowNano - st.lastTrailNano >= 18_000_000L || st.trailCount == 0) {
                st.lastTrailNano = nowNano;
                Vec3d p = new Vec3d(
                        MathHelper.lerp(tickDelta, remote.prevX, remote.getX()),
                        MathHelper.lerp(tickDelta, remote.prevY, remote.getY()) + (st.diving ? 0.55 : 0.12),
                        MathHelper.lerp(tickDelta, remote.prevZ, remote.getZ())
                );
                float yawRad = remote.getYaw() * MathHelper.RADIANS_PER_DEGREE;
                Vec3d side = new Vec3d(MathHelper.cos(yawRad), 0.0, MathHelper.sin(yawRad)).multiply(st.diving ? 0.52 : 0.42);
                Vec3d pL = p.add(side);
                Vec3d pR = p.subtract(side);
                if (st.trailCount < GLIDE_TRAIL_LEN) {
                    st.trailL[st.trailCount] = pL;
                    st.trailR[st.trailCount] = pR;
                    st.trailCount++;
                } else {
                    System.arraycopy(st.trailL, 1, st.trailL, 0, GLIDE_TRAIL_LEN - 1);
                    System.arraycopy(st.trailR, 1, st.trailR, 0, GLIDE_TRAIL_LEN - 1);
                    st.trailL[GLIDE_TRAIL_LEN - 1] = pL;
                    st.trailR[GLIDE_TRAIL_LEN - 1] = pR;
                }
            }
            if (st.trailCount >= 2) {
                anyVisible = true;
            }
        }
        return anyVisible;
    }

    private static void renderRemoteGlideTrails(MatrixStack matrices, VertexConsumer vc, Vec3d camPos) {
        for (RemoteAgilityState st : REMOTE_AGILITY.values()) {
            if (st.trailCount < 2) continue;
            float baseW = st.diving ? 0.22f : 0.14f;
            draw3DRibbon(matrices.peek(), vc, camPos, st.trailL, st.trailCount, baseW, 185, 245, 255, 210);
            draw3DRibbon(matrices.peek(), vc, camPos, st.trailR, st.trailCount, baseW, 185, 245, 255, 210);
        }
    }

    private static float[] resolveLocalColor(ClientPlayerEntity player) {
        if (player != null) {
            SwordNurtureData d = player.getMainHandStack().get(ModComponents.SWORD_DATA);
            if (d != null && d.elementActive()) {
                SwordArt elem = SwordArt.getSwordElement(d);
                if (elem != null) {
                    return switch (elem) {
                        case ELEMENT_METAL -> new float[]{1.00f, 0.88f, 0.30f};
                        case ELEMENT_WOOD -> new float[]{0.32f, 0.96f, 0.54f};
                        case ELEMENT_WATER -> new float[]{0.42f, 0.90f, 1.00f};
                        case ELEMENT_FIRE -> new float[]{1.00f, 0.45f, 0.20f};
                        case ELEMENT_EARTH -> new float[]{0.94f, 0.76f, 0.36f};
                        default -> new float[]{0.66f, 0.96f, 1.00f};
                    };
                }
            }
        }
        return new float[]{0.66f, 0.96f, 1.00f};
    }

    /**
     * 「踏剑腾挪 / 落地流云缓冲」立体修仙特效：
     * <ul>
     *     <li>3 条 3D 螺旋上升流云绸带（面向相机的立体渐变丝带，萦绕足下升腾）；</li>
     *     <li>8 瓣上扬 38° 的 3D 玉白流云青莲花瓣（立体盛放，彻底告别平面贴图感）；</li>
     *     <li>内层反旋道纹光环。</li>
     * </ul>
     */
    private static void renderCloudStepVfx(MatrixStack matrices, VertexConsumer vc, Vec3d camPos, VfxEvent ev, float t) {
        float fade = (1.0f - t) * (1.0f - t);
        float ease = 1.0f - (1.0f - t) * (1.0f - t) * (1.0f - t);
        int r = toByte(ev.r), g = toByte(ev.g), b = toByte(ev.b);

        // 1. 三条 3D 螺旋升腾流云绸带（真正立体环绕向上）
        int segs = 18;
        Vec3d[] pts = new Vec3d[segs];
        for (int s = 0; s < 3; s++) {
            float basePhase = s * (MathHelper.TAU / 3.0f) + t * 4.5f;
            for (int i = 0; i < segs; i++) {
                float u = i / (float) (segs - 1);
                float ang = basePhase + u * 3.8f;
                double rad = (0.55 + u * 0.95 + ease * 0.45) * ev.scale;
                double y = u * (1.35 + ease * 0.85);
                pts[i] = ev.from.add(MathHelper.cos(ang) * rad, y, MathHelper.sin(ang) * rad);
            }
            draw3DRibbon(matrices.peek(), vc, camPos, pts, segs, 0.13f * fade + 0.02f,
                    s == 1 ? 255 : r, s == 1 ? 255 : g, s == 1 ? 255 : b, (int) (215 * fade));
        }

        // 2. 八瓣向上翘起的 3D 青白云气莲瓣（立体碗状托足）
        matrices.push();
        matrices.translate(ev.from.x - camPos.x, ev.from.y - camPos.y, ev.from.z - camPos.z);
        float petalLen = (0.85f + ease * 1.10f) * ev.scale;
        float petalW = (0.28f + ease * 0.18f) * ev.scale;
        for (int k = 0; k < 8; k++) {
            float ang = t * 1.8f + k * (MathHelper.TAU / 8.0f);
            matrices.push();
            matrices.multiply(RotationAxis.POSITIVE_Y.rotation(-ang));
            matrices.translate(0.28f * ev.scale, 0.04f, 0.0f);
            // 向上扬起 32° -> 52°，立体莲瓣舒展
            matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(32.0f + ease * 20.0f));
            drawLotusPetal(matrices.peek(), vc, petalLen, petalW,
                    k % 2 == 0 ? r : 230, k % 2 == 0 ? g : 252, k % 2 == 0 ? b : 255, (int) (175 * fade));
            matrices.pop();
        }
        // 内层反旋灵光剑环
        float innerR = (0.45f + ease * 0.60f) * ev.scale;
        drawHorizontalRing(matrices.peek(), vc, innerR - 0.08f, innerR, 0.05f, 24, -t * 5.2f, 255, 255, 255, (int) (190 * fade));
        matrices.pop();
    }

    /**
     * 「踏剑腾挪」脚下真实原剑模型虚影（真正“踏剑凌云”：足下浮现一柄水平缓旋的半透明灵剑虚影）。
     */
    private static void renderCloudStepPhantomBlade(
            MinecraftClient client, ItemRenderer itemRenderer, VertexConsumer itemVc, Random random,
            MatrixStack matrices, Vec3d camPos, VfxEvent ev, float t
    ) {
        float fade = (1.0f - t) * (1.0f - t);
        if (fade <= 0.02f) return;
        Item item = Registries.ITEM.get(ev.swordItemRawId);
        ItemStack stack = item != Items.AIR ? new ItemStack(item) : new ItemStack(Items.DIAMOND_SWORD);
        BakedModel model = itemRenderer.getModel(stack, client.world, null, 0);

        float cr = MathHelper.lerp(0.65f, 1.0f, ev.r);
        float cg = MathHelper.lerp(0.65f, 1.0f, ev.g);
        float cb = MathHelper.lerp(0.65f, 1.0f, ev.b);

        matrices.push();
        matrices.translate(ev.from.x - camPos.x, ev.from.y + 0.08 + t * 0.18 - camPos.y, ev.from.z - camPos.z);
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(t * 140.0f));
        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(90.0f));
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(-45.0f));
        float sc = (1.45f + t * 0.25f) * ev.scale;
        matrices.scale(sc, sc, sc);
        matrices.translate(-0.5f, -0.5f, -0.5f);
        renderTintedModel(matrices.peek(), itemVc, model, random, cr, cg, cb, 0.55f * fade);
        matrices.pop();
    }

    /**
     * 「踏流云突刺」立体修仙特效：
     * <ul>
     *     <li>2 条反旋 3D 螺旋流云剑龙绸带沿 11.5 格突刺轴线破空盘旋；</li>
     *     <li>中段「右上 → 左下」38° 立体双层曲面斜劈斩浪（带立体纵深厚度）；</li>
     *     <li>3 道立体破空剑环。</li>
     * </ul>
     */
    private static void renderCloudThrustVfx(MatrixStack matrices, VertexConsumer vc, Vec3d camPos, VfxEvent ev, float t) {
        float fade = (1.0f - t) * (1.0f - t);
        float ease = 1.0f - (1.0f - t) * (1.0f - t) * (1.0f - t);
        int r = toByte(ev.r), g = toByte(ev.g), b = toByte(ev.b);

        Vec3d diff = ev.to.subtract(ev.from);
        double len = diff.length();
        if (len < 0.2) return;
        Vec3d dir = diff.normalize();
        Vec3d right = dir.crossProduct(new Vec3d(0.0, 1.0, 0.0));
        if (right.lengthSquared() < 1.0e-4) {
            right = new Vec3d(1.0, 0.0, 0.0);
        } else {
            right = right.normalize();
        }
        Vec3d up = right.crossProduct(dir).normalize();

        // 1. 两条 3D 立体反旋流云剑龙绸带（沿突刺全程高速盘旋穿出）
        int segs = 26;
        Vec3d[] dragonPts = new Vec3d[segs];
        double headFrac = Math.min(1.0, 0.28 + ease * 0.82);
        double tailFrac = Math.max(0.0, ease * 0.35 - 0.12);
        for (int s = 0; s < 2; s++) {
            float sign = s == 0 ? 1.0f : -1.0f;
            float phase = s * MathHelper.PI + t * 9.0f * sign;
            for (int i = 0; i < segs; i++) {
                float u = i / (float) (segs - 1);
                double along = MathHelper.lerp(u, tailFrac, headFrac) * len;
                float envelope = MathHelper.sin(u * MathHelper.PI);
                float ang = phase + u * 8.5f * sign;
                double rad = (0.15 + 0.62 * envelope) * ev.scale;
                dragonPts[i] = ev.from.add(dir.multiply(along))
                        .add(right.multiply(MathHelper.cos(ang) * rad))
                        .add(up.multiply(MathHelper.sin(ang) * rad));
            }
            draw3DRibbon(matrices.peek(), vc, camPos, dragonPts, segs,
                    (s == 0 ? 0.20f : 0.13f) * fade + 0.03f,
                    s == 0 ? r : 255, s == 0 ? g : 255, s == 0 ? b : 255, (int) (235 * fade));
        }

        // 2. 立体「右上 → 左下」38° 斜劈双层曲面剑芒（带前倾立体弧面，不再扁平）
        float yawDeg = (float) (Math.atan2(-dir.x, dir.z) * MathHelper.DEGREES_PER_RADIAN);
        float horiz = MathHelper.sqrt((float) (dir.x * dir.x + dir.z * dir.z));
        float pitchDeg = (float) (Math.atan2(dir.y, horiz) * MathHelper.DEGREES_PER_RADIAN);

        Vec3d slashCenter = ev.from.lerp(ev.to, 0.28);
        matrices.push();
        matrices.translate(slashCenter.x - camPos.x, slashCenter.y - camPos.y, slashCenter.z - camPos.z);
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-yawDeg));
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(-38.0f));
        float slashR = (1.75f + 2.10f * ease) * ev.scale;
        // 立体双面倾斜斩浪（上下微张形成 3D V 形剑气刃面）
        matrices.push();
        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(10.0f));
        drawCrescentArc(matrices.peek(), vc, slashR, 0.46f * fade + 0.07f, 24,
                -1.45f, 1.45f, r, g, b, (int) (225 * fade));
        matrices.pop();
        matrices.push();
        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-10.0f));
        drawCrescentArc(matrices.peek(), vc, slashR * 0.94f, 0.20f * fade + 0.04f, 24,
                -1.30f, 1.30f, 255, 255, 255, (int) (245 * fade));
        matrices.pop();
        matrices.pop();

        // 3. 三道破空流云环
        for (int k = 0; k < 3; k++) {
            float frac = 0.18f + k * 0.28f;
            Vec3d ringPos = ev.from.lerp(ev.to, frac);
            float rr = (0.38f + (0.72f + k * 0.24f) * ease) * ev.scale;
            matrices.push();
            matrices.translate(ringPos.x - camPos.x, ringPos.y - camPos.y, ringPos.z - camPos.z);
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-yawDeg - 90.0f));
            matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(pitchDeg + 90.0f));
            drawHorizontalRing(matrices.peek(), vc, Math.max(0.05f, rr - 0.14f), rr, 0.0f, 24, t * (6.5f + k * 2.0f),
                    k == 1 ? 255 : r, k == 1 ? 255 : g, k == 1 ? 255 : b, (int) (185 * fade));
            matrices.pop();
        }
    }

    /**
     * 「踏流云突刺」3 柄伴飞半透明虚影分剑：沿突刺螺旋轨道随剑主破空穿出。
     */
    private static void renderCloudThrustPhantomBlades(
            MinecraftClient client, ItemRenderer itemRenderer, VertexConsumer itemVc, Random random,
            MatrixStack matrices, Vec3d camPos, VfxEvent ev, float t
    ) {
        float fade = MathHelper.sin(t * MathHelper.PI);
        if (fade <= 0.02f) return;
        Vec3d diff = ev.to.subtract(ev.from);
        double len = diff.length();
        if (len < 0.2) return;
        Vec3d dir = diff.normalize();
        Vec3d right = dir.crossProduct(new Vec3d(0.0, 1.0, 0.0));
        right = right.lengthSquared() > 1.0e-4 ? right.normalize() : new Vec3d(1.0, 0.0, 0.0);
        Vec3d up = right.crossProduct(dir).normalize();

        Item item = Registries.ITEM.get(ev.swordItemRawId);
        ItemStack stack = item != Items.AIR ? new ItemStack(item) : new ItemStack(Items.DIAMOND_SWORD);
        BakedModel model = itemRenderer.getModel(stack, client.world, null, 0);

        float cr = MathHelper.lerp(0.62f, 1.0f, ev.r);
        float cg = MathHelper.lerp(0.62f, 1.0f, ev.g);
        float cb = MathHelper.lerp(0.62f, 1.0f, ev.b);
        float yawDeg = (float) (Math.atan2(-dir.x, dir.z) * MathHelper.DEGREES_PER_RADIAN);
        float horiz = MathHelper.sqrt((float) (dir.x * dir.x + dir.z * dir.z));
        float pitchDeg = (float) (Math.atan2(dir.y, horiz) * MathHelper.DEGREES_PER_RADIAN);

        for (int k = 0; k < 3; k++) {
            float u = MathHelper.clamp(t * 1.15f - k * 0.08f, 0.0f, 1.0f);
            float ang = k * (MathHelper.TAU / 3.0f) + t * 10.0f;
            double rad = 0.65 * ev.scale;
            Vec3d pos = ev.from.add(dir.multiply(u * len))
                    .add(right.multiply(MathHelper.cos(ang) * rad))
                    .add(up.multiply(MathHelper.sin(ang) * rad));
            matrices.push();
            matrices.translate(pos.x - camPos.x, pos.y - camPos.y, pos.z - camPos.z);
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-yawDeg - 90.0f));
            matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(pitchDeg));
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(90.0f));
            matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(-45.0f));
            matrices.scale(1.15f, 1.15f, 1.15f);
            matrices.translate(-0.5f, -0.5f, -0.5f);
            renderTintedModel(matrices.peek(), itemVc, model, random, cr, cg, cb, 0.45f * fade);
            matrices.pop();
        }
    }

    /**
     * 「滞空 / 疾跑流云连斩」：两条真正的 3D 螺旋上升玉白云气丝带缠绕目标攀升。
     */
    private static void renderCloudComboVfx(MatrixStack matrices, VertexConsumer vc, Vec3d camPos, VfxEvent ev, float t) {
        float fade = (1.0f - t) * (1.0f - t);
        int r = toByte(ev.r), g = toByte(ev.g), b = toByte(ev.b);

        int segs = 18;
        Vec3d[] pts = new Vec3d[segs];
        for (int s = 0; s < 2; s++) {
            float baseAng = s * MathHelper.PI + t * 7.5f;
            for (int i = 0; i < segs; i++) {
                float u = i / (float) (segs - 1);
                float ang = baseAng + u * 4.8f;
                double rad = (0.75 + u * 0.55 + t * 0.35) * ev.scale;
                double y = -0.65 + u * 1.95 + t * 0.45;
                pts[i] = ev.to.add(MathHelper.cos(ang) * rad, y, MathHelper.sin(ang) * rad);
            }
            draw3DRibbon(matrices.peek(), vc, camPos, pts, segs, 0.13f * fade + 0.02f,
                    s == 0 ? r : 255, s == 0 ? g : 255, s == 0 ? b : 255, (int) (210 * fade));
        }
    }

    /**
     * 「云坠下劈」立体修仙大招特效：
     * <ul>
     *     <li>3 条 3D 螺旋青白云龙沿实际斜劈轨迹（起劈点 → 落点）盘旋贯地；</li>
     *     <li>12 瓣立体上扬绽放的巨型「流云剑莲」；</li>
     *     <li>三层反旋流云剑气震环。</li>
     * </ul>
     */
    private static void renderCloudSlamVfx(MatrixStack matrices, VertexConsumer vc, Vec3d camPos, VfxEvent ev, float t) {
        float fade = (1.0f - t) * (1.0f - t);
        float ease = 1.0f - (1.0f - t) * (1.0f - t) * (1.0f - t);
        int r = toByte(ev.r), g = toByte(ev.g), b = toByte(ev.b);

        // 1. 沿实际斜劈轨迹（ev.from -> ev.to）的三股 3D 立体螺旋剑气柱
        Vec3d topWorld = ev.from.distanceTo(ev.to) >= 1.8 ? ev.from : ev.to.add(0.0, 6.0, 0.0);
        Vec3d axisVec = topWorld.subtract(ev.to);
        double axisLen = Math.min(13.0, Math.max(3.5, axisVec.length()));
        Vec3d axisDir = axisVec.normalize();
        Vec3d right = axisDir.crossProduct(new Vec3d(1.0, 0.0, 0.0));
        if (right.lengthSquared() < 1.0e-4) {
            right = axisDir.crossProduct(new Vec3d(0.0, 0.0, 1.0));
        }
        right = right.normalize();
        Vec3d fwd = right.crossProduct(axisDir).normalize();

        int segs = 22;
        Vec3d[] vortexPts = new Vec3d[segs];
        for (int s = 0; s < 3; s++) {
            float baseAng = s * (MathHelper.TAU / 3.0f) + t * 8.0f;
            for (int i = 0; i < segs; i++) {
                float u = i / (float) (segs - 1);
                float ang = baseAng + u * 6.5f;
                double rad = (0.35 + (1.0 - u) * 1.45 * ease + u * 0.45);
                vortexPts[i] = ev.to.add(axisDir.multiply(u * axisLen))
                        .add(right.multiply(MathHelper.cos(ang) * rad))
                        .add(fwd.multiply(MathHelper.sin(ang) * rad));
            }
            draw3DRibbon(matrices.peek(), vc, camPos, vortexPts, segs, 0.22f * fade + 0.04f,
                    s == 1 ? 255 : r, s == 1 ? 255 : g, s == 1 ? 255 : b, (int) (220 * fade));
        }

        // 2. 地面 12 瓣立体上扬盛放的「流云剑莲」+ 三层反旋流云震环
        matrices.push();
        matrices.translate(ev.to.x - camPos.x, ev.to.y - camPos.y, ev.to.z - camPos.z);

        float petalLen = 1.6f + 3.4f * ease;
        float petalW = 0.52f + 0.35f * ease;
        for (int k = 0; k < 12; k++) {
            float ang = t * 1.4f + k * (MathHelper.TAU / 12.0f);
            matrices.push();
            matrices.multiply(RotationAxis.POSITIVE_Y.rotation(-ang));
            matrices.translate(0.45f, 0.06f, 0.0f);
            // 内外两层交替扬起 22° / 44°，立体盛放如青莲剑阵
            float liftDeg = (k % 2 == 0 ? 24.0f : 46.0f) + ease * 10.0f;
            matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(liftDeg));
            drawLotusPetal(matrices.peek(), vc, petalLen, petalW,
                    k % 2 == 0 ? r : 240, k % 2 == 0 ? g : 252, k % 2 == 0 ? b : 255, (int) (185 * fade));
            matrices.pop();
        }

        float maxR = 5.3f * ease;
        drawHorizontalRing(matrices.peek(), vc, Math.max(0.1f, maxR - 0.55f), maxR, 0.05f, 44, t * 2.5f, r, g, b, (int) (225 * fade));
        drawHorizontalRing(matrices.peek(), vc, Math.max(0.1f, maxR * 0.68f - 0.26f), maxR * 0.68f, 0.075f, 36, -t * 4.0f, 255, 255, 255, (int) (210 * fade));
        matrices.pop();
    }

    /**
     * 「云坠下劈」8 柄半透明灵剑虚影自落点八方破地斜冲而出，随后升腾消散！
     */
    private static void renderCloudSlamPhantomBlades(
            MinecraftClient client, ItemRenderer itemRenderer, VertexConsumer itemVc, Random random,
            MatrixStack matrices, Vec3d camPos, VfxEvent ev, float t
    ) {
        float fade = (1.0f - t) * (1.0f - t);
        if (fade <= 0.02f) return;
        float ease = 1.0f - (1.0f - t) * (1.0f - t) * (1.0f - t);

        Item item = Registries.ITEM.get(ev.swordItemRawId);
        ItemStack stack = item != Items.AIR ? new ItemStack(item) : new ItemStack(Items.DIAMOND_SWORD);
        BakedModel model = itemRenderer.getModel(stack, client.world, null, 0);

        float cr = MathHelper.lerp(0.62f, 1.0f, ev.r);
        float cg = MathHelper.lerp(0.62f, 1.0f, ev.g);
        float cb = MathHelper.lerp(0.62f, 1.0f, ev.b);

        for (int k = 0; k < 8; k++) {
            float ang = k * (MathHelper.TAU / 8.0f) + 0.25f;
            float ca = MathHelper.cos(ang), sa = MathHelper.sin(ang);
            double dist = 1.05 + ease * 2.85;
            double y = 0.20 + ease * 1.85;
            Vec3d pos = ev.to.add(ca * dist, y, sa * dist);
            // 剑尖朝八方外上方 42° 破土冲出
            Vec3d dir = new Vec3d(ca * 0.74, 0.67, sa * 0.74).normalize();
            float yawDeg = (float) (Math.atan2(-dir.x, dir.z) * MathHelper.DEGREES_PER_RADIAN);
            float horiz = MathHelper.sqrt((float) (dir.x * dir.x + dir.z * dir.z));
            float pitchDeg = (float) (Math.atan2(dir.y, horiz) * MathHelper.DEGREES_PER_RADIAN);

            matrices.push();
            matrices.translate(pos.x - camPos.x, pos.y - camPos.y, pos.z - camPos.z);
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-yawDeg - 90.0f));
            matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(pitchDeg));
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(90.0f));
            matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(-45.0f));
            matrices.scale(1.32f, 1.32f, 1.32f);
            matrices.translate(-0.5f, -0.5f, -0.5f);
            renderTintedModel(matrices.peek(), itemVc, model, random, cr, cg, cb, 0.52f * fade);
            matrices.pop();
        }
    }

    private static void renderSwiftFollowSlashes(MatrixStack matrices, VertexConsumer vc, Vec3d camPos, VfxEvent ev, float t) {
        int r = toByte(ev.r), g = toByte(ev.g), b = toByte(ev.b);
        Vec3d dir = ev.to.subtract(ev.from);
        float yaw = dir.lengthSquared() > 1.0e-4
                ? (float) (Math.atan2(-dir.x, dir.z) * MathHelper.DEGREES_PER_RADIAN)
                : 0.0f;

        matrices.push();
        matrices.translate(ev.to.x - camPos.x, ev.to.y - camPos.y, ev.to.z - camPos.z);
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-yaw));

        float t1 = MathHelper.clamp((t - 0.08f) / 0.70f, 0.0f, 1.0f);
        if (t1 > 0.01f && t1 < 0.99f) {
            float f1 = (1.0f - t1) * (1.0f - t1);
            matrices.push();
            matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(38.0f));
            drawCrescentArc(matrices.peek(), vc, (1.15f + t1 * 0.95f) * ev.scale, 0.28f * f1 + 0.06f, 18,
                    -1.25f, 1.25f, r, g, b, (int) (230 * f1));
            matrices.pop();
        }

        float t2 = MathHelper.clamp((t - 0.28f) / 0.72f, 0.0f, 1.0f);
        if (t2 > 0.01f && t2 < 0.99f) {
            float f2 = (1.0f - t2) * (1.0f - t2);
            matrices.push();
            matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(-38.0f));
            drawCrescentArc(matrices.peek(), vc, (1.25f + t2 * 1.05f) * ev.scale, 0.28f * f2 + 0.06f, 18,
                    -1.25f, 1.25f, 255, 255, 255, (int) (235 * f2));
            matrices.pop();
        }
        matrices.pop();
    }

    private static void renderSwiftFollowPhantomBlades(
            MinecraftClient client, ItemRenderer itemRenderer, VertexConsumer itemVc, Random random,
            MatrixStack matrices, Vec3d camPos, VfxEvent ev, float t
    ) {
        Item item = Registries.ITEM.get(ev.swordItemRawId);
        ItemStack stack = item != Items.AIR ? new ItemStack(item) : new ItemStack(Items.DIAMOND_SWORD);
        BakedModel model = itemRenderer.getModel(stack, client.world, null, 0);

        Vec3d fwd = ev.to.subtract(ev.from);
        fwd = fwd.lengthSquared() > 1.0e-4 ? fwd.normalize() : new Vec3d(0.0, 0.0, 1.0);
        Vec3d right = fwd.crossProduct(new Vec3d(0.0, 1.0, 0.0));
        right = right.lengthSquared() > 1.0e-4 ? right.normalize() : new Vec3d(1.0, 0.0, 0.0);
        Vec3d up = right.crossProduct(fwd).normalize();

        float cr = MathHelper.lerp(0.60f, 1.0f, ev.r);
        float cg = MathHelper.lerp(0.60f, 1.0f, ev.g);
        float cb = MathHelper.lerp(0.60f, 1.0f, ev.b);

        for (int s = 0; s < 2; s++) {
            float startT = s == 0 ? 0.0f : 0.24f;
            float u = MathHelper.clamp((t - startT) / 0.68f, 0.0f, 1.0f);
            if (u <= 0.01f || u >= 0.99f) {
                continue;
            }
            float sign = s == 0 ? 1.0f : -1.0f;
            float alpha = MathHelper.sin(u * MathHelper.PI) * 0.58f;
            Vec3d startPos = ev.to.add(right.multiply(sign * 2.1)).add(up.multiply(0.95)).subtract(fwd.multiply(1.4));
            Vec3d endPos = ev.to.add(right.multiply(-sign * 2.2)).add(up.multiply(-0.75)).add(fwd.multiply(1.5));
            Vec3d pos = startPos.lerp(endPos, u);
            Vec3d dir = endPos.subtract(startPos).normalize();

            float yawDeg = (float) (Math.atan2(-dir.x, dir.z) * MathHelper.DEGREES_PER_RADIAN);
            float horiz = MathHelper.sqrt((float) (dir.x * dir.x + dir.z * dir.z));
            float pitchDeg = (float) (Math.atan2(dir.y, horiz) * MathHelper.DEGREES_PER_RADIAN);

            matrices.push();
            matrices.translate(pos.x - camPos.x, pos.y - camPos.y, pos.z - camPos.z);
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-yawDeg - 90.0f));
            matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(pitchDeg));
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(90.0f));
            matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(-45.0f));
            matrices.scale(1.18f, 1.18f, 1.18f);
            matrices.translate(-0.5f, -0.5f, -0.5f);
            renderTintedModel(matrices.peek(), itemVc, model, random, cr, cg, cb, alpha);
            matrices.pop();
        }
    }

    /**
     * 绘制面向相机的 3D 立体渐细流云绸带（任意角度观看均饱满立体）。
     */
    private static void draw3DRibbon(
            MatrixStack.Entry entry, VertexConsumer vc, Vec3d camPos,
            Vec3d[] pts, int count, float maxWidth,
            int r, int g, int b, int maxAlpha
    ) {
        if (count < 2 || maxAlpha <= 2) return;
        for (int i = 0; i < count - 1; i++) {
            Vec3d w0 = pts[i];
            Vec3d w1 = pts[i + 1];
            if (w0 == null || w1 == null) continue;
            Vec3d seg = w1.subtract(w0);
            if (seg.lengthSquared() < 1.0e-5) continue;

            float u0 = i / (float) (count - 1);
            float u1 = (i + 1) / (float) (count - 1);
            float env0 = MathHelper.sin(u0 * MathHelper.PI);
            float env1 = MathHelper.sin(u1 * MathHelper.PI);
            float width0 = maxWidth * env0;
            float width1 = maxWidth * env1;
            int a0 = MathHelper.clamp((int) (maxAlpha * env0), 0, 255);
            int a1 = MathHelper.clamp((int) (maxAlpha * env1), 0, 255);

            Vec3d side = seg.crossProduct(camPos.subtract(w0));
            if (side.lengthSquared() < 1.0e-5) {
                side = new Vec3d(0.0, 1.0, 0.0);
            } else {
                side = side.normalize();
            }
            Vec3d p0 = w0.subtract(camPos);
            Vec3d p1 = w1.subtract(camPos);
            emitWorldQuad(entry, vc,
                    p0.subtract(side.multiply(width0)), p0.add(side.multiply(width0)),
                    p1.add(side.multiply(width1)), p1.subtract(side.multiply(width1)),
                    r, g, b, a0, a1);
        }
    }

    /**
     * 绘制一片立体修仙云气莲瓣（沿 +X 伸展、中间微拱、叶尖收尖）。
     */
    private static void drawLotusPetal(
            MatrixStack.Entry entry, VertexConsumer vc,
            float len, float halfW,
            int r, int g, int b, int alpha
    ) {
        if (alpha <= 2) return;
        float midX = len * 0.45f;
        float midArch = len * 0.10f;
        // 后半瓣（根部 -> 中腹微拱）
        emitHorizontalQuad(entry, vc,
                0.0f, 0.0f, -halfW * 0.25f,
                0.0f, 0.0f, halfW * 0.25f,
                midX, midArch, halfW,
                midX, midArch, -halfW,
                r, g, b, (int) (alpha * 0.55f), alpha);
        // 前半瓣（中腹 -> 尖端微翘）
        emitHorizontalQuad(entry, vc,
                midX, midArch, -halfW,
                midX, midArch, halfW,
                len, midArch * 1.45f, 0.02f,
                len, midArch * 1.45f, -0.02f,
                r, g, b, alpha, 0);
    }

    private static void drawCrescentArc(
            MatrixStack.Entry entry, VertexConsumer vc,
            float radius, float width, int segs,
            float aStart, float aEnd,
            int r, int g, int b, int maxAlpha
    ) {
        if (maxAlpha <= 2) return;
        for (int i = 0; i < segs; i++) {
            float u0 = i / (float) segs;
            float u1 = (i + 1) / (float) segs;
            float a0 = MathHelper.lerp(u0, aStart, aEnd);
            float a1 = MathHelper.lerp(u1, aStart, aEnd);
            float w0 = width * MathHelper.sin(u0 * MathHelper.PI);
            float w1 = width * MathHelper.sin(u1 * MathHelper.PI);
            int al0 = MathHelper.clamp((int) (maxAlpha * MathHelper.sin(u0 * MathHelper.PI)), 0, 255);
            int al1 = MathHelper.clamp((int) (maxAlpha * MathHelper.sin(u1 * MathHelper.PI)), 0, 255);

            float c0 = MathHelper.cos(a0), s0 = MathHelper.sin(a0);
            float c1 = MathHelper.cos(a1), s1 = MathHelper.sin(a1);
            emitHorizontalQuad(entry, vc,
                    c0 * (radius - w0), 0.0f, s0 * (radius - w0),
                    c0 * (radius + w0), 0.0f, s0 * (radius + w0),
                    c1 * (radius + w1), 0.0f, s1 * (radius + w1),
                    c1 * (radius - w1), 0.0f, s1 * (radius - w1),
                    r, g, b, al0, al1);
        }
    }

    private static void drawHorizontalRing(
            MatrixStack.Entry entry, VertexConsumer vc,
            float innerR, float outerR, float y,
            int segs, float rot,
            int r, int g, int b, int a
    ) {
        if (outerR <= innerR || a <= 2) return;
        for (int i = 0; i < segs; i++) {
            float a0 = rot + (i / (float) segs) * MathHelper.TAU;
            float a1 = rot + ((i + 1) / (float) segs) * MathHelper.TAU;
            float c0 = MathHelper.cos(a0), s0 = MathHelper.sin(a0);
            float c1 = MathHelper.cos(a1), s1 = MathHelper.sin(a1);
            emitHorizontalQuad(entry, vc,
                    c0 * innerR, y, s0 * innerR,
                    c1 * innerR, y, s1 * innerR,
                    c1 * outerR, y, s1 * outerR,
                    c0 * outerR, y, s0 * outerR,
                    r, g, b, a, a);
        }
    }

    private static void emitHorizontalQuad(
            MatrixStack.Entry entry, VertexConsumer vc,
            float x0, float y0, float z0,
            float x1, float y1, float z1,
            float x2, float y2, float z2,
            float x3, float y3, float z3,
            int r, int g, int b, int a0, int a1
    ) {
        vc.vertex(entry, x0, y0, z0).color(r, g, b, a0).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
        vc.vertex(entry, x1, y1, z1).color(r, g, b, a0).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
        vc.vertex(entry, x2, y2, z2).color(255, 255, 255, a1).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
        vc.vertex(entry, x3, y3, z3).color(255, 255, 255, a1).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
    }

    private static void emitWorldQuad(
            MatrixStack.Entry entry, VertexConsumer vc,
            Vec3d p0, Vec3d p1, Vec3d p2, Vec3d p3,
            int r, int g, int b, int a0, int a1
    ) {
        vc.vertex(entry, (float) p0.x, (float) p0.y, (float) p0.z).color(r, g, b, a0).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
        vc.vertex(entry, (float) p1.x, (float) p1.y, (float) p1.z).color(r, g, b, a0).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
        vc.vertex(entry, (float) p2.x, (float) p2.y, (float) p2.z).color(255, 255, 255, a1).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
        vc.vertex(entry, (float) p3.x, (float) p3.y, (float) p3.z).color(255, 255, 255, a1).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
    }

    private static void renderTintedModel(
            MatrixStack.Entry entry, VertexConsumer vc, BakedModel model, Random random,
            float r, float g, float b, float alpha
    ) {
        for (Direction dir : Direction.values()) {
            random.setSeed(77L);
            for (BakedQuad quad : model.getQuads(null, dir, random)) {
                vc.quad(entry, quad, r, g, b, alpha, FULLBRIGHT, OverlayTexture.DEFAULT_UV);
            }
        }
        random.setSeed(77L);
        for (BakedQuad quad : model.getQuads(null, null, random)) {
            vc.quad(entry, quad, r, g, b, alpha, FULLBRIGHT, OverlayTexture.DEFAULT_UV);
        }
    }

    private static int toByte(float v) {
        return MathHelper.clamp((int) (v * 255.0f), 0, 255);
    }

    private record VfxEvent(
            int kind,
            Vec3d from,
            Vec3d to,
            int swordItemRawId,
            float r, float g, float b,
            float scale,
            float durationSec,
            long startNano
    ) {
    }
}

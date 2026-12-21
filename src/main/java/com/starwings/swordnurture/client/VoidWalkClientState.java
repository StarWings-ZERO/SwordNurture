package com.starwings.swordnurture.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.starwings.swordnurture.network.SyncVoidWalkStatePayload;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.entity.Entity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.util.math.MathHelper;

import java.util.HashSet;
import java.util.Set;

/**
 * 「斩破虚空」客户端状态管理与虚空行走 HUD 视觉氛围渲染。
 */
public final class VoidWalkClientState {
    private static final Set<Integer> VOID_WALKING_IDS = new HashSet<>();

    private static boolean localVoidWalking = false;
    private static int localSpiritEnergy = 0;
    private static int localMaxSpiritEnergy = 1;
    private static int localDrainPerSec = 0;
    private static boolean localCanExitHere = false;
    private static float vignetteAlpha = 0.0f;

    private VoidWalkClientState() {
    }

    public static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.world == null || client.player == null) {
                clear();
                return;
            }
            if (localVoidWalking) {
                vignetteAlpha = Math.min(1.0f, vignetteAlpha + 0.14f);
                if (client.player.age % 3 == 0) {
                    double ox = (client.world.random.nextDouble() - 0.5) * 1.4;
                    double oy = client.world.random.nextDouble() * 1.8;
                    double oz = (client.world.random.nextDouble() - 0.5) * 1.4;
                    client.world.addParticle(
                            ParticleTypes.PORTAL,
                            client.player.getX() + ox,
                            client.player.getY() + oy,
                            client.player.getZ() + oz,
                            0.0, 0.02, 0.0
                    );
                }
            } else {
                vignetteAlpha = Math.max(0.0f, vignetteAlpha - 0.16f);
            }
        });

        HudRenderCallback.EVENT.register(VoidWalkClientState::onHudRender);
    }

    public static void clear() {
        VOID_WALKING_IDS.clear();
        localVoidWalking = false;
        localSpiritEnergy = 0;
        localMaxSpiritEnergy = 1;
        localDrainPerSec = 0;
        localCanExitHere = false;
        vignetteAlpha = 0.0f;
    }

    public static void onSyncState(SyncVoidWalkStatePayload payload) {
        MinecraftClient client = MinecraftClient.getInstance();
        int id = payload.playerEntityId();
        if (payload.active()) {
            VOID_WALKING_IDS.add(id);
        } else {
            VOID_WALKING_IDS.remove(id);
        }

        if (client.player != null && client.player.getId() == id) {
            localVoidWalking = payload.active();
            localSpiritEnergy = payload.spiritEnergy();
            localMaxSpiritEnergy = Math.max(1, payload.maxSpiritEnergy());
            localDrainPerSec = payload.drainPerSec();
            localCanExitHere = payload.canExitHere();
            if (!payload.active()) {
                client.player.noClip = client.player.isSpectator();
                client.player.setNoGravity(false);
            }
        }

        if (payload.triggerSlashAnim() && client.world != null) {
            Entity entity = client.world.getEntityById(id);
            if (entity instanceof AbstractClientPlayerEntity acp) {
                SpaceArtsAnimator.playVoidSlash(acp);
            }
        }
    }

    public static boolean isVoidWalking(int entityId) {
        return VOID_WALKING_IDS.contains(entityId);
    }

    public static boolean isLocalVoidWalking() {
        return localVoidWalking;
    }

    public static boolean canLocalExitHere() {
        return localCanExitHere;
    }

    private static void onHudRender(DrawContext context, RenderTickCounter tickCounter) {
        if (vignetteAlpha <= 0.01f) {
            return;
        }
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null || client.world == null) {
            return;
        }

        int width = context.getScaledWindowWidth();
        int height = context.getScaledWindowHeight();

        // 灵力危急（剩余不足 4 秒）时转为暗红脉冲警示，平时为深空靛紫虚空边缘
        boolean critical = localVoidWalking && localDrainPerSec > 0 && localSpiritEnergy <= localDrainPerSec * 4;
        float pulse = 0.78f + 0.22f * MathHelper.sin((client.player.age + tickCounter.getTickDelta(false)) * (critical ? 0.45f : 0.14f));
        int baseAlpha = MathHelper.clamp((int) (vignetteAlpha * (critical ? 125 : 92) * pulse), 0, 160);
        int edgeRgb = critical ? 0x9E1438 : (localCanExitHere ? 0x264B7A : 0x3B1A6E);

        RenderSystem.enableBlend();
        int borderH = Math.max(18, height / 9);
        int borderW = Math.max(20, width / 12);
        int edgeColor = (baseAlpha << 24) | edgeRgb;
        int transparent = edgeRgb; // alpha = 0

        // 顶部与底部虚空暗角渐变
        context.fillGradient(0, 0, width, borderH, edgeColor, transparent);
        context.fillGradient(0, height - borderH, width, height, transparent, edgeColor);

        // 左右两侧柔和暗边
        int sideAlpha = MathHelper.clamp((int) (baseAlpha * 0.55f), 0, 120);
        int sideColor = (sideAlpha << 24) | edgeRgb;
        context.fill(0, 0, borderW / 2, height, sideColor);
        context.fill(width - borderW / 2, 0, width, height, sideColor);
        RenderSystem.disableBlend();
    }
}

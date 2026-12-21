package com.starwings.swordnurture.client;

import com.starwings.swordnurture.combat.SpaceArtsManager;
import com.starwings.swordnurture.combat.SpacePathHelper;
import com.starwings.swordnurture.component.SwordArt;
import com.starwings.swordnurture.component.SwordNurtureData;
import com.starwings.swordnurture.entity.SwordMountEntity;
import com.starwings.swordnurture.network.FlashSlashVfxPayload;
import com.starwings.swordnurture.registry.ModComponents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.client.render.entity.PlayerEntityRenderer;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.client.render.item.ItemRenderer;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.render.model.BakedQuad;
import net.minecraft.client.texture.SpriteAtlasTexture;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * 空间系神通客户端预览、视角跟随轨迹突进与 3D 视效渲染：
 * <ul>
 *     <li>按住 {@code C} 蓄势「瞬身斩」时：贴合地面凹凸高亮攻击范围，并同步沿路径预览 4 道不同挥剑姿态的半透明虚影；</li>
 *     <li>松开 {@code C} 释放后：本地玩家（与御剑坐骑）按轨迹分帧推进，视角全程跟随起伏落地，并延长残影留存时间（无十字/交叉线）。</li>
 * </ul>
 */
public class SpaceArtsClientRenderer {
    private static final Identifier WHITE_TEX = Identifier.ofVanilla("textures/misc/white.png");
    private static final int FULLBRIGHT = LightmapTextureManager.MAX_LIGHT_COORDINATE;
    private static final float FLASH_GHOST_LIFE_SEC = 1.25f;
    private static final double SLASH_HIT_RADIUS = 2.35;

    private static final List<FlashSlashEffect> FLASH_EFFECTS = new ArrayList<>();

    private static boolean flashPreviewHeld = false;
    private static ClientDashState activeLocalDash = null;

    public static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.world == null || client.player == null) {
                FLASH_EFFECTS.clear();
                flashPreviewHeld = false;
                activeLocalDash = null;
                return;
            }
            SpaceArtsAnimator.setPreviewActive(client.player, isFlashPreviewing(client.player.getId()));

            // 御剑期间执行「瞬身斩」时由客户端 Tick 驱动坐骑平滑贴地推进，保持视角平顺跟随
            if (activeLocalDash != null && activeLocalDash.ridingSword) {
                if (client.player.getVehicle() instanceof SwordMountEntity mount) {
                    activeLocalDash.elapsedTicks++;
                    float frac = MathHelper.clamp((float) activeLocalDash.elapsedTicks / activeLocalDash.totalTicks, 0.0f, 1.0f);
                    Vec3d nextPos = SpacePathHelper.samplePath(activeLocalDash.pathPoints, frac);
                    mount.noClip = true;
                    mount.setVelocity(nextPos.subtract(mount.getPos()));
                    mount.setPosition(nextPos.x, nextPos.y, nextPos.z);
                    mount.fallDistance = 0.0f;
                    if (activeLocalDash.elapsedTicks >= activeLocalDash.totalTicks) {
                        mount.noClip = false;
                        activeLocalDash = null;
                    }
                } else {
                    activeLocalDash = null;
                }
            }
        });

        WorldRenderEvents.LAST.register(SpaceArtsClientRenderer::onWorldRenderLast);
    }

    public static void setFlashPreviewHeld(boolean held) {
        boolean changed = (flashPreviewHeld != held);
        flashPreviewHeld = held;
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player != null) {
            boolean active = isFlashPreviewing(client.player.getId());
            SpaceArtsAnimator.setPreviewActive(client.player, active);
            if (changed && client.getNetworkHandler() != null) {
                net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.send(
                        new com.starwings.swordnurture.network.SyncPlayerAnimStatePayload(
                                client.player.getId(),
                                com.starwings.swordnurture.network.SyncPlayerAnimStatePayload.ANIM_FLASH_PREVIEW,
                                active
                        ));
            }
        }
    }

    public static boolean isFlashPreviewHeld() {
        return flashPreviewHeld;
    }

    public static boolean isFlashPreviewing(int entityId) {
        if (!flashPreviewHeld) {
            return false;
        }
        MinecraftClient client = MinecraftClient.getInstance();
        return client.player != null
                && client.player.getId() == entityId
                && client.currentScreen == null
                && !client.player.hasVehicle();
    }

    /**
     * 供 {@link com.starwings.swordnurture.mixin.SkyCleaveClientPlayerMixin} 调用：
     * 在「瞬身斩」突进期间平滑沿轨迹移动玩家，使视角丝滑跟随轨迹而非瞬间跳变。
     */
    public static boolean handleLocalDashTravel(ClientPlayerEntity player) {
        if (activeLocalDash == null || activeLocalDash.ridingSword) {
            return false;
        }
        activeLocalDash.elapsedTicks++;
        float frac = MathHelper.clamp((float) activeLocalDash.elapsedTicks / activeLocalDash.totalTicks, 0.0f, 1.0f);
        Vec3d nextPos = SpacePathHelper.samplePath(activeLocalDash.pathPoints, frac);

        player.noClip = true;
        player.setVelocity(nextPos.subtract(player.getPos()));
        player.setPosition(nextPos.x, nextPos.y, nextPos.z);
        player.fallDistance = 0.0f;

        if (activeLocalDash.elapsedTicks >= activeLocalDash.totalTicks) {
            player.noClip = player.isSpectator();
            List<Vec3d> pts = activeLocalDash.pathPoints;
            if (pts.size() >= 2) {
                Vec3d tailDir = pts.get(pts.size() - 1).subtract(pts.get(pts.size() - 2));
                if (tailDir.lengthSquared() > 1.0e-4) {
                    Vec3d carry = tailDir.normalize().multiply(0.28);
                    player.setVelocity(carry.x, Math.max(0.02, carry.y * 0.4), carry.z);
                }
            }
            activeLocalDash = null;
        }
        return true;
    }

    public static void onFlashSlashVfx(FlashSlashVfxPayload payload) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.world == null || payload.pathPoints() == null || payload.pathPoints().size() < 2) {
            return;
        }

        if (client.player != null && payload.ownerEntityId() == client.player.getId()) {
            activeLocalDash = new ClientDashState(
                    payload.pathPoints(),
                    payload.ridingSword(),
                    Math.max(1, payload.dashTicks())
            );
        }

        Item swordItem = Registries.ITEM.get(payload.itemRawId());
        ItemStack swordStack = swordItem != Items.AIR ? new ItemStack(swordItem) : new ItemStack(Items.DIAMOND_SWORD);

        float dashSec = Math.max(1, payload.dashTicks()) * 0.05f;
        Entity owner = client.world.getEntityById(payload.ownerEntityId());
        if (owner instanceof AbstractClientPlayerEntity playerEntity) {
            SpaceArtsAnimator.playFlashSlash(playerEntity);
        }

        FLASH_EFFECTS.add(new FlashSlashEffect(
                payload.ownerEntityId(),
                payload.pathPoints(),
                payload.yaw(),
                payload.pitch(),
                payload.ridingSword(),
                swordStack,
                payload.r(), payload.g(), payload.b(),
                dashSec,
                System.nanoTime()
        ));
    }

    private static void onWorldRenderLast(WorldRenderContext context) {
        MinecraftClient client = MinecraftClient.getInstance();
        MatrixStack matrices = context.matrixStack();
        VertexConsumerProvider consumers = context.consumers();
        if (client.world == null || client.player == null || matrices == null || consumers == null) {
            return;
        }

        boolean showPreview = flashPreviewHeld && client.currentScreen == null;
        if (!showPreview && FLASH_EFFECTS.isEmpty()) {
            return;
        }

        Camera camera = context.camera();
        Vec3d camPos = camera.getPos();
        long now = System.nanoTime();
        boolean flushed = false;

        if (showPreview) {
            renderFlashSlashPreview(client, matrices, consumers, camPos, context.tickCounter().getTickDelta(false), now);
            flushed = true;
        }

        Iterator<FlashSlashEffect> flashIt = FLASH_EFFECTS.iterator();
        while (flashIt.hasNext()) {
            FlashSlashEffect ev = flashIt.next();
            float ageSec = (float) ((now - ev.startNano) / 1_000_000_000.0);
            float maxLife = ev.dashDurationSec + FLASH_GHOST_LIFE_SEC;
            if (ageSec > maxLife) {
                flashIt.remove();
                continue;
            }
            renderFlashSlashAfterimages(client, matrices, consumers, camPos, ev, ageSec);
            flushed = true;
        }

        if (flushed && consumers instanceof VertexConsumerProvider.Immediate immediate) {
            immediate.draw();
        }
    }

    private static void renderFlashSlashPreview(
            MinecraftClient client,
            MatrixStack matrices,
            VertexConsumerProvider consumers,
            Vec3d camPos,
            float tickDelta,
            long nowNano
    ) {
        if (client.player.hasVehicle()) {
            return;
        }
        ItemStack swordStack = AbilityWheelHandler.findClientSwordForArt(client.player, SwordArt.FLASH_SLASH.getId());
        if (swordStack.isEmpty()) {
            return;
        }
        SwordNurtureData data = swordStack.get(ModComponents.SWORD_DATA);
        int realm = data != null ? data.realm() : 2;
        float[] rgb = resolveClientFlashColor(data);

        Entity mover = client.player;
        boolean ridingSword = false;
        Vec3d livePos = new Vec3d(
                MathHelper.lerp(tickDelta, mover.prevX, mover.getX()),
                MathHelper.lerp(tickDelta, mover.prevY, mover.getY()),
                MathHelper.lerp(tickDelta, mover.prevZ, mover.getZ())
        );
        float yaw = client.player.getYaw();
        List<Vec3d> previewPath = SpacePathHelper.computeGroundDashPath(
                client.world, mover, livePos, yaw, SpacePathHelper.getFlashSlashRange(realm)
        );

        if (previewPath.size() < 2) {
            client.player.sendMessage(
                    Text.literal("「瞬身斩」不可浮空，需贴近地面方可施展！").formatted(Formatting.GRAY),
                    true
            );
            return;
        }

        float pulse = 0.78f + 0.22f * MathHelper.sin((float) (nowNano / 1_000_000_000.0) * 6.5f);

        // 1. 以精确矩形投影裁剪渲染攻击范围（紧贴地面凹凸且无穿模闪现）
        renderGroundSurfaceRange(client.world, previewPath, yaw, camPos, matrices.peek(), consumers, rgb, pulse);

        // 2. 同步在预瞄轨迹上绘制 4 种不同攻击姿态的半透明虚影
        float[] previewFracs = {0.26f, 0.52f, 0.76f, 1.0f};
        for (int idx = 0; idx < previewFracs.length; idx++) {
            Vec3d pos = SpacePathHelper.samplePath(previewPath, previewFracs[idx]);
            // 第一人称下避免最近一道虚影贴脸遮挡准星
            if (client.options.getPerspective().isFirstPerson() && pos.add(0.0, 1.4, 0.0).squaredDistanceTo(camPos) < 1.35 * 1.35) {
                continue;
            }
            float alpha = (0.34f + 0.05f * idx) * pulse;
            renderPlayerAndSwordAfterimage(
                    client, matrices, consumers, camPos,
                    client.player.getId(), yaw, client.player.getPitch(),
                    ridingSword, swordStack, rgb[0], rgb[1], rgb[2],
                    pos, alpha, idx
            );
        }
    }

    private static void renderGroundSurfaceRange(
            World world,
            List<Vec3d> path,
            float yawDeg,
            Vec3d camPos,
            MatrixStack.Entry entry,
            VertexConsumerProvider consumers,
            float[] rgb,
            float pulse
    ) {
        if (path.size() < 2) {
            return;
        }
        Vec3d start = path.get(0);
        Vec3d end = path.get(path.size() - 1);
        double totalLen = Math.hypot(end.x - start.x, end.z - start.z);
        if (totalLen < 0.4) {
            return;
        }

        float yawRad = yawDeg * MathHelper.RADIANS_PER_DEGREE;
        double fwdX = -MathHelper.sin(yawRad);
        double fwdZ = MathHelper.cos(yawRad);
        double rightX = -fwdZ;
        double rightZ = fwdX;
        double halfW = SLASH_HIT_RADIUS;

        // 计算世界坐标下的矩形四顶点与包围盒
        double minX = Double.POSITIVE_INFINITY, maxX = Double.NEGATIVE_INFINITY;
        double minZ = Double.POSITIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;
        for (double u : new double[]{0.0, totalLen}) {
            for (double v : new double[]{-halfW, halfW}) {
                double wx = start.x + fwdX * u + rightX * v;
                double wz = start.z + fwdZ * u + rightZ * v;
                minX = Math.min(minX, wx);
                maxX = Math.max(maxX, wx);
                minZ = Math.min(minZ, wz);
                maxZ = Math.max(maxZ, wz);
            }
        }
        int minBx = MathHelper.floor(minX);
        int maxBx = MathHelper.floor(maxX);
        int minBz = MathHelper.floor(minZ);
        int maxBz = MathHelper.floor(maxZ);

        VertexConsumer vc = consumers.getBuffer(RenderLayer.getEntityTranslucent(WHITE_TEX, false));
        int cr = MathHelper.clamp((int) (rgb[0] * 255.0f), 0, 255);
        int cg = MathHelper.clamp((int) (rgb[1] * 255.0f), 0, 255);
        int cb = MathHelper.clamp((int) (rgb[2] * 255.0f), 0, 255);
        int fillAlpha = MathHelper.clamp((int) (96 * pulse), 24, 145);
        int borderAlpha = MathHelper.clamp((int) (225 * pulse), 70, 250);

        // 1. 将每个世界方块柱 [bx, bx+1]x[bz, bz+1] 精确裁剪进方向矩形 [0, totalLen]x[-halfW, halfW]
        // 由于每个多边形完全落在单一世界方块高度上，彻底消除对角线穿模与移动时的深度闪烁
        double[] inU = new double[12];
        double[] inV = new double[12];
        double[] tmpU = new double[12];
        double[] tmpV = new double[12];

        for (int bx = minBx; bx <= maxBx; bx++) {
            for (int bz = minBz; bz <= maxBz; bz++) {
                // 转换方格 4 角至矩形局部坐标 (u, v)
                setUvCorner(0, bx, bz, start.x, start.z, fwdX, fwdZ, rightX, rightZ, inU, inV);
                setUvCorner(1, bx + 1.0, bz, start.x, start.z, fwdX, fwdZ, rightX, rightZ, inU, inV);
                setUvCorner(2, bx + 1.0, bz + 1.0, start.x, start.z, fwdX, fwdZ, rightX, rightZ, inU, inV);
                setUvCorner(3, bx, bz + 1.0, start.x, start.z, fwdX, fwdZ, rightX, rightZ, inU, inV);

                int n = 4;
                n = clipMinU(inU, inV, n, 0.0, tmpU, tmpV);
                if (n < 3) continue;
                n = clipMaxU(tmpU, tmpV, n, totalLen, inU, inV);
                if (n < 3) continue;
                n = clipMinV(inU, inV, n, -halfW, tmpU, tmpV);
                if (n < 3) continue;
                n = clipMaxV(tmpU, tmpV, n, halfW, inU, inV);
                if (n < 3) continue;

                double sumU = 0.0;
                for (int k = 0; k < n; k++) {
                    sumU += inU[k];
                }
                float frac = MathHelper.clamp((float) ((sumU / n) / totalLen), 0.0f, 1.0f);
                double refY = SpacePathHelper.samplePath(path, frac).y;
                double wy = SpacePathHelper.findSurfaceHeightNear(world, bx + 0.5, refY, bz + 0.5, 3.2, 3.2);
                if (Double.isNaN(wy)) {
                    continue;
                }
                double renderY = wy + 0.016;

                Vec3d p0 = uvToWorld(start.x, start.z, fwdX, fwdZ, rightX, rightZ, inU[0], inV[0], renderY);
                for (int k = 1; k < n - 1; k++) {
                    Vec3d p1 = uvToWorld(start.x, start.z, fwdX, fwdZ, rightX, rightZ, inU[k], inV[k], renderY);
                    Vec3d p2 = uvToWorld(start.x, start.z, fwdX, fwdZ, rightX, rightZ, inU[k + 1], inV[k + 1], renderY);
                    emitWorldQuadDoubleSided(entry, vc, camPos, p0, p1, p2, p2, cr, cg, cb, fillAlpha);
                }
            }
        }

        // 2. 沿矩形四条直边与中心导引线绘制贴合高低起伏的连续亮边（含台阶垂直衔接）
        Vec3d fwd = new Vec3d(fwdX, 0.0, fwdZ);
        Vec3d right = new Vec3d(rightX, 0.0, rightZ);
        drawProjectedEdgePolyline(world, path, start, fwd, right, totalLen, -halfW, 0.055, camPos, entry, vc, 235, 252, 255, borderAlpha);
        drawProjectedEdgePolyline(world, path, start, fwd, right, totalLen, halfW, 0.055, camPos, entry, vc, 235, 252, 255, borderAlpha);
        drawProjectedEdgePolyline(world, path, start, fwd, right, totalLen, 0.0, 0.030, camPos, entry, vc, cr, cg, cb, (int) (borderAlpha * 0.72f));
        drawProjectedLatEdge(world, path, start, fwd, right, 0.0, totalLen, halfW, 0.055, camPos, entry, vc, 235, 252, 255, borderAlpha);
        drawProjectedLatEdge(world, path, start, fwd, right, totalLen, totalLen, halfW, 0.055, camPos, entry, vc, 235, 252, 255, borderAlpha);
    }

    private static void drawProjectedEdgePolyline(
            World world,
            List<Vec3d> path,
            Vec3d start,
            Vec3d fwd,
            Vec3d right,
            double totalLen,
            double latV,
            double halfThickness,
            Vec3d camPos,
            MatrixStack.Entry entry,
            VertexConsumer vc,
            int r, int g, int b, int alpha
    ) {
        int segs = Math.max(12, Math.min(80, (int) Math.ceil(totalLen / 0.25)));
        Vec3d prev = null;
        for (int i = 0; i <= segs; i++) {
            float frac = (float) i / segs;
            double u = frac * totalLen;
            double refY = SpacePathHelper.samplePath(path, frac).y;
            double wx = start.x + fwd.x * u + right.x * latV;
            double wz = start.z + fwd.z * u + right.z * latV;
            double wy = SpacePathHelper.findSurfaceHeightNear(world, wx, refY, wz, 3.2, 3.2);
            if (Double.isNaN(wy)) {
                prev = null;
                continue;
            }
            Vec3d cur = new Vec3d(wx, wy + 0.024, wz);
            if (prev != null) {
                emitSteppedBorderSegment(entry, vc, camPos, prev, cur, right, halfThickness, r, g, b, alpha);
            }
            prev = cur;
        }
    }

    private static void drawProjectedLatEdge(
            World world,
            List<Vec3d> path,
            Vec3d start,
            Vec3d fwd,
            Vec3d right,
            double u,
            double totalLen,
            double halfW,
            double halfThickness,
            Vec3d camPos,
            MatrixStack.Entry entry,
            VertexConsumer vc,
            int r, int g, int b, int alpha
    ) {
        int segs = 14;
        float frac = MathHelper.clamp((float) (u / totalLen), 0.0f, 1.0f);
        double refY = SpacePathHelper.samplePath(path, frac).y;
        Vec3d prev = null;
        for (int i = 0; i <= segs; i++) {
            double latV = MathHelper.lerp((double) i / segs, -halfW, halfW);
            double wx = start.x + fwd.x * u + right.x * latV;
            double wz = start.z + fwd.z * u + right.z * latV;
            double wy = SpacePathHelper.findSurfaceHeightNear(world, wx, refY, wz, 3.2, 3.2);
            if (Double.isNaN(wy)) {
                prev = null;
                continue;
            }
            Vec3d cur = new Vec3d(wx, wy + 0.024, wz);
            if (prev != null) {
                emitSteppedBorderSegment(entry, vc, camPos, prev, cur, fwd, halfThickness, r, g, b, alpha);
            }
            prev = cur;
        }
    }

    private static void emitSteppedBorderSegment(
            MatrixStack.Entry entry,
            VertexConsumer vc,
            Vec3d camPos,
            Vec3d a,
            Vec3d b,
            Vec3d widthDir,
            double halfW,
            int r, int g, int bCol, int alpha
    ) {
        Vec3d off = widthDir.multiply(halfW);
        if (Math.abs(a.y - b.y) <= 0.12) {
            emitWorldQuadDoubleSided(entry, vc, camPos,
                    a.subtract(off), a.add(off), b.add(off), b.subtract(off),
                    r, g, bCol, alpha);
            return;
        }
        // 高低台阶处先水平延伸至中点、再垂直爬升/下降、再水平抵达下一点，避免穿入方块斜角
        Vec3d midLow = new Vec3d((a.x + b.x) * 0.5, a.y, (a.z + b.z) * 0.5);
        Vec3d midHigh = new Vec3d(midLow.x, b.y, midLow.z);
        emitWorldQuadDoubleSided(entry, vc, camPos,
                a.subtract(off), a.add(off), midLow.add(off), midLow.subtract(off),
                r, g, bCol, alpha);
        emitWorldQuadDoubleSided(entry, vc, camPos,
                midLow.subtract(off), midLow.add(off), midHigh.add(off), midHigh.subtract(off),
                r, g, bCol, alpha);
        emitWorldQuadDoubleSided(entry, vc, camPos,
                midHigh.subtract(off), midHigh.add(off), b.add(off), b.subtract(off),
                r, g, bCol, alpha);
    }

    private static void setUvCorner(
            int idx, double wx, double wz,
            double ox, double oz,
            double fx, double fz, double rx, double rz,
            double[] uOut, double[] vOut
    ) {
        double dx = wx - ox;
        double dz = wz - oz;
        uOut[idx] = dx * fx + dz * fz;
        vOut[idx] = dx * rx + dz * rz;
    }

    private static Vec3d uvToWorld(
            double ox, double oz,
            double fx, double fz, double rx, double rz,
            double u, double v, double y
    ) {
        return new Vec3d(ox + fx * u + rx * v, y, oz + fz * u + rz * v);
    }

    private static int clipMinU(double[] inU, double[] inV, int n, double minU, double[] outU, double[] outV) {
        int out = 0;
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            double u1 = inU[i], v1 = inV[i];
            double u2 = inU[j], v2 = inV[j];
            boolean in1 = u1 >= minU, in2 = u2 >= minU;
            if (in1 && in2) {
                outU[out] = u2; outV[out++] = v2;
            } else if (in1) {
                double t = (minU - u1) / (u2 - u1);
                outU[out] = minU; outV[out++] = v1 + t * (v2 - v1);
            } else if (in2) {
                double t = (minU - u1) / (u2 - u1);
                outU[out] = minU; outV[out++] = v1 + t * (v2 - v1);
                outU[out] = u2; outV[out++] = v2;
            }
        }
        return out;
    }

    private static int clipMaxU(double[] inU, double[] inV, int n, double maxU, double[] outU, double[] outV) {
        int out = 0;
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            double u1 = inU[i], v1 = inV[i];
            double u2 = inU[j], v2 = inV[j];
            boolean in1 = u1 <= maxU, in2 = u2 <= maxU;
            if (in1 && in2) {
                outU[out] = u2; outV[out++] = v2;
            } else if (in1) {
                double t = (maxU - u1) / (u2 - u1);
                outU[out] = maxU; outV[out++] = v1 + t * (v2 - v1);
            } else if (in2) {
                double t = (maxU - u1) / (u2 - u1);
                outU[out] = maxU; outV[out++] = v1 + t * (v2 - v1);
                outU[out] = u2; outV[out++] = v2;
            }
        }
        return out;
    }

    private static int clipMinV(double[] inU, double[] inV, int n, double minV, double[] outU, double[] outV) {
        int out = 0;
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            double u1 = inU[i], v1 = inV[i];
            double u2 = inU[j], v2 = inV[j];
            boolean in1 = v1 >= minV, in2 = v2 >= minV;
            if (in1 && in2) {
                outU[out] = u2; outV[out++] = v2;
            } else if (in1) {
                double t = (minV - v1) / (v2 - v1);
                outU[out] = u1 + t * (u2 - u1); outV[out++] = minV;
            } else if (in2) {
                double t = (minV - v1) / (v2 - v1);
                outU[out] = u1 + t * (u2 - u1); outV[out++] = minV;
                outU[out] = u2; outV[out++] = v2;
            }
        }
        return out;
    }

    private static int clipMaxV(double[] inU, double[] inV, int n, double maxV, double[] outU, double[] outV) {
        int out = 0;
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            double u1 = inU[i], v1 = inV[i];
            double u2 = inU[j], v2 = inV[j];
            boolean in1 = v1 <= maxV, in2 = v2 <= maxV;
            if (in1 && in2) {
                outU[out] = u2; outV[out++] = v2;
            } else if (in1) {
                double t = (maxV - v1) / (v2 - v1);
                outU[out] = u1 + t * (u2 - u1); outV[out++] = maxV;
            } else if (in2) {
                double t = (maxV - v1) / (v2 - v1);
                outU[out] = u1 + t * (u2 - u1); outV[out++] = maxV;
                outU[out] = u2; outV[out++] = v2;
            }
        }
        return out;
    }

    private static void emitWorldQuadDoubleSided(
            MatrixStack.Entry entry,
            VertexConsumer vc,
            Vec3d camPos,
            Vec3d w0, Vec3d w1, Vec3d w2, Vec3d w3,
            int r, int g, int b, int a
    ) {
        float x0 = (float) (w0.x - camPos.x), y0 = (float) (w0.y - camPos.y), z0 = (float) (w0.z - camPos.z);
        float x1 = (float) (w1.x - camPos.x), y1 = (float) (w1.y - camPos.y), z1 = (float) (w1.z - camPos.z);
        float x2 = (float) (w2.x - camPos.x), y2 = (float) (w2.y - camPos.y), z2 = (float) (w2.z - camPos.z);
        float x3 = (float) (w3.x - camPos.x), y3 = (float) (w3.y - camPos.y), z3 = (float) (w3.z - camPos.z);

        vc.vertex(entry, x0, y0, z0).color(r, g, b, a).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
        vc.vertex(entry, x1, y1, z1).color(r, g, b, a).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
        vc.vertex(entry, x2, y2, z2).color(r, g, b, a).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
        vc.vertex(entry, x3, y3, z3).color(r, g, b, a).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);

        vc.vertex(entry, x3, y3, z3).color(r, g, b, a).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, -1f, 0f);
        vc.vertex(entry, x2, y2, z2).color(r, g, b, a).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, -1f, 0f);
        vc.vertex(entry, x1, y1, z1).color(r, g, b, a).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, -1f, 0f);
        vc.vertex(entry, x0, y0, z0).color(r, g, b, a).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, -1f, 0f);
    }

    private static void renderFlashSlashAfterimages(
            MinecraftClient client,
            MatrixStack matrices,
            VertexConsumerProvider consumers,
            Vec3d camPos,
            FlashSlashEffect ev,
            float ageSec
    ) {
        // 沿突进轨迹随行进逐步浮现 4 道不同挥剑姿态的半透明玩家与佩剑残影（延长存在时间，无十字/交叉线）
        float[] sampleFracs = {0.0f, 0.30f, 0.62f, 0.94f};
        for (int i = 0; i < sampleFracs.length; i++) {
            float appearTime = sampleFracs[i] * ev.dashDurationSec * 0.85f;
            if (ageSec < appearTime) {
                continue;
            }
            float localAge = ageSec - appearTime;
            if (localAge >= FLASH_GHOST_LIFE_SEC) {
                continue;
            }
            float fade = 1.0f - (localAge / FLASH_GHOST_LIFE_SEC);
            fade = (float) Math.pow(fade, 1.35);
            float baseAlpha = (0.42f + i * 0.06f) * fade;
            if (baseAlpha <= 0.02f) {
                continue;
            }
            Vec3d ghostPos = SpacePathHelper.samplePath(ev.pathPoints, sampleFracs[i]);
            renderPlayerAndSwordAfterimage(
                    client, matrices, consumers, camPos,
                    ev.ownerEntityId, ev.yaw, ev.pitch,
                    ev.ridingSword, ev.swordStack, ev.r, ev.g, ev.b,
                    ghostPos, baseAlpha, i
            );
        }
    }

    private static void renderPlayerAndSwordAfterimage(
            MinecraftClient client,
            MatrixStack matrices,
            VertexConsumerProvider consumers,
            Vec3d camPos,
            int ownerEntityId,
            float yaw,
            float pitch,
            boolean ridingSword,
            ItemStack swordStack,
            float r, float g, float b,
            Vec3d ghostPos,
            float alpha,
            int poseIndex
    ) {
        Entity owner = client.world.getEntityById(ownerEntityId);
        int aByte = MathHelper.clamp((int) (alpha * 255.0f), 8, 225);
        int rByte = MathHelper.clamp((int) ((r * 0.78f + 0.22f) * 255.0f), 0, 255);
        int gByte = MathHelper.clamp((int) ((g * 0.85f + 0.15f) * 255.0f), 0, 255);
        int bByte = MathHelper.clamp((int) ((b * 0.88f + 0.12f) * 255.0f), 0, 255);
        int argb = (aByte << 24) | (rByte << 16) | (gByte << 8) | bByte;

        matrices.push();
        matrices.translate(ghostPos.x - camPos.x, ghostPos.y - camPos.y, ghostPos.z - camPos.z);

        float extraBodyYawDeg = 0.0f;
        // 1. 玩家自身 3D 轮廓残影：4 个阶段对应 4 种差异明显的剑招动作姿态
        if (owner instanceof AbstractClientPlayerEntity player) {
            EntityRenderer<?> rawRenderer = client.getEntityRenderDispatcher().getRenderer(player);
            if (rawRenderer instanceof PlayerEntityRenderer playerRenderer) {
                PlayerEntityModel<AbstractClientPlayerEntity> model = playerRenderer.getModel();

                boolean oldChild = model.child;
                boolean oldRiding = model.riding;
                boolean oldSneak = model.sneaking;
                boolean oldHeadVis = model.head.visible, oldHatVis = model.hat.visible;
                boolean oldBodyVis = model.body.visible, oldJacketVis = model.jacket.visible;
                boolean oldRAVis = model.rightArm.visible, oldRSVis = model.rightSleeve.visible;
                boolean oldLAVis = model.leftArm.visible, oldLSVis = model.leftSleeve.visible;
                boolean oldRLVis = model.rightLeg.visible, oldRPVis = model.rightPants.visible;
                boolean oldLLVis = model.leftLeg.visible, oldLPVis = model.leftPants.visible;
                float oldHeadP = model.head.pitch, oldHeadY = model.head.yaw;
                float oldBodyP = model.body.pitch, oldBodyY = model.body.yaw, oldBodyR = model.body.roll;
                float oldRAP = model.rightArm.pitch, oldRAY = model.rightArm.yaw, oldRAR = model.rightArm.roll;
                float oldLAP = model.leftArm.pitch, oldLAY = model.leftArm.yaw, oldLAR = model.leftArm.roll;
                float oldRLP = model.rightLeg.pitch, oldLLP = model.leftLeg.pitch;

                try {
                    // 第一人称下手臂渲染会临时把共享 PlayerEntityModel 的身体/头/腿/左臂设为 invisible，渲染虚影前必须强制开启全身可见
                    model.setVisible(true);
                    model.child = false;
                    model.riding = ridingSword;
                    model.sneaking = false;
                    model.head.pitch = pitch * 0.35f * MathHelper.RADIANS_PER_DEGREE;
                    model.head.yaw = 0.0f;

                    switch (poseIndex % 4) {
                        case 0 -> {
                            // 姿态 0：俯身居合起手（半蹲前倾、右手斜沉蓄剑于右后腰）
                            extraBodyYawDeg = -18.0f;
                            model.body.pitch = 0.38f;
                            model.body.yaw = -0.32f;
                            model.body.roll = 0.06f;
                            model.rightArm.pitch = 0.42f;
                            model.rightArm.yaw = -0.45f;
                            model.rightArm.roll = 0.32f;
                            model.leftArm.pitch = -0.62f;
                            model.leftArm.yaw = 0.55f;
                            model.leftArm.roll = -0.18f;
                            model.rightLeg.pitch = ridingSword ? 0.0f : -0.45f;
                            model.leftLeg.pitch = ridingSword ? 0.0f : 0.42f;
                        }
                        case 1 -> {
                            // 姿态 1：大开大合横扫平斩（大幅转胯旋身、右臂平展横扫出剑）
                            extraBodyYawDeg = 28.0f;
                            model.body.pitch = 0.22f;
                            model.body.yaw = 0.58f;
                            model.body.roll = -0.12f;
                            model.rightArm.pitch = -1.42f;
                            model.rightArm.yaw = 0.85f;
                            model.rightArm.roll = 0.48f;
                            model.leftArm.pitch = 0.52f;
                            model.leftArm.yaw = -0.35f;
                            model.leftArm.roll = -0.42f;
                            model.rightLeg.pitch = ridingSword ? 0.0f : -0.28f;
                            model.leftLeg.pitch = ridingSword ? 0.0f : 0.36f;
                        }
                        case 2 -> {
                            // 姿态 2：纵跃斜撩反斩（挺胸昂首、右臂高举越肩斜上撩斩）
                            extraBodyYawDeg = -22.0f;
                            model.body.pitch = -0.10f;
                            model.body.yaw = -0.42f;
                            model.body.roll = -0.14f;
                            model.rightArm.pitch = -2.35f;
                            model.rightArm.yaw = -0.32f;
                            model.rightArm.roll = -0.38f;
                            model.leftArm.pitch = 0.65f;
                            model.leftArm.yaw = 0.22f;
                            model.leftArm.roll = -0.28f;
                            model.rightLeg.pitch = ridingSword ? 0.0f : -0.52f;
                            model.leftLeg.pitch = ridingSword ? 0.0f : 0.28f;
                        }
                        default -> {
                            // 姿态 3：破阵贯刺收势（弓步深突、单手持剑平直贯刺前方）
                            extraBodyYawDeg = 6.0f;
                            model.body.pitch = 0.40f;
                            model.body.yaw = 0.24f;
                            model.body.roll = 0.0f;
                            model.rightArm.pitch = -1.56f;
                            model.rightArm.yaw = -0.12f;
                            model.rightArm.roll = 0.08f;
                            model.leftArm.pitch = 0.78f;
                            model.leftArm.yaw = 0.15f;
                            model.leftArm.roll = -0.35f;
                            model.rightLeg.pitch = ridingSword ? 0.0f : -0.62f;
                            model.leftLeg.pitch = ridingSword ? 0.0f : 0.58f;
                        }
                    }

                    model.hat.copyTransform(model.head);
                    model.jacket.copyTransform(model.body);
                    model.rightSleeve.copyTransform(model.rightArm);
                    model.leftSleeve.copyTransform(model.leftArm);
                    model.rightPants.copyTransform(model.rightLeg);
                    model.leftPants.copyTransform(model.leftLeg);

                    matrices.push();
                    matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(180.0f - yaw + extraBodyYawDeg + (ridingSword ? -90.0f : 0.0f)));
                    matrices.scale(-0.94f, -0.94f, 0.94f);
                    matrices.translate(0.0f, -1.501f, 0.0f);

                    VertexConsumer modelVc = consumers.getBuffer(
                            RenderLayer.getEntityTranslucent(player.getSkinTextures().texture(), false)
                    );
                    model.render(matrices, modelVc, FULLBRIGHT, OverlayTexture.DEFAULT_UV, argb);
                    matrices.pop();
                } finally {
                    model.child = oldChild;
                    model.riding = oldRiding;
                    model.sneaking = oldSneak;
                    model.head.visible = oldHeadVis;
                    model.hat.visible = oldHatVis;
                    model.body.visible = oldBodyVis;
                    model.jacket.visible = oldJacketVis;
                    model.rightArm.visible = oldRAVis;
                    model.rightSleeve.visible = oldRSVis;
                    model.leftArm.visible = oldLAVis;
                    model.leftSleeve.visible = oldLSVis;
                    model.rightLeg.visible = oldRLVis;
                    model.rightPants.visible = oldRPVis;
                    model.leftLeg.visible = oldLLVis;
                    model.leftPants.visible = oldLPVis;
                    model.head.pitch = oldHeadP;
                    model.head.yaw = oldHeadY;
                    model.body.pitch = oldBodyP;
                    model.body.yaw = oldBodyY;
                    model.body.roll = oldBodyR;
                    model.rightArm.pitch = oldRAP;
                    model.rightArm.yaw = oldRAY;
                    model.rightArm.roll = oldRAR;
                    model.leftArm.pitch = oldLAP;
                    model.leftArm.yaw = oldLAY;
                    model.leftArm.roll = oldLAR;
                    model.rightLeg.pitch = oldRLP;
                    model.leftLeg.pitch = oldLLP;
                    model.hat.copyTransform(model.head);
                    model.jacket.copyTransform(model.body);
                    model.rightSleeve.copyTransform(model.rightArm);
                    model.leftSleeve.copyTransform(model.leftArm);
                    model.rightPants.copyTransform(model.rightLeg);
                    model.leftPants.copyTransform(model.leftLeg);
                }
            }
        }

        // 2. 匹配各姿态的随行半透明飞剑/握剑残影
        float swordRight = switch (poseIndex % 4) {
            case 0 -> 0.44f;
            case 1 -> -0.28f;
            case 2 -> 0.34f;
            default -> 0.24f;
        };
        float swordUp = switch (poseIndex % 4) {
            case 0 -> 0.72f;
            case 1 -> 1.05f;
            case 2 -> 1.72f;
            default -> 0.96f;
        };
        float swordFwd = switch (poseIndex % 4) {
            case 0 -> -0.32f;
            case 1 -> 0.56f;
            case 2 -> 0.28f;
            default -> 0.88f;
        };
        float swordPitchTilt = switch (poseIndex % 4) {
            case 0 -> 125.0f;
            case 1 -> 88.0f;
            case 2 -> -36.0f;
            default -> 90.0f;
        };
        float swordRollDeg = switch (poseIndex % 4) {
            case 0 -> 20.0f;
            case 1 -> 82.0f;
            case 2 -> -28.0f;
            default -> 0.0f;
        };

        renderPhantomSwordStack(
                client, matrices, consumers, swordStack,
                yaw,
                ridingSword ? 0.0f : swordRight,
                ridingSword ? 0.14f : swordUp,
                ridingSword ? 0.0f : swordFwd,
                ridingSword ? 90.0f : swordPitchTilt,
                ridingSword ? 0.0f : swordRollDeg,
                ridingSword ? 1.45f : 1.08f,
                r, g, b, MathHelper.clamp(alpha * 1.45f, 0.0f, 0.88f)
        );

        // 3. 为每道虚影的佩剑渲染对应招式的弧形挥剑斩击痕迹
        renderPoseSwordSlashArc(
                matrices, consumers, yaw, ridingSword, poseIndex,
                r, g, b, MathHelper.clamp(alpha * 1.35f, 0.0f, 0.92f)
        );

        matrices.pop();
    }

    private static void renderPoseSwordSlashArc(
            MatrixStack matrices,
            VertexConsumerProvider consumers,
            float yawDeg,
            boolean ridingSword,
            int poseIndex,
            float r, float g, float b, float alpha
    ) {
        if (alpha <= 0.02f) {
            return;
        }
        VertexConsumer vc = consumers.getBuffer(RenderLayer.getEntityTranslucent(WHITE_TEX, false));
        int cr = MathHelper.clamp((int) (r * 255.0f), 0, 255);
        int cg = MathHelper.clamp((int) (g * 255.0f), 0, 255);
        int cb = MathHelper.clamp((int) (b * 255.0f), 0, 255);

        matrices.push();
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-yawDeg));

        int pose = poseIndex % 4;
        if (pose == 3 && !ridingSword) {
            // 姿态 3（踏步贯刺）：沿前刺方向绘出长枪破风尖锥斩痕
            matrices.translate(-0.24f, 0.98f, 0.15f);
            MatrixStack.Entry entry = matrices.peek();
            int segs = 10;
            for (int i = 0; i < segs; i++) {
                float u0 = (float) i / segs;
                float u1 = (float) (i + 1) / segs;
                float z0 = MathHelper.lerp(u0, 0.0f, 1.85f);
                float z1 = MathHelper.lerp(u1, 0.0f, 1.85f);
                float w0 = 0.22f * MathHelper.sin(u0 * MathHelper.PI * 0.85f + 0.15f) * (1.0f - u0 * 0.65f);
                float w1 = 0.22f * MathHelper.sin(u1 * MathHelper.PI * 0.85f + 0.15f) * (1.0f - u1 * 0.65f);
                int a0 = MathHelper.clamp((int) (210 * alpha * MathHelper.sin(u0 * MathHelper.PI)), 0, 255);
                int a1 = MathHelper.clamp((int) (210 * alpha * MathHelper.sin(u1 * MathHelper.PI)), 0, 255);
                emitDoubleFacedRibbon(entry, vc,
                        -w0, 0f, z0, w0, 0f, z0, w1, 0f, z1, -w1, 0f, z1,
                        cr, cg, cb, a0, a1);
                emitDoubleFacedRibbon(entry, vc,
                        0f, -w0, z0, 0f, w0, z0, 0f, w1, z1, 0f, -w1, z1,
                        255, 255, 255, a0, a1);
            }
            matrices.pop();
            return;
        }

        // 其余姿态（居合拔刀 / 横扫平斩 / 斜撩上挑 / 御剑穿掠）：绘制弧形月牙挥剑轨迹
        float offsetY = ridingSword ? 0.35f : switch (pose) {
            case 0 -> 0.80f;
            case 1 -> 1.06f;
            default -> 1.25f;
        };
        float offsetZ = switch (pose) {
            case 0 -> -0.10f;
            case 1 -> 0.25f;
            default -> 0.22f;
        };
        float tiltX = switch (pose) {
            case 0 -> 20.0f;
            case 1 -> 6.0f;
            default -> 58.0f;
        };
        float tiltZ = switch (pose) {
            case 0 -> -22.0f;
            case 1 -> -8.0f;
            default -> 44.0f;
        };
        float radius = switch (pose) {
            case 0 -> 1.15f;
            case 1 -> 1.52f;
            default -> 1.44f;
        };
        float width = switch (pose) {
            case 0 -> 0.26f;
            case 1 -> 0.38f;
            default -> 0.34f;
        };
        float aStart = switch (pose) {
            case 0 -> -2.35f;
            case 1 -> -2.15f;
            default -> -1.95f;
        };
        float aEnd = switch (pose) {
            case 0 -> -0.25f;
            case 1 -> 0.95f;
            default -> 0.85f;
        };

        matrices.translate(0.0f, offsetY, offsetZ);
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(tiltZ));
        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(tiltX));

        MatrixStack.Entry entry = matrices.peek();
        int segs = 16;
        for (int i = 0; i < segs; i++) {
            float u0 = (float) i / segs;
            float u1 = (float) (i + 1) / segs;
            float ang0 = MathHelper.lerp(u0, aStart, aEnd);
            float ang1 = MathHelper.lerp(u1, aStart, aEnd);

            float c0 = MathHelper.cos(ang0), s0 = MathHelper.sin(ang0);
            float c1 = MathHelper.cos(ang1), s1 = MathHelper.sin(ang1);

            float taper0 = MathHelper.sin(u0 * MathHelper.PI * 0.82f + 0.12f) * (0.25f + 0.75f * u0);
            float taper1 = MathHelper.sin(u1 * MathHelper.PI * 0.82f + 0.12f) * (0.25f + 0.75f * u1);
            float rIn0 = radius - width * taper0;
            float rIn1 = radius - width * taper1;
            float rCore0 = radius - width * 0.22f * taper0;
            float rCore1 = radius - width * 0.22f * taper1;

            int glowA0 = MathHelper.clamp((int) (185 * alpha * u0), 0, 255);
            int glowA1 = MathHelper.clamp((int) (215 * alpha * u1), 0, 255);
            int whiteA0 = MathHelper.clamp((int) (240 * alpha * u0 * u0), 0, 255);
            int whiteA1 = MathHelper.clamp((int) (255 * alpha * u1 * u1), 0, 255);

            // 外侧色彩灵光剑气弧
            emitDoubleFacedRibbon(entry, vc,
                    s0 * rIn0, 0f, c0 * rIn0,
                    s0 * radius, 0f, c0 * radius,
                    s1 * radius, 0f, c1 * radius,
                    s1 * rIn1, 0f, c1 * rIn1,
                    cr, cg, cb, glowA0, glowA1);
            // 剑锋边缘炽白亮线
            emitDoubleFacedRibbon(entry, vc,
                    s0 * rCore0, 0.005f, c0 * rCore0,
                    s0 * (radius + 0.02f), 0.005f, c0 * (radius + 0.02f),
                    s1 * (radius + 0.02f), 0.005f, c1 * (radius + 0.02f),
                    s1 * rCore1, 0.005f, c1 * rCore1,
                    255, 255, 255, whiteA0, whiteA1);
        }

        matrices.pop();
    }

    private static void emitDoubleFacedRibbon(
            MatrixStack.Entry entry, VertexConsumer vc,
            float x0, float y0, float z0,
            float x1, float y1, float z1,
            float x2, float y2, float z2,
            float x3, float y3, float z3,
            int r, int g, int b, int a0, int a1
    ) {
        vc.vertex(entry, x0, y0, z0).color(r, g, b, a0).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
        vc.vertex(entry, x1, y1, z1).color(r, g, b, a0).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
        vc.vertex(entry, x2, y2, z2).color(r, g, b, a1).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
        vc.vertex(entry, x3, y3, z3).color(r, g, b, a1).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);

        vc.vertex(entry, x3, y3, z3).color(r, g, b, a1).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, -1f, 0f);
        vc.vertex(entry, x2, y2, z2).color(r, g, b, a1).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, -1f, 0f);
        vc.vertex(entry, x1, y1, z1).color(r, g, b, a0).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, -1f, 0f);
        vc.vertex(entry, x0, y0, z0).color(r, g, b, a0).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, -1f, 0f);
    }

    private static void renderPhantomSwordStack(
            MinecraftClient client,
            MatrixStack matrices,
            VertexConsumerProvider consumers,
            ItemStack stack,
            float yawDeg,
            float localRightOffset,
            float localUpOffset,
            float localFwdOffset,
            float xFlatTiltDeg,
            float zRollDeg,
            float scale,
            float r, float g, float b, float alpha
    ) {
        ItemRenderer itemRenderer = client.getItemRenderer();
        BakedModel model = itemRenderer.getModel(stack, client.world, null, 0);
        VertexConsumer vc = consumers.getBuffer(
                RenderLayer.getEntityTranslucent(SpriteAtlasTexture.BLOCK_ATLAS_TEXTURE, false)
        );
        Random random = Random.create();

        matrices.push();
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-yawDeg));
        matrices.translate(-localRightOffset, localUpOffset, localFwdOffset);
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(zRollDeg));
        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(xFlatTiltDeg));
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(-45.0f));
        matrices.scale(scale, scale, scale);
        matrices.translate(-0.5f, -0.5f, -0.5f);

        MatrixStack.Entry entry = matrices.peek();
        for (Direction dir : Direction.values()) {
            random.setSeed(42L);
            for (BakedQuad quad : model.getQuads(null, dir, random)) {
                vc.quad(entry, quad, r, g, b, alpha, FULLBRIGHT, OverlayTexture.DEFAULT_UV);
            }
        }
        random.setSeed(42L);
        for (BakedQuad quad : model.getQuads(null, null, random)) {
            vc.quad(entry, quad, r, g, b, alpha, FULLBRIGHT, OverlayTexture.DEFAULT_UV);
        }
        matrices.pop();
    }

    private static float[] resolveClientFlashColor(SwordNurtureData data) {
        if (data != null && data.elementActive()) {
            SwordArt elem = SwordArt.getSwordElement(data);
            if (elem != null) {
                return switch (elem) {
                    case ELEMENT_METAL -> new float[]{1.00f, 0.86f, 0.34f};
                    case ELEMENT_WOOD -> new float[]{0.38f, 0.94f, 0.56f};
                    case ELEMENT_WATER -> new float[]{0.44f, 0.84f, 1.00f};
                    case ELEMENT_FIRE -> new float[]{1.00f, 0.44f, 0.24f};
                    case ELEMENT_EARTH -> new float[]{0.92f, 0.72f, 0.36f};
                    default -> new float[]{0.62f, 0.92f, 1.00f};
                };
            }
        }
        return new float[]{0.62f, 0.92f, 1.00f};
    }

    private static final class ClientDashState {
        final List<Vec3d> pathPoints;
        final boolean ridingSword;
        final int totalTicks;
        int elapsedTicks = 0;

        ClientDashState(List<Vec3d> pathPoints, boolean ridingSword, int totalTicks) {
            this.pathPoints = pathPoints;
            this.ridingSword = ridingSword;
            this.totalTicks = totalTicks;
        }
    }

    private record FlashSlashEffect(
            int ownerEntityId,
            List<Vec3d> pathPoints,
            float yaw,
            float pitch,
            boolean ridingSword,
            ItemStack swordStack,
            float r, float g, float b,
            float dashDurationSec,
            long startNano
    ) {
    }
}

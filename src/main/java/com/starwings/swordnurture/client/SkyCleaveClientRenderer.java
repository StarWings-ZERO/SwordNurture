package com.starwings.swordnurture.client;

import com.starwings.swordnurture.combat.SkyCleaveManager;
import com.starwings.swordnurture.network.SkyCleaveWavePayload;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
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
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.random.Random;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.Heightmap;
import net.minecraft.world.World;
import net.minecraft.world.chunk.WorldChunk;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * 「裂穹一剑」3D 蓄势剑意、巨剑法相虚影、方块表面贴合范围投影与巨型月牙剑气波渲染器：
 * <ul>
 *     <li>蓄势期：第三人称环绕周身聚灵螺旋、背后/身侧凌空凝聚巨剑虚影，并仅在命中的实心可破坏方块裸露表面绘制贴合轮廓高亮。</li>
 *     <li>挥斩期：巨剑虚影随横劈/纵劈迅猛挥斩而出，伴随百余格射程、自带立体刀脊与白炽刃锋的巨型月牙剑气疾驰掠过。</li>
 * </ul>
 */
public class SkyCleaveClientRenderer {
    private static final Identifier WHITE_TEX = Identifier.ofVanilla("textures/misc/white.png");
    private static final int FULLBRIGHT = LightmapTextureManager.MAX_LIGHT_COORDINATE;
    private static final Box FULL_UNIT_BOX = new Box(0.0, 0.0, 0.0, 1.0, 1.0, 1.0);
    private static final int MAX_FILL_QUADS = 16000;
    private static final int MAX_BORDER_QUADS = 2400;
    private static final long PREVIEW_REBUILD_INTERVAL_NS = 75_000_000L;
    private static final long PREVIEW_IDLE_REFRESH_NS = 450_000_000L;
    private static final float PHANTOM_SWING_SEC = 0.46f;
    private static final float PHANTOM_TOTAL_SEC = 0.72f;

    private static final List<ClientWave> ACTIVE_WAVES = new ArrayList<>();
    private static final Map<Integer, PreviewCache> PREVIEW_CACHES = new HashMap<>();

    public static void register() {
        WorldRenderEvents.LAST.register(SkyCleaveClientRenderer::onWorldRenderLast);
    }

    public static void spawnWave(SkyCleaveWavePayload payload) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player != null && payload.ownerEntityId() == client.player.getId()) {
            SkyCleaveClientState.onLocalWaveLaunched();
        }
        if (client.world != null
                && client.world.getEntityById(payload.ownerEntityId()) instanceof net.minecraft.client.network.AbstractClientPlayerEntity acp) {
            SkyCleaveAnimator.playSlash(acp, payload.vertical());
        }
        Vec3d startPos = new Vec3d(payload.startX(), payload.startY(), payload.startZ());
        Vec3d aimDir = new Vec3d(payload.dirX(), payload.dirY(), payload.dirZ()).normalize();
        SkyCleaveVfxController.onWaveLaunched(startPos, aimDir, payload.vertical(), payload.ownerEntityId());
        SkyCleaveWorldVfx.WaveTracker vfxTracker = SkyCleaveWorldVfx.prepareWaveEffects(
                client.world,
                startPos,
                aimDir,
                payload.vertical(),
                payload.halfSpan(),
                payload.maxRange(),
                payload.r(),
                payload.g(),
                payload.b()
        );
        ACTIVE_WAVES.add(new ClientWave(
                startPos,
                aimDir,
                payload.vertical(),
                payload.halfSpan(),
                payload.maxRange(),
                payload.speedPerSec(),
                payload.ownerEntityId(),
                payload.swordItemRawId(),
                payload.r(),
                payload.g(),
                payload.b(),
                vfxTracker
        ));
    }

    private static void onWorldRenderLast(WorldRenderContext context) {
        Map<Integer, SkyCleaveClientState.ChargeInfo> charges = SkyCleaveClientState.getAllActive();
        if (charges.isEmpty()) {
            PREVIEW_CACHES.clear();
        }
        if (charges.isEmpty() && ACTIVE_WAVES.isEmpty() && !SkyCleaveWorldVfx.hasActiveEffects()) {
            return;
        }

        MinecraftClient client = MinecraftClient.getInstance();
        if (client.world == null) {
            ACTIVE_WAVES.clear();
            PREVIEW_CACHES.clear();
            SkyCleaveVfxController.clear();
            SkyCleaveWorldVfx.clear();
            return;
        }

        float frameTicks = context.tickCounter().getLastFrameDuration();
        float deltaSec = MathHelper.clamp(frameTicks * 0.05f, 0.0f, 0.1f);
        Iterator<ClientWave> waveIt = ACTIVE_WAVES.iterator();
        while (waveIt.hasNext()) {
            ClientWave wave = waveIt.next();
            wave.ageSec += deltaSec;
            // 顿帧时间轴（0 ~ 0.10 s）：极慢凝滞蓄爆发，解冻后以完整速度斩出
            float timeScale = wave.ageSec < SkyCleaveVfxController.HITSTOP_SEC ? 0.08f : 1.0f;
            float motionDelta = deltaSec * timeScale;
            wave.dist += wave.speedPerSec * motionDelta;
            wave.motionSec += motionDelta;
            boolean waveDone = wave.dist >= wave.maxRange + 2.5f;
            SkyCleaveWorldVfx.drainAndScanForWave(client.world, wave.vfxTracker, wave.dist, waveDone);
            if (waveDone && wave.motionSec >= PHANTOM_TOTAL_SEC && SkyCleaveWorldVfx.isWaveScanDone(wave.vfxTracker)) {
                waveIt.remove();
            }
        }
        SkyCleaveWorldVfx.update(client.world, deltaSec);

        if (charges.isEmpty() && ACTIVE_WAVES.isEmpty() && !SkyCleaveWorldVfx.hasActiveEffects()) {
            return;
        }

        MatrixStack matrices = context.matrixStack();
        VertexConsumerProvider consumers = context.consumers();
        if (matrices == null || consumers == null) {
            return;
        }

        Camera camera = context.camera();
        Vec3d camPos = camera.getPos();
        float tickDelta = context.tickCounter().getTickDelta(false);

        // 1. 先批量绘制蓄势螺旋、贴地高亮表面、剑痕光层与月牙剑气波（使用 WHITE_TEX）
        VertexConsumer vc = consumers.getBuffer(RenderLayer.getEntityTranslucent(WHITE_TEX, false));
        MatrixStack.Entry entry = matrices.peek();

        for (Map.Entry<Integer, SkyCleaveClientState.ChargeInfo> e : charges.entrySet()) {
            Entity entity = client.world.getEntityById(e.getKey());
            if (entity != null && entity.isAlive()) {
                renderChargeVisuals(client, entity, e.getValue(), tickDelta, camPos, entry, vc);
            }
        }

        SkyCleaveWorldVfx.renderScars(entry, vc, camPos);

        for (ClientWave wave : ACTIVE_WAVES) {
            if (wave.dist < wave.maxRange + 2.5f) {
                renderGiantCrescentWave(wave, camPos, entry, vc);
            }
        }

        if (consumers instanceof VertexConsumerProvider.Immediate immediate) {
            immediate.draw(RenderLayer.getEntityTranslucent(WHITE_TEX, false));
        }

        // 2. 再单独批量绘制巨剑法相虚影（使用方块/物品图集，避免与 WHITE_TEX 缓冲互相冲刷）
        VertexConsumer phantomVc = consumers.getBuffer(
                RenderLayer.getEntityTranslucent(SpriteAtlasTexture.BLOCK_ATLAS_TEXTURE, false)
        );
        ItemRenderer itemRenderer = client.getItemRenderer();
        for (Map.Entry<Integer, SkyCleaveClientState.ChargeInfo> e : charges.entrySet()) {
            Entity entity = client.world.getEntityById(e.getKey());
            if (entity != null && entity.isAlive()) {
                renderChargeGiantPhantom(client, itemRenderer, entity, e.getValue(), tickDelta, camPos, matrices, phantomVc);
            }
        }
        for (ClientWave wave : ACTIVE_WAVES) {
            if (wave.motionSec < PHANTOM_TOTAL_SEC) {
                renderWaveGiantPhantomSwing(client, itemRenderer, wave, camPos, matrices, phantomVc);
            }
        }

        if (consumers instanceof VertexConsumerProvider.Immediate immediate) {
            immediate.draw(RenderLayer.getEntityTranslucent(SpriteAtlasTexture.BLOCK_ATLAS_TEXTURE, false));
        }

        // 3. 最后绘制纯客户端飞溅方块残骸（使用 BlockRenderManager）
        if (SkyCleaveWorldVfx.hasActiveEffects()) {
            SkyCleaveWorldVfx.renderDebris(client, matrices, consumers, camPos);
            if (consumers instanceof VertexConsumerProvider.Immediate immediate) {
                immediate.draw();
            }
        }
    }

    private static void renderChargeVisuals(
            MinecraftClient client,
            Entity entity,
            SkyCleaveClientState.ChargeInfo info,
            float tickDelta,
            Vec3d camPos,
            MatrixStack.Entry entry,
            VertexConsumer vc
    ) {
        Vec3d pos = new Vec3d(
                MathHelper.lerp(tickDelta, entity.prevX, entity.getX()),
                MathHelper.lerp(tickDelta, entity.prevY, entity.getY()),
                MathHelper.lerp(tickDelta, entity.prevZ, entity.getZ())
        );
        Vec3d relBase = pos.subtract(camPos);
        if (relBase.lengthSquared() > 64.0 * 64.0) {
            return;
        }

        float elapsedSec = (float) ((System.nanoTime() - info.startNano) / 1_000_000_000.0);
        float chargeRatio = MathHelper.clamp((elapsedSec * 20.0f) / info.fullChargeTicks, 0.0f, 1.0f);
        int cr = MathHelper.clamp((int) (info.r * 255.0f), 0, 255);
        int cg = MathHelper.clamp((int) (info.g * 255.0f), 0, 255);
        int cb = MathHelper.clamp((int) (info.b * 255.0f), 0, 255);

        // 第三人称环绕剑主的聚灵剑气螺旋
        boolean isLocalFirstPerson = (entity == client.player) && client.options.getPerspective().isFirstPerson();
        if (!isLocalFirstPerson) {
            float spin = elapsedSec * (3.2f + chargeRatio * 3.5f);
            for (int s = 0; s < 3; s++) {
                float baseA = spin + s * (MathHelper.TAU / 3.0f);
                int segs = 14;
                for (int i = 0; i < segs; i++) {
                    float u0 = (float) i / segs;
                    float u1 = (float) (i + 1) / segs;
                    float a0 = baseA + u0 * MathHelper.TAU * 0.95f;
                    float a1 = baseA + u1 * MathHelper.TAU * 0.95f;
                    float r0 = MathHelper.lerp(u0, 1.05f, 0.42f);
                    float r1 = MathHelper.lerp(u1, 1.05f, 0.42f);
                    Vec3d p0 = relBase.add(MathHelper.cos(a0) * r0, 0.15 + u0 * 1.85, MathHelper.sin(a0) * r0);
                    Vec3d p1 = relBase.add(MathHelper.cos(a1) * r1, 0.15 + u1 * 1.85, MathHelper.sin(a1) * r1);
                    int a = (int) (MathHelper.sin(u0 * MathHelper.PI) * (135 + 110 * chargeRatio));
                    emitRibbonSegment(entry, vc, p0, p1, new Vec3d(0, 1, 0), 0.032f, cr, cg, cb, a, cr, cg, cb, a);
                }
            }
        }

        // 仅在本地玩家蓄力时，以贴合地形/水面的平滑轮廓投影渲染攻击范围（横劈为月牙弧扇、纵劈为尖锋剑道）
        if (entity == client.player) {
            Vec3d aimDir = entity.getRotationVec(tickDelta).normalize();
            float yawDeg = MathHelper.lerpAngleDegrees(tickDelta, entity.prevYaw, entity.getYaw());
            float pulse = 0.76f + 0.24f * MathHelper.sin(elapsedSec * (7.5f + chargeRatio * 9.0f));

            renderProjectedCleaveZone(
                    client.world, entity, info.vertical, chargeRatio, pos, yawDeg,
                    camPos, aimDir, cr, cg, cb, pulse, entry, vc
            );
        }
    }

    private static void renderProjectedCleaveZone(
            World world,
            Entity entity,
            boolean vertical,
            float chargeRatio,
            Vec3d entityPos,
            float yawDeg,
            Vec3d camPos,
            Vec3d aimDir,
            int cr, int cg, int cb,
            float pulse,
            MatrixStack.Entry entry,
            VertexConsumer vc
    ) {
        if (world == null) {
            return;
        }

        float effectiveCharge = Math.max(0.35f, chargeRatio);
        PreviewCache cache = PREVIEW_CACHES.computeIfAbsent(entity.getId(), ignored -> new PreviewCache());
        long nowNano = System.nanoTime();
        boolean forceRebuild = cache.world != world
                || cache.vertical != vertical
                || Math.abs(effectiveCharge - cache.chargeRatio) >= 0.06f;
        boolean movedOrTurned = cache.pos.squaredDistanceTo(entityPos) > 0.02
                || cache.aimDir.dotProduct(aimDir) < 0.9992;
        long elapsedNs = nowNano - cache.lastRebuildNano;
        boolean shouldRebuild = forceRebuild
                || (elapsedNs >= PREVIEW_REBUILD_INTERVAL_NS && movedOrTurned)
                || elapsedNs >= PREVIEW_IDLE_REFRESH_NS;

        if (shouldRebuild) {
            rebuildProjectedRangeCache(cache, world, entity, vertical, effectiveCharge, entityPos, yawDeg, aimDir, nowNano);
        }

        float offX = (float) (cache.originX - camPos.x);
        float offY = (float) (cache.originY - camPos.y);
        float offZ = (float) (cache.originZ - camPos.z);

        int fillAlpha = MathHelper.clamp((int) ((88 + 46 * chargeRatio) * pulse), 28, 155);
        float[] fill = cache.fillVerts;
        int quadCount = cache.fillQuadCount;
        // 渲染贴合地表的半透明渐变填充（单面朝上 4 顶点四边形，避免双面 Z-fighting）
        for (int i = 0, p = 0; i < quadCount; i++, p += 12) {
            float x0 = fill[p] + offX,     y0 = fill[p + 1] + offY, z0 = fill[p + 2] + offZ;
            float x1 = fill[p + 3] + offX, y1 = fill[p + 4] + offY, z1 = fill[p + 5] + offZ;
            float x2 = fill[p + 6] + offX, y2 = fill[p + 7] + offY, z2 = fill[p + 8] + offZ;
            float x3 = fill[p + 9] + offX, y3 = fill[p + 10] + offY, z3 = fill[p + 11] + offZ;
            vc.vertex(entry, x0, y0, z0).color(cr, cg, cb, fillAlpha).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
            vc.vertex(entry, x1, y1, z1).color(cr, cg, cb, fillAlpha).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
            vc.vertex(entry, x2, y2, z2).color(cr, cg, cb, fillAlpha).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
            vc.vertex(entry, x3, y3, z3).color(cr, cg, cb, fillAlpha).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
        }

        int borderAlpha = MathHelper.clamp((int) ((205 + 45 * chargeRatio) * pulse), 70, 250);
        int br = MathHelper.clamp((int) MathHelper.lerp(0.60f, cr, 255f), 0, 255);
        int bg = MathHelper.clamp((int) MathHelper.lerp(0.60f, cg, 255f), 0, 255);
        int bb = MathHelper.clamp((int) MathHelper.lerp(0.60f, cb, 255f), 0, 255);
        float[] borders = cache.borderQuads;
        int bqCount = cache.borderQuadCount;
        for (int i = 0, p = 0; i < bqCount; i++, p += 12) {
            int ba = cache.borderIsSpine[i] ? (int) (borderAlpha * 0.72f) : borderAlpha;
            int wr = cache.borderIsSpine[i] ? cr : br;
            int wg = cache.borderIsSpine[i] ? cg : bg;
            int wb = cache.borderIsSpine[i] ? cb : bb;
            float x0 = borders[p] + offX,      y0 = borders[p + 1] + offY,  z0 = borders[p + 2] + offZ;
            float x1 = borders[p + 3] + offX,  y1 = borders[p + 4] + offY,  z1 = borders[p + 5] + offZ;
            float x2 = borders[p + 6] + offX,  y2 = borders[p + 7] + offY,  z2 = borders[p + 8] + offZ;
            float x3 = borders[p + 9] + offX,  y3 = borders[p + 10] + offY, z3 = borders[p + 11] + offZ;
            vc.vertex(entry, x0, y0, z0).color(wr, wg, wb, ba).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
            vc.vertex(entry, x1, y1, z1).color(wr, wg, wb, ba).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
            vc.vertex(entry, x2, y2, z2).color(wr, wg, wb, ba).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
            vc.vertex(entry, x3, y3, z3).color(wr, wg, wb, ba).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
        }
    }

    private static void rebuildProjectedRangeCache(
            PreviewCache cache,
            World world,
            Entity entity,
            boolean vertical,
            float chargeRatio,
            Vec3d entityPos,
            float yawDeg,
            Vec3d aimDir,
            long nowNano
    ) {
        cache.fillQuadCount = 0;
        cache.borderQuadCount = 0;
        int ox = MathHelper.floor(entityPos.x);
        int oy = MathHelper.floor(entityPos.y);
        int oz = MathHelper.floor(entityPos.z);
        cache.originX = ox;
        cache.originY = oy;
        cache.originZ = oz;

        double eyeY = entityPos.y + entity.getStandingEyeHeight();
        Vec3d startWorld = new Vec3d(
                entityPos.x + aimDir.x * 1.35,
                eyeY + aimDir.y * 1.35,
                entityPos.z + aimDir.z * 1.35
        );
        Vec3d rightAxis = aimDir.crossProduct(new Vec3d(0.0, 1.0, 0.0));
        if (rightAxis.lengthSquared() < 1.0e-5) {
            float yawRad = yawDeg * MathHelper.RADIANS_PER_DEGREE;
            rightAxis = new Vec3d(-MathHelper.cos(yawRad), 0.0, -MathHelper.sin(yawRad));
        } else {
            rightAxis = rightAxis.normalize();
        }
        Vec3d upAxis = rightAxis.crossProduct(aimDir).normalize();
        Vec3d axisA = vertical ? upAxis : rightAxis;
        Vec3d axisB = vertical ? rightAxis : upAxis;

        double maxRange = SkyCleaveManager.getPredictedRange(chargeRatio);
        double halfSpan = SkyCleaveManager.getPredictedHalfSpan(chargeRatio);
        double centerThick = MathHelper.lerp(chargeRatio, 1.80, 3.60);
        double tipThick = MathHelper.lerp(chargeRatio, 0.85, 1.45);
        double slopeT = (centerThick - tipThick) / Math.max(1.0, halfSpan);

        double fwdX = aimDir.x;
        double fwdZ = aimDir.z;
        double hLen = Math.hypot(fwdX, fwdZ);
        if (hLen < 0.08) {
            float yawRad = yawDeg * MathHelper.RADIANS_PER_DEGREE;
            fwdX = -MathHelper.sin(yawRad);
            fwdZ = MathHelper.cos(yawRad);
        } else {
            fwdX /= hLen;
            fwdZ /= hLen;
        }
        double slopeY = aimDir.y / Math.max(0.25, hLen);
        BlockPos.Mutable mutPos = new BlockPos.Mutable();

        double minD = -(halfSpan * 0.34) - 1.0;
        double maxD = maxRange + 1.0;
        double minX = Double.POSITIVE_INFINITY, maxX = Double.NEGATIVE_INFINITY;
        double minZ = Double.POSITIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;
        for (double d : new double[]{minD, maxD}) {
            for (double u : new double[]{-halfSpan, halfSpan}) {
                for (double v : new double[]{-centerThick, centerThick}) {
                    double wx = startWorld.x + aimDir.x * d + axisA.x * u + axisB.x * v;
                    double wz = startWorld.z + aimDir.z * d + axisA.z * u + axisB.z * v;
                    if (wx < minX) minX = wx;
                    if (wx > maxX) maxX = wx;
                    if (wz < minZ) minZ = wz;
                    if (wz > maxZ) maxZ = wz;
                }
            }
        }
        int minBx = MathHelper.floor(minX);
        int maxBx = MathHelper.floor(maxX);
        int minBz = MathHelper.floor(minZ);
        int maxBz = MathHelper.floor(maxZ);

        double baseOx = startWorld.x - ox;
        double baseOz = startWorld.z - oz;
        double axP = axisB.x + slopeT * axisA.x;
        double azP = axisB.z + slopeT * axisA.z;
        double axM = axisB.x - slopeT * axisA.x;
        double azM = axisB.z - slopeT * axisA.z;

        double[] polyX = new double[16];
        double[] polyZ = new double[16];
        boolean[] polyCut = new boolean[16];
        double[] tmpX = new double[16];
        double[] tmpZ = new double[16];
        boolean[] tmpCut = new boolean[16];
        int lastCx = Integer.MIN_VALUE;
        int lastCz = Integer.MIN_VALUE;
        WorldChunk lastChunk = null;

        for (int bx = minBx; bx <= maxBx && cache.fillQuadCount < MAX_FILL_QUADS; bx++) {
            for (int bz = minBz; bz <= maxBz && cache.fillQuadCount < MAX_FILL_QUADS; bz++) {
                double dxMid = (bx + 0.5) - startWorld.x;
                double dzMid = (bz + 0.5) - startWorld.z;

                // 水平正交轴方向在区块读取前做零开销快速剔除
                if (vertical) {
                    if (Math.abs(dxMid * axisB.x + dzMid * axisB.z) > centerThick + 1.25) {
                        continue;
                    }
                } else {
                    if (Math.abs(dxMid * axisA.x + dzMid * axisA.z) > halfSpan + 1.25) {
                        continue;
                    }
                }

                int cx = bx >> 4;
                int cz = bz >> 4;
                if (cx != lastCx || cz != lastCz) {
                    lastCx = cx;
                    lastCz = cz;
                    lastChunk = world.isChunkLoaded(cx, cz) ? world.getChunk(cx, cz) : null;
                }
                if (lastChunk == null) {
                    continue;
                }

                double horizProj = dxMid * fwdX + dzMid * fwdZ;
                double refY = startWorld.y + MathHelper.clamp(horizProj * slopeY, -48.0, 24.0);
                double wy = findCleaveSurfaceY(world, lastChunk, bx, bz, eyeY, refY, mutPos);
                if (Double.isNaN(wy)) {
                    continue;
                }

                double dy = (wy - 0.35) - startWorld.y;
                double uMid = dxMid * axisA.x + dy * axisA.y + dzMid * axisA.z;
                double vMid = dxMid * axisB.x + dy * axisB.y + dzMid * axisB.z;
                double uRef = MathHelper.clamp(uMid, -halfSpan, halfSpan);
                double lag0 = (uRef * uRef) / (halfSpan * halfSpan) * (halfSpan * 0.34);
                double dWaveMid = dxMid * aimDir.x + dy * aimDir.y + dzMid * aimDir.z + lag0;
                if (Math.abs(uMid) > halfSpan + 1.4
                        || Math.abs(vMid) > centerThick + 1.4
                        || dWaveMid < -1.5
                        || dWaveMid > maxRange + 1.5) {
                    continue;
                }

                double cx0 = bx - startWorld.x;
                double cz0 = bz - startWorld.z;
                polyX[0] = cx0;       polyZ[0] = cz0;       polyCut[0] = false;
                polyX[1] = cx0;       polyZ[1] = cz0 + 1.0; polyCut[1] = false;
                polyX[2] = cx0 + 1.0; polyZ[2] = cz0 + 1.0; polyCut[2] = false;
                polyX[3] = cx0 + 1.0; polyZ[3] = cz0;       polyCut[3] = false;
                int n = 4;

                double ayDy = axisA.y * dy;
                n = clipLinear(polyX, polyZ, polyCut, n, axisA.x, axisA.z, -halfSpan - ayDy, true, tmpX, tmpZ, tmpCut);
                if (n < 3) continue;
                n = clipLinear(tmpX, tmpZ, tmpCut, n, axisA.x, axisA.z, halfSpan - ayDy, false, polyX, polyZ, polyCut);
                if (n < 3) continue;

                double cyP = (axisB.y + slopeT * axisA.y) * dy;
                n = clipLinear(polyX, polyZ, polyCut, n, axP, azP, -centerThick - cyP, true, tmpX, tmpZ, tmpCut);
                if (n < 3) continue;
                n = clipLinear(tmpX, tmpZ, tmpCut, n, axP, azP, centerThick - cyP, false, polyX, polyZ, polyCut);
                if (n < 3) continue;

                double cyM = (axisB.y - slopeT * axisA.y) * dy;
                n = clipLinear(polyX, polyZ, polyCut, n, axM, azM, -centerThick - cyM, true, tmpX, tmpZ, tmpCut);
                if (n < 3) continue;
                n = clipLinear(tmpX, tmpZ, tmpCut, n, axM, azM, centerThick - cyM, false, polyX, polyZ, polyCut);
                if (n < 3) continue;

                double lagSlope = 0.68 * uRef / Math.max(1.0, halfSpan);
                double dxC = aimDir.x + lagSlope * axisA.x;
                double dzC = aimDir.z + lagSlope * axisA.z;
                double dcY = (aimDir.y + lagSlope * axisA.y) * dy + lag0 - lagSlope * uRef;
                n = clipLinear(polyX, polyZ, polyCut, n, dxC, dzC, -dcY, true, tmpX, tmpZ, tmpCut);
                if (n < 3) continue;
                n = clipLinear(tmpX, tmpZ, tmpCut, n, dxC, dzC, maxRange - dcY, false, polyX, polyZ, polyCut);
                if (n < 3) continue;

                float ry = (float) (wy + 0.055 - oy);
                float p0x = (float) (baseOx + polyX[0]);
                float p0z = (float) (baseOz + polyZ[0]);
                for (int k = 1; k < n - 1 && cache.fillQuadCount < MAX_FILL_QUADS; k += 2) {
                    int i2 = k + 1;
                    int i3 = Math.min(k + 2, n - 1);
                    pushFillQuad(
                            cache,
                            p0x, ry, p0z,
                            (float) (baseOx + polyX[k]), ry, (float) (baseOz + polyZ[k]),
                            (float) (baseOx + polyX[i2]), ry, (float) (baseOz + polyZ[i2]),
                            (float) (baseOx + polyX[i3]), ry, (float) (baseOz + polyZ[i3])
                    );
                }

                double by = wy + 0.068 - oy;
                for (int i = 0; i < n && cache.borderQuadCount < MAX_BORDER_QUADS; i++) {
                    int j = (i + 1) % n;
                    if (!polyCut[j]) {
                        continue;
                    }
                    double x0 = baseOx + polyX[i];
                    double z0 = baseOz + polyZ[i];
                    double x1 = baseOx + polyX[j];
                    double z1 = baseOz + polyZ[j];
                    double edx = x1 - x0;
                    double edz = z1 - z0;
                    double segLen = Math.hypot(edx, edz);
                    if (segLen <= 0.02) {
                        continue;
                    }
                    double ux = edx / segLen;
                    double uz = edz / segLen;
                    double ext = Math.min(0.035, segLen * 0.25);
                    double sx = -uz * 0.14;
                    double sz = ux * 0.14;
                    double ax0 = x0 - ux * ext;
                    double az0 = z0 - uz * ext;
                    double ax1 = x1 + ux * ext;
                    double az1 = z1 + uz * ext;
                    pushBorderQuad(
                            cache,
                            ax0 - sx, by, az0 - sz,
                            ax0 + sx, by, az0 + sz,
                            ax1 + sx, by, az1 + sz,
                            ax1 - sx, by, az1 - sz,
                            false
                    );
                }
            }
        }

        cache.world = world;
        cache.vertical = vertical;
        cache.lastRebuildNano = nowNano;
        cache.chargeRatio = chargeRatio;
        cache.pos = entityPos;
        cache.aimDir = aimDir;
    }

    private static void pushFillQuad(
            PreviewCache cache,
            float x0, float y0, float z0,
            float x1, float y1, float z1,
            float x2, float y2, float z2,
            float x3, float y3, float z3
    ) {
        if (cache.fillQuadCount >= MAX_FILL_QUADS) {
            return;
        }
        int p = cache.fillQuadCount * 12;
        float[] f = cache.fillVerts;
        f[p] = x0;     f[p + 1] = y0;  f[p + 2] = z0;
        f[p + 3] = x1; f[p + 4] = y1;  f[p + 5] = z1;
        f[p + 6] = x2; f[p + 7] = y2;  f[p + 8] = z2;
        f[p + 9] = x3; f[p + 10] = y3; f[p + 11] = z3;
        cache.fillQuadCount++;
    }

    private static double findCleaveSurfaceY(
            World world,
            WorldChunk chunk,
            int bx,
            int bz,
            double casterEyeY,
            double refY,
            BlockPos.Mutable mutPos
    ) {
        int bottomY = world.getBottomY();
        int topY = world.getTopY();
        int hmTop = world.getTopY(Heightmap.Type.MOTION_BLOCKING, bx, bz);
        if (hmTop <= bottomY) {
            return Double.NaN;
        }
        boolean outdoors = casterEyeY >= hmTop - 1.5;
        int startY = outdoors
                ? Math.min(topY - 1, hmTop)
                : Math.min(topY - 1, Math.min(hmTop, MathHelper.floor(Math.max(casterEyeY, refY) + 10.0)));
        int minY = outdoors
                ? Math.max(bottomY, hmTop - 4)
                : Math.max(bottomY, MathHelper.floor(Math.min(casterEyeY, refY) - 48.0));
        for (int y = startY; y >= minY; y--) {
            mutPos.set(bx, y, bz);
            BlockState state = chunk.getBlockState(mutPos);
            if (!state.getFluidState().isEmpty()) {
                return y + Math.max(0.12, state.getFluidState().getHeight(world, mutPos));
            }
            VoxelShape shape = state.getCollisionShape(world, mutPos);
            if (!shape.isEmpty()) {
                return y + shape.getMax(Direction.Axis.Y);
            }
        }
        return outdoors ? hmTop : Double.NaN;
    }

    private static void pushBorderQuad(
            PreviewCache cache,
            double x0, double y0, double z0,
            double x1, double y1, double z1,
            double x2, double y2, double z2,
            double x3, double y3, double z3,
            boolean isSpine
    ) {
        if (cache.borderQuadCount >= MAX_BORDER_QUADS) {
            return;
        }
        int idx = cache.borderQuadCount;
        int p = idx * 12;
        float[] c = cache.borderQuads;
        c[p] = (float) x0;     c[p + 1] = (float) y0;  c[p + 2] = (float) z0;
        c[p + 3] = (float) x1; c[p + 4] = (float) y1;  c[p + 5] = (float) z1;
        c[p + 6] = (float) x2; c[p + 7] = (float) y2;  c[p + 8] = (float) z2;
        c[p + 9] = (float) x3; c[p + 10] = (float) y3; c[p + 11] = (float) z3;
        cache.borderIsSpine[idx] = isSpine;
        cache.borderQuadCount = idx + 1;
    }

    private static int clipLinear(
            double[] inX, double[] inZ, boolean[] inCut, int n,
            double a, double b, double rhs, boolean keepGreater,
            double[] outX, double[] outZ, boolean[] outCut
    ) {
        int out = 0;
        for (int i = 0; i < n && out < 14; i++) {
            int j = (i + 1) % n;
            double d1 = a * inX[i] + b * inZ[i] - rhs;
            double d2 = a * inX[j] + b * inZ[j] - rhs;
            if (!keepGreater) {
                d1 = -d1;
                d2 = -d2;
            }
            boolean in1 = d1 >= 0.0;
            boolean in2 = d2 >= 0.0;
            if (in1 && in2) {
                outX[out] = inX[j];
                outZ[out] = inZ[j];
                outCut[out++] = inCut[j];
            } else if (in1) {
                double t = d1 / (d1 - d2);
                outX[out] = inX[i] + t * (inX[j] - inX[i]);
                outZ[out] = inZ[i] + t * (inZ[j] - inZ[i]);
                outCut[out++] = inCut[j];
            } else if (in2) {
                double t = d1 / (d1 - d2);
                outX[out] = inX[i] + t * (inX[j] - inX[i]);
                outZ[out] = inZ[i] + t * (inZ[j] - inZ[i]);
                outCut[out++] = true;
                if (out < 14) {
                    outX[out] = inX[j];
                    outZ[out] = inZ[j];
                    outCut[out++] = inCut[j];
                }
            }
        }
        return out;
    }

    private static void renderGiantCrescentWave(
            ClientWave wave,
            Vec3d camPos,
            MatrixStack.Entry entry,
            VertexConsumer vc
    ) {
        Vec3d headWorld = wave.startPos.add(wave.aimDir.multiply(wave.dist));
        Vec3d headRel = headWorld.subtract(camPos);
        if (headRel.lengthSquared() > 240.0 * 240.0) {
            return;
        }

        float progress = MathHelper.clamp(wave.dist / wave.maxRange, 0.0f, 1.0f);
        float decayFactor = MathHelper.lerp(progress, 1.0f, 0.42f);
        float fade = progress > 0.80f ? MathHelper.clamp((1.0f - progress) / 0.20f, 0.0f, 1.0f) : 1.0f;
        int alpha = MathHelper.clamp((int) (245.0f * fade * MathHelper.lerp(progress, 1.0f, 0.58f)), 0, 255);
        if (alpha <= 4) {
            return;
        }

        Vec3d right = wave.aimDir.crossProduct(new Vec3d(0.0, 1.0, 0.0));
        if (right.lengthSquared() < 1.0e-4) {
            right = new Vec3d(1.0, 0.0, 0.0);
        } else {
            right = right.normalize();
        }
        Vec3d up = right.crossProduct(wave.aimDir).normalize();
        right = wave.aimDir.crossProduct(up).normalize();

        Vec3d axisA = wave.vertical ? up : right;
        Vec3d axisB = wave.vertical ? right : up;

        int cr = MathHelper.clamp((int) (wave.r * 255.0f), 0, 255);
        int cg = MathHelper.clamp((int) (wave.g * 255.0f), 0, 255);
        int cb = MathHelper.clamp((int) (wave.b * 255.0f), 0, 255);

        // 1. 主体立体月牙巨刃（带白炽前刃、彩色刀腹与渐变拖尾，厚度随推进减弱逐步收薄）
        drawCrescentArc(
                entry, vc,
                headRel, wave.aimDir, axisA, axisB,
                wave.halfSpan, 13.5f * decayFactor, 3.50f * decayFactor,
                cr, cg, cb, alpha,
                true
        );

        // 2. 两侧翼梢高速剑气曳尾气丝
        for (int s = -2; s <= 2; s++) {
            float uNorm = s * 0.42f;
            float u = uNorm * wave.halfSpan;
            float lag = uNorm * uNorm * (wave.halfSpan * 0.36f);
            Vec3d wingStart = headRel.add(axisA.multiply(u)).subtract(wave.aimDir.multiply(lag + 1.6));
            Vec3d wingEnd = wingStart.subtract(wave.aimDir.multiply(Math.max(2.5f, 17.5f * decayFactor - Math.abs(uNorm) * 4.0f)));
            emitRibbonSegment(entry, vc, wingStart, wingEnd, axisB, 0.22f * decayFactor,
                    cr, cg, cb, (int) (alpha * 0.65f),
                    cr, cg, cb, 0);
        }
    }

    /**
     * 绘制带三维刀脊厚度的双面月牙弧斩（前刃高光白炽，中脊元素流光，尾部羽化消散）。
     */
    private static void drawCrescentArc(
            MatrixStack.Entry entry,
            VertexConsumer vc,
            Vec3d center,
            Vec3d aimDir,
            Vec3d axisA,
            Vec3d axisB,
            float halfSpan,
            float maxChord,
            float maxHalfThickB,
            int r,
            int g,
            int b,
            int alpha,
            boolean withWhiteCore
    ) {
        int segs = 44;
        int pts = segs + 1;
        Vec3d[] frontPts = new Vec3d[pts];
        Vec3d[] topPts = new Vec3d[pts];
        Vec3d[] botPts = new Vec3d[pts];
        Vec3d[] tailPts = new Vec3d[pts];
        int[] coreAlphas = new int[pts];

        for (int i = 0; i < pts; i++) {
            float uNorm = -1.0f + 2.0f * ((float) i / segs);
            float u = uNorm * halfSpan;
            float shape = Math.max(0.0f, 1.0f - uNorm * uNorm);
            float chord = maxChord * shape;
            float thickB = maxHalfThickB * shape;
            float lag = uNorm * uNorm * (halfSpan * 0.36f);

            Vec3d base = center.add(axisA.multiply(u)).subtract(aimDir.multiply(lag));
            frontPts[i] = base.add(aimDir.multiply(chord * 0.35f));
            topPts[i] = base.add(axisB.multiply(thickB)).subtract(aimDir.multiply(chord * 0.08f));
            botPts[i] = base.subtract(axisB.multiply(thickB)).subtract(aimDir.multiply(chord * 0.08f));
            tailPts[i] = base.subtract(aimDir.multiply(chord * 1.15f));
            coreAlphas[i] = MathHelper.clamp((int) (alpha * (0.30f + 0.70f * shape)), 0, 255);
        }

        int wr = withWhiteCore ? MathHelper.clamp((int) MathHelper.lerp(0.68f, r, 255f), 0, 255) : r;
        int wg = withWhiteCore ? MathHelper.clamp((int) MathHelper.lerp(0.68f, g, 255f), 0, 255) : g;
        int wb = withWhiteCore ? MathHelper.clamp((int) MathHelper.lerp(0.68f, b, 255f), 0, 255) : b;

        for (int i = 0; i < segs; i++) {
            int a0 = coreAlphas[i];
            int a1 = coreAlphas[i + 1];
            int midA0 = (int) (a0 * 0.80f);
            int midA1 = (int) (a1 * 0.80f);

            emitDoubleQuad(entry, vc,
                    frontPts[i], wr, wg, wb, a0,
                    topPts[i], r, g, b, midA0,
                    topPts[i + 1], r, g, b, midA1,
                    frontPts[i + 1], wr, wg, wb, a1);
            emitDoubleQuad(entry, vc,
                    topPts[i], r, g, b, midA0,
                    tailPts[i], r, g, b, 0,
                    tailPts[i + 1], r, g, b, 0,
                    topPts[i + 1], r, g, b, midA1);

            emitDoubleQuad(entry, vc,
                    frontPts[i], wr, wg, wb, a0,
                    botPts[i], r, g, b, midA0,
                    botPts[i + 1], r, g, b, midA1,
                    frontPts[i + 1], wr, wg, wb, a1);
            emitDoubleQuad(entry, vc,
                    botPts[i], r, g, b, midA0,
                    tailPts[i], r, g, b, 0,
                    tailPts[i + 1], r, g, b, 0,
                    botPts[i + 1], r, g, b, midA1);
        }
    }

    private static void emitRibbonSegment(
            MatrixStack.Entry entry,
            VertexConsumer vc,
            Vec3d p0,
            Vec3d p1,
            Vec3d upHint,
            float halfW,
            int r0, int g0, int b0, int a0,
            int r1, int g1, int b1, int a1
    ) {
        Vec3d dir = p1.subtract(p0);
        if (dir.lengthSquared() < 1.0e-6) {
            return;
        }
        Vec3d side = dir.crossProduct(upHint);
        if (side.lengthSquared() < 1.0e-6) {
            side = new Vec3d(1, 0, 0);
        } else {
            side = side.normalize().multiply(halfW);
        }
        emitDoubleQuad(entry, vc,
                p0.subtract(side), r0, g0, b0, a0,
                p0.add(side), r0, g0, b0, a0,
                p1.add(side), r1, g1, b1, a1,
                p1.subtract(side), r1, g1, b1, a1);
    }

    private static void emitDoubleQuad(
            MatrixStack.Entry entry,
            VertexConsumer vc,
            Vec3d v0, int r0, int g0, int b0, int a0,
            Vec3d v1, int r1, int g1, int b1, int a1,
            Vec3d v2, int r2, int g2, int b2, int a2,
            Vec3d v3, int r3, int g3, int b3, int a3
    ) {
        vc.vertex(entry, (float) v0.x, (float) v0.y, (float) v0.z).color(r0, g0, b0, a0).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
        vc.vertex(entry, (float) v1.x, (float) v1.y, (float) v1.z).color(r1, g1, b1, a1).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
        vc.vertex(entry, (float) v2.x, (float) v2.y, (float) v2.z).color(r2, g2, b2, a2).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
        vc.vertex(entry, (float) v3.x, (float) v3.y, (float) v3.z).color(r3, g3, b3, a3).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);

        vc.vertex(entry, (float) v3.x, (float) v3.y, (float) v3.z).color(r3, g3, b3, a3).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, -1f, 0f);
        vc.vertex(entry, (float) v2.x, (float) v2.y, (float) v2.z).color(r2, g2, b2, a2).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, -1f, 0f);
        vc.vertex(entry, (float) v1.x, (float) v1.y, (float) v1.z).color(r1, g1, b1, a1).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, -1f, 0f);
        vc.vertex(entry, (float) v0.x, (float) v0.y, (float) v0.z).color(r0, g0, b0, a0).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, -1f, 0f);
    }

    private static Vec3d rightAxisOf(Vec3d aimDir) {
        Vec3d right = aimDir.crossProduct(new Vec3d(0.0, 1.0, 0.0));
        if (right.lengthSquared() < 1.0e-4) {
            return new Vec3d(1.0, 0.0, 0.0);
        }
        return right.normalize();
    }

    /**
     * 计算玩家手中佩剑剑柄位置（与第一人称/第三人称持剑动作精确对齐，作为巨剑虚影起点）。
     */
    private static Vec3d computeHandSwordPivot(
            Vec3d relEye,
            Vec3d aimDir,
            Vec3d right,
            Vec3d up,
            float vertBlend,
            boolean firstPerson
    ) {
        Vec3d vertPivot;
        Vec3d horizPivot;
        if (firstPerson) {
            vertPivot = relEye.add(aimDir.multiply(0.62)).subtract(up.multiply(0.16));
            horizPivot = relEye.add(aimDir.multiply(0.58)).add(right.multiply(0.24)).subtract(up.multiply(0.18));
        } else {
            vertPivot = relEye.add(up.multiply(0.48)).add(aimDir.multiply(0.28));
            horizPivot = relEye.add(right.multiply(0.35)).subtract(up.multiply(0.48)).add(aimDir.multiply(0.50));
        }
        return new Vec3d(
                MathHelper.lerp(vertBlend, horizPivot.x, vertPivot.x),
                MathHelper.lerp(vertBlend, horizPivot.y, vertPivot.y),
                MathHelper.lerp(vertBlend, horizPivot.z, vertPivot.z)
        );
    }

    /**
     * 蓄势期：以玩家手中佩剑为起点凝聚剑魄虚影，随横扫/纵劈切换与蓄力程度缓缓延伸放大。
     */
    private static void renderChargeGiantPhantom(
            MinecraftClient client,
            ItemRenderer itemRenderer,
            Entity entity,
            SkyCleaveClientState.ChargeInfo info,
            float tickDelta,
            Vec3d camPos,
            MatrixStack matrices,
            VertexConsumer phantomVc
    ) {
        Vec3d pos = new Vec3d(
                MathHelper.lerp(tickDelta, entity.prevX, entity.getX()),
                MathHelper.lerp(tickDelta, entity.prevY, entity.getY()),
                MathHelper.lerp(tickDelta, entity.prevZ, entity.getZ())
        );
        Vec3d relEye = pos.add(0.0, entity.getStandingEyeHeight(), 0.0).subtract(camPos);
        if (relEye.lengthSquared() > 160.0 * 160.0) {
            return;
        }

        ItemStack stack = entity instanceof PlayerEntity p ? p.getMainHandStack() : ItemStack.EMPTY;
        if (stack.isEmpty()) {
            stack = new ItemStack(Items.DIAMOND_SWORD);
        }

        Vec3d aimDir = entity.getRotationVec(tickDelta).normalize();
        Vec3d right = rightAxisOf(aimDir);
        Vec3d up = right.crossProduct(aimDir).normalize();

        float elapsedSec = (float) ((System.nanoTime() - info.startNano) / 1_000_000_000.0);
        float chargeRatio = MathHelper.clamp((elapsedSec * 20.0f) / info.fullChargeTicks, 0.0f, 1.0f);
        float vertBlend = info.visualRollDeg / 90.0f;
        float breath = MathHelper.sin(elapsedSec * 4.5f) * 1.6f;

        boolean firstPerson = (entity == client.player) && client.options.getPerspective().isFirstPerson();
        Vec3d pivotRel = computeHandSwordPivot(relEye, aimDir, right, up, vertBlend, firstPerson);

        float scale = MathHelper.lerp(chargeRatio, 3.2f, 5.0f);
        float swingDeg = MathHelper.lerp(vertBlend, -16.0f, -14.0f) + breath;
        float pulse = 0.85f + 0.15f * MathHelper.sin(elapsedSec * 7.5f);
        float mainAlpha = (firstPerson ? 0.24f : 0.30f) + (firstPerson ? 0.16f : 0.22f) * chargeRatio;
        mainAlpha *= pulse;

        float mr = MathHelper.lerp(0.35f, info.r, 1.0f);
        float mg = MathHelper.lerp(0.35f, info.g, 1.0f);
        float mb = MathHelper.lerp(0.35f, info.b, 1.0f);

        // 外层法相光晕
        renderGiantPhantomSword(
                client, itemRenderer, stack, entity.getId(),
                matrices, phantomVc,
                pivotRel, aimDir, vertBlend, swingDeg,
                scale * 1.08f, info.r, info.g, info.b, mainAlpha * 0.38f
        );
        // 内层凝聚剑魄
        renderGiantPhantomSword(
                client, itemRenderer, stack, entity.getId(),
                matrices, phantomVc,
                pivotRel, aimDir, vertBlend, swingDeg,
                scale, mr, mg, mb, mainAlpha
        );
    }

    /**
     * 挥斩期：以手握佩剑处为轴心同步挥出剑魄虚影（纵劈自上而下劈落，横劈自右向左横扫），带两道拖影残影。
     */
    private static void renderWaveGiantPhantomSwing(
            MinecraftClient client,
            ItemRenderer itemRenderer,
            ClientWave wave,
            Vec3d camPos,
            MatrixStack matrices,
            VertexConsumer phantomVc
    ) {
        Vec3d casterEyeRel = wave.startPos.subtract(wave.aimDir.multiply(1.35)).subtract(camPos);
        if (casterEyeRel.lengthSquared() > 240.0 * 240.0) {
            return;
        }

        Item item = Registries.ITEM.get(wave.swordItemRawId);
        ItemStack stack = (item == Items.AIR) ? new ItemStack(Items.DIAMOND_SWORD) : new ItemStack(item);

        Vec3d right = rightAxisOf(wave.aimDir);
        Vec3d up = right.crossProduct(wave.aimDir).normalize();

        float vertBlend = wave.vertical ? 1.0f : 0.0f;
        boolean firstPerson = client.player != null
                && client.player.getId() == wave.ownerEntityId
                && client.options.getPerspective().isFirstPerson();
        Vec3d pivotRel = computeHandSwordPivot(casterEyeRel, wave.aimDir, right, up, vertBlend, firstPerson);

        float fadeOut = wave.motionSec <= PHANTOM_SWING_SEC
                ? 1.0f
                : MathHelper.clamp(1.0f - (wave.motionSec - PHANTOM_SWING_SEC) / (PHANTOM_TOTAL_SEC - PHANTOM_SWING_SEC), 0.0f, 1.0f);
        if (fadeOut <= 0.02f) {
            return;
        }

        float startDeg = wave.vertical ? -14.0f : -16.0f;
        float endDeg = wave.vertical ? 138.0f : 164.0f;
        float rawT = MathHelper.clamp(wave.motionSec / PHANTOM_SWING_SEC, 0.0f, 1.0f);

        float mr = MathHelper.lerp(0.42f, wave.r, 1.0f);
        float mg = MathHelper.lerp(0.42f, wave.g, 1.0f);
        float mb = MathHelper.lerp(0.42f, wave.b, 1.0f);

        // 先画两道紧随其后的剑影残影，再画主剑魄虚影
        for (int idx = 2; idx >= 0; idx--) {
            float sampleT = rawT - idx * 0.075f;
            if (sampleT < 0.0f) {
                continue;
            }
            float inv = 1.0f - sampleT;
            float ease = 1.0f - inv * inv * inv;
            float swingDeg = MathHelper.lerp(ease, startDeg, endDeg);

            float layerAlpha = switch (idx) {
                case 0 -> 0.76f * fadeOut;
                case 1 -> 0.36f * fadeOut;
                default -> 0.16f * fadeOut;
            };
            float scale = 5.6f - idx * 0.25f;
            float cr = idx == 0 ? mr : wave.r;
            float cg = idx == 0 ? mg : wave.g;
            float cb = idx == 0 ? mb : wave.b;

            renderGiantPhantomSword(
                    client, itemRenderer, stack, idx + 101,
                    matrices, phantomVc,
                    pivotRel, wave.aimDir, vertBlend, swingDeg,
                    scale, cr, cg, cb, layerAlpha
            );
        }
    }

    /**
     * 以手中剑柄为起点渲染半透明全亮本命剑虚影，剑刃始终沿挥斩方向切入。
     */
    private static void renderGiantPhantomSword(
            MinecraftClient client,
            ItemRenderer itemRenderer,
            ItemStack stack,
            int seed,
            MatrixStack matrices,
            VertexConsumer phantomVc,
            Vec3d pivotRel,
            Vec3d aimDir,
            float vertBlend,
            float swingDeg,
            float scale,
            float r,
            float g,
            float b,
            float alpha
    ) {
        if (alpha <= 0.015f || client.world == null) {
            return;
        }
        BakedModel model = itemRenderer.getModel(stack, client.world, null, seed);
        Random random = Random.create();

        float yawDeg = (float) Math.toDegrees(Math.atan2(-aimDir.x, -aimDir.z));
        float horiz = (float) Math.hypot(aimDir.x, aimDir.z);
        float pitchDeg = (float) Math.toDegrees(Math.atan2(aimDir.y, horiz));

        matrices.push();
        matrices.translate(pivotRel.x, pivotRel.y, pivotRel.z);
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(yawDeg));
        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(pitchDeg));
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(MathHelper.lerp(vertBlend, -90.0f, 0.0f)));
        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-swingDeg));
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(90.0f));
        matrices.scale(scale, scale, scale);
        matrices.translate(0.0f, 0.42f, 0.0f);
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(45.0f));
        matrices.translate(-0.5f, -0.5f, -0.5f);

        MatrixStack.Entry entry = matrices.peek();
        for (Direction dir : Direction.values()) {
            random.setSeed(42L);
            for (BakedQuad quad : model.getQuads(null, dir, random)) {
                phantomVc.quad(entry, quad, r, g, b, alpha, FULLBRIGHT, OverlayTexture.DEFAULT_UV);
            }
        }
        random.setSeed(42L);
        for (BakedQuad quad : model.getQuads(null, null, random)) {
            phantomVc.quad(entry, quad, r, g, b, alpha, FULLBRIGHT, OverlayTexture.DEFAULT_UV);
        }
        matrices.pop();
    }

    private static class ClientWave {
        final Vec3d startPos;
        final Vec3d aimDir;
        final boolean vertical;
        final float halfSpan;
        final float maxRange;
        final float speedPerSec;
        final int ownerEntityId;
        final int swordItemRawId;
        final float r;
        final float g;
        final float b;
        final SkyCleaveWorldVfx.WaveTracker vfxTracker;
        float dist = 0.0f;
        float ageSec = 0.0f;
        float motionSec = 0.0f;

        ClientWave(
                Vec3d startPos,
                Vec3d aimDir,
                boolean vertical,
                float halfSpan,
                float maxRange,
                float speedPerSec,
                int ownerEntityId,
                int swordItemRawId,
                float r,
                float g,
                float b,
                SkyCleaveWorldVfx.WaveTracker vfxTracker
        ) {
            this.startPos = startPos;
            this.aimDir = aimDir;
            this.vertical = vertical;
            this.halfSpan = halfSpan;
            this.maxRange = maxRange;
            this.speedPerSec = speedPerSec;
            this.ownerEntityId = ownerEntityId;
            this.swordItemRawId = swordItemRawId;
            this.r = r;
            this.g = g;
            this.b = b;
            this.vfxTracker = vfxTracker;
        }
    }

    private static class PreviewCache {
        World world;
        boolean vertical = false;
        long lastRebuildNano = 0L;
        float chargeRatio = -1.0f;
        Vec3d pos = Vec3d.ZERO;
        Vec3d aimDir = Vec3d.ZERO;
        int originX = 0;
        int originY = 0;
        int originZ = 0;
        int fillQuadCount = 0;
        int borderQuadCount = 0;
        final float[] fillVerts = new float[MAX_FILL_QUADS * 12];
        final float[] borderQuads = new float[MAX_BORDER_QUADS * 12];
        final boolean[] borderIsSpine = new boolean[MAX_BORDER_QUADS];
    }
}

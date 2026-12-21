package com.starwings.swordnurture.client;

import com.starwings.swordnurture.combat.SkyCleaveManager;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.WorldRenderer;
import net.minecraft.client.render.block.BlockRenderManager;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.random.Random;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

/**
 * 「裂穹一剑」世界交互层纯客户端演出控制器（第二步）：
 * <ul>
 *     <li><b>崩飞残骸</b>：出剑瞬间采样裸露表层与外圈植被方块，随波头推进以纯客户端旋转假方块按共享风场掀飞、重力落地弹跳后消散。</li>
 *     <li><b>燃烧焦痕</b>：紧跟波尾扫描切面两侧及切口边缘 1~3 格内的真实裸露方块，使用原版黑石（焦化炭层）与岩浆块（余温裂纹）贴图渲染其全部可见面。</li>
 * </ul>
 */
public final class SkyCleaveWorldVfx {
    private static final int FULLBRIGHT = LightmapTextureManager.MAX_LIGHT_COORDINATE;
    private static final Box FULL_UNIT_BOX = new Box(0.0, 0.0, 0.0, 1.0, 1.0, 1.0);

    private static final int MAX_ACTIVE_DEBRIS = 480;
    private static final int MAX_DEBRIS_PER_WAVE = 280;
    private static final int MAX_ACTIVE_SCARS = 8000;
    private static final int MAX_SCARS_PER_WAVE = 6000;
    private static final int MAX_ACTIVE_MOTES = 320;
    private static final float SCAR_MAX_AGE_SEC = 5.4f;

    private static final List<ClientDebris> ACTIVE_DEBRIS = new ArrayList<>();
    private static final List<ClientScar> ACTIVE_SCARS = new ArrayList<>();
    private static final List<ClientMote> ACTIVE_MOTES = new ArrayList<>();

    private SkyCleaveWorldVfx() {
    }

    public static void clear() {
        ACTIVE_DEBRIS.clear();
        ACTIVE_SCARS.clear();
        ACTIVE_MOTES.clear();
    }

    public static boolean hasActiveEffects() {
        return !ACTIVE_DEBRIS.isEmpty() || !ACTIVE_SCARS.isEmpty() || !ACTIVE_MOTES.isEmpty();
    }

    /**
     * 在出剑瞬间预采样沿途飞溅残骸，并初始化实时切面剑痕扫描器。
     */
    public static WaveTracker prepareWaveEffects(
            World world,
            Vec3d startPos,
            Vec3d aimDir,
            boolean vertical,
            float halfSpan,
            float maxRange,
            float r,
            float g,
            float b
    ) {
        Vec3d right = aimDir.crossProduct(new Vec3d(0.0, 1.0, 0.0));
        if (right.lengthSquared() < 1.0e-4) {
            right = new Vec3d(1.0, 0.0, 0.0);
        } else {
            right = right.normalize();
        }
        Vec3d up = right.crossProduct(aimDir).normalize();
        Vec3d axisA = vertical ? up : right;
        Vec3d axisB = vertical ? right : up;

        WaveTracker tracker = new WaveTracker(startPos, aimDir, axisA, axisB, vertical, halfSpan, maxRange, r, g, b);
        if (world == null) {
            tracker.scarScanDist = maxRange + 1.0f;
            return tracker;
        }

        Random rng = Random.create(System.nanoTime());
        BlockPos.Mutable mutPos = new BlockPos.Mutable();
        BlockPos.Mutable probePos = new BlockPos.Mutable();
        Set<Long> sampledDebris = new HashSet<>(512);

        int bottomY = world.getBottomY();
        int topY = world.getTopY();

        // 预采样崩飞残骸（核心裸露破损块 + 外扩 12 格植被气浪碎屑）
        float outerSpan = halfSpan + 12.0f;
        for (float d = 2.0f; d <= maxRange && tracker.pendingDebris.size() < MAX_DEBRIS_PER_WAVE; d += 1.8f) {
            float progress = MathHelper.clamp(d / Math.max(1.0f, maxRange), 0.0f, 1.0f);
            float powerFactor = MathHelper.clamp(1.0f - 0.35f * progress, 0.35f, 1.0f);
            Vec3d sliceCenter = startPos.add(aimDir.multiply(d));
            int sliceSpawned = 0;

            for (float u = -outerSpan; u <= outerSpan && sliceSpawned < 9; u += 2.2f) {
                float uNorm = u / halfSpan;
                float lag = Math.min(uNorm * uNorm, 1.35f) * (halfSpan * 0.34f);
                for (float v = -5.4f; v <= 5.4f && sliceSpawned < 9; v += 1.7f) {
                    double px = sliceCenter.x + axisA.x * u + axisB.x * v - aimDir.x * lag;
                    double py = sliceCenter.y + axisA.y * u + axisB.y * v - aimDir.y * lag;
                    double pz = sliceCenter.z + axisA.z * u + axisB.z * v - aimDir.z * lag;

                    int bx = MathHelper.floor(px);
                    int by = MathHelper.floor(py);
                    int bz = MathHelper.floor(pz);
                    if (by <= bottomY || by >= topY || !world.isChunkLoaded(bx >> 4, bz >> 4)) {
                        continue;
                    }
                    mutPos.set(bx, by, bz);
                    long packed = mutPos.asLong();
                    if (!sampledDebris.add(packed)) {
                        continue;
                    }

                    BlockState state = world.getBlockState(mutPos);
                    if (state.isAir() || !state.getFluidState().isEmpty()) {
                        continue;
                    }

                    boolean inCore = Math.abs(u) <= halfSpan && Math.abs(v) <= 3.6f;
                    if (inCore) {
                        if (!SkyCleaveManager.canCleaveBlock(world, mutPos, state) || getExposedFaceMask(world, mutPos, probePos) == 0) {
                            continue;
                        }
                        if (rng.nextFloat() >= 0.28f) {
                            continue;
                        }
                        Vec3d baseVel = SkyCleaveManager.computeWindImpulse(
                                u, v, aimDir, axisA, axisB, halfSpan, vertical, powerFactor, 13.5
                        );
                        Vec3d vel = baseVel.add(
                                (rng.nextDouble() - 0.5) * 4.5,
                                1.8 + rng.nextDouble() * 5.0,
                                (rng.nextDouble() - 0.5) * 4.5
                        );
                        tracker.pendingDebris.add(new PendingDebris(
                                d,
                                new Vec3d(bx + 0.5, by + 0.5, bz + 0.5),
                                vel,
                                state,
                                false,
                                0.44f + rng.nextFloat() * 0.48f,
                                1.8f + rng.nextFloat() * 1.1f,
                                rng.nextFloat() * 360.0f,
                                rng.nextFloat() * 360.0f,
                                (rng.nextFloat() - 0.5f) * 320.0f,
                                (rng.nextFloat() - 0.5f) * 320.0f,
                                (rng.nextFloat() - 0.5f) * 320.0f
                        ));
                        sliceSpawned++;
                    } else if (SkyCleaveManager.isOuterWindFragileBlock(world, mutPos, state) && rng.nextFloat() < 0.32f) {
                        Vec3d baseVel = SkyCleaveManager.computeWindImpulse(
                                u, v, aimDir, axisA, axisB, halfSpan, vertical, powerFactor, 11.5
                        );
                        Vec3d vel = baseVel.add(
                                (rng.nextDouble() - 0.5) * 5.2,
                                2.4 + rng.nextDouble() * 4.2,
                                (rng.nextDouble() - 0.5) * 5.2
                        );
                        tracker.pendingDebris.add(new PendingDebris(
                                d,
                                new Vec3d(bx + 0.5, by + 0.5, bz + 0.5),
                                vel,
                                state,
                                true,
                                0.38f + rng.nextFloat() * 0.36f,
                                2.1f + rng.nextFloat() * 1.2f,
                                rng.nextFloat() * 360.0f,
                                rng.nextFloat() * 360.0f,
                                (rng.nextFloat() - 0.5f) * 420.0f,
                                (rng.nextFloat() - 0.5f) * 420.0f,
                                (rng.nextFloat() - 0.5f) * 420.0f
                        ));
                        sliceSpawned++;
                    }
                }
            }
        }

        return tracker;
    }

    private static int getExposedFaceMask(World world, BlockPos pos, BlockPos.Mutable probe) {
        int mask = 0;
        for (Direction dir : Direction.values()) {
            probe.set(pos, dir);
            BlockState n = world.getBlockState(probe);
            if (!n.isOpaqueFullCube(world, probe) && n.getFluidState().isEmpty()) {
                mask |= (1 << dir.ordinal());
            }
        }
        return mask;
    }

    public static boolean isWaveScanDone(WaveTracker tracker) {
        return tracker == null || tracker.scarScanDist >= tracker.maxRange;
    }

    /**
     * 随剑气推进释放飞溅残骸，并紧跟波尾扫描切开表面及其外侧 1~3 格的真实裸露方块以生成全包裹焦痕。
     */
    public static void drainAndScanForWave(World world, WaveTracker tracker, float currentWaveDist, boolean waveFinished) {
        if (tracker == null) {
            return;
        }
        while (tracker.debrisCursor < tracker.pendingDebris.size()) {
            PendingDebris p = tracker.pendingDebris.get(tracker.debrisCursor);
            if (p.triggerDist > currentWaveDist) {
                break;
            }
            tracker.debrisCursor++;
            if (ACTIVE_DEBRIS.size() < MAX_ACTIVE_DEBRIS) {
                ACTIVE_DEBRIS.add(new ClientDebris(p));
            }
        }

        if (world == null || tracker.scarCount >= MAX_SCARS_PER_WAVE) {
            tracker.scarScanDist = tracker.maxRange;
            return;
        }

        // 紧随剑气波头后方 ~3.5 格处扫描（此时服务端方块破坏已同步至客户端世界）
        float targetScanDist = waveFinished
                ? tracker.maxRange
                : Math.min(tracker.maxRange, currentWaveDist - 3.5f);
        if (targetScanDist <= tracker.scarScanDist) {
            return;
        }

        BlockPos.Mutable mutPos = new BlockPos.Mutable();
        BlockPos.Mutable probePos = new BlockPos.Mutable();
        int bottomY = world.getBottomY();
        int topY = world.getTopY();
        Random rng = Random.create(Float.floatToIntBits(tracker.scarScanDist) ^ 0x517cc1b7L);

        int uSteps = Math.max(1, MathHelper.ceil((tracker.halfSpan * 2.0f) / 0.72f));
        for (; tracker.scarScanDist <= targetScanDist && tracker.scarCount < MAX_SCARS_PER_WAVE; tracker.scarScanDist += 0.72f) {
            float d = tracker.scarScanDist;
            Vec3d sliceCenter = tracker.startPos.add(tracker.aimDir.multiply(d));

            for (int ui = 0; ui <= uSteps && tracker.scarCount < MAX_SCARS_PER_WAVE; ui++) {
                float u = MathHelper.lerp((float) ui / uSteps, -tracker.halfSpan, tracker.halfSpan);
                float uNorm = u / tracker.halfSpan;
                float lag = (uNorm * uNorm) * (tracker.halfSpan * 0.34f);
                float thickHalf = MathHelper.lerp(Math.abs(uNorm), 3.60f, 1.45f);

                if (!tracker.vertical) {
                    // 1) 横劈下方：从切腔中心向下扫描至真实槽底方块
                    for (float v = 0.2f; v >= -(thickHalf + 1.8f); v -= 0.68f) {
                        if (trySpawnBurnScar(world, sliceCenter, tracker.axisA, tracker.axisB, tracker.aimDir,
                                u, v, lag, 1.0f, mutPos, probePos, bottomY, topY, tracker, rng)) {
                            break;
                        }
                    }

                    // 2) 横劈上方：从切腔中心向上扫描至切口顶壁 / 山体断面边缘并再外延 1~3 格
                    for (float v = 0.2f; v <= thickHalf + 2.2f; v += 0.68f) {
                        if (trySpawnBurnScar(world, sliceCenter, tracker.axisA, tracker.axisB, tracker.aimDir,
                                u, v, lag, 1.0f, mutPos, probePos, bottomY, topY, tracker, rng)) {
                            for (int ring = 1; ring <= 3; ring++) {
                                float intensity = switch (ring) {
                                    case 1 -> 0.80f;
                                    case 2 -> 0.55f;
                                    default -> 0.32f;
                                };
                                trySpawnBurnScar(world, sliceCenter, tracker.axisA, tracker.axisB, tracker.aimDir,
                                        u, v + ring * 0.90f, lag, intensity, mutPos, probePos, bottomY, topY, tracker, rng);
                            }
                            break;
                        }
                    }

                    // 3) 横劈左右翼缘切口壁面：覆盖上下全高并向两侧外延 1~3 格
                    if (Math.abs(u) >= tracker.halfSpan - 1.6f) {
                        float sign = u == 0.0f ? 1.0f : Math.signum(u);
                        for (int ring = 0; ring <= 3; ring++) {
                            float intensity = ring == 0 ? 1.0f : MathHelper.lerp((ring - 1) / 2.0f, 0.82f, 0.34f);
                            float uRim = u + sign * (0.65f + ring * 0.90f);
                            for (float vProbe = thickHalf + 1.5f; vProbe >= -(thickHalf + 1.5f); vProbe -= 0.80f) {
                                trySpawnBurnScar(world, sliceCenter, tracker.axisA, tracker.axisB, tracker.aimDir,
                                        uRim, vProbe, lag, intensity, mutPos, probePos, bottomY, topY, tracker, rng);
                            }
                        }
                    }
                } else {
                    // 纵劈：左右两侧切壁核心切面 + 向切口外侧地表延伸 1~3 格
                    for (int side = -1; side <= 1; side += 2) {
                        boolean foundWall = false;
                        float wallV = thickHalf;
                        for (float v = 0.2f; v <= thickHalf + 1.6f; v += 0.70f) {
                            if (trySpawnBurnScar(world, sliceCenter, tracker.axisA, tracker.axisB, tracker.aimDir,
                                    u, side * v, lag, 1.0f, mutPos, probePos, bottomY, topY, tracker, rng)) {
                                foundWall = true;
                                wallV = v;
                                break;
                            }
                        }
                        if (foundWall) {
                            // 向外侧延伸 1~3 格附近地表方块（仅对有裸露面的方块生效，自动跳过地下实心块）
                            for (int ring = 1; ring <= 3; ring++) {
                                float intensity = switch (ring) {
                                    case 1 -> 0.82f;
                                    case 2 -> 0.56f;
                                    default -> 0.34f;
                                };
                                trySpawnBurnScar(world, sliceCenter, tracker.axisA, tracker.axisB, tracker.aimDir,
                                        u, side * (wallV + ring * 0.95f), lag, intensity, mutPos, probePos, bottomY, topY, tracker, rng);
                            }
                        }
                    }
                    // 纵劈裂谷槽底
                    if (u <= -tracker.halfSpan + 3.0f) {
                        trySpawnBurnScar(world, sliceCenter, tracker.axisA, tracker.axisB, tracker.aimDir,
                                u - 0.65f, 0.0f, lag, 1.0f, mutPos, probePos, bottomY, topY, tracker, rng);
                    }
                }
            }
        }
    }

    private static boolean trySpawnBurnScar(
            World world,
            Vec3d sliceCenter,
            Vec3d axisA,
            Vec3d axisB,
            Vec3d aimDir,
            float u,
            float v,
            float lag,
            float intensity,
            BlockPos.Mutable mutPos,
            BlockPos.Mutable probePos,
            int bottomY,
            int topY,
            WaveTracker tracker,
            Random rng
    ) {
        double px = sliceCenter.x + axisA.x * u + axisB.x * v - aimDir.x * lag;
        double py = sliceCenter.y + axisA.y * u + axisB.y * v - aimDir.y * lag;
        double pz = sliceCenter.z + axisA.z * u + axisB.z * v - aimDir.z * lag;

        int bx = MathHelper.floor(px);
        int by = MathHelper.floor(py);
        int bz = MathHelper.floor(pz);
        if (by <= bottomY || by >= topY || !world.isChunkLoaded(bx >> 4, bz >> 4)) {
            return false;
        }
        mutPos.set(bx, by, bz);
        long packed = mutPos.asLong();

        BlockState state = world.getBlockState(mutPos);
        if (state.isAir() || !state.getFluidState().isEmpty()) {
            return false;
        }
        VoxelShape shape = state.getCollisionShape(world, mutPos);
        if (shape.isEmpty()) {
            return false;
        }

        // 只筛选接近切开表面的裸露方块（收集其所有非遮挡面以一次包覆，消除某面缺失与地下无用计算）
        int faceMask = getExposedFaceMask(world, mutPos, probePos);
        if (faceMask == 0) {
            return false;
        }

        if (!tracker.scarredBlocks.add(packed)) {
            return true;
        }
        if (tracker.scarCount >= MAX_SCARS_PER_WAVE || ACTIVE_SCARS.size() >= MAX_ACTIVE_SCARS) {
            return true;
        }

        Box box = shape.getBoundingBox();
        float seed = rng.nextFloat();
        ACTIVE_SCARS.add(new ClientScar(
                mutPos.toImmutable(),
                box,
                faceMask,
                intensity,
                tracker.scarR,
                tracker.scarG,
                tracker.scarB,
                (float) tracker.aimDir.x,
                (float) tracker.aimDir.y,
                (float) tracker.aimDir.z,
                seed
        ));
        tracker.scarCount++;

        if (intensity >= 0.65f && ACTIVE_MOTES.size() < MAX_ACTIVE_MOTES && rng.nextFloat() < 0.11f) {
            ACTIVE_MOTES.add(new ClientMote(
                    bx + 0.15 + rng.nextDouble() * 0.70,
                    by + box.maxY + 0.08 + rng.nextDouble() * 0.25,
                    bz + 0.15 + rng.nextDouble() * 0.70,
                    (rng.nextDouble() - 0.5) * 0.35,
                    0.45 + rng.nextDouble() * 0.65,
                    (rng.nextDouble() - 0.5) * 0.35,
                    0.045f + rng.nextFloat() * 0.045f,
                    1.6f + rng.nextFloat() * 1.4f,
                    rng.nextFloat() * MathHelper.TAU,
                    tracker.scarR,
                    tracker.scarG,
                    tracker.scarB
            ));
        }

        if (intensity >= 0.7f && tracker.smokeCount < 36 && rng.nextFloat() < 0.035f) {
            tracker.smokeCount++;
            world.addParticle(
                    ParticleTypes.SMOKE,
                    bx + 0.5,
                    by + box.maxY + 0.08,
                    bz + 0.5,
                    (rng.nextDouble() - 0.5) * 0.02,
                    0.03 + rng.nextDouble() * 0.035,
                    (rng.nextDouble() - 0.5) * 0.02
            );
        }
        return true;
    }

    /**
     * 推动纯客户端残骸重力/弹跳物理与剑痕消退计时。
     */
    public static void update(World world, float deltaSec) {
        if (world == null) {
            clear();
            return;
        }

        Iterator<ClientDebris> dIt = ACTIVE_DEBRIS.iterator();
        BlockPos.Mutable checkPos = new BlockPos.Mutable();
        while (dIt.hasNext()) {
            ClientDebris d = dIt.next();
            d.ageSec += deltaSec;
            if (d.ageSec >= d.maxAgeSec) {
                dIt.remove();
                continue;
            }

            double gravity = d.lightFoliage ? 11.0 : 24.0;
            double drag = Math.max(0.0, 1.0 - (d.lightFoliage ? 1.45 : 0.72) * deltaSec);
            d.vx = d.vx * drag;
            d.vy = (d.vy - gravity * deltaSec) * drag;
            d.vz = d.vz * drag;

            double nx = d.x + d.vx * deltaSec;
            double ny = d.y + d.vy * deltaSec;
            double nz = d.z + d.vz * deltaSec;

            checkPos.set(MathHelper.floor(nx), MathHelper.floor(ny), MathHelper.floor(nz));
            if (world.isChunkLoaded(checkPos.getX() >> 4, checkPos.getZ() >> 4)) {
                BlockState hitState = world.getBlockState(checkPos);
                if (!hitState.getCollisionShape(world, checkPos).isEmpty() && d.vy < 0.0) {
                    if (!d.bounced) {
                        d.bounced = true;
                        d.vy = Math.abs(d.vy) * 0.34 + 0.8;
                        d.vx *= 0.55;
                        d.vz *= 0.55;
                        d.spinX *= 0.45f;
                        d.spinY *= 0.45f;
                        d.spinZ *= 0.45f;
                        ny = checkPos.getY() + 1.05;
                    } else {
                        d.vx *= 0.35;
                        d.vy = 0.0;
                        d.vz *= 0.35;
                        d.spinX *= 0.2f;
                        d.spinY *= 0.2f;
                        d.spinZ *= 0.2f;
                        ny = checkPos.getY() + 1.02;
                    }
                }
            }

            d.x = nx;
            d.y = ny;
            d.z = nz;
            d.rotX += d.spinX * deltaSec;
            d.rotY += d.spinY * deltaSec;
            d.rotZ += d.spinZ * deltaSec;
        }

        Iterator<ClientScar> sIt = ACTIVE_SCARS.iterator();
        while (sIt.hasNext()) {
            ClientScar s = sIt.next();
            s.ageSec += deltaSec;
            if (s.ageSec >= SCAR_MAX_AGE_SEC) {
                sIt.remove();
            }
        }

        Iterator<ClientMote> mIt = ACTIVE_MOTES.iterator();
        while (mIt.hasNext()) {
            ClientMote m = mIt.next();
            m.ageSec += deltaSec;
            if (m.ageSec >= m.maxAgeSec) {
                mIt.remove();
                continue;
            }
            float sway = MathHelper.sin(m.ageSec * 4.5f + m.phase) * 0.18f;
            m.x += (m.vx + sway) * deltaSec;
            m.y += m.vy * deltaSec;
            m.z += (m.vz - sway * 0.7f) * deltaSec;
        }
    }

    /**
     * 在 {@code WHITE_TEX} 自发光批处理内渲染剑痕光层 + 点缀（沿斩击方向的高光剑意划丝与飘升灵辉星屑）：
     * 普通剑气呈银灰色，激活五灵属性时呈对应五行灵光。
     */
    public static void renderScars(
            MatrixStack.Entry entry,
            VertexConsumer vc,
            Vec3d camPos
    ) {
        for (ClientScar scar : ACTIVE_SCARS) {
            double dx = scar.pos.getX() + 0.5 - camPos.x;
            double dy = scar.pos.getY() + 0.5 - camPos.y;
            double dz = scar.pos.getZ() + 0.5 - camPos.z;
            if (dx * dx + dy * dy + dz * dz > 185.0 * 185.0) {
                continue;
            }

            float t = MathHelper.clamp(scar.ageSec / SCAR_MAX_AGE_SEC, 0.0f, 1.0f);
            float fade = t > 0.58f ? MathHelper.clamp((1.0f - t) / 0.42f, 0.0f, 1.0f) : 1.0f;
            float shimmer = 0.88f + 0.12f * MathHelper.sin(scar.ageSec * 3.8f + scar.seed * MathHelper.TAU);
            float alphaFactor = scar.intensity * fade * shimmer;

            int alpha = MathHelper.clamp(Math.round(145.0f * alphaFactor), 0, 255);
            if (alpha <= 4) {
                continue;
            }

            // 初切前 0.55 秒带轻微白光初炽，随后稳定呈灰色（普通）或五灵属性对应色光层
            float flash = scar.ageSec < 0.55f ? (1.0f - scar.ageSec / 0.55f) * 0.42f : 0.0f;
            int r = MathHelper.clamp(Math.round(MathHelper.lerp(flash, scar.r * 255.0f, 245.0f)), 0, 255);
            int g = MathHelper.clamp(Math.round(MathHelper.lerp(flash, scar.g * 255.0f, 248.0f)), 0, 255);
            int b = MathHelper.clamp(Math.round(MathHelper.lerp(flash, scar.b * 255.0f, 252.0f)), 0, 255);

            // 点缀 1：核心区约半数方块表面叠加沿斩击方向的锋锐细剑意划痕（不呈方框）
            boolean drawStreak = scar.intensity >= 0.7f && scar.seed < 0.48f && t < 0.72f;
            int streakAlpha = 0;
            int sr = 255, sg = 255, sb = 255;
            if (drawStreak) {
                float streakFade = t > 0.40f ? MathHelper.clamp((0.72f - t) / 0.32f, 0.0f, 1.0f) : 1.0f;
                streakAlpha = MathHelper.clamp(Math.round(230.0f * streakFade * scar.intensity), 0, 255);
                sr = MathHelper.clamp(Math.round(MathHelper.lerp(0.62f, scar.r * 255.0f, 255.0f)), 0, 255);
                sg = MathHelper.clamp(Math.round(MathHelper.lerp(0.62f, scar.g * 255.0f, 255.0f)), 0, 255);
                sb = MathHelper.clamp(Math.round(MathHelper.lerp(0.62f, scar.b * 255.0f, 255.0f)), 0, 255);
            }

            for (Direction dir : Direction.values()) {
                if ((scar.faceMask & (1 << dir.ordinal())) != 0) {
                    emitGlowScarFace(entry, vc, scar.pos, scar.box, dir, camPos, 0.008f, r, g, b, alpha);
                    if (drawStreak && streakAlpha > 6) {
                        emitSlashStreak(entry, vc, scar, dir, camPos, sr, sg, sb, streakAlpha);
                    }
                }
            }
        }

        // 点缀 2：从剑痕表面飘升闪烁的菱形灵辉星屑
        for (ClientMote m : ACTIVE_MOTES) {
            double rx = m.x - camPos.x;
            double ry = m.y - camPos.y;
            double rz = m.z - camPos.z;
            double distSq = rx * rx + ry * ry + rz * rz;
            if (distSq > 160.0 * 160.0 || distSq < 0.04) {
                continue;
            }
            float mt = MathHelper.clamp(m.ageSec / m.maxAgeSec, 0.0f, 1.0f);
            float env = MathHelper.sin(mt * MathHelper.PI);
            float twinkle = 0.65f + 0.35f * MathHelper.sin(m.ageSec * 11.0f + m.phase);
            int ma = MathHelper.clamp(Math.round(220.0f * env * twinkle), 0, 255);
            if (ma <= 4) {
                continue;
            }

            Vec3d toCam = new Vec3d(-rx, -ry, -rz).normalize();
            Vec3d right = toCam.crossProduct(new Vec3d(0.0, 1.0, 0.0));
            if (right.lengthSquared() < 1.0e-4) {
                right = new Vec3d(1.0, 0.0, 0.0);
            } else {
                right = right.normalize();
            }
            Vec3d up = right.crossProduct(toCam).normalize();
            float s = m.size * (0.6f + 0.4f * env);

            float mx = (float) rx, my = (float) ry, mz = (float) rz;
            float rxS = (float) (right.x * s), ryS = (float) (right.y * s), rzS = (float) (right.z * s);
            float uxS = (float) (up.x * s * 1.45f), uyS = (float) (up.y * s * 1.45f), uzS = (float) (up.z * s * 1.45f);

            int mr = MathHelper.clamp(Math.round(MathHelper.lerp(0.55f, m.r * 255.0f, 255.0f)), 0, 255);
            int mg = MathHelper.clamp(Math.round(MathHelper.lerp(0.55f, m.g * 255.0f, 255.0f)), 0, 255);
            int mb = MathHelper.clamp(Math.round(MathHelper.lerp(0.55f, m.b * 255.0f, 255.0f)), 0, 255);

            vc.vertex(entry, mx - rxS, my - ryS, mz - rzS).color(mr, mg, mb, ma).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
            vc.vertex(entry, mx - uxS, my - uyS, mz - uzS).color(mr, mg, mb, ma).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
            vc.vertex(entry, mx + rxS, my + ryS, mz + rzS).color(mr, mg, mb, ma).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
            vc.vertex(entry, mx + uxS, my + uyS, mz + uzS).color(mr, mg, mb, ma).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);

            vc.vertex(entry, mx + uxS, my + uyS, mz + uzS).color(mr, mg, mb, ma).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, -1f, 0f);
            vc.vertex(entry, mx + rxS, my + ryS, mz + rzS).color(mr, mg, mb, ma).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, -1f, 0f);
            vc.vertex(entry, mx - uxS, my - uyS, mz - uzS).color(mr, mg, mb, ma).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, -1f, 0f);
            vc.vertex(entry, mx - rxS, my - ryS, mz - rzS).color(mr, mg, mb, ma).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, -1f, 0f);
        }
    }

    /**
     * 在方块暴露面上按斩击方向绘制尖锐梭形剑意划丝点缀，打破方块网格感。
     */
    private static void emitSlashStreak(
            MatrixStack.Entry entry,
            VertexConsumer vc,
            ClientScar scar,
            Direction face,
            Vec3d camPos,
            int r,
            int g,
            int b,
            int a
    ) {
        Box b0 = scar.box != null ? scar.box : FULL_UNIT_BOX;
        double cx = scar.pos.getX() + (b0.minX + b0.maxX) * 0.5 - camPos.x;
        double cy = scar.pos.getY() + (b0.minY + b0.maxY) * 0.5 - camPos.y;
        double cz = scar.pos.getZ() + (b0.minZ + b0.maxZ) * 0.5 - camPos.z;
        float eps = 0.014f;
        switch (face) {
            case DOWN -> cy = scar.pos.getY() + b0.minY - camPos.y - eps;
            case UP -> cy = scar.pos.getY() + b0.maxY - camPos.y + eps;
            case NORTH -> cz = scar.pos.getZ() + b0.minZ - camPos.z - eps;
            case SOUTH -> cz = scar.pos.getZ() + b0.maxZ - camPos.z + eps;
            case WEST -> cx = scar.pos.getX() + b0.minX - camPos.x - eps;
            case EAST -> cx = scar.pos.getX() + b0.maxX - camPos.x + eps;
        }

        Vec3d normal = new Vec3d(face.getOffsetX(), face.getOffsetY(), face.getOffsetZ());
        Vec3d raw = new Vec3d(scar.dirX, scar.dirY, scar.dirZ);
        Vec3d proj = raw.subtract(normal.multiply(raw.dotProduct(normal)));
        if (proj.lengthSquared() < 0.02) {
            proj = Math.abs(normal.y) > 0.5 ? new Vec3d(1.0, 0.0, 0.4) : new Vec3d(0.4, 1.0, 0.0);
            proj = proj.subtract(normal.multiply(proj.dotProduct(normal)));
        }
        Vec3d tangent = proj.normalize();
        Vec3d perp = tangent.crossProduct(normal).normalize();

        // 确定性微偏移与偏转角
        double jitter = (scar.seed - 0.24) * 0.42;
        tangent = tangent.add(perp.multiply(jitter * 0.45)).normalize();
        perp = tangent.crossProduct(normal).normalize();
        cx += perp.x * jitter * 0.5;
        cy += perp.y * jitter * 0.5;
        cz += perp.z * jitter * 0.5;

        double halfLen = 0.36 + scar.seed * 0.32;
        double halfWid = 0.028;

        Vec3d p0 = new Vec3d(cx - tangent.x * halfLen, cy - tangent.y * halfLen, cz - tangent.z * halfLen);
        Vec3d p1 = new Vec3d(cx + perp.x * halfWid, cy + perp.y * halfWid, cz + perp.z * halfWid);
        Vec3d p2 = new Vec3d(cx + tangent.x * halfLen, cy + tangent.y * halfLen, cz + tangent.z * halfLen);
        Vec3d p3 = new Vec3d(cx - perp.x * halfWid, cy - perp.y * halfWid, cz - perp.z * halfWid);

        int tailA = Math.max(0, a / 4);
        vc.vertex(entry, (float) p0.x, (float) p0.y, (float) p0.z).color(r, g, b, tailA).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, (float) normal.x, (float) normal.y, (float) normal.z);
        vc.vertex(entry, (float) p1.x, (float) p1.y, (float) p1.z).color(r, g, b, a).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, (float) normal.x, (float) normal.y, (float) normal.z);
        vc.vertex(entry, (float) p2.x, (float) p2.y, (float) p2.z).color(r, g, b, tailA).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, (float) normal.x, (float) normal.y, (float) normal.z);
        vc.vertex(entry, (float) p3.x, (float) p3.y, (float) p3.z).color(r, g, b, a).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, (float) normal.x, (float) normal.y, (float) normal.z);

        vc.vertex(entry, (float) p3.x, (float) p3.y, (float) p3.z).color(r, g, b, a).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, (float) -normal.x, (float) -normal.y, (float) -normal.z);
        vc.vertex(entry, (float) p2.x, (float) p2.y, (float) p2.z).color(r, g, b, tailA).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, (float) -normal.x, (float) -normal.y, (float) -normal.z);
        vc.vertex(entry, (float) p1.x, (float) p1.y, (float) p1.z).color(r, g, b, a).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, (float) -normal.x, (float) -normal.y, (float) -normal.z);
        vc.vertex(entry, (float) p0.x, (float) p0.y, (float) p0.z).color(r, g, b, tailA).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, (float) -normal.x, (float) -normal.y, (float) -normal.z);
    }

    /**
     * 渲染纯客户端飞溅方块残骸（直接复用原版方块渲染器，带真实光照与缩没退场）。
     */
    public static void renderDebris(
            MinecraftClient client,
            MatrixStack matrices,
            VertexConsumerProvider consumers,
            Vec3d camPos
    ) {
        if (ACTIVE_DEBRIS.isEmpty() || client.world == null) {
            return;
        }
        BlockRenderManager blockRenderer = client.getBlockRenderManager();
        BlockPos.Mutable lightPos = new BlockPos.Mutable();

        for (ClientDebris d : ACTIVE_DEBRIS) {
            double rx = d.x - camPos.x;
            double ry = d.y - camPos.y;
            double rz = d.z - camPos.z;
            if (rx * rx + ry * ry + rz * rz > 170.0 * 170.0) {
                continue;
            }

            float lifeLeft = d.maxAgeSec - d.ageSec;
            float shrink = lifeLeft < 0.45f ? MathHelper.clamp(lifeLeft / 0.45f, 0.0f, 1.0f) : 1.0f;
            float s = d.baseScale * shrink;
            if (s <= 0.04f) {
                continue;
            }

            lightPos.set(MathHelper.floor(d.x), MathHelper.floor(d.y), MathHelper.floor(d.z));
            int light = worldLightOrFull(client.world, lightPos);

            matrices.push();
            matrices.translate(rx, ry, rz);
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(d.rotY));
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(d.rotX));
            matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(d.rotZ));
            matrices.scale(s, s, s);
            matrices.translate(-0.5f, -0.5f, -0.5f);
            blockRenderer.renderBlockAsEntity(d.state, matrices, consumers, light, OverlayTexture.DEFAULT_UV);
            matrices.pop();
        }
    }

    private static int worldLightOrFull(World world, BlockPos pos) {
        if (!world.isChunkLoaded(pos.getX() >> 4, pos.getZ() >> 4)) {
            return FULLBRIGHT;
        }
        return WorldRenderer.getLightmapCoordinates(world, pos);
    }

    private static void emitGlowScarFace(
            MatrixStack.Entry entry,
            VertexConsumer vc,
            BlockPos pos,
            Box box,
            Direction dir,
            Vec3d camPos,
            float eps,
            int r,
            int g,
            int b,
            int a
    ) {
        Box b0 = box != null ? box : FULL_UNIT_BOX;
        float x0 = (float) (pos.getX() + b0.minX - camPos.x);
        float x1 = (float) (pos.getX() + b0.maxX - camPos.x);
        float y0 = (float) (pos.getY() + b0.minY - camPos.y);
        float y1 = (float) (pos.getY() + b0.maxY - camPos.y);
        float z0 = (float) (pos.getZ() + b0.minZ - camPos.z);
        float z1 = (float) (pos.getZ() + b0.maxZ - camPos.z);

        Vec3d v0, v1, v2, v3;
        switch (dir) {
            case DOWN -> {
                float y = y0 - eps;
                v0 = new Vec3d(x0, y, z0);
                v1 = new Vec3d(x1, y, z0);
                v2 = new Vec3d(x1, y, z1);
                v3 = new Vec3d(x0, y, z1);
            }
            case UP -> {
                float y = y1 + eps;
                v0 = new Vec3d(x0, y, z0);
                v1 = new Vec3d(x0, y, z1);
                v2 = new Vec3d(x1, y, z1);
                v3 = new Vec3d(x1, y, z0);
            }
            case NORTH -> {
                float z = z0 - eps;
                v0 = new Vec3d(x0, y0, z);
                v1 = new Vec3d(x0, y1, z);
                v2 = new Vec3d(x1, y1, z);
                v3 = new Vec3d(x1, y0, z);
            }
            case SOUTH -> {
                float z = z1 + eps;
                v0 = new Vec3d(x0, y0, z);
                v1 = new Vec3d(x1, y0, z);
                v2 = new Vec3d(x1, y1, z);
                v3 = new Vec3d(x0, y1, z);
            }
            case WEST -> {
                float x = x0 - eps;
                v0 = new Vec3d(x, y0, z0);
                v1 = new Vec3d(x, y0, z1);
                v2 = new Vec3d(x, y1, z1);
                v3 = new Vec3d(x, y1, z0);
            }
            case EAST -> {
                float x = x1 + eps;
                v0 = new Vec3d(x, y0, z0);
                v1 = new Vec3d(x, y1, z0);
                v2 = new Vec3d(x, y1, z1);
                v3 = new Vec3d(x, y0, z1);
            }
            default -> {
                return;
            }
        }

        float nx = dir.getOffsetX();
        float ny = dir.getOffsetY();
        float nz = dir.getOffsetZ();

        vc.vertex(entry, (float) v0.x, (float) v0.y, (float) v0.z).color(r, g, b, a).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, nx, ny, nz);
        vc.vertex(entry, (float) v1.x, (float) v1.y, (float) v1.z).color(r, g, b, a).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, nx, ny, nz);
        vc.vertex(entry, (float) v2.x, (float) v2.y, (float) v2.z).color(r, g, b, a).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, nx, ny, nz);
        vc.vertex(entry, (float) v3.x, (float) v3.y, (float) v3.z).color(r, g, b, a).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, nx, ny, nz);

        vc.vertex(entry, (float) v3.x, (float) v3.y, (float) v3.z).color(r, g, b, a).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, -nx, -ny, -nz);
        vc.vertex(entry, (float) v2.x, (float) v2.y, (float) v2.z).color(r, g, b, a).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, -nx, -ny, -nz);
        vc.vertex(entry, (float) v1.x, (float) v1.y, (float) v1.z).color(r, g, b, a).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, -nx, -ny, -nz);
        vc.vertex(entry, (float) v0.x, (float) v0.y, (float) v0.z).color(r, g, b, a).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, -nx, -ny, -nz);
    }

    public static class WaveTracker {
        final Vec3d startPos;
        final Vec3d aimDir;
        final Vec3d axisA;
        final Vec3d axisB;
        final boolean vertical;
        final float halfSpan;
        final float maxRange;
        final float scarR;
        final float scarG;
        final float scarB;
        final List<PendingDebris> pendingDebris = new ArrayList<>();
        final Set<Long> scarredBlocks = new HashSet<>(2048);
        int debrisCursor = 0;
        float scarScanDist = 1.5f;
        int scarCount = 0;
        int smokeCount = 0;

        WaveTracker(
                Vec3d startPos,
                Vec3d aimDir,
                Vec3d axisA,
                Vec3d axisB,
                boolean vertical,
                float halfSpan,
                float maxRange,
                float r,
                float g,
                float b
        ) {
            this.startPos = startPos;
            this.aimDir = aimDir;
            this.axisA = axisA;
            this.axisB = axisB;
            this.vertical = vertical;
            this.halfSpan = halfSpan;
            this.maxRange = maxRange;
            // 无激活五灵属性时使用灰色光层，激活五灵属性时保留对应五行色
            boolean hasElement = !(Math.abs(r - 0.68f) < 0.01f && Math.abs(g - 0.93f) < 0.01f && Math.abs(b - 1.00f) < 0.01f);
            this.scarR = hasElement ? r : 0.62f;
            this.scarG = hasElement ? g : 0.64f;
            this.scarB = hasElement ? b : 0.68f;
        }
    }

    private record PendingDebris(
            float triggerDist,
            Vec3d pos,
            Vec3d vel,
            BlockState state,
            boolean lightFoliage,
            float baseScale,
            float maxAgeSec,
            float rotX,
            float rotY,
            float spinX,
            float spinY,
            float spinZ
    ) {
    }

    private static class ClientDebris {
        double x, y, z;
        double vx, vy, vz;
        final BlockState state;
        final boolean lightFoliage;
        final float baseScale;
        final float maxAgeSec;
        float ageSec = 0.0f;
        float rotX, rotY, rotZ = 0.0f;
        float spinX, spinY, spinZ;
        boolean bounced = false;

        ClientDebris(PendingDebris p) {
            this.x = p.pos.x;
            this.y = p.pos.y;
            this.z = p.pos.z;
            this.vx = p.vel.x;
            this.vy = p.vel.y;
            this.vz = p.vel.z;
            this.state = p.state;
            this.lightFoliage = p.lightFoliage;
            this.baseScale = p.baseScale;
            this.maxAgeSec = p.maxAgeSec;
            this.rotX = p.rotX;
            this.rotY = p.rotY;
            this.spinX = p.spinX;
            this.spinY = p.spinY;
            this.spinZ = p.spinZ;
        }
    }

    private static class ClientScar {
        final BlockPos pos;
        final Box box;
        final int faceMask;
        final float intensity;
        final float r;
        final float g;
        final float b;
        final float dirX;
        final float dirY;
        final float dirZ;
        final float seed;
        float ageSec = 0.0f;

        ClientScar(
                BlockPos pos,
                Box box,
                int faceMask,
                float intensity,
                float r,
                float g,
                float b,
                float dirX,
                float dirY,
                float dirZ,
                float seed
        ) {
            this.pos = pos;
            this.box = box;
            this.faceMask = faceMask;
            this.intensity = intensity;
            this.r = r;
            this.g = g;
            this.b = b;
            this.dirX = dirX;
            this.dirY = dirY;
            this.dirZ = dirZ;
            this.seed = seed;
        }
    }

    private static class ClientMote {
        double x, y, z;
        final double vx, vy, vz;
        final float size;
        final float maxAgeSec;
        final float phase;
        final float r, g, b;
        float ageSec = 0.0f;

        ClientMote(
                double x, double y, double z,
                double vx, double vy, double vz,
                float size, float maxAgeSec, float phase,
                float r, float g, float b
        ) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.vx = vx;
            this.vy = vy;
            this.vz = vz;
            this.size = size;
            this.maxAgeSec = maxAgeSec;
            this.phase = phase;
            this.r = r;
            this.g = g;
            this.b = b;
        }
    }
}

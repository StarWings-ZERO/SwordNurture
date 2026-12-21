package com.starwings.swordnurture.combat;

import com.starwings.swordnurture.network.GuardianVfxPayload;
import com.starwings.swordnurture.network.SwordShockwavePayload;
import com.starwings.swordnurture.network.SyncMyriadBladesPayload;
import com.starwings.swordnurture.network.SyncMyriadSwordsPayload;
import com.starwings.swordnurture.registry.ModSounds;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.block.BlockState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.passive.TameableEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 服务端权威 64 剑物理模拟器：
 * <ul>
 *     <li><b>空间哈希网格（Spatial Hash）</b>：零 GC 预分配桶，O(N) 加速 64 把剑的真实三维 Boids 邻域查询（分离 / 对齐 / 凝聚）。</li>
 *     <li><b>鸟群式俯冲穿刺状态机</b>：每把剑独立在「俯冲截击（含目标速度提前量）→ 掠过拉起 → 编队回旋」间循环，由真实剑身线段碰撞生物结算伤害。</li>
 *     <li><b>体素避障与方块碰撞反弹</b>：前向探测实心方块沿法线平滑绕障，高速撞墙触发弹性反弹与火星反馈，彻底杜绝穿地穿墙。</li>
 * </ul>
 */
public final class MyriadBladeSimulator {
    public static final int COUNT = MyriadSwordsManager.BLADE_COUNT; // 64
    private static final double CELL_SIZE = 2.6;
    private static final int HASH_BUCKETS = 128;

    // 细长剑河 Boids 参数：紧凑间距 + 强同向对齐，形成细长凌冽的流线剑龙
    private static final double SEP_RADIUS = 0.92;
    private static final double ALIGN_RADIUS = 4.2;
    private static final double COH_RADIUS = 5.5;
    private static final int LEADER_PATH_LEN = 34;

    private final ServerBlade[] blades = new ServerBlade[COUNT];
    private final int[] bucketHead = new int[HASH_BUCKETS];
    private final int[] nextInBucket = new int[COUNT];
    private final Map<UUID, Long> targetLastHitTick = new HashMap<>();

    // 剑河领头轨迹缓冲（驱动 64 剑形成细长、蜿蜒、灵动的 3D 流线剑龙）
    private Vec3d leaderPos = null;
    private Vec3d leaderVel = Vec3d.ZERO;
    private final Vec3d[] leaderPathPos = new Vec3d[LEADER_PATH_LEN];
    private final Vec3d[] leaderPathVel = new Vec3d[LEADER_PATH_LEN];
    private int leaderPathCount = 0;

    private long lastClinkTick = 0L;
    private long lastSlashSoundTick = 0L;
    private long lastWhooshSoundTick = 0L;
    private long lastVfxTick = 0L;
    private boolean hostileOnly = true;

    public void setHostileOnly(boolean hostileOnly) {
        this.hostileOnly = hostileOnly;
    }
    private Vec3d sweepImpulse = Vec3d.ZERO;
    private double sweepStrength = 0.0;

    // 鼠标手势触发特殊剑诀状态机（1 = 剑雨落穹，2 = 剑龙横扫）
    private static final int SPECIAL_NONE = 0;
    private static final int SPECIAL_SKY_RAIN = 1;
    private static final int SPECIAL_DRAGON_SWEEP = 2;

    private int activeSpecial = SPECIAL_NONE;
    private int specialTicks = 0;
    private Vec3d specialAnchor = Vec3d.ZERO;
    private Vec3d specialForward = new Vec3d(0.0, 0.0, 1.0);
    private Vec3d specialRight = new Vec3d(1.0, 0.0, 0.0);
    private float specialSweepDir = 1.0f;
    private boolean skyRainImpactDone = false;
    private long skyRainCooldownUntil = 0L;
    private long dragonSweepCooldownUntil = 0L;

    // 手势滑动窗口追踪
    private int recentLookUpTicks = 0;
    private float recentPitchDownAccum = 0.0f;
    private float recentYawSweepAccum = 0.0f;
    private int specialSpiritCostDue = 0;

    public int pollSpecialSpiritCost() {
        int c = specialSpiritCostDue;
        specialSpiritCostDue = 0;
        return c;
    }

    public void resetSpecialState() {
        activeSpecial = SPECIAL_NONE;
        specialTicks = 0;
        recentLookUpTicks = 0;
        recentPitchDownAccum = 0.0f;
        recentYawSweepAccum = 0.0f;
    }

    public MyriadBladeSimulator() {
        for (int i = 0; i < COUNT; i++) {
            blades[i] = new ServerBlade(i);
        }
    }

    public void initArraySlots(ServerWorld world, Vec3d center, boolean freshReveal) {
        // 0 号主剑：坐镇剑阵正中央作为「阵眼」，率先显化、端正垂直插地
        double eyeGroundY = sampleGroundY(world, center.x, center.y, center.z);
        ServerBlade mainEye = blades[0];
        mainEye.homePos = new Vec3d(center.x, eyeGroundY, center.z);
        mainEye.revealDelayTicks = 0;
        mainEye.swoopOutTicks = 0;
        if (freshReveal) {
            mainEye.visible = false;
            mainEye.airborne = false;
            mainEye.pos = mainEye.homePos.add(0.0, 1.65, 0.0);
            mainEye.prevPos = mainEye.pos;
            mainEye.vel = Vec3d.ZERO;
            mainEye.dir = new Vec3d(0.0, -1.0, 0.0);
        }

        // 1..63 号虚影分剑：分布于四圈共 63 把（9 + 14 + 18 + 22 = 63）
        int[] ringCounts = {9, 14, 18, 22};
        double[] ringRadii = {2.4, 4.7, 7.1, 9.5};
        int idx = 1;
        for (int ring = 0; ring < ringCounts.length; ring++) {
            int cnt = ringCounts[ring];
            double baseR = ringRadii[ring];
            for (int k = 0; k < cnt && idx < COUNT; k++, idx++) {
                double jitterA = MathHelper.sin(idx * 3.7f) * 0.11;
                double jitterR = MathHelper.cos(idx * 2.3f) * 0.38;
                double ang = (k / (double) cnt) * MathHelper.TAU + ring * 0.30 + jitterA;
                double r = baseR + jitterR;
                double gx = center.x + Math.cos(ang) * r;
                double gz = center.z + Math.sin(ang) * r;
                double gy = sampleGroundY(world, gx, center.y, gz);

                ServerBlade b = blades[idx];
                b.homePos = new Vec3d(gx, gy, gz);
                b.revealDelayTicks = freshReveal ? (2 + ring * 5 + Math.round((k / (float) cnt) * 6.0f)) : 0;
                b.swoopOutTicks = 0;
                if (freshReveal) {
                    b.visible = false;
                    b.airborne = false;
                    b.pos = b.homePos.add(0.0, 1.45, 0.0);
                    b.prevPos = b.pos;
                    b.vel = Vec3d.ZERO;
                    b.dir = new Vec3d(0.0, -1.0, 0.0);
                }
            }
        }
    }

    public void onEnterSwarm(Vec3d fallbackOrigin) {
        leaderPos = null;
        leaderVel = Vec3d.ZERO;
        leaderPathCount = 0;
        for (int i = 0; i < COUNT; i++) {
            ServerBlade b = blades[i];
            b.visible = true;
            b.airborne = true;
            if (b.pos.lengthSquared() < 1.0e-4) {
                b.pos = fallbackOrigin.add(MathHelper.cos(i) * 3.0, 1.5, MathHelper.sin(i) * 3.0);
                b.prevPos = b.pos;
            }
            // 起剑瞬间给予向上与向外散开的初速度，舒展如惊鸟齐飞
            b.vel = b.vel.add(MathHelper.cos(b.phase) * 0.35, 0.48 + (i % 5) * 0.06, MathHelper.sin(b.phase) * 0.35);
            b.swoopOutTicks = (i % 12);
        }
    }

    /**
     * 每服务端 tick 推进 64 把真实物理飞剑（仅 ARRAY 与 SWARM 模式运行完整剑体物理，GIANT 模式由巨剑蓝图接管）。
     */
    public void tick(
            ServerWorld world,
            ServerPlayerEntity owner,
            int mode,
            int modeElapsedTicks,
            Vec3d arrayCenter,
            List<LivingEntity> arrayTargets,
            LivingEntity lockedTarget,
            float controlDist,
            float yawDelta,
            float pitchDelta,
            ItemStack swordStack,
            int realm,
            float r, float g, float b
    ) {
        if (mode == SyncMyriadSwordsPayload.MODE_GIANT_SWORD) {
            return;
        }

        Vec3d eyePos = owner.getEyePos();
        Vec3d look = owner.getRotationVec(1.0f).normalize();
        Vec3d right = look.crossProduct(new Vec3d(0.0, 1.0, 0.0));
        if (right.lengthSquared() < 1.0e-4) {
            float rad = owner.getYaw() * MathHelper.RADIANS_PER_DEGREE;
            right = new Vec3d(-MathHelper.cos(rad), 0.0, -MathHelper.sin(rad));
        } else {
            right = right.normalize();
        }
        Vec3d up = right.crossProduct(look).normalize();

        // 指挥棒式顺滑甩动惯性（带缓慢衰减，甩动时暂缓目标拉力，使剑河划出自然大弧线再侧翼回杀，消除僵硬橡皮筋感）
        Vec3d rawFlick = right.multiply(yawDelta * 0.085).add(up.multiply(-pitchDelta * 0.085));
        double rawMag = rawFlick.length();
        if (rawMag > 1.8) {
            rawFlick = rawFlick.multiply(1.8 / rawMag);
            rawMag = 1.8;
        }
        if (rawMag > 0.08) {
            sweepImpulse = sweepImpulse.multiply(0.72).add(rawFlick.multiply(0.55));
        } else {
            sweepImpulse = sweepImpulse.multiply(0.84);
            if (sweepImpulse.lengthSquared() < 1.0e-4) {
                sweepImpulse = Vec3d.ZERO;
            }
        }
        sweepStrength = MathHelper.clamp(sweepImpulse.length() / 1.15, 0.0, 1.0);

        if (mode == SyncMyriadSwordsPayload.MODE_ARRAY) {
            resetSpecialState();
            tickArrayBlades(world, owner, modeElapsedTicks, arrayCenter, arrayTargets, swordStack, realm, r, g, b);
            return;
        }

        if (mode == SyncMyriadSwordsPayload.MODE_ORBIT) {
            resetSpecialState();
            tickOrbitBlades(world, owner, modeElapsedTicks, swordStack, realm, r, g, b);
            return;
        }

        if (mode == SyncMyriadSwordsPayload.MODE_SWARM) {
            detectAndAdvanceSpecialGesture(world, owner, eyePos, look, right, lockedTarget, controlDist, yawDelta, pitchDelta, swordStack, realm, r, g, b);
            if (activeSpecial != SPECIAL_NONE) {
                return;
            }
            tickSwarmBlades(world, owner, modeElapsedTicks, eyePos, look, right, up, lockedTarget, controlDist, swordStack, realm, r, g, b);
        }
    }

    /**
     * 环身护主模式（MODE_ORBIT）：
     * <ul>
     *     <li>前 24 把化作玩家身后的双层扇形「剑屏光翼」（内羽 10 把 + 外羽 14 把），随身姿轻盈呼吸、绝不遮挡第一人称视野；</li>
     *     <li>后 40 把分为三道不同倾角的 3D 椭圆「星轨剑流」交错环绕周身，流线掠空；</li>
     *     <li>敌对生物踏入 7.5 格内时，优先从星轨剑流抽调飞剑（每敌最多 4 把）疾刺护主，击退/击杀后无缝归流。</li>
     * </ul>
     */
    private void tickOrbitBlades(
            ServerWorld world,
            ServerPlayerEntity owner,
            int modeElapsedTicks,
            ItemStack swordStack,
            int realm,
            float r, float g, float b
    ) {
        long now = world.getTime();
        Vec3d center = owner.getPos();
        float yawRad = owner.getYaw() * MathHelper.RADIANS_PER_DEGREE;
        Vec3d fwdH = new Vec3d(-MathHelper.sin(yawRad), 0.0, MathHelper.cos(yawRad));
        Vec3d rightH = new Vec3d(-MathHelper.cos(yawRad), 0.0, -MathHelper.sin(yawRad));
        Vec3d upVec = new Vec3d(0.0, 1.0, 0.0);

        Box guardBox = owner.getBoundingBox().expand(7.5, 3.5, 7.5);
        List<LivingEntity> threats = world.getEntitiesByClass(LivingEntity.class, guardBox, e -> isValidHostile(e, owner));
        threats.sort((a, c) -> Double.compare(a.squaredDistanceTo(owner), c.squaredDistanceTo(owner)));

        float dmgPerHit = (float) (2.3 + realm * 0.75);
        BlockPos.Mutable blockMut = new BlockPos.Mutable();

        // 环身护主期间轻微流风剑声（每 24 ticks 柔和掠过，营造周身剑流环绕临场感）
        if (now - lastWhooshSoundTick >= 24L) {
            lastWhooshSoundTick = now;
            world.playSound(null, owner.getX(), owner.getEyeY(), owner.getZ(),
                    ModSounds.MYRIAD_WHOOSH_LIGHT, SoundCategory.PLAYERS, 0.22f,
                    1.15f + world.getRandom().nextFloat() * 0.18f);
        }

        FiveElementsManager.setExternalStrikeContext(swordStack);
        try {
            for (int i = 0; i < COUNT; i++) {
                ServerBlade blade = blades[i];
                blade.visible = true;
                blade.airborne = true;
                blade.prevPos = blade.pos;

                // 优先抽调星轨剑流（24..63）迎击近身敌怪，每只敌怪最多 4 把，保留身后剑屏光翼气势
                LivingEntity threat = null;
                if (i >= 24 && !threats.isEmpty()) {
                    int assignedThreat = (i - 24) / 4;
                    if (assignedThreat < threats.size() && assignedThreat < 8) {
                        threat = threats.get(assignedThreat);
                    }
                }

                if (threat != null && threat.isAlive()) {
                    Vec3d tc = threat.getBoundingBox().getCenter();
                    if (blade.pierceCarryTicks > 0) {
                        blade.pierceCarryTicks--;
                        blade.vel = blade.vel.add(blade.dir.multiply(0.14)).multiply(0.95);
                    } else if (blade.swoopOutTicks > 0) {
                        blade.swoopOutTicks--;
                        Vec3d backToOwner = center.add(0.0, 1.5, 0.0).subtract(blade.pos);
                        if (backToOwner.lengthSquared() > 1.0e-4) {
                            blade.vel = blade.vel.lerp(backToOwner.normalize().multiply(1.20), 0.28);
                        }
                    } else {
                        Vec3d toThreat = tc.subtract(blade.pos);
                        if (toThreat.lengthSquared() > 1.0e-4) {
                            blade.vel = blade.vel.lerp(toThreat.normalize().multiply(1.80), 0.36);
                        }
                    }
                    stepBladeWithBlockInteraction(world, blade, blockMut, now, false);
                    if (blade.swoopOutTicks == 0 && blade.pierceCarryTicks == 0 && checkBladeHitEntity(blade.prevPos, blade.pos, threat)) {
                        applyBladeDamage(world, owner, threat, blade, dmgPerHit, now, r, g, b);
                        blade.pierceCarryTicks = 2;
                        blade.swoopOutTicks = 10 + (i % 5);
                    }
                } else {
                    Vec3d slot;
                    Vec3d desiredDir;

                    if (i < 24) {
                        // 1. 背后双层仙侠「剑屏光翼」（内羽 10 把 + 外羽 14 把，扇形弧面舒展于双肩后方）
                        boolean innerFan = i < 10;
                        int fanCount = innerFan ? 10 : 14;
                        int k = innerFan ? i : (i - 10);
                        float u = fanCount > 1 ? (k / (float) (fanCount - 1)) * 2.0f - 1.0f : 0.0f; // -1..+1
                        // 中间微微留出脊梁空隙，左右对称如剑翼展开
                        float fanAngle = u * (innerFan ? 1.15f : 1.32f) + Math.signum(u) * 0.08f;
                        double breathe = MathHelper.sin(modeElapsedTicks * 0.09f + k * 0.65f) * 0.12;
                        double rad = (innerFan ? 1.48 : 2.25) + breathe;
                        double backDist = (innerFan ? 1.18 : 1.68) + Math.abs(u) * 0.25;
                        double baseY = innerFan ? 1.35 : 1.48;

                        slot = center
                                .add(fwdH.multiply(-backDist))
                                .add(rightH.multiply(MathHelper.sin(fanAngle) * rad))
                                .add(0.0, baseY + MathHelper.cos(fanAngle) * rad * 0.78, 0.0);

                        desiredDir = rightH.multiply(MathHelper.sin(fanAngle))
                                .add(upVec.multiply(MathHelper.cos(fanAngle) * 0.92))
                                .add(fwdH.multiply(0.24))
                                .normalize();
                    } else {
                        // 2. 三道交错斜倾「星轨剑流」（40 把分成 13 / 13 / 14 三股彗星式流线，沿 3 个倾斜椭圆星轨环身疾掠）
                        int sub = i - 24;
                        int ribbon;
                        int idxInRibbon;
                        if (sub < 13) {
                            ribbon = 0;
                            idxInRibbon = sub;
                        } else if (sub < 26) {
                            ribbon = 1;
                            idxInRibbon = sub - 13;
                        } else {
                            ribbon = 2;
                            idxInRibbon = sub - 26;
                        }

                        float planeYaw = yawRad + ribbon * (MathHelper.TAU / 3.0f) + modeElapsedTicks * (ribbon == 1 ? -0.010f : 0.012f);
                        float tilt = switch (ribbon) {
                            case 0 -> 0.64f;   // +37°
                            case 1 -> -0.74f;  // -42°
                            default -> 0.92f;  // +53° 高倾角过顶星轨
                        };
                        float speed = switch (ribbon) {
                            case 0 -> 0.115f;
                            case 1 -> -0.102f;
                            default -> 0.094f;
                        };
                        double rx = switch (ribbon) {
                            case 0 -> 2.85;
                            case 1 -> 3.45;
                            default -> 3.95;
                        };
                        double rz = switch (ribbon) {
                            case 0 -> 2.15;
                            case 1 -> 2.45;
                            default -> 2.75;
                        };

                        // 彗星流线排布：同股飞剑头尾相衔，呈三道游龙般交错飞旋，而非呆板等距圆点
                        float headAng = modeElapsedTicks * speed + ribbon * 2.1f;
                        float ang = headAng - Math.signum(speed) * idxInRibbon * 0.24f;
                        float ca = MathHelper.cos(ang);
                        float sa = MathHelper.sin(ang);

                        // 构建该星轨的局部三维正交基 (uAxis, vAxis)
                        Vec3d uAxis = new Vec3d(MathHelper.cos(planeYaw), 0.0, MathHelper.sin(planeYaw));
                        Vec3d horizPerp = new Vec3d(-MathHelper.sin(planeYaw), 0.0, MathHelper.cos(planeYaw));
                        Vec3d vAxis = horizPerp.multiply(MathHelper.cos(tilt)).add(upVec.multiply(MathHelper.sin(tilt))).normalize();
                        Vec3d wNormal = uAxis.crossProduct(vAxis).normalize();

                        double microWave = MathHelper.sin(idxInRibbon * 1.4f + modeElapsedTicks * 0.15f) * 0.16;
                        slot = center.add(0.0, 1.45, 0.0)
                                .add(uAxis.multiply(ca * rx))
                                .add(vAxis.multiply(sa * rz))
                                .add(wNormal.multiply(microWave));

                        // 严格沿椭圆星轨切线方向指向
                        Vec3d tangent = uAxis.multiply(-sa * rx * Math.signum(speed))
                                .add(vAxis.multiply(ca * rz * Math.signum(speed)));
                        desiredDir = tangent.lengthSquared() > 1.0e-4 ? tangent.normalize() : fwdH;
                    }

                    Vec3d toSlot = slot.subtract(blade.pos);
                    double dist = toSlot.length();
                    if (dist > 0.02) {
                        double spd = Math.min(1.65, dist * 0.44 + 0.12);
                        blade.vel = blade.vel.lerp(toSlot.multiply(spd / dist), 0.40);
                    } else {
                        blade.vel = desiredDir.multiply(0.22);
                    }
                    blade.pos = blade.pos.add(blade.vel);
                    Vec3d finalDir = dist > 1.4 ? blade.vel.normalize() : desiredDir;
                    if (finalDir.lengthSquared() > 1.0e-4) {
                        blade.dir = blade.dir.lerp(finalDir, 0.38).normalize();
                    }
                    blade.swoopOutTicks = 0;
                    blade.pierceCarryTicks = 0;
                }
            }
        } finally {
            FiveElementsManager.clearExternalStrikeContext();
        }
    }

    /**
     * 鼠标手势检测与特殊剑诀执行：
     * <ul>
     *     <li><b>「剑雨落穹」</b>：抬头引剑后快速向下压视角（pitchDelta 急剧向下），64 剑冲天列阵后垂直倾泻轰落！</li>
     *     <li><b>「剑龙横扫」</b>：短时间内高速大幅水平横甩鼠标（累计横甩 ≥ 78°），64 剑收束为水平剑龙高速席卷前方！</li>
     * </ul>
     */
    private void detectAndAdvanceSpecialGesture(
            ServerWorld world,
            ServerPlayerEntity owner,
            Vec3d eyePos,
            Vec3d look,
            Vec3d right,
            LivingEntity lockedTarget,
            float controlDist,
            float yawDelta,
            float pitchDelta,
            ItemStack swordStack,
            int realm,
            float r, float g, float b
    ) {
        long now = world.getTime();

        if (activeSpecial == SPECIAL_NONE) {
            // 1. 追踪“先上抬再下压”手势（剑雨落穹）
            if (pitchDelta < -5.0f || owner.getPitch() < -20.0f) {
                recentLookUpTicks = 12;
            } else if (recentLookUpTicks > 0) {
                recentLookUpTicks--;
            }

            if (pitchDelta > 4.0f) {
                recentPitchDownAccum += pitchDelta;
            } else {
                recentPitchDownAccum *= 0.65f;
            }

            if (recentLookUpTicks > 0 && recentPitchDownAccum >= 26.0f && now >= skyRainCooldownUntil) {
                activeSpecial = SPECIAL_SKY_RAIN;
                specialTicks = 0;
                skyRainImpactDone = false;
                skyRainCooldownUntil = now + 100L; // 5 秒冷却
                specialSpiritCostDue += 22;
                if (lockedTarget != null && lockedTarget.isAlive()) {
                    // 有锁定目标时，落点平面严格对齐锁定目标所在平面（target.getY()）
                    specialAnchor = new Vec3d(lockedTarget.getX(), lockedTarget.getY(), lockedTarget.getZ());
                } else {
                    // 无锁定目标时，沿玩家水平朝向投射落点，高度严格对齐剑主所在平面（owner.getY()）
                    Vec3d horizLook = new Vec3d(look.x, 0.0, look.z);
                    if (horizLook.lengthSquared() < 1.0e-4) {
                        float yawRad = owner.getYaw() * MathHelper.RADIANS_PER_DEGREE;
                        horizLook = new Vec3d(-MathHelper.sin(yawRad), 0.0, MathHelper.cos(yawRad));
                    } else {
                        horizLook = horizLook.normalize();
                    }
                    double horizDist = MathHelper.clamp(controlDist, 5.0, 15.0);
                    specialAnchor = new Vec3d(
                            owner.getX() + horizLook.x * horizDist,
                            owner.getY(),
                            owner.getZ() + horizLook.z * horizDist
                    );
                }
                recentLookUpTicks = 0;
                recentPitchDownAccum = 0.0f;

                world.playSound(null, owner.getX(), owner.getEyeY(), owner.getZ(),
                        ModSounds.MYRIAD_SUMMON_RING, SoundCategory.PLAYERS, 1.0f, 1.24f);
                world.playSound(null, specialAnchor.x, specialAnchor.y + 8.0, specialAnchor.z,
                        ModSounds.MYRIAD_WHOOSH_LIGHT, SoundCategory.PLAYERS, 0.85f, 1.30f);
                owner.sendMessage(Text.literal("「万剑诀 · 剑雨落穹！」六十四剑自天倾泻！").formatted(Formatting.GOLD), true);
            } else {
                // 2. 追踪“高速水平横甩”手势（剑龙横扫）
                if (Math.abs(yawDelta) > 6.5f) {
                    if (recentYawSweepAccum != 0.0f && Math.signum(yawDelta) != Math.signum(recentYawSweepAccum)) {
                        recentYawSweepAccum = yawDelta;
                    } else {
                        recentYawSweepAccum += yawDelta;
                    }
                } else {
                    recentYawSweepAccum *= 0.68f;
                }

                if (Math.abs(recentYawSweepAccum) >= 78.0f && now >= dragonSweepCooldownUntil) {
                    activeSpecial = SPECIAL_DRAGON_SWEEP;
                    specialTicks = 0;
                    dragonSweepCooldownUntil = now + 80L; // 4 秒冷却
                    specialSpiritCostDue += 16;
                    specialSweepDir = Math.signum(recentYawSweepAccum);
                    specialAnchor = eyePos.add(look.multiply(Math.min(14.0, Math.max(6.0, controlDist))));
                    Vec3d horizLook = new Vec3d(look.x, 0.0, look.z);
                    specialForward = horizLook.lengthSquared() > 1.0e-4 ? horizLook.normalize() : new Vec3d(0.0, 0.0, 1.0);
                    specialRight = new Vec3d(-specialForward.z, 0.0, specialForward.x);
                    recentYawSweepAccum = 0.0f;

                    world.playSound(null, owner.getX(), owner.getEyeY(), owner.getZ(),
                            ModSounds.MYRIAD_GIANT_SWEEP, SoundCategory.PLAYERS, 1.05f, 1.14f);
                    world.playSound(null, owner.getX(), owner.getEyeY(), owner.getZ(),
                            ModSounds.MYRIAD_WHOOSH_LIGHT, SoundCategory.PLAYERS, 0.95f, 1.08f);
                    owner.sendMessage(Text.literal("「万剑诀 · 剑龙横扫！」").formatted(Formatting.AQUA), true);
                }
            }
        }

        if (activeSpecial == SPECIAL_SKY_RAIN) {
            tickSpecialSkyRain(world, owner, swordStack, realm, r, g, b);
        } else if (activeSpecial == SPECIAL_DRAGON_SWEEP) {
            tickSpecialDragonSweep(world, owner, swordStack, realm, r, g, b);
        }
    }

    private void tickSpecialSkyRain(
            ServerWorld world, ServerPlayerEntity owner, ItemStack swordStack, int realm, float r, float g, float b
    ) {
        specialTicks++;
        long now = world.getTime();
        Vec3d center = specialAnchor;

        if (specialTicks <= 8) {
            // 阶段 A（0.4s）：64 把剑齐升至目标正上方 11~15 格高空展开天幕阵，剑尖齐指大地！
            for (int i = 0; i < COUNT; i++) {
                ServerBlade blade = blades[i];
                blade.visible = true;
                blade.airborne = true;
                blade.prevPos = blade.pos;

                float ang = i * 2.39996f;
                double rad = Math.sqrt((i + 0.5) / COUNT) * 6.2;
                double h = 11.5 + (i % 4) * 1.1;
                Vec3d skySlot = center.add(MathHelper.cos(ang) * rad, h, MathHelper.sin(ang) * rad);
                blade.pos = blade.pos.lerp(skySlot, 0.42);
                blade.vel = skySlot.subtract(blade.prevPos);
                blade.dir = new Vec3d(0.0, -1.0, 0.0);
            }
            return;
        }

        // 阶段 B（9..23 ticks）：暴雨梨花般以 2.95 格/tick 极速垂直倾泻，确保全部 64 剑贯落至目标/剑主所在平面！
        Box impactBox = new Box(center.x - 6.8, center.y - 1.5, center.z - 6.8,
                center.x + 6.8, center.y + 15.5, center.z + 6.8);
        List<LivingEntity> hostiles = world.getEntitiesByClass(LivingEntity.class, impactBox, e -> isValidHostile(e, owner));
        float rainDmg = (float) (4.2 + realm * 1.35);

        FiveElementsManager.setExternalStrikeContext(swordStack);
        try {
            for (int i = 0; i < COUNT; i++) {
                ServerBlade blade = blades[i];
                blade.prevPos = blade.pos;
                int launchTick = 9 + (i % 5);
                if (specialTicks >= launchTick) {
                    double targetPlaneY = center.y + 0.08;
                    if (blade.pos.y > targetPlaneY) {
                        blade.vel = new Vec3d(0.0, -2.95, 0.0);
                        double nextY = Math.max(targetPlaneY, blade.pos.y + blade.vel.y);
                        blade.pos = new Vec3d(blade.pos.x, nextY, blade.pos.z);
                    } else {
                        blade.vel = Vec3d.ZERO;
                        blade.pos = new Vec3d(blade.pos.x, targetPlaneY, blade.pos.z);
                    }
                    blade.dir = new Vec3d(0.0, -1.0, 0.0);

                    for (LivingEntity mob : hostiles) {
                        if (mob.isAlive() && checkBladeHitEntity(blade.prevPos, blade.pos, mob)) {
                            applyBladeDamage(world, owner, mob, blade, rainDmg, now, r, g, b);
                        }
                    }
                }
            }
        } finally {
            FiveElementsManager.clearExternalStrikeContext();
        }

        if (!skyRainImpactDone && specialTicks >= 15) {
            skyRainImpactDone = true;
            SwordShockwavePayload shock = new SwordShockwavePayload(center.x, center.y + 0.12, center.z, 6.8f);
            for (ServerPlayerEntity viewer : world.getPlayers()) {
                if (viewer.squaredDistanceTo(center) <= 96.0 * 96.0) {
                    ServerPlayNetworking.send(viewer, shock);
                }
            }
            world.playSound(null, center.x, center.y + 1.0, center.z,
                    ModSounds.MYRIAD_IMPACT_STAB, SoundCategory.PLAYERS, 1.15f, 0.88f);
            world.playSound(null, center.x, center.y + 1.0, center.z,
                    ModSounds.MYRIAD_GIANT_SWEEP, SoundCategory.PLAYERS, 0.78f, 1.22f);
        }

        if (specialTicks >= 24) {
            activeSpecial = SPECIAL_NONE;
            for (int i = 0; i < COUNT; i++) {
                blades[i].vel = new Vec3d(MathHelper.cos(i) * 0.4, 0.65, MathHelper.sin(i) * 0.4);
                blades[i].swoopOutTicks = 6;
            }
        }
    }

    private void tickSpecialDragonSweep(
            ServerWorld world, ServerPlayerEntity owner, ItemStack swordStack, int realm, float r, float g, float b
    ) {
        specialTicks++;
        long now = world.getTime();
        float frac = MathHelper.clamp(specialTicks / 13.0f, 0.0f, 1.0f);
        double sweepRadius = 6.5;

        Box box = new Box(specialAnchor, specialAnchor).expand(9.5, 4.0, 9.5);
        List<LivingEntity> hostiles = world.getEntitiesByClass(LivingEntity.class, box, e -> isValidHostile(e, owner));
        float sweepDmg = (float) (4.0 + realm * 1.25);

        FiveElementsManager.setExternalStrikeContext(swordStack);
        try {
            for (int i = 0; i < COUNT; i++) {
                ServerBlade blade = blades[i];
                blade.visible = true;
                blade.airborne = true;
                blade.prevPos = blade.pos;

                // 64 把剑排成一条宽阔的水平弧形剑龙，沿横甩方向高速横扫 160° 扇面
                float lag = (i / (float) COUNT) * 0.35f;
                float u = MathHelper.clamp(frac - lag * 0.55f, 0.0f, 1.0f);
                float ang = MathHelper.lerp(u, -1.45f * specialSweepDir, 1.45f * specialSweepDir);
                double rad = sweepRadius + (i % 4 - 1.5) * 0.75;
                double yOff = ((i / 4) % 4 - 1.5) * 0.42;

                Vec3d targetPos = owner.getEyePos()
                        .add(specialForward.multiply(MathHelper.cos(ang) * rad))
                        .add(specialRight.multiply(MathHelper.sin(ang) * rad))
                        .add(0.0, yOff - 0.3, 0.0);

                blade.pos = blade.pos.lerp(targetPos, 0.58);
                blade.vel = blade.pos.subtract(blade.prevPos);
                if (blade.vel.lengthSquared() > 1.0e-4) {
                    blade.dir = blade.vel.normalize();
                }

                for (LivingEntity mob : hostiles) {
                    if (mob.isAlive() && checkBladeHitEntity(blade.prevPos, blade.pos, mob)) {
                        applyBladeDamage(world, owner, mob, blade, sweepDmg, now, r, g, b);
                        Vec3d push = blade.dir.multiply(0.55);
                        mob.addVelocity(push.x, 0.16, push.z);
                        mob.velocityModified = true;
                    }
                }
            }
        } finally {
            FiveElementsManager.clearExternalStrikeContext();
        }

        if (specialTicks >= 15) {
            activeSpecial = SPECIAL_NONE;
        }
    }

    private void tickArrayBlades(
            ServerWorld world,
            ServerPlayerEntity owner,
            int modeElapsedTicks,
            Vec3d arrayCenter,
            List<LivingEntity> arrayTargets,
            ItemStack swordStack,
            int realm,
            float r, float g, float b
    ) {
        long now = world.getTime();
        float dmgPerHit = (float) (2.4 + realm * 0.85);
        BlockPos.Mutable blockMut = new BlockPos.Mutable();

        FiveElementsManager.setExternalStrikeContext(swordStack);
        try {
            for (int i = 0; i < COUNT; i++) {
                ServerBlade blade = blades[i];
                if (modeElapsedTicks < blade.revealDelayTicks) {
                    blade.visible = false;
                    continue;
                }
                if (!blade.visible) {
                    blade.visible = true;
                    blade.pos = blade.homePos.add(0.0, 1.4, 0.0);
                    blade.prevPos = blade.pos;
                    blade.vel = new Vec3d(0.0, -0.35, 0.0);
                }

                blade.prevPos = blade.pos;
                // 0 号主剑坐镇剑阵中心作为「阵眼」不离位，1..63 号虚影分剑按每敌最多 3 把离地穿刺
                int targetIdx = i == 0 ? -1 : (i - 1) / 3;
                LivingEntity target = (targetIdx >= 0 && targetIdx < arrayTargets.size()) ? arrayTargets.get(targetIdx) : null;

                if (target != null && target.isAlive()) {
                    blade.airborne = true;
                    Vec3d tCenter = target.getBoundingBox().getCenter();
                    if (blade.swoopOutTicks > 0) {
                        blade.swoopOutTicks--;
                        float ang = modeElapsedTicks * 0.24f + blade.phase;
                        Vec3d pullUp = tCenter.add(MathHelper.cos(ang) * 2.6, 1.4 + MathHelper.sin(ang) * 0.7, MathHelper.sin(ang) * 2.6);
                        Vec3d desired = pullUp.subtract(blade.pos).normalize().multiply(0.95);
                        blade.vel = blade.vel.lerp(desired, 0.24);
                    } else {
                        // 俯冲穿刺目标
                        Vec3d lead = tCenter.add(target.getVelocity().multiply(3.0));
                        Vec3d desired = lead.subtract(blade.pos).normalize().multiply(1.25);
                        blade.vel = blade.vel.lerp(desired, 0.28);
                    }
                    stepBladeWithBlockInteraction(world, blade, blockMut, now, false);
                    // 真实剑身线段碰撞生物结算伤害
                    if (blade.swoopOutTicks == 0 && checkBladeHitEntity(blade.prevPos, blade.pos, target)) {
                        applyBladeDamage(world, owner, target, blade, dmgPerHit, now, r, g, b);
                        blade.swoopOutTicks = 12 + (i % 5);
                    }
                } else {
                    Vec3d toHome = blade.homePos.subtract(blade.pos);
                    if (toHome.lengthSquared() < 0.03) {
                        blade.pos = blade.homePos;
                        blade.vel = Vec3d.ZERO;
                        blade.dir = new Vec3d(0.0, -1.0, 0.0);
                        blade.airborne = false;
                    } else {
                        blade.airborne = true;
                        Vec3d desired = toHome.normalize().multiply(Math.min(0.85, toHome.length() * 0.35 + 0.15));
                        blade.vel = blade.vel.lerp(desired, 0.30);
                        blade.pos = blade.pos.add(blade.vel);
                        if (blade.vel.lengthSquared() > 1.0e-4) {
                            blade.dir = blade.vel.normalize();
                        }
                    }
                }
            }
        } finally {
            FiveElementsManager.clearExternalStrikeContext();
        }
    }

    private void tickSwarmBlades(
            ServerWorld world,
            ServerPlayerEntity owner,
            int modeElapsedTicks,
            Vec3d eyePos,
            Vec3d look,
            Vec3d right,
            Vec3d up,
            LivingEntity lockedTarget,
            float controlDist,
            ItemStack swordStack,
            int realm,
            float r, float g, float b
    ) {
        long now = world.getTime();
        Vec3d anchor = eyePos.add(look.multiply(controlDist));
        boolean hasTarget = lockedTarget != null && lockedTarget.isAlive();

        // 1. 推进剑河领头轨（3D 细长流线主干，保证剑群修长舒展、不扁平、不跑远）
        Vec3d leaderGoal;
        if (hasTarget) {
            Vec3d tc = lockedTarget.getBoundingBox().getCenter();
            float lt = modeElapsedTicks * 0.165f;
            // 3D 立体 8 字俯冲拉起轨迹：周期性穿过目标中心再斜冲高空回折，消除扁平圆盘感
            Vec3d swoop = right.multiply(MathHelper.sin(lt) * 4.2)
                    .add(up.multiply(MathHelper.sin(lt * 2.0f) * 2.35 + 0.65))
                    .add(look.multiply(MathHelper.cos(lt) * 3.4));
            leaderGoal = tc.lerp(anchor, 0.10).add(swoop).add(sweepImpulse.multiply(4.2));
        } else {
            // 无目标时围绕准星锚点优雅盘旋立体 8 字，紧凑防漂远
            float lt = modeElapsedTicks * 0.115f;
            Vec3d glide = right.multiply(MathHelper.cos(lt) * 3.1)
                    .add(up.multiply(MathHelper.sin(lt * 2.0f) * 1.85))
                    .add(look.multiply(MathHelper.sin(lt) * 2.3));
            leaderGoal = anchor.add(glide).add(sweepImpulse.multiply(4.4));
            Vec3d offsetFromAnchor = leaderGoal.subtract(anchor);
            if (offsetFromAnchor.lengthSquared() > 7.5 * 7.5) {
                leaderGoal = anchor.add(offsetFromAnchor.normalize().multiply(7.5));
            }
        }
        if (leaderPos == null) {
            leaderPos = anchor;
            leaderVel = look.multiply(0.95);
        }
        Vec3d toLeaderGoal = leaderGoal.subtract(leaderPos);
        leaderVel = leaderVel.add(toLeaderGoal.multiply(hasTarget ? 0.16 : 0.14)).multiply(0.84);
        double maxLeaderSpd = hasTarget ? 1.85 : 1.38;
        if (leaderVel.lengthSquared() > maxLeaderSpd * maxLeaderSpd) {
            leaderVel = leaderVel.normalize().multiply(maxLeaderSpd);
        } else if (leaderVel.lengthSquared() < 0.55 * 0.55) {
            Vec3d lf = leaderVel.lengthSquared() > 1.0e-4 ? leaderVel.normalize() : look;
            leaderVel = lf.multiply(0.62);
        }
        leaderPos = leaderPos.add(leaderVel);
        pushLeaderPath(leaderPos, leaderVel);

        // 飞剑群动态破空风声（甩动视角耍剑时高频掠空，巡航时轻柔节流，绝不爆音）
        long whooshInterval = sweepStrength > 0.25 ? 7L : 15L;
        if (now - lastWhooshSoundTick >= whooshInterval) {
            lastWhooshSoundTick = now;
            Vec3d leadP = blades[0].pos;
            float vol = (float) MathHelper.clamp(0.32 + sweepStrength * 0.42, 0.30, 0.76);
            float pitch = 0.92f + world.getRandom().nextFloat() * 0.30f;
            world.playSound(null, leadP.x, leadP.y, leadP.z,
                    ModSounds.MYRIAD_WHOOSH_LIGHT, SoundCategory.PLAYERS, vol, pitch);
            if (sweepStrength > 0.45) {
                world.playSound(null, leadP.x, leadP.y, leadP.z,
                        ModSounds.MYRIAD_BLADE_FLICK, SoundCategory.PLAYERS, 0.42f, 1.05f + world.getRandom().nextFloat() * 0.22f);
            }
        }

        // 2. 构建零 GC 空间哈希网格（O(N)）
        rebuildSpatialHash();

        // 3. 预收集飞剑群飞行包络内的潜在可攻击生物，让每把剑真实穿刺命中（远距离锁定时也确保覆盖目标周围）
        Vec3d scanCenter = hasTarget ? lockedTarget.getPos() : anchor;
        Box combatBox = new Box(scanCenter, scanCenter).expand(16.0);
        List<LivingEntity> nearbyHostiles = world.getEntitiesByClass(LivingEntity.class, combatBox, e -> isValidHostile(e, owner));

        float dmgPerBladeHit = (float) (2.1 + realm * 0.65);
        BlockPos.Mutable blockMut = new BlockPos.Mutable();

        FiveElementsManager.setExternalStrikeContext(swordStack);
        try {
            for (int i = 0; i < COUNT; i++) {
                ServerBlade blade = blades[i];
                blade.visible = true;
                blade.airborne = true;
                blade.prevPos = blade.pos;

                // 3a. 空间哈希查询邻剑，计算紧凑 3D Boids（避免把细长剑河撑扁）
                Vec3d sepForce = Vec3d.ZERO;
                Vec3d alignSum = Vec3d.ZERO;
                int alignCnt = 0;

                int cx = MathHelper.floor(blade.pos.x / CELL_SIZE);
                int cy = MathHelper.floor(blade.pos.y / CELL_SIZE);
                int cz = MathHelper.floor(blade.pos.z / CELL_SIZE);

                for (int dx = -1; dx <= 1; dx++) {
                    for (int dy = -1; dy <= 1; dy++) {
                        for (int dz = -1; dz <= 1; dz++) {
                            int h = hashCell(cx + dx, cy + dy, cz + dz);
                            for (int j = bucketHead[h]; j != -1; j = nextInBucket[j]) {
                                if (j == i) continue;
                                Vec3d diff = blade.pos.subtract(blades[j].pos);
                                double d2 = diff.lengthSquared();
                                if (d2 < 1.0e-5) {
                                    sepForce = sepForce.add(0.15, 0.08, -0.15);
                                    continue;
                                }
                                if (d2 < SEP_RADIUS * SEP_RADIUS) {
                                    double d = Math.sqrt(d2);
                                    double strength = (SEP_RADIUS - d) / SEP_RADIUS;
                                    sepForce = sepForce.add(diff.multiply(strength / d));
                                }
                                if (d2 < ALIGN_RADIUS * ALIGN_RADIUS) {
                                    alignSum = alignSum.add(blades[j].vel);
                                    alignCnt++;
                                }
                            }
                        }
                    }
                }

                Vec3d accel = sepForce.multiply(0.16);
                if (alignCnt > 0) {
                    Vec3d avgVel = alignSum.multiply(1.0 / alignCnt);
                    accel = accel.add(avgVel.subtract(blade.vel).multiply(0.32));
                }

                // 3b. 细长纺锤剑龙槽位：64 把剑沿领头轨纵深延展 10~14 格，横截面收窄为圆润细束（首尾收尖，彻底告别扁平感）
                float streamFrac = i / (float) (COUNT - 1); // 0=锋尖头剑, 1=尾剑
                Vec3d slotCenter = sampleLeaderPos(streamFrac);
                Vec3d slotVel = sampleLeaderVel(streamFrac);
                Vec3d sFwd = slotVel.lengthSquared() > 1.0e-4 ? slotVel.normalize() : look;
                Vec3d sRight = sFwd.crossProduct(new Vec3d(0.0, 1.0, 0.0));
                if (sRight.lengthSquared() < 1.0e-4) {
                    sRight = right;
                } else {
                    sRight = sRight.normalize();
                }
                Vec3d sUp = sRight.crossProduct(sFwd).normalize();

                // 细长纺锤截面：头尾收尖、中段修长圆润（半径 0.14 ~ 0.80 格，宽高比近 1:1）
                float spindle = MathHelper.sin(MathHelper.clamp(streamFrac, 0.03f, 0.97f) * MathHelper.PI);
                float spiralAng = i * 2.39996f + modeElapsedTicks * 0.06f;
                double radScale = 0.42 + 0.58 * Math.abs(MathHelper.sin(i * 1.73f));
                double lateralR = (0.14 + 0.66 * spindle) * radScale;
                Vec3d riverSlot = slotCenter
                        .add(sRight.multiply(MathHelper.cos(spiralAng) * lateralR))
                        .add(sUp.multiply(MathHelper.sin(spiralAng) * lateralR * 0.92));

                double maxSpeed;
                if (hasTarget) {
                    Vec3d tc = lockedTarget.getBoundingBox().getCenter();
                    double targetPullScale = MathHelper.lerp(sweepStrength, 1.0, 0.25);

                    if (blade.pierceCarryTicks > 0) {
                        // 贯杀穿出惯性期：笔直高速穿出，展现凌冽锋芒
                        blade.pierceCarryTicks--;
                        accel = accel.add(blade.dir.multiply(0.18));
                        maxSpeed = 2.20;
                    } else if (blade.swoopOutTicks > 0) {
                        // 回折归流期：迅速汇回细长剑河队列
                        blade.swoopOutTicks--;
                        Vec3d toSlot = riverSlot.subtract(blade.pos);
                        if (toSlot.lengthSquared() > 1.0e-4) {
                            accel = accel.add(toSlot.normalize().multiply(0.32));
                        }
                        accel = accel.add(slotVel.subtract(blade.vel).multiply(0.22));
                        accel = accel.add(sweepImpulse.multiply(0.35));
                        maxSpeed = 1.65;
                    } else {
                        // 破空疾刺期：贴近目标的飞剑凌厉直刺，其余顺细长剑河压进
                        double distToTarget = blade.pos.distanceTo(tc);
                        double leadTicks = MathHelper.clamp(distToTarget / 2.1, 0.0, 4.5);
                        Vec3d intercept = tc.add(lockedTarget.getVelocity().multiply(leadTicks));
                        if (distToTarget < 7.2) {
                            Vec3d toTarget = intercept.subtract(blade.pos);
                            if (toTarget.lengthSquared() > 1.0e-4) {
                                accel = accel.add(toTarget.normalize().multiply(0.46 * targetPullScale));
                            }
                            Vec3d toSlot = riverSlot.subtract(blade.pos);
                            if (toSlot.lengthSquared() > 1.0e-4) {
                                accel = accel.add(toSlot.normalize().multiply(0.12));
                            }
                            maxSpeed = 2.25;
                        } else {
                            Vec3d toSlot = riverSlot.subtract(blade.pos);
                            if (toSlot.lengthSquared() > 1.0e-4) {
                                accel = accel.add(toSlot.normalize().multiply(0.36));
                            }
                            accel = accel.add(slotVel.subtract(blade.vel).multiply(0.26));
                            maxSpeed = 1.95;
                        }
                        accel = accel.add(sweepImpulse.multiply(0.42 * (1.0 - streamFrac * 0.45)));
                    }
                } else {
                    // 无目标巡游：64 剑紧贴细长流线剑龙轨迹盘旋，带强力回拉绝不漂远
                    Vec3d toSlot = riverSlot.subtract(blade.pos);
                    double distSlot = toSlot.length();
                    if (distSlot > 1.0e-3) {
                        double pull = distSlot > 5.0
                                ? (0.36 + (distSlot - 5.0) * 0.07)
                                : Math.min(0.34, distSlot * 0.12);
                        accel = accel.add(toSlot.multiply(pull / distSlot));
                    }
                    accel = accel.add(slotVel.subtract(blade.vel).multiply(0.28));
                    Vec3d fromAnchor = blade.pos.subtract(anchor);
                    double anchorDist = fromAnchor.length();
                    if (anchorDist > 11.5) {
                        accel = accel.add(fromAnchor.multiply(-0.48 / anchorDist));
                    }
                    accel = accel.add(sweepImpulse.multiply(0.36 * (1.0 - streamFrac * 0.50)));
                    maxSpeed = 1.52 + sweepStrength * 0.38;
                }

                // 2c. 前向体素避障（提前绕开地面/墙壁/树干，像鸟群贴地掠飞不傻撞墙）
                Vec3d avoidForce = computeBlockAvoidance(world, blade, right, up, blockMut);
                accel = accel.add(avoidForce);

                // 更新速度并限速（保持利落高速巡航，绝不拖沓发呆）
                blade.vel = blade.vel.add(accel).multiply(0.94);
                double spdSq = blade.vel.lengthSquared();
                if (spdSq > maxSpeed * maxSpeed) {
                    blade.vel = blade.vel.normalize().multiply(maxSpeed);
                } else if (spdSq < 0.38 * 0.38) {
                    Vec3d fwd = spdSq > 1.0e-5 ? blade.vel.normalize() : look;
                    blade.vel = fwd.multiply(0.42);
                }

                // 2d. 推进位置并处理真实方块碰撞反弹
                stepBladeWithBlockInteraction(world, blade, blockMut, now, true);

                // 2e. 真实剑身线段碰撞生物结算伤害（命中后保留 3 tick 笔直穿出惯性再优雅回折）
                if (blade.swoopOutTicks == 0 && blade.pierceCarryTicks == 0 && !nearbyHostiles.isEmpty()) {
                    for (LivingEntity mob : nearbyHostiles) {
                        if (!mob.isAlive()) continue;
                        if (checkBladeHitEntity(blade.prevPos, blade.pos, mob)) {
                            applyBladeDamage(world, owner, mob, blade, dmgPerBladeHit, now, r, g, b);
                            blade.pierceCarryTicks = 3;
                            blade.swoopOutTicks = 13 + (i % 7);
                            break;
                        }
                    }
                }
            }
        } finally {
            FiveElementsManager.clearExternalStrikeContext();
        }
    }

    /**
     * 前向体素避障：沿当前飞行方向前探 1.5 与 2.6 格，若前方有实心方块则提前朝空闲法线偏转。
     */
    private Vec3d computeBlockAvoidance(ServerWorld world, ServerBlade blade, Vec3d right, Vec3d up, BlockPos.Mutable mut) {
        Vec3d fwd = blade.dir;
        Vec3d probeNear = blade.pos.add(fwd.multiply(1.45));
        Vec3d probeFar = blade.pos.add(fwd.multiply(2.5));
        boolean blockedNear = isSolidBlock(world, probeNear, mut);
        boolean blockedFar = !blockedNear && isSolidBlock(world, probeFar, mut);
        if (!blockedNear && !blockedFar) {
            return Vec3d.ZERO;
        }

        double weight = blockedNear ? 0.34 : 0.16;
        // 优先尝试向上掠过地形，其次左右绕障，最后向下
        Vec3d[] escapes = {
                new Vec3d(0.0, 1.0, 0.0),
                right,
                right.negate(),
                up,
                new Vec3d(0.0, -1.0, 0.0)
        };
        for (Vec3d esc : escapes) {
            Vec3d test = blade.pos.add(fwd.multiply(1.1)).add(esc.multiply(1.3));
            if (!isSolidBlock(world, test, mut)) {
                return esc.multiply(weight);
            }
        }
        return fwd.negate().multiply(weight);
    }

    /**
     * 推进飞剑位置并执行真实方块碰撞反弹（高速撞击实心方块时弹开并迸发细微金铁火花）。
     */
    private void stepBladeWithBlockInteraction(
            ServerWorld world,
            ServerBlade blade,
            BlockPos.Mutable mut,
            long now,
            boolean spawnSparks
    ) {
        Vec3d nextPos = blade.pos.add(blade.vel);
        if (!isSolidBlock(world, nextPos, mut)) {
            blade.pos = nextPos;
            if (blade.vel.lengthSquared() > 1.0e-4) {
                blade.dir = blade.dir.lerp(blade.vel.normalize(), 0.45).normalize();
            }
            return;
        }

        // 计算碰撞法线（分轴检测哪一轴撞入实心方块）
        double vx = blade.vel.x;
        double vy = blade.vel.y;
        double vz = blade.vel.z;
        double nx = 0.0, ny = 0.0, nz = 0.0;
        if (isSolidBlock(world, new Vec3d(blade.pos.x + vx, blade.pos.y, blade.pos.z), mut)) {
            nx = vx > 0 ? -1.0 : 1.0;
            vx = -vx * 0.58;
        }
        if (isSolidBlock(world, new Vec3d(blade.pos.x, blade.pos.y + vy, blade.pos.z), mut)) {
            ny = vy > 0 ? -1.0 : 1.0;
            vy = -vy * 0.58;
        }
        if (isSolidBlock(world, new Vec3d(blade.pos.x, blade.pos.y, blade.pos.z + vz), mut)) {
            nz = vz > 0 ? -1.0 : 1.0;
            vz = -vz * 0.58;
        }
        if (nx == 0.0 && ny == 0.0 && nz == 0.0) {
            vx = -vx * 0.55;
            vy = Math.abs(vy) * 0.55 + 0.15;
            vz = -vz * 0.55;
        }

        double impactSpeedSq = blade.vel.lengthSquared();
        blade.vel = new Vec3d(vx, vy, vz);
        Vec3d bounced = blade.pos.add(blade.vel.multiply(0.5)).add(nx * 0.08, ny * 0.08, nz * 0.08);
        if (!isSolidBlock(world, bounced, mut)) {
            blade.pos = bounced;
        }
        if (blade.vel.lengthSquared() > 1.0e-4) {
            blade.dir = blade.vel.normalize();
        }

        if (spawnSparks && impactSpeedSq > 0.42 * 0.42 && now - lastClinkTick >= 5L) {
            lastClinkTick = now;
            world.spawnParticles(ParticleTypes.CRIT, nextPos.x, nextPos.y, nextPos.z, 2, 0.08, 0.08, 0.08, 0.06);
        }
    }

    private boolean checkBladeHitEntity(Vec3d a, Vec3d b, LivingEntity target) {
        Box box = target.getBoundingBox().expand(0.32);
        if (box.contains(a) || box.contains(b)) {
            return true;
        }
        return box.raycast(a, b).isPresent();
    }

    private void applyBladeDamage(
            ServerWorld world,
            ServerPlayerEntity owner,
            LivingEntity target,
            ServerBlade blade,
            float damage,
            long now,
            float r, float g, float b
    ) {
        // 单目标每 2 ticks 最多结算一次剑伤，保证 64 剑密集穿刺连绵爽快又不至于一帧秒杀 Boss
        long last = targetLastHitTick.getOrDefault(target.getUuid(), 0L);
        if (now - last < 2L) {
            return;
        }
        targetLastHitTick.put(target.getUuid(), now);

        target.hurtTime = 0;
        target.timeUntilRegen = 0;
        if (target.damage(world.getDamageSources().playerAttack(owner), damage)) {
            Vec3d push = blade.dir.multiply(0.14);
            target.addVelocity(push.x, 0.04, push.z);
            target.velocityModified = true;

            if (now - lastSlashSoundTick >= 3L) {
                lastSlashSoundTick = now;
                float pitch = 0.92f + world.getRandom().nextFloat() * 0.32f;
                world.playSound(null, blade.pos.x, blade.pos.y, blade.pos.z,
                        ModSounds.MYRIAD_SLASH_HIT, SoundCategory.PLAYERS, 0.56f, pitch);
                if ((now & 1L) == 0L) {
                    world.playSound(null, blade.pos.x, blade.pos.y, blade.pos.z,
                            ModSounds.MYRIAD_BLADE_FLICK, SoundCategory.PLAYERS, 0.38f, 1.05f + world.getRandom().nextFloat() * 0.25f);
                }
            }
            if (now - lastVfxTick >= 4L) {
                lastVfxTick = now;
                Vec3d hitPos = target.getBoundingBox().getCenter();
                GuardianVfxPayload vfx = new GuardianVfxPayload(
                        GuardianVfxPayload.KIND_ARRAY_SLASH,
                        blade.prevPos.x, blade.prevPos.y, blade.prevPos.z,
                        hitPos.x, hitPos.y, hitPos.z,
                        r, g, b, 0.85f
                );
                for (ServerPlayerEntity viewer : world.getPlayers()) {
                    if (viewer.squaredDistanceTo(hitPos) <= 96.0 * 96.0) {
                        ServerPlayNetworking.send(viewer, vfx);
                    }
                }
            }
        }
    }

    /**
     * 打包 64 把真实物理飞剑的紧凑定点快照并广播给附近客户端。
     */
    public void broadcastSnapshot(ServerWorld world, ServerPlayerEntity owner) {
        double ox = owner.getX();
        double oy = owner.getY();
        double oz = owner.getZ();

        byte[] flags = new byte[COUNT];
        short[] rx = new short[COUNT];
        short[] ry = new short[COUNT];
        short[] rz = new short[COUNT];
        byte[] dx = new byte[COUNT];
        byte[] dy = new byte[COUNT];
        byte[] dz = new byte[COUNT];

        for (int i = 0; i < COUNT; i++) {
            ServerBlade b = blades[i];
            int f = 0;
            if (b.visible) f |= SyncMyriadBladesPayload.FLAG_VISIBLE;
            if (b.airborne) f |= SyncMyriadBladesPayload.FLAG_AIRBORNE;
            flags[i] = (byte) f;

            rx[i] = quantizeCoord(b.pos.x - ox);
            ry[i] = quantizeCoord(b.pos.y - oy);
            rz[i] = quantizeCoord(b.pos.z - oz);

            dx[i] = quantizeDir(b.dir.x);
            dy[i] = quantizeDir(b.dir.y);
            dz[i] = quantizeDir(b.dir.z);
        }

        SyncMyriadBladesPayload payload = new SyncMyriadBladesPayload(
                owner.getId(), ox, oy, oz, flags, rx, ry, rz, dx, dy, dz
        );
        for (ServerPlayerEntity viewer : world.getPlayers()) {
            if (viewer.squaredDistanceTo(owner) <= 128.0 * 128.0) {
                ServerPlayNetworking.send(viewer, payload);
            }
        }
    }

    private void rebuildSpatialHash() {
        Arrays.fill(bucketHead, -1);
        for (int i = 0; i < COUNT; i++) {
            ServerBlade b = blades[i];
            int cx = MathHelper.floor(b.pos.x / CELL_SIZE);
            int cy = MathHelper.floor(b.pos.y / CELL_SIZE);
            int cz = MathHelper.floor(b.pos.z / CELL_SIZE);
            int h = hashCell(cx, cy, cz);
            nextInBucket[i] = bucketHead[h];
            bucketHead[h] = i;
        }
    }

    private void pushLeaderPath(Vec3d pos, Vec3d vel) {
        if (leaderPathCount < LEADER_PATH_LEN) {
            leaderPathPos[leaderPathCount] = pos;
            leaderPathVel[leaderPathCount] = vel;
            leaderPathCount++;
        } else {
            System.arraycopy(leaderPathPos, 1, leaderPathPos, 0, LEADER_PATH_LEN - 1);
            System.arraycopy(leaderPathVel, 1, leaderPathVel, 0, LEADER_PATH_LEN - 1);
            leaderPathPos[LEADER_PATH_LEN - 1] = pos;
            leaderPathVel[LEADER_PATH_LEN - 1] = vel;
        }
    }

    private Vec3d sampleLeaderPos(float delayFrac) {
        if (leaderPathCount <= 0) {
            return leaderPos != null ? leaderPos : Vec3d.ZERO;
        }
        if (leaderPathCount == 1) {
            return leaderPathPos[0];
        }
        float fIdx = (1.0f - MathHelper.clamp(delayFrac, 0.0f, 1.0f) * 0.90f) * (leaderPathCount - 1);
        int i0 = MathHelper.clamp(MathHelper.floor(fIdx), 0, leaderPathCount - 1);
        int i1 = Math.min(i0 + 1, leaderPathCount - 1);
        return leaderPathPos[i0].lerp(leaderPathPos[i1], fIdx - i0);
    }

    private Vec3d sampleLeaderVel(float delayFrac) {
        if (leaderPathCount <= 0) {
            return leaderVel;
        }
        if (leaderPathCount == 1) {
            return leaderPathVel[0];
        }
        float fIdx = (1.0f - MathHelper.clamp(delayFrac, 0.0f, 1.0f) * 0.90f) * (leaderPathCount - 1);
        int i0 = MathHelper.clamp(MathHelper.floor(fIdx), 0, leaderPathCount - 1);
        int i1 = Math.min(i0 + 1, leaderPathCount - 1);
        return leaderPathVel[i0].lerp(leaderPathVel[i1], fIdx - i0);
    }

    private static int hashCell(int cx, int cy, int cz) {
        return ((cx * 73856093) ^ (cy * 19349663) ^ (cz * 83492791)) & (HASH_BUCKETS - 1);
    }

    private static boolean isSolidBlock(ServerWorld world, Vec3d pos, BlockPos.Mutable mut) {
        mut.set(MathHelper.floor(pos.x), MathHelper.floor(pos.y), MathHelper.floor(pos.z));
        if (!world.isChunkLoaded(mut)) {
            return false;
        }
        BlockState state = world.getBlockState(mut);
        return !state.getCollisionShape(world, mut).isEmpty();
    }

    private static double sampleGroundY(ServerWorld world, double x, double refY, double z) {
        int bx = MathHelper.floor(x);
        int bz = MathHelper.floor(z);
        int startY = MathHelper.floor(refY + 4.0);
        BlockPos.Mutable mut = new BlockPos.Mutable();
        for (int y = startY; y >= startY - 10; y--) {
            mut.set(bx, y, bz);
            if (!world.isChunkLoaded(mut)) continue;
            VoxelShape shape = world.getBlockState(mut).getCollisionShape(world, mut);
            if (!shape.isEmpty()) {
                return y + shape.getMax(Direction.Axis.Y);
            }
        }
        return refY;
    }

    private boolean isValidHostile(LivingEntity e, ServerPlayerEntity owner) {
        if (!e.isAlive() || e == owner || e.isSpectator() || e.isTeammate(owner) || e instanceof ArmorStandEntity) {
            return false;
        }
        if (e instanceof TameableEntity tame && tame.isTamed() && owner.getUuid().equals(tame.getOwnerUuid())) {
            return false;
        }
        if (!this.hostileOnly) {
            return true;
        }
        if (e instanceof HostileEntity) {
            return true;
        }
        return e instanceof MobEntity mob && mob.getTarget() == owner;
    }

    private static short quantizeCoord(double rel) {
        int q = (int) Math.round(rel * 64.0);
        return (short) MathHelper.clamp(q, Short.MIN_VALUE, Short.MAX_VALUE);
    }

    private static byte quantizeDir(double d) {
        int q = (int) Math.round(d * 127.0);
        return (byte) MathHelper.clamp(q, -127, 127);
    }

    private static final class ServerBlade {
        final float phase;
        final float flockAngle;
        Vec3d homePos = Vec3d.ZERO;
        int revealDelayTicks = 0;
        boolean visible = false;
        boolean airborne = false;
        int pierceCarryTicks = 0;
        int swoopOutTicks = 0;

        Vec3d pos = Vec3d.ZERO;
        Vec3d prevPos = Vec3d.ZERO;
        Vec3d vel = Vec3d.ZERO;
        Vec3d dir = new Vec3d(0.0, -1.0, 0.0);

        ServerBlade(int index) {
            this.phase = index * 1.17f;
            this.flockAngle = index * 2.39996f;
        }
    }
}

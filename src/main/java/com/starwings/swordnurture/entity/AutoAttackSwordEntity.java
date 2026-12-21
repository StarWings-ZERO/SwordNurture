package com.starwings.swordnurture.entity;

import com.starwings.swordnurture.combat.ElementModeManager;
import com.starwings.swordnurture.combat.FiveElementsManager;
import com.starwings.swordnurture.combat.SwordPatrolManager;
import com.starwings.swordnurture.component.SwordArt;
import com.starwings.swordnurture.component.SwordNurtureData;
import com.starwings.swordnurture.registry.ModComponents;
import com.starwings.swordnurture.registry.ModSounds;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.data.DataTracker;
import net.minecraft.entity.data.TrackedData;
import net.minecraft.entity.data.TrackedDataHandlerRegistry;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * 「剑巡」常驻巡护灵剑实体（托管真实佩剑 {@link ItemStack}）：
 * <ul>
 *     <li>开启「剑巡」后佩剑离包出鞘，待机态（{@code HOVER}）剑尖朝下、灵动起伏悬浮于剑主身侧。</li>
 *     <li>索敌后出招（{@code STRIKE}）施展四大御剑模组；一招既罢若敌人仍在战圈内，
 *         不急于回主身侧，而是切入临敌游弋态（{@code COMBAT_ORBIT}）绕敌蓄势并连续变招攻伐。</li>
 *     <li>待周边再无交战之敌或灵力枯竭时，自行归返剑主身侧巡护；关闭神通时真实佩剑归还背包。</li>
 * </ul>
 */
public class AutoAttackSwordEntity extends Entity {
    public static final int STATE_HOVER = 0;
    public static final int STATE_STRIKE = 1;
    public static final int STATE_COMBAT_ORBIT = 2;
    public static final int STATE_RETURN = 3;
    public static final int STATE_RITUAL_WIPE = 4;

    public static final int MODE_PIERCE_THRUST = 0;
    public static final int MODE_ARC_SLASH = 1;
    public static final int MODE_ASCENDING_PLUNGE = 2;
    public static final int MODE_TRIPLE_FLURRY = 3;
    public static final int MODE_UPPERCUT_LAUNCH = 4;

    private static final int MAX_TRAIL_POINTS = 30;
    private static final int MAX_STRIKE_TICKS = 75;
    private static final int MAX_RETURN_TICKS = 36;
    private static final int BASE_SPIRIT_COST = 4;
    public static final float SWING_SCALE = 1.42f;
    private static final double BLADE_TIP_LENGTH = 1.18;

    private static final TrackedData<ItemStack> SWORD_STACK = DataTracker.registerData(
            AutoAttackSwordEntity.class,
            TrackedDataHandlerRegistry.ITEM_STACK
    );
    private static final TrackedData<Integer> PATROL_STATE = DataTracker.registerData(
            AutoAttackSwordEntity.class,
            TrackedDataHandlerRegistry.INTEGER
    );
    private static final TrackedData<Integer> ATTACK_MODE = DataTracker.registerData(
            AutoAttackSwordEntity.class,
            TrackedDataHandlerRegistry.INTEGER
    );
    private static final TrackedData<Integer> OWNER_ENTITY_ID = DataTracker.registerData(
            AutoAttackSwordEntity.class,
            TrackedDataHandlerRegistry.INTEGER
    );
    private static final TrackedData<Float> BLADE_ROLL = DataTracker.registerData(
            AutoAttackSwordEntity.class,
            TrackedDataHandlerRegistry.FLOAT
    );
    private static final TrackedData<Boolean> HAS_SPIRIT = DataTracker.registerData(
            AutoAttackSwordEntity.class,
            TrackedDataHandlerRegistry.BOOLEAN
    );
    private static final TrackedData<Boolean> SWING_MODE = DataTracker.registerData(
            AutoAttackSwordEntity.class,
            TrackedDataHandlerRegistry.BOOLEAN
    );
    private static final TrackedData<Float> SWING_YAW = DataTracker.registerData(
            AutoAttackSwordEntity.class,
            TrackedDataHandlerRegistry.FLOAT
    );
    private static final TrackedData<Float> SWING_PITCH = DataTracker.registerData(
            AutoAttackSwordEntity.class,
            TrackedDataHandlerRegistry.FLOAT
    );

    private final List<Vec3d> clientTrailPoints = new ArrayList<>();
    private boolean hadClientSwing = false;
    private float prevClientSwingYaw = 0.0f;
    private float clientSwingYaw = 0.0f;
    private float prevClientSwingPitch = 0.0f;
    private float clientSwingPitch = 0.0f;

    // 客户端待机跟随延迟（视角转向与位移惯性阻尼）
    private boolean hasClientHoverLag = false;
    private double prevLagX = 0.0, prevLagY = 0.0, prevLagZ = 0.0;
    private double lagX = 0.0, lagY = 0.0, lagZ = 0.0;
    private float prevLagYaw = 0.0f;
    private float lagYaw = 0.0f;
    private float prevLagTurnTilt = 0.0f;
    private float lagTurnTilt = 0.0f;

    private UUID ownerUuid;
    private ItemStack hostedSword = ItemStack.EMPTY;
    private boolean returnedHandled = false;

    private UUID targetUuid;
    private float baseDamage = 6.0f;

    // 攻击招式与临敌游弋状态机
    private int strikeTicks = 0;
    private int returnTicks = 0;
    private int ritualTicks = 0;
    private int orbitCooldownTicks = 0;
    private float orbitAngle = 0.0f;
    private float orbitDirection = 1.0f;
    private int subPhase = 0;
    private int phaseTicks = 0;
    private int flurryStep = 0;
    private float flankSign = 1.0f;
    private boolean slashHitDone = false;
    private Vec3d anchorForward = new Vec3d(0.0, 0.0, 1.0);
    private Vec3d anchorRight = new Vec3d(-1.0, 0.0, 0.0);

    public AutoAttackSwordEntity(EntityType<? extends AutoAttackSwordEntity> type, World world) {
        super(type, world);
        this.noClip = true;
        this.setNoGravity(true);
    }

    public void initPatrol(ServerPlayerEntity owner, ItemStack swordStack) {
        this.ownerUuid = owner.getUuid();
        this.hostedSword = swordStack == null ? ItemStack.EMPTY : swordStack.copy();
        this.returnedHandled = false;
        this.dataTracker.set(OWNER_ENTITY_ID, owner.getId());
        syncHostedVisuals();
        this.dataTracker.set(PATROL_STATE, STATE_HOVER);
        this.dataTracker.set(ATTACK_MODE, MODE_PIERCE_THRUST);
        this.dataTracker.set(BLADE_ROLL, 0.0f);
        Vec3d anchor = computeHoverAnchor(owner, 0.0f);
        setPosition(anchor);
        setVelocity(Vec3d.ZERO);
    }

    public ItemStack getHostedSword() {
        return hostedSword;
    }

    public boolean isReturnedHandled() {
        return returnedHandled;
    }

    public void markReturnedHandled() {
        this.returnedHandled = true;
    }

    public ItemStack takeHostedSword() {
        this.returnedHandled = true;
        ItemStack copy = this.hostedSword.copy();
        this.hostedSword = ItemStack.EMPTY;
        this.dataTracker.set(SWORD_STACK, ItemStack.EMPTY);
        return copy;
    }

    public SwordNurtureData getHostedData() {
        return this.hostedSword.isEmpty() ? null : this.hostedSword.get(ModComponents.SWORD_DATA);
    }

    public boolean hasEnoughSpirit() {
        SwordNurtureData data = getHostedData();
        return data != null && data.isAwakened() && data.spiritEnergy() >= getSpiritCost(data);
    }

    public void consumeSpiritForAttack() {
        SwordNurtureData data = getHostedData();
        if (data == null) {
            return;
        }
        int cost = getSpiritCost(data);
        SwordNurtureData updated = data.withAddedSpiritEnergy(-cost);
        this.hostedSword.set(ModComponents.SWORD_DATA, updated);
        syncHostedVisuals();
    }

    public void syncHostedVisualsPublic() {
        syncHostedVisuals();
    }

    public void beginElementRitual(ServerPlayerEntity owner) {
        this.ritualTicks = 0;
        this.targetUuid = null;
        this.dataTracker.set(SWING_MODE, false);
        this.dataTracker.set(BLADE_ROLL, 0.0f);
        this.dataTracker.set(PATROL_STATE, STATE_RITUAL_WIPE);
    }

    private void syncHostedVisuals() {
        this.dataTracker.set(SWORD_STACK, this.hostedSword.copy());
        this.dataTracker.set(HAS_SPIRIT, hasEnoughSpirit());
    }

    public static int getSpiritCost(SwordNurtureData data) {
        boolean waterActive = data.elementActive() && data.arts().contains(SwordArt.ELEMENT_WATER.getId());
        if ("通玄".equals(data.temperament()) || waterActive) {
            return Math.max(3, BASE_SPIRIT_COST - 1);
        }
        return BASE_SPIRIT_COST;
    }

    public static float computePatrolDamage(SwordNurtureData data) {
        float base = 4.0f + data.realm() * 2.0f;
        if ("重锋".equals(data.temperament()) || "锐利".equals(data.temperament())) {
            base += 1.5f;
        }
        return base;
    }

    public void launchAttack(LivingEntity target, int mode, float damage) {
        consumeSpiritForAttack();
        this.targetUuid = target.getUuid();
        this.baseDamage = damage;
        this.strikeTicks = 0;
        this.subPhase = 0;
        this.phaseTicks = 0;
        this.flurryStep = 0;
        this.slashHitDone = false;
        this.flankSign = (this.age % 2 == 0) ? 1.0f : -1.0f;

        Vec3d targetCenter = getTargetCenter(target);
        Vec3d flatDir = targetCenter.subtract(getPos());
        flatDir = new Vec3d(flatDir.x, 0.0, flatDir.z);
        if (flatDir.lengthSquared() < 1.0e-4) {
            flatDir = new Vec3d(0.0, 0.0, 1.0);
        } else {
            flatDir = flatDir.normalize();
        }
        this.anchorForward = flatDir;
        this.anchorRight = new Vec3d(-flatDir.z, 0.0, flatDir.x);

        this.dataTracker.set(ATTACK_MODE, mode);
        this.dataTracker.set(PATROL_STATE, STATE_STRIKE);
        this.dataTracker.set(BLADE_ROLL, 0.0f);
        this.dataTracker.set(SWING_MODE, false);
    }

    @Override
    protected void initDataTracker(DataTracker.Builder builder) {
        builder.add(SWORD_STACK, ItemStack.EMPTY);
        builder.add(PATROL_STATE, STATE_HOVER);
        builder.add(ATTACK_MODE, MODE_PIERCE_THRUST);
        builder.add(OWNER_ENTITY_ID, -1);
        builder.add(BLADE_ROLL, 0.0f);
        builder.add(HAS_SPIRIT, true);
        builder.add(SWING_MODE, false);
        builder.add(SWING_YAW, 0.0f);
        builder.add(SWING_PITCH, 0.0f);
    }

    public ItemStack getSwordStack() {
        return this.dataTracker.get(SWORD_STACK);
    }

    public int getPatrolState() {
        return this.dataTracker.get(PATROL_STATE);
    }

    public int getAttackMode() {
        return this.dataTracker.get(ATTACK_MODE);
    }

    public int getOwnerEntityId() {
        return this.dataTracker.get(OWNER_ENTITY_ID);
    }

    public float getBladeRoll() {
        return this.dataTracker.get(BLADE_ROLL);
    }

    public boolean hasSpirit() {
        return this.dataTracker.get(HAS_SPIRIT);
    }

    public boolean isSwingMode() {
        return this.dataTracker.get(SWING_MODE);
    }

    public float getSwingYaw() {
        return this.dataTracker.get(SWING_YAW);
    }

    public float getSwingPitch() {
        return this.dataTracker.get(SWING_PITCH);
    }

    public float getLerpedSwingYaw(float tickDelta) {
        return MathHelper.lerp(tickDelta, prevClientSwingYaw, clientSwingYaw);
    }

    public float getLerpedSwingPitch(float tickDelta) {
        return MathHelper.lerp(tickDelta, prevClientSwingPitch, clientSwingPitch);
    }

    public boolean hasClientHoverLag() {
        return hasClientHoverLag;
    }

    public Vec3d getLerpedHoverPos(float tickDelta) {
        return new Vec3d(
                MathHelper.lerp(tickDelta, prevLagX, lagX),
                MathHelper.lerp(tickDelta, prevLagY, lagY),
                MathHelper.lerp(tickDelta, prevLagZ, lagZ)
        );
    }

    public float getLerpedHoverYaw(float tickDelta) {
        return MathHelper.lerpAngleDegrees(tickDelta, prevLagYaw, lagYaw);
    }

    public float getLerpedHoverTurnTilt(float tickDelta) {
        return MathHelper.lerp(tickDelta, prevLagTurnTilt, lagTurnTilt);
    }

    public Vec3d getLerpedBladeTip(Vec3d hiltBasePos, float tickDelta) {
        if (!isSwingMode()) {
            return hiltBasePos.add(0.0, 0.12, 0.0);
        }
        return computeBladeTipWorldPos(
                hiltBasePos.x, hiltBasePos.y, hiltBasePos.z,
                getLerpedSwingYaw(tickDelta),
                getLerpedSwingPitch(tickDelta)
        );
    }

    public static Vec3d computeBladeTipWorldPos(double hiltX, double hiltY, double hiltZ, float yawDeg, float pitchDeg) {
        double yawRad = Math.toRadians(yawDeg);
        double pitchRad = Math.toRadians(pitchDeg);
        double cosP = Math.cos(pitchRad);
        return new Vec3d(
                hiltX + cosP * Math.cos(yawRad) * BLADE_TIP_LENGTH,
                hiltY + 0.12 + Math.sin(pitchRad) * BLADE_TIP_LENGTH,
                hiltZ + cosP * Math.sin(yawRad) * BLADE_TIP_LENGTH
        );
    }

    public boolean isHovering() {
        return getPatrolState() == STATE_HOVER;
    }

    public List<Vec3d> getClientTrailPoints() {
        return Collections.unmodifiableList(clientTrailPoints);
    }

    @Override
    public boolean shouldSave() {
        return false;
    }

    @Override
    public boolean shouldRender(double distance) {
        return distance < 128.0 * 128.0;
    }

    @Override
    public boolean isCollidable() {
        return false;
    }

    @Override
    public boolean canHit() {
        return false;
    }

    @Override
    public boolean canUsePortals(boolean allowVehicles) {
        return false;
    }

    public static Vec3d computeHoverAnchor(LivingEntity owner, float timeTicks) {
        return computeHoverAnchor(owner.getPos(), owner.getStandingEyeHeight(), owner.getYaw(), timeTicks);
    }

    public static Vec3d computeHoverAnchor(Vec3d ownerPos, float standingEyeHeight, float ownerYaw, float timeTicks) {
        double yawRad = Math.toRadians(ownerYaw);
        double fwdX = -Math.sin(yawRad);
        double fwdZ = Math.cos(yawRad);
        double rightX = -fwdZ;
        double rightZ = fwdX;

        // 悬浮位置适度前移至视野右前方，配合双频呼吸与轻盈 8 字摇曳
        double bob = Math.sin(timeTicks * 0.115) * 0.14 + Math.cos(timeTicks * 0.19) * 0.04;
        double swayRight = 0.84 + Math.sin(timeTicks * 0.075) * 0.08;
        double swayForward = 0.58 + Math.cos(timeTicks * 0.085) * 0.07;

        return new Vec3d(
                ownerPos.x + rightX * swayRight + fwdX * swayForward,
                ownerPos.y + standingEyeHeight - 0.14 + bob,
                ownerPos.z + rightZ * swayRight + fwdZ * swayForward
        );
    }

    public static Vec3d computeRitualFrontAnchor(LivingEntity owner) {
        double yawRad = Math.toRadians(owner.getYaw());
        double fwdX = -Math.sin(yawRad);
        double fwdZ = Math.cos(yawRad);
        double rightX = -fwdZ;
        double rightZ = fwdX;
        return new Vec3d(
                owner.getX() + fwdX * 0.70 + rightX * 0.14,
                owner.getY() + owner.getStandingEyeHeight() - 0.18,
                owner.getZ() + fwdZ * 0.70 + rightZ * 0.14
        );
    }

    @Override
    public void tick() {
        super.tick();
        World world = getWorld();

        if (world.isClient) {
            int curState = getPatrolState();
            if (curState == STATE_HOVER || curState == STATE_RITUAL_WIPE) {
                clientTrailPoints.clear();
                hadClientSwing = false;
                Entity ownerEntity = world.getEntityById(getOwnerEntityId());
                if (ownerEntity instanceof LivingEntity owner) {
                    boolean ritual = curState == STATE_RITUAL_WIPE;
                    if (!hasClientHoverLag) {
                        lagYaw = owner.getYaw();
                        prevLagYaw = lagYaw;
                        Vec3d initial = ritual
                                ? computeRitualFrontAnchor(owner)
                                : computeHoverAnchor(owner.getPos(), owner.getStandingEyeHeight(), lagYaw, this.age);
                        if (getPos().squaredDistanceTo(initial) < 36.0) {
                            lagX = getX();
                            lagY = getY();
                            lagZ = getZ();
                        } else {
                            lagX = initial.x;
                            lagY = initial.y;
                            lagZ = initial.z;
                        }
                        prevLagX = lagX;
                        prevLagY = lagY;
                        prevLagZ = lagZ;
                        prevLagTurnTilt = 0.0f;
                        lagTurnTilt = 0.0f;
                        hasClientHoverLag = true;
                    } else {
                        prevLagX = lagX;
                        prevLagY = lagY;
                        prevLagZ = lagZ;
                        prevLagYaw = lagYaw;
                        prevLagTurnTilt = lagTurnTilt;

                        // 视角转向延迟跟随与滞后倾角（仪式期间零角度延迟以保证剑身正对视野）
                        float yawDiff = MathHelper.wrapDegrees(owner.getYaw() - lagYaw);
                        lagYaw += yawDiff * (ritual ? 1.0f : 0.18f);
                        float targetTurnTilt = ritual ? 0.0f : MathHelper.clamp(-yawDiff * 0.42f, -20.0f, 20.0f);
                        lagTurnTilt = MathHelper.lerp(0.24f, lagTurnTilt, targetTurnTilt);

                        // 移动位置弹性阻尼跟随
                        Vec3d desired = ritual
                                ? computeRitualFrontAnchor(owner)
                                : computeHoverAnchor(owner.getPos(), owner.getStandingEyeHeight(), lagYaw, this.age);
                        double dx = desired.x - lagX;
                        double dy = desired.y - lagY;
                        double dz = desired.z - lagZ;
                        if (dx * dx + dy * dy + dz * dz > 64.0) {
                            lagX = desired.x;
                            lagY = desired.y;
                            lagZ = desired.z;
                        } else {
                            double damp = ritual ? 0.72 : 0.22;
                            lagX += dx * damp;
                            lagY += dy * damp;
                            lagZ += dz * damp;
                        }
                    }
                    setPosition(lagX, lagY, lagZ);
                    setVelocity(Vec3d.ZERO);
                }
            } else {
                hasClientHoverLag = false;
                Vec3d vel = getVelocity();
                double nextX = getX() + vel.x;
                double nextY = getY() + vel.y;
                double nextZ = getZ() + vel.z;
                if (isSwingMode()) {
                    float targetYaw = getSwingYaw();
                    float targetPitch = getSwingPitch();
                    if (!hadClientSwing) {
                        prevClientSwingYaw = targetYaw;
                        prevClientSwingPitch = targetPitch;
                        hadClientSwing = true;
                    } else {
                        prevClientSwingYaw = clientSwingYaw;
                        prevClientSwingPitch = clientSwingPitch;
                    }
                    clientSwingYaw = targetYaw;
                    clientSwingPitch = targetPitch;
                    recordSwingTipTrailPoints(getX(), getY(), getZ(), nextX, nextY, nextZ);
                } else {
                    hadClientSwing = false;
                    recordClientTrailPoint();
                }
                setPosition(nextX, nextY, nextZ);
            }
            return;
        }

        if (!(world instanceof ServerWorld serverWorld) || ownerUuid == null) {
            discard();
            return;
        }

        MinecraftServer server = serverWorld.getServer();
        ServerPlayerEntity owner = server.getPlayerManager().getPlayer(ownerUuid);
        if (owner == null || owner.getServerWorld() != serverWorld || !owner.isAlive()) {
            discard();
            return;
        }

        if (this.age % 10 == 0 && this.dataTracker.get(OWNER_ENTITY_ID) != owner.getId()) {
            this.dataTracker.set(OWNER_ENTITY_ID, owner.getId());
        }

        switch (getPatrolState()) {
            case STATE_HOVER -> tickHover(owner);
            case STATE_STRIKE -> tickStrike(owner, serverWorld);
            case STATE_COMBAT_ORBIT -> tickCombatOrbit(owner, serverWorld);
            case STATE_RETURN -> tickReturn(owner);
            case STATE_RITUAL_WIPE -> tickRitualWipe(owner);
            default -> enterHover(owner);
        }
    }

    private void tickRitualWipe(ServerPlayerEntity owner) {
        ritualTicks++;
        Vec3d front = computeRitualFrontAnchor(owner);
        Vec3d toFront = front.subtract(getPos());
        if (toFront.lengthSquared() > 256.0) {
            setPosition(front);
            setVelocity(Vec3d.ZERO);
        } else {
            Vec3d vel = toFront.multiply(0.45);
            setVelocity(vel);
            setPosition(getPos().add(vel));
        }
        this.velocityDirty = true;

        if (ritualTicks >= ElementModeManager.WIPE_RITUAL_TICKS) {
            enterHover(owner);
        }
    }

    private void tickHover(ServerPlayerEntity owner) {
        Vec3d anchor = computeHoverAnchor(owner, this.age);
        Vec3d toAnchor = anchor.subtract(getPos());
        double distSq = toAnchor.lengthSquared();
        if (distSq > 256.0) {
            setPosition(anchor);
            setVelocity(Vec3d.ZERO);
        } else if (distSq > 0.0004) {
            Vec3d vel = toAnchor.multiply(0.28);
            setVelocity(vel);
            setPosition(getPos().add(vel));
        } else {
            setPosition(anchor);
            setVelocity(Vec3d.ZERO);
        }
        this.velocityDirty = true;
    }

    /**
     * 临敌游弋：一招既罢若战圈内仍有交战敌人，则在敌人周身灵巧盘旋蓄势，随即无缝切换下一剑招。
     */
    private void tickCombatOrbit(ServerPlayerEntity owner, ServerWorld world) {
        if (!hasEnoughSpirit()) {
            enterReturn();
            return;
        }

        LivingEntity target = (targetUuid != null && world.getEntity(targetUuid) instanceof LivingEntity le
                && SwordPatrolManager.isValidEngagedTarget(owner, le))
                ? le
                : null;

        if (target == null) {
            target = SwordPatrolManager.findEngagedTarget(owner);
            if (target == null) {
                enterReturn();
                return;
            }
            this.targetUuid = target.getUuid();
        }

        this.orbitAngle += 0.24f * this.orbitDirection;
        double radius = 2.35 + Math.sin(this.age * 0.22) * 0.35;
        double offsetY = Math.sin(this.age * 0.25) * 0.35 + 0.30;
        Vec3d center = getTargetCenter(target);
        Vec3d desired = new Vec3d(
                center.x + Math.cos(this.orbitAngle) * radius,
                center.y + offsetY,
                center.z + Math.sin(this.orbitAngle) * radius
        );

        Vec3d toDesired = desired.subtract(getPos());
        double dist = toDesired.length();
        if (dist > 1.0e-4) {
            double speed = Math.min(1.45, Math.max(0.55, dist * 0.65));
            Vec3d vel = toDesired.normalize().multiply(speed);
            setVelocity(vel);
            setPosition(getPos().add(vel));
            this.velocityDirty = true;
        }

        if (--this.orbitCooldownTicks <= 0) {
            SwordNurtureData data = getHostedData();
            if (data != null && hasEnoughSpirit()) {
                int nextMode = SwordPatrolManager.chooseAttackMode(owner, target);
                launchAttack(target, nextMode, computePatrolDamage(data));
            } else {
                enterReturn();
            }
        }
    }

    private void tickReturn(ServerPlayerEntity owner) {
        returnTicks++;
        Vec3d anchor = computeHoverAnchor(owner, this.age);
        Vec3d toAnchor = anchor.subtract(getPos());
        double dist = toAnchor.length();
        if (dist <= 0.85 || returnTicks >= MAX_RETURN_TICKS) {
            enterHover(owner);
            return;
        }
        double speed = Math.min(1.65, Math.max(0.85, dist * 0.55));
        Vec3d nextVel = toAnchor.normalize().multiply(speed);
        setVelocity(nextVel);
        setPosition(getPos().add(nextVel));
        this.velocityDirty = true;
    }

    private void enterHover(ServerPlayerEntity owner) {
        this.dataTracker.set(PATROL_STATE, STATE_HOVER);
        this.dataTracker.set(SWING_MODE, false);
        this.dataTracker.set(BLADE_ROLL, 0.0f);
        this.targetUuid = null;
        setPosition(computeHoverAnchor(owner, this.age));
        setVelocity(Vec3d.ZERO);
        this.velocityDirty = true;
    }

    private void finishStrike(ServerPlayerEntity owner, ServerWorld world) {
        this.dataTracker.set(SWING_MODE, false);
        LivingEntity nextTarget = (targetUuid != null && world.getEntity(targetUuid) instanceof LivingEntity le
                && SwordPatrolManager.isValidEngagedTarget(owner, le))
                ? le
                : SwordPatrolManager.findEngagedTarget(owner);

        if (nextTarget != null && hasEnoughSpirit()) {
            this.targetUuid = nextTarget.getUuid();
            Vec3d rel = getPos().subtract(getTargetCenter(nextTarget));
            this.orbitAngle = (float) Math.atan2(rel.z, rel.x);
            this.orbitDirection = (this.age % 2 == 0) ? 1.0f : -1.0f;

            SwordNurtureData data = getHostedData();
            int realm = data != null ? data.realm() : 2;
            this.orbitCooldownTicks = Math.max(8, 18 - realm * 3);

            this.dataTracker.set(PATROL_STATE, STATE_COMBAT_ORBIT);
            this.dataTracker.set(BLADE_ROLL, 28.0f * this.orbitDirection);
            return;
        }
        enterReturn();
    }

    private void enterReturn() {
        this.dataTracker.set(PATROL_STATE, STATE_RETURN);
        this.dataTracker.set(SWING_MODE, false);
        this.dataTracker.set(BLADE_ROLL, 0.0f);
        this.returnTicks = 0;
        this.targetUuid = null;
    }

    private void tickStrike(ServerPlayerEntity owner, ServerWorld world) {
        strikeTicks++;
        phaseTicks++;
        if (strikeTicks > MAX_STRIKE_TICKS) {
            finishStrike(owner, world);
            return;
        }

        LivingEntity target = (targetUuid != null && world.getEntity(targetUuid) instanceof LivingEntity le && le.isAlive())
                ? le
                : null;
        if (target == null) {
            finishStrike(owner, world);
            return;
        }

        switch (getAttackMode()) {
            case MODE_PIERCE_THRUST -> tickPierceThrust(owner, world, target);
            case MODE_ARC_SLASH -> tickArcSlash(owner, world, target);
            case MODE_ASCENDING_PLUNGE -> tickAscendingPlunge(owner, world, target);
            case MODE_TRIPLE_FLURRY -> tickTripleFlurry(owner, world, target);
            case MODE_UPPERCUT_LAUNCH -> tickUppercutLaunch(owner, world, target);
            default -> finishStrike(owner, world);
        }
    }

    /**
     * 模组 1：疾影穿刺 —— 短暂蓄势后笔直穿心突刺并掠过。
     */
    private void tickPierceThrust(ServerPlayerEntity owner, ServerWorld world, LivingEntity target) {
        Vec3d targetCenter = getTargetCenter(target);
        Vec3d currentPos = getPos();
        Vec3d toTarget = targetCenter.subtract(currentPos);
        double dist = toTarget.length();
        Vec3d dir = dist > 1.0e-4 ? toTarget.normalize() : this.anchorForward;

        if (subPhase == 0) {
            Vec3d windupVel = dir.multiply(-0.18).add(0.0, 0.08, 0.0);
            setVelocity(windupVel);
            setPosition(currentPos.add(windupVel));
            this.velocityDirty = true;
            if (phaseTicks >= 2) {
                subPhase = 1;
                phaseTicks = 0;
                world.playSound(null, currentPos.x, currentPos.y, currentPos.z,
                        ModSounds.SWORD_CALL, SoundCategory.PLAYERS, 0.35f, 1.65f);
            }
            return;
        }

        if (subPhase == 1) {
            if (dist <= 1.45) {
                dealPatrolDamage(owner, world, target, this.baseDamage, false);
                Vec3d kb = new Vec3d(dir.x, 0.0, dir.z);
                if (kb.lengthSquared() > 1.0e-4) {
                    target.addVelocity(kb.normalize().x * 0.28, 0.08, kb.normalize().z * 0.28);
                }
                world.playSound(null, targetCenter.x, targetCenter.y, targetCenter.z,
                        SoundEvents.ENTITY_PLAYER_ATTACK_KNOCKBACK, SoundCategory.PLAYERS, 0.55f, 1.35f);
                setVelocity(dir.multiply(1.45));
                this.velocityDirty = true;
                subPhase = 2;
                phaseTicks = 0;
                return;
            }
            Vec3d nextVel = dir.multiply(1.82);
            setVelocity(nextVel);
            setPosition(currentPos.add(nextVel));
            this.velocityDirty = true;
            return;
        }

        Vec3d coast = getVelocity().multiply(0.86);
        setVelocity(coast);
        setPosition(currentPos.add(coast));
        this.velocityDirty = true;
        if (phaseTicks >= 3) {
            finishStrike(owner, world);
        }
    }

    /**
     * 模组 2：弦月横斩 —— 贴近敌身前定住剑柄，以剑柄为轴心水平挥扫 230° 宽幅月牙斩击，可顺劈周围交战敌兵。
     */
    private void tickArcSlash(ServerPlayerEntity owner, ServerWorld world, LivingEntity target) {
        Vec3d targetCenter = getTargetCenter(target);
        Vec3d currentPos = getPos();
        float baseYawDeg = (float) (Math.atan2(anchorForward.z, anchorForward.x) * MathHelper.DEGREES_PER_RADIAN);

        if (subPhase == 0) {
            Vec3d hiltAnchor = targetCenter.subtract(anchorForward.multiply(1.30));
            Vec3d toHilt = hiltAnchor.subtract(currentPos);
            double dist = toHilt.length();
            if (dist <= 0.75 || phaseTicks >= 6) {
                subPhase = 1;
                phaseTicks = 0;
                slashHitDone = false;
                this.dataTracker.set(SWING_MODE, true);
                this.dataTracker.set(SWING_YAW, baseYawDeg - 115.0f * flankSign);
                this.dataTracker.set(SWING_PITCH, -12.0f);
                this.dataTracker.set(BLADE_ROLL, 24.0f * flankSign);
                world.playSound(null, currentPos.x, currentPos.y, currentPos.z,
                        ModSounds.SWORD_CALL, SoundCategory.PLAYERS, 0.36f, 1.38f);
                return;
            }
            Vec3d nextVel = toHilt.normalize().multiply(Math.min(1.75, Math.max(0.95, dist)));
            setVelocity(nextVel);
            setPosition(currentPos.add(nextVel));
            this.velocityDirty = true;
            return;
        }

        if (subPhase == 1) {
            int swingDuration = 10;
            float t = MathHelper.clamp((float) phaseTicks / swingDuration, 0.0f, 1.0f);
            float eased = t * t * (3.0f - 2.0f * t);

            // 剑柄轻微前送，剑身以剑柄为圆心横扫 230°
            Vec3d hiltPos = targetCenter.subtract(anchorForward.multiply(1.30 - 0.45 * eased));
            setVelocity(hiltPos.subtract(currentPos));
            setPosition(hiltPos);
            this.velocityDirty = true;

            this.dataTracker.set(SWING_YAW, baseYawDeg + (-115.0f + 230.0f * eased) * flankSign);
            this.dataTracker.set(SWING_PITCH, -12.0f + 24.0f * eased);

            if (!slashHitDone && t >= 0.45f) {
                slashHitDone = true;
                dealPatrolDamage(owner, world, target, this.baseDamage * 0.95f, false);
                List<LivingEntity> nearby = world.getEntitiesByClass(
                        LivingEntity.class,
                        target.getBoundingBox().expand(2.8),
                        extra -> extra != target && SwordPatrolManager.isValidEngagedTarget(owner, extra)
                );
                for (LivingEntity extra : nearby) {
                    dealPatrolDamage(owner, world, extra, this.baseDamage * 0.65f, false);
                }
                world.playSound(null, targetCenter.x, targetCenter.y, targetCenter.z,
                        SoundEvents.ENTITY_PLAYER_ATTACK_SWEEP, SoundCategory.PLAYERS, 0.72f, 1.12f);
            }

            if (phaseTicks >= swingDuration) {
                subPhase = 2;
                phaseTicks = 0;
                setVelocity(Vec3d.ZERO);
                this.velocityDirty = true;
            }
            return;
        }

        // 收招停顿 2 tick，让玩家看清横斩收势
        setVelocity(Vec3d.ZERO);
        this.velocityDirty = true;
        if (phaseTicks >= 2) {
            finishStrike(owner, world);
        }
    }

    /**
     * 模组 3：御空坠斩 —— 急速升至目标头顶悬停锁定，再自九天垂直重斩而下。
     */
    private void tickAscendingPlunge(ServerPlayerEntity owner, ServerWorld world, LivingEntity target) {
        Vec3d targetCenter = getTargetCenter(target);
        Vec3d currentPos = getPos();

        if (subPhase == 0) {
            Vec3d apex = new Vec3d(target.getX(), target.getY() + target.getHeight() + 3.1, target.getZ());
            Vec3d toApex = apex.subtract(currentPos);
            double dist = toApex.length();
            if (dist <= 0.75 || phaseTicks >= 8) {
                subPhase = 1;
                phaseTicks = 0;
                setVelocity(new Vec3d(0.0, -0.08, 0.0));
                this.velocityDirty = true;
                return;
            }
            Vec3d nextVel = toApex.normalize().multiply(Math.min(1.65, Math.max(0.95, dist)));
            setVelocity(nextVel);
            setPosition(currentPos.add(nextVel));
            this.velocityDirty = true;
            return;
        }

        if (subPhase == 1) {
            setVelocity(new Vec3d(0.0, -0.14, 0.0));
            this.velocityDirty = true;
            if (phaseTicks >= 2) {
                subPhase = 2;
                phaseTicks = 0;
                world.playSound(null, currentPos.x, currentPos.y, currentPos.z,
                        ModSounds.SWORD_CALL, SoundCategory.PLAYERS, 0.42f, 1.28f);
            }
            return;
        }

        if (subPhase == 2) {
            Vec3d toTarget = targetCenter.subtract(currentPos);
            double dist = toTarget.length();
            if (dist <= 1.45 || (currentPos.y <= target.getY() + 0.45 && phaseTicks >= 2)) {
                dealPatrolDamage(owner, world, target, this.baseDamage * 1.25f, false);
                world.playSound(null, targetCenter.x, targetCenter.y, targetCenter.z,
                        SoundEvents.ENTITY_PLAYER_ATTACK_CRIT, SoundCategory.PLAYERS, 0.65f, 1.22f);
                world.playSound(null, targetCenter.x, targetCenter.y, targetCenter.z,
                        SoundEvents.ENTITY_PLAYER_ATTACK_SWEEP, SoundCategory.PLAYERS, 0.40f, 0.92f);
                subPhase = 3;
                phaseTicks = 0;
                setVelocity(new Vec3d(0.0, 0.35, 0.0));
                this.velocityDirty = true;
                return;
            }
            Vec3d plungeVel = toTarget.normalize().multiply(1.95);
            setVelocity(plungeVel);
            setPosition(currentPos.add(plungeVel));
            this.velocityDirty = true;
            return;
        }

        Vec3d rebound = getVelocity().multiply(0.85);
        setVelocity(rebound);
        setPosition(currentPos.add(rebound));
        this.velocityDirty = true;
        if (phaseTicks >= 2) {
            finishStrike(owner, world);
        }
    }

    /**
     * 模组 4：三叠连刺 —— 飞剑依次拉开左高、右高、背后三处 3 格战位，连续三记大角度交叉贯刺并穿出残影。
     */
    private void tickTripleFlurry(ServerPlayerEntity owner, ServerWorld world, LivingEntity target) {
        Vec3d targetCenter = getTargetCenter(target);
        Vec3d currentPos = getPos();

        if (subPhase == 0) {
            Vec3d vantage = getFlurryVantage(targetCenter, flurryStep);
            Vec3d toVantage = vantage.subtract(currentPos);
            double dist = toVantage.length();
            if (dist <= 0.85 || phaseTicks >= 5) {
                subPhase = 1;
                phaseTicks = 0;
                this.dataTracker.set(BLADE_ROLL, (flurryStep == 0) ? 28.0f : (flurryStep == 1 ? -28.0f : 0.0f));
                return;
            }
            Vec3d moveVel = toVantage.normalize().multiply(Math.min(1.85, Math.max(1.0, dist)));
            setVelocity(moveVel);
            setPosition(currentPos.add(moveVel));
            this.velocityDirty = true;
            return;
        }

        if (subPhase == 1) {
            Vec3d toTarget = targetCenter.subtract(currentPos);
            double dist = toTarget.length();
            Vec3d dir = dist > 1.0e-4 ? toTarget.normalize() : anchorForward;

            if (dist <= 1.45 || phaseTicks >= 6) {
                dealPatrolDamage(owner, world, target, this.baseDamage * 0.48f, true);
                world.playSound(null, targetCenter.x, targetCenter.y, targetCenter.z,
                        SoundEvents.ENTITY_PLAYER_ATTACK_SWEEP, SoundCategory.PLAYERS, 0.45f, 1.45f + flurryStep * 0.18f);
                world.playSound(null, targetCenter.x, targetCenter.y, targetCenter.z,
                        ModSounds.SWORD_CALL, SoundCategory.PLAYERS, 0.28f, 1.75f + flurryStep * 0.14f);

                subPhase = 2;
                phaseTicks = 0;
                setVelocity(dir.multiply(1.65));
                this.velocityDirty = true;
                return;
            }

            Vec3d dashVel = dir.multiply(1.95);
            setVelocity(dashVel);
            setPosition(currentPos.add(dashVel));
            this.velocityDirty = true;
            return;
        }

        // 每次穿刺后继续穿透滑行 2 tick 拉开大交叉轨迹
        Vec3d passVel = getVelocity().multiply(0.90);
        setVelocity(passVel);
        setPosition(currentPos.add(passVel));
        this.velocityDirty = true;
        if (phaseTicks >= 2) {
            flurryStep++;
            phaseTicks = 0;
            if (flurryStep >= 3) {
                finishStrike(owner, world);
            } else {
                subPhase = 0;
            }
        }
    }

    private Vec3d getFlurryVantage(Vec3d targetCenter, int step) {
        return switch (step) {
            case 0 -> targetCenter.subtract(anchorRight.multiply(2.75)).subtract(anchorForward.multiply(1.35)).add(0.0, 1.35, 0.0);
            case 1 -> targetCenter.add(anchorRight.multiply(2.75)).subtract(anchorForward.multiply(1.05)).add(0.0, 0.95, 0.0);
            default -> targetCenter.add(anchorForward.multiply(2.75)).add(0.0, -0.15, 0.0);
        };
    }

    /**
     * 模组 5：凌空上挑 —— 剑柄沉至敌膝前，随后以剑柄为轴心由 -68° 暴烈上挥至 +82° 挑飞敌人。
     */
    private void tickUppercutLaunch(ServerPlayerEntity owner, ServerWorld world, LivingEntity target) {
        Vec3d targetCenter = getTargetCenter(target);
        Vec3d currentPos = getPos();
        float baseYawDeg = (float) (Math.atan2(anchorForward.z, anchorForward.x) * MathHelper.DEGREES_PER_RADIAN);

        if (subPhase == 0) {
            Vec3d lowHilt = target.getPos().subtract(anchorForward.multiply(1.30)).add(0.0, 0.35, 0.0);
            Vec3d toLow = lowHilt.subtract(currentPos);
            double dist = toLow.length();
            if (dist <= 0.75 || phaseTicks >= 6) {
                subPhase = 1;
                phaseTicks = 0;
                slashHitDone = false;
                this.dataTracker.set(SWING_MODE, true);
                this.dataTracker.set(SWING_YAW, baseYawDeg);
                this.dataTracker.set(SWING_PITCH, -68.0f);
                this.dataTracker.set(BLADE_ROLL, 18.0f * flankSign);
                world.playSound(null, currentPos.x, currentPos.y, currentPos.z,
                        ModSounds.SWORD_CALL, SoundCategory.PLAYERS, 0.38f, 1.55f);
                return;
            }
            Vec3d diveVel = toLow.normalize().multiply(Math.min(1.65, Math.max(0.95, dist)));
            setVelocity(diveVel);
            setPosition(currentPos.add(diveVel));
            this.velocityDirty = true;
            return;
        }

        if (subPhase == 1) {
            int riseDuration = 9;
            float t = MathHelper.clamp((float) phaseTicks / riseDuration, 0.0f, 1.0f);
            float eased = t * t * (3.0f - 2.0f * t);

            // 剑柄自膝前抬升至胸肩高度，剑身同步绕剑柄上撩 150°
            Vec3d hiltPos = target.getPos()
                    .subtract(anchorForward.multiply(1.30 - 0.35 * eased))
                    .add(0.0, 0.35 + 1.05 * eased, 0.0);
            setVelocity(hiltPos.subtract(currentPos));
            setPosition(hiltPos);
            this.velocityDirty = true;

            this.dataTracker.set(SWING_YAW, baseYawDeg + 14.0f * flankSign * eased);
            this.dataTracker.set(SWING_PITCH, -68.0f + 150.0f * eased);

            if (!slashHitDone && t >= 0.40f) {
                slashHitDone = true;
                dealPatrolDamage(owner, world, target, this.baseDamage * 1.12f, false);
                Vec3d curVel = target.getVelocity();
                target.setVelocity(
                        curVel.x * 0.35 + anchorForward.x * 0.14,
                        0.62,
                        curVel.z * 0.35 + anchorForward.z * 0.14
                );
                target.velocityModified = true;
                world.playSound(null, targetCenter.x, targetCenter.y, targetCenter.z,
                        SoundEvents.ENTITY_PLAYER_ATTACK_SWEEP, SoundCategory.PLAYERS, 0.65f, 1.58f);
                world.playSound(null, targetCenter.x, targetCenter.y, targetCenter.z,
                        ModSounds.SWORD_CALL, SoundCategory.PLAYERS, 0.35f, 1.85f);
            }

            if (phaseTicks >= riseDuration) {
                subPhase = 2;
                phaseTicks = 0;
                setVelocity(Vec3d.ZERO);
                this.velocityDirty = true;
            }
            return;
        }

        setVelocity(Vec3d.ZERO);
        this.velocityDirty = true;
        if (phaseTicks >= 2) {
            finishStrike(owner, world);
        }
    }

    private void dealPatrolDamage(
            ServerPlayerEntity owner,
            ServerWorld world,
            LivingEntity target,
            float amount,
            boolean resetInvuln
    ) {
        if (resetInvuln) {
            target.timeUntilRegen = 0;
            target.hurtTime = 0;
        }
        float modified = FiveElementsManager.modifyOutgoingDamage(owner, target, amount);
        FiveElementsManager.setPatrolStrikeContext(this.hostedSword);
        try {
            target.damage(world.getDamageSources().playerAttack(owner), modified);
        } finally {
            FiveElementsManager.clearPatrolStrikeContext();
        }
    }

    private static Vec3d getTargetCenter(LivingEntity target) {
        return new Vec3d(target.getX(), target.getBodyY(0.55), target.getZ());
    }

    private void recordSwingTipTrailPoints(double prevX, double prevY, double prevZ, double nextX, double nextY, double nextZ) {
        int subSteps = 3;
        for (int i = 1; i <= subSteps; i++) {
            float s = (float) i / subSteps;
            double hx = MathHelper.lerp(s, prevX, nextX);
            double hy = MathHelper.lerp(s, prevY, nextY);
            double hz = MathHelper.lerp(s, prevZ, nextZ);
            float yaw = MathHelper.lerp(s, prevClientSwingYaw, clientSwingYaw);
            float pitch = MathHelper.lerp(s, prevClientSwingPitch, clientSwingPitch);
            appendTrailPoint(computeBladeTipWorldPos(hx, hy, hz, yaw, pitch));
        }
    }

    private void recordClientTrailPoint() {
        appendTrailPoint(new Vec3d(getX(), getY() + 0.12, getZ()));
    }

    private void appendTrailPoint(Vec3d point) {
        if (clientTrailPoints.isEmpty() || clientTrailPoints.get(clientTrailPoints.size() - 1).squaredDistanceTo(point) > 0.008) {
            clientTrailPoints.add(point);
            while (clientTrailPoints.size() > MAX_TRAIL_POINTS) {
                clientTrailPoints.remove(0);
            }
        }
    }

    @Override
    protected void readCustomDataFromNbt(NbtCompound nbt) {
        if (nbt.containsUuid("Owner")) this.ownerUuid = nbt.getUuid("Owner");
        if (nbt.containsUuid("Target")) this.targetUuid = nbt.getUuid("Target");
        this.baseDamage = nbt.getFloat("Damage");
    }

    @Override
    protected void writeCustomDataToNbt(NbtCompound nbt) {
        if (ownerUuid != null) nbt.putUuid("Owner", ownerUuid);
        if (targetUuid != null) nbt.putUuid("Target", targetUuid);
        nbt.putFloat("Damage", baseDamage);
    }
}

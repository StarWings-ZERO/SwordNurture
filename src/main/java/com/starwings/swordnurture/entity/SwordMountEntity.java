package com.starwings.swordnurture.entity;

import com.starwings.swordnurture.component.SwordNurtureData;
import com.starwings.swordnurture.flight.SwordFlightManager;
import com.starwings.swordnurture.registry.ModComponents;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.MovementType;
import net.minecraft.entity.data.DataTracker;
import net.minecraft.entity.data.TrackedData;
import net.minecraft.entity.data.TrackedDataHandlerRegistry;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.fluid.Fluid;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.tag.TagKey;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.TeleportTarget;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * 「御剑」脚踏飞剑骑乘实体：
 * <ul>
 *     <li>支持原地悬空随视角同步转向、推力加速、Ctrl 高速疾驰、低阻力空气滑行与俯冲蓄势。</li>
 *     <li>严格沿 3D 剑身尾部生成尾流，区分常态御剑与疾驰破空尾流，并在收剑时令玩家继承当前飞剑速度。</li>
 *     <li>若同时领悟「火灵（element_fire）」，触发烈焰拖尾与俯冲落地火焰冲击波共鸣。</li>
 * </ul>
 */
public class SwordMountEntity extends Entity {
    private static final int MAX_TRAIL_POINTS = 28;

    private static final TrackedData<ItemStack> SWORD_STACK = DataTracker.registerData(
            SwordMountEntity.class,
            TrackedDataHandlerRegistry.ITEM_STACK
    );
    private static final TrackedData<Float> BLADE_PITCH = DataTracker.registerData(
            SwordMountEntity.class,
            TrackedDataHandlerRegistry.FLOAT
    );
    private static final TrackedData<Float> BANK_ROLL = DataTracker.registerData(
            SwordMountEntity.class,
            TrackedDataHandlerRegistry.FLOAT
    );
    private static final TrackedData<Boolean> FIERY_RESONANCE = DataTracker.registerData(
            SwordMountEntity.class,
            TrackedDataHandlerRegistry.BOOLEAN
    );
    private static final TrackedData<Float> DISPLAY_SPEED = DataTracker.registerData(
            SwordMountEntity.class,
            TrackedDataHandlerRegistry.FLOAT
    );

    private final List<Vec3d> clientTrailPoints = new ArrayList<>();

    // 客户端实时操控输入（由 SwordNurtureClient 注入）
    private float clientForward = 0.0f;
    private float clientSideways = 0.0f;
    private boolean clientJumping = false;
    private boolean clientDescending = false;
    private boolean clientSprinting = false;

    // 本地客户端专用平滑物理角与速度（防止服务端 DataTracker 回写覆盖）
    private boolean hasLocalAngles = false;
    private float localBladePitch = 0.0f;
    private float localBankRoll = 0.0f;
    private float localDisplaySpeed = 0.0f;
    private float prevDisplaySpeed = 0.0f;
    private double diveMomentumBonus = 0.0;

    // 远程客户端插值（供多人联机他人在旁观时平滑渲染）
    private int lerpSteps = 0;
    private double lerpX, lerpY, lerpZ;
    private double lerpYaw, lerpPitch;

    // 服务端状态与真实位移速度追踪（用于收剑时无缝继承飞剑速度）
    private UUID ownerUuid;
    private ItemStack hostedSword = ItemStack.EMPTY;
    private int flightAgeTicks = 0;
    private int airborneTicks = 0;
    private int shockwaveCooldown = 0;
    private boolean sprintingFlag = false;
    private boolean returnedHandled = false;

    private double lastTrackX, lastTrackY, lastTrackZ;
    private Vec3d lastObservedServerVel = Vec3d.ZERO;

    public float prevBladePitch = 0.0f;
    public float prevBankRoll = 0.0f;

    public SwordMountEntity(EntityType<? extends SwordMountEntity> type, World world) {
        super(type, world);
        this.setNoGravity(true);
    }

    public void initMount(ServerPlayerEntity owner, ItemStack swordStack, float initialYaw) {
        this.ownerUuid = owner.getUuid();
        this.hostedSword = swordStack.copy();
        this.returnedHandled = false;
        this.setYaw(initialYaw);
        this.prevYaw = initialYaw;
        this.lastTrackX = getX();
        this.lastTrackY = getY();
        this.lastTrackZ = getZ();
        this.lastObservedServerVel = Vec3d.ZERO;
        this.setSwordStack(this.hostedSword);
        refreshElementResonance();
    }

    public void refreshElementResonance() {
        SwordNurtureData data = this.hostedSword.get(ModComponents.SWORD_DATA);
        this.dataTracker.set(FIERY_RESONANCE, data != null && data.elementActive() && data.arts().contains("element_fire"));
    }

    public void setClientInputs(float forward, float sideways, boolean jumping, boolean descending, boolean sprinting) {
        this.clientForward = forward;
        this.clientSideways = sideways;
        this.clientJumping = jumping;
        this.clientDescending = descending;
        this.clientSprinting = sprinting;
    }

    @Override
    protected void initDataTracker(DataTracker.Builder builder) {
        builder.add(SWORD_STACK, ItemStack.EMPTY);
        builder.add(BLADE_PITCH, 0.0f);
        builder.add(BANK_ROLL, 0.0f);
        builder.add(FIERY_RESONANCE, false);
        builder.add(DISPLAY_SPEED, 0.0f);
    }

    public ItemStack getSwordStack() {
        return this.dataTracker.get(SWORD_STACK);
    }

    public void setSwordStack(ItemStack stack) {
        this.dataTracker.set(SWORD_STACK, stack == null ? ItemStack.EMPTY : stack.copy());
    }

    public float getBladePitch(float tickDelta) {
        float current = hasLocalAngles ? localBladePitch : this.dataTracker.get(BLADE_PITCH);
        return MathHelper.lerp(tickDelta, prevBladePitch, current);
    }

    public float getBankRoll(float tickDelta) {
        float current = hasLocalAngles ? localBankRoll : this.dataTracker.get(BANK_ROLL);
        return MathHelper.lerp(tickDelta, prevBankRoll, current);
    }

    public boolean hasFieryResonance() {
        return this.dataTracker.get(FIERY_RESONANCE);
    }

    public float getDisplaySpeed(float tickDelta) {
        float current = hasLocalAngles ? localDisplaySpeed : this.dataTracker.get(DISPLAY_SPEED);
        return MathHelper.lerp(tickDelta, prevDisplaySpeed, current);
    }

    private boolean clientElementStateInitialized = false;
    private boolean clientPrevElementActive = false;
    private long clientElementRevealStartNano = 0L;
    private static final long MOUNT_REVEAL_DURATION_NS = 950_000_000L;

    /**
     * 追踪御剑状态下脚下飞剑属性开启时的剑纹渐亮进度（0.0 -> 1.0，未在开启过渡中返回 -1.0f）。
     */
    public float getElementRevealProgress() {
        SwordNurtureData data = getSwordStack().get(ModComponents.SWORD_DATA);
        boolean active = data != null && data.isAwakened() && data.elementActive() && data.spiritEnergy() > 0;
        if (!clientElementStateInitialized) {
            clientElementStateInitialized = true;
            clientPrevElementActive = active;
            return -1.0f;
        }
        if (active && !clientPrevElementActive) {
            clientElementRevealStartNano = System.nanoTime();
        } else if (!active) {
            clientElementRevealStartNano = 0L;
        }
        clientPrevElementActive = active;

        if (clientElementRevealStartNano <= 0L) {
            return -1.0f;
        }
        double elapsed = (double) (System.nanoTime() - clientElementRevealStartNano) / (double) MOUNT_REVEAL_DURATION_NS;
        if (elapsed >= 1.0) {
            clientElementRevealStartNano = 0L;
            return -1.0f;
        }
        float t = MathHelper.clamp((float) elapsed, 0.0f, 1.0f);
        return t * t * (3.0f - 2.0f * t);
    }

    public List<Vec3d> getClientTrailPoints() {
        return Collections.unmodifiableList(clientTrailPoints);
    }

    public UUID getOwnerUuid() {
        return ownerUuid;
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

    public void clearHostedSword() {
        this.hostedSword = ItemStack.EMPTY;
        this.setSwordStack(ItemStack.EMPTY);
    }

    @Override
    public boolean canUsePortals(boolean allowVehicles) {
        return false;
    }

    @Override
    public boolean canTeleportBetween(World from, World to) {
        return false;
    }

    @Override
    public Entity teleportTo(TeleportTarget teleportTarget) {
        // 禁止骑乘飞剑直接跨维度克隆传送：若触发传送则先安全收剑再结束，杜绝复制一把剑
        if (getWorld() instanceof ServerWorld && !this.returnedHandled) {
            LivingEntity controller = getControllingPassenger();
            if (controller instanceof ServerPlayerEntity player) {
                SwordFlightManager.forceDismountAndReturn(player, this, false);
            } else {
                SwordFlightManager.onMountOrphaned((ServerWorld) getWorld(), this, false);
                discard();
            }
        }
        return null;
    }

    public Vec3d getInheritedServerVelocity() {
        return lastObservedServerVel;
    }

    /**
     * 计算飞剑 3D 剑柄尾部相对实体原点 {@code getPos()} 的偏移坐标（严格跟随渲染器 1.55x 缩放、悬停起伏、偏航与俯仰角）。
     */
    public Vec3d getTailOffset(float tickDelta) {
        float yawDeg = MathHelper.lerpAngleDegrees(tickDelta, this.prevYaw, this.getYaw());
        float pitchDeg = getBladePitch(tickDelta);
        float hoverBob = MathHelper.sin((this.age + tickDelta) * 0.14f) * 0.025f;
        float yawRad = yawDeg * MathHelper.RADIANS_PER_DEGREE;
        float pitchRad = pitchDeg * MathHelper.RADIANS_PER_DEGREE;
        float cosPitch = MathHelper.cos(pitchRad);
        float sinPitch = MathHelper.sin(pitchRad);
        double tailDist = 0.94;
        return new Vec3d(
                MathHelper.sin(yawRad) * cosPitch * tailDist,
                0.06 + hoverBob - sinPitch * tailDist,
                -MathHelper.cos(yawRad) * cosPitch * tailDist
        );
    }

    @Override
    public LivingEntity getControllingPassenger() {
        return getFirstPassenger() instanceof LivingEntity living ? living : null;
    }

    @Override
    protected void updatePassengerPosition(Entity passenger, PositionUpdater positionUpdater) {
        positionUpdater.accept(passenger, this.getX(), this.getY() + 0.11, this.getZ());
    }

    @Override
    public boolean shouldSave() {
        return false;
    }

    @Override
    public boolean shouldRender(double distance) {
        return distance < 160.0 * 160.0;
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
    public boolean isPushedByFluids() {
        return false;
    }

    @Override
    public boolean updateMovementInFluid(TagKey<Fluid> tag, double speed) {
        return false;
    }

    @Override
    public void updateTrackedPositionAndAngles(double x, double y, double z, float yaw, float pitch, int interpolationSteps) {
        this.lerpX = x;
        this.lerpY = y;
        this.lerpZ = z;
        this.lerpYaw = yaw;
        this.lerpPitch = pitch;
        this.lerpSteps = 4;
    }

    @Override
    public void tick() {
        super.tick();
        this.prevYaw = this.getYaw();
        this.prevBladePitch = hasLocalAngles ? localBladePitch : this.dataTracker.get(BLADE_PITCH);
        this.prevBankRoll = hasLocalAngles ? localBankRoll : this.dataTracker.get(BANK_ROLL);
        this.prevDisplaySpeed = hasLocalAngles ? localDisplaySpeed : this.dataTracker.get(DISPLAY_SPEED);

        World world = getWorld();
        LivingEntity controller = getControllingPassenger();

        if (world.isClient) {
            if (this.isLogicalSideForUpdatingMovement() && controller instanceof PlayerEntity player) {
                tickLocalFlight(player);
            } else {
                this.hasLocalAngles = false;
                tickRemoteInterpolation();
            }
            recordClientTrailPoint();
            float speedRatio = MathHelper.clamp(getDisplaySpeed(1.0f) / 1.75f, 0.0f, 1.0f);
            if (hasFieryResonance() && speedRatio > 0.12f) {
                if (speedRatio > 0.65f || random.nextFloat() < speedRatio * 0.7f) {
                    Vec3d tailPos = getPos().add(getTailOffset(1.0f));
                    int count = speedRatio > 0.75f ? 2 : 1;
                    for (int i = 0; i < count; i++) {
                        world.addParticle(
                                ParticleTypes.FLAME,
                                tailPos.x + (random.nextDouble() - 0.5) * 0.12,
                                tailPos.y + (random.nextDouble() - 0.5) * 0.08,
                                tailPos.z + (random.nextDouble() - 0.5) * 0.12,
                                0.0, 0.01, 0.0
                        );
                    }
                }
            }
            return;
        }

        // 服务端逻辑
        if (!(controller instanceof ServerPlayerEntity player) || !player.isAlive()) {
            if (!returnedHandled) {
                SwordFlightManager.onMountOrphaned((ServerWorld) world, this, false);
            }
            discard();
            return;
        }

        // 若御剑穿过下界/末地等传送门，提前自动收剑再进传送门，防止跨维克隆或卡住
        if ((player.portalManager != null && player.portalManager.isInPortal())
                || (this.portalManager != null && this.portalManager.isInPortal())) {
            SwordFlightManager.forceDismountAndReturn(player, this, false);
            return;
        }

        player.fallDistance = 0.0f;
        this.flightAgeTicks++;
        if (this.shockwaveCooldown > 0) {
            this.shockwaveCooldown--;
        }

        if (!this.isOnGround() && !this.verticalCollision) {
            this.airborneTicks++;
        } else {
            if (this.hasFieryResonance() && this.airborneTicks >= 10 && this.shockwaveCooldown <= 0) {
                SwordNurtureData data = this.hostedSword.get(ModComponents.SWORD_DATA);
                int realm = data != null ? data.realm() : 2;
                SwordFlightManager.triggerFireShockwave((ServerWorld) world, player, getPos(), realm);
                this.shockwaveCooldown = 80;
            }
            this.airborneTicks = 0;
        }

        // 追踪服务端真实位移向量（供收剑时准确传递给玩家，并同步旁观客户端）
        double dx = this.getX() - this.lastTrackX;
        double dy = this.getY() - this.lastTrackY;
        double dz = this.getZ() - this.lastTrackZ;
        this.lastTrackX = this.getX();
        this.lastTrackY = this.getY();
        this.lastTrackZ = this.getZ();
        Vec3d observed = new Vec3d(dx, dy, dz);
        if (observed.lengthSquared() > 1.0e-5) {
            this.lastObservedServerVel = observed;
        } else {
            this.lastObservedServerVel = this.lastObservedServerVel.multiply(0.5);
        }

        float dyaw = MathHelper.wrapDegrees(this.getYaw() - this.prevYaw);
        float serverPitch = (float) MathHelper.clamp(dy * 42.0, -36.0, 32.0);
        float serverRoll = MathHelper.clamp(dyaw * 4.5f, -34.0f, 34.0f);
        this.dataTracker.set(BLADE_PITCH, MathHelper.lerp(0.3f, this.dataTracker.get(BLADE_PITCH), serverPitch));
        this.dataTracker.set(BANK_ROLL, MathHelper.lerp(0.3f, this.dataTracker.get(BANK_ROLL), serverRoll));

        double horizSpeed = Math.sqrt(dx * dx + dz * dz);
        this.sprintingFlag = player.isSprinting() || horizSpeed > 1.25;
        this.dataTracker.set(DISPLAY_SPEED, (float) observed.length());

        if (this.flightAgeTicks % 20 == 0) {
            drainSpiritEnergyPerSecond(player);
        }
    }

    private void tickLocalFlight(PlayerEntity player) {
        this.hasLocalAngles = true;

        SwordNurtureData data = getSwordStack().get(ModComponents.SWORD_DATA);
        int realm = data != null ? data.realm() : 2;
        double baseSpeed = 0.58 + realm * 0.12;
        if (data != null && "灵动".equals(data.temperament())) {
            baseSpeed *= 1.15;
        }
        // 按住奔跑键大幅提升御剑疾驰最大移速（1.85 倍）
        if (clientSprinting) {
            baseSpeed *= 1.85;
        }

        Vec3d look = player.getRotationVec(1.0f);
        Vec3d horizLook = new Vec3d(look.x, 0.0, look.z);
        if (horizLook.lengthSquared() < 1.0e-4) {
            float yawRad = player.getYaw() * MathHelper.RADIANS_PER_DEGREE;
            horizLook = new Vec3d(-MathHelper.sin(yawRad), 0.0, MathHelper.cos(yawRad));
        } else {
            horizLook = horizLook.normalize();
        }
        Vec3d horizRight = new Vec3d(-horizLook.z, 0.0, horizLook.x);

        // 俯冲蓄势：向下俯冲积累动能，抬头爬升时平缓释放延续
        if (Math.abs(clientForward) > 0.05f && look.y < -0.15) {
            diveMomentumBonus = Math.min(0.35, diveMomentumBonus + (-look.y) * 0.025);
        } else {
            diveMomentumBonus *= 0.94;
        }
        double effectiveSpeed = baseSpeed * (1.0 + diveMomentumBonus);

        boolean hasMoveInput = Math.abs(clientForward) > 0.05f || Math.abs(clientSideways) > 0.05f || clientJumping || clientDescending;
        Vec3d targetVel = Vec3d.ZERO;
        if (Math.abs(clientForward) > 0.05f) {
            targetVel = targetVel.add(look.multiply(clientForward * effectiveSpeed));
        }
        if (Math.abs(clientSideways) > 0.05f) {
            targetVel = targetVel.add(horizRight.multiply(-clientSideways * effectiveSpeed * 0.68));
        }
        if (clientJumping) {
            targetVel = targetVel.add(0.0, effectiveSpeed * 0.55, 0.0);
        }
        if (clientDescending) {
            targetVel = targetVel.add(0.0, -effectiveSpeed * 0.55, 0.0);
        }

        // 真实移动惯性：渐进推力加速 + 松键低阻力空气滑行
        Vec3d vel = getVelocity();
        if (hasMoveInput) {
            double accel = clientSprinting ? 0.14 : 0.095;
            vel = vel.lerp(targetVel, accel);
        } else {
            vel = new Vec3d(vel.x * 0.945, vel.y * 0.88, vel.z * 0.945);
            if (vel.lengthSquared() < 1.0e-5) {
                vel = Vec3d.ZERO;
            }
        }

        setVelocity(vel);
        move(MovementType.SELF, vel);

        // 原地悬空或飞行时，剑与人物均随视角同步平滑转向
        float nextYaw = MathHelper.lerpAngleDegrees(0.28f, getYaw(), player.getYaw());
        float yawDelta = MathHelper.wrapDegrees(nextYaw - getYaw());
        setYaw(nextYaw);
        player.setBodyYaw(nextYaw);

        // 清晰可见的上下俯仰与左右压弯倾斜
        float lookPitchHint = Math.abs(clientForward) > 0.05f ? (float) (look.y * clientForward * 24.0) : 0.0f;
        float targetPitch = MathHelper.clamp((float) (vel.y * 42.0) + lookPitchHint * 0.45f, -36.0f, 32.0f);
        float targetRoll = MathHelper.clamp(-clientSideways * 24.0f + yawDelta * 5.2f, -34.0f, 34.0f);

        this.localBladePitch = MathHelper.lerp(0.25f, this.localBladePitch, targetPitch);
        this.localBankRoll = MathHelper.lerp(0.26f, this.localBankRoll, targetRoll);
        this.localDisplaySpeed = MathHelper.lerp(0.25f, this.localDisplaySpeed, (float) vel.length());

        player.fallDistance = 0.0f;
    }

    private void tickRemoteInterpolation() {
        if (this.lerpSteps > 0) {
            double nx = getX() + (lerpX - getX()) / lerpSteps;
            double ny = getY() + (lerpY - getY()) / lerpSteps;
            double nz = getZ() + (lerpZ - getZ()) / lerpSteps;
            double dyaw = MathHelper.wrapDegrees(lerpYaw - getYaw());
            setYaw((float) (getYaw() + dyaw / lerpSteps));
            setPosition(nx, ny, nz);
            lerpSteps--;
        }
    }

    private void drainSpiritEnergyPerSecond(ServerPlayerEntity player) {
        SwordNurtureData data = this.hostedSword.get(ModComponents.SWORD_DATA);
        if (data == null || !data.isAwakened()) {
            SwordFlightManager.forceDismountAndReturn(player, this, false);
            return;
        }

        int cost = this.sprintingFlag ? 5 : 3;
        boolean waterActive = data.elementActive() && data.arts().contains("element_water");
        if ("通玄".equals(data.temperament()) || waterActive) {
            cost = Math.max(1, Math.round(cost * 0.8f));
        }

        SwordNurtureData updated = data.withAddedSpiritEnergy(-cost);
        this.hostedSword.set(ModComponents.SWORD_DATA, updated);
        this.setSwordStack(this.hostedSword);

        if (updated.spiritEnergy() <= 0) {
            SwordFlightManager.forceDismountAndReturn(player, this, true);
            return;
        }
        // 御剑灵力实时变化由客户端 SwordCombatHud 灵力水墨条接管，不再刷屏 ActionBar
    }

    @Override
    protected void removePassenger(Entity passenger) {
        Vec3d launchVel = getWorld().isClient ? this.getVelocity() : this.lastObservedServerVel;
        super.removePassenger(passenger);

        if (getWorld().isClient) {
            // 客户端立刻继承收剑瞬间的飞剑速度，无缝抛物飞出
            if (passenger instanceof PlayerEntity p && p.isMainPlayer() && launchVel.lengthSquared() > 1.0e-5) {
                p.setVelocity(launchVel);
            }
            return;
        }

        if (!returnedHandled && passenger instanceof ServerPlayerEntity player) {
            SwordFlightManager.handlePassengerDismount(player, this, false, launchVel);
        }
    }

    private void recordClientTrailPoint() {
        // 记录上一 tick 末（tickDelta=0）的剑尾位置，渲染期再平滑衔接至当前插值剑尾，避免高速飞行时尾流超前穿入剑身
        Vec3d point = new Vec3d(this.prevX, this.prevY, this.prevZ).add(getTailOffset(0.0f));
        if (clientTrailPoints.isEmpty() || clientTrailPoints.get(clientTrailPoints.size() - 1).squaredDistanceTo(point) > 0.008) {
            clientTrailPoints.add(point);
            while (clientTrailPoints.size() > MAX_TRAIL_POINTS) {
                clientTrailPoints.remove(0);
            }
        }
    }

    public Vec3d getForwardHorizVec() {
        float rad = getYaw() * MathHelper.RADIANS_PER_DEGREE;
        return new Vec3d(-MathHelper.sin(rad), 0.0, MathHelper.cos(rad));
    }

    @Override
    protected void readCustomDataFromNbt(NbtCompound nbt) {
        if (nbt.containsUuid("Owner")) {
            this.ownerUuid = nbt.getUuid("Owner");
        }
        this.returnedHandled = nbt.getBoolean("ReturnedHandled");
        if (!this.returnedHandled && nbt.contains("SwordStack")) {
            this.hostedSword = ItemStack.fromNbt(getRegistryManager(), nbt.getCompound("SwordStack")).orElse(ItemStack.EMPTY);
            setSwordStack(this.hostedSword);
        } else {
            this.hostedSword = ItemStack.EMPTY;
            setSwordStack(ItemStack.EMPTY);
        }
    }

    @Override
    protected void writeCustomDataToNbt(NbtCompound nbt) {
        if (ownerUuid != null) {
            nbt.putUuid("Owner", ownerUuid);
        }
        nbt.putBoolean("ReturnedHandled", returnedHandled);
        if (!returnedHandled && !hostedSword.isEmpty()) {
            nbt.put("SwordStack", hostedSword.encode(getRegistryManager()));
        }
    }
}

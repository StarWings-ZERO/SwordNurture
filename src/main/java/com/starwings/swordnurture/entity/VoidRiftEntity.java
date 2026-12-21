package com.starwings.swordnurture.entity;

import com.starwings.swordnurture.combat.VoidWalkManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.data.DataTracker;
import net.minecraft.entity.data.TrackedData;
import net.minecraft.entity.data.TrackedDataHandlerRegistry;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.Box;
import net.minecraft.world.World;

import java.util.UUID;

/**
 * 「斩破虚空」空间裂隙实体：
 * <ul>
 *     <li>入口裂隙：施法玩家挥剑在身前斩开，持续 6 秒，施法者步入裂隙后进入「虚空行走」状态，裂隙随之愈合。</li>
 *     <li>出口/返送裂隙：脱离虚空或「剑来·破界」强行返送时斩开的裂隙，仅作视觉呈现后迅速愈合。</li>
 * </ul>
 */
public class VoidRiftEntity extends Entity {
    public static final int OPEN_DURATION_TICKS = 6;
    public static final int DEFAULT_ENTRY_LIFETIME = 120; // 6 秒
    public static final int DEFAULT_EXIT_LIFETIME = 32;   // 1.6 秒
    public static final int CLOSE_DURATION_TICKS = 12;

    private static final TrackedData<Float> FACING_YAW = DataTracker.registerData(
            VoidRiftEntity.class,
            TrackedDataHandlerRegistry.FLOAT
    );
    private static final TrackedData<Integer> LIFETIME_TICKS = DataTracker.registerData(
            VoidRiftEntity.class,
            TrackedDataHandlerRegistry.INTEGER
    );
    private static final TrackedData<Boolean> EXIT_RIFT = DataTracker.registerData(
            VoidRiftEntity.class,
            TrackedDataHandlerRegistry.BOOLEAN
    );

    private UUID ownerUuid;
    private UUID swordId;
    private boolean consumed = false;

    public VoidRiftEntity(EntityType<? extends VoidRiftEntity> type, World world) {
        super(type, world);
        this.noClip = true;
        this.setNoGravity(true);
    }

    public void initEntryRift(UUID ownerUuid, UUID swordId, float facingYaw) {
        this.ownerUuid = ownerUuid;
        this.swordId = swordId;
        this.consumed = false;
        this.dataTracker.set(FACING_YAW, facingYaw);
        this.dataTracker.set(LIFETIME_TICKS, DEFAULT_ENTRY_LIFETIME);
        this.dataTracker.set(EXIT_RIFT, false);
    }

    public void initExitRift(float facingYaw) {
        this.ownerUuid = null;
        this.swordId = null;
        this.consumed = true;
        this.dataTracker.set(FACING_YAW, facingYaw);
        this.dataTracker.set(LIFETIME_TICKS, DEFAULT_EXIT_LIFETIME);
        this.dataTracker.set(EXIT_RIFT, true);
    }

    public UUID getOwnerUuid() {
        return ownerUuid;
    }

    public UUID getSwordId() {
        return swordId;
    }

    public float getFacingYaw() {
        return this.dataTracker.get(FACING_YAW);
    }

    public int getLifetimeTicks() {
        return this.dataTracker.get(LIFETIME_TICKS);
    }

    public boolean isExitRift() {
        return this.dataTracker.get(EXIT_RIFT);
    }

    public void beginClosingSoon() {
        this.consumed = true;
        int targetEnd = this.age + CLOSE_DURATION_TICKS;
        if (targetEnd < getLifetimeTicks()) {
            this.dataTracker.set(LIFETIME_TICKS, targetEnd);
        }
    }

    /**
     * 计算裂缝张开程度 [0, 1]，用于平滑撕裂与愈合动画。
     */
    public float getOpenProgress(float tickDelta) {
        float t = this.age + tickDelta;
        int total = Math.max(OPEN_DURATION_TICKS + CLOSE_DURATION_TICKS, getLifetimeTicks());
        int closeStart = total - CLOSE_DURATION_TICKS;
        if (t < OPEN_DURATION_TICKS) {
            float p = Math.max(0.0f, t / OPEN_DURATION_TICKS);
            return 1.0f - (1.0f - p) * (1.0f - p) * (1.0f - p);
        }
        if (t <= closeStart) {
            return 1.0f;
        }
        float p = Math.min(1.0f, (t - closeStart) / (float) CLOSE_DURATION_TICKS);
        return (1.0f - p) * (1.0f - p);
    }

    @Override
    protected void initDataTracker(DataTracker.Builder builder) {
        builder.add(FACING_YAW, 0.0f);
        builder.add(LIFETIME_TICKS, DEFAULT_ENTRY_LIFETIME);
        builder.add(EXIT_RIFT, false);
    }

    @Override
    public boolean shouldRender(double distance) {
        return distance < 128.0 * 128.0;
    }

    @Override
    public boolean shouldSave() {
        return false;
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
    public void tick() {
        super.tick();
        World world = getWorld();

        if (world.isClient) {
            if (this.age % 2 == 0) {
                double ox = (this.random.nextDouble() - 0.5) * 0.9;
                double oy = this.random.nextDouble() * 2.5 + 0.15;
                double oz = (this.random.nextDouble() - 0.5) * 0.9;
                world.addParticle(
                        ParticleTypes.PORTAL,
                        getX() + ox, getY() + oy, getZ() + oz,
                        -ox * 0.12, (1.4 - oy) * 0.05, -oz * 0.12
                );
            }
            return;
        }

        if (this.age >= getLifetimeTicks()) {
            discard();
            return;
        }

        if (!consumed && !isExitRift() && ownerUuid != null && this.age >= OPEN_DURATION_TICKS
                && world instanceof ServerWorld serverWorld) {
            Entity entity = serverWorld.getEntity(ownerUuid);
            if (entity instanceof ServerPlayerEntity owner && owner.isAlive() && !VoidWalkManager.isVoidWalking(owner)) {
                Box entryBox = getBoundingBox().expand(0.35, 0.2, 0.35);
                if (owner.getBoundingBox().intersects(entryBox)) {
                    if (VoidWalkManager.enterVoidWalk(owner, this)) {
                        beginClosingSoon();
                    }
                }
            }
        }
    }

    @Override
    protected void readCustomDataFromNbt(NbtCompound nbt) {
        if (nbt.contains("FacingYaw")) {
            this.dataTracker.set(FACING_YAW, nbt.getFloat("FacingYaw"));
        }
        if (nbt.contains("Lifetime")) {
            this.dataTracker.set(LIFETIME_TICKS, nbt.getInt("Lifetime"));
        }
        if (nbt.contains("ExitRift")) {
            this.dataTracker.set(EXIT_RIFT, nbt.getBoolean("ExitRift"));
        }
    }

    @Override
    protected void writeCustomDataToNbt(NbtCompound nbt) {
        nbt.putFloat("FacingYaw", getFacingYaw());
        nbt.putInt("Lifetime", getLifetimeTicks());
        nbt.putBoolean("ExitRift", isExitRift());
    }
}

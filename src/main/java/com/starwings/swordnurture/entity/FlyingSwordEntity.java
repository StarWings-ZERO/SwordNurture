package com.starwings.swordnurture.entity;

import com.starwings.swordnurture.recall.SwordRecallManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.data.DataTracker;
import net.minecraft.entity.data.TrackedData;
import net.minecraft.entity.data.TrackedDataHandlerRegistry;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * 「剑来 / 剑归」飞剑实体：拥有真实 3D 剑身渲染，无重力且穿墙飞行（不旋转，带白色飞行轨迹线）。
 * 持久性由 {@link com.starwings.swordnurture.state.SwordAltarIndexState} 统一托管，
 * 因此实体自身不保存进区块 NBT（{@code shouldSave() == false}），避免重载或跨区造成重复/丢剑。
 */
public class FlyingSwordEntity extends Entity {
    private static final int MAX_TRAIL_POINTS = 18;

    private static final TrackedData<ItemStack> SWORD_STACK = DataTracker.registerData(
            FlyingSwordEntity.class,
            TrackedDataHandlerRegistry.ITEM_STACK
    );

    // 仅在客户端维护，用于渲染白色剑意飞行轨迹线
    private final List<Vec3d> clientTrailPoints = new ArrayList<>();

    private UUID targetPlayerUuid;
    private UUID swordId;
    private boolean returnFlight = false;
    private Vec3d fixedTargetPos = Vec3d.ZERO;
    private double minFlightSpeed = 0.35;
    private int totalFlightTicks = 40;
    private int remainingTicks = 40;

    public FlyingSwordEntity(EntityType<? extends FlyingSwordEntity> type, World world) {
        super(type, world);
        this.noClip = true;
        this.setNoGravity(true);
    }

    public void initFlight(UUID targetPlayerUuid, UUID swordId, ItemStack swordStack, int totalFlightTicks, int remainingTicks) {
        initFlight(targetPlayerUuid, swordId, swordStack, totalFlightTicks, remainingTicks, 0.35);
    }

    public void initFlight(
            UUID targetPlayerUuid,
            UUID swordId,
            ItemStack swordStack,
            int totalFlightTicks,
            int remainingTicks,
            double minSpeed
    ) {
        this.returnFlight = false;
        this.targetPlayerUuid = targetPlayerUuid;
        this.swordId = swordId;
        this.minFlightSpeed = Math.max(0.35, minSpeed);
        this.totalFlightTicks = Math.max(1, totalFlightTicks);
        this.remainingTicks = Math.max(1, remainingTicks);
        setSwordStack(swordStack.copy());
    }

    public void initReturnFlight(
            UUID swordId,
            ItemStack swordStack,
            Vec3d fixedTargetPos,
            int totalFlightTicks,
            int remainingTicks,
            double minSpeed
    ) {
        this.returnFlight = true;
        this.targetPlayerUuid = null;
        this.swordId = swordId;
        this.fixedTargetPos = fixedTargetPos;
        this.minFlightSpeed = Math.max(0.25, minSpeed);
        this.totalFlightTicks = Math.max(1, totalFlightTicks);
        this.remainingTicks = Math.max(1, remainingTicks);
        setSwordStack(swordStack.copy());
    }

    @Override
    protected void initDataTracker(DataTracker.Builder builder) {
        builder.add(SWORD_STACK, ItemStack.EMPTY);
    }

    public ItemStack getSwordStack() {
        return this.dataTracker.get(SWORD_STACK);
    }

    public void setSwordStack(ItemStack stack) {
        this.dataTracker.set(SWORD_STACK, stack == null ? ItemStack.EMPTY : stack.copy());
    }

    public List<Vec3d> getClientTrailPoints() {
        return Collections.unmodifiableList(clientTrailPoints);
    }

    public UUID getTargetPlayerUuid() {
        return targetPlayerUuid;
    }

    public UUID getSwordId() {
        return swordId;
    }

    @Override
    public boolean shouldRender(double distance) {
        return distance < 160.0 * 160.0;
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
            recordClientTrailPoint();
            Vec3d vel = getVelocity();
            setPosition(getX() + vel.x, getY() + vel.y, getZ() + vel.z);
            return;
        }

        MinecraftServer server = world.getServer();
        if (server == null || swordId == null || (!returnFlight && targetPlayerUuid == null)) {
            discard();
            return;
        }

        Vec3d targetPos;
        if (returnFlight) {
            targetPos = fixedTargetPos;
        } else {
            ServerPlayerEntity target = server.getPlayerManager().getPlayer(targetPlayerUuid);
            if (target == null || !target.isAlive() || target.getWorld() != world) {
                SwordRecallManager.handleMissingTargetDuringEntityFlight(server, swordId, targetPlayerUuid, getSwordStack());
                discard();
                return;
            }
            targetPos = target.getPos().add(0.0, target.getStandingEyeHeight() * 0.72, 0.0);
        }

        Vec3d currentPos = getPos();
        Vec3d toTarget = targetPos.subtract(currentPos);
        double dist = toTarget.length();
        double arrivalThreshold = returnFlight ? 0.75 : 1.35;

        if (dist <= arrivalThreshold || remainingTicks <= 1) {
            if (returnFlight) {
                SwordRecallManager.onReturnVisualArrived(server, swordId, getSwordStack());
            } else {
                ServerPlayerEntity target = server.getPlayerManager().getPlayer(targetPlayerUuid);
                if (target != null) {
                    SwordRecallManager.onFlyingSwordArrived(server, target, swordId, getSwordStack());
                }
            }
            discard();
            return;
        }

        double speed = Math.max(minFlightSpeed, Math.min(3.5, dist / Math.max(1, remainingTicks)));
        Vec3d nextVel = toTarget.normalize().multiply(speed);
        if (remainingTicks > 6 && dist > 6.0) {
            double lift = Math.min(0.22, dist * 0.008);
            nextVel = nextVel.add(0.0, lift, 0.0);
        }

        setVelocity(nextVel);
        setPosition(currentPos.x + nextVel.x, currentPos.y + nextVel.y, currentPos.z + nextVel.z);
        this.velocityDirty = true;
        this.remainingTicks--;
    }

    private void recordClientTrailPoint() {
        Vec3d point = new Vec3d(getX(), getY() + 0.25, getZ());
        if (clientTrailPoints.isEmpty() || clientTrailPoints.get(clientTrailPoints.size() - 1).squaredDistanceTo(point) > 0.01) {
            clientTrailPoints.add(point);
            while (clientTrailPoints.size() > MAX_TRAIL_POINTS) {
                clientTrailPoints.remove(0);
            }
        }
    }

    @Override
    protected void readCustomDataFromNbt(NbtCompound nbt) {
        if (nbt.containsUuid("TargetPlayer")) {
            this.targetPlayerUuid = nbt.getUuid("TargetPlayer");
        }
        if (nbt.containsUuid("SwordId")) {
            this.swordId = nbt.getUuid("SwordId");
        }
        this.returnFlight = nbt.getBoolean("ReturnFlight");
        this.totalFlightTicks = nbt.getInt("TotalFlightTicks");
        this.remainingTicks = nbt.getInt("RemainingTicks");
        if (nbt.contains("SwordStack")) {
            ItemStack.fromNbt(getRegistryManager(), nbt.getCompound("SwordStack"))
                    .ifPresent(this::setSwordStack);
        }
    }

    @Override
    protected void writeCustomDataToNbt(NbtCompound nbt) {
        if (targetPlayerUuid != null) {
            nbt.putUuid("TargetPlayer", targetPlayerUuid);
        }
        if (swordId != null) {
            nbt.putUuid("SwordId", swordId);
        }
        nbt.putBoolean("ReturnFlight", returnFlight);
        nbt.putInt("TotalFlightTicks", totalFlightTicks);
        nbt.putInt("RemainingTicks", remainingTicks);
        ItemStack stack = getSwordStack();
        if (!stack.isEmpty()) {
            nbt.put("SwordStack", stack.encode(getRegistryManager()));
        }
    }
}

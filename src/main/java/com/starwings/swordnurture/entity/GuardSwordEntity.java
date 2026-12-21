package com.starwings.swordnurture.entity;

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

import java.util.UUID;

/**
 * 「护主」格挡灵剑实体：受敌方攻击时自动从剑主身侧掠出并横剑挡于来袭方向，
 * 格挡后短暂悬停并消散，纯防御不造成任何反击伤害。
 */
public class GuardSwordEntity extends Entity {
    public static final int LIFETIME_TICKS = 13;

    private static final TrackedData<ItemStack> SWORD_STACK = DataTracker.registerData(
            GuardSwordEntity.class,
            TrackedDataHandlerRegistry.ITEM_STACK
    );
    private static final TrackedData<Float> GUARD_YAW = DataTracker.registerData(
            GuardSwordEntity.class,
            TrackedDataHandlerRegistry.FLOAT
    );
    private static final TrackedData<Float> PARRY_SIDE = DataTracker.registerData(
            GuardSwordEntity.class,
            TrackedDataHandlerRegistry.FLOAT
    );

    private UUID ownerUuid;
    private Vec3d guardOffset = Vec3d.ZERO;

    public GuardSwordEntity(EntityType<? extends GuardSwordEntity> type, World world) {
        super(type, world);
        this.noClip = true;
        this.setNoGravity(true);
    }

    public void initGuard(
            ServerPlayerEntity owner,
            ItemStack swordStack,
            float guardYaw,
            float parrySide,
            Vec3d guardOffset
    ) {
        this.ownerUuid = owner.getUuid();
        this.guardOffset = guardOffset;
        this.dataTracker.set(SWORD_STACK, swordStack == null ? ItemStack.EMPTY : swordStack.copy());
        this.dataTracker.set(GUARD_YAW, guardYaw);
        this.dataTracker.set(PARRY_SIDE, parrySide >= 0.0f ? 1.0f : -1.0f);
    }

    @Override
    protected void initDataTracker(DataTracker.Builder builder) {
        builder.add(SWORD_STACK, ItemStack.EMPTY);
        builder.add(GUARD_YAW, 0.0f);
        builder.add(PARRY_SIDE, 1.0f);
    }

    public ItemStack getSwordStack() {
        return this.dataTracker.get(SWORD_STACK);
    }

    public float getGuardYaw() {
        return this.dataTracker.get(GUARD_YAW);
    }

    public float getParrySide() {
        return this.dataTracker.get(PARRY_SIDE);
    }

    @Override
    public boolean shouldSave() {
        return false;
    }

    @Override
    public boolean shouldRender(double distance) {
        return distance < 96.0 * 96.0;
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
            return;
        }

        if (this.age >= LIFETIME_TICKS) {
            discard();
            return;
        }

        MinecraftServer server = world.getServer();
        if (server != null && ownerUuid != null) {
            ServerPlayerEntity owner = server.getPlayerManager().getPlayer(ownerUuid);
            if (owner != null && owner.isAlive() && owner.getWorld() == world) {
                Vec3d targetPos = owner.getPos().add(guardOffset);
                setPosition(targetPos);
            }
        }
    }

    @Override
    protected void readCustomDataFromNbt(NbtCompound nbt) {
        if (nbt.containsUuid("Owner")) {
            this.ownerUuid = nbt.getUuid("Owner");
        }
        if (nbt.contains("SwordStack")) {
            this.dataTracker.set(SWORD_STACK, ItemStack.fromNbt(getRegistryManager(), nbt.getCompound("SwordStack")).orElse(ItemStack.EMPTY));
        }
        this.dataTracker.set(GUARD_YAW, nbt.getFloat("GuardYaw"));
        this.dataTracker.set(PARRY_SIDE, nbt.getFloat("ParrySide"));
    }

    @Override
    protected void writeCustomDataToNbt(NbtCompound nbt) {
        if (ownerUuid != null) {
            nbt.putUuid("Owner", ownerUuid);
        }
        ItemStack stack = getSwordStack();
        if (!stack.isEmpty()) {
            nbt.put("SwordStack", stack.encode(getRegistryManager()));
        }
        nbt.putFloat("GuardYaw", getGuardYaw());
        nbt.putFloat("ParrySide", getParrySide());
    }
}

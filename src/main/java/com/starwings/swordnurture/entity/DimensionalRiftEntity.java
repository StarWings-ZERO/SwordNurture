package com.starwings.swordnurture.entity;

import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.data.DataTracker;
import net.minecraft.entity.data.TrackedData;
import net.minecraft.entity.data.TrackedDataHandlerRegistry;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.RegistryKey;
import net.minecraft.world.World;

/**
 * 「剑来·破界」空间裂缝实体：在玩家面前撕开空间裂隙，按双方维度展示不同内部景象，
 * 并在裂隙洞开后让跨界飞剑从中破空飞出，随后自然愈合消散。
 */
public class DimensionalRiftEntity extends Entity {
    public enum RiftTheme {
        NETHER_PORTAL,
        END_PORTAL,
        STARFIELD;

        public static RiftTheme byOrdinal(int ordinal) {
            RiftTheme[] values = values();
            if (ordinal < 0 || ordinal >= values.length) {
                return STARFIELD;
            }
            return values[ordinal];
        }

        /**
         * 根据玩家所在维度与剑坛所在维度决定空间裂缝内部形态：
         * - 下界 <-> 主世界：地狱传送门
         * - 末地 <-> 主世界：末地传送门
         * - 末地 <-> 下界：当前玩家所在维度传送门（玩家在下界则地狱传送门，在末地则末地传送门）
         * - 其他 Mod 未知维度：星空
         */
        public static RiftTheme resolve(RegistryKey<World> playerDim, RegistryKey<World> altarDim) {
            boolean playerVanilla = isVanillaDim(playerDim);
            boolean altarVanilla = isVanillaDim(altarDim);
            if (!playerVanilla || !altarVanilla) {
                return STARFIELD;
            }

            if (playerDim.equals(altarDim)) {
                if (World.NETHER.equals(playerDim)) {
                    return NETHER_PORTAL;
                }
                if (World.END.equals(playerDim)) {
                    return END_PORTAL;
                }
                return STARFIELD;
            }

            if ((World.NETHER.equals(playerDim) && World.OVERWORLD.equals(altarDim))
                    || (World.OVERWORLD.equals(playerDim) && World.NETHER.equals(altarDim))) {
                return NETHER_PORTAL;
            }

            if ((World.END.equals(playerDim) && World.OVERWORLD.equals(altarDim))
                    || (World.OVERWORLD.equals(playerDim) && World.END.equals(altarDim))) {
                return END_PORTAL;
            }

            if ((World.END.equals(playerDim) && World.NETHER.equals(altarDim))
                    || (World.NETHER.equals(playerDim) && World.END.equals(altarDim))) {
                return World.NETHER.equals(playerDim) ? NETHER_PORTAL : END_PORTAL;
            }

            return STARFIELD;
        }

        private static boolean isVanillaDim(RegistryKey<World> dim) {
            return World.OVERWORLD.equals(dim) || World.NETHER.equals(dim) || World.END.equals(dim);
        }
    }

    public static final int TOTAL_LIFETIME_TICKS = 42;
    public static final int OPEN_DURATION_TICKS = 8;
    public static final int CLOSE_START_TICK = 28;

    private static final TrackedData<Integer> THEME_ORDINAL = DataTracker.registerData(
            DimensionalRiftEntity.class,
            TrackedDataHandlerRegistry.INTEGER
    );
    private static final TrackedData<Float> FACING_YAW = DataTracker.registerData(
            DimensionalRiftEntity.class,
            TrackedDataHandlerRegistry.FLOAT
    );

    public DimensionalRiftEntity(EntityType<? extends DimensionalRiftEntity> type, World world) {
        super(type, world);
        this.noClip = true;
        this.setNoGravity(true);
    }

    public void initRift(RiftTheme theme, float facingYaw) {
        this.dataTracker.set(THEME_ORDINAL, theme.ordinal());
        this.dataTracker.set(FACING_YAW, facingYaw);
    }

    @Override
    protected void initDataTracker(DataTracker.Builder builder) {
        builder.add(THEME_ORDINAL, RiftTheme.STARFIELD.ordinal());
        builder.add(FACING_YAW, 0.0f);
    }

    public RiftTheme getTheme() {
        return RiftTheme.byOrdinal(this.dataTracker.get(THEME_ORDINAL));
    }

    public float getFacingYaw() {
        return this.dataTracker.get(FACING_YAW);
    }

    /**
     * 计算裂缝张开程度 [0, 1]，用于平滑的撕裂与愈合动画。
     */
    public float getOpenProgress(float tickDelta) {
        float t = this.age + tickDelta;
        if (t < OPEN_DURATION_TICKS) {
            float p = Math.max(0.0f, t / OPEN_DURATION_TICKS);
            return 1.0f - (1.0f - p) * (1.0f - p) * (1.0f - p);
        }
        if (t <= CLOSE_START_TICK) {
            return 1.0f;
        }
        float closeLen = TOTAL_LIFETIME_TICKS - CLOSE_START_TICK;
        float p = Math.min(1.0f, (t - CLOSE_START_TICK) / closeLen);
        return (1.0f - p) * (1.0f - p);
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
        if (!getWorld().isClient && this.age >= TOTAL_LIFETIME_TICKS) {
            discard();
        }
    }

    @Override
    protected void readCustomDataFromNbt(NbtCompound nbt) {
        if (nbt.contains("Theme")) {
            this.dataTracker.set(THEME_ORDINAL, nbt.getInt("Theme"));
        }
        if (nbt.contains("FacingYaw")) {
            this.dataTracker.set(FACING_YAW, nbt.getFloat("FacingYaw"));
        }
    }

    @Override
    protected void writeCustomDataToNbt(NbtCompound nbt) {
        nbt.putInt("Theme", getTheme().ordinal());
        nbt.putFloat("FacingYaw", getFacingYaw());
    }
}

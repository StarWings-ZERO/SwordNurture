package com.starwings.swordnurture.registry;

import com.starwings.swordnurture.SwordNurture;
import com.starwings.swordnurture.entity.AutoAttackSwordEntity;
import com.starwings.swordnurture.entity.DimensionalRiftEntity;
import com.starwings.swordnurture.entity.FlyingSwordEntity;
import com.starwings.swordnurture.entity.GuardSwordEntity;
import com.starwings.swordnurture.entity.SwordArrayEntity;
import com.starwings.swordnurture.entity.SwordMountEntity;
import com.starwings.swordnurture.entity.VoidRiftEntity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnGroup;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.Identifier;

public class ModEntities {
    public static final EntityType<FlyingSwordEntity> FLYING_SWORD = Registry.register(
            Registries.ENTITY_TYPE,
            Identifier.of(SwordNurture.MOD_ID, "flying_sword"),
            EntityType.Builder.<FlyingSwordEntity>create(FlyingSwordEntity::new, SpawnGroup.MISC)
                    .dimensions(0.5f, 0.5f)
                    .maxTrackingRange(8)
                    .trackingTickInterval(1)
                    .build()
    );

    public static final EntityType<DimensionalRiftEntity> DIMENSIONAL_RIFT = Registry.register(
            Registries.ENTITY_TYPE,
            Identifier.of(SwordNurture.MOD_ID, "dimensional_rift"),
            EntityType.Builder.<DimensionalRiftEntity>create(DimensionalRiftEntity::new, SpawnGroup.MISC)
                    .dimensions(1.2f, 2.8f)
                    .maxTrackingRange(8)
                    .trackingTickInterval(2)
                    .build()
    );

    public static final EntityType<VoidRiftEntity> VOID_RIFT = Registry.register(
            Registries.ENTITY_TYPE,
            Identifier.of(SwordNurture.MOD_ID, "void_rift"),
            EntityType.Builder.<VoidRiftEntity>create(VoidRiftEntity::new, SpawnGroup.MISC)
                    .dimensions(1.2f, 2.8f)
                    .maxTrackingRange(8)
                    .trackingTickInterval(2)
                    .build()
    );

    public static final EntityType<SwordMountEntity> SWORD_MOUNT = Registry.register(
            Registries.ENTITY_TYPE,
            Identifier.of(SwordNurture.MOD_ID, "sword_mount"),
            EntityType.Builder.<SwordMountEntity>create(SwordMountEntity::new, SpawnGroup.MISC)
                    .dimensions(0.95f, 0.35f)
                    .maxTrackingRange(8)
                    .trackingTickInterval(1)
                    .build()
    );

    public static final EntityType<GuardSwordEntity> GUARD_SWORD = Registry.register(
            Registries.ENTITY_TYPE,
            Identifier.of(SwordNurture.MOD_ID, "guard_sword"),
            EntityType.Builder.<GuardSwordEntity>create(GuardSwordEntity::new, SpawnGroup.MISC)
                    .dimensions(0.5f, 0.5f)
                    .maxTrackingRange(6)
                    .trackingTickInterval(1)
                    .build()
    );

    public static final EntityType<AutoAttackSwordEntity> AUTO_ATTACK_SWORD = Registry.register(
            Registries.ENTITY_TYPE,
            Identifier.of(SwordNurture.MOD_ID, "auto_attack_sword"),
            EntityType.Builder.<AutoAttackSwordEntity>create(AutoAttackSwordEntity::new, SpawnGroup.MISC)
                    .dimensions(0.5f, 0.5f)
                    .maxTrackingRange(8)
                    .trackingTickInterval(1)
                    .build()
    );

    public static final EntityType<SwordArrayEntity> SWORD_ARRAY = Registry.register(
            Registries.ENTITY_TYPE,
            Identifier.of(SwordNurture.MOD_ID, "sword_array"),
            EntityType.Builder.<SwordArrayEntity>create(SwordArrayEntity::new, SpawnGroup.MISC)
                    .dimensions(0.95f, 1.55f)
                    .maxTrackingRange(10)
                    .trackingTickInterval(2)
                    .build()
    );

    public static void register() {
        // 触发静态初始化完成实体类型注册
    }
}

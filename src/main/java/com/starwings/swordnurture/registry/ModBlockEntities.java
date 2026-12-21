package com.starwings.swordnurture.registry;

import com.starwings.swordnurture.SwordNurture;
import com.starwings.swordnurture.block.entity.SwordAltarBlockEntity;
import com.starwings.swordnurture.block.entity.SwordForgeBlockEntity;
import com.starwings.swordnurture.block.entity.SwordSteleBlockEntity;
import net.minecraft.block.entity.BlockEntityType;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.Identifier;

public class ModBlockEntities {
    public static final BlockEntityType<SwordAltarBlockEntity> SWORD_ALTAR = Registry.register(
            Registries.BLOCK_ENTITY_TYPE,
            Identifier.of(SwordNurture.MOD_ID, "sword_altar"),
            BlockEntityType.Builder.create(SwordAltarBlockEntity::new, ModBlocks.SWORD_ALTAR).build()
    );

    public static final BlockEntityType<SwordSteleBlockEntity> SWORD_STELE = Registry.register(
            Registries.BLOCK_ENTITY_TYPE,
            Identifier.of(SwordNurture.MOD_ID, "sword_stele"),
            BlockEntityType.Builder.create(SwordSteleBlockEntity::new, ModBlocks.SWORD_STELE).build()
    );

    public static final BlockEntityType<SwordForgeBlockEntity> SWORD_FORGE = Registry.register(
            Registries.BLOCK_ENTITY_TYPE,
            Identifier.of(SwordNurture.MOD_ID, "sword_forge"),
            BlockEntityType.Builder.create(SwordForgeBlockEntity::new, ModBlocks.SWORD_FORGE).build()
    );

    public static void register() {}
}
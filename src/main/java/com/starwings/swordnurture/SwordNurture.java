package com.starwings.swordnurture;

import com.starwings.swordnurture.combat.SwordCombatHelper;
import com.starwings.swordnurture.event.SwordRitualEvents;
import com.starwings.swordnurture.registry.*;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.biome.v1.BiomeModifications;
import net.fabricmc.fabric.api.biome.v1.BiomeSelectors;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.util.Identifier;
import net.minecraft.world.gen.GenerationStep;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class SwordNurture implements ModInitializer {
	public static final String MOD_ID = "swordnurture";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		ModComponents.register();
		ModBlocks.register();
		ModBlockEntities.register();
		ModScreenHandlers.register();
		ModEntities.register();
		ModItems.register();
		ModSounds.register();
		SwordRitualEvents.register();
		SwordCombatHelper.register();
		com.starwings.swordnurture.combat.GuardMasterManager.register();
		com.starwings.swordnurture.combat.GuardianArtsManager.register();
		com.starwings.swordnurture.combat.SwordArrayManager.register();
		com.starwings.swordnurture.combat.SwordPatrolManager.register();
		com.starwings.swordnurture.combat.ElementModeManager.register();
		com.starwings.swordnurture.combat.FiveElementsManager.register();
		com.starwings.swordnurture.combat.SkyCleaveManager.register();
		com.starwings.swordnurture.combat.SpaceArtsManager.register();
		com.starwings.swordnurture.combat.VoidWalkManager.register();
		com.starwings.swordnurture.combat.MyriadSwordsManager.register();
		com.starwings.swordnurture.combat.AgilityArtsManager.register();
		com.starwings.swordnurture.combat.BloodArtsManager.register();
		com.starwings.swordnurture.combat.CloudTiltSwordManager.register();
		com.starwings.swordnurture.combat.SwordWisdomManager.register();
		com.starwings.swordnurture.recall.SwordRecallManager.register();
		com.starwings.swordnurture.flight.SwordFlightManager.register();
		ModNetworking.register();
		ModCommands.register();
		com.starwings.swordnurture.worldgen.ModWorldGenFeatures.register();
		net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
			net.minecraft.server.network.ServerPlayerEntity player = handler.getPlayer();
			if (com.starwings.swordnurture.state.PlayerManualGiftState.get(server).markGiftedIfFirst(player.getUuid())) {
				player.getInventory().offerOrDrop(new net.minecraft.item.ItemStack(ModItems.SWORD_MANUAL));
			}
		});
		net.fabricmc.fabric.api.event.lifecycle.v1.ServerBlockEntityEvents.BLOCK_ENTITY_LOAD.register((blockEntity, world) -> {
			if (blockEntity instanceof com.starwings.swordnurture.block.entity.SwordSteleBlockEntity && world.getServer() != null) {
				com.starwings.swordnurture.state.SwordSteleIndexState.get(world.getServer())
						.registerStele(world.getRegistryKey(), blockEntity.getPos());
			}
		});
		BiomeModifications.addFeature(
				BiomeSelectors.foundInOverworld(),
				GenerationStep.Feature.LOCAL_MODIFICATIONS,
				RegistryKey.of(RegistryKeys.PLACED_FEATURE, Identifier.of(MOD_ID, "spirit_geode"))
		);
		BiomeModifications.addFeature(
				BiomeSelectors.foundInOverworld(),
				GenerationStep.Feature.SURFACE_STRUCTURES,
				RegistryKey.of(RegistryKeys.PLACED_FEATURE, Identifier.of(MOD_ID, "wild_sword_altar"))
		);
		BiomeModifications.addFeature(
				BiomeSelectors.foundInOverworld(),
				GenerationStep.Feature.SURFACE_STRUCTURES,
				RegistryKey.of(RegistryKeys.PLACED_FEATURE, Identifier.of(MOD_ID, "sword_stele_shrine"))
		);
		BiomeModifications.addFeature(
				BiomeSelectors.foundInOverworld(),
				GenerationStep.Feature.SURFACE_STRUCTURES,
				RegistryKey.of(RegistryKeys.PLACED_FEATURE, Identifier.of(MOD_ID, "ancient_sword_tomb"))
		);
		LOGGER.info("养剑 (SwordNurture) 初始化完成");
	}
}
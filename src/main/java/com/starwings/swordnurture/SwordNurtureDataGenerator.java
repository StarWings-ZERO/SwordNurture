package com.starwings.swordnurture;

import com.starwings.swordnurture.registry.ModBlocks;
import com.starwings.swordnurture.registry.ModItems;
import net.fabricmc.fabric.api.datagen.v1.DataGeneratorEntrypoint;
import net.fabricmc.fabric.api.datagen.v1.FabricDataGenerator;
import net.fabricmc.fabric.api.datagen.v1.FabricDataOutput;
import net.fabricmc.fabric.api.datagen.v1.provider.FabricLanguageProvider;
import net.fabricmc.fabric.api.datagen.v1.provider.FabricModelProvider;
import net.minecraft.block.Block;
import net.minecraft.data.client.*;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.util.Identifier;

import java.util.concurrent.CompletableFuture;

public class SwordNurtureDataGenerator implements DataGeneratorEntrypoint {

	@Override
	public void onInitializeDataGenerator(FabricDataGenerator fabricDataGenerator) {
		FabricDataGenerator.Pack pack = fabricDataGenerator.createPack();
		pack.addProvider(ModModelProvider::new);
		pack.addProvider(ModChineseLangProvider::new);
	}

	private static class ModModelProvider extends FabricModelProvider {
		public ModModelProvider(FabricDataOutput output) {
			super(output);
		}

		// 需额外导入: VariantsBlockStateSupplier, BlockStateVariant, VariantSettings
		@Override
		public void generateBlockStateModels(BlockStateModelGenerator blockStateModelGenerator) {
			Identifier customAltarModelId = Identifier.of(SwordNurture.MOD_ID, "block/sword_altar");

			blockStateModelGenerator.blockStateCollector.accept(
					VariantsBlockStateSupplier.create(
							ModBlocks.SWORD_ALTAR,
							BlockStateVariant.create().put(VariantSettings.MODEL, customAltarModelId)
					).coordinate(BlockStateModelGenerator.createNorthDefaultHorizontalRotationStates())
			);
			blockStateModelGenerator.registerParentedItemModel(ModBlocks.SWORD_ALTAR, customAltarModelId);

			registerPlaceholderCube(blockStateModelGenerator, ModBlocks.SPIRIT_STONE_BLOCK, "block/lapis_block");
			registerPlaceholderCube(blockStateModelGenerator, ModBlocks.SPIRIT_ARRAY_NODE, "block/chiseled_tuff_bricks");
			registerPlaceholderCube(blockStateModelGenerator, ModBlocks.SUPREME_ARRAY_NODE, "block/crying_obsidian");
		}

		@Override
		public void generateItemModels(ItemModelGenerator itemModelGenerator) {
			Models.GENERATED.upload(
					ModelIds.getItemModelId(ModItems.SPIRIT_STONE),
					TextureMap.layer0(Identifier.ofVanilla("item/lapis_lazuli")),
					itemModelGenerator.writer
			);
			Models.GENERATED.upload(
					ModelIds.getItemModelId(ModItems.FORMATION_DIAGRAM),
					TextureMap.layer0(Identifier.ofVanilla("item/map")),
					itemModelGenerator.writer
			);
			Models.GENERATED.upload(
					ModelIds.getItemModelId(ModItems.DRAGON_BONE),
					TextureMap.layer0(Identifier.ofVanilla("item/bone")),
					itemModelGenerator.writer
			);
		}
	}

	private static class ModChineseLangProvider extends FabricLanguageProvider {
		protected ModChineseLangProvider(FabricDataOutput dataOutput, CompletableFuture<RegistryWrapper.WrapperLookup> registryLookup) {
			super(dataOutput, "zh_cn", registryLookup);
		}

		@Override
		public void generateTranslations(RegistryWrapper.WrapperLookup registryLookup, TranslationBuilder translationBuilder) {
			translationBuilder.add(ModBlocks.SWORD_ALTAR, "剑坛");
			translationBuilder.add(ModItems.SPIRIT_STONE, "灵石");
			translationBuilder.add("itemGroup.swordnurture.main", "养剑 · 仙途");
			translationBuilder.add("subtitles.swordnurture.sword_insert", "剑入坛中");
			translationBuilder.add("subtitles.swordnurture.sword_draw", "拔剑出坛");
			translationBuilder.add("subtitles.swordnurture.sword_call", "剑鸣破空");
			translationBuilder.add("key.swordnurture.sword_come", "剑来 · 召剑 / 归坛");
			translationBuilder.add("key.swordnurture.ability_wheel", "神通轮盘");
			translationBuilder.add("category.swordnurture.main", "养剑 · 仙途");
			translationBuilder.add("entity.swordnurture.flying_sword", "飞剑");
			translationBuilder.add("entity.swordnurture.dimensional_rift", "空间裂缝");
			translationBuilder.add("entity.swordnurture.sword_mount", "御剑飞剑");
			translationBuilder.add("entity.swordnurture.guard_sword", "护主灵剑");
			translationBuilder.add("entity.swordnurture.auto_attack_sword", "剑巡灵剑");
			translationBuilder.add(ModBlocks.SPIRIT_STONE_BLOCK, "灵石块");
			translationBuilder.add(ModBlocks.SPIRIT_ARRAY_NODE, "聚灵阵眼");
			translationBuilder.add(ModBlocks.SUPREME_ARRAY_NODE, "玄灵阵枢");
			translationBuilder.add(ModItems.FORMATION_DIAGRAM, "阵图");
			translationBuilder.add(ModItems.DRAGON_BONE, "龙骨");
		}
	}

	private static void registerPlaceholderCube(BlockStateModelGenerator generator, Block block, String vanillaTexturePath) {
		generator.registerSingleton(block, TextureMap.all(Identifier.ofVanilla(vanillaTexturePath)), Models.CUBE_ALL);
		generator.registerParentedItemModel(block, ModelIds.getBlockModelId(block));
	}
}
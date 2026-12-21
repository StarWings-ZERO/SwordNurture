package com.starwings.swordnurture.registry;

import com.starwings.swordnurture.SwordNurture;
import com.starwings.swordnurture.item.FormationDiagramItem;
import com.starwings.swordnurture.item.SwordInsightJadeItem;
import com.starwings.swordnurture.item.SwordManualItem;
import com.starwings.swordnurture.item.TooltipItem;
import net.fabricmc.fabric.api.itemgroup.v1.FabricItemGroup;
import net.minecraft.item.Item;
import net.minecraft.item.ItemGroup;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;

public class ModItems {
    public static final Item SWORD_MANUAL = register("sword_manual",
            new SwordManualItem(new Item.Settings().maxCount(1)));

    public static final Item SPIRIT_STONE = register("spirit_stone",
            new TooltipItem(new Item.Settings(), "天地灵石", Formatting.AQUA, null));

    public static final Item FORMATION_DIAGRAM = register("formation_diagram",
            new FormationDiagramItem(new Item.Settings().maxCount(1)));

    public static final Item DRAGON_BONE = register("dragon_bone",
            new TooltipItem(new Item.Settings(), "末影真龙遗骨", Formatting.GOLD, null));

    // 境界突破专属媒介
    public static final Item SPIRIT_CRYSTAL = register("spirit_crystal",
            new TooltipItem(new Item.Settings(), "二阶 · 凝罡媒介", Formatting.GREEN, null));

    public static final Item SOUL_SWORD_CORE = register("soul_sword_core",
            new TooltipItem(new Item.Settings(), "三阶 · 剑心媒介", Formatting.LIGHT_PURPLE, null));

    public static final Item TAIXU_ESSENCE = register("taixu_essence",
            new TooltipItem(new Item.Settings(), "四阶 · 太虚媒介", Formatting.GOLD, null));

    // 六大流派引导道印
    public static final Item SEAL_SPACE = register("seal_space",
            new TooltipItem(new Item.Settings(), "空间道印", Formatting.DARK_AQUA, null));

    public static final Item SEAL_AGILITY = register("seal_agility",
            new TooltipItem(new Item.Settings(), "身法道印", Formatting.AQUA, null));

    public static final Item SEAL_GUARDIAN = register("seal_guardian",
            new TooltipItem(new Item.Settings(), "守护道印", Formatting.YELLOW, null));

    public static final Item SEAL_BLOOD = register("seal_blood",
            new TooltipItem(new Item.Settings(), "血魔道印", Formatting.DARK_RED, null));

    public static final Item SEAL_ELEMENTS = register("seal_elements",
            new TooltipItem(new Item.Settings(), "五灵道印", Formatting.GREEN, null));

    public static final Item SEAL_SOUL = register("seal_soul",
            new TooltipItem(new Item.Settings(), "灵魂道印", Formatting.LIGHT_PURPLE, null));

    // 悟剑碑耗材
    public static final Item SWORD_INSIGHT_JADE = register("sword_insight_jade",
            new SwordInsightJadeItem(new Item.Settings()));

    public static final Item CLEANSING_DEW = register("cleansing_dew",
            new TooltipItem(new Item.Settings(), "洗剑忘尘之露", Formatting.AQUA, null));

    private static Item register(String name, Item item) {
        return Registry.register(Registries.ITEM, Identifier.of(SwordNurture.MOD_ID, name), item);
    }

    public static final ItemGroup SWORD_NURTURE_GROUP = Registry.register(
            Registries.ITEM_GROUP,
            Identifier.of(SwordNurture.MOD_ID, "main"),
            FabricItemGroup.builder()
                    .icon(() -> new ItemStack(ModBlocks.SWORD_ALTAR))
                    .displayName(Text.translatable("itemGroup.swordnurture.main"))
                    .entries((context, entries) -> {
                        entries.add(SWORD_MANUAL);
                        entries.add(SPIRIT_STONE);
                        entries.add(FORMATION_DIAGRAM);
                        entries.add(DRAGON_BONE);
                        entries.add(SPIRIT_CRYSTAL);
                        entries.add(SOUL_SWORD_CORE);
                        entries.add(TAIXU_ESSENCE);
                        entries.add(SWORD_INSIGHT_JADE);
                        entries.add(CLEANSING_DEW);
                        entries.add(SEAL_SPACE);
                        entries.add(SEAL_AGILITY);
                        entries.add(SEAL_GUARDIAN);
                        entries.add(SEAL_BLOOD);
                        entries.add(SEAL_ELEMENTS);
                        entries.add(SEAL_SOUL);
                        entries.add(ModBlocks.SWORD_ALTAR);
                        entries.add(ModBlocks.SWORD_STELE);
                        entries.add(ModBlocks.SWORD_FORGE);
                        entries.add(ModBlocks.SPIRIT_STONE_BLOCK);
                        entries.add(ModBlocks.BUDDING_SPIRIT_STONE);
                        entries.add(ModBlocks.SMALL_SPIRIT_BUD);
                        entries.add(ModBlocks.MEDIUM_SPIRIT_BUD);
                        entries.add(ModBlocks.LARGE_SPIRIT_BUD);
                        entries.add(ModBlocks.SPIRIT_CLUSTER);
                        entries.add(ModBlocks.SPIRIT_ARRAY_NODE);
                        entries.add(ModBlocks.PROFOUND_ARRAY_NODE);
                        entries.add(ModBlocks.SUPREME_ARRAY_NODE);
                    })
                    .build()
    );

    public static void register() {}
}

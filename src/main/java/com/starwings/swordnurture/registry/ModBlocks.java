package com.starwings.swordnurture.registry;

import com.starwings.swordnurture.SwordNurture;
import com.starwings.swordnurture.block.ArrayNodeBlock;
import com.starwings.swordnurture.block.BuddingSpiritStoneBlock;
import com.starwings.swordnurture.block.SwordAltarBlock;
import com.starwings.swordnurture.block.SwordForgeBlock;
import com.starwings.swordnurture.block.SwordSteleBlock;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.AmethystClusterBlock;
import net.minecraft.block.Block;
import net.minecraft.block.MapColor;
import net.minecraft.block.piston.PistonBehavior;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.sound.BlockSoundGroup;
import net.minecraft.util.Identifier;
import net.minecraft.util.shape.VoxelShapes;

public class ModBlocks {
    public static final Block SWORD_ALTAR = registerBlock("sword_altar",
            new SwordAltarBlock(AbstractBlock.Settings.create()
                    .mapColor(MapColor.STONE_GRAY)
                    .strength(3.5f, 6.0f)
                    .requiresTool()
                    .sounds(BlockSoundGroup.STONE)
                    .nonOpaque()
                    .luminance(state -> 6)));

    private static Block registerBlock(String name, Block block) {
        Identifier id = Identifier.of(SwordNurture.MOD_ID, name);
        Registry.register(Registries.ITEM, id, new BlockItem(block, new Item.Settings()));
        return Registry.register(Registries.BLOCK, id, block);
    }

    public static final Block SPIRIT_STONE_BLOCK = registerBlock("spirit_stone_block",
            new Block(AbstractBlock.Settings.create()
                    .mapColor(MapColor.LAPIS_BLUE)
                    .strength(3.0f, 6.0f)
                    .requiresTool()
                    .sounds(BlockSoundGroup.AMETHYST_BLOCK)
                    .luminance(state -> 4)));

    public static final Block SPIRIT_ARRAY_NODE = registerBlock("spirit_array_node",
            new ArrayNodeBlock(AbstractBlock.Settings.create()
                    .mapColor(MapColor.DEEPSLATE_GRAY)
                    .strength(3.5f, 6.0f)
                    .requiresTool()
                    .sounds(BlockSoundGroup.STONE)
                    .nonOpaque()
                    .luminance(state -> 7),
                    VoxelShapes.union(
                            Block.createCuboidShape(2.0, 0.0, 2.0, 14.0, 3.0, 14.0),
                            Block.createCuboidShape(5.0, 3.0, 5.0, 11.0, 12.0, 11.0),
                            Block.createCuboidShape(3.0, 12.0, 3.0, 13.0, 15.0, 13.0)
                    )));

    public static final Block PROFOUND_ARRAY_NODE = registerBlock("profound_array_node",
            new ArrayNodeBlock(AbstractBlock.Settings.create()
                    .mapColor(MapColor.CYAN)
                    .strength(4.0f, 8.0f)
                    .requiresTool()
                    .sounds(BlockSoundGroup.DEEPSLATE_BRICKS)
                    .nonOpaque()
                    .luminance(state -> 9),
                    VoxelShapes.union(
                            Block.createCuboidShape(1.5, 0.0, 1.5, 14.5, 3.5, 14.5),
                            Block.createCuboidShape(5.0, 3.5, 5.0, 11.0, 12.5, 11.0),
                            Block.createCuboidShape(2.5, 12.5, 2.5, 13.5, 17.5, 13.5)
                    )));

    public static final Block SUPREME_ARRAY_NODE = registerBlock("supreme_array_node",
            new ArrayNodeBlock(AbstractBlock.Settings.create()
                    .mapColor(MapColor.PURPLE)
                    .strength(5.0f, 12.0f)
                    .requiresTool()
                    .sounds(BlockSoundGroup.AMETHYST_BLOCK)
                    .nonOpaque()
                    .luminance(state -> 11),
                    VoxelShapes.union(
                            Block.createCuboidShape(1.0, 0.0, 1.0, 15.0, 3.5, 15.0),
                            Block.createCuboidShape(5.0, 3.5, 5.0, 11.0, 12.5, 11.0),
                            Block.createCuboidShape(2.5, 12.5, 2.5, 13.5, 19.0, 13.5)
                    )));

    public static final Block SWORD_STELE = registerBlock("sword_stele",
            new SwordSteleBlock(AbstractBlock.Settings.create()
                    .mapColor(MapColor.DEEPSLATE_GRAY)
                    .strength(-1.0f, 3600000.0f)
                    .dropsNothing()
                    .pistonBehavior(PistonBehavior.BLOCK)
                    .sounds(BlockSoundGroup.DEEPSLATE_BRICKS)
                    .nonOpaque()
                    .luminance(state -> 8)));

    public static final Block SWORD_FORGE = registerBlock("sword_forge",
            new SwordForgeBlock(AbstractBlock.Settings.create()
                    .mapColor(MapColor.IRON_GRAY)
                    .strength(4.0f, 8.0f)
                    .requiresTool()
                    .sounds(BlockSoundGroup.ANVIL)
                    .nonOpaque()
                    .luminance(state -> 10)));

    public static final Block BUDDING_SPIRIT_STONE = registerBlock("budding_spirit_stone",
            new BuddingSpiritStoneBlock(AbstractBlock.Settings.create()
                    .mapColor(MapColor.LAPIS_BLUE)
                    .ticksRandomly()
                    .strength(2.5f, 4.0f)
                    .requiresTool()
                    .sounds(BlockSoundGroup.AMETHYST_BLOCK)
                    .pistonBehavior(PistonBehavior.DESTROY)
                    .luminance(state -> 6)));

    public static final Block SMALL_SPIRIT_BUD = registerBlock("small_spirit_bud",
            new AmethystClusterBlock(3.0f, 4.0f, AbstractBlock.Settings.create()
                    .mapColor(MapColor.LAPIS_BLUE)
                    .solid()
                    .nonOpaque()
                    .strength(1.5f)
                    .sounds(BlockSoundGroup.SMALL_AMETHYST_BUD)
                    .pistonBehavior(PistonBehavior.DESTROY)
                    .luminance(state -> 2)));

    public static final Block MEDIUM_SPIRIT_BUD = registerBlock("medium_spirit_bud",
            new AmethystClusterBlock(4.0f, 3.0f, AbstractBlock.Settings.create()
                    .mapColor(MapColor.LAPIS_BLUE)
                    .solid()
                    .nonOpaque()
                    .strength(1.5f)
                    .sounds(BlockSoundGroup.MEDIUM_AMETHYST_BUD)
                    .pistonBehavior(PistonBehavior.DESTROY)
                    .luminance(state -> 4)));

    public static final Block LARGE_SPIRIT_BUD = registerBlock("large_spirit_bud",
            new AmethystClusterBlock(5.0f, 3.0f, AbstractBlock.Settings.create()
                    .mapColor(MapColor.LAPIS_BLUE)
                    .solid()
                    .nonOpaque()
                    .strength(1.5f)
                    .sounds(BlockSoundGroup.LARGE_AMETHYST_BUD)
                    .pistonBehavior(PistonBehavior.DESTROY)
                    .luminance(state -> 6)));

    public static final Block SPIRIT_CLUSTER = registerBlock("spirit_cluster",
            new AmethystClusterBlock(7.0f, 3.0f, AbstractBlock.Settings.create()
                    .mapColor(MapColor.LAPIS_BLUE)
                    .solid()
                    .nonOpaque()
                    .strength(1.5f)
                    .requiresTool()
                    .sounds(BlockSoundGroup.AMETHYST_CLUSTER)
                    .pistonBehavior(PistonBehavior.DESTROY)
                    .luminance(state -> 9)));

    public static void register() {}
}
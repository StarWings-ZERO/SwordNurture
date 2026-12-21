package com.starwings.swordnurture.worldgen;

import com.starwings.swordnurture.SwordNurture;
import com.starwings.swordnurture.block.SwordAltarBlock;
import com.starwings.swordnurture.block.SwordSteleBlock;
import com.starwings.swordnurture.registry.ModBlocks;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.ChestBlock;
import net.minecraft.block.entity.ChestBlockEntity;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.StructureWorldAccess;
import net.minecraft.world.gen.feature.DefaultFeatureConfig;
import net.minecraft.world.gen.feature.Feature;
import net.minecraft.world.gen.feature.util.FeatureContext;

/**
 * 主世界修仙野外自然生成奇观：
 * <ul>
 *     <li>{@code wild_sword_altar}：残破古剑坛（辅助前期养剑）</li>
 *     <li>{@code sword_stele_shrine}：悟剑石台（天地奇物·不可挖掘悟剑碑）</li>
 *     <li>{@code ancient_sword_tomb}：野外古剑冢（含专属修仙宝箱）</li>
 * </ul>
 */
public class ModWorldGenFeatures {
    public static final Feature<DefaultFeatureConfig> WILD_SWORD_ALTAR = Registry.register(
            Registries.FEATURE,
            Identifier.of(SwordNurture.MOD_ID, "wild_sword_altar"),
            new WildSwordAltarFeature()
    );

    public static final Feature<DefaultFeatureConfig> SWORD_STELE_SHRINE = Registry.register(
            Registries.FEATURE,
            Identifier.of(SwordNurture.MOD_ID, "sword_stele_shrine"),
            new SwordSteleShrineFeature()
    );

    public static final Feature<DefaultFeatureConfig> ANCIENT_SWORD_TOMB = Registry.register(
            Registries.FEATURE,
            Identifier.of(SwordNurture.MOD_ID, "ancient_sword_tomb"),
            new AncientSwordTombFeature()
    );

    public static void register() {}

    /**
     * 网格间距守卫：把世界划分为 cellChunks × cellChunks 的区块网格，
     * 每个网格内仅允许 1 个确定性目标区块生成（且避开网格边缘 2 区块），从数学上杜绝建筑扎堆！
     */
    private static boolean passesGridSpacing(StructureWorldAccess world, BlockPos origin, int cellChunks, long salt) {
        int chunkX = origin.getX() >> 4;
        int chunkZ = origin.getZ() >> 4;
        int cellX = Math.floorDiv(chunkX, cellChunks);
        int cellZ = Math.floorDiv(chunkZ, cellChunks);
        long h = world.getSeed() ^ (cellX * 341873128712L) ^ (cellZ * 132897987541L) ^ salt;
        h ^= (h >>> 33);
        h *= 0xff51afd7ed558ccdL;
        h ^= (h >>> 33);
        int innerSpan = Math.max(1, cellChunks - 4);
        int targetLocalX = 2 + (int) Math.floorMod(h, innerSpan);
        int targetLocalZ = 2 + (int) Math.floorMod(h >>> 16, innerSpan);
        int localX = Math.floorMod(chunkX, cellChunks);
        int localZ = Math.floorMod(chunkZ, cellChunks);
        return localX == targetLocalX && localZ == targetLocalZ;
    }

    private static boolean isValidGround(StructureWorldAccess world, BlockPos groundPos) {
        BlockState state = world.getBlockState(groundPos);
        if (state.isAir() || !state.getFluidState().isEmpty() || state.isIn(BlockTags.LEAVES) || state.isIn(BlockTags.LOGS)) {
            return false;
        }
        return state.isSolidBlock(world, groundPos) && world.getBlockState(groundPos.up()).isAir();
    }

    private static void fillFoundationDown(StructureWorldAccess world, BlockPos start, BlockState filler) {
        BlockPos.Mutable m = start.mutableCopy();
        for (int i = 0; i < 6; i++) {
            BlockState cur = world.getBlockState(m);
            if (!cur.isAir() && cur.getFluidState().isEmpty() && cur.isSolidBlock(world, m)) {
                break;
            }
            world.setBlockState(m, filler, 2);
            m.move(Direction.DOWN);
        }
    }

    private static void clearAirBox(StructureWorldAccess world, BlockPos center, int rx, int rz, int height) {
        for (int dy = 1; dy <= height; dy++) {
            for (int dx = -rx; dx <= rx; dx++) {
                for (int dz = -rz; dz <= rz; dz++) {
                    BlockPos p = center.add(dx, dy, dz);
                    BlockState s = world.getBlockState(p);
                    if (!s.isAir() && !s.isOf(Blocks.BEDROCK)) {
                        world.setBlockState(p, Blocks.AIR.getDefaultState(), 2);
                    }
                }
            }
        }
    }

    /** 1. 野生古剑坛（5x5 苔石砖平台 + 野生剑坛 + 随机 0~2 座残存聚灵阵眼） */
    private static final class WildSwordAltarFeature extends Feature<DefaultFeatureConfig> {
        WildSwordAltarFeature() {
            super(DefaultFeatureConfig.CODEC);
        }

        @Override
        public boolean generate(FeatureContext<DefaultFeatureConfig> context) {
            StructureWorldAccess world = context.getWorld();
            BlockPos origin = context.getOrigin();
            if (!passesGridSpacing(world, origin, 18, 0x51A7A1L)) {
                return false;
            }
            Random random = context.getRandom();
            BlockPos ground = origin.down();
            if (!isValidGround(world, ground)) {
                return false;
            }

            clearAirBox(world, ground, 2, 2, 4);
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    if (Math.abs(dx) == 2 && Math.abs(dz) == 2 && random.nextFloat() < 0.2f) {
                        continue;
                    }
                    BlockPos p = ground.add(dx, 0, dz);
                    BlockState tile = random.nextFloat() < 0.35f
                            ? Blocks.MOSSY_STONE_BRICKS.getDefaultState()
                            : (random.nextFloat() < 0.25f ? Blocks.CRACKED_STONE_BRICKS.getDefaultState() : Blocks.STONE_BRICKS.getDefaultState());
                    world.setBlockState(p, tile, 2);
                    fillFoundationDown(world, p.down(), Blocks.COBBLESTONE.getDefaultState());
                }
            }

            Direction facing = Direction.Type.HORIZONTAL.random(random);
            world.setBlockState(ground.up(), ModBlocks.SWORD_ALTAR.getDefaultState().with(SwordAltarBlock.FACING, facing), 2);

            int[][] corners = {{-2, -2}, {2, -2}, {-2, 2}, {2, 2}};
            int nodeCount = random.nextInt(3); // 0 ~ 2 座残存聚灵阵眼
            for (int i = 0; i < nodeCount; i++) {
                int[] c = corners[random.nextInt(corners.length)];
                BlockPos np = ground.add(c[0], 1, c[1]);
                if (world.getBlockState(np.down()).isSolidBlock(world, np.down())) {
                    world.setBlockState(np, ModBlocks.SPIRIT_ARRAY_NODE.getDefaultState(), 2);
                }
            }
            return true;
        }
    }

    /** 2. 悟剑石台（深板岩八角小台 + 天地奇物·不可挖掘悟剑碑） */
    private static final class SwordSteleShrineFeature extends Feature<DefaultFeatureConfig> {
        SwordSteleShrineFeature() {
            super(DefaultFeatureConfig.CODEC);
        }

        @Override
        public boolean generate(FeatureContext<DefaultFeatureConfig> context) {
            StructureWorldAccess world = context.getWorld();
            BlockPos origin = context.getOrigin();
            if (!passesGridSpacing(world, origin, 22, 0x57E1E2L)) {
                return false;
            }
            Random random = context.getRandom();
            BlockPos ground = origin.down();
            if (!isValidGround(world, ground)) {
                return false;
            }

            clearAirBox(world, ground, 2, 2, 5);
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    if (Math.abs(dx) == 2 && Math.abs(dz) == 2) continue;
                    BlockPos p = ground.add(dx, 0, dz);
                    BlockState tile = (Math.abs(dx) <= 1 && Math.abs(dz) <= 1)
                            ? Blocks.POLISHED_DEEPSLATE.getDefaultState()
                            : Blocks.DEEPSLATE_BRICKS.getDefaultState();
                    world.setBlockState(p, tile, 2);
                    fillFoundationDown(world, p.down(), Blocks.COBBLED_DEEPSLATE.getDefaultState());
                }
            }

            Direction facing = Direction.Type.HORIZONTAL.random(random);
            world.setBlockState(ground.up(), ModBlocks.SWORD_STELE.getDefaultState().with(SwordSteleBlock.FACING, facing), 2);
            return true;
        }
    }

    /** 3. 野外古剑冢（7x7 风化青石坟丘 + 残碑 + 灵魂灯笼 + 古剑冢宝箱） */
    private static final class AncientSwordTombFeature extends Feature<DefaultFeatureConfig> {
        private static final RegistryKey<net.minecraft.loot.LootTable> TOMB_LOOT = RegistryKey.of(
                RegistryKeys.LOOT_TABLE,
                Identifier.of(SwordNurture.MOD_ID, "chests/ancient_sword_tomb")
        );

        AncientSwordTombFeature() {
            super(DefaultFeatureConfig.CODEC);
        }

        @Override
        public boolean generate(FeatureContext<DefaultFeatureConfig> context) {
            StructureWorldAccess world = context.getWorld();
            BlockPos origin = context.getOrigin();
            if (!passesGridSpacing(world, origin, 16, 0x70AB33L)) {
                return false;
            }
            Random random = context.getRandom();
            BlockPos ground = origin.down();
            if (!isValidGround(world, ground)) {
                return false;
            }

            clearAirBox(world, ground, 3, 3, 5);

            // 底层 5x5 古石基
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    if (Math.abs(dx) == 2 && Math.abs(dz) == 2) continue;
                    BlockPos p = ground.add(dx, 0, dz);
                    BlockState s = random.nextFloat() < 0.4f
                            ? Blocks.MOSSY_COBBLESTONE.getDefaultState()
                            : Blocks.COBBLED_DEEPSLATE.getDefaultState();
                    world.setBlockState(p, s, 2);
                    fillFoundationDown(world, p.down(), Blocks.COBBLESTONE.getDefaultState());
                }
            }

            // 坟丘主体（3x3 中层 + 顶部 1 格）
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    BlockPos p = ground.add(dx, 1, dz);
                    BlockState s = random.nextFloat() < 0.45f
                            ? Blocks.MOSSY_STONE_BRICKS.getDefaultState()
                            : Blocks.STONE_BRICKS.getDefaultState();
                    world.setBlockState(p, s, 2);
                }
            }

            // 残碑石柱（后侧 3 格高）
            world.setBlockState(ground.add(0, 1, 2), Blocks.CHISELED_STONE_BRICKS.getDefaultState(), 2);
            world.setBlockState(ground.add(0, 2, 2), Blocks.CRACKED_STONE_BRICKS.getDefaultState(), 2);
            world.setBlockState(ground.add(0, 3, 2), Blocks.STONE_BRICK_SLAB.getDefaultState(), 2);
            world.setBlockState(ground.add(1, 1, 2), Blocks.SOUL_LANTERN.getDefaultState(), 2);

            // 冢前宝箱（面向北）
            BlockPos chestPos = ground.add(0, 1, -1);
            world.setBlockState(chestPos, Blocks.CHEST.getDefaultState().with(ChestBlock.FACING, Direction.NORTH), 2);
            if (world.getBlockEntity(chestPos) instanceof ChestBlockEntity chest) {
                chest.setLootTable(TOMB_LOOT, random.nextLong());
            }

            return true;
        }
    }
}

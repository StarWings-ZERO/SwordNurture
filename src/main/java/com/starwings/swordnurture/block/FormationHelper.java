package com.starwings.swordnurture.block;

import com.starwings.swordnurture.registry.ModBlocks;
import net.minecraft.block.BlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.List;

public class FormationHelper {
    public enum FormationTier {
        NONE(0, "无阵", 1),
        FOUR_SYMBOLS(1, "四象聚灵阵", 3),
        EIGHT_TRIGRAMS(2, "八卦聚灵阵", 6),
        SUPREME_ARRAY(3, "周天剑阵", 12);

        private final int level;
        private final String displayName;
        private final int qiPerSecond;

        FormationTier(int level, String displayName, int qiPerSecond) {
            this.level = level;
            this.displayName = displayName;
            this.qiPerSecond = qiPerSecond;
        }

        public int getLevel() {
            return level;
        }

        public String getDisplayName() {
            return displayName;
        }

        public int getQiPerSecond() {
            return qiPerSecond;
        }

        public static FormationTier byLevel(int level) {
            for (FormationTier tier : values()) {
                if (tier.level == level) return tier;
            }
            return NONE;
        }
    }

    // 一阶：四象内圈斜角 (5x5)
    public static final int[][] INNER_OFFSETS = {
            {-2, -2}, {2, -2}, {-2, 2}, {2, 2}
    };

    // 二阶：八卦中圈正位 (7x7)
    public static final int[][] MIDDLE_OFFSETS = {
            {0, -3}, {3, 0}, {0, 3}, {-3, 0}
    };

    // 三阶：周天外圈远斜角 (9x9)
    public static final int[][] OUTER_OFFSETS = {
            {-4, -4}, {4, -4}, {-4, 4}, {4, 4}
    };

    public static FormationTier detect(World world, BlockPos altarPos) {
        if (!hasAllInnerNodes(world, altarPos)) {
            return FormationTier.NONE;
        }
        if (!hasAllMiddleNodes(world, altarPos)) {
            return FormationTier.FOUR_SYMBOLS;
        }
        if (!hasAllOuterNodes(world, altarPos)) {
            return FormationTier.EIGHT_TRIGRAMS;
        }
        return FormationTier.SUPREME_ARRAY;
    }

    public static List<BlockPos> getActiveNodePositions(World world, BlockPos altarPos, FormationTier tier) {
        List<BlockPos> list = new ArrayList<>();
        if (tier.getLevel() >= 1) {
            for (int[] offset : INNER_OFFSETS) {
                BlockPos found = findInnerNodePos(world, altarPos.add(offset[0], 0, offset[1]));
                if (found != null) list.add(found);
            }
        }
        if (tier.getLevel() >= 2) {
            for (int[] offset : MIDDLE_OFFSETS) {
                BlockPos found = findMiddleNodePos(world, altarPos.add(offset[0], 0, offset[1]));
                if (found != null) list.add(found);
            }
        }
        if (tier.getLevel() >= 3) {
            for (int[] offset : OUTER_OFFSETS) {
                BlockPos found = findOuterNodePos(world, altarPos.add(offset[0], 0, offset[1]));
                if (found != null) list.add(found);
            }
        }
        return list;
    }

    private static boolean hasAllInnerNodes(World world, BlockPos altarPos) {
        for (int[] offset : INNER_OFFSETS) {
            if (findInnerNodePos(world, altarPos.add(offset[0], 0, offset[1])) == null) return false;
        }
        return true;
    }

    private static boolean hasAllMiddleNodes(World world, BlockPos altarPos) {
        for (int[] offset : MIDDLE_OFFSETS) {
            if (findMiddleNodePos(world, altarPos.add(offset[0], 0, offset[1])) == null) return false;
        }
        return true;
    }

    private static boolean hasAllOuterNodes(World world, BlockPos altarPos) {
        for (int[] offset : OUTER_OFFSETS) {
            if (findOuterNodePos(world, altarPos.add(offset[0], 0, offset[1])) == null) return false;
        }
        return true;
    }

    public static BlockPos findInnerNodePos(World world, BlockPos base) {
        for (int dy = 0; dy <= 1; dy++) {
            BlockPos p = base.up(dy);
            BlockState s = world.getBlockState(p);
            if (s.isOf(ModBlocks.SPIRIT_ARRAY_NODE)
                    || s.isOf(ModBlocks.PROFOUND_ARRAY_NODE)
                    || s.isOf(ModBlocks.SUPREME_ARRAY_NODE)) {
                return p;
            }
        }
        return null;
    }

    public static BlockPos findMiddleNodePos(World world, BlockPos base) {
        for (int dy = 0; dy <= 1; dy++) {
            BlockPos p = base.up(dy);
            BlockState s = world.getBlockState(p);
            if (s.isOf(ModBlocks.PROFOUND_ARRAY_NODE) || s.isOf(ModBlocks.SUPREME_ARRAY_NODE)) {
                return p;
            }
        }
        return null;
    }

    public static BlockPos findOuterNodePos(World world, BlockPos base) {
        for (int dy = 0; dy <= 1; dy++) {
            BlockPos p = base.up(dy);
            BlockState s = world.getBlockState(p);
            if (s.isOf(ModBlocks.SUPREME_ARRAY_NODE)) {
                return p;
            }
        }
        return null;
    }
}
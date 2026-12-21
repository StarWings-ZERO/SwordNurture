package com.starwings.swordnurture.block;

import com.starwings.swordnurture.registry.ModBlocks;
import net.minecraft.block.AmethystClusterBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.fluid.Fluids;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.random.Random;

/**
 * 灵石母岩（原版紫水晶母岩同款机制）：
 * 随机刻向六面空位或水体生长「小/中/大灵石芽 → 灵石晶簇」，不可精准采集。
 */
public class BuddingSpiritStoneBlock extends Block {
    private static final Direction[] DIRECTIONS = Direction.values();

    public BuddingSpiritStoneBlock(Settings settings) {
        super(settings);
    }

    @Override
    protected void randomTick(BlockState state, ServerWorld world, BlockPos pos, Random random) {
        if (random.nextInt(5) != 0) {
            return;
        }
        Direction dir = DIRECTIONS[random.nextInt(DIRECTIONS.length)];
        BlockPos targetPos = pos.offset(dir);
        BlockState targetState = world.getBlockState(targetPos);
        Block nextBlock = null;

        if (canGrowIn(targetState)) {
            nextBlock = ModBlocks.SMALL_SPIRIT_BUD;
        } else if (targetState.isOf(ModBlocks.SMALL_SPIRIT_BUD) && targetState.get(AmethystClusterBlock.FACING) == dir) {
            nextBlock = ModBlocks.MEDIUM_SPIRIT_BUD;
        } else if (targetState.isOf(ModBlocks.MEDIUM_SPIRIT_BUD) && targetState.get(AmethystClusterBlock.FACING) == dir) {
            nextBlock = ModBlocks.LARGE_SPIRIT_BUD;
        } else if (targetState.isOf(ModBlocks.LARGE_SPIRIT_BUD) && targetState.get(AmethystClusterBlock.FACING) == dir) {
            nextBlock = ModBlocks.SPIRIT_CLUSTER;
        }

        if (nextBlock != null) {
            BlockState placed = nextBlock.getDefaultState()
                    .with(AmethystClusterBlock.FACING, dir)
                    .with(AmethystClusterBlock.WATERLOGGED, targetState.getFluidState().getFluid() == Fluids.WATER);
            world.setBlockState(targetPos, placed);
        }
    }

    public static boolean canGrowIn(BlockState state) {
        return state.isAir() || (state.isOf(net.minecraft.block.Blocks.WATER) && state.getFluidState().getLevel() == 8);
    }
}

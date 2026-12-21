package com.starwings.swordnurture.block;

import com.mojang.serialization.MapCodec;
import com.starwings.swordnurture.block.entity.SwordSteleBlockEntity;
import com.starwings.swordnurture.component.SwordArt;
import com.starwings.swordnurture.component.SwordNurtureData;
import com.starwings.swordnurture.registry.ModBlockEntities;
import com.starwings.swordnurture.registry.ModComponents;
import com.starwings.swordnurture.registry.ModItems;
import com.starwings.swordnurture.registry.ModSounds;
import net.minecraft.block.Block;
import net.minecraft.block.BlockRenderType;
import net.minecraft.block.BlockState;
import net.minecraft.block.BlockWithEntity;
import net.minecraft.block.ShapeContext;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.BlockEntityTicker;
import net.minecraft.block.entity.BlockEntityType;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.item.SwordItem;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.DirectionProperty;
import net.minecraft.state.property.Properties;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;
import net.minecraft.util.ItemActionResult;
import net.minecraft.util.ItemScatterer;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;
import org.jetbrains.annotations.Nullable;

/**
 * 独立「悟剑碑」方块：专职空槽悟道（悟剑玉）与洗剑重修（忘尘露）。
 */
public class SwordSteleBlock extends BlockWithEntity {
    public static final DirectionProperty FACING = Properties.HORIZONTAL_FACING;
    public static final MapCodec<SwordSteleBlock> CODEC = createCodec(SwordSteleBlock::new);

    private static final VoxelShape SHAPE_NS = VoxelShapes.union(
            Block.createCuboidShape(0.0, 0.0, 1.0, 16.0, 2.0, 15.0),
            Block.createCuboidShape(0.0, 2.0, 3.5, 16.0, 22.0, 12.5)
    );
    private static final VoxelShape SHAPE_EW = VoxelShapes.union(
            Block.createCuboidShape(1.0, 0.0, 0.0, 15.0, 2.0, 16.0),
            Block.createCuboidShape(3.5, 2.0, 0.0, 12.5, 22.0, 16.0)
    );

    public SwordSteleBlock(Settings settings) {
        super(settings);
        this.setDefaultState(this.stateManager.getDefaultState().with(FACING, Direction.NORTH));
    }

    @Override
    protected MapCodec<? extends BlockWithEntity> getCodec() {
        return CODEC;
    }

    @Override
    protected VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        Direction facing = state.get(FACING);
        return (facing == Direction.EAST || facing == Direction.WEST) ? SHAPE_EW : SHAPE_NS;
    }

    @Override
    public BlockRenderType getRenderType(BlockState state) {
        return BlockRenderType.MODEL;
    }

    @Nullable
    @Override
    public BlockEntity createBlockEntity(BlockPos pos, BlockState state) {
        return new SwordSteleBlockEntity(pos, state);
    }

    @Override
    public BlockState getPlacementState(ItemPlacementContext ctx) {
        return this.getDefaultState().with(FACING, ctx.getHorizontalPlayerFacing().getOpposite());
    }

    @Override
    protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    protected ItemActionResult onUseWithItem(ItemStack stack, BlockState state, World world, BlockPos pos,
                                             PlayerEntity player, Hand hand, BlockHitResult hit) {
        if (!(world.getBlockEntity(pos) instanceof SwordSteleBlockEntity stele)) {
            return ItemActionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        if (stele.isPreparingInsight()) {
            if (!world.isClient) {
                player.sendMessage(Text.literal("道韵汇聚中...").formatted(Formatting.AQUA), true);
            }
            return ItemActionResult.success(world.isClient);
        }
        if (stele.hasPendingInsight()) {
            return ItemActionResult.success(world.isClient);
        }

        // 1. 供奉本命剑
        if (!stele.hasSword() && (stack.getItem() instanceof SwordItem || stack.isIn(ItemTags.SWORDS))) {
            SwordNurtureData data = stack.get(ModComponents.SWORD_DATA);
            if (data == null || !data.isAwakened()) {
                if (!world.isClient) {
                    player.sendMessage(Text.literal("尚未启灵").formatted(Formatting.YELLOW), true);
                }
                return ItemActionResult.success(world.isClient);
            }
            if (!world.isClient) {
                stele.setStoredSword(stack.copyWithCount(1));
                if (!player.isCreative()) {
                    stack.decrement(1);
                }
                world.playSound(null, pos, ModSounds.SWORD_INSERT, SoundCategory.BLOCKS, 0.9f, 1.05f);
                player.sendMessage(Text.literal("剑立碑前").formatted(Formatting.AQUA), true);
            }
            return ItemActionResult.success(world.isClient);
        }

        // 2. 放入流派引导道印（最多 4 枚）
        if (SwordArt.isDaoSealItem(stack)) {
            if (!world.isClient) {
                if (stele.addSeal(stack)) {
                    if (!player.isCreative()) {
                        stack.decrement(1);
                    }
                    world.playSound(null, pos, SoundEvents.ENTITY_ITEM_FRAME_ADD_ITEM, SoundCategory.BLOCKS, 0.8f, 1.15f);
                } else {
                    player.sendMessage(Text.literal("道印已满").formatted(Formatting.GRAY), true);
                }
            }
            return ItemActionResult.success(world.isClient);
        }

        // 3. 持「悟剑玉」触发空槽悟道三选一
        if (stack.isOf(ModItems.SWORD_INSIGHT_JADE)) {
            if (!world.isClient) {
                if (stele.startInsight(player) && !player.isCreative()) {
                    stack.decrement(1);
                }
            }
            return ItemActionResult.success(world.isClient);
        }

        // 4. 持「忘尘露」洗去末位神通
        if (stack.isOf(ModItems.CLEANSING_DEW)) {
            if (!world.isClient) {
                if (stele.cleanseLastArt(player) && !player.isCreative()) {
                    stack.decrement(1);
                }
            }
            return ItemActionResult.success(world.isClient);
        }

        return ItemActionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
    }

    @Override
    protected ActionResult onUse(BlockState state, World world, BlockPos pos, PlayerEntity player, BlockHitResult hit) {
        if (!(world.getBlockEntity(pos) instanceof SwordSteleBlockEntity stele)) {
            return ActionResult.PASS;
        }
        if (world.isClient) {
            return ActionResult.SUCCESS;
        }
        if (stele.isPreparingInsight()) {
            return ActionResult.CONSUME;
        }
        if (stele.hasPendingInsight()) {
            return ActionResult.CONSUME;
        }
        if (player.isSneaking()) {
            ItemStack seal = stele.removeLastSeal();
            if (!seal.isEmpty()) {
                player.getInventory().offerOrDrop(seal);
                world.playSound(null, pos, SoundEvents.ENTITY_ITEM_FRAME_REMOVE_ITEM, SoundCategory.BLOCKS, 0.8f, 1.0f);
                return ActionResult.CONSUME;
            }
        }
        if (stele.hasSword()) {
            ItemStack sword = stele.getStoredSword();
            stele.setStoredSword(ItemStack.EMPTY);
            player.getInventory().offerOrDrop(sword);
            world.playSound(null, pos, ModSounds.SWORD_DRAW, SoundCategory.BLOCKS, 0.9f, 1.05f);
            return ActionResult.CONSUME;
        }
        return ActionResult.PASS;
    }

    @Override
    protected void onBlockAdded(BlockState state, World world, BlockPos pos, BlockState oldState, boolean notify) {
        super.onBlockAdded(state, world, pos, oldState, notify);
        if (!world.isClient && world instanceof net.minecraft.server.world.ServerWorld sw && sw.getServer() != null) {
            com.starwings.swordnurture.state.SwordSteleIndexState.get(sw.getServer()).registerStele(sw.getRegistryKey(), pos);
        }
    }

    @Override
    protected void onStateReplaced(BlockState state, World world, BlockPos pos, BlockState newState, boolean moved) {
        if (!state.isOf(newState.getBlock())) {
            if (!world.isClient && world instanceof net.minecraft.server.world.ServerWorld sw && sw.getServer() != null) {
                com.starwings.swordnurture.state.SwordSteleIndexState.get(sw.getServer()).removeStele(sw.getRegistryKey(), pos);
            }
            if (world.getBlockEntity(pos) instanceof SwordSteleBlockEntity stele) {
                if (stele.hasSword()) {
                    ItemScatterer.spawn(world, pos.getX(), pos.getY(), pos.getZ(), stele.getStoredSword());
                }
                for (ItemStack seal : stele.getSeals()) {
                    if (!seal.isEmpty()) {
                        ItemScatterer.spawn(world, pos.getX(), pos.getY(), pos.getZ(), seal);
                    }
                }
            }
        }
        super.onStateReplaced(state, world, pos, newState, moved);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(World world, BlockState state, BlockEntityType<T> type) {
        return validateTicker(type, ModBlockEntities.SWORD_STELE, SwordSteleBlockEntity::tick);
    }
}

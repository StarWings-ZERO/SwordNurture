package com.starwings.swordnurture.block;

import com.mojang.serialization.MapCodec;
import com.starwings.swordnurture.block.entity.SwordAltarBlockEntity;
import com.starwings.swordnurture.component.SwordNurtureData;
import com.starwings.swordnurture.item.FormationDiagramItem;
import com.starwings.swordnurture.registry.*;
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
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.DirectionProperty;
import net.minecraft.state.property.Properties;
import net.minecraft.text.Text;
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

public class SwordAltarBlock extends BlockWithEntity {
    public static final DirectionProperty FACING = Properties.HORIZONTAL_FACING;
    public static final MapCodec<SwordAltarBlock> CODEC = createCodec(SwordAltarBlock::new);
    // 四向对称碰撞箱，适配任意水平朝向
    private static final VoxelShape SHAPE = VoxelShapes.union(
            Block.createCuboidShape(0.0, 0.0, 0.0, 16.0, 2.0, 16.0),
            Block.createCuboidShape(1.5, 2.0, 1.5, 14.5, 4.0, 14.5)
    );

    public SwordAltarBlock(Settings settings) {
        super(settings);
        this.setDefaultState(this.stateManager.getDefaultState().with(FACING, Direction.NORTH));
    }

    @Override
    protected MapCodec<? extends BlockWithEntity> getCodec() {
        return CODEC;
    }

    @Override
    protected VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return SHAPE;
    }

    @Override
    public BlockRenderType getRenderType(BlockState state) {
        return BlockRenderType.MODEL;
    }

    @Nullable
    @Override
    public BlockEntity createBlockEntity(BlockPos pos, BlockState state) {
        return new SwordAltarBlockEntity(pos, state);
    }

    @Override
    protected ItemActionResult onUseWithItem(ItemStack stack, BlockState state, World world, BlockPos pos,
                                             PlayerEntity player, Hand hand, BlockHitResult hit) {
        if (!(world.getBlockEntity(pos) instanceof SwordAltarBlockEntity altar)) {
            return ItemActionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }

        // 0. 启灵或突破蓄力进行中，锁定剑坛交互防打断
        if (altar.isAwakening() || altar.isPreparingBreakthrough()) {
            if (!world.isClient) {
                player.sendMessage(Text.literal("剑坛阵法正在运转，请静候..."), true);
            }
            return ItemActionResult.success(world.isClient);
        }

        // 0.5 手持阵图点击剑坛 -> 显示对应阶位的方块虚影（不冒烟）
        if (stack.isOf(ModItems.FORMATION_DIAGRAM)) {
            if (!world.isClient) {
                int targetTier = FormationDiagramItem.getTargetTier(stack);
                FormationHelper.FormationTier currentTier = FormationHelper.detect(world, pos);
                FormationHelper.FormationTier target = FormationHelper.FormationTier.byLevel(targetTier);

                altar.startGuide(targetTier);
                world.playSound(null, pos, SoundEvents.ITEM_BOOK_PAGE_TURN, SoundCategory.BLOCKS, 0.9f, 1.1f);
                player.sendMessage(Text.literal("指引：【" + target.getDisplayName() + "】 | 当前剑坛：【" + currentTier.getDisplayName() + "】(" + currentTier.getQiPerSecond() + " 灵气/秒)"), true);
            }
            return ItemActionResult.success(world.isClient);
        }

        // 0.8 坛空 + 持「忘尘露」右键 -> 斩断旧本命剑血契（防遗失卡死）
        if (!altar.hasSword() && stack.isOf(ModItems.CLEANSING_DEW)) {
            if (!world.isClient && world instanceof ServerWorld serverWorld) {
                com.starwings.swordnurture.state.PlayerBoundSwordState boundState =
                        com.starwings.swordnurture.state.PlayerBoundSwordState.get(serverWorld.getServer());
                if (boundState.unbindSword(player.getUuid())) {
                    if (!player.isCreative()) {
                        stack.decrement(1);
                    }
                    serverWorld.spawnParticles(ParticleTypes.SPLASH, pos.getX() + 0.5, pos.getY() + 0.6, pos.getZ() + 0.5, 28, 0.35, 0.3, 0.35, 0.08);
                    serverWorld.spawnParticles(ParticleTypes.ENCHANT, pos.getX() + 0.5, pos.getY() + 0.8, pos.getZ() + 0.5, 22, 0.35, 0.35, 0.35, 0.3);
                    world.playSound(null, pos, SoundEvents.ITEM_BUCKET_EMPTY, SoundCategory.BLOCKS, 0.9f, 1.15f);
                    player.sendMessage(Text.literal("旧契已断"), true);
                } else {
                    player.sendMessage(Text.literal("无契可断"), true);
                }
            }
            return ItemActionResult.success(world.isClient);
        }

        // 1. 坛空 + 手持剑 -> 优先插剑入坛（防止准星偏到边缘时误放到角上）
        if (!altar.hasSword() && isValidSword(stack)) {
            if (!world.isClient) {
                ItemStack toInsert = stack.copyWithCount(1);
                altar.setStoredSword(toInsert);
                if (!player.isCreative()) {
                    stack.decrement(1);
                }
                world.playSound(null, pos, ModSounds.SWORD_INSERT, SoundCategory.BLOCKS, 1.0f, 1.0f);
            }
            return ItemActionResult.success(world.isClient);
        }

        // 2. 点击四个角区域 -> 放入或取出对应角槽灵材
        int cornerSlot = getCornerSlot(state, pos, hit);
        if (cornerSlot != -1) {
            if (!altar.hasCornerItem(cornerSlot) && !stack.isEmpty()) {
                if (!world.isClient) {
                    altar.setCornerItem(cornerSlot, stack.copyWithCount(1));
                    if (!player.isCreative()) {
                        stack.decrement(1);
                    }
                    world.playSound(null, pos, SoundEvents.ENTITY_ITEM_FRAME_ADD_ITEM, SoundCategory.BLOCKS, 0.8f, 1.1f);
                }
                return ItemActionResult.success(world.isClient);
            }
            if (altar.hasCornerItem(cornerSlot) && stack.isEmpty()) {
                if (!world.isClient) {
                    ItemStack taken = altar.takeCornerItem(cornerSlot);
                    player.setStackInHand(hand, taken);
                    world.playSound(null, pos, SoundEvents.ENTITY_ITEM_FRAME_REMOVE_ITEM, SoundCategory.BLOCKS, 0.8f, 1.1f);
                }
                return ItemActionResult.success(world.isClient);
            }
            // 角槽已满且手持物品时直接拦截，避免误触发末影珍珠投掷/方块放置
            return ItemActionResult.success(world.isClient);
        }

        // 3. 点中央：坛上有剑时的交互分支
        if (altar.hasSword()) {
            SwordNurtureData data = altar.getSwordData();

            // 3A. 未启灵状态（无血契 或 血契未激活）
            if (data == null || !data.isAwakened()) {
                // 四角已摆满 4 颗灵石 + 剑主空手/持灵石点击中央 -> 启动启灵仪式演出
                if (data != null && altar.hasAllCornerSpiritStones() && (stack.isEmpty() || stack.isOf(ModItems.SPIRIT_STONE))) {
                    if (!world.isClient) {
                        if (!data.isOwnedBy(player)) {
                            player.sendMessage(Text.literal("非此剑之主"), true);
                        } else if (altar.startAwakening(player)) {
                            player.sendMessage(Text.literal("引灵启剑..."), true);
                        }
                    }
                    return ItemActionResult.success(world.isClient);
                }

                // 拿灵石点中央但阵法未成 -> 给出引导提示
                if (stack.isOf(ModItems.SPIRIT_STONE)) {
                    if (!world.isClient) {
                        if (data == null) {
                            player.sendMessage(Text.literal("尚未立契"), true);
                        } else {
                            int count = altar.getCornerSpiritStoneCount();
                            player.sendMessage(Text.literal("四象灵石 " + count + "/4"), true);
                        }
                    }
                    return ItemActionResult.success(world.isClient);
                }

                // 其余情况且空手 -> 正常拔剑出坛
                if (stack.isEmpty()) {
                    if (!world.isClient) {
                        ItemStack sword = altar.takeSword();
                        player.setStackInHand(hand, sword);
                        world.playSound(null, pos, ModSounds.SWORD_DRAW, SoundCategory.BLOCKS, 1.0f, 1.0f);
                    }
                    return ItemActionResult.success(world.isClient);
                }

                return ItemActionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
            }

            // 3B. 已启灵状态：灵石仅可置于剑坛四角缓慢吸收，不可直接右键坛心对剑使用
            if (stack.isOf(ModItems.SPIRIT_STONE)) {
                if (!world.isClient) {
                    player.sendMessage(Text.literal("灵石请置于剑坛四角供剑缓慢吸收"), true);
                }
                return ItemActionResult.success(world.isClient);
            }

            // 3B-Plus. 潜行 + 空手右键 -> 触发境界突破（生成三张浮空金纸）
            if (stack.isEmpty() && player.isSneaking()) {
                if (!world.isClient) {
                    altar.startBreakthrough(player);
                }
                return ItemActionResult.success(world.isClient);
            }

            // 3C. 已启灵状态 + 空手 -> 拔剑出坛
            if (stack.isEmpty()) {
                if (!world.isClient) {
                    ItemStack sword = altar.takeSword();
                    player.setStackInHand(hand, sword);
                    world.playSound(null, pos, ModSounds.SWORD_DRAW, SoundCategory.BLOCKS, 1.0f, 1.0f);
                }
                return ItemActionResult.success(world.isClient);
            }
        }

        return ItemActionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
    }

    private int getCornerSlot(BlockState state, BlockPos pos, BlockHitResult hit) {
        double dx = hit.getPos().x - pos.getX() - 0.5;
        double dz = hit.getPos().z - pos.getZ() - 0.5;
        if (Math.abs(dx) <= 0.22 || Math.abs(dz) <= 0.22) {
            return -1;
        }

        Direction facing = state.get(FACING);
        double rx, rz;
        switch (facing) {
            case EAST -> { rx = dz;  rz = -dx; }
            case SOUTH -> { rx = -dx; rz = -dz; }
            case WEST -> { rx = -dz; rz = dx;  }
            default -> { rx = dx;  rz = dz;  } // NORTH
        }

        if (rz < 0) {
            return rx < 0 ? 0 : 1; // 0: 前右, 1: 前左
        } else {
            return rx < 0 ? 2 : 3; // 2: 后右, 3: 后左
        }
    }

    @Override
    protected void onStateReplaced(BlockState state, World world, BlockPos pos, BlockState newState, boolean moved) {
        if (!state.isOf(newState.getBlock())) {
            if (world.getBlockEntity(pos) instanceof SwordAltarBlockEntity altar) {
                if (altar.hasSword()) {
                    ItemScatterer.spawn(world, pos.getX(), pos.getY(), pos.getZ(), altar.takeSword());
                }
                for (int i = 0; i < SwordAltarBlockEntity.CORNER_SLOT_COUNT; i++) {
                    if (altar.hasCornerItem(i)) {
                        ItemScatterer.spawn(world, pos.getX(), pos.getY(), pos.getZ(), altar.takeCornerItem(i));
                    }
                }
            }
            if (world instanceof net.minecraft.server.world.ServerWorld sw && sw.getServer() != null) {
                com.starwings.swordnurture.state.SwordAltarIndexState indexState =
                        com.starwings.swordnurture.state.SwordAltarIndexState.get(sw.getServer());
                indexState.removeAltarEntryByPos(sw.getRegistryKey(), pos);
                indexState.removeLastAltarByPos(sw.getRegistryKey(), pos);
            }
            super.onStateReplaced(state, world, pos, newState, moved);
        }
    }

    private boolean isValidSword(ItemStack stack) {
        return !stack.isEmpty() && (stack.isIn(ItemTags.SWORDS) || stack.getItem() instanceof SwordItem);
    }

    @Override
    protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState getPlacementState(ItemPlacementContext ctx) {
        // 使剑坛正面朝向玩家
        return this.getDefaultState().with(FACING, ctx.getHorizontalPlayerFacing().getOpposite());
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(World world, BlockState state, BlockEntityType<T> type) {
        return validateTicker(type, ModBlockEntities.SWORD_ALTAR, SwordAltarBlockEntity::tick);
    }
}
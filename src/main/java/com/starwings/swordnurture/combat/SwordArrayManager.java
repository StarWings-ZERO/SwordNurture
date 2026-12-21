package com.starwings.swordnurture.combat;

import com.starwings.swordnurture.component.SwordArt;
import com.starwings.swordnurture.component.SwordNurtureData;
import com.starwings.swordnurture.entity.AutoAttackSwordEntity;
import com.starwings.swordnurture.entity.SwordArrayEntity;
import com.starwings.swordnurture.entity.SwordMountEntity;
import com.starwings.swordnurture.flight.SwordFlightManager;
import com.starwings.swordnurture.registry.ModComponents;
import com.starwings.swordnurture.registry.ModEntities;
import com.starwings.swordnurture.registry.ModSounds;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.block.BlockState;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 守护系玄品神通「插剑成阵」（{@code sword_sanctuary}）管理器：
 * <ul>
 *     <li>于 X 轮盘选定后按 C 释放，将本命剑直插身前/脚下大地化作阵眼，展开半径 5 格的剑气庇护界域。</li>
 *     <li>右键阵眼实剑可随时拔剑收阵；支持与五灵属性共鸣（金破甲增伤 / 木双倍回血 / 水降耗凝霜 / 火焚敌反火花 / 土高减伤与护盾）。</li>
 * </ul>
 */
public final class SwordArrayManager {
    public static final int OPEN_BASE_COST = 15;
    public static final int MIN_START_ENERGY = 25;
    public static final int COOLDOWN_TICKS = 200; // 10 秒冷却

    private static final Map<UUID, SwordArrayEntity> ACTIVE_ARRAYS = new HashMap<>();
    private static final Map<UUID, Long> COOLDOWN_UNTIL = new HashMap<>();

    private SwordArrayManager() {
    }

    public static void register() {
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            ServerPlayerEntity player = handler.player;
            SwordArrayEntity array = ACTIVE_ARRAYS.remove(player.getUuid());
            if (array != null && !array.isReturnedHandled()) {
                ItemStack stack = array.takeHostedSword();
                array.discard();
                giveSwordSafely(player, stack);
            }
            COOLDOWN_UNTIL.remove(player.getUuid());
        });

        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (entity instanceof ServerPlayerEntity player) {
                SwordArrayEntity array = ACTIVE_ARRAYS.remove(player.getUuid());
                if (array != null && !array.isReturnedHandled()) {
                    ItemStack stack = array.takeHostedSword();
                    array.discard();
                    giveSwordSafely(player, stack);
                }
            }
        });

        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            for (UUID uuid : List.copyOf(ACTIVE_ARRAYS.keySet())) {
                ServerPlayerEntity player = server.getPlayerManager().getPlayer(uuid);
                SwordArrayEntity array = ACTIVE_ARRAYS.remove(uuid);
                if (array != null && !array.isReturnedHandled()) {
                    ItemStack stack = array.takeHostedSword();
                    array.discard();
                    if (player != null) {
                        giveSwordSafely(player, stack);
                    }
                }
            }
            COOLDOWN_UNTIL.clear();
        });
    }

    public static SwordArrayEntity getActiveArray(ServerPlayerEntity player) {
        if (player == null) {
            return null;
        }
        SwordArrayEntity array = ACTIVE_ARRAYS.get(player.getUuid());
        if (array == null || array.isRemoved() || array.isReturnedHandled()) {
            return null;
        }
        return array;
    }

    /**
     * 供「剑来 / 剑来·破界」从插剑成阵中抽离本命剑进行飞剑召回，不重复发剑。
     */
    public static ItemStack extractSwordForRecall(ServerPlayerEntity player, SwordArrayEntity array) {
        if (array == null || array.isReturnedHandled()) {
            return ItemStack.EMPTY;
        }
        UUID ownerUuid = array.getOwnerUuid();
        if (ownerUuid != null && ACTIVE_ARRAYS.get(ownerUuid) == array) {
            ACTIVE_ARRAYS.remove(ownerUuid);
        }
        ItemStack out = array.takeHostedSword();
        array.discard();
        if (player != null) {
            COOLDOWN_UNTIL.put(player.getUuid(), player.getServerWorld().getTime() + COOLDOWN_TICKS);
        }
        return out;
    }

    public static boolean isPlayerInsideOwnSanctuary(ServerPlayerEntity player) {
        return getActiveSanctuaryContaining(player) != null;
    }

    /**
     * 计算玩家身处自身剑阵内时的受击伤害倍率（常规 0.80f；土灵共鸣 0.65f；不在阵内 1.0f）。
     */
    public static float getSanctuaryDamageMultiplier(ServerPlayerEntity player) {
        SwordArrayEntity array = getActiveSanctuaryContaining(player);
        if (array == null) {
            return 1.0f;
        }
        return SwordArt.ELEMENT_EARTH.getId().equals(array.getActiveElementId()) ? 0.65f : 0.80f;
    }

    private static SwordArrayEntity getActiveSanctuaryContaining(ServerPlayerEntity player) {
        if (player == null || !player.isAlive()) {
            return null;
        }
        SwordArrayEntity array = ACTIVE_ARRAYS.get(player.getUuid());
        if (array == null || array.isRemoved() || array.getWorld() != player.getWorld()) {
            return null;
        }
        double dx = player.getX() - array.getX();
        double dz = player.getZ() - array.getZ();
        double dy = Math.abs(player.getY() - array.getY());
        double r = array.getArrayRadius();
        return (dx * dx + dz * dz <= r * r && dy <= 4.0) ? array : null;
    }

    public static void triggerSwordSanctuary(ServerPlayerEntity player) {
        if (player == null || !player.isAlive() || player.isSpectator()) {
            return;
        }
        if (VoidWalkManager.isVoidWalking(player) || SkyCleaveManager.isCharging(player) || SpaceArtsManager.isDashing(player)) {
            return;
        }
        boolean ridingSword = player.getVehicle() instanceof SwordMountEntity;
        if (player.hasVehicle() && !ridingSword) {
            player.sendMessage(Text.literal("请先离开当前坐骑，再施展「插剑成阵」！").formatted(Formatting.YELLOW), true);
            return;
        }

        ServerWorld world = player.getServerWorld();
        UUID uuid = player.getUuid();
        long now = world.getTime();
        long cdUntil = COOLDOWN_UNTIL.getOrDefault(uuid, 0L);
        if (cdUntil > now) {
            double sec = (cdUntil - now) / 20.0;
            player.sendMessage(Text.literal(String.format("「插剑成阵」调息中（剩余 %.1f 秒）", sec)).formatted(Formatting.GRAY), true);
            return;
        }

        // 必须主手实际握持领悟「插剑成阵」的本命剑方可插剑（剑已在阵眼或不在主手时不触发重插）
        ItemStack mainHand = player.getMainHandStack();
        SwordNurtureData mainData = SwordCombatHelper.getActiveOwnedData(player, mainHand);
        if (mainData == null || !mainData.arts().contains(SwordArt.SWORD_SANCTUARY.getId())) {
            SwordArrayEntity active = getActiveArray(player);
            if (active != null) {
                player.sendMessage(
                        Text.literal("剑在阵眼，右键拔剑或按 [")
                                .append(Text.keybind("key.swordnurture.sword_come"))
                                .append("] 召回").formatted(Formatting.AQUA),
                        true
                );
            } else {
                player.sendMessage(Text.literal("请先将领悟「插剑成阵」的本命剑握在主手！").formatted(Formatting.GRAY), true);
            }
            return;
        }

        if (mainData.isSpiritOverdrafted()) {
            player.sendMessage(
                    Text.literal(String.format("佩剑正处于灵力透支状态（剩余 %.1f 秒），无法布阵！",
                            mainData.getOverdraftRemainingSeconds())).formatted(Formatting.RED),
                    true
            );
            return;
        }

        int openCost = computeOpenCost(mainData);
        int minReq = Math.max(MIN_START_ENERGY, openCost);
        if (mainData.spiritEnergy() < minReq) {
            player.sendMessage(
                    Text.literal("剑身灵力不足（至少需要 " + minReq + " 点），难以插剑成阵！").formatted(Formatting.RED),
                    true
            );
            return;
        }

        // 先定位合适落剑地面（优先身前 1.35 格，其次脚下，允许向下探测 3 格寻找实体顶面）
        Vec3d plantPos = findPlantGroundPos(world, player);
        if (plantPos == null) {
            player.sendMessage(Text.literal("附近无坚实地面可供插剑成阵！").formatted(Formatting.GRAY), true);
            return;
        }

        // 若场上已有旧剑阵（例如玩家手握另一把插剑成阵佩剑），先静默收阵归剑
        SwordArrayEntity existing = ACTIVE_ARRAYS.remove(uuid);
        if (existing != null && !existing.isReturnedHandled()) {
            ItemStack oldStack = existing.takeHostedSword();
            existing.discard();
            giveSwordSafely(player, oldStack);
        }

        // 从主手取出实剑插入大地（不复制、不丢剑）
        PlayerInventory inv = player.getInventory();
        ItemStack extracted = inv.removeStack(inv.selectedSlot, 1);
        inv.markDirty();
        if (extracted.isEmpty()) {
            return;
        }

        SwordNurtureData currentData = extracted.get(ModComponents.SWORD_DATA);
        if (currentData != null) {
            extracted.set(ModComponents.SWORD_DATA, currentData.withAddedSpiritEnergy(-openCost));
        }
        SwordCombatHelper.updatePlayerAttributes(player, player.getMainHandStack());

        SwordArrayEntity array = new SwordArrayEntity(ModEntities.SWORD_ARRAY, world);
        array.setPosition(plantPos.x, plantPos.y, plantPos.z);
        array.initArray(player, extracted, player.getYaw());
        world.spawnEntity(array);
        ACTIVE_ARRAYS.put(uuid, array);

        player.swingHand(Hand.MAIN_HAND, true);

        world.playSound(null, plantPos.x, plantPos.y + 0.5, plantPos.z,
                SoundEvents.BLOCK_ANVIL_LAND, SoundCategory.PLAYERS, 0.28f, 1.55f);
        world.playSound(null, plantPos.x, plantPos.y + 0.5, plantPos.z,
                ModSounds.SWORD_CALL, SoundCategory.PLAYERS, 0.72f, 1.25f);
        world.playSound(null, plantPos.x, plantPos.y + 0.5, plantPos.z,
                SoundEvents.BLOCK_AMETHYST_BLOCK_RESONATE, SoundCategory.PLAYERS, 0.80f, 1.15f);

        String elemLabel = "";
        Formatting msgColor = Formatting.AQUA;
        if (currentData != null && currentData.elementActive()) {
            SwordArt elem = SwordArt.getSwordElement(currentData);
            if (elem != null) {
                elemLabel = " · " + elem.getDisplayName() + "共鸣";
                msgColor = elem.getCategory().getColor();
            }
        }
        player.sendMessage(
                Text.literal("「插剑成阵" + elemLabel + "！」右键阵眼实剑可随时拔剑收阵（耗灵 " + openCost + "）")
                        .formatted(msgColor),
                true
        );
    }

    public static void pullSwordOut(ServerPlayerEntity player, SwordArrayEntity array) {
        if (player == null || array == null || array.isReturnedHandled()) {
            return;
        }
        onArrayEnded(player.getServerWorld(), player, array, true);
    }

    public static void onArrayEnded(ServerWorld world, ServerPlayerEntity owner, SwordArrayEntity array, boolean playSound) {
        if (array == null || array.isReturnedHandled()) {
            return;
        }
        UUID ownerUuid = array.getOwnerUuid();
        if (ownerUuid != null && ACTIVE_ARRAYS.get(ownerUuid) == array) {
            ACTIVE_ARRAYS.remove(ownerUuid);
        }

        ItemStack sword = array.takeHostedSword();
        Vec3d pos = array.getPos();
        array.discard();

        if (owner != null) {
            giveSwordSafely(owner, sword);
            SwordCombatHelper.updatePlayerAttributes(owner, owner.getMainHandStack());
            COOLDOWN_UNTIL.put(owner.getUuid(), world.getTime() + COOLDOWN_TICKS);
            if (playSound) {
                world.playSound(null, pos.x, pos.y + 0.8, pos.z,
                        ModSounds.SWORD_DRAW, SoundCategory.PLAYERS, 0.65f, 1.28f);
                owner.sendMessage(Text.literal("剑阵已收：本命剑归返入鞘").formatted(Formatting.GRAY), true);
            }
        } else if (!sword.isEmpty()) {
            net.minecraft.entity.ItemEntity drop = new net.minecraft.entity.ItemEntity(world, pos.x, pos.y + 0.4, pos.z, sword);
            drop.setPickupDelay(10);
            world.spawnEntity(drop);
        }
    }

    private static Vec3d findPlantGroundPos(ServerWorld world, ServerPlayerEntity player) {
        float yawRad = player.getYaw() * MathHelper.RADIANS_PER_DEGREE;
        double fx = -MathHelper.sin(yawRad);
        double fz = MathHelper.cos(yawRad);

        double[][] candidates = {
                {player.getX() + fx * 1.35, player.getZ() + fz * 1.35},
                {player.getX(), player.getZ()}
        };
        int startY = MathHelper.floor(player.getY() + 0.8);
        BlockPos.Mutable mut = new BlockPos.Mutable();

        for (double[] c : candidates) {
            int bx = MathHelper.floor(c[0]);
            int bz = MathHelper.floor(c[1]);
            for (int y = startY; y >= startY - 3; y--) {
                mut.set(bx, y, bz);
                BlockState state = world.getBlockState(mut);
                VoxelShape shape = state.getCollisionShape(world, mut);
                if (!shape.isEmpty()) {
                    double topY = y + shape.getMax(Direction.Axis.Y);
                    BlockPos above = mut.up();
                    if (world.getBlockState(above).getCollisionShape(world, above).isEmpty()) {
                        return new Vec3d(c[0], topY, c[1]);
                    }
                }
            }
        }
        return null;
    }

    private static ItemStack extractSwordStack(ServerPlayerEntity player, ResolvedSword resolved) {
        return switch (resolved.source()) {
            case MAIN_HAND -> {
                PlayerInventory inv = player.getInventory();
                ItemStack stack = inv.removeStack(inv.selectedSlot, 1);
                inv.markDirty();
                yield stack;
            }
            case PATROL -> SwordPatrolManager.suspendPatrolForVoidWalk(player);
            case MOUNT -> {
                SwordMountEntity mount = resolved.mount();
                ItemStack stack = mount.getHostedSword().copy();
                mount.clearHostedSword();
                mount.markReturnedHandled();
                player.stopRiding();
                mount.discard();
                yield stack;
            }
            case INVENTORY -> {
                PlayerInventory inv = player.getInventory();
                ItemStack stack = inv.removeStack(resolved.invSlot(), 1);
                inv.markDirty();
                yield stack;
            }
        };
    }

    private static void giveSwordSafely(ServerPlayerEntity player, ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return;
        }
        PlayerInventory inv = player.getInventory();
        if (inv.getMainHandStack().isEmpty()) {
            inv.setStack(inv.selectedSlot, stack);
            inv.markDirty();
            return;
        }
        if (!inv.insertStack(stack)) {
            player.dropItem(stack, false);
        } else {
            inv.markDirty();
        }
    }

    private static int computeOpenCost(SwordNurtureData data) {
        float mult = 1.0f;
        if (data.elementActive() && data.arts().contains(SwordArt.ELEMENT_WATER.getId())) {
            mult *= 0.80f;
        }
        if ("通玄".equals(data.temperament())) {
            mult *= 0.85f;
        }
        return Math.max(1, Math.round(OPEN_BASE_COST * mult));
    }

    /**
     * 选剑优先级：主手中的剑 -> 剑巡中的剑 -> 脚下御剑 -> 背包里的剑。
     */
    private static ResolvedSword resolveBestSanctuarySword(ServerPlayerEntity player) {
        String artId = SwordArt.SWORD_SANCTUARY.getId();
        ItemStack mainHand = player.getMainHandStack();
        SwordNurtureData mainData = SwordCombatHelper.getActiveOwnedData(player, mainHand);
        if (mainData != null && mainData.arts().contains(artId)) {
            return new ResolvedSword(mainHand, mainData, SwordSource.MAIN_HAND, -1, null, null);
        }

        AutoAttackSwordEntity patrol = SwordPatrolManager.getActivePatrolEntity(player);
        if (patrol != null) {
            ItemStack patrolStack = patrol.getHostedSword();
            SwordNurtureData patrolData = SwordCombatHelper.getActiveOwnedData(player, patrolStack);
            if (patrolData != null && patrolData.arts().contains(artId)) {
                return new ResolvedSword(patrolStack, patrolData, SwordSource.PATROL, -1, patrol, null);
            }
        }

        if (player.getVehicle() instanceof SwordMountEntity mount) {
            ItemStack mountStack = mount.getHostedSword();
            SwordNurtureData mountData = SwordCombatHelper.getActiveOwnedData(player, mountStack);
            if (mountData != null && mountData.arts().contains(artId)) {
                return new ResolvedSword(mountStack, mountData, SwordSource.MOUNT, -1, null, mount);
            }
        }

        PlayerInventory inv = player.getInventory();
        int bestSlot = -1;
        SwordNurtureData bestData = null;
        for (int i = 0; i < inv.size(); i++) {
            if (i == inv.selectedSlot) {
                continue;
            }
            ItemStack stack = inv.getStack(i);
            SwordNurtureData data = SwordCombatHelper.getActiveOwnedData(player, stack);
            if (data == null || !data.arts().contains(artId)) {
                continue;
            }
            if (bestData == null || data.realm() > bestData.realm()
                    || (data.realm() == bestData.realm() && data.spiritEnergy() > bestData.spiritEnergy())) {
                bestSlot = i;
                bestData = data;
            }
        }
        if (bestSlot >= 0) {
            return new ResolvedSword(inv.getStack(bestSlot), bestData, SwordSource.INVENTORY, bestSlot, null, null);
        }
        return null;
    }

    private enum SwordSource {
        MAIN_HAND,
        PATROL,
        MOUNT,
        INVENTORY
    }

    private record ResolvedSword(
            ItemStack stack,
            SwordNurtureData data,
            SwordSource source,
            int invSlot,
            AutoAttackSwordEntity patrol,
            SwordMountEntity mount
    ) {
    }
}

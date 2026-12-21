package com.starwings.swordnurture.combat;

import com.starwings.swordnurture.component.SwordArt;
import com.starwings.swordnurture.component.SwordNurtureData;
import com.starwings.swordnurture.entity.AutoAttackSwordEntity;
import com.starwings.swordnurture.network.SyncPatrolStatePayload;
import com.starwings.swordnurture.registry.ModComponents;
import com.starwings.swordnurture.registry.ModEntities;
import com.starwings.swordnurture.registry.ModSounds;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.mob.Monster;
import net.minecraft.entity.passive.IronGolemEntity;
import net.minecraft.entity.passive.MerchantEntity;
import net.minecraft.entity.passive.PassiveEntity;
import net.minecraft.entity.passive.TameableEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.Box;

import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 「剑巡」（{@code sword_patrol}）实剑出鞘巡护管理器：
 * <ul>
 *     <li>在轮盘开启「剑巡」时，将背包中领悟「剑巡」的真实佩剑取出托管于 {@link AutoAttackSwordEntity}，
 *         使佩剑离包悬浮于剑主身侧巡护；关闭时真实佩剑归还背包。</li>
 *     <li>发现 12 格内交战目标后驱动飞剑连续出招，招罢若战圈尚有敌手则绕敌游弋连击，直至周边肃清才返回身侧。</li>
 *     <li>断线、死亡与停服均保证托管佩剑安全退回或掉落，绝不丢失。</li>
 * </ul>
 */
public class SwordPatrolManager {
    private static final double SEARCH_RANGE = 12.0;
    private static final int ENGAGEMENT_WINDOW_TICKS = 200;

    private static final Set<UUID> PATROL_ENABLED = new HashSet<>();
    private static final Map<UUID, Long> COOLDOWN_UNTIL_TICK = new HashMap<>();
    private static final Map<UUID, AutoAttackSwordEntity> ACTIVE_SWORDS = new HashMap<>();
    private static final Map<UUID, Integer> LAST_ATTACK_MODE = new HashMap<>();

    public static void register() {
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) ->
                syncToClient(handler.player)
        );

        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            ServerPlayerEntity player = handler.player;
            UUID uuid = player.getUuid();
            AutoAttackSwordEntity sword = ACTIVE_SWORDS.remove(uuid);
            if (sword != null && !sword.isReturnedHandled()) {
                ItemStack copy = sword.takeHostedSword();
                sword.discard();
                giveSwordSilently(player, copy);
            }
            PATROL_ENABLED.remove(uuid);
            COOLDOWN_UNTIL_TICK.remove(uuid);
            LAST_ATTACK_MODE.remove(uuid);
        });

        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (!(entity instanceof ServerPlayerEntity player)) {
                return;
            }
            UUID uuid = player.getUuid();
            AutoAttackSwordEntity sword = ACTIVE_SWORDS.remove(uuid);
            if (sword != null && !sword.isReturnedHandled()) {
                ItemStack stack = sword.takeHostedSword();
                sword.discard();
                if (!stack.isEmpty()) {
                    player.dropItem(stack, true, false);
                }
            }
            PATROL_ENABLED.remove(uuid);
            COOLDOWN_UNTIL_TICK.remove(uuid);
            LAST_ATTACK_MODE.remove(uuid);
            syncToClient(player);
        });

        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            for (UUID uuid : List.copyOf(ACTIVE_SWORDS.keySet())) {
                ServerPlayerEntity player = server.getPlayerManager().getPlayer(uuid);
                AutoAttackSwordEntity sword = ACTIVE_SWORDS.remove(uuid);
                if (sword != null && !sword.isReturnedHandled()) {
                    ItemStack stack = sword.takeHostedSword();
                    sword.discard();
                    if (player != null) {
                        giveSwordSilently(player, stack);
                    }
                }
            }
            PATROL_ENABLED.clear();
        });

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            long tick = server.getTicks();
            if (tick % 2 != 0) {
                return;
            }
            for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
                tickPlayerPatrol(player, tick);
            }
        });
    }

    public static boolean isPatrolEnabled(ServerPlayerEntity player) {
        return PATROL_ENABLED.contains(player.getUuid());
    }

    public static AutoAttackSwordEntity getActivePatrolEntity(ServerPlayerEntity player) {
        AutoAttackSwordEntity sword = ACTIVE_SWORDS.get(player.getUuid());
        if (sword == null || sword.isRemoved()) {
            return null;
        }
        return sword;
    }

    public static ItemStack getActivePatrolSword(ServerPlayerEntity player) {
        AutoAttackSwordEntity sword = getActivePatrolEntity(player);
        return sword == null ? ItemStack.EMPTY : sword.getHostedSword();
    }

    public static boolean togglePatrol(ServerPlayerEntity player) {
        UUID uuid = player.getUuid();
        if (isPatrolEnabled(player)) {
            disableAndReturnSword(player, true);
            return false;
        }

        int slot = findBestPatrolSwordSlot(player);
        if (slot < 0) {
            player.sendMessage(Text.literal("背包中暂无领悟「剑巡」的空闲佩剑！").formatted(Formatting.RED), true);
            return false;
        }

        PlayerInventory inv = player.getInventory();
        ItemStack extracted = inv.removeStack(slot, 1);
        inv.markDirty();
        SwordCombatHelper.updatePlayerAttributes(player, player.getMainHandStack());

        ServerWorld world = player.getServerWorld();
        AutoAttackSwordEntity sword = new AutoAttackSwordEntity(ModEntities.AUTO_ATTACK_SWORD, world);
        sword.initPatrol(player, extracted);
        world.spawnEntity(sword);

        ACTIVE_SWORDS.put(uuid, sword);
        PATROL_ENABLED.add(uuid);
        syncToClient(player);

        world.playSound(null, player.getX(), player.getEyeY(), player.getZ(),
                ModSounds.SWORD_CALL, SoundCategory.PLAYERS, 0.38f, 1.45f);
        player.sendMessage(Text.literal("剑巡已开启：佩剑离鞘护卫身侧").formatted(Formatting.AQUA), true);
        SwordWisdomManager.onPatrolToggle(player, extracted, true);
        return true;
    }

    private static void disableAndReturnSword(ServerPlayerEntity player, boolean playSound) {
        UUID uuid = player.getUuid();
        PATROL_ENABLED.remove(uuid);
        COOLDOWN_UNTIL_TICK.remove(uuid);
        LAST_ATTACK_MODE.remove(uuid);

        ItemStack returned = ItemStack.EMPTY;
        AutoAttackSwordEntity sword = ACTIVE_SWORDS.remove(uuid);
        if (sword != null && !sword.isReturnedHandled()) {
            returned = sword.takeHostedSword();
            sword.discard();
            giveSwordSilently(player, returned);
            SwordCombatHelper.updatePlayerAttributes(player, player.getMainHandStack());
        }

        syncToClient(player);
        if (playSound) {
            player.getServerWorld().playSound(null, player.getX(), player.getEyeY(), player.getZ(),
                    ModSounds.SWORD_DRAW, SoundCategory.PLAYERS, 0.45f, 1.25f);
            player.sendMessage(Text.literal("剑巡已关闭：佩剑归返入包").formatted(Formatting.GRAY), true);
            if (!returned.isEmpty()) {
                SwordWisdomManager.onPatrolToggle(player, returned, false);
            }
        }
    }

    public static void syncToClient(ServerPlayerEntity player) {
        ServerPlayNetworking.send(player, new SyncPatrolStatePayload(isPatrolEnabled(player)));
    }

    private static void tickPlayerPatrol(ServerPlayerEntity player, long currentTick) {
        UUID playerUuid = player.getUuid();
        if (!isPatrolEnabled(player)) {
            return;
        }
        if (!player.isAlive() || player.isSpectator()) {
            return;
        }

        ServerWorld world = player.getServerWorld();
        AutoAttackSwordEntity sword = ACTIVE_SWORDS.get(playerUuid);
        if (sword == null || sword.isRemoved()) {
            ACTIVE_SWORDS.remove(playerUuid);
            PATROL_ENABLED.remove(playerUuid);
            syncToClient(player);
            return;
        }

        // 跨维度切换（如穿过传送门）时将托管实剑转移至新世界实体
        if (sword.getWorld() != world) {
            ItemStack transferStack = sword.takeHostedSword();
            sword.discard();
            if (transferStack.isEmpty()) {
                ACTIVE_SWORDS.remove(playerUuid);
                PATROL_ENABLED.remove(playerUuid);
                syncToClient(player);
                return;
            }
            AutoAttackSwordEntity newSword = new AutoAttackSwordEntity(ModEntities.AUTO_ATTACK_SWORD, world);
            newSword.initPatrol(player, transferStack);
            world.spawnEntity(newSword);
            ACTIVE_SWORDS.put(playerUuid, newSword);
            sword = newSword;
        }

        if (!sword.isHovering() || !sword.hasEnoughSpirit() || currentTick % 4 != 0) {
            return;
        }

        long cooldownUntil = COOLDOWN_UNTIL_TICK.getOrDefault(playerUuid, 0L);
        if (currentTick < cooldownUntil) {
            return;
        }

        LivingEntity target = findEngagedTarget(player);
        if (target == null) {
            return;
        }

        SwordNurtureData data = sword.getHostedData();
        if (data == null) {
            return;
        }

        COOLDOWN_UNTIL_TICK.put(playerUuid, currentTick + 16L);
        int attackMode = chooseAttackMode(player, target);
        float damage = AutoAttackSwordEntity.computePatrolDamage(data);
        sword.launchAttack(target, attackMode, damage);
    }

    public static int chooseAttackMode(ServerPlayerEntity player, LivingEntity primaryTarget) {
        UUID uuid = player.getUuid();
        int lastMode = LAST_ATTACK_MODE.getOrDefault(uuid, -1);

        // 若刚刚将目标挑飞至半空，顺势衔接御空坠斩或三叠连刺打出浮空连击
        if (lastMode == AutoAttackSwordEntity.MODE_UPPERCUT_LAUNCH && !primaryTarget.isOnGround()) {
            int followUp = player.getRandom().nextBoolean()
                    ? AutoAttackSwordEntity.MODE_ASCENDING_PLUNGE
                    : AutoAttackSwordEntity.MODE_TRIPLE_FLURRY;
            LAST_ATTACK_MODE.put(uuid, followUp);
            return followUp;
        }

        List<LivingEntity> cluster = player.getServerWorld().getEntitiesByClass(
                LivingEntity.class,
                primaryTarget.getBoundingBox().expand(2.8),
                extra -> extra != primaryTarget && isValidEngagedTarget(player, extra)
        );
        if (!cluster.isEmpty() && lastMode != AutoAttackSwordEntity.MODE_ARC_SLASH) {
            LAST_ATTACK_MODE.put(uuid, AutoAttackSwordEntity.MODE_ARC_SLASH);
            return AutoAttackSwordEntity.MODE_ARC_SLASH;
        }

        // 在 5 种剑招间均匀轮换切换（避免连续重复同一招式）
        int nextMode = (lastMode + 1 + player.getRandom().nextInt(4)) % 5;
        if (nextMode == lastMode) {
            nextMode = (lastMode + 1) % 5;
        }
        LAST_ATTACK_MODE.put(uuid, nextMode);
        return nextMode;
    }

    public static LivingEntity findEngagedTarget(ServerPlayerEntity player) {
        ServerWorld world = player.getServerWorld();
        Box searchBox = player.getBoundingBox().expand(SEARCH_RANGE);
        List<LivingEntity> candidates = world.getEntitiesByClass(
                LivingEntity.class,
                searchBox,
                entity -> isValidEngagedTarget(player, entity)
        );
        return candidates.stream()
                .min(Comparator.comparingDouble(entity -> entity.squaredDistanceTo(player)))
                .orElse(null);
    }

    public static boolean isValidEngagedTarget(ServerPlayerEntity player, LivingEntity target) {
        if (target == player || !target.isAlive() || target.isSpectator()) {
            return false;
        }
        if (target.squaredDistanceTo(player) > SEARCH_RANGE * SEARCH_RANGE) {
            return false;
        }
        if (!player.canSee(target)) {
            return false;
        }
        if (player.isTeammate(target)) {
            return false;
        }
        if (target instanceof MerchantEntity || target instanceof IronGolemEntity) {
            return false;
        }
        if (target instanceof TameableEntity tame && tame.isTamed()) {
            return false;
        }
        if (target instanceof PlayerEntity otherPlayer && !player.shouldDamagePlayer(otherPlayer)) {
            return false;
        }

        boolean hitByPlayer = (target.getAttacker() == player && (target.age - target.getLastAttackedTime()) <= ENGAGEMENT_WINDOW_TICKS)
                || (player.getAttacking() == target && (player.age - player.getLastAttackTime()) <= ENGAGEMENT_WINDOW_TICKS);
        boolean attackingPlayer = (player.getAttacker() == target && (player.age - player.getLastAttackedTime()) <= ENGAGEMENT_WINDOW_TICKS)
                || (target instanceof MobEntity mob && mob.getTarget() == player);

        if (!hitByPlayer && !attackingPlayer) {
            return false;
        }

        if (target instanceof PassiveEntity && !(target instanceof Monster) && !attackingPlayer) {
            return false;
        }

        return true;
    }

    public static void recallPatrolSilently(ServerPlayerEntity player) {
        if (player != null && isPatrolEnabled(player)) {
            disableAndReturnSword(player, false);
        }
    }

    /**
     * 虚空行走期间暂存剑巡飞剑：直接移除现世飞剑实体并交由调用方托管物品栈，
     * 既不占用背包格子（满包也不会掉落），也避免飞剑滞留现世暴露位置。
     */
    public static ItemStack suspendPatrolForVoidWalk(ServerPlayerEntity player) {
        if (player == null) {
            return ItemStack.EMPTY;
        }
        UUID uuid = player.getUuid();
        PATROL_ENABLED.remove(uuid);
        COOLDOWN_UNTIL_TICK.remove(uuid);
        LAST_ATTACK_MODE.remove(uuid);

        ItemStack suspended = ItemStack.EMPTY;
        AutoAttackSwordEntity sword = ACTIVE_SWORDS.remove(uuid);
        if (sword != null && !sword.isReturnedHandled()) {
            suspended = sword.takeHostedSword();
            sword.discard();
        }
        syncToClient(player);
        return suspended;
    }

    /**
     * 退出虚空行走后无缝恢复被暂存的剑巡飞剑（不依赖背包空位）。
     */
    public static void resumePatrolFromVoidWalk(ServerPlayerEntity player, ItemStack suspendedSword) {
        if (player == null || suspendedSword == null || suspendedSword.isEmpty()) {
            return;
        }
        if (!player.isAlive() || isPatrolEnabled(player)) {
            giveSwordSilently(player, suspendedSword);
            return;
        }
        ServerWorld world = player.getServerWorld();
        AutoAttackSwordEntity sword = new AutoAttackSwordEntity(ModEntities.AUTO_ATTACK_SWORD, world);
        sword.initPatrol(player, suspendedSword);
        world.spawnEntity(sword);

        UUID uuid = player.getUuid();
        ACTIVE_SWORDS.put(uuid, sword);
        PATROL_ENABLED.add(uuid);
        syncToClient(player);
    }

    /**
     * 断线/死亡/关服时安全归还虚空行走暂存的剑巡佩剑，防止丢剑。
     */
    public static void returnSuspendedPatrol(ServerPlayerEntity player, ItemStack suspendedSword) {
        if (player == null || suspendedSword == null || suspendedSword.isEmpty()) {
            return;
        }
        giveSwordSilently(player, suspendedSword);
    }

    private static int findBestPatrolSwordSlot(ServerPlayerEntity player) {
        PlayerInventory inv = player.getInventory();
        // 1. 优先主手中的剑
        int selected = inv.selectedSlot;
        if (selected >= 0 && selected < inv.size()) {
            ItemStack mainStack = inv.getStack(selected);
            SwordNurtureData mainData = mainStack.isEmpty() ? null : mainStack.get(ModComponents.SWORD_DATA);
            if (mainData != null && mainData.isAwakened() && mainData.isOwnedBy(player)
                    && mainData.arts().contains(SwordArt.SWORD_PATROL.getId())) {
                return selected;
            }
        }

        // 2. 否则从背包中选出最优的剑巡佩剑
        int bestSlot = -1;
        SwordNurtureData bestData = null;

        for (int i = 0; i < inv.size(); i++) {
            if (i == selected) {
                continue;
            }
            ItemStack stack = inv.getStack(i);
            if (stack.isEmpty()) {
                continue;
            }
            SwordNurtureData data = stack.get(ModComponents.SWORD_DATA);
            if (data == null || !data.isAwakened() || !data.isOwnedBy(player)
                    || !data.arts().contains(SwordArt.SWORD_PATROL.getId())) {
                continue;
            }
            if (isBetterSword(data, bestData)) {
                bestData = data;
                bestSlot = i;
            }
        }
        return bestSlot;
    }

    private static boolean isBetterSword(SwordNurtureData candidate, SwordNurtureData current) {
        if (current == null) {
            return true;
        }
        boolean candHasEnergy = candidate.spiritEnergy() >= AutoAttackSwordEntity.getSpiritCost(candidate);
        boolean currHasEnergy = current.spiritEnergy() >= AutoAttackSwordEntity.getSpiritCost(current);
        if (candHasEnergy != currHasEnergy) {
            return candHasEnergy;
        }
        if (candidate.realm() != current.realm()) {
            return candidate.realm() > current.realm();
        }
        return candidate.spiritEnergy() > current.spiritEnergy();
    }

    private static void giveSwordSilently(ServerPlayerEntity player, ItemStack stack) {
        if (stack.isEmpty()) {
            return;
        }
        if (!player.getInventory().insertStack(stack)) {
            player.dropItem(stack, false);
        }
    }
}

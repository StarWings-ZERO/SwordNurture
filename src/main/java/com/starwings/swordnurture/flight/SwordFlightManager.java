package com.starwings.swordnurture.flight;

import com.starwings.swordnurture.combat.MyriadSwordsManager;
import com.starwings.swordnurture.combat.SwordCombatHelper;
import com.starwings.swordnurture.combat.SwordPatrolManager;
import com.starwings.swordnurture.component.SwordArt;
import com.starwings.swordnurture.component.SwordNurtureData;
import com.starwings.swordnurture.entity.AutoAttackSwordEntity;
import com.starwings.swordnurture.entity.SwordMountEntity;
import com.starwings.swordnurture.registry.ModComponents;
import com.starwings.swordnurture.registry.ModEntities;
import com.starwings.swordnurture.registry.ModSounds;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;
import net.minecraft.util.ItemScatterer;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

import java.util.List;
import java.util.UUID;

/**
 * 「御剑」（{@code sword_flight}）管理器：
 * <ul>
 *     <li>处理御剑起飞、收剑与灵力耗尽自动收剑。</li>
 *     <li>与「火灵（element_fire）」共鸣：落地产生火焰冲击波，击退并灼烧周围敌对生物。</li>
 * </ul>
 */
public class SwordFlightManager {
    private static final int MIN_SPIRIT_TO_LAUNCH = 5;

    public static void register() {
        // 玩家断线前立刻收剑入包，防止丢失
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            ServerPlayerEntity player = handler.player;
            if (player.getVehicle() instanceof SwordMountEntity mount && !mount.isReturnedHandled()) {
                mount.markReturnedHandled();
                ItemStack copy = mount.getHostedSword().copy();
                mount.clearHostedSword();
                giveSwordSilently(player, copy);
                player.stopRiding();
                mount.discard();
            }
        });

        // 玩家在御剑状态死亡时原地掉落托管中的飞剑
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (!(entity instanceof ServerPlayerEntity player)) {
                return;
            }
            if (player.getVehicle() instanceof SwordMountEntity mount && !mount.isReturnedHandled()) {
                mount.markReturnedHandled();
                ItemStack stack = mount.getHostedSword().copy();
                mount.clearHostedSword();
                player.stopRiding();
                mount.discard();
                if (!stack.isEmpty()) {
                    player.dropItem(stack, true, false);
                }
            }
        });
    }

    public static void toggleFlight(ServerPlayerEntity player) {
        if (player.getVehicle() instanceof SwordMountEntity mount) {
            forceDismountAndReturn(player, mount, false);
            return;
        }

        if (player.hasVehicle()) {
            player.sendMessage(Text.literal("请先离开当前坐骑，再催动御剑！").formatted(Formatting.YELLOW), true);
            return;
        }

        // 严格遵循轮盘剑源优先级：手中的剑 -> 正在剑巡的剑 -> 背包里的剑
        ItemStack mainHand = player.getMainHandStack();
        SwordNurtureData mainData = SwordCombatHelper.getActiveOwnedData(player, mainHand);
        if (mainData != null && mainData.arts().contains(SwordArt.SWORD_FLIGHT.getId())) {
            launchMainHandFlight(player, mainHand, mainData,
                    "「御剑！」侧身踏剑而起（W 随视角飞行 · Space 上升 · 潜行键下降 · 疾跑键疾驰 · R 轮盘收剑）");
            return;
        }

        AutoAttackSwordEntity patrol = SwordPatrolManager.getActivePatrolEntity(player);
        if (patrol != null) {
            SwordNurtureData patrolData = SwordCombatHelper.getActiveOwnedData(player, patrol.getHostedSword());
            if (patrolData != null && patrolData.arts().contains(SwordArt.SWORD_FLIGHT.getId())) {
                if (patrolData.spiritEnergy() < MIN_SPIRIT_TO_LAUNCH) {
                    player.sendMessage(
                            Text.literal("剑身灵力不足（至少需要 " + MIN_SPIRIT_TO_LAUNCH + " 点），无法御剑升空。")
                                    .formatted(Formatting.RED),
                            true
                    );
                    return;
                }
                UUID patrolSwordId = patrolData.swordId();
                SwordPatrolManager.recallPatrolSilently(player);
                int patrolSlot = findFlightSwordSlotById(player, patrolSwordId);
                if (patrolSlot >= 0) {
                    swapSlotToMainHand(player, patrolSlot);
                    ItemStack cur = player.getMainHandStack();
                    SwordNurtureData curData = SwordCombatHelper.getActiveOwnedData(player, cur);
                    if (curData != null) {
                        launchMainHandFlight(player, cur, curData,
                                "「御剑！」侧身踏剑而起（W 随视角飞行 · Space 上升 · 潜行键下降 · 疾跑键疾驰 · R 轮盘收剑）");
                        return;
                    }
                }
            }
        }

        int invSlot = findBestFlightSwordSlot(player);
        if (invSlot >= 0) {
            swapSlotToMainHand(player, invSlot);
            ItemStack cur = player.getMainHandStack();
            SwordNurtureData curData = SwordCombatHelper.getActiveOwnedData(player, cur);
            if (curData != null) {
                launchMainHandFlight(player, cur, curData,
                        "「御剑！」侧身踏剑而起（W 随视角飞行 · Space 上升 · 潜行键下降 · 疾跑键疾驰 · R 轮盘收剑）");
                return;
            }
        }

        // 万剑归宗运转期间，本命剑由万剑托管：可无缝借出起飞，下剑后自动归还万剑托管
        ItemStack borrowedMyriad = MyriadSwordsManager.borrowHostedSwordForFlight(player, MIN_SPIRIT_TO_LAUNCH);
        if (!borrowedMyriad.isEmpty()) {
            launchHostedSwordFlight(player, borrowedMyriad,
                    "「御剑！」踏万剑主剑凌空而起（W 随视角飞行 · Space 上升 · 潜行键下降 · 疾跑键疾驰 · R 轮盘收剑）");
            return;
        }

        if (mainData != null) {
            player.sendMessage(Text.literal("此剑尚未领悟神通「御剑」。").formatted(Formatting.RED), true);
        } else {
            player.sendMessage(Text.literal("当前并未持有领悟「御剑」的本命剑！").formatted(Formatting.GRAY), true);
        }
    }

    /**
     * 供「裂穹一剑」等后续自动返御剑流程调用，优先恢复先前乘坐的飞剑。
     */
    public static boolean resumeFlightWithSwordId(ServerPlayerEntity player, UUID preferredSwordId) {
        if (player == null || !player.isAlive() || player.isSpectator() || player.hasVehicle()) {
            return false;
        }
        if (player.portalManager != null && player.portalManager.isInPortal()) {
            return false;
        }

        int slot = findFlightSwordSlotById(player, preferredSwordId);
        if (slot < 0) {
            AutoAttackSwordEntity patrol = SwordPatrolManager.getActivePatrolEntity(player);
            if (patrol != null && preferredSwordId != null) {
                SwordNurtureData pData = SwordCombatHelper.getActiveOwnedData(player, patrol.getHostedSword());
                if (pData != null && preferredSwordId.equals(pData.swordId())
                        && pData.arts().contains(SwordArt.SWORD_FLIGHT.getId())
                        && pData.spiritEnergy() >= MIN_SPIRIT_TO_LAUNCH) {
                    SwordPatrolManager.recallPatrolSilently(player);
                    slot = findFlightSwordSlotById(player, preferredSwordId);
                }
            }
        }
        if (slot < 0) {
            slot = findBestFlightSwordSlot(player);
        }
        if (slot < 0) {
            return false;
        }

        swapSlotToMainHand(player, slot);
        ItemStack mainHand = player.getMainHandStack();
        SwordNurtureData data = SwordCombatHelper.getActiveOwnedData(player, mainHand);
        if (data == null || !data.arts().contains(SwordArt.SWORD_FLIGHT.getId())
                || data.spiritEnergy() < MIN_SPIRIT_TO_LAUNCH) {
            return false;
        }
        return launchMainHandFlight(player, mainHand, data, "「御剑返空！」");
    }

    private static boolean launchMainHandFlight(
            ServerPlayerEntity player,
            ItemStack mainHand,
            SwordNurtureData data,
            String actionbarMsg
    ) {
        if (data.spiritEnergy() < MIN_SPIRIT_TO_LAUNCH) {
            player.sendMessage(
                    Text.literal("剑身灵力不足（至少需要 " + MIN_SPIRIT_TO_LAUNCH + " 点），无法御剑升空。")
                            .formatted(Formatting.RED),
                    true
            );
            return false;
        }

        ItemStack hosted = mainHand.copy();
        player.setStackInHand(Hand.MAIN_HAND, ItemStack.EMPTY);
        SwordCombatHelper.updatePlayerAttributes(player, ItemStack.EMPTY);

        return launchHostedSwordFlight(player, hosted, actionbarMsg);
    }

    private static boolean launchHostedSwordFlight(
            ServerPlayerEntity player,
            ItemStack hosted,
            String actionbarMsg
    ) {
        ServerWorld world = player.getServerWorld();
        SwordMountEntity mount = new SwordMountEntity(ModEntities.SWORD_MOUNT, world);
        mount.setPosition(player.getX(), player.getY() + 0.15, player.getZ());
        mount.initMount(player, hosted, player.getYaw());
        world.spawnEntity(mount);
        player.startRiding(mount, true);

        world.playSound(null, player.getX(), player.getY(), player.getZ(),
                ModSounds.SWORD_CALL, SoundCategory.PLAYERS, 0.75f, 1.25f);
        world.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.ENTITY_PHANTOM_FLAP, SoundCategory.PLAYERS, 0.55f, 1.35f);

        if (actionbarMsg != null && !actionbarMsg.isEmpty()) {
            player.sendMessage(Text.literal(actionbarMsg).formatted(Formatting.AQUA), true);
        }
        com.starwings.swordnurture.util.ModAdvancements.grant(player, com.starwings.swordnurture.util.ModAdvancements.SWORD_FLIGHT);
        return true;
    }

    private static int findFlightSwordSlotById(ServerPlayerEntity player, UUID swordId) {
        if (swordId == null) {
            return -1;
        }
        PlayerInventory inv = player.getInventory();
        int selected = inv.selectedSlot;
        if (selected >= 0 && selected < inv.size()) {
            SwordNurtureData mainData = SwordCombatHelper.getActiveOwnedData(player, inv.getStack(selected));
            if (mainData != null && swordId.equals(mainData.swordId())
                    && mainData.arts().contains(SwordArt.SWORD_FLIGHT.getId())) {
                return selected;
            }
        }
        for (int i = 0; i < inv.size(); i++) {
            if (i == selected) {
                continue;
            }
            SwordNurtureData data = SwordCombatHelper.getActiveOwnedData(player, inv.getStack(i));
            if (data != null && swordId.equals(data.swordId())
                    && data.arts().contains(SwordArt.SWORD_FLIGHT.getId())) {
                return i;
            }
        }
        return -1;
    }

    private static int findBestFlightSwordSlot(ServerPlayerEntity player) {
        PlayerInventory inv = player.getInventory();
        int selected = inv.selectedSlot;
        if (selected >= 0 && selected < inv.size()) {
            SwordNurtureData mainData = SwordCombatHelper.getActiveOwnedData(player, inv.getStack(selected));
            if (mainData != null && mainData.arts().contains(SwordArt.SWORD_FLIGHT.getId())) {
                return selected;
            }
        }
        int bestSlot = -1;
        SwordNurtureData bestData = null;
        for (int i = 0; i < inv.size(); i++) {
            if (i == selected) {
                continue;
            }
            SwordNurtureData data = SwordCombatHelper.getActiveOwnedData(player, inv.getStack(i));
            if (data == null || !data.arts().contains(SwordArt.SWORD_FLIGHT.getId())) {
                continue;
            }
            if (bestData == null
                    || (data.spiritEnergy() >= MIN_SPIRIT_TO_LAUNCH && bestData.spiritEnergy() < MIN_SPIRIT_TO_LAUNCH)
                    || (data.spiritEnergy() >= MIN_SPIRIT_TO_LAUNCH == (bestData.spiritEnergy() >= MIN_SPIRIT_TO_LAUNCH)
                            && data.realm() > bestData.realm())) {
                bestSlot = i;
                bestData = data;
            }
        }
        return bestSlot;
    }

    private static void swapSlotToMainHand(ServerPlayerEntity player, int slot) {
        PlayerInventory inv = player.getInventory();
        if (slot < 0 || slot >= inv.size() || slot == inv.selectedSlot) {
            return;
        }
        if (slot < 9) {
            inv.selectedSlot = slot;
        } else {
            ItemStack currentMain = player.getMainHandStack().copy();
            ItemStack target = inv.getStack(slot).copy();
            inv.setStack(inv.selectedSlot, target);
            inv.setStack(slot, currentMain);
        }
        SwordCombatHelper.updatePlayerAttributes(player, player.getMainHandStack());
    }

    public static void forceDismountAndReturn(ServerPlayerEntity player, SwordMountEntity mount, boolean depleted) {
        Vec3d launchVel = mount.getInheritedServerVelocity();
        handlePassengerDismount(player, mount, depleted, launchVel);
        if (player.getVehicle() == mount) {
            player.stopRiding();
        }
        if (launchVel != null && launchVel.lengthSquared() > 1.0e-5) {
            player.setVelocity(launchVel);
            player.velocityModified = true;
        }
        mount.discard();
    }

    public static void handlePassengerDismount(
            ServerPlayerEntity player,
            SwordMountEntity mount,
            boolean depleted,
            Vec3d launchVel
    ) {
        if (mount.isReturnedHandled()) {
            return;
        }
        mount.markReturnedHandled();

        ItemStack hosted = mount.getHostedSword().copy();
        mount.clearHostedSword();
        if (!hosted.isEmpty() && !MyriadSwordsManager.reclaimDismountedMyriadSword(player, hosted)) {
            giveSwordBackToHand(player, hosted);
        }

        player.fallDistance = 0.0f;
        if (launchVel != null && launchVel.lengthSquared() > 1.0e-5) {
            player.setVelocity(launchVel);
            player.velocityModified = true;
        }
        ServerWorld world = player.getServerWorld();

        if (depleted) {
            player.sendMessage(Text.literal("灵力耗尽，飞剑自动收鞘！").formatted(Formatting.GOLD), true);
        } else {
            player.sendMessage(Text.literal("已收剑归鞘。").formatted(Formatting.AQUA), true);
        }

        world.playSound(null, player.getX(), player.getY(), player.getZ(),
                ModSounds.SWORD_DRAW, SoundCategory.PLAYERS, 0.65f, 1.2f);
    }

    public static void onMountOrphaned(ServerWorld world, SwordMountEntity mount, boolean depleted) {
        if (mount.isReturnedHandled()) {
            return;
        }
        ServerPlayerEntity owner = mount.getOwnerUuid() != null
                ? world.getServer().getPlayerManager().getPlayer(mount.getOwnerUuid())
                : null;
        if (owner != null && owner.isAlive()) {
            handlePassengerDismount(owner, mount, depleted, mount.getInheritedServerVelocity());
        } else {
            mount.markReturnedHandled();
            ItemStack hosted = mount.getHostedSword();
            if (!hosted.isEmpty()) {
                ItemScatterer.spawn(world, mount.getX(), mount.getY(), mount.getZ(), hosted.copy());
            }
        }
    }

    /**
     * 「御剑 + 火灵（element_fire）」剑意共鸣：俯冲触地时激发环形烈焰冲击波。
     */
    public static void triggerFireShockwave(ServerWorld world, ServerPlayerEntity player, Vec3d center, int realm) {
        double radius = 4.8;
        int ringPoints = 28;
        for (int i = 0; i < ringPoints; i++) {
            double angle = (Math.PI * 2.0 * i) / ringPoints;
            double cos = Math.cos(angle);
            double sin = Math.sin(angle);
            for (double r = 1.0; r <= radius; r += 1.4) {
                world.spawnParticles(
                        ParticleTypes.FLAME,
                        center.x + cos * r,
                        center.y + 0.15,
                        center.z + sin * r,
                        1, 0.08, 0.08, 0.08, 0.04
                );
            }
            world.spawnParticles(
                    ParticleTypes.LAVA,
                    center.x + cos * 2.4,
                    center.y + 0.25,
                    center.z + sin * 2.4,
                    1, 0.2, 0.1, 0.2, 0.02
            );
        }

        world.playSound(null, center.x, center.y, center.z,
                SoundEvents.ENTITY_GENERIC_EXPLODE.value(), SoundCategory.PLAYERS, 0.65f, 1.25f);
        world.playSound(null, center.x, center.y, center.z,
                SoundEvents.ITEM_FIRECHARGE_USE, SoundCategory.PLAYERS, 0.9f, 0.9f);

        Box area = new Box(
                center.x - radius, center.y - 1.5, center.z - radius,
                center.x + radius, center.y + 2.5, center.z + radius
        );
        List<LivingEntity> targets = world.getEntitiesByClass(
                LivingEntity.class,
                area,
                e -> e.isAlive() && e != player && !e.isTeammate(player) && e.squaredDistanceTo(center) <= radius * radius
        );

        float damage = 6.0f + realm * 2.5f;
        for (LivingEntity target : targets) {
            target.damage(world.getDamageSources().playerAttack(player), damage);
            target.setOnFireFor(4);
            double kx = center.x - target.getX();
            double kz = center.z - target.getZ();
            if (kx * kx + kz * kz > 1.0e-4) {
                target.takeKnockback(0.95, kx, kz);
            }
        }

        player.sendMessage(Text.literal("「火灵共鸣」炎浪震地！").formatted(Formatting.GOLD), true);
    }

    private static void giveSwordBackToHand(ServerPlayerEntity player, ItemStack swordStack) {
        PlayerInventory inv = player.getInventory();
        ItemStack currentMain = player.getMainHandStack();
        boolean inMainHand = false;

        if (currentMain.isEmpty()) {
            player.setStackInHand(Hand.MAIN_HAND, swordStack);
            inMainHand = true;
        } else {
            int emptySlot = inv.getEmptySlot();
            if (emptySlot >= 0) {
                inv.setStack(emptySlot, currentMain.copy());
                player.setStackInHand(Hand.MAIN_HAND, swordStack);
                inMainHand = true;
            } else if (!inv.insertStack(swordStack)) {
                player.dropItem(swordStack, false, true);
                player.sendMessage(Text.literal("背包已满，飞剑已落于脚下！").formatted(Formatting.YELLOW), true);
            }
        }

        if (inMainHand) {
            SwordCombatHelper.updatePlayerAttributes(player, player.getMainHandStack());
        }
    }

    private static void giveSwordSilently(ServerPlayerEntity player, ItemStack stack) {
        if (stack.isEmpty()) {
            return;
        }
        ItemStack copy = stack.copy();
        if (player.getMainHandStack().isEmpty()) {
            player.setStackInHand(Hand.MAIN_HAND, copy);
        } else if (!player.getInventory().insertStack(copy)) {
            player.dropItem(copy, false, true);
        }
    }
}

package com.starwings.swordnurture.combat;

import com.starwings.swordnurture.component.SwordArt;
import com.starwings.swordnurture.component.SwordNurtureData;
import com.starwings.swordnurture.network.GuardianVfxPayload;
import com.starwings.swordnurture.registry.ModComponents;
import com.starwings.swordnurture.registry.ModSounds;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.passive.TameableEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 守护系被动与联动神通管理器：
 * <ul>
 *     <li>「剑罡震锋」（{@code sword_aegis}）：持剑受击、举盾格挡，或联动「护主」挡伤时震出圆形剑气罡环，震退周围敌人并反伤。</li>
 *     <li>「破甲重剑」（{@code armor_breaker}）：攻击无视目标部分护甲，并对举盾目标强力破盾禁用。</li>
 * </ul>
 */
public final class GuardianArtsManager {
    private static final int AEGIS_COOLDOWN_TICKS = 100; // 5 秒
    private static final int AEGIS_BASE_COST = 8;
    private static final double AEGIS_RADIUS = 4.8;

    private static final Map<UUID, Long> AEGIS_COOLDOWN_UNTIL = new HashMap<>();
    private static final ThreadLocal<Boolean> IN_INTERNAL_DAMAGE = ThreadLocal.withInitial(() -> false);

    private GuardianArtsManager() {
    }

    public static void register() {
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) ->
                AEGIS_COOLDOWN_UNTIL.remove(handler.player.getUuid()));

        ServerLifecycleEvents.SERVER_STOPPING.register(server -> AEGIS_COOLDOWN_UNTIL.clear());

        // 1. 「破甲重剑」强力破盾（在盾牌完全抵挡伤害前触发破盾）
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((target, source, amount) -> {
            if (Boolean.TRUE.equals(IN_INTERNAL_DAMAGE.get())) {
                return true;
            }
            if (target.getWorld().isClient || !(source.getAttacker() instanceof ServerPlayerEntity attacker)) {
                return true;
            }
            if (target == attacker || !target.isBlocking()) {
                return true;
            }

            ItemStack mainHand = attacker.getMainHandStack();
            SwordNurtureData data = SwordCombatHelper.getActiveOwnedData(attacker, mainHand);
            if (data == null || data.spiritEnergy() <= 0 || !data.arts().contains(SwordArt.ARMOR_BREAKER.getId())) {
                return true;
            }
            if (!target.blockedByShield(source)) {
                return true;
            }

            // 触发破盾：禁用盾牌 7 秒（140 ticks），扣减盾牌耐久，并穿透部分重锋伤害
            ServerWorld world = attacker.getServerWorld();
            if (target instanceof PlayerEntity targetPlayer) {
                targetPlayer.getItemCooldownManager().set(Items.SHIELD, 140);
                ItemStack activeShield = targetPlayer.getActiveItem();
                if (!activeShield.isEmpty()) {
                    EquipmentSlot slot = targetPlayer.getActiveHand() == net.minecraft.util.Hand.MAIN_HAND
                            ? EquipmentSlot.MAINHAND : EquipmentSlot.OFFHAND;
                    activeShield.damage(8, targetPlayer, slot);
                }
                targetPlayer.clearActiveItem();
            } else {
                target.clearActiveItem();
            }

            world.playSound(null, target.getX(), target.getEyeY(), target.getZ(),
                    SoundEvents.ITEM_SHIELD_BREAK, SoundCategory.PLAYERS, 1.0f, 0.85f);
            world.playSound(null, target.getX(), target.getEyeY(), target.getZ(),
                    SoundEvents.BLOCK_ANVIL_LAND, SoundCategory.PLAYERS, 0.35f, 1.35f);
            broadcastGuardianVfx(world, GuardianVfxPayload.KIND_ARMOR_BREAKER,
                    attacker.getEyePos(), target.getPos().add(0.0, target.getHeight() * 0.55, 0.0),
                    1.00f, 0.84f, 0.24f, 1.25f);
            attacker.sendMessage(Text.literal("「破甲重剑」震碎敌方盾防！").formatted(Formatting.YELLOW), true);

            // 允许后续穿透 45% 伤害直接命中目标
            float pierceDmg = Math.max(2.0f, amount * 0.45f);
            IN_INTERNAL_DAMAGE.set(true);
            try {
                target.damage(world.getDamageSources().playerAttack(attacker), pierceDmg);
            } finally {
                IN_INTERNAL_DAMAGE.set(false);
            }
            return false;
        });

        // 2. 「破甲重剑」护甲穿透 & 「剑罡震锋」受击/格挡触发
        ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, baseDamageTaken, damageTaken, blocked) -> {
            if (Boolean.TRUE.equals(IN_INTERNAL_DAMAGE.get()) || entity.getWorld().isClient) {
                return;
            }

            // 2a. 攻击者持有「破甲重剑」：按护甲减免比例返还无视护甲的穿透真伤
            if (!blocked && baseDamageTaken > damageTaken + 0.5f
                    && source.getAttacker() instanceof ServerPlayerEntity attacker
                    && entity != attacker && entity.isAlive() && entity.getArmor() > 0) {
                ItemStack mainHand = attacker.getMainHandStack();
                SwordNurtureData data = SwordCombatHelper.getActiveOwnedData(attacker, mainHand);
                if (data != null && data.spiritEnergy() > 0 && data.arts().contains(SwordArt.ARMOR_BREAKER.getId())) {
                    float absorbed = baseDamageTaken - damageTaken;
                    float pierceRatio = Math.min(0.60f, 0.35f + data.realm() * 0.06f);
                    float pierceDamage = absorbed * pierceRatio;
                    if (pierceDamage >= 0.8f) {
                        IN_INTERNAL_DAMAGE.set(true);
                        try {
                            entity.hurtTime = 0;
                            entity.timeUntilRegen = 0;
                            entity.damage(attacker.getServerWorld().getDamageSources().indirectMagic(attacker, attacker), pierceDamage);
                            broadcastGuardianVfx(attacker.getServerWorld(), GuardianVfxPayload.KIND_ARMOR_BREAKER,
                                    attacker.getEyePos(), entity.getPos().add(0.0, entity.getHeight() * 0.55, 0.0),
                                    1.00f, 0.82f, 0.26f, 0.90f);
                        } finally {
                            IN_INTERNAL_DAMAGE.set(false);
                        }
                    }
                }
            }

            // 2b. 受击玩家持剑且领悟「剑罡震锋」：受敌方生物攻击或举盾格挡时触发剑罡震退
            if (entity instanceof ServerPlayerEntity player && player.isAlive()
                    && !VoidWalkManager.isVoidWalking(player)
                    && source.getAttacker() instanceof LivingEntity attacker && attacker != player) {
                ItemStack mainHand = player.getMainHandStack();
                SwordNurtureData data = SwordCombatHelper.getActiveOwnedData(player, mainHand);
                if (data != null && data.arts().contains(SwordArt.SWORD_AEGIS.getId())) {
                    tryTriggerSwordAegis(player, mainHand, data, -1, false);
                }
            }
        });
    }

    /**
     * 「护主」挡伤成功后的联动入口：若护主剑或玩家主手剑领悟「剑罡震锋」，顺势引动剑气罡环震退群敌。
     */
    public static void onGuardMasterParry(ServerPlayerEntity player, ItemStack guardSword, SwordNurtureData guardData, int guardInvSlot) {
        if (player == null || !player.isAlive() || VoidWalkManager.isVoidWalking(player)) {
            return;
        }
        if (guardData != null && guardData.arts().contains(SwordArt.SWORD_AEGIS.getId())) {
            tryTriggerSwordAegis(player, guardSword, guardData, guardInvSlot, true);
            return;
        }
        ItemStack mainHand = player.getMainHandStack();
        SwordNurtureData mainData = SwordCombatHelper.getActiveOwnedData(player, mainHand);
        if (mainData != null && mainData.arts().contains(SwordArt.SWORD_AEGIS.getId())) {
            tryTriggerSwordAegis(player, mainHand, mainData, -1, true);
        }
    }

    private static void tryTriggerSwordAegis(
            ServerPlayerEntity player,
            ItemStack swordStack,
            SwordNurtureData data,
            int invSlot,
            boolean linkedFromGuardMaster
    ) {
        ServerWorld world = player.getServerWorld();
        long now = world.getTime();
        UUID uuid = player.getUuid();
        if (AEGIS_COOLDOWN_UNTIL.getOrDefault(uuid, 0L) > now) {
            return;
        }

        int cost = computeCost(AEGIS_BASE_COST, data);
        if (data.isSpiritOverdrafted() || data.spiritEnergy() < cost) {
            return;
        }

        // 扣灵并回写
        SwordNurtureData updated = data.withAddedSpiritEnergy(-cost);
        swordStack.set(ModComponents.SWORD_DATA, updated);
        if (invSlot < 0 || invSlot == player.getInventory().selectedSlot) {
            SwordCombatHelper.updatePlayerAttributes(player, player.getMainHandStack());
        } else {
            player.getInventory().markDirty();
        }
        AEGIS_COOLDOWN_UNTIL.put(uuid, now + AEGIS_COOLDOWN_TICKS);

        // 广播修仙风格「剑罡震锋」八方剑芒齐发 + 护体道纹罡环特效
        broadcastGuardianVfx(world, GuardianVfxPayload.KIND_AEGIS_BURST,
                player.getPos(), player.getPos(),
                linkedFromGuardMaster ? 1.00f : 0.56f,
                linkedFromGuardMaster ? 0.86f : 0.94f,
                linkedFromGuardMaster ? 0.36f : 1.00f,
                (float) AEGIS_RADIUS);

        // 震退并反伤周围敌对生物
        float reflectDamage = (float) (3.0 + data.realm() * 1.5 + (linkedFromGuardMaster ? 1.5 : 0.0));
        double knockStrength = linkedFromGuardMaster ? 1.15 : 0.90;
        Vec3d origin = player.getPos();
        Box area = player.getBoundingBox().expand(AEGIS_RADIUS, 2.5, AEGIS_RADIUS);
        List<LivingEntity> targets = world.getEntitiesByClass(LivingEntity.class, area, e -> isHostileTarget(e, player));

        IN_INTERNAL_DAMAGE.set(true);
        try {
            for (LivingEntity target : targets) {
                Vec3d diff = target.getPos().subtract(origin);
                double distSq = diff.x * diff.x + diff.z * diff.z;
                if (distSq > AEGIS_RADIUS * AEGIS_RADIUS) {
                    continue;
                }
                Vec3d dir = distSq > 1.0e-4 ? new Vec3d(diff.x, 0.0, diff.z).normalize() : new Vec3d(1.0, 0.0, 0.0);
                target.addVelocity(dir.x * knockStrength, 0.32, dir.z * knockStrength);
                target.velocityModified = true;
                target.damage(world.getDamageSources().playerAttack(player), reflectDamage);
            }
        } finally {
            IN_INTERNAL_DAMAGE.set(false);
        }

        world.playSound(null, player.getX(), player.getY() + 1.0, player.getZ(),
                ModSounds.SWORD_CALL, SoundCategory.PLAYERS, 0.65f, 1.48f);
        world.playSound(null, player.getX(), player.getY() + 1.0, player.getZ(),
                SoundEvents.BLOCK_AMETHYST_BLOCK_RESONATE, SoundCategory.PLAYERS, 0.75f, 1.35f);

        String prefix = linkedFromGuardMaster ? "「护主·剑罡震锋」" : "「剑罡震锋」";
        player.sendMessage(
                Text.literal(prefix + "剑气罡环震退周身之敌（耗灵 " + cost + "）").formatted(Formatting.GOLD),
                true
        );
    }

    private static void broadcastGuardianVfx(
            ServerWorld world,
            int kind,
            Vec3d from,
            Vec3d to,
            float r, float g, float b,
            float scale
    ) {
        GuardianVfxPayload payload = new GuardianVfxPayload(
                kind, from.x, from.y, from.z, to.x, to.y, to.z, r, g, b, scale
        );
        for (ServerPlayerEntity viewer : world.getPlayers()) {
            if (viewer.squaredDistanceTo(to) <= 96.0 * 96.0) {
                ServerPlayNetworking.send(viewer, payload);
            }
        }
    }

    private static boolean isHostileTarget(LivingEntity entity, ServerPlayerEntity player) {
        if (!entity.isAlive() || entity == player || entity.isSpectator() || entity.isTeammate(player)) {
            return false;
        }
        if (entity instanceof TameableEntity tame && tame.isTamed() && player.getUuid().equals(tame.getOwnerUuid())) {
            return false;
        }
        if (entity instanceof HostileEntity) {
            return true;
        }
        return entity instanceof MobEntity mob && mob.getTarget() == player;
    }

    private static int computeCost(int base, SwordNurtureData data) {
        float mult = 1.0f;
        if (data.elementActive() && data.arts().contains(SwordArt.ELEMENT_WATER.getId())) {
            mult *= 0.80f;
        }
        if ("通玄".equals(data.temperament())) {
            mult *= 0.85f;
        }
        return Math.max(1, Math.round(base * mult));
    }
}

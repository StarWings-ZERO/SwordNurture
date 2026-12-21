package com.starwings.swordnurture.combat;

import com.starwings.swordnurture.component.SwordArt;
import com.starwings.swordnurture.component.SwordNurtureData;
import com.starwings.swordnurture.entity.GuardSwordEntity;
import com.starwings.swordnurture.entity.SwordMountEntity;
import com.starwings.swordnurture.registry.ModComponents;
import com.starwings.swordnurture.registry.ModEntities;
import com.starwings.swordnurture.registry.ModSounds;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.tag.DamageTypeTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 「护主」（{@code guard_master}）纯防御被动管理器：
 * <ul>
 *     <li>剑置于玩家背包/快捷栏/副手（或正在御剑乘骑中）即可自动生效。</li>
 *     <li>受到敌方生物攻击（含投射物）时自动飞出 3D 格挡灵剑横身挡伤，纯防御且不造成任何反击伤害。</li>
 *     <li>忽略摔落、火焰、窒息、饥饿等环境伤害，且若玩家已主动举盾格挡则不重复消耗冷却。</li>
 * </ul>
 */
public class GuardMasterManager {
    private static final int BASE_SPIRIT_COST = 8;
    private static final Map<UUID, Long> COOLDOWN_UNTIL_TICK = new HashMap<>();
    private static final Map<UUID, Boolean> LAST_PARRY_SIDE = new HashMap<>();

    public static void register() {
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
            if (!(entity instanceof ServerPlayerEntity player) || player.getWorld().isClient) {
                return true;
            }
            return !tryParryIncomingAttack(player, source, amount);
        });
    }

    private static boolean tryParryIncomingAttack(ServerPlayerEntity player, DamageSource source, float amount) {
        if (amount <= 0.0f || player.isDead() || player.isInvulnerableTo(source)) {
            return false;
        }
        if (source.isIn(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            return false;
        }

        // 仅防御来自敌对生物的攻击（包含弹射物），忽略环境伤害
        Entity attackerEntity = source.getAttacker();
        if (!(attackerEntity instanceof LivingEntity attacker) || attacker == player || attacker.isTeammate(player)) {
            return false;
        }

        // 玩家自身已举盾成功挡住时不抢占触发护主
        if (player.blockedByShield(source)) {
            return false;
        }

        ServerWorld world = player.getServerWorld();
        long now = world.getTime();
        boolean isProjectile = source.isIn(DamageTypeTags.IS_PROJECTILE);

        // 万剑「环身护主」状态下，若本命剑拥有「护主」词条，对远程投射物攻击格挡无冷却！
        SwordMatch orbitProjectileMatch = null;
        if (isProjectile && MyriadSwordsManager.isOrbitMode(player)) {
            ItemStack orbitStack = MyriadSwordsManager.getOrbitGuardSword(player);
            if (!orbitStack.isEmpty()) {
                SwordNurtureData orbitData = orbitStack.get(ModComponents.SWORD_DATA);
                if (isEligible(player, orbitData)) {
                    orbitProjectileMatch = new SwordMatch(orbitStack, orbitData, -1, null, true);
                }
            }
        }

        boolean bypassCooldown = (orbitProjectileMatch != null);
        if (!bypassCooldown) {
            Long readyTick = COOLDOWN_UNTIL_TICK.get(player.getUuid());
            if (readyTick != null && now < readyTick) {
                return false;
            }
        }

        // 在背包（主背包、快捷栏、副手）、当前御剑坐骑与环身护主万剑中寻找灵力充足且境界最高的「护主」剑
        SwordMatch best = orbitProjectileMatch != null ? orbitProjectileMatch : findBestGuardSword(player);
        if (best == null) {
            return false;
        }

        int cost = computeSpiritCost(best.data);
        if (best.data.spiritEnergy() < cost) {
            return false;
        }

        // 扣除灵力并回写物品栈
        SwordNurtureData updated = best.data.withAddedSpiritEnergy(-cost);
        best.stack.set(ModComponents.SWORD_DATA, updated);
        if (best.myriadHosted) {
            MyriadSwordsManager.syncHostedSwordMutation(player, best.stack);
        } else if (best.mount != null) {
            best.mount.setSwordStack(best.stack);
        } else if (best.inventorySlot == player.getInventory().selectedSlot) {
            SwordCombatHelper.updatePlayerAttributes(player, best.stack);
        }

        // 环身护主格挡远程攻击不触发冷却；其余情形按境界结算冷却（蕴芒 4.0s -> 凝罡 3.5s -> 剑心 3.0s -> 太虚 2.5s）
        if (!bypassCooldown) {
            int cooldownTicks = Math.max(40, 90 - best.data.realm() * 10);
            COOLDOWN_UNTIL_TICK.put(player.getUuid(), now + cooldownTicks);
        }

        // 计算朝向来袭威胁的方向
        Vec3d threatPos = source.getPosition();
        if (threatPos == null) {
            Entity direct = source.getSource();
            threatPos = direct != null ? direct.getPos() : attacker.getPos();
        }
        Vec3d playerPos = player.getPos();
        Vec3d dir = new Vec3d(threatPos.x - playerPos.x, 0.0, threatPos.z - playerPos.z);
        if (dir.lengthSquared() < 1.0e-4) {
            float yawRad = player.getYaw() * MathHelper.RADIANS_PER_DEGREE;
            dir = new Vec3d(-MathHelper.sin(yawRad), 0.0, MathHelper.cos(yawRad));
        } else {
            dir = dir.normalize();
        }

        float guardYaw = (float) (Math.atan2(-dir.x, dir.z) * MathHelper.DEGREES_PER_RADIAN);
        boolean flip = !LAST_PARRY_SIDE.getOrDefault(player.getUuid(), false);
        LAST_PARRY_SIDE.put(player.getUuid(), flip);
        float parrySide = flip ? 1.0f : -1.0f;

        Vec3d guardOffset = new Vec3d(dir.x * 1.25, player.getStandingEyeHeight() * 0.68, dir.z * 1.25);

        GuardSwordEntity guardSword = new GuardSwordEntity(ModEntities.GUARD_SWORD, world);
        guardSword.setPosition(playerPos.add(guardOffset));
        guardSword.initGuard(player, best.stack, guardYaw, parrySide, guardOffset);
        world.spawnEntity(guardSword);

        // 格挡拼剑清脆音效（万剑环身护主格挡远程时叠加专属飞剑弹反音效）
        Vec3d clashPos = playerPos.add(guardOffset);
        if (bypassCooldown) {
            world.playSound(null, clashPos.x, clashPos.y, clashPos.z,
                    ModSounds.MYRIAD_SLASH_HIT, SoundCategory.PLAYERS, 0.78f,
                    1.08f + world.getRandom().nextFloat() * 0.24f);
        } else {
            world.playSound(null, clashPos.x, clashPos.y, clashPos.z,
                    SoundEvents.BLOCK_ANVIL_LAND, SoundCategory.PLAYERS, 0.22f, 1.90f);
            world.playSound(null, clashPos.x, clashPos.y, clashPos.z,
                    SoundEvents.ITEM_SHIELD_BLOCK, SoundCategory.PLAYERS, 0.85f, 1.35f);
            world.playSound(null, clashPos.x, clashPos.y, clashPos.z,
                    SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.80f, 1.60f);
            world.playSound(null, clashPos.x, clashPos.y, clashPos.z,
                    ModSounds.SWORD_CALL, SoundCategory.PLAYERS, 0.45f, 1.55f);
        }

        player.sendMessage(
                Text.literal(String.format("「护主」%s 飞剑护体，格挡 %.1f 点伤害（耗灵 %d）",
                        best.stack.getName().getString(), amount, cost))
                        .formatted(Formatting.AQUA),
                true
        );
        SwordWisdomManager.onGuardParry(player, best.stack);
        // 联动「剑罡震锋」：护主挡伤成功时顺势引动剑气罡环震退周身敌人
        GuardianArtsManager.onGuardMasterParry(player, best.stack, updated, best.inventorySlot);
        return true;
    }

    private static SwordMatch findBestGuardSword(ServerPlayerEntity player) {
        SwordMatch best = null;
        PlayerInventory inv = player.getInventory();
        for (int i = 0; i < inv.size(); i++) {
            ItemStack stack = inv.getStack(i);
            if (stack.isEmpty()) {
                continue;
            }
            SwordNurtureData data = stack.get(ModComponents.SWORD_DATA);
            if (isEligible(player, data)) {
                if (best == null || data.realm() > best.data.realm()
                        || (data.realm() == best.data.realm() && data.spiritEnergy() > best.data.spiritEnergy())) {
                    best = new SwordMatch(stack, data, i, null, false);
                }
            }
        }

        if (player.getVehicle() instanceof SwordMountEntity mount) {
            ItemStack hosted = mount.getHostedSword();
            if (!hosted.isEmpty()) {
                SwordNurtureData data = hosted.get(ModComponents.SWORD_DATA);
                // 若该剑同时处于万剑归宗非「环身护主」阶段（如飞剑群/剑阵/巨剑），则不触发护主被动
                boolean blockedByMyriad = data != null
                        && MyriadSwordsManager.isMyriadSwordId(player, data.swordId())
                        && !MyriadSwordsManager.isOrbitMode(player);
                if (!blockedByMyriad && isEligible(player, data)) {
                    if (best == null || data.realm() > best.data.realm()) {
                        best = new SwordMatch(hosted, data, -1, mount, false);
                    }
                }
            }
        }

        // 万剑处于「环身护主」阶段时，托管在万剑中的本命剑也可触发护主挡伤
        if (MyriadSwordsManager.isOrbitMode(player)) {
            ItemStack orbitStack = MyriadSwordsManager.getOrbitGuardSword(player);
            if (!orbitStack.isEmpty()) {
                SwordNurtureData data = orbitStack.get(ModComponents.SWORD_DATA);
                if (isEligible(player, data)) {
                    if (best == null || data.realm() > best.data.realm()
                            || (data.realm() == best.data.realm() && data.spiritEnergy() > best.data.spiritEnergy())) {
                        best = new SwordMatch(orbitStack, data, -1, null, true);
                    }
                }
            }
        }
        return best;
    }

    private static boolean isEligible(ServerPlayerEntity player, SwordNurtureData data) {
        if (data == null || !data.isAwakened() || !data.isOwnedBy(player)) {
            return false;
        }
        if (!data.arts().contains(SwordArt.GUARD_MASTER.getId())) {
            return false;
        }
        return data.spiritEnergy() >= computeSpiritCost(data);
    }

    private static int computeSpiritCost(SwordNurtureData data) {
        boolean waterActive = data.elementActive() && data.arts().contains("element_water");
        if ("通玄".equals(data.temperament()) || waterActive) {
            return Math.max(1, Math.round(BASE_SPIRIT_COST * 0.75f));
        }
        return BASE_SPIRIT_COST;
    }

    private record SwordMatch(ItemStack stack, SwordNurtureData data, int inventorySlot, SwordMountEntity mount, boolean myriadHosted) {
    }
}

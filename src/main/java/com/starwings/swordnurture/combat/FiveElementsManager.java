package com.starwings.swordnurture.combat;

import com.starwings.swordnurture.component.SwordArt;
import com.starwings.swordnurture.component.SwordNurtureData;
import com.starwings.swordnurture.entity.AutoAttackSwordEntity;
import com.starwings.swordnurture.network.ElementBurstPayload;
import com.starwings.swordnurture.registry.ModComponents;
import com.starwings.swordnurture.registry.ModSounds;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.CreeperEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.mob.Monster;
import net.minecraft.entity.passive.TameableEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 五灵属性积蓄与满值爆发战斗系统：
 * <ul>
 *     <li>仅当本命剑开启了「属性模式」且灵力充足时生效。</li>
 *     <li>每次命中为敌人叠加 0~100 的对应属性值，积蓄过程无进度条视觉干扰，仅通过音调逐渐升高的轻微命中音效感知。</li>
 *     <li>叠满 100 时清空属性槽并引爆该属性专属 3D 特效与战斗机制：
 *         金灵（万刃破甲金剑插身）、木灵（青藤缚生缠绕吸血）、水灵（玄冰冻封碎冰）、火灵（业火赤焰圆环爆燃）、土灵（厚土镇岳压阵加盾）。</li>
 * </ul>
 */
public class FiveElementsManager {
    private static final int MAX_BUILDUP = 100;
    private static final int BUILDUP_DECAY_TICKS = 160;
    private static final long PATROL_BUILDUP_ICD_TICKS = 8L;
    private static final long PATROL_BURST_COOLDOWN_TICKS = 70L;
    private static final long HANDHELD_BURST_COOLDOWN_TICKS = 25L;

    private static final ThreadLocal<ItemStack> PATROL_STRIKE_SWORD = new ThreadLocal<>();
    private static final ThreadLocal<ItemStack> EXTERNAL_STRIKE_SWORD = new ThreadLocal<>();
    private static final ThreadLocal<Boolean> INTERNAL_ELEMENT_DAMAGE = ThreadLocal.withInitial(() -> false);

    private static final Map<UUID, TargetState> TARGET_STATES = new HashMap<>();

    public static void register() {
        ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, baseDamageTaken, damageTaken, blocked) -> {
            if (blocked || damageTaken <= 0.5f || Boolean.TRUE.equals(INTERNAL_ELEMENT_DAMAGE.get())) {
                return;
            }
            if (!(source.getAttacker() instanceof ServerPlayerEntity player)) {
                return;
            }
            if (entity.getWorld().isClient) {
                return;
            }
            handlePostHit(player, entity, damageTaken);
        });

        ServerTickEvents.END_SERVER_TICK.register(FiveElementsManager::onServerTick);

        // 防止正在玄冰冻封中的怪物在区块卸载或关服时遗留 NoAI 状态
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, world) -> {
            if (entity instanceof LivingEntity living) {
                TargetState state = TARGET_STATES.get(living.getUuid());
                if (state != null && state.waterFreezeActive) {
                    releaseWaterFreeze(living, state);
                }
            }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            for (Map.Entry<UUID, TargetState> entry : TARGET_STATES.entrySet()) {
                TargetState state = entry.getValue();
                if (!state.waterFreezeActive) {
                    continue;
                }
                for (ServerWorld world : server.getWorlds()) {
                    if (world.getEntity(entry.getKey()) instanceof LivingEntity living) {
                        releaseWaterFreeze(living, state);
                        break;
                    }
                }
            }
            TARGET_STATES.clear();
        });
    }

    public static void setPatrolStrikeContext(ItemStack swordStack) {
        PATROL_STRIKE_SWORD.set(swordStack);
    }

    public static void clearPatrolStrikeContext() {
        PATROL_STRIKE_SWORD.remove();
    }

    public static void setExternalStrikeContext(ItemStack swordStack) {
        EXTERNAL_STRIKE_SWORD.set(swordStack);
    }

    public static void clearExternalStrikeContext() {
        EXTERNAL_STRIKE_SWORD.remove();
    }

    /**
     * 结算已生效的五灵状态对本次输出伤害的增幅（金灵破甲 +25%、水灵冻封碎冰 +50%）。
     */
    public static float modifyOutgoingDamage(ServerPlayerEntity player, LivingEntity target, float damage) {
        if (player == null || target == null || Boolean.TRUE.equals(INTERNAL_ELEMENT_DAMAGE.get())) {
            return damage;
        }
        TargetState state = TARGET_STATES.get(target.getUuid());
        if (state == null || !(target.getWorld() instanceof ServerWorld world)) {
            return damage;
        }
        long now = world.getTime();
        float result = damage;

        if (now < state.metalBrokenUntilTick) {
            result *= 1.25f;
        }
        if (state.waterShatterReady && now < state.waterFrozenUntilTick) {
            releaseWaterFreeze(target, state);
            state.waterShatteredTick = now;
            result *= 1.50f;
            world.playSound(null, target.getX(), target.getBodyY(0.5), target.getZ(),
                    SoundEvents.BLOCK_GLASS_BREAK, SoundCategory.PLAYERS, 0.90f, 1.35f);
            world.spawnParticles(ParticleTypes.SNOWFLAKE,
                    target.getX(), target.getBodyY(0.5), target.getZ(),
                    16, target.getWidth() * 0.45, target.getHeight() * 0.45, target.getWidth() * 0.45, 0.08);
        }
        return result;
    }

    private static void handlePostHit(ServerPlayerEntity player, LivingEntity target, float damageTaken) {
        ItemStack patrolStack = PATROL_STRIKE_SWORD.get();
        ItemStack externalStack = EXTERNAL_STRIKE_SWORD.get();
        boolean fromPatrol = patrolStack != null && !patrolStack.isEmpty();
        ItemStack sourceSword = fromPatrol
                ? patrolStack
                : (externalStack != null && !externalStack.isEmpty() ? externalStack : player.getMainHandStack());

        SwordNurtureData data = SwordCombatHelper.getActiveOwnedData(player, sourceSword);
        if (data == null || !data.elementActive() || data.spiritEnergy() <= 0) {
            return;
        }

        SwordArt element = SwordArt.getSwordElement(data);
        if (element == null) {
            return;
        }

        if (!target.isAlive()) {
            TARGET_STATES.remove(target.getUuid());
            return;
        }

        ServerWorld world = player.getServerWorld();
        long now = world.getTime();
        TargetState state = TARGET_STATES.computeIfAbsent(target.getUuid(), k -> new TargetState());

        // 处于玄冰冻封期间受击不产生击退位移，牢牢锁在冰块内
        if (state.waterFreezeActive && now < state.waterFrozenUntilTick) {
            target.setVelocity(0.0, target.hasNoGravity() ? 0.0 : Math.min(0.0, target.getVelocity().y), 0.0);
            target.velocityModified = true;
        }

        // 刚刚触发碎冰解冻的这一击不立即重新叠水灵
        if (state.waterShatteredTick == now) {
            return;
        }

        // 同一目标爆发后存在短暂内置冷却（剑巡攻击极快，防止连续狂刷特效）
        long burstCooldown = fromPatrol ? PATROL_BURST_COOLDOWN_TICKS : HANDHELD_BURST_COOLDOWN_TICKS;
        if (state.lastBurstTick > 0L && (now - state.lastBurstTick) < burstCooldown) {
            return;
        }

        // 剑巡高阶连斩攻速极快（如三连闪击），限制每 8 ticks 最多计入一次积蓄
        if (fromPatrol && state.lastPatrolBuildupTick > 0L && (now - state.lastPatrolBuildupTick) < PATROL_BUILDUP_ICD_TICKS) {
            return;
        }

        // 清理超时衰减的旧积蓄
        if (!element.getId().equals(state.buildupElementId) || (now - state.lastBuildupTick) > BUILDUP_DECAY_TICKS) {
            state.buildupElementId = element.getId();
            state.buildup = 0;
        }

        int baseAdd = fromPatrol ? 9 : (damageTaken >= 9.5f ? 22 : 15);
        // 积蓄速度仍随剑的突破境界提高，但整体节奏克制（蕴芒 1.00x -> 凝罡 1.20x -> 剑心 1.40x -> 太虚 1.60x）
        float realmMult = 1.0f + Math.max(0, data.realm() - 1) * 0.20f;
        int add = Math.max(1, Math.round(baseAdd * realmMult));
        state.buildup += add;
        state.lastBuildupTick = now;
        if (fromPatrol) {
            state.lastPatrolBuildupTick = now;
        }

        if (state.buildup < MAX_BUILDUP) {
            // 仅通过音调随积蓄比例渐升的轻微音效反馈，不画任何进度提示
            float progress = MathHelper.clamp((float) state.buildup / MAX_BUILDUP, 0.0f, 1.0f);
            float pitch = 0.92f + progress * 0.68f;
            world.playSound(null, target.getX(), target.getBodyY(0.5), target.getZ(),
                    SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.28f, pitch);
            return;
        }

        // 叠满 100！清空属性值并引爆专属属性特效
        state.buildup = 0;
        state.lastBurstTick = now;
        triggerElementBurst(player, target, world, sourceSword, data, element, state, now, fromPatrol);
    }

    private static void triggerElementBurst(
            ServerPlayerEntity player,
            LivingEntity target,
            ServerWorld world,
            ItemStack sourceSword,
            SwordNurtureData data,
            SwordArt element,
            TargetState state,
            long now,
            boolean fromPatrol
    ) {
        int realm = data.realm();

        switch (element) {
            case ELEMENT_METAL -> {
                // 「万刃破甲」：无视护甲穿透斩伤 + 5 秒破甲增伤 + 6 枚金色小剑插于敌身
                state.metalBrokenUntilTick = now + 100L;
                float pierceDamage = 6.0f + realm * 2.2f;
                applyInternalElementDamage(world, player, target, pierceDamage, false);
                world.playSound(null, target.getX(), target.getBodyY(0.5), target.getZ(),
                        SoundEvents.BLOCK_ANVIL_LAND, SoundCategory.PLAYERS, 0.55f, 1.65f);
                world.playSound(null, target.getX(), target.getBodyY(0.5), target.getZ(),
                        ModSounds.SWORD_CALL, SoundCategory.PLAYERS, 0.55f, 1.45f);
            }
            case ELEMENT_WOOD -> {
                // 「青藤缚生」：定身缠绕 3 秒 + 回血 3 颗心 + 微量回灵 + 绿藤缠身特效
                state.woodRootUntilTick = now + 60L;
                target.setVelocity(0.0, Math.min(0.0, target.getVelocity().y), 0.0);
                target.velocityModified = true;
                target.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, 60, 5, false, false, true));
                target.addStatusEffect(new StatusEffectInstance(StatusEffects.POISON, 60, 0, false, false, true));

                player.heal(6.0f);
                restoreSwordSpirit(player, sourceSword, data, 6, fromPatrol);
                world.playSound(null, target.getX(), target.getBodyY(0.5), target.getZ(),
                        SoundEvents.BLOCK_AZALEA_BREAK, SoundCategory.PLAYERS, 0.85f, 1.10f);
                world.playSound(null, player.getX(), player.getEyeY(), player.getZ(),
                        SoundEvents.ENTITY_EXPERIENCE_ORB_PICKUP, SoundCategory.PLAYERS, 0.45f, 1.40f);
            }
            case ELEMENT_WATER -> {
                // 「玄冰冻封」：真正冻结敌身 3 秒（禁用 AI、打断蓄力/引信、锁定朝向与位移、持续冻伤寒颤）+ 下次攻击碎冰 +50%
                if (!state.waterFreezeActive && target instanceof MobEntity mob) {
                    state.waterSavedAiDisabled = mob.isAiDisabled();
                }
                state.waterFreezeActive = true;
                state.waterFrozenUntilTick = now + 60L;
                state.waterShatterReady = true;
                state.frozenYaw = target.getYaw();
                state.frozenHeadYaw = target.getHeadYaw();
                state.frozenBodyYaw = target.getBodyYaw();
                state.frozenPitch = target.getPitch();

                target.extinguish();
                target.clearActiveItem();
                target.setFrozenTicks(Math.max(target.getMinFreezeDamageTicks() + 120, 260));
                target.setVelocity(0.0, target.hasNoGravity() ? 0.0 : Math.min(0.0, target.getVelocity().y), 0.0);
                target.velocityModified = true;
                target.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, 65, 6, false, false, true));

                if (target instanceof MobEntity mob) {
                    mob.setAttacking(false);
                    mob.setAiDisabled(true);
                }
                if (target instanceof CreeperEntity creeper && !creeper.isIgnited()) {
                    creeper.setFuseSpeed(-1);
                }

                world.spawnParticles(ParticleTypes.SNOWFLAKE,
                        target.getX(), target.getBodyY(0.5), target.getZ(),
                        14, target.getWidth() * 0.45, target.getHeight() * 0.45, target.getWidth() * 0.45, 0.04);
                world.playSound(null, target.getX(), target.getBodyY(0.5), target.getZ(),
                        SoundEvents.BLOCK_AMETHYST_CLUSTER_BREAK, SoundCategory.PLAYERS, 0.90f, 1.45f);
                world.playSound(null, target.getX(), target.getBodyY(0.5), target.getZ(),
                        SoundEvents.ENTITY_PLAYER_HURT_FREEZE, SoundCategory.PLAYERS, 0.70f, 1.10f);
            }
            case ELEMENT_FIRE -> {
                // 「业火焚爆」：半径 3.5 格烈焰爆燃 + 必定点燃当前目标与周围敌对目标 + 击退 + 烈焰粒子
                float fireDamage = 7.0f + realm * 1.8f;
                double radius = 3.5;
                Vec3d center = target.getPos();
                Box box = target.getBoundingBox().expand(radius);
                List<LivingEntity> areaTargets = world.getEntitiesByClass(
                        LivingEntity.class,
                        box,
                        e -> (e == target || isValidAoeTarget(player, e))
                                && e != player
                                && e.isAlive()
                                && e.squaredDistanceTo(center) <= radius * radius
                );
                for (LivingEntity hit : areaTargets) {
                    hit.setOnFireFor(5);
                    applyInternalElementDamage(world, player, hit, fireDamage, true);
                    Vec3d push = hit.getPos().subtract(center);
                    if (push.lengthSquared() < 1.0e-4) {
                        push = hit.getPos().subtract(player.getPos());
                    }
                    Vec3d horiz = new Vec3d(push.x, 0.0, push.z);
                    if (horiz.lengthSquared() > 1.0e-4) {
                        horiz = horiz.normalize();
                        hit.addVelocity(horiz.x * 0.55, 0.25, horiz.z * 0.55);
                        hit.velocityModified = true;
                    }
                }
                world.spawnParticles(ParticleTypes.FLAME,
                        center.x, center.y + target.getHeight() * 0.5, center.z,
                        28, 0.75, 0.45, 0.75, 0.16);
                world.spawnParticles(ParticleTypes.LAVA,
                        center.x, center.y + target.getHeight() * 0.4, center.z,
                        10, 0.45, 0.35, 0.45, 0.06);
                world.playSound(null, center.x, center.y + 0.6, center.z,
                        SoundEvents.ENTITY_GENERIC_EXPLODE.value(), SoundCategory.PLAYERS, 0.65f, 1.25f);
                world.playSound(null, center.x, center.y + 0.6, center.z,
                        SoundEvents.ITEM_FIRECHARGE_USE, SoundCategory.PLAYERS, 0.90f, 0.95f);
            }
            case ELEMENT_EARTH -> {
                // 「厚土镇岳」：周围强击退震压 + 赐予剑主 6.0 吸收护盾与抗性 II + 厚土方圆法阵特效
                double radius = 3.8;
                Vec3d center = target.getPos();
                Box box = target.getBoundingBox().expand(radius);
                List<LivingEntity> areaTargets = world.getEntitiesByClass(
                        LivingEntity.class,
                        box,
                        e -> isValidAoeTarget(player, e) && e.squaredDistanceTo(center) <= radius * radius
                );
                for (LivingEntity hit : areaTargets) {
                    hit.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, 60, 2, false, false, true));
                    hit.addStatusEffect(new StatusEffectInstance(StatusEffects.WEAKNESS, 60, 0, false, false, true));
                    Vec3d push = hit.getPos().subtract(player.getPos());
                    Vec3d horiz = new Vec3d(push.x, 0.0, push.z);
                    if (horiz.lengthSquared() < 1.0e-4) {
                        horiz = new Vec3d(1.0, 0.0, 0.0);
                    } else {
                        horiz = horiz.normalize();
                    }
                    hit.addVelocity(horiz.x * 0.95, 0.38, horiz.z * 0.95);
                    hit.velocityModified = true;
                }
                player.setAbsorptionAmount(Math.max(player.getAbsorptionAmount(), 6.0f));
                player.addStatusEffect(new StatusEffectInstance(StatusEffects.RESISTANCE, 120, 1, false, false, true));
                world.playSound(null, center.x, center.y + 0.5, center.z,
                        SoundEvents.BLOCK_ANVIL_PLACE, SoundCategory.PLAYERS, 0.65f, 0.65f);
                world.playSound(null, center.x, center.y + 0.5, center.z,
                        SoundEvents.BLOCK_BASALT_BREAK, SoundCategory.PLAYERS, 0.90f, 0.70f);
            }
            default -> {
                return;
            }
        }

        // 广播 3D 属性爆发视觉包
        ElementBurstPayload burstPayload = new ElementBurstPayload(
                element.getId(),
                target.getId(),
                target.getX(),
                target.getY(),
                target.getZ(),
                player.getId()
        );
        for (ServerPlayerEntity viewer : world.getPlayers()) {
            if (viewer.squaredDistanceTo(target) <= 64.0 * 64.0) {
                ServerPlayNetworking.send(viewer, burstPayload);
            }
        }
    }

    private static void applyInternalElementDamage(
            ServerWorld world,
            ServerPlayerEntity player,
            LivingEntity target,
            float amount,
            boolean fireType
    ) {
        DamageSource source = fireType
                ? world.getDamageSources().inFire()
                : world.getDamageSources().indirectMagic(player, player);
        applyInternalDamageWithSource(target, amount, source);
    }

    private static void applyInternalDamageWithSource(LivingEntity target, float amount, DamageSource source) {
        INTERNAL_ELEMENT_DAMAGE.set(true);
        try {
            target.timeUntilRegen = 0;
            target.damage(source, amount);
        } finally {
            INTERNAL_ELEMENT_DAMAGE.set(false);
        }
    }

    private static void releaseWaterFreeze(LivingEntity target, TargetState state) {
        state.waterFreezeActive = false;
        state.waterShatterReady = false;
        state.waterFrozenUntilTick = 0L;
        target.setFrozenTicks(0);
        if (target instanceof MobEntity mob) {
            mob.setAiDisabled(state.waterSavedAiDisabled);
        }
        state.waterSavedAiDisabled = false;
    }

    private static void restoreSwordSpirit(
            ServerPlayerEntity player,
            ItemStack swordStack,
            SwordNurtureData data,
            int amount,
            boolean fromPatrol
    ) {
        SwordNurtureData updated = data.withAddedSpiritEnergy(amount);
        swordStack.set(ModComponents.SWORD_DATA, updated);
        if (fromPatrol) {
            AutoAttackSwordEntity patrol = SwordPatrolManager.getActivePatrolEntity(player);
            if (patrol != null) {
                patrol.syncHostedVisualsPublic();
            }
        }
    }

    private static boolean isValidAoeTarget(ServerPlayerEntity player, LivingEntity entity) {
        if (entity == player || !entity.isAlive() || entity.isSpectator() || player.isTeammate(entity)) {
            return false;
        }
        if (entity instanceof TameableEntity tame && tame.isTamed()) {
            return false;
        }
        return entity instanceof Monster || (entity instanceof MobEntity mob && mob.getTarget() == player);
    }

    private static void onServerTick(MinecraftServer server) {
        long tick = server.getTicks();

        // 维持木灵定身与水灵冰封的实体控制，并定期清理过期条目
        Iterator<Map.Entry<UUID, TargetState>> it = TARGET_STATES.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, TargetState> entry = it.next();
            TargetState state = entry.getValue();

            LivingEntity resolved = null;
            for (ServerWorld world : server.getWorlds()) {
                if (world.getEntity(entry.getKey()) instanceof LivingEntity living && living.isAlive()) {
                    resolved = living;
                    long now = world.getTime();
                    if (now < state.woodRootUntilTick) {
                        Vec3d v = living.getVelocity();
                        living.setVelocity(0.0, Math.min(0.0, v.y), 0.0);
                        living.velocityModified = true;
                    }
                    if (state.waterFreezeActive) {
                        if (now < state.waterFrozenUntilTick) {
                            Vec3d v = living.getVelocity();
                            living.setVelocity(0.0, living.hasNoGravity() ? 0.0 : Math.min(0.0, v.y), 0.0);
                            living.velocityModified = true;
                            living.setYaw(state.frozenYaw);
                            living.setHeadYaw(state.frozenHeadYaw);
                            living.setBodyYaw(state.frozenBodyYaw);
                            living.setPitch(state.frozenPitch);
                            living.setFrozenTicks(Math.max(living.getMinFreezeDamageTicks() + 80, 220));
                            if (living instanceof MobEntity mob) {
                                mob.setAiDisabled(true);
                                mob.setAttacking(false);
                            }
                            if ((state.waterFrozenUntilTick - now) % 20L == 0L && living.isAlive()) {
                                applyInternalDamageWithSource(living, 1.5f, world.getDamageSources().freeze());
                                world.spawnParticles(ParticleTypes.SNOWFLAKE,
                                        living.getX(), living.getBodyY(0.55), living.getZ(),
                                        4, living.getWidth() * 0.35, living.getHeight() * 0.35, living.getWidth() * 0.35, 0.02);
                            }
                        } else {
                            releaseWaterFreeze(living, state);
                        }
                    }
                    break;
                }
            }

            if (resolved == null && tick % 40 == 0) {
                it.remove();
            }
        }
    }

    private static class TargetState {
        String buildupElementId = "";
        int buildup = 0;
        long lastBuildupTick = 0L;
        long lastPatrolBuildupTick = 0L;
        long lastBurstTick = 0L;
        long waterShatteredTick = -1L;

        long metalBrokenUntilTick = 0L;
        long woodRootUntilTick = 0L;
        long waterFrozenUntilTick = 0L;
        boolean waterShatterReady = false;
        boolean waterFreezeActive = false;
        boolean waterSavedAiDisabled = false;
        float frozenYaw = 0.0f;
        float frozenHeadYaw = 0.0f;
        float frozenBodyYaw = 0.0f;
        float frozenPitch = 0.0f;
    }
}

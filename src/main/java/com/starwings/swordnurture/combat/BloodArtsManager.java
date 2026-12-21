package com.starwings.swordnurture.combat;

import com.starwings.swordnurture.SwordNurture;
import com.starwings.swordnurture.component.SwordArt;
import com.starwings.swordnurture.component.SwordNurtureData;
import com.starwings.swordnurture.entity.AutoAttackSwordEntity;
import com.starwings.swordnurture.entity.SwordMountEntity;
import com.starwings.swordnurture.network.BloodArtsVfxPayload;
import com.starwings.swordnurture.network.SyncBloodArtsStatePayload;
import com.starwings.swordnurture.registry.ModComponents;
import com.starwings.swordnurture.registry.ModSounds;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.attribute.EntityAttribute;
import net.minecraft.entity.attribute.EntityAttributeInstance;
import net.minecraft.entity.attribute.EntityAttributeModifier;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.passive.TameableEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 血魔系神通服务端核心管理器（4 项全实装）：
 * <ul>
 *     <li>「煞气凛然」（{@code blood_aura}）：击杀叠加最高 10 层煞气，逐层衰减，每层增伤 +5%、移速 +2%。</li>
 *     <li>「嗜血狂斩」（{@code bloodthirst_slash}）：近战命中按造成伤害比例吸血 + 残血梯度增伤（最高 +65%）。</li>
 *     <li>「共生」（{@code symbiosis}）：人剑血契·生死同命——主动以血饲剑化海量灵力、境界反哺生命/攻伤/抗性、
 *     灵血互通代偿消耗、溢出吸血转血魂护盾，以及致命一击燃灵替死。</li>
 *     <li>「血海修罗」（{@code crimson_tempest}）：半径 28 格超大血海修罗阵法（阵内渲染血红雾气）、
 *     背后修罗双刃法相协同巨斩、以及二段主动/到期触发「血海归元」全阵处决与万血倒卷回涌。</li>
 * </ul>
 */
public final class BloodArtsManager {
    public static final float CRIMSON_DOMAIN_RADIUS = 28.0f;
    private static final int CRIMSON_DOMAIN_DURATION_TICKS = 440; // 22 秒
    private static final int CRIMSON_DOMAIN_MIN_RECAST_TICKS = 15;
    private static final int CRIMSON_DOMAIN_COOLDOWN_TICKS = 440; // 22 秒
    private static final int CRIMSON_SPIRIT_COST = 120;

    private static final int AURA_MAX_STACKS = 10;
    private static final int AURA_DURATION_TICKS = 240; // 12 秒后开始逐层衰减
    private static final int AURA_STEP_DECAY_TICKS = 20; // 每秒衰减 1 层

    private static final int SYMBIOSIS_DURATION_TICKS = 500; // 25 秒
    private static final int SYMBIOSIS_COOLDOWN_TICKS = 360; // 18 秒
    private static final int SYMBIOSIS_RESCUE_COOLDOWN_TICKS = 1800; // 90 秒

    private static final Identifier AURA_MOVE_SPEED_ID = Identifier.of(SwordNurture.MOD_ID, "blood_aura_move_speed");
    private static final Identifier SYMBIOSIS_MAX_HEALTH_ID = Identifier.of(SwordNurture.MOD_ID, "symbiosis_max_health");
    private static final Identifier SYMBIOSIS_ATTACK_DAMAGE_ID = Identifier.of(SwordNurture.MOD_ID, "symbiosis_attack_damage");

    private static final Map<UUID, BloodRuntime> STATES = new HashMap<>();
    private static final ThreadLocal<Boolean> IN_INTERNAL_DAMAGE = ThreadLocal.withInitial(() -> false);
    private static long serverTicks = 0L;

    private BloodArtsManager() {
    }

    public static void register() {
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            ServerPlayerEntity joined = handler.player;
            // 将当前同世界所有活跃血魔状态同步给新进服玩家
            for (ServerPlayerEntity other : joined.getServerWorld().getPlayers()) {
                BloodRuntime rt = STATES.get(other.getUuid());
                if (rt != null && rt.hasAnyVisualState()) {
                    ServerPlayNetworking.send(joined, rt.toSyncPayload(other.getId(), serverTicks));
                }
            }
        });

        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            ServerPlayerEntity player = handler.player;
            BloodRuntime removed = STATES.remove(player.getUuid());
            clearBloodModifiers(player);
            if (removed != null) {
                broadcastStateClear(player);
            }
        });

        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            STATES.clear();
            serverTicks = 0L;
        });

        ServerTickEvents.END_SERVER_TICK.register(BloodArtsManager::onServerTick);

        // 击杀生物叠加「煞气凛然」
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (entity.getWorld().isClient || !(source.getAttacker() instanceof ServerPlayerEntity player)) {
                return;
            }
            if (!isValidCombatTarget(player, entity, false)) {
                return;
            }
            SwordHolder holder = findSwordForArt(player, SwordArt.BLOOD_AURA.getId());
            if (holder == null) {
                return;
            }
            BloodRuntime rt = STATES.computeIfAbsent(player.getUuid(), id -> new BloodRuntime());
            int prev = rt.auraStacks;
            rt.auraStacks = Math.min(AURA_MAX_STACKS, rt.auraStacks + 1);
            rt.auraDecayTick = serverTicks + AURA_DURATION_TICKS;
            applyAuraMoveSpeed(player, rt.auraStacks);
            if (rt.auraStacks != prev || rt.auraStacks == AURA_MAX_STACKS) {
                syncPlayerState(player, rt);
            }
            player.sendMessage(
                    Text.literal("「煞气凛然」×" + rt.auraStacks + "（伤害 +" + (rt.auraStacks * 5) + "%）")
                            .formatted(Formatting.DARK_RED),
                    true
            );
        });

        // 近战命中：触发「嗜血狂斩」吸血与特效 + 领域内「修罗法相」协同巨斩
        ServerLivingEntityEvents.AFTER_DAMAGE.register((target, source, baseDamageTaken, damageTaken, blocked) -> {
            if (Boolean.TRUE.equals(IN_INTERNAL_DAMAGE.get()) || target.getWorld().isClient || blocked || damageTaken <= 0.5f) {
                return;
            }
            if (!(source.getAttacker() instanceof ServerPlayerEntity player) || target == player) {
                return;
            }
            if (!isValidCombatTarget(player, target, false)) {
                return;
            }

            BloodRuntime rt = STATES.get(player.getUuid());
            boolean symbiosisActive = rt != null && rt.isSymbiosisActive(serverTicks);
            int symbiosisRealm = symbiosisActive ? rt.symbiosisRealm : 0;

            // 1. 「嗜血狂斩」近战命中吸血与猩红残月视觉
            ItemStack mainHand = player.getMainHandStack();
            SwordNurtureData mainData = SwordCombatHelper.getActiveOwnedData(player, mainHand);
            if (mainData != null
                    && (mainData.spiritEnergy() > 0 || symbiosisActive)
                    && mainData.arts().contains(SwordArt.BLOODTHIRST_SLASH.getId())) {
                BloodRuntime state = STATES.computeIfAbsent(player.getUuid(), id -> new BloodRuntime());
                if (serverTicks >= state.nextLifestealTick) {
                    state.nextLifestealTick = serverTicks + 7;
                    float missingRatio = computeMissingHpRatio(player);
                    float healRatio = 0.12f + missingRatio * 0.125f; // 12% ~ 22%
                    float healAmount = Math.min(6.0f, damageTaken * healRatio);
                    healWithSymbiosisOverflow(player, healAmount, symbiosisActive, symbiosisRealm);

                    if (missingRatio >= 0.25f || damageTaken >= 10.0f) {
                        float vfxScale = 0.95f + missingRatio * 0.75f;
                        broadcastBloodVfx(player.getServerWorld(), BloodArtsVfxPayload.KIND_BLOODTHIRST_SLASH,
                                player.getId(),
                                player.getEyePos(),
                                target.getPos().add(0.0, target.getHeight() * 0.55, 0.0),
                                player.getYaw(), vfxScale);
                    }
                }
            }

            // 2. 「血海修罗」领域期间：修罗法相协同巨刃横扫
            if (rt != null && rt.isDomainActive(serverTicks) && serverTicks >= rt.nextAvatarSlashTick) {
                if (isInsideDomain(rt, player.getPos(), 4.0) || isInsideDomain(rt, target.getPos(), 2.0)) {
                    rt.nextAvatarSlashTick = serverTicks + 9;
                    performAsuraAvatarFollowUpSlash(player, rt, target);
                }
            }
        });
    }

    /**
     * 结算血魔系出伤增幅（供 {@link SwordCombatHelper#modifyConditionalDamage} 调用）：
     * 煞气凛然层数增伤 + 嗜血狂斩残血梯度增伤。
     */
    public static float modifyOutgoingDamage(ServerPlayerEntity player, LivingEntity target, float damage) {
        if (player == null || target == null || damage <= 0.0f) {
            return damage;
        }
        float modified = damage;
        BloodRuntime rt = STATES.get(player.getUuid());
        boolean symbiosisActive = rt != null && rt.isSymbiosisActive(serverTicks);

        // 1. 煞气凛然：每层 +5%（满 10 层 +50%）
        if (rt != null && rt.auraStacks > 0) {
            modified *= (1.0f + rt.auraStacks * 0.05f);
        }

        // 2. 嗜血狂斩：残血梯度增伤（最高 +65%）
        ItemStack mainHand = player.getMainHandStack();
        SwordNurtureData mainData = SwordCombatHelper.getActiveOwnedData(player, mainHand);
        if (mainData != null
                && (mainData.spiritEnergy() > 0 || symbiosisActive)
                && mainData.arts().contains(SwordArt.BLOODTHIRST_SLASH.getId())) {
            float missingRatio = computeMissingHpRatio(player);
            if (missingRatio > 0.01f) {
                modified *= (1.0f + missingRatio * 0.8125f);
            }
        }
        return modified;
    }

    /**
     * 「共生」剑魂替死（供 {@link com.starwings.swordnurture.mixin.LivingEntityLethalRescueMixin} 调用）：
     * 受到致命伤害时，若拥有带「共生」的本命剑且灵力 >= 150，燃尽大量灵力替剑主承劫。
     */
    public static boolean trySymbiosisLethalRescue(ServerPlayerEntity player, DamageSource source) {
        if (player == null || player.isCreative() || player.isSpectator()) {
            return false;
        }
        BloodRuntime rt = STATES.computeIfAbsent(player.getUuid(), id -> new BloodRuntime());
        if (serverTicks < rt.rescueCooldownUntilTick) {
            return false;
        }
        SwordHolder holder = findSwordForArt(player, SwordArt.SYMBIOSIS.getId());
        if (holder == null) {
            return false;
        }
        SwordNurtureData data = holder.data;
        if (data.isSpiritOverdrafted() || data.spiritEnergy() < 150) {
            return false;
        }

        int burnCost = Math.max(150, data.getEffectiveMaxSpiritEnergy() / 2);
        int actualBurn = Math.min(data.spiritEnergy(), burnCost);
        holder.updateData(player, data.withAddedSpiritEnergy(-actualBurn));

        rt.rescueCooldownUntilTick = serverTicks + SYMBIOSIS_RESCUE_COOLDOWN_TICKS;
        // 顺势唤醒短时共生护体（至少保留 10 秒）
        rt.symbiosisEndTick = Math.max(rt.symbiosisEndTick, serverTicks + 200);
        rt.symbiosisRealm = Math.max(rt.symbiosisRealm, data.realm());
        applySymbiosisAttributes(player, rt.symbiosisRealm);

        player.setHealth(Math.min(player.getMaxHealth(), 4.0f));
        player.setAbsorptionAmount(Math.max(player.getAbsorptionAmount(), 6.0f));
        player.extinguish();
        player.clearStatusEffects();
        player.addStatusEffect(new StatusEffectInstance(StatusEffects.RESISTANCE, 60, 2, false, false, true));
        player.addStatusEffect(new StatusEffectInstance(StatusEffects.REGENERATION, 60, 1, false, false, true));
        player.timeUntilRegen = 40;

        ServerWorld world = player.getServerWorld();
        double blastRadius = 8.0;
        float blastDamage = 10.0f + data.realm() * 3.0f;
        List<LivingEntity> nearby = world.getEntitiesByClass(
                LivingEntity.class,
                player.getBoundingBox().expand(blastRadius),
                e -> isHostileOrCombatTarget(player, e)
        );
        IN_INTERNAL_DAMAGE.set(true);
        try {
            for (LivingEntity enemy : nearby) {
                Vec3d push = enemy.getPos().subtract(player.getPos());
                double dist = Math.max(0.2, push.horizontalLength());
                enemy.takeKnockback(1.35, -push.x / dist, -push.z / dist);
                enemy.damage(world.getDamageSources().playerAttack(player), blastDamage);
            }
        } finally {
            IN_INTERNAL_DAMAGE.set(false);
        }

        world.playSound(null, player.getX(), player.getY(), player.getZ(),
                ModSounds.MYRIAD_SUMMON_RING, SoundCategory.PLAYERS, 1.15f, 0.65f);
        world.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.ITEM_TOTEM_USE, SoundCategory.PLAYERS, 0.85f, 0.72f);
        broadcastBloodVfx(world, BloodArtsVfxPayload.KIND_SYMBIOSIS_RESCUE,
                player.getId(), player.getPos(), player.getPos(), player.getYaw(), (float) blastRadius);
        syncPlayerState(player, rt);
        player.sendMessage(
                Text.literal("「共生·剑魂替死」！本命剑燃尽 " + actualBurn + " 灵力代主承劫！").formatted(Formatting.DARK_RED, Formatting.BOLD),
                true
        );
        return true;
    }

    /**
     * 催动「共生」（R 轮盘触发）：以血饲剑换取海量灵力并开启 25 秒「血契共生」态。
     */
    public static void triggerSymbiosis(ServerPlayerEntity player) {
        SwordHolder holder = findSwordForArt(player, SwordArt.SYMBIOSIS.getId());
        if (holder == null) {
            player.sendMessage(Text.literal("未持有领悟「共生」的本命剑！").formatted(Formatting.GRAY), true);
            return;
        }
        if (holder.data.isSpiritOverdrafted()) {
            player.sendMessage(Text.literal("本命剑灵力透支中，暂无法结下血契！").formatted(Formatting.RED), true);
            return;
        }

        BloodRuntime rt = STATES.computeIfAbsent(player.getUuid(), id -> new BloodRuntime());
        if (serverTicks < rt.symbiosisCooldownUntilTick) {
            long sec = Math.max(1L, (rt.symbiosisCooldownUntilTick - serverTicks + 19) / 20);
            player.sendMessage(Text.literal("「共生」血契调息中（剩余 " + sec + " 秒）").formatted(Formatting.GRAY), true);
            return;
        }

        float currentHp = player.getHealth();
        float sacrifice = currentHp > 2.5f ? Math.min(currentHp - 2.0f, currentHp * 0.35f) : 0.0f;
        if (sacrifice > 0.05f) {
            player.setHealth(Math.max(2.0f, currentHp - sacrifice));
        }

        int spiritGain = 80 + Math.round(sacrifice * 28.0f);
        SwordNurtureData updated = holder.data.withAddedSpiritEnergy(spiritGain);
        holder.updateData(player, updated);

        rt.symbiosisEndTick = serverTicks + SYMBIOSIS_DURATION_TICKS;
        rt.symbiosisCooldownUntilTick = serverTicks + SYMBIOSIS_COOLDOWN_TICKS;
        rt.symbiosisRealm = updated.realm();

        applySymbiosisAttributes(player, rt.symbiosisRealm);
        // 同步赋予一次血魂护盾起始量，保证献血后不脆
        float startShield = 2.0f + rt.symbiosisRealm * 1.5f;
        player.setAbsorptionAmount(Math.max(player.getAbsorptionAmount(), startShield));

        ServerWorld world = player.getServerWorld();
        world.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.ENTITY_WARDEN_HEARTBEAT, SoundCategory.PLAYERS, 1.2f, 0.85f);
        world.playSound(null, player.getX(), player.getY(), player.getZ(),
                ModSounds.SWORD_DRAW, SoundCategory.PLAYERS, 0.9f, 0.72f);

        broadcastBloodVfx(world, BloodArtsVfxPayload.KIND_SYMBIOSIS_PACT,
                player.getId(), player.getPos(), player.getPos(), player.getYaw(), 1.0f + rt.symbiosisRealm * 0.2f);
        syncPlayerState(player, rt);

        player.sendMessage(
                Text.literal(String.format("「共生」血契已立！献血 %.1f 化灵 +%d，人剑同命 25 秒", sacrifice, spiritGain))
                        .formatted(Formatting.DARK_RED),
                true
        );
    }

    /**
     * 催动「血海修罗」（X 轮盘选定按 C 触发）：
     * <ul>
     *     <li>常态：展开半径 28 格的超大「血海修罗界」，持续 10 秒，阵内笼罩血红雾气并唤出修罗双刃法相；</li>
     *     <li>领域期间再按 C：提前引爆二段终结「血海归元」，处决全阵目标并万血倒卷回涌。</li>
     * </ul>
     */
    public static void triggerCrimsonTempest(ServerPlayerEntity player) {
        BloodRuntime rt = STATES.computeIfAbsent(player.getUuid(), id -> new BloodRuntime());

        // 若已在血海修罗领域中，再次按 C 触发二段终结「血海归元」
        if (rt.isDomainActive(serverTicks)) {
            if (serverTicks - rt.domainStartTick >= CRIMSON_DOMAIN_MIN_RECAST_TICKS) {
                detonateCrimsonDomain(player, rt);
            }
            return;
        }

        SwordHolder holder = findSwordForArt(player, SwordArt.CRIMSON_TEMPEST.getId());
        if (holder == null) {
            player.sendMessage(Text.literal("未持有领悟「血海修罗」的本命剑！").formatted(Formatting.GRAY), true);
            return;
        }
        if (holder.data.isSpiritOverdrafted()) {
            player.sendMessage(Text.literal("本命剑灵力透支中，无法展开血海修罗界！").formatted(Formatting.RED), true);
            return;
        }
        if (serverTicks < rt.domainCooldownUntilTick) {
            long sec = Math.max(1L, (rt.domainCooldownUntilTick - serverTicks + 19) / 20);
            player.sendMessage(Text.literal("「血海修罗」冷却中（剩余 " + sec + " 秒）").formatted(Formatting.GRAY), true);
            return;
        }

        boolean symbiosisActive = rt.isSymbiosisActive(serverTicks);
        int curSpirit = holder.data.spiritEnergy();
        int spiritToSpend = Math.min(curSpirit, CRIMSON_SPIRIT_COST);
        int shortfall = CRIMSON_SPIRIT_COST - spiritToSpend;

        float extraBloodCost = 0.0f;
        if (shortfall > 0) {
            if (!symbiosisActive) {
                player.sendMessage(
                        Text.literal("灵力不足！展开「血海修罗」需 " + CRIMSON_SPIRIT_COST + " 灵力（当前 " + curSpirit + "）")
                                .formatted(Formatting.RED),
                        true
                );
                return;
            }
            extraBloodCost = shortfall / 15.0f;
        }

        // 消耗灵力与 25% 当前生命（保底留 2.0 HP）
        if (spiritToSpend > 0) {
            holder.updateData(player, holder.data.withAddedSpiritEnergy(-spiritToSpend));
        }
        float hp = player.getHealth();
        float bloodCost = hp * 0.25f + extraBloodCost;
        if (hp > 2.0f) {
            player.setHealth(Math.max(2.0f, hp - bloodCost));
        }

        rt.domainActive = true;
        rt.domainWorldKey = player.getServerWorld().getRegistryKey();
        rt.domainCenter = player.getPos();
        rt.domainStartTick = serverTicks;
        rt.domainEndTick = serverTicks + CRIMSON_DOMAIN_DURATION_TICKS;
        rt.domainRealm = holder.data.realm();
        rt.nextDomainPulseTick = serverTicks + 10;

        ServerWorld world = player.getServerWorld();
        world.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.ENTITY_WITHER_SPAWN, SoundCategory.PLAYERS, 0.75f, 0.68f);
        world.playSound(null, player.getX(), player.getY(), player.getZ(),
                ModSounds.MYRIAD_GIANT_SWEEP, SoundCategory.PLAYERS, 1.15f, 0.62f);

        broadcastBloodVfx(world, BloodArtsVfxPayload.KIND_CRIMSON_DOMAIN_OPEN,
                player.getId(), rt.domainCenter, rt.domainCenter, player.getYaw(), CRIMSON_DOMAIN_RADIUS);
        syncPlayerState(player, rt);
    }

    private static void onServerTick(MinecraftServer server) {
        serverTicks++;

        Iterator<Map.Entry<UUID, BloodRuntime>> it = STATES.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, BloodRuntime> entry = it.next();
            UUID uuid = entry.getKey();
            BloodRuntime rt = entry.getValue();
            ServerPlayerEntity player = server.getPlayerManager().getPlayer(uuid);
            if (player == null || !player.isAlive()) {
                if (rt.domainActive && player != null) {
                    rt.domainActive = false;
                    broadcastStateClear(player);
                }
                if (player != null) {
                    clearBloodModifiers(player);
                }
                it.remove();
                continue;
            }

            boolean dirty = false;

            // 1. 煞气逐层衰减
            if (rt.auraStacks > 0 && serverTicks >= rt.auraDecayTick) {
                rt.auraStacks--;
                rt.auraDecayTick = serverTicks + AURA_STEP_DECAY_TICKS;
                applyAuraMoveSpeed(player, rt.auraStacks);
                dirty = true;
            }

            // 2. 共生血契维护与过期清理
            if (rt.symbiosisEndTick > 0) {
                if (serverTicks >= rt.symbiosisEndTick) {
                    rt.symbiosisEndTick = 0L;
                    rt.symbiosisRealm = 0;
                    removeModifier(player, EntityAttributes.GENERIC_MAX_HEALTH, SYMBIOSIS_MAX_HEALTH_ID);
                    removeModifier(player, EntityAttributes.GENERIC_ATTACK_DAMAGE, SYMBIOSIS_ATTACK_DAMAGE_ID);
                    if (player.getHealth() > player.getMaxHealth()) {
                        player.setHealth(player.getMaxHealth());
                    }
                    player.sendMessage(Text.literal("「共生」血契渐息。").formatted(Formatting.GRAY), true);
                    dirty = true;
                } else if (serverTicks % 20 == 0) {
                    int resistAmp = rt.symbiosisRealm >= 3 ? 1 : 0;
                    player.addStatusEffect(new StatusEffectInstance(
                            StatusEffects.RESISTANCE, 35, resistAmp, true, false, false));
                }
            }

            // 3. 血海修罗领域维护与到期自动引爆
            if (rt.domainActive) {
                if (player.getServerWorld().getRegistryKey() != rt.domainWorldKey) {
                    rt.domainActive = false;
                    rt.domainCooldownUntilTick = serverTicks + CRIMSON_DOMAIN_COOLDOWN_TICKS;
                    dirty = true;
                } else if (serverTicks >= rt.domainEndTick) {
                    detonateCrimsonDomain(player, rt);
                    dirty = false; // detonate 内部已 sync
                } else if (serverTicks >= rt.nextDomainPulseTick) {
                    rt.nextDomainPulseTick = serverTicks + 10;
                    tickCrimsonDomainPulse(player, rt);
                    if (serverTicks % 20 == 0) {
                        dirty = true; // 定期刷新剩余时间给客户端
                    }
                }
            }

            if (dirty) {
                syncPlayerState(player, rt);
            }
        }
    }

    private static void tickCrimsonDomainPulse(ServerPlayerEntity player, BloodRuntime rt) {
        ServerWorld world = player.getServerWorld();
        Box box = new Box(
                rt.domainCenter.x - CRIMSON_DOMAIN_RADIUS, rt.domainCenter.y - 8.0, rt.domainCenter.z - CRIMSON_DOMAIN_RADIUS,
                rt.domainCenter.x + CRIMSON_DOMAIN_RADIUS, rt.domainCenter.y + 16.0, rt.domainCenter.z + CRIMSON_DOMAIN_RADIUS
        );
        List<LivingEntity> enemies = world.getEntitiesByClass(
                LivingEntity.class, box,
                e -> isHostileOrCombatTarget(player, e) && isInsideDomain(rt, e.getPos(), 0.0)
        );
        boolean doErosion = ((serverTicks - rt.domainStartTick) % 20) == 0;
        float erosionDmg = 1.5f + rt.domainRealm * 0.5f;

        IN_INTERNAL_DAMAGE.set(true);
        try {
            for (LivingEntity enemy : enemies) {
                enemy.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, 25, 0, true, false, false));
                if (doErosion) {
                    enemy.damage(world.getDamageSources().magic(), erosionDmg);
                }
            }
        } finally {
            IN_INTERNAL_DAMAGE.set(false);
        }
    }

    /**
     * 领域内「修罗法相」协同巨刃横扫：沿剑主朝向 8.5 格 120° 扇面斩出双重交叉猩红巨刃。
     */
    private static void performAsuraAvatarFollowUpSlash(ServerPlayerEntity player, BloodRuntime rt, LivingEntity primaryTarget) {
        ServerWorld world = player.getServerWorld();
        Vec3d origin = player.getPos().add(0.0, player.getStandingEyeHeight() * 0.65, 0.0);
        Vec3d forward = Vec3d.fromPolar(0.0f, player.getYaw()).normalize();
        double range = 8.5;

        List<LivingEntity> candidates = world.getEntitiesByClass(
                LivingEntity.class,
                player.getBoundingBox().expand(range, 4.0, range),
                e -> isHostileOrCombatTarget(player, e)
        );

        float baseSlashDmg = (6.0f + rt.domainRealm * 2.5f) * (1.0f + rt.auraStacks * 0.05f);
        boolean symbiosisActive = rt.isSymbiosisActive(serverTicks);
        int hitCount = 0;

        IN_INTERNAL_DAMAGE.set(true);
        try {
            for (LivingEntity enemy : candidates) {
                Vec3d to = enemy.getPos().subtract(player.getPos());
                double horizDist = to.horizontalLength();
                if (horizDist > range) {
                    continue;
                }
                boolean inCone = enemy == primaryTarget || horizDist < 2.2
                        || to.multiply(1.0, 0.0, 1.0).normalize().dotProduct(forward) >= 0.42;
                if (!inCone) {
                    continue;
                }
                if (enemy.damage(world.getDamageSources().playerAttack(player), baseSlashDmg)) {
                    hitCount++;
                }
            }
        } finally {
            IN_INTERNAL_DAMAGE.set(false);
        }

        if (hitCount > 0) {
            float totalHeal = Math.min(8.0f, hitCount * 1.8f);
            healWithSymbiosisOverflow(player, totalHeal, symbiosisActive, rt.symbiosisRealm);
        }

        world.playSound(null, origin.x, origin.y, origin.z,
                ModSounds.MYRIAD_SLASH_HIT, SoundCategory.PLAYERS, 0.85f, 0.72f);
        broadcastBloodVfx(world, BloodArtsVfxPayload.KIND_CRIMSON_AVATAR_SLASH,
                player.getId(), origin, origin.add(forward.multiply(4.2)), player.getYaw(), (float) range);
    }

    /**
     * 二段终结「血海归元」：整片 28 格血海倒卷处决所有阵内敌人，并将海量血气光流抽回剑主与剑身。
     */
    private static void detonateCrimsonDomain(ServerPlayerEntity player, BloodRuntime rt) {
        rt.domainActive = false;
        rt.domainCooldownUntilTick = serverTicks + CRIMSON_DOMAIN_COOLDOWN_TICKS;

        ServerWorld world = player.getServerWorld();
        Vec3d center = rt.domainCenter;
        Box box = new Box(
                center.x - CRIMSON_DOMAIN_RADIUS, center.y - 8.0, center.z - CRIMSON_DOMAIN_RADIUS,
                center.x + CRIMSON_DOMAIN_RADIUS, center.y + 18.0, center.z + CRIMSON_DOMAIN_RADIUS
        );
        List<LivingEntity> targets = world.getEntitiesByClass(
                LivingEntity.class, box,
                e -> isHostileOrCombatTarget(player, e) && isInsideDomain(rt, e.getPos(), 1.5)
        );

        float execDamage = (12.0f + rt.domainRealm * 4.0f) * (1.0f + rt.auraStacks * 0.05f);
        int hitCount = 0;
        List<Vec3d> vfxTargets = new ArrayList<>();

        IN_INTERNAL_DAMAGE.set(true);
        try {
            for (LivingEntity enemy : targets) {
                Vec3d pos = enemy.getPos().add(0.0, enemy.getHeight() * 0.55, 0.0);
                if (enemy.damage(world.getDamageSources().playerAttack(player), execDamage)) {
                    hitCount++;
                    if (vfxTargets.size() < 14) {
                        vfxTargets.add(pos);
                    }
                }
            }
        } finally {
            IN_INTERNAL_DAMAGE.set(false);
        }

        // 广播二段终结演出（即便 0 目标也会在施法者处播放收剑血爆动作）
        Vec3d casterChest = player.getPos().add(0.0, player.getStandingEyeHeight() * 0.65, 0.0);
        if (vfxTargets.isEmpty()) {
            broadcastBloodVfx(world, BloodArtsVfxPayload.KIND_CRIMSON_FINALE_EXEC,
                    player.getId(), casterChest, center.add(0.0, 1.0, 0.0), player.getYaw(), 1.4f);
        } else {
            for (int i = 0; i < vfxTargets.size(); i++) {
                Vec3d tPos = vfxTargets.get(i);
                // 仅第一个包携带 casterEntityId 触发收剑动画，其余传 -1 避免重复播动画
                broadcastBloodVfx(world, BloodArtsVfxPayload.KIND_CRIMSON_FINALE_EXEC,
                        i == 0 ? player.getId() : -1,
                        casterChest, tPos, player.getYaw(), 1.35f);
            }
        }

        // 万血倒卷回涌：回血 + 溢出血盾 + 回灵 + 补煞气
        int cappedHits = Math.min(10, hitCount);
        if (cappedHits > 0) {
            float healTotal = cappedHits * 2.5f;
            boolean sym = rt.isSymbiosisActive(serverTicks);
            healWithSymbiosisOverflow(player, healTotal, true, Math.max(rt.domainRealm, sym ? rt.symbiosisRealm : 2));

            SwordHolder holder = findSwordForArt(player, SwordArt.CRIMSON_TEMPEST.getId());
            if (holder != null) {
                holder.updateData(player, holder.data.withAddedSpiritEnergy(cappedHits * 15));
            }
            if (findSwordForArt(player, SwordArt.BLOOD_AURA.getId()) != null) {
                rt.auraStacks = Math.min(AURA_MAX_STACKS, rt.auraStacks + 3);
                rt.auraDecayTick = serverTicks + AURA_DURATION_TICKS;
                applyAuraMoveSpeed(player, rt.auraStacks);
            }
        }

        world.playSound(null, player.getX(), player.getY(), player.getZ(),
                ModSounds.MYRIAD_GIANT_SWEEP, SoundCategory.PLAYERS, 1.25f, 0.55f);
        world.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.ENTITY_WARDEN_SONIC_BOOM, SoundCategory.PLAYERS, 0.65f, 0.85f);

        syncPlayerState(player, rt);
        player.sendMessage(
                Text.literal(hitCount > 0
                        ? "「血海归元」！斩绝 " + hitCount + " 敌，万血倒卷归身！"
                        : "「血海归元」！血海收卷归鞘。")
                        .formatted(Formatting.DARK_RED, Formatting.BOLD),
                true
        );
    }

    private static void healWithSymbiosisOverflow(ServerPlayerEntity player, float amount, boolean allowShieldOverflow, int realm) {
        if (amount <= 0.0f || !player.isAlive()) {
            return;
        }
        float missing = player.getMaxHealth() - player.getHealth();
        if (missing > 0.0f) {
            float toHeal = Math.min(missing, amount);
            player.heal(toHeal);
            amount -= toHeal;
        }
        if (allowShieldOverflow && amount > 0.05f) {
            float maxShield = 4.0f + Math.max(1, realm) * 2.0f;
            float nextShield = Math.min(maxShield, player.getAbsorptionAmount() + amount * 0.75f);
            if (nextShield > player.getAbsorptionAmount()) {
                player.setAbsorptionAmount(nextShield);
            }
        }
    }

    private static float computeMissingHpRatio(ServerPlayerEntity player) {
        float maxHp = Math.max(1.0f, player.getMaxHealth());
        return MathHelper.clamp(1.0f - (player.getHealth() / maxHp), 0.0f, 0.80f);
    }

    private static boolean isInsideDomain(BloodRuntime rt, Vec3d pos, double extraMargin) {
        double r = CRIMSON_DOMAIN_RADIUS + extraMargin;
        double dx = pos.x - rt.domainCenter.x;
        double dz = pos.z - rt.domainCenter.z;
        double dy = pos.y - rt.domainCenter.y;
        return (dx * dx + dz * dz) <= r * r && dy >= -8.0 && dy <= 18.0;
    }

    private static boolean isHostileOrCombatTarget(ServerPlayerEntity player, LivingEntity target) {
        return isValidCombatTarget(player, target, true);
    }

    private static boolean isValidCombatTarget(ServerPlayerEntity player, LivingEntity target, boolean requireAlive) {
        if (target == null || target == player || target instanceof ArmorStandEntity) {
            return false;
        }
        if (requireAlive && !target.isAlive()) {
            return false;
        }
        if (target instanceof TameableEntity tameable && player.getUuid().equals(tameable.getOwnerUuid())) {
            return false;
        }
        if (target instanceof PlayerEntity otherPlayer && player.isTeammate(otherPlayer)) {
            return false;
        }
        return true;
    }

    private static void applyAuraMoveSpeed(ServerPlayerEntity player, int stacks) {
        setModifier(player, EntityAttributes.GENERIC_MOVEMENT_SPEED, AURA_MOVE_SPEED_ID,
                stacks * 0.02, EntityAttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
    }

    private static void applySymbiosisAttributes(ServerPlayerEntity player, int realm) {
        int clampedRealm = MathHelper.clamp(realm, 1, 4);
        double maxHpBonus = clampedRealm * 4.0; // +4 / +8 / +12 / +16
        double dmgMult = switch (clampedRealm) {
            case 1 -> 0.10;
            case 2 -> 0.16;
            case 3 -> 0.22;
            default -> 0.30;
        };
        setModifier(player, EntityAttributes.GENERIC_MAX_HEALTH, SYMBIOSIS_MAX_HEALTH_ID,
                maxHpBonus, EntityAttributeModifier.Operation.ADD_VALUE);
        setModifier(player, EntityAttributes.GENERIC_ATTACK_DAMAGE, SYMBIOSIS_ATTACK_DAMAGE_ID,
                dmgMult, EntityAttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
    }

    private static void clearBloodModifiers(ServerPlayerEntity player) {
        removeModifier(player, EntityAttributes.GENERIC_MOVEMENT_SPEED, AURA_MOVE_SPEED_ID);
        removeModifier(player, EntityAttributes.GENERIC_MAX_HEALTH, SYMBIOSIS_MAX_HEALTH_ID);
        removeModifier(player, EntityAttributes.GENERIC_ATTACK_DAMAGE, SYMBIOSIS_ATTACK_DAMAGE_ID);
    }

    private static void setModifier(ServerPlayerEntity player, RegistryEntry<EntityAttribute> attribute,
                                    Identifier id, double value, EntityAttributeModifier.Operation operation) {
        EntityAttributeInstance instance = player.getAttributeInstance(attribute);
        if (instance == null) return;
        instance.removeModifier(id);
        if (Math.abs(value) > 1e-5) {
            instance.addTemporaryModifier(new EntityAttributeModifier(id, value, operation));
        }
    }

    private static void removeModifier(ServerPlayerEntity player, RegistryEntry<EntityAttribute> attribute, Identifier id) {
        EntityAttributeInstance instance = player.getAttributeInstance(attribute);
        if (instance != null) {
            instance.removeModifier(id);
        }
    }

    private static void syncPlayerState(ServerPlayerEntity player, BloodRuntime rt) {
        SyncBloodArtsStatePayload payload = rt.toSyncPayload(player.getId(), serverTicks);
        ServerWorld world = player.getServerWorld();
        for (ServerPlayerEntity viewer : world.getPlayers()) {
            if (viewer == player || viewer.squaredDistanceTo(player) <= 128.0 * 128.0) {
                ServerPlayNetworking.send(viewer, payload);
            }
        }
    }

    private static void broadcastStateClear(ServerPlayerEntity player) {
        SyncBloodArtsStatePayload payload = new SyncBloodArtsStatePayload(
                player.getId(), 0, false, 0, false, 0.0, 0.0, 0.0, CRIMSON_DOMAIN_RADIUS, 0, CRIMSON_DOMAIN_DURATION_TICKS
        );
        ServerWorld world = player.getServerWorld();
        for (ServerPlayerEntity viewer : world.getPlayers()) {
            ServerPlayNetworking.send(viewer, payload);
        }
    }

    private static void broadcastBloodVfx(
            ServerWorld world,
            int kind,
            int casterEntityId,
            Vec3d from,
            Vec3d to,
            float yawDeg,
            float scale
    ) {
        BloodArtsVfxPayload payload = new BloodArtsVfxPayload(
                kind, casterEntityId, from.x, from.y, from.z, to.x, to.y, to.z, yawDeg, scale
        );
        for (ServerPlayerEntity viewer : world.getPlayers()) {
            if (viewer.squaredDistanceTo(from) <= 112.0 * 112.0 || viewer.squaredDistanceTo(to) <= 112.0 * 112.0) {
                ServerPlayNetworking.send(viewer, payload);
            }
        }
    }

    /**
     * 按统一寻剑优先级查找带有目标神通的本命剑：主手 → 剑巡 → 御剑 → 背包（高境界优先）。
     */
    private static SwordHolder findSwordForArt(ServerPlayerEntity player, String artId) {
        // 1. 主手
        ItemStack main = player.getMainHandStack();
        SwordNurtureData mainData = SwordCombatHelper.getActiveOwnedData(player, main);
        if (mainData != null && mainData.arts().contains(artId)) {
            return new SwordHolder(main, mainData, null, true);
        }
        // 2. 剑巡
        ItemStack patrolStack = SwordPatrolManager.getActivePatrolSword(player);
        if (patrolStack != null && !patrolStack.isEmpty()) {
            SwordNurtureData patrolData = SwordCombatHelper.getActiveOwnedData(player, patrolStack);
            if (patrolData != null && patrolData.arts().contains(artId)) {
                return new SwordHolder(patrolStack, patrolData, null, false);
            }
        }
        // 3. 御剑坐骑
        if (player.getVehicle() instanceof SwordMountEntity mount) {
            ItemStack mountStack = mount.getSwordStack();
            SwordNurtureData mountData = SwordCombatHelper.getActiveOwnedData(player, mountStack);
            if (mountData != null && mountData.arts().contains(artId)) {
                return new SwordHolder(mountStack, mountData, mount, false);
            }
        }
        // 4. 背包（高境界优先）
        PlayerInventory inv = player.getInventory();
        ItemStack bestStack = null;
        SwordNurtureData bestData = null;
        for (int i = 0; i < inv.size(); i++) {
            if (i == inv.selectedSlot) continue;
            ItemStack s = inv.getStack(i);
            SwordNurtureData d = SwordCombatHelper.getActiveOwnedData(player, s);
            if (d != null && d.arts().contains(artId)) {
                if (bestData == null || d.realm() > bestData.realm()) {
                    bestStack = s;
                    bestData = d;
                }
            }
        }
        if (bestStack != null && bestData != null) {
            return new SwordHolder(bestStack, bestData, null, false);
        }
        return null;
    }

    private record SwordHolder(ItemStack stack, SwordNurtureData data, SwordMountEntity mount, boolean isMainHand) {
        void updateData(ServerPlayerEntity player, SwordNurtureData updated) {
            if (updated == data) {
                return;
            }
            stack.set(ModComponents.SWORD_DATA, updated);
            if (mount != null) {
                mount.setSwordStack(stack);
            }
            if (isMainHand) {
                SwordCombatHelper.updatePlayerAttributes(player, stack);
            }
        }
    }

    private static final class BloodRuntime {
        int auraStacks = 0;
        long auraDecayTick = 0L;
        long nextLifestealTick = 0L;

        long symbiosisEndTick = 0L;
        long symbiosisCooldownUntilTick = 0L;
        int symbiosisRealm = 0;
        long rescueCooldownUntilTick = 0L;

        boolean domainActive = false;
        net.minecraft.registry.RegistryKey<net.minecraft.world.World> domainWorldKey = null;
        Vec3d domainCenter = Vec3d.ZERO;
        long domainStartTick = 0L;
        long domainEndTick = 0L;
        long domainCooldownUntilTick = 0L;
        int domainRealm = 3;
        long nextDomainPulseTick = 0L;
        long nextAvatarSlashTick = 0L;

        boolean isSymbiosisActive(long now) {
            return symbiosisEndTick > now;
        }

        boolean isDomainActive(long now) {
            return domainActive && domainEndTick > now;
        }

        boolean hasAnyVisualState() {
            return auraStacks > 0 || symbiosisEndTick > serverTicks || domainActive;
        }

        SyncBloodArtsStatePayload toSyncPayload(int entityId, long now) {
            boolean sym = isSymbiosisActive(now);
            boolean dom = isDomainActive(now);
            int rem = dom ? (int) Math.max(0L, domainEndTick - now) : 0;
            return new SyncBloodArtsStatePayload(
                    entityId,
                    auraStacks,
                    sym,
                    sym ? symbiosisRealm : 0,
                    dom,
                    dom ? domainCenter.x : 0.0,
                    dom ? domainCenter.y : 0.0,
                    dom ? domainCenter.z : 0.0,
                    CRIMSON_DOMAIN_RADIUS,
                    rem,
                    CRIMSON_DOMAIN_DURATION_TICKS
            );
        }
    }
}

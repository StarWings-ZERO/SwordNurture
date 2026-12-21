package com.starwings.swordnurture.combat;

import com.starwings.swordnurture.component.SwordArt;
import com.starwings.swordnurture.component.SwordNurtureData;
import com.starwings.swordnurture.entity.AutoAttackSwordEntity;
import com.starwings.swordnurture.entity.SwordMountEntity;
import com.starwings.swordnurture.flight.SwordFlightManager;
import com.starwings.swordnurture.network.SkyCleaveActionPayload;
import com.starwings.swordnurture.network.SkyCleaveWavePayload;
import com.starwings.swordnurture.network.SyncSkyCleaveStatePayload;
import com.starwings.swordnurture.registry.ModBlocks;
import com.starwings.swordnurture.registry.ModComponents;
import com.starwings.swordnurture.registry.ModSounds;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.mob.Monster;
import net.minecraft.entity.passive.TameableEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.particle.BlockStateParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 仙品神通「裂穹一剑」（{@code sky_cleave}）管理器：
 * <ul>
 *     <li>自 {@code R} 键神通轮盘选中后立即凌空拔升悬停蓄势（允许超缓慢微调位置）。</li>
 *     <li>蓄力期间右键随时切换「横扫 / 纵劈」，左键挥剑斩出巨型三维月牙剑气。</li>
 *     <li>巨型剑气沿视角推进，横/纵劈开路径地形（附带少量方块掉落并保护剑坛/容器/基岩）与高额剑伤。</li>
 * </ul>
 */
public class SkyCleaveManager {
    public static final int ASCEND_TICKS = 16;
    public static final int FULL_CHARGE_TICKS = 28;
    public static final int MIN_RELEASE_TICKS = 6;
    public static final int MAX_HOLD_TICKS = 200;
    public static final int COOLDOWN_TICKS = 240;
    private static final int FALL_IMMUNITY_TICKS = 260;

    private static final int MIN_START_ENERGY = 20;
    private static final int MIN_RELEASE_COST = 22;
    private static final int FULL_RELEASE_COST = 45;
    private static final int MAX_DROPS_PER_WAVE = 256;
    private static final int FLIGHT_RESUME_DELAY_TICKS = 16;

    public static float getPredictedHalfSpan(float chargeRatio) {
        return MathHelper.lerp(MathHelper.clamp(chargeRatio, 0.35f, 1.0f), 23.4f, 46.8f);
    }

    public static float getPredictedRange(float chargeRatio) {
        return MathHelper.lerp(MathHelper.clamp(chargeRatio, 0.35f, 1.0f), 84.0f, 150.0f);
    }

    private static final Map<UUID, ActiveCharge> ACTIVE_CHARGES = new HashMap<>();
    private static final Map<UUID, PendingFlightResume> PENDING_FLIGHT_RESUMES = new HashMap<>();
    private static final Map<UUID, Long> COOLDOWN_UNTIL_TICK = new HashMap<>();
    private static final Map<UUID, Long> FALL_IMMUNE_UNTIL_TICK = new HashMap<>();
    private static final List<ActiveWave> ACTIVE_WAVES = new ArrayList<>();

    public static void register() {
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            UUID uuid = handler.player.getUuid();
            ACTIVE_CHARGES.remove(uuid);
            PENDING_FLIGHT_RESUMES.remove(uuid);
            FALL_IMMUNE_UNTIL_TICK.remove(uuid);
        });

        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (entity instanceof ServerPlayerEntity player) {
                UUID uuid = player.getUuid();
                if (ACTIVE_CHARGES.remove(uuid) != null) {
                    broadcastChargeState(player, false, false, 1.0f, 1.0f, 1.0f);
                }
                PENDING_FLIGHT_RESUMES.remove(uuid);
                FALL_IMMUNE_UNTIL_TICK.remove(uuid);
            }
        });

        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            ACTIVE_CHARGES.clear();
            PENDING_FLIGHT_RESUMES.clear();
            ACTIVE_WAVES.clear();
            COOLDOWN_UNTIL_TICK.clear();
            FALL_IMMUNE_UNTIL_TICK.clear();
        });

        ServerTickEvents.END_SERVER_TICK.register(SkyCleaveManager::onEndServerTick);
    }

    public static boolean isCharging(ServerPlayerEntity player) {
        return player != null && ACTIVE_CHARGES.containsKey(player.getUuid());
    }

    public static boolean hasFallImmunity(ServerPlayerEntity player) {
        if (player == null) {
            return false;
        }
        if (ACTIVE_CHARGES.containsKey(player.getUuid())) {
            return true;
        }
        Long until = FALL_IMMUNE_UNTIL_TICK.get(player.getUuid());
        return until != null && player.getServerWorld().getTime() < until;
    }

    public static void resetCooldown(ServerPlayerEntity player) {
        if (player != null) {
            COOLDOWN_UNTIL_TICK.remove(player.getUuid());
        }
    }

    public static void beginCharge(ServerPlayerEntity player) {
        if (player == null || player.isSpectator()) {
            return;
        }
        UUID uuid = player.getUuid();
        if (ACTIVE_CHARGES.containsKey(uuid)) {
            return;
        }
        PENDING_FLIGHT_RESUMES.remove(uuid);

        ServerWorld world = player.getServerWorld();
        long now = world.getTime();
        long cdUntil = COOLDOWN_UNTIL_TICK.getOrDefault(uuid, 0L);
        if (cdUntil > now) {
            double sec = (cdUntil - now) / 20.0;
            player.sendMessage(
                    Text.literal(String.format("「裂穹一剑」蓄势调息中（剩余 %.1f 秒）", sec)).formatted(Formatting.GRAY),
                    true
            );
            return;
        }

        boolean wasFlying = player.getVehicle() instanceof SwordMountEntity;
        if (player.hasVehicle() && !wasFlying) {
            player.sendMessage(Text.literal("请先离开当前坐骑，再催动「裂穹一剑」！").formatted(Formatting.YELLOW), true);
            return;
        }

        // 严格遵循轮盘剑源优先级：手中的剑 -> 正在剑巡的剑 -> 脚下御剑 -> 背包里的剑
        UUID selectedSwordId = null;
        SwordNurtureData selectedData = null;
        boolean selectedFromPatrol = false;

        ItemStack preMain = player.getMainHandStack();
        SwordNurtureData preMainData = SwordCombatHelper.getActiveOwnedData(player, preMain);
        if (preMainData != null && preMainData.arts().contains(SwordArt.SKY_CLEAVE.getId())) {
            selectedSwordId = preMainData.swordId();
            selectedData = preMainData;
        }

        if (selectedData == null) {
            AutoAttackSwordEntity patrol = SwordPatrolManager.getActivePatrolEntity(player);
            if (patrol != null) {
                SwordNurtureData pData = SwordCombatHelper.getActiveOwnedData(player, patrol.getHostedSword());
                if (pData != null && pData.arts().contains(SwordArt.SKY_CLEAVE.getId())) {
                    selectedSwordId = pData.swordId();
                    selectedData = pData;
                    selectedFromPatrol = true;
                }
            }
        }

        UUID flightSwordId = null;
        if (wasFlying && player.getVehicle() instanceof SwordMountEntity mount) {
            SwordNurtureData mData = SwordCombatHelper.getActiveOwnedData(player, mount.getHostedSword());
            if (mData != null) {
                flightSwordId = mData.swordId();
                if (selectedData == null && mData.arts().contains(SwordArt.SKY_CLEAVE.getId())) {
                    selectedSwordId = mData.swordId();
                    selectedData = mData;
                }
            }
        }

        if (selectedData == null) {
            int foundSlot = findBestSkyCleaveSlot(player);
            if (foundSlot >= 0) {
                SwordNurtureData invData = SwordCombatHelper.getActiveOwnedData(player, player.getInventory().getStack(foundSlot));
                if (invData != null) {
                    selectedSwordId = invData.swordId();
                    selectedData = invData;
                }
            }
        }

        if (selectedData == null || selectedSwordId == null) {
            player.sendMessage(
                    Text.literal(wasFlying ? "请先下剑，再催动「裂穹一剑」！" : "当前并未持有领悟「裂穹一剑」的本命剑！")
                            .formatted(wasFlying ? Formatting.YELLOW : Formatting.GRAY),
                    true
            );
            return;
        }

        if (selectedData.spiritEnergy() < MIN_START_ENERGY) {
            player.sendMessage(
                    Text.literal("剑内灵力不足（至少需要 " + MIN_START_ENERGY + " 点），无法凌空蓄势！").formatted(Formatting.RED),
                    true
            );
            return;
        }

        if (wasFlying && player.getVehicle() instanceof SwordMountEntity mount) {
            SwordFlightManager.forceDismountAndReturn(player, mount, false);
            player.setVelocity(Vec3d.ZERO);
            player.velocityModified = true;
        }
        if (selectedFromPatrol) {
            SwordPatrolManager.recallPatrolSilently(player);
        }

        int targetSlot = findSkyCleaveSlotById(player, selectedSwordId);
        if (targetSlot < 0) {
            targetSlot = findBestSkyCleaveSlot(player);
        }
        if (targetSlot >= 0) {
            swapSlotToMainHand(player, targetSlot);
        }

        ItemStack mainHand = player.getMainHandStack();
        SwordNurtureData mainData = SwordCombatHelper.getActiveOwnedData(player, mainHand);
        if (mainData == null || !mainData.arts().contains(SwordArt.SKY_CLEAVE.getId())) {
            return;
        }

        float[] rgb = resolveWaveColor(mainData);
        player.clearActiveItem();
        ACTIVE_CHARGES.put(uuid, new ActiveCharge(mainData.swordId(), rgb[0], rgb[1], rgb[2], wasFlying, flightSwordId));
        FALL_IMMUNE_UNTIL_TICK.put(uuid, now + FALL_IMMUNITY_TICKS);
        player.fallDistance = 0.0f;

        broadcastChargeState(player, true, false, wasFlying ? 0 : ASCEND_TICKS, rgb[0], rgb[1], rgb[2]);

        world.playSound(null, player.getX(), player.getY(), player.getZ(),
                ModSounds.SWORD_CALL, SoundCategory.PLAYERS, 0.85f, 1.35f);
        world.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.ENTITY_PHANTOM_FLAP, SoundCategory.PLAYERS, 0.70f, 1.25f);
        world.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.BLOCK_BEACON_ACTIVATE, SoundCategory.PLAYERS, 0.55f, 1.45f);

        player.sendMessage(
                Text.literal("「裂穹蓄势！」右键切换横/纵 · 左键挥剑斩出").formatted(Formatting.AQUA),
                true
        );
    }

    public static void handleClientAction(ServerPlayerEntity player, int action) {
        if (player == null) {
            return;
        }
        ActiveCharge charge = ACTIVE_CHARGES.get(player.getUuid());
        if (charge == null) {
            return;
        }

        if (action == SkyCleaveActionPayload.ACTION_TOGGLE_AXIS) {
            charge.vertical = !charge.vertical;
            broadcastChargeState(player, true, charge.vertical, charge.returnToFlight ? 0 : ASCEND_TICKS, charge.r, charge.g, charge.b);
            player.getServerWorld().playSound(null, player.getX(), player.getEyeY(), player.getZ(),
                    SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.65f, charge.vertical ? 1.48f : 1.12f);
            sendChargeActionbar(player, charge);
        } else if (action == SkyCleaveActionPayload.ACTION_RELEASE) {
            if (charge.ticks >= MIN_RELEASE_TICKS) {
                releaseSlash(player, charge);
            }
        } else if (action == SkyCleaveActionPayload.ACTION_CANCEL) {
            cancelCharge(player, false);
        }
    }

    private static void onEndServerTick(MinecraftServer server) {
        // 1. 推进蓄势玩家状态
        Iterator<Map.Entry<UUID, ActiveCharge>> chargeIt = ACTIVE_CHARGES.entrySet().iterator();
        while (chargeIt.hasNext()) {
            Map.Entry<UUID, ActiveCharge> entry = chargeIt.next();
            ServerPlayerEntity player = server.getPlayerManager().getPlayer(entry.getKey());
            if (player == null || !player.isAlive() || player.isSpectator()) {
                chargeIt.remove();
                continue;
            }
            ActiveCharge charge = entry.getValue();
            ItemStack mainHand = player.getMainHandStack();
            SwordNurtureData data = SwordCombatHelper.getActiveOwnedData(player, mainHand);
            if (data == null || !data.swordId().equals(charge.swordId)) {
                chargeIt.remove();
                broadcastChargeState(player, false, charge.vertical, charge.r, charge.g, charge.b);
                player.sendMessage(Text.literal("佩剑离手，裂穹蓄势中断").formatted(Formatting.GRAY), true);
                continue;
            }

            ServerWorld world = player.getServerWorld();
            long now = world.getTime();
            charge.ticks++;
            player.fallDistance = 0.0f;
            FALL_IMMUNE_UNTIL_TICK.put(player.getUuid(), now + FALL_IMMUNITY_TICKS);

            if (charge.ticks == FULL_CHARGE_TICKS) {
                world.playSound(null, player.getX(), player.getEyeY(), player.getZ(),
                        SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.85f, 1.65f);
                world.spawnParticles(ParticleTypes.END_ROD,
                        player.getX(), player.getBodyY(0.55), player.getZ(),
                        14, 0.45, 0.45, 0.45, 0.08);
            }

            if (charge.ticks % 2 == 0) {
                sendChargeActionbar(player, charge);
            }

            if (charge.ticks >= MAX_HOLD_TICKS) {
                chargeIt.remove();
                executeSlashInternal(player, charge, mainHand, data);
            }
        }

        // 2. 推进已斩出的巨型剑气波
        Iterator<ActiveWave> waveIt = ACTIVE_WAVES.iterator();
        while (waveIt.hasNext()) {
            ActiveWave wave = waveIt.next();
            if (!tickWave(server, wave)) {
                waveIt.remove();
            }
        }

        // 3. 御剑中施展「裂穹一剑」结束后，自动重新踏剑升空
        Iterator<Map.Entry<UUID, PendingFlightResume>> resumeIt = PENDING_FLIGHT_RESUMES.entrySet().iterator();
        while (resumeIt.hasNext()) {
            Map.Entry<UUID, PendingFlightResume> entry = resumeIt.next();
            ServerPlayerEntity player = server.getPlayerManager().getPlayer(entry.getKey());
            if (player == null || !player.isAlive() || player.isSpectator()) {
                resumeIt.remove();
                continue;
            }
            if (ACTIVE_CHARGES.containsKey(entry.getKey())) {
                resumeIt.remove();
                continue;
            }
            PendingFlightResume resume = entry.getValue();
            if (player.getServerWorld().getTime() >= resume.resumeTick) {
                resumeIt.remove();
                SwordFlightManager.resumeFlightWithSwordId(player, resume.flightSwordId);
            }
        }
    }

    private static void releaseSlash(ServerPlayerEntity player, ActiveCharge charge) {
        ACTIVE_CHARGES.remove(player.getUuid());
        ItemStack mainHand = player.getMainHandStack();
        SwordNurtureData data = SwordCombatHelper.getActiveOwnedData(player, mainHand);
        if (data == null || !data.swordId().equals(charge.swordId)) {
            broadcastChargeState(player, false, charge.vertical, charge.r, charge.g, charge.b);
            return;
        }
        executeSlashInternal(player, charge, mainHand, data);
    }

    private static void cancelCharge(ServerPlayerEntity player, boolean silent) {
        ActiveCharge removed = ACTIVE_CHARGES.remove(player.getUuid());
        if (removed != null) {
            FALL_IMMUNE_UNTIL_TICK.put(player.getUuid(), player.getServerWorld().getTime() + FALL_IMMUNITY_TICKS);
            broadcastChargeState(player, false, removed.vertical, removed.r, removed.g, removed.b);
            if (!silent) {
                player.sendMessage(Text.literal("已收起裂穹蓄势").formatted(Formatting.GRAY), true);
                if (removed.returnToFlight) {
                    SwordFlightManager.resumeFlightWithSwordId(player, removed.flightSwordId);
                }
            }
        }
    }

    private static void executeSlashInternal(
            ServerPlayerEntity player,
            ActiveCharge charge,
            ItemStack swordStack,
            SwordNurtureData data
    ) {
        ServerWorld world = player.getServerWorld();
        long now = world.getTime();
        broadcastChargeState(player, false, charge.vertical, charge.r, charge.g, charge.b);
        FALL_IMMUNE_UNTIL_TICK.put(player.getUuid(), now + FALL_IMMUNITY_TICKS);
        COOLDOWN_UNTIL_TICK.put(player.getUuid(), now + COOLDOWN_TICKS);
        if (charge.returnToFlight) {
            PENDING_FLIGHT_RESUMES.put(player.getUuid(),
                    new PendingFlightResume(charge.flightSwordId, now + FLIGHT_RESUME_DELAY_TICKS));
        }

        float chargeRatio = MathHelper.clamp((float) charge.ticks / FULL_CHARGE_TICKS, 0.35f, 1.0f);
        int rawCost = Math.round(MathHelper.lerp(chargeRatio, MIN_RELEASE_COST, FULL_RELEASE_COST));
        if (data.elementActive() && data.arts().contains(SwordArt.ELEMENT_WATER.getId())) {
            rawCost = Math.max(10, Math.round(rawCost * 0.85f));
        }
        swordStack.set(ModComponents.SWORD_DATA, data.withAddedSpiritEnergy(-rawCost));
        SwordCombatHelper.updatePlayerAttributes(player, swordStack);

        Vec3d aimDir = player.getRotationVec(1.0f).normalize();
        float yawRad = player.getYaw() * MathHelper.RADIANS_PER_DEGREE;
        Vec3d flatRight = new Vec3d(-MathHelper.cos(yawRad), 0.0, -MathHelper.sin(yawRad)).normalize();
        Vec3d upAxis = flatRight.crossProduct(aimDir).normalize();
        if (upAxis.lengthSquared() < 1.0e-4) {
            upAxis = new Vec3d(0.0, 1.0, 0.0);
        }
        Vec3d rightAxis = aimDir.crossProduct(upAxis).normalize();

        Vec3d startPos = player.getEyePos().add(aimDir.multiply(1.35));
        float halfSpan = getPredictedHalfSpan(chargeRatio);
        float maxRange = getPredictedRange(chargeRatio);
        float speedPerTick = 4.5f;
        float damage = (18.0f + data.realm() * 5.0f) * (0.45f + 0.55f * chargeRatio);
        SwordArt activeElement = data.elementActive() ? SwordArt.getSwordElement(data) : null;

        // 挥剑后坐微冲（落地保护由 SkyCleaveFallMixin 直接免除摔伤，不加慢落药水以免拖沓手感）
        player.setVelocity(aimDir.multiply(-0.32).add(0.0, 0.14, 0.0));
        player.velocityModified = true;
        player.swingHand(Hand.MAIN_HAND, true);

        ActiveWave wave = new ActiveWave(
                world.getRegistryKey(),
                player.getUuid(),
                swordStack.copy(),
                startPos,
                aimDir,
                rightAxis,
                upAxis,
                charge.vertical,
                halfSpan,
                maxRange,
                speedPerTick,
                damage,
                activeElement
        );
        ACTIVE_WAVES.add(wave);

        SkyCleaveWavePayload wavePayload = new SkyCleaveWavePayload(
                startPos.x, startPos.y, startPos.z,
                aimDir.x, aimDir.y, aimDir.z,
                charge.vertical,
                halfSpan,
                maxRange,
                speedPerTick * 20.0f,
                player.getId(),
                Registries.ITEM.getRawId(swordStack.getItem()),
                charge.r, charge.g, charge.b
        );
        for (ServerPlayerEntity viewer : world.getPlayers()) {
            if (viewer.squaredDistanceTo(player) <= 240.0 * 240.0) {
                ServerPlayNetworking.send(viewer, wavePayload);
            }
        }

        world.playSound(null, player.getX(), player.getEyeY(), player.getZ(),
                SoundEvents.ENTITY_PLAYER_ATTACK_SWEEP, SoundCategory.PLAYERS, 1.45f, 0.56f);
        world.playSound(null, player.getX(), player.getEyeY(), player.getZ(),
                ModSounds.SWORD_CALL, SoundCategory.PLAYERS, 1.15f, 0.78f);
        world.playSound(null, player.getX(), player.getEyeY(), player.getZ(),
                SoundEvents.ITEM_TRIDENT_RIPTIDE_3.value(), SoundCategory.PLAYERS, 1.20f, 0.78f);
        world.playSound(null, player.getX(), player.getEyeY(), player.getZ(),
                SoundEvents.ENTITY_PLAYER_ATTACK_CRIT, SoundCategory.PLAYERS, 1.10f, 0.62f);

        String label = charge.vertical ? "「裂穹一剑 · 纵劈！」" : "「裂穹一剑 · 横扫！」";
        player.sendMessage(Text.literal(label).formatted(Formatting.GOLD), true);
    }

    private static boolean tickWave(MinecraftServer server, ActiveWave wave) {
        ServerWorld world = server.getWorld(wave.worldKey);
        if (world == null) {
            return false;
        }
        ServerPlayerEntity owner = server.getPlayerManager().getPlayer(wave.ownerUuid);

        float nextDist = Math.min(wave.maxRange, wave.currentDist + wave.speedPerTick);
        Vec3d axisA = wave.vertical ? wave.upAxis : wave.rightAxis;
        Vec3d axisB = wave.vertical ? wave.rightAxis : wave.upAxis;

        for (float d = wave.currentDist; d <= nextDist; d += 0.52f) {
            float progress = MathHelper.clamp(d / Math.max(1.0f, wave.maxRange), 0.0f, 1.0f);
            float powerFactor = MathHelper.clamp(1.0f - 0.35f * progress - wave.impactDecay, 0.28f, 1.0f);
            Vec3d sliceCenter = wave.startPos.add(wave.aimDir.multiply(d));

            // 1. 实体伤害判定（沿整个月牙弧面扫描；伤害、击退与切入厚度随攻击与推进逐渐减弱）
            Box sweepBox = new Box(sliceCenter, sliceCenter)
                    .expand(wave.halfSpan * 1.05, wave.halfSpan * 1.05, wave.halfSpan * 1.05);
            List<LivingEntity> candidates = world.getEntitiesByClass(
                    LivingEntity.class,
                    sweepBox,
                    e -> isValidSlashTarget(owner, e) && !wave.hitEntityIds.contains(e.getUuid())
            );
            for (LivingEntity target : candidates) {
                Vec3d rel = target.getPos().add(0.0, target.getHeight() * 0.5, 0.0).subtract(sliceCenter);
                double u = rel.dotProduct(axisA);
                double v = rel.dotProduct(axisB);
                double uNorm = Math.abs(u) / wave.halfSpan;
                if (uNorm > 1.05) {
                    continue;
                }
                double curveLag = uNorm * uNorm * (wave.halfSpan * 0.34);
                double w = rel.dotProduct(wave.aimDir) + curveLag;
                double vLimit = MathHelper.lerp(powerFactor, 3.40, 5.80);
                if (Math.abs(v) <= vLimit && Math.abs(w) <= 3.80) {
                    wave.hitEntityIds.add(target.getUuid());
                    float decayedBase = wave.damage * powerFactor;
                    float finalDamage = owner != null
                            ? FiveElementsManager.modifyOutgoingDamage(owner, target, decayedBase)
                            : decayedBase;
                    target.timeUntilRegen = 0;
                    target.damage(
                            owner != null ? world.getDamageSources().playerAttack(owner) : world.getDamageSources().magic(),
                            finalDamage
                    );
                    target.addVelocity(
                            wave.aimDir.x * (1.35 * powerFactor),
                            0.20 + 0.24 * powerFactor,
                            wave.aimDir.z * (1.35 * powerFactor)
                    );
                    target.velocityModified = true;
                    applyElementBonus(world, target, wave.activeElement);
                    // 每次斩中敌人会损耗一部分剑气余威
                    wave.impactDecay = Math.min(0.62f, wave.impactDecay + 0.03f);
                    powerFactor = MathHelper.clamp(1.0f - 0.35f * progress - wave.impactDecay, 0.28f, 1.0f);
                }
            }

            // 2. 地形劈裂破坏（<=0.50f 密网格采样消除斜向漏块，除特殊方块外全部破坏 + 部分掉落，剑气随攻击减弱）
            BlockPos.Mutable mutPos = new BlockPos.Mutable();
            float centerThick = MathHelper.lerp(powerFactor, 1.80f, 3.60f);
            float tipThick = MathHelper.lerp(powerFactor, 0.85f, 1.45f);
            int uSteps = Math.max(1, MathHelper.ceil((wave.halfSpan * 2.0f) / 0.50f));
            long lastPacked = Long.MIN_VALUE;
            for (int ui = 0; ui <= uSteps; ui++) {
                float u = MathHelper.lerp((float) ui / uSteps, -wave.halfSpan, wave.halfSpan);
                float uNorm = u / wave.halfSpan;
                float curveLag = (uNorm * uNorm) * (wave.halfSpan * 0.34f);
                float thickHalf = MathHelper.lerp(Math.abs(uNorm), centerThick, tipThick);
                int vSteps = Math.max(1, MathHelper.ceil((thickHalf * 2.0f) / 0.50f));
                for (int vi = 0; vi <= vSteps; vi++) {
                    float v = MathHelper.lerp((float) vi / vSteps, -thickHalf, thickHalf);
                    double px = sliceCenter.x + axisA.x * u + axisB.x * v - wave.aimDir.x * curveLag;
                    double py = sliceCenter.y + axisA.y * u + axisB.y * v - wave.aimDir.y * curveLag;
                    double pz = sliceCenter.z + axisA.z * u + axisB.z * v - wave.aimDir.z * curveLag;

                    int bx = MathHelper.floor(px);
                    int by = MathHelper.floor(py);
                    int bz = MathHelper.floor(pz);
                    if (by <= world.getBottomY() || by >= world.getTopY()) {
                        continue;
                    }
                    mutPos.set(bx, by, bz);
                    long packed = mutPos.asLong();
                    if (packed == lastPacked) {
                        continue;
                    }
                    lastPacked = packed;
                    if (!wave.visitedBlocks.add(packed)) {
                        continue;
                    }

                    BlockState state = world.getBlockState(mutPos);
                    if (!canCleaveBlock(world, mutPos, state)) {
                        continue;
                    }

                    boolean isWater = !state.getFluidState().isEmpty() && state.getFluidState().isIn(FluidTags.WATER);
                    // 部分掉落：矿石较高概率掉落，常规方块按 4% 概率部分掉落（水体不掉落；单波最多 256 堆防止卡顿）
                    boolean isOre = !isWater && (state.isIn(BlockTags.COAL_ORES)
                            || state.isIn(BlockTags.IRON_ORES)
                            || state.isIn(BlockTags.GOLD_ORES)
                            || state.isIn(BlockTags.DIAMOND_ORES)
                            || state.isIn(BlockTags.EMERALD_ORES)
                            || state.isIn(BlockTags.LAPIS_ORES)
                            || state.isIn(BlockTags.REDSTONE_ORES)
                            || state.isIn(BlockTags.COPPER_ORES));
                    if (!isWater && wave.dropCount < MAX_DROPS_PER_WAVE
                            && ((isOre && world.random.nextFloat() < 0.45f) || world.random.nextFloat() < 0.04f)) {
                        Block.dropStacks(state, world, mutPos, null, owner, wave.sourceSword);
                        wave.dropCount++;
                    }

                    float hardness = isWater ? 0.4f : Math.max(0.0f, state.getHardness(world, mutPos));
                    // 斩开水体时使用 NOTIFY_ALL 触发真实水流涌回效果；破坏普通地形使用 NOTIFY_LISTENERS 避免邻居卡顿
                    world.setBlockState(mutPos, Blocks.AIR.getDefaultState(), isWater ? Block.NOTIFY_ALL : Block.NOTIFY_LISTENERS);
                    if (isWater) {
                        if (wave.brokenBlocks % 10 == 0) {
                            world.spawnParticles(ParticleTypes.SPLASH,
                                    bx + 0.5, by + 0.7, bz + 0.5, 4, 0.35, 0.35, 0.35, 0.16);
                        }
                        if (wave.brokenBlocks % 28 == 0) {
                            world.spawnParticles(ParticleTypes.CLOUD,
                                    bx + 0.5, by + 0.8, bz + 0.5, 1, 0.25, 0.20, 0.25, 0.04);
                        }
                    } else if (wave.brokenBlocks % 24 == 0) {
                        world.spawnParticles(new BlockStateParticleEffect(ParticleTypes.BLOCK, state),
                                bx + 0.5, by + 0.5, bz + 0.5, 2, 0.25, 0.25, 0.25, 0.08);
                    }
                    wave.brokenBlocks++;
                    wave.impactDecay = Math.min(0.62f, wave.impactDecay + 0.000018f * (1.0f + Math.min(hardness, 12.0f) * 0.12f));
                }
            }
        }

        // 3. 外圈气浪波及区（外扩 16 格）：按共享风场公式掀飞外围生物与掉落物，并无掉落清扫地表草叶/积雪
        float outerSpan = wave.halfSpan + 16.0f;
        float outerThick = 10.0f;
        for (; wave.nextOuterDist <= nextDist; wave.nextOuterDist += 1.65f) {
            float dOut = wave.nextOuterDist;
            float progress = MathHelper.clamp(dOut / Math.max(1.0f, wave.maxRange), 0.0f, 1.0f);
            float powerFactor = MathHelper.clamp(1.0f - 0.35f * progress - wave.impactDecay, 0.28f, 1.0f);
            Vec3d sliceCenter = wave.startPos.add(wave.aimDir.multiply(dOut));

            // 3a. 外圈生物与掉落物掀飞
            Box outerBox = new Box(sliceCenter, sliceCenter)
                    .expand(outerSpan * 1.05, outerSpan * 1.05, outerSpan * 1.05);
            List<Entity> windTargets = world.getEntitiesByClass(
                    Entity.class,
                    outerBox,
                    e -> (e instanceof LivingEntity || e instanceof ItemEntity)
                            && e.isAlive()
                            && !e.isSpectator()
                            && !wave.hitEntityIds.contains(e.getUuid())
                            && !wave.windHitEntityIds.contains(e.getUuid())
            );
            for (Entity target : windTargets) {
                if (target instanceof LivingEntity le && !isValidSlashTarget(owner, le)) {
                    continue;
                }
                Vec3d rel = target.getBoundingBox().getCenter().subtract(sliceCenter);
                double u = rel.dotProduct(axisA);
                double v = rel.dotProduct(axisB);
                double uNorm = Math.abs(u) / outerSpan;
                if (uNorm > 1.08) {
                    continue;
                }
                double curveLag = uNorm * uNorm * (wave.halfSpan * 0.34);
                double w = rel.dotProduct(wave.aimDir) + curveLag;
                if (Math.abs(v) <= outerThick && Math.abs(w) <= 8.5) {
                    wave.windHitEntityIds.add(target.getUuid());
                    Vec3d impulse = computeWindImpulse(
                            u, v, wave.aimDir, axisA, axisB, wave.halfSpan, wave.vertical, powerFactor,
                            target instanceof ItemEntity ? 0.85 : 1.0
                    );
                    target.addVelocity(impulse.x, impulse.y, impulse.z);
                    target.velocityModified = true;
                }
            }

            // 3b. 外圈轻质植物与雪层气浪清扫（无掉落）
            BlockPos.Mutable outPos = new BlockPos.Mutable();
            for (float u = -outerSpan; u <= outerSpan; u += 1.65f) {
                float uNorm = u / wave.halfSpan;
                float curveLag = Math.min(uNorm * uNorm, 1.35f) * (wave.halfSpan * 0.34f);
                for (float v = -7.5f; v <= 7.5f; v += 1.65f) {
                    if (Math.abs(u) <= wave.halfSpan && Math.abs(v) <= 3.6f) {
                        continue;
                    }
                    double px = sliceCenter.x + axisA.x * u + axisB.x * v - wave.aimDir.x * curveLag;
                    double py = sliceCenter.y + axisA.y * u + axisB.y * v - wave.aimDir.y * curveLag;
                    double pz = sliceCenter.z + axisA.z * u + axisB.z * v - wave.aimDir.z * curveLag;

                    int bx = MathHelper.floor(px);
                    int by = MathHelper.floor(py);
                    int bz = MathHelper.floor(pz);
                    if (by <= world.getBottomY() || by >= world.getTopY()) {
                        continue;
                    }
                    outPos.set(bx, by, bz);
                    long packed = outPos.asLong();
                    if (!wave.visitedBlocks.add(packed)) {
                        continue;
                    }
                    BlockState state = world.getBlockState(outPos);
                    if (isOuterWindFragileBlock(world, outPos, state) && world.random.nextFloat() < 0.88f) {
                        world.setBlockState(outPos, Blocks.AIR.getDefaultState(), Block.NOTIFY_LISTENERS);
                    }
                }
            }
        }

        wave.currentDist = nextDist;
        return wave.currentDist < wave.maxRange;
    }

    /**
     * 共享外扩风场与排开向量公式（供服务端外圈实体/掉落物掀飞与客户端残骸飞溅共用）。
     */
    public static Vec3d computeWindImpulse(
            double u,
            double v,
            Vec3d aimDir,
            Vec3d axisA,
            Vec3d axisB,
            float halfSpan,
            boolean vertical,
            float powerFactor,
            double scale
    ) {
        double centerProx = 1.0 - MathHelper.clamp(Math.abs(u) / Math.max(1.0, halfSpan + 16.0), 0.0, 1.0) * 0.45;
        Vec3d sideDir = vertical
                ? axisB.multiply(v >= 0.0 ? 1.0 : -1.0)
                : axisA.multiply(u >= 0.0 ? 1.0 : -1.0);
        double k1 = (0.72 * powerFactor * centerProx) * scale;
        double k2 = (0.85 * powerFactor * (vertical ? 1.15 : 0.80)) * scale;
        double k3 = (0.38 + 0.34 * powerFactor * centerProx) * scale;
        return new Vec3d(
                aimDir.x * k1 + sideDir.x * k2,
                aimDir.y * k1 + sideDir.y * k2 + k3,
                aimDir.z * k1 + sideDir.z * k2
        );
    }

    public static boolean isOuterWindFragileBlock(World world, BlockPos pos, BlockState state) {
        if (state.isAir() || !state.getFluidState().isEmpty() || world.getBlockEntity(pos) != null) {
            return false;
        }
        if (state.isIn(BlockTags.CROPS)) {
            return false;
        }
        return state.isIn(BlockTags.LEAVES)
                || state.isIn(BlockTags.FLOWERS)
                || state.isIn(BlockTags.REPLACEABLE_BY_TREES)
                || state.isOf(Blocks.SNOW)
                || state.isOf(Blocks.MOSS_CARPET)
                || state.isOf(Blocks.PINK_PETALS);
    }

    public static boolean canCleaveBlock(World world, BlockPos pos, BlockState state) {
        if (state.isAir()) {
            return false;
        }
        if (!state.getFluidState().isEmpty() && !state.getFluidState().isIn(FluidTags.WATER)) {
            return false;
        }
        if (state.isOf(ModBlocks.SWORD_ALTAR) || world.getBlockEntity(pos) != null) {
            return false;
        }
        if (state.isIn(BlockTags.WITHER_IMMUNE)
                || state.isIn(BlockTags.PORTALS)
                || state.isOf(Blocks.OBSIDIAN)
                || state.isOf(Blocks.CRYING_OBSIDIAN)
                || state.isOf(Blocks.RESPAWN_ANCHOR)
                || state.isOf(Blocks.REINFORCED_DEEPSLATE)) {
            return false;
        }
        float hardness = state.getHardness(world, pos);
        return hardness >= 0.0f;
    }

    private static void applyElementBonus(ServerWorld world, LivingEntity target, SwordArt element) {
        if (element == null) {
            return;
        }
        switch (element) {
            case ELEMENT_FIRE -> target.setOnFireFor(5);
            case ELEMENT_WATER -> {
                target.setFrozenTicks(Math.max(target.getFrozenTicks(), 160));
                target.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, 50, 2, false, false, true));
            }
            case ELEMENT_WOOD -> target.addStatusEffect(new StatusEffectInstance(StatusEffects.POISON, 60, 0, false, false, true));
            case ELEMENT_EARTH -> target.addStatusEffect(new StatusEffectInstance(StatusEffects.WEAKNESS, 60, 0, false, false, true));
            default -> {
            }
        }
        world.spawnParticles(ParticleTypes.SWEEP_ATTACK, target.getX(), target.getBodyY(0.5), target.getZ(), 1, 0, 0, 0, 0);
    }

    private static boolean isValidSlashTarget(ServerPlayerEntity owner, LivingEntity e) {
        if (!e.isAlive() || e.isSpectator()) {
            return false;
        }
        if (owner != null) {
            if (e == owner || owner.isTeammate(e)) {
                return false;
            }
            if (e instanceof TameableEntity tame && tame.isTamed() && owner.getUuid().equals(tame.getOwnerUuid())) {
                return false;
            }
        }
        return true;
    }

    private static void sendChargeActionbar(ServerPlayerEntity player, ActiveCharge charge) {
        int pct = Math.min(100, Math.round(100.0f * charge.ticks / FULL_CHARGE_TICKS));
        double remainSec = Math.max(0.0, (MAX_HOLD_TICKS - charge.ticks) / 20.0);
        String modeLabel = charge.vertical ? "纵劈裂地" : "横扫八荒";
        String colorTag = pct >= 100 ? String.format(" [蓄满! 剩余 %.1fs]", remainSec) : "";
        player.sendMessage(
                Text.literal("裂穹蓄势 " + pct + "%" + colorTag + " · " + modeLabel + "（右键切向 · 左键斩出）")
                        .formatted(pct >= 100 ? Formatting.GOLD : Formatting.AQUA),
                true
        );
    }

    private static void broadcastChargeState(
            ServerPlayerEntity player,
            boolean active,
            boolean vertical,
            float r,
            float g,
            float b
    ) {
        broadcastChargeState(player, active, vertical, ASCEND_TICKS, r, g, b);
    }

    private static void broadcastChargeState(
            ServerPlayerEntity player,
            boolean active,
            boolean vertical,
            int ascendTicks,
            float r,
            float g,
            float b
    ) {
        SyncSkyCleaveStatePayload payload = new SyncSkyCleaveStatePayload(
                player.getId(),
                active,
                vertical,
                ascendTicks,
                FULL_CHARGE_TICKS,
                MAX_HOLD_TICKS,
                r, g, b
        );
        ServerWorld world = player.getServerWorld();
        for (ServerPlayerEntity viewer : world.getPlayers()) {
            if (viewer.squaredDistanceTo(player) <= 64.0 * 64.0) {
                ServerPlayNetworking.send(viewer, payload);
            }
        }
    }

    private static float[] resolveWaveColor(SwordNurtureData data) {
        if (data != null && data.elementActive()) {
            SwordArt elem = SwordArt.getSwordElement(data);
            if (elem != null) {
                return switch (elem) {
                    case ELEMENT_METAL -> new float[]{1.00f, 0.86f, 0.24f};
                    case ELEMENT_WOOD -> new float[]{0.26f, 0.96f, 0.46f};
                    case ELEMENT_WATER -> new float[]{0.32f, 0.88f, 1.00f};
                    case ELEMENT_FIRE -> new float[]{1.00f, 0.38f, 0.14f};
                    case ELEMENT_EARTH -> new float[]{0.92f, 0.70f, 0.28f};
                    default -> new float[]{0.68f, 0.93f, 1.00f};
                };
            }
        }
        return new float[]{0.68f, 0.93f, 1.00f};
    }

    private static int findSkyCleaveSlotById(ServerPlayerEntity player, UUID swordId) {
        if (swordId == null) {
            return -1;
        }
        PlayerInventory inv = player.getInventory();
        for (int i = 0; i < inv.size(); i++) {
            SwordNurtureData data = SwordCombatHelper.getActiveOwnedData(player, inv.getStack(i));
            if (data != null && swordId.equals(data.swordId()) && data.arts().contains(SwordArt.SKY_CLEAVE.getId())) {
                return i;
            }
        }
        return -1;
    }

    private static int findBestSkyCleaveSlot(ServerPlayerEntity player) {
        PlayerInventory inv = player.getInventory();
        int bestSlot = -1;
        int bestRealm = -1;
        for (int i = 0; i < inv.size(); i++) {
            ItemStack stack = inv.getStack(i);
            SwordNurtureData data = SwordCombatHelper.getActiveOwnedData(player, stack);
            if (data != null && data.arts().contains(SwordArt.SKY_CLEAVE.getId()) && data.realm() > bestRealm) {
                bestSlot = i;
                bestRealm = data.realm();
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

    private record PendingFlightResume(UUID flightSwordId, long resumeTick) {
    }

    private static class ActiveCharge {
        final UUID swordId;
        final float r;
        final float g;
        final float b;
        final boolean returnToFlight;
        final UUID flightSwordId;
        boolean vertical = false;
        int ticks = 0;

        ActiveCharge(UUID swordId, float r, float g, float b, boolean returnToFlight, UUID flightSwordId) {
            this.swordId = swordId;
            this.r = r;
            this.g = g;
            this.b = b;
            this.returnToFlight = returnToFlight;
            this.flightSwordId = flightSwordId;
        }
    }

    private static class ActiveWave {
        final net.minecraft.registry.RegistryKey<net.minecraft.world.World> worldKey;
        final UUID ownerUuid;
        final ItemStack sourceSword;
        final Vec3d startPos;
        final Vec3d aimDir;
        final Vec3d rightAxis;
        final Vec3d upAxis;
        final boolean vertical;
        final float halfSpan;
        final float maxRange;
        final float speedPerTick;
        final float damage;
        final SwordArt activeElement;

        float currentDist = 0.0f;
        float nextOuterDist = 0.0f;
        float impactDecay = 0.0f;
        int brokenBlocks = 0;
        int dropCount = 0;
        final Set<UUID> hitEntityIds = new HashSet<>();
        final Set<UUID> windHitEntityIds = new HashSet<>();
        final Set<Long> visitedBlocks = new HashSet<>();

        ActiveWave(
                net.minecraft.registry.RegistryKey<net.minecraft.world.World> worldKey,
                UUID ownerUuid,
                ItemStack sourceSword,
                Vec3d startPos,
                Vec3d aimDir,
                Vec3d rightAxis,
                Vec3d upAxis,
                boolean vertical,
                float halfSpan,
                float maxRange,
                float speedPerSec,
                float damage,
                SwordArt activeElement
        ) {
            this.worldKey = worldKey;
            this.ownerUuid = ownerUuid;
            this.sourceSword = sourceSword;
            this.startPos = startPos;
            this.aimDir = aimDir;
            this.rightAxis = rightAxis;
            this.upAxis = upAxis;
            this.vertical = vertical;
            this.halfSpan = halfSpan;
            this.maxRange = maxRange;
            this.speedPerTick = speedPerSec;
            this.damage = damage;
            this.activeElement = activeElement;
        }
    }
}

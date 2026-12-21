package com.starwings.swordnurture.combat;

import com.starwings.swordnurture.block.entity.SwordAltarBlockEntity;
import com.starwings.swordnurture.component.SwordArt;
import com.starwings.swordnurture.component.SwordNurtureData;
import com.starwings.swordnurture.entity.DimensionalRiftEntity.RiftTheme;
import com.starwings.swordnurture.entity.GuardSwordEntity;
import com.starwings.swordnurture.network.SwordShockwavePayload;
import com.starwings.swordnurture.recall.SwordRecallManager;
import com.starwings.swordnurture.registry.ModComponents;
import com.starwings.swordnurture.registry.ModEntities;
import com.starwings.swordnurture.registry.ModSounds;
import com.starwings.swordnurture.state.SwordAltarIndexState;
import com.starwings.swordnurture.state.SwordAltarIndexState.AltarEntry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.mob.Monster;
import net.minecraft.entity.passive.TameableEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.tag.DamageTypeTags;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 灵智阶段三隐藏共鸣「破界 + 灵智」跨界濒死护主管理器：
 * <ul>
 *     <li>当剑主在剑坛中存有同时铭刻「剑来·破界」与「灵智」的本命剑（无论同维度远程或异维度剑坛）时，</li>
 *     <li>剑主受到致命伤害触发死亡前夕（{@code LivingEntity#tryUseTotem}），若剑内灵力充足且冷却已就绪：</li>
 *     <li>强行撕开空间裂缝并瞬间飞出本命剑归入掌中，挡下绝命一击、震退周围敌意生物并绘制灵威圆环冲击波。</li>
 * </ul>
 */
public class CrossDimRescueManager {
    /** 10 分钟独立冷却（12000 ticks，以主世界服务器刻为准） */
    public static final long RESCUE_COOLDOWN_TICKS = 10L * 60L * 20L;
    private static final float SHOCKWAVE_RADIUS = 6.2f;

    private static final Map<UUID, Long> COOLDOWN_UNTIL_OVERWORLD_TICK = new HashMap<>();

    public static boolean tryRescueOnDeath(ServerPlayerEntity player, DamageSource source) {
        if (player == null || player.getWorld().isClient || source.isIn(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            return false;
        }

        MinecraftServer server = player.getServer();
        if (server == null) {
            return false;
        }

        long nowOverworldTick = server.getOverworld().getTime();
        Long readyTick = COOLDOWN_UNTIL_OVERWORLD_TICK.get(player.getUuid());
        if (readyTick != null && nowOverworldTick < readyTick) {
            return false;
        }

        SwordAltarIndexState state = SwordAltarIndexState.get(server);
        List<AltarEntry> candidates = state.getEntriesForOwner(player.getUuid()).stream()
                .filter(entry -> entry.hasWorldBreaker && entry.hasSwordWisdom)
                .sorted(Comparator
                        .comparingInt((AltarEntry e) -> e.realm).reversed()
                        .thenComparing(e -> e.dimensionKey.equals(player.getWorld().getRegistryKey())))
                .toList();

        if (candidates.isEmpty()) {
            return false;
        }

        ServerWorld playerWorld = player.getServerWorld();
        RegistryKey<World> playerDim = playerWorld.getRegistryKey();
        boolean sawInsufficientEnergy = false;

        for (AltarEntry entry : candidates) {
            ServerWorld altarWorld = server.getWorld(entry.dimensionKey);
            if (altarWorld == null) {
                state.removeAltarEntryBySwordId(entry.swordId);
                continue;
            }
            if (!(altarWorld.getBlockEntity(entry.altarPos) instanceof SwordAltarBlockEntity altar) || !altar.hasSword()) {
                state.removeAltarEntryBySwordId(entry.swordId);
                continue;
            }
            if (altar.isAwakening() || altar.isPreparingBreakthrough() || altar.hasPendingBreakthrough()) {
                continue;
            }

            altar.applyOfflineCultivationCatchUp(altarWorld);
            SwordNurtureData currentData = altar.getSwordData();
            if (currentData == null || !currentData.swordId().equals(entry.swordId) || !currentData.isOwnedBy(player)) {
                state.removeAltarEntryBySwordId(entry.swordId);
                continue;
            }
            if (!currentData.arts().contains(SwordArt.WORLD_BREAKER.getId())
                    || !currentData.arts().contains(SwordArt.SWORD_WISDOM.getId())) {
                altar.syncIndexWithServer(altarWorld);
                continue;
            }

            boolean sameDim = entry.dimensionKey.equals(playerDim);
            int cost = sameDim
                    ? SwordRecallManager.computeSameDimSpiritCost(Math.sqrt(player.squaredDistanceTo(entry.altarPos.toCenterPos())), currentData)
                    : SwordRecallManager.computeCrossDimSpiritCost(currentData);

            // 灵力不足则无法触发
            if (currentData.spiritEnergy() < cost) {
                sawInsufficientEnergy = true;
                continue;
            }

            executeRescue(player, playerWorld, playerDim, altar, entry, currentData, cost, sameDim, source, nowOverworldTick);
            return true;
        }

        if (sawInsufficientEnergy) {
            player.sendMessage(Text.literal("本命剑感应到剑主危殆，然灵力不足以破界护主……").formatted(Formatting.DARK_RED), true);
        }
        return false;
    }

    private static void executeRescue(
            ServerPlayerEntity player,
            ServerWorld playerWorld,
            RegistryKey<World> playerDim,
            SwordAltarBlockEntity altar,
            AltarEntry entry,
            SwordNurtureData currentData,
            int cost,
            boolean sameDim,
            DamageSource source,
            long nowOverworldTick
    ) {
        COOLDOWN_UNTIL_OVERWORLD_TICK.put(player.getUuid(), nowOverworldTick + RESCUE_COOLDOWN_TICKS);

        // 1. 从剑坛取剑并扣除灵力
        ItemStack recalledSword = altar.takeSword();
        SwordNurtureData updatedData = currentData.withAddedSpiritEnergy(-cost);
        recalledSword.set(ModComponents.SWORD_DATA, updatedData);

        // 2. 保命抬血 + 清理火焰/有害状态 + 短暂护体状态
        player.setHealth(Math.min(player.getMaxHealth(), 4.0f));
        player.extinguish();
        clearHarmfulEffects(player);
        player.addStatusEffect(new StatusEffectInstance(StatusEffects.RESISTANCE, 50, 4, false, false, true));
        player.addStatusEffect(new StatusEffectInstance(StatusEffects.FIRE_RESISTANCE, 100, 0, false, false, true));
        player.addStatusEffect(new StatusEffectInstance(StatusEffects.REGENERATION, 80, 1, false, false, true));

        // 3. 在右手侧洞开空间裂缝 + 飞剑掠影护主闪现
        RiftTheme theme = RiftTheme.resolve(playerDim, entry.dimensionKey);
        SwordRecallManager.spawnRiftAtPlayerRight(player, theme);
        spawnGuardFlash(player, playerWorld, recalledSword, source);

        // 4. 瞬间飞出裂缝直接入手
        SwordRecallManager.giveSwordToPlayer(player, recalledSword, false);

        // 5. 灵威震退周围敌对生物 + 广播 3D 绘制圆形冲击波（无原版粒子）
        applyShockwaveKnockback(player, playerWorld, source);
        SwordShockwavePayload shockwave = new SwordShockwavePayload(
                player.getX(), player.getY(), player.getZ(), SHOCKWAVE_RADIUS
        );
        for (ServerPlayerEntity viewer : playerWorld.getPlayers()) {
            if (viewer.squaredDistanceTo(player) <= 64.0 * 64.0) {
                ServerPlayNetworking.send(viewer, shockwave);
            }
        }

        // 6. 视听反馈与灵智紧急传音
        Vec3d pos = player.getPos();
        playerWorld.playSound(null, pos.x, pos.y + 1.0, pos.z,
                SoundEvents.BLOCK_GLASS_BREAK, SoundCategory.PLAYERS, 0.70f, 0.55f);
        playerWorld.playSound(null, pos.x, pos.y + 1.0, pos.z,
                SoundEvents.BLOCK_BEACON_ACTIVATE, SoundCategory.PLAYERS, 0.95f, 1.35f);
        playerWorld.playSound(null, pos.x, pos.y + 1.0, pos.z,
                SoundEvents.ITEM_SHIELD_BLOCK, SoundCategory.PLAYERS, 0.90f, 1.20f);
        playerWorld.playSound(null, pos.x, pos.y + 1.0, pos.z,
                ModSounds.SWORD_CALL, SoundCategory.PLAYERS, 1.0f, 1.05f);

        String originDesc = sameDim ? "千里外剑坛" : SwordRecallManager.formatDimensionName(entry.dimensionKey);
        player.sendMessage(
                Text.literal(String.format("「破界护主！」%s 从%s撕裂虚空归手，替你挡下致命一击（耗灵 %d，冷却 10 分钟）",
                        recalledSword.getName().getString(), originDesc, cost))
                        .formatted(Formatting.GOLD),
                true
        );

        SwordWisdomManager.onCrossDimRescue(player, recalledSword);
    }

    private static void spawnGuardFlash(
            ServerPlayerEntity player,
            ServerWorld world,
            ItemStack swordStack,
            DamageSource source
    ) {
        Vec3d threatPos = source.getPosition();
        if (threatPos == null && source.getAttacker() != null) {
            threatPos = source.getAttacker().getPos();
        }
        Vec3d playerPos = player.getPos();
        Vec3d dir;
        if (threatPos != null) {
            Vec3d delta = new Vec3d(threatPos.x - playerPos.x, 0.0, threatPos.z - playerPos.z);
            dir = delta.lengthSquared() > 1.0e-4 ? delta.normalize() : getFlatLook(player);
        } else {
            dir = getFlatLook(player);
        }

        float guardYaw = (float) (Math.atan2(-dir.x, dir.z) * MathHelper.DEGREES_PER_RADIAN);
        Vec3d guardOffset = new Vec3d(dir.x * 1.30, player.getStandingEyeHeight() * 0.68, dir.z * 1.30);

        GuardSwordEntity guardSword = new GuardSwordEntity(ModEntities.GUARD_SWORD, world);
        guardSword.setPosition(playerPos.add(guardOffset));
        guardSword.initGuard(player, swordStack, guardYaw, 1.0f, guardOffset);
        world.spawnEntity(guardSword);
    }

    private static Vec3d getFlatLook(ServerPlayerEntity player) {
        float yawRad = player.getYaw() * MathHelper.RADIANS_PER_DEGREE;
        return new Vec3d(-MathHelper.sin(yawRad), 0.0, MathHelper.cos(yawRad));
    }

    private static void clearHarmfulEffects(ServerPlayerEntity player) {
        List<net.minecraft.registry.entry.RegistryEntry<net.minecraft.entity.effect.StatusEffect>> harmful = player.getStatusEffects().stream()
                .map(StatusEffectInstance::getEffectType)
                .filter(entry -> !entry.value().isBeneficial())
                .toList();
        for (var effect : harmful) {
            player.removeStatusEffect(effect);
        }
    }

    private static void applyShockwaveKnockback(ServerPlayerEntity player, ServerWorld world, DamageSource source) {
        Entity directAttacker = source.getAttacker();
        Box box = player.getBoundingBox().expand(SHOCKWAVE_RADIUS);
        List<LivingEntity> nearby = world.getEntitiesByClass(
                LivingEntity.class,
                box,
                entity -> isShockwaveTarget(player, entity, directAttacker)
        );

        Vec3d origin = player.getPos();
        for (LivingEntity target : nearby) {
            double dx = target.getX() - origin.x;
            double dz = target.getZ() - origin.z;
            double distSq = dx * dx + dz * dz;
            if (distSq > SHOCKWAVE_RADIUS * SHOCKWAVE_RADIUS) {
                continue;
            }
            double dist = Math.sqrt(Math.max(0.04, distSq));
            double pushScale = MathHelper.lerp((float) (dist / SHOCKWAVE_RADIUS), 1.35, 0.70);
            target.addVelocity((dx / dist) * pushScale, 0.42, (dz / dist) * pushScale);
            target.velocityModified = true;
        }
    }

    private static boolean isShockwaveTarget(ServerPlayerEntity player, LivingEntity entity, Entity directAttacker) {
        if (entity == player || !entity.isAlive() || entity.isSpectator() || player.isTeammate(entity)) {
            return false;
        }
        if (entity instanceof TameableEntity tame && tame.isTamed()) {
            return false;
        }
        if (entity == directAttacker) {
            return true;
        }
        return entity instanceof Monster || (entity instanceof MobEntity mob && mob.getTarget() == player);
    }

    public static void resetCooldown(ServerPlayerEntity player) {
        if (player != null) {
            COOLDOWN_UNTIL_OVERWORLD_TICK.remove(player.getUuid());
        }
    }

    public static long getRemainingCooldownSeconds(ServerPlayerEntity player) {
        if (player == null || player.getServer() == null) {
            return 0L;
        }
        long now = player.getServer().getOverworld().getTime();
        long ready = COOLDOWN_UNTIL_OVERWORLD_TICK.getOrDefault(player.getUuid(), 0L);
        return Math.max(0L, (ready - now + 19L) / 20L);
    }
}

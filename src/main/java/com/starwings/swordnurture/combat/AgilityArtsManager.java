package com.starwings.swordnurture.combat;

import com.starwings.swordnurture.component.SwordArt;
import com.starwings.swordnurture.component.SwordNurtureData;
import com.starwings.swordnurture.entity.SwordMountEntity;
import com.starwings.swordnurture.network.AgilityVfxPayload;
import com.starwings.swordnurture.network.CloudDanceActionPayload;
import com.starwings.swordnurture.registry.ModComponents;
import com.starwings.swordnurture.registry.ModSounds;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.entity.passive.TameableEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.DamageTypeTags;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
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
 * 身法系神通服务端统一管理器：
 * <ul>
 *     <li><b>追风连斩·灵（{@code swift_follow}）</b>：常驻攻速 +18%，挥剑（暴击必触/普攻概率触发）瞬现两道虚影分剑延迟协同补斩；</li>
 *     <li><b>剑舞流云·仙（{@code cloud_dance}，二阶）</b>：
 *         <ul>
 *             <li>X 轮盘选定后按 C 发动「踏流云突刺」（<b>3 次充能</b>，每 2.5s 自动恢复 1 层），沿准星突刺穿敌并刷新踏剑；</li>
 *             <li>支持 WASD 定向空中三段踏剑与地面流云腾挪；按住跳跃键保持起滑前的水平速度定速流云滑翔；</li>
 *             <li>疾跑 / 高速移动 / 滞空挥剑命中均触发流云增伤、挑空/双滞空托浮与刷新踏剑；</li>
 *             <li>空中按住潜行 + 左键发动「云坠下劈」，高速劈落地面爆发大范围流云震环 AOE；</li>
 *             <li>被动「流云托坠」：直接免疫摔落伤害，高处落地时脚下绽放流云剑阵缓冲特效。</li>
 *         </ul>
 *     </li>
 * </ul>
 */
public final class AgilityArtsManager {
    public static final int MAX_AIR_STEPS = 3;
    public static final int MAX_THRUST_CHARGES = 3;
    private static final int THRUST_RECHARGE_TICKS = 50; // 每 2.5 秒恢复 1 层突刺充能
    private static final int THRUST_MICRO_CD_TICKS = 6;  // 连发防误触间隔 0.3 秒

    private static final int SWIFT_FOLLOW_CD_TICKS = 16;
    private static final int CLOUD_SLAM_CD_TICKS = 44;

    private static final ThreadLocal<Boolean> INTERNAL_AGILITY_DAMAGE = ThreadLocal.withInitial(() -> false);

    private static final Map<UUID, AgilityState> STATES = new HashMap<>();
    private static final List<PendingFollowSlash> PENDING_FOLLOWS = new ArrayList<>();

    private AgilityArtsManager() {
    }

    public static void register() {
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) ->
                STATES.remove(handler.player.getUuid()));

        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            STATES.clear();
            PENDING_FOLLOWS.clear();
        });

        ServerTickEvents.END_SERVER_TICK.register(AgilityArtsManager::onEndServerTick);

        // 被动「流云托坠」：携带领悟「剑舞流云」的本命剑时直接免疫摔落伤害，并在落地瞬间于脚下绽放流云剑阵特效
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
            if (!(entity instanceof ServerPlayerEntity player) || player.getWorld().isClient) {
                return true;
            }
            if (!source.isIn(DamageTypeTags.IS_FALL)) {
                return true;
            }
            ItemStack cloudSword = findCloudDanceSword(player);
            if (cloudSword.isEmpty()) {
                return true;
            }
            ServerWorld world = player.getServerWorld();
            SwordNurtureData d = cloudSword.get(ModComponents.SWORD_DATA);
            float[] rgb = resolveAgilityColor(d, 0.70f, 0.96f, 1.00f);
            broadcastVfx(world, AgilityVfxPayload.KIND_CLOUD_STEP,
                    player.getPos(), player.getPos().add(0.0, 0.1, 0.0),
                    Registries.ITEM.getRawId(cloudSword.getItem()), rgb[0], rgb[1], rgb[2], 1.45f);
            world.playSound(null, player.getX(), player.getY(), player.getZ(),
                    ModSounds.MYRIAD_WHOOSH_LIGHT, SoundCategory.PLAYERS, 0.65f, 1.22f);
            return false;
        });

        ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, baseDamageTaken, damageTaken, blocked) -> {
            if (blocked || damageTaken <= 0.5f || Boolean.TRUE.equals(INTERNAL_AGILITY_DAMAGE.get())) {
                return;
            }
            if (!(source.getAttacker() instanceof ServerPlayerEntity player) || entity.getWorld().isClient) {
                return;
            }
            if (MyriadSwordsManager.isActive(player) || VoidWalkManager.isVoidWalking(player)) {
                return;
            }
            onPlayerMeleeHit(player, entity, damageTaken);
        });
    }

    /**
     * 供 {@link SwordCombatHelper#modifyConditionalDamage} 调用：结算「剑舞流云」疾跑/高速/滞空增伤。
     */
    public static float modifyOutgoingDamage(ServerPlayerEntity player, LivingEntity target, float damage) {
        if (player == null || target == null || Boolean.TRUE.equals(INTERNAL_AGILITY_DAMAGE.get())) {
            return damage;
        }
        ItemStack mainHand = player.getMainHandStack();
        SwordNurtureData data = SwordCombatHelper.getActiveOwnedData(player, mainHand);
        if (data == null || data.spiritEnergy() <= 0 || !data.arts().contains(SwordArt.CLOUD_DANCE.getId())) {
            return damage;
        }

        Vec3d vel = player.getVelocity();
        double horizSpd = Math.hypot(vel.x, vel.z);
        float bonus = 0.0f;
        if (player.isSprinting()) {
            bonus += 0.14f;
        }
        bonus += (float) MathHelper.clamp(horizSpd * 0.42, 0.0, 0.14);
        if (!player.isOnGround() && !player.isTouchingWater()) {
            bonus += 0.14f;
        }
        return damage * (1.0f + Math.min(0.32f, bonus));
    }

    /**
     * X 轮盘选定「剑舞流云」后按 C 发动：踏流云向屏幕准星方向高速突刺攻击（3 次充能），命中敌人刷新踏剑次数！
     */
    public static void triggerCloudThrust(ServerPlayerEntity player) {
        if (player == null || !player.isAlive() || player.isSpectator() || player.hasVehicle()) {
            return;
        }
        if (VoidWalkManager.isVoidWalking(player) || SkyCleaveManager.isCharging(player) || MyriadSwordsManager.isActive(player)) {
            return;
        }
        ItemStack mainHand = player.getMainHandStack();
        SwordNurtureData data = SwordCombatHelper.getActiveOwnedData(player, mainHand);
        if (data == null || !data.arts().contains(SwordArt.CLOUD_DANCE.getId())) {
            player.sendMessage(Text.literal("请手持领悟「剑舞流云」的本命剑后再施展踏云突刺！").formatted(Formatting.GRAY), true);
            return;
        }
        if (data.isSpiritOverdrafted()) {
            player.sendMessage(Text.literal("佩剑正处于灵力透支状态！").formatted(Formatting.RED), true);
            return;
        }

        ServerWorld world = player.getServerWorld();
        long now = world.getTime();
        AgilityState st = getState(player.getUuid());
        if (now < st.thrustMicroCooldownUntil) {
            return;
        }
        if (st.thrustCharges <= 0) {
            double remSec = Math.max(0.1, (THRUST_RECHARGE_TICKS - st.thrustRechargeTicks) / 20.0);
            player.sendMessage(Text.literal(String.format("「踏流云突刺」充能恢复中（%.1f 秒）", remSec)).formatted(Formatting.GRAY), true);
            return;
        }

        int cost = computeCost(8, data);
        if (data.spiritEnergy() < cost) {
            player.sendMessage(Text.literal("剑身灵力不足（需要 " + cost + " 点）").formatted(Formatting.RED), true);
            return;
        }

        st.thrustCharges--;
        st.thrustMicroCooldownUntil = now + THRUST_MICRO_CD_TICKS;
        st.thrustAttackLockUntil = now + 11L;
        st.divingSlam = false;
        data = consumeMainHandSpirit(player, mainHand, data, cost);

        Vec3d startPos = player.getPos();
        Vec3d eyePos = player.getEyePos();
        Vec3d look = player.getRotationVec(1.0f).normalize();

        // 沿屏幕朝向高速踏云突刺（距离翻倍：突进初速 2.55 + 穿刺剑芒 11.5 格）
        double vy = MathHelper.clamp(look.y * 2.15, -1.25, 1.55);
        if (player.isOnGround() && vy < 0.28) {
            vy = 0.34;
        }
        player.setVelocity(look.x * 2.55, vy, look.z * 2.55);
        player.fallDistance = 0.0f;
        player.velocityModified = true;

        // 突刺路径 11.5 格穿刺斩击
        Vec3d thrustEnd = eyePos.add(look.multiply(11.5));
        Box sweepBox = new Box(eyePos, thrustEnd).expand(1.85);
        List<LivingEntity> candidates = world.getEntitiesByClass(LivingEntity.class, sweepBox, e -> isValidVictim(e, player));

        float thrustDmg = (float) (6.5 + data.realm() * 2.2);
        boolean hitAny = false;
        int rawItemId = Registries.ITEM.getRawId(mainHand.getItem());
        float[] rgb = resolveAgilityColor(data, 0.64f, 0.96f, 1.00f);

        FiveElementsManager.setExternalStrikeContext(mainHand);
        try {
            for (LivingEntity target : candidates) {
                Vec3d tc = target.getBoundingBox().getCenter();
                double r = 1.35 + target.getWidth() * 0.45;
                if (distanceSqPointToSegment(tc, eyePos, thrustEnd) <= r * r) {
                    applyInternalDamage(world, player, target, thrustDmg);
                    Vec3d tv = target.getVelocity();
                    target.setVelocity(tv.x * 0.5 + look.x * 0.42, Math.max(tv.y, 0.42), tv.z * 0.5 + look.z * 0.42);
                    target.velocityModified = true;
                    hitAny = true;
                }
            }
        } finally {
            FiveElementsManager.clearExternalStrikeContext();
        }

        if (hitAny) {
            st.airStepsLeft = Math.min(MAX_AIR_STEPS, st.airStepsLeft + 1);
            broadcastVfx(world, AgilityVfxPayload.KIND_CLOUD_COMBO,
                    eyePos, thrustEnd, rawItemId, rgb[0], rgb[1], rgb[2], 1.15f);
            world.playSound(null, thrustEnd.x, thrustEnd.y, thrustEnd.z,
                    ModSounds.MYRIAD_SLASH_HIT, SoundCategory.PLAYERS, 0.72f, 1.25f);
        }

        broadcastVfx(world, AgilityVfxPayload.KIND_CLOUD_STEP,
                startPos, startPos.add(0.0, 0.1, 0.0), rawItemId, rgb[0], rgb[1], rgb[2], 1.20f);
        broadcastVfx(world, AgilityVfxPayload.KIND_CLOUD_THRUST,
                eyePos, thrustEnd, rawItemId, rgb[0], rgb[1], rgb[2], 1.25f);

        world.playSound(null, player.getX(), player.getEyeY(), player.getZ(),
                ModSounds.MYRIAD_WHOOSH_LIGHT, SoundCategory.PLAYERS, 0.85f, 1.35f);
        world.playSound(null, player.getX(), player.getEyeY(), player.getZ(),
                ModSounds.MYRIAD_BLADE_FLICK, SoundCategory.PLAYERS, 0.65f, 1.22f);
        player.sendMessage(
                Text.literal("「踏流云突刺！」（剩余充能 " + st.thrustCharges + "/" + MAX_THRUST_CHARGES + "）")
                        .formatted(Formatting.AQUA),
                true
        );
    }

    /**
     * 处理客户端发来的「剑舞流云」WASD 定向空中踏剑、地面腾挪、定速流云滑翔与空中云坠下劈指令。
     */
    public static void handleCloudDanceAction(ServerPlayerEntity player, int action, float moveForward, float moveStrafe) {
        if (player == null || !player.isAlive() || player.isSpectator() || player.hasVehicle()) {
            return;
        }
        if (VoidWalkManager.isVoidWalking(player) || SkyCleaveManager.isCharging(player)) {
            return;
        }
        ItemStack mainHand = player.getMainHandStack();
        SwordNurtureData data = SwordCombatHelper.getActiveOwnedData(player, mainHand);
        if (data == null || !data.arts().contains(SwordArt.CLOUD_DANCE.getId())) {
            return;
        }
        if (data.isSpiritOverdrafted() || data.spiritEnergy() <= 0) {
            return;
        }

        ServerWorld world = player.getServerWorld();
        long now = world.getTime();
        AgilityState st = getState(player.getUuid());

        Vec3d moveDir = computeWasdHorizontalDir(player.getYaw(), moveForward, moveStrafe);
        boolean hasInput = (moveForward * moveForward + moveStrafe * moveStrafe) > 0.01f;

        if (action == CloudDanceActionPayload.ACTION_AIR_STEP) {
            if (player.isOnGround() || player.isTouchingWater() || player.isClimbing()) {
                return;
            }
            if (st.airStepsLeft <= 0 || now - st.lastAirStepTick < 5L) {
                return;
            }
            int cost = computeCost(5, data);
            if (data.spiritEnergy() < cost) {
                return;
            }

            st.airStepsLeft--;
            st.lastAirStepTick = now;
            st.divingSlam = false;
            consumeMainHandSpirit(player, mainHand, data, cost);

            double horizSpd = hasInput ? 0.88 : 0.36;
            player.setVelocity(moveDir.x * horizSpd, 0.64, moveDir.z * horizSpd);
            player.fallDistance = 0.0f;
            player.velocityModified = true;

            float[] rgb = resolveAgilityColor(data, 0.62f, 0.96f, 1.00f);
            broadcastVfx(world, AgilityVfxPayload.KIND_CLOUD_STEP,
                    player.getPos(), player.getPos().add(0.0, 0.1, 0.0),
                    Registries.ITEM.getRawId(mainHand.getItem()), rgb[0], rgb[1], rgb[2], 1.25f);

            world.playSound(null, player.getX(), player.getY(), player.getZ(),
                    ModSounds.MYRIAD_WHOOSH_LIGHT, SoundCategory.PLAYERS, 0.70f, 1.25f + (MAX_AIR_STEPS - st.airStepsLeft) * 0.10f);
            world.playSound(null, player.getX(), player.getY(), player.getZ(),
                    ModSounds.MYRIAD_BLADE_FLICK, SoundCategory.PLAYERS, 0.45f, 1.35f);
        } else if (action == CloudDanceActionPayload.ACTION_GROUND_STEP) {
            if (!hasInput || now - st.lastGroundStepTick < 10L) {
                return;
            }
            int cost = computeCost(2, data);
            if (data.spiritEnergy() < cost) {
                return;
            }
            st.lastGroundStepTick = now;
            consumeMainHandSpirit(player, mainHand, data, cost);

            player.setVelocity(moveDir.x * 0.68, 0.54, moveDir.z * 0.68);
            player.fallDistance = 0.0f;
            player.velocityModified = true;

            float[] rgb = resolveAgilityColor(data, 0.62f, 0.96f, 1.00f);
            broadcastVfx(world, AgilityVfxPayload.KIND_CLOUD_STEP,
                    player.getPos(), player.getPos().add(0.0, 0.1, 0.0),
                    Registries.ITEM.getRawId(mainHand.getItem()), rgb[0], rgb[1], rgb[2], 1.05f);
            world.playSound(null, player.getX(), player.getY(), player.getZ(),
                    ModSounds.MYRIAD_WHOOSH_LIGHT, SoundCategory.PLAYERS, 0.48f, 1.38f);
        } else if (action == CloudDanceActionPayload.ACTION_GLIDE_TICK) {
            // 定速流云滑翔：保持进入滑翔前由客户端传来的水平速度 (moveForward=vx, moveStrafe=vz)，平滑下落不失速
            if (!player.isOnGround() && !st.divingSlam && !player.hasVehicle()) {
                double gVx = MathHelper.clamp(moveForward, -1.6, 1.6);
                double gVz = MathHelper.clamp(moveStrafe, -1.6, 1.6);
                player.setVelocity(gVx, Math.max(player.getVelocity().y, -0.14), gVz);
                player.fallDistance = 0.0f;
                player.velocityModified = true;
            }
        } else if (action == CloudDanceActionPayload.ACTION_CLOUD_SLAM) {
            // 空中按住潜行 + 左键发动「云坠下劈」：高速劈落至地面并爆发大范围流云剑气震环！
            if (player.isOnGround() || player.isTouchingWater() || st.divingSlam) {
                return;
            }
            if (now < st.cloudSlamCooldownUntil) {
                return;
            }
            int slamCost = computeCost(10, data);
            if (data.spiritEnergy() < slamCost) {
                player.sendMessage(Text.literal("剑身灵力不足（需要 " + slamCost + " 点）").formatted(Formatting.RED), true);
                return;
            }

            st.cloudSlamCooldownUntil = now + CLOUD_SLAM_CD_TICKS;
            st.divingSlam = true;
            st.diveTicks = 0;
            st.diveStartPos = player.getPos();
            st.diveSwordSnapshot = mainHand.copy();
            st.diveRealm = data.realm();
            float[] rgb = resolveAgilityColor(data, 0.72f, 0.96f, 1.00f);
            st.diveR = rgb[0];
            st.diveG = rgb[1];
            st.diveB = rgb[2];
            consumeMainHandSpirit(player, mainHand, data, slamCost);

            // 沿准星瞄准方向斜劈俯冲（若准星平视或仰视则自动微压俯角，确保必能斜斩落向地面目标点）
            Vec3d look = player.getRotationVec(1.0f).normalize();
            Vec3d diveDir = new Vec3d(look.x, Math.min(look.y, -0.42), look.z).normalize();
            st.diveVel = diveDir.multiply(2.15);
            player.setVelocity(st.diveVel);
            player.fallDistance = 0.0f;
            player.velocityModified = true;

            world.playSound(null, player.getX(), player.getEyeY(), player.getZ(),
                    ModSounds.MYRIAD_WHOOSH_LIGHT, SoundCategory.PLAYERS, 0.85f, 0.82f);
            world.playSound(null, player.getX(), player.getEyeY(), player.getZ(),
                    ModSounds.MYRIAD_BLADE_FLICK, SoundCategory.PLAYERS, 0.70f, 0.90f);
        }
    }

    private static void onPlayerMeleeHit(ServerPlayerEntity player, LivingEntity target, float damageTaken) {
        ItemStack mainHand = player.getMainHandStack();
        SwordNurtureData data = SwordCombatHelper.getActiveOwnedData(player, mainHand);
        if (data == null || data.isSpiritOverdrafted() || data.spiritEnergy() <= 0) {
            return;
        }
        ServerWorld world = player.getServerWorld();
        long now = world.getTime();
        // 踏流云突刺与云坠下劈期间禁止原版近战误触发
        AgilityState st = getState(player.getUuid());
        if (st.divingSlam || world.getTime() < st.thrustAttackLockUntil) {
            return;
        }
        int rawItemId = Registries.ITEM.getRawId(mainHand.getItem());
        Vec3d targetCenter = target.getBoundingBox().getCenter();
        Vec3d playerEye = player.getEyePos();

        // 1. 剑舞流云连斩：疾跑 / 高速移动 / 滞空 均可触发流云挑空、双滞空托浮与刷新踏剑次数
        if (data.arts().contains(SwordArt.CLOUD_DANCE.getId()) && !player.hasVehicle() && !st.divingSlam) {
            double hSpeed = Math.hypot(player.getVelocity().x, player.getVelocity().z);
            boolean agileCondition = !player.isOnGround() || player.isSprinting() || hSpeed >= 0.16;
            if (agileCondition) {
                if (!player.isOnGround()) {
                    Vec3d pv = player.getVelocity();
                    player.setVelocity(pv.x * 0.88, Math.max(pv.y, 0.28), pv.z * 0.88);
                    player.fallDistance = 0.0f;
                    player.velocityModified = true;
                }
                Vec3d tv = target.getVelocity();
                target.setVelocity(tv.x * 0.55, Math.max(tv.y, 0.40), tv.z * 0.55);
                target.velocityModified = true;

                if (st.airStepsLeft < MAX_AIR_STEPS) {
                    st.airStepsLeft = Math.min(MAX_AIR_STEPS, st.airStepsLeft + 1);
                }

                float[] rgb = resolveAgilityColor(data, 0.76f, 0.98f, 1.00f);
                broadcastVfx(world, AgilityVfxPayload.KIND_CLOUD_COMBO,
                        player.getPos().add(0.0, 0.9, 0.0), targetCenter, rawItemId, rgb[0], rgb[1], rgb[2], 1.05f);
            }
        }

        // 2. 追风连斩·灵：暴击必触发 / 普攻 38% 触发两道虚影分剑延迟协同补斩
        if (data.arts().contains(SwordArt.SWIFT_FOLLOW.getId()) && now >= st.swiftFollowCooldownUntil) {
            boolean isCrit = player.fallDistance > 0.0f && !player.isOnGround()
                    && !player.isClimbing() && !player.isTouchingWater() && !player.hasVehicle();
            int cost = computeCost(6, data);
            if (data.spiritEnergy() >= cost && (isCrit || world.getRandom().nextFloat() < 0.38f)) {
                st.swiftFollowCooldownUntil = now + SWIFT_FOLLOW_CD_TICKS;
                data = consumeMainHandSpirit(player, mainHand, data, cost);

                float followDmg = (float) (3.2 + data.realm() * 1.15);
                float[] rgb = resolveAgilityColor(data, 0.64f, 0.94f, 1.00f);
                PENDING_FOLLOWS.add(new PendingFollowSlash(
                        player.getUuid(), target.getUuid(), mainHand.copy(), rawItemId,
                        followDmg, now + 3L, rgb[0], rgb[1], rgb[2], 1.0f
                ));
                PENDING_FOLLOWS.add(new PendingFollowSlash(
                        player.getUuid(), target.getUuid(), mainHand.copy(), rawItemId,
                        followDmg, now + 6L, rgb[0], rgb[1], rgb[2], -1.0f
                ));

                broadcastVfx(world, AgilityVfxPayload.KIND_SWIFT_FOLLOW,
                        playerEye, targetCenter, rawItemId, rgb[0], rgb[1], rgb[2], 1.05f);
                world.playSound(null, targetCenter.x, targetCenter.y, targetCenter.z,
                        ModSounds.MYRIAD_BLADE_FLICK, SoundCategory.PLAYERS, 0.72f, 1.28f);
            }
        }
    }

    private static void onEndServerTick(MinecraftServer server) {
        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            if (!player.isAlive() || player.isSpectator()) {
                continue;
            }
            AgilityState st = getState(player.getUuid());

            // 1. 踏流云突刺 3 层充能自动回复
            if (st.thrustCharges < MAX_THRUST_CHARGES) {
                st.thrustRechargeTicks++;
                if (st.thrustRechargeTicks >= THRUST_RECHARGE_TICKS) {
                    st.thrustRechargeTicks = 0;
                    st.thrustCharges++;
                }
            } else {
                st.thrustRechargeTicks = 0;
            }

            // 2. 推进「云坠下劈」沿准星方向斜劈俯冲，直至触地或撞击障碍爆发大范围流云剑气震环！
            if (st.divingSlam) {
                if (player.hasVehicle()) {
                    st.divingSlam = false;
                    st.diveTicks = 0;
                    continue;
                }
                st.diveTicks++;
                player.fallDistance = 0.0f;
                if (player.isOnGround() || player.isTouchingWater() || player.horizontalCollision || st.diveTicks >= 32) {
                    st.divingSlam = false;
                    detonateCloudDiveSlam(player, st);
                } else {
                    player.setVelocity(st.diveVel);
                    player.velocityModified = true;
                }
            }

            // 3. 落地或触水重置空中踏剑次数
            boolean onGroundOrWater = player.isOnGround() || player.isTouchingWater()
                    || player.getVehicle() instanceof SwordMountEntity;
            if (onGroundOrWater) {
                st.airStepsLeft = MAX_AIR_STEPS;
            }
        }

        // 4. 结算「追风连斩」延迟虚影分剑补斩
        if (PENDING_FOLLOWS.isEmpty()) {
            return;
        }
        Iterator<PendingFollowSlash> it = PENDING_FOLLOWS.iterator();
        while (it.hasNext()) {
            PendingFollowSlash p = it.next();
            ServerPlayerEntity player = server.getPlayerManager().getPlayer(p.playerUuid);
            if (player == null || !player.isAlive()) {
                it.remove();
                continue;
            }
            ServerWorld world = player.getServerWorld();
            if (world.getTime() < p.triggerTick) {
                continue;
            }
            it.remove();

            Entity targetEntity = world.getEntity(p.targetUuid);
            if (!(targetEntity instanceof LivingEntity target) || !target.isAlive()) {
                continue;
            }

            FiveElementsManager.setExternalStrikeContext(p.swordSnapshot);
            try {
                applyInternalDamage(world, player, target, p.damage);
            } finally {
                FiveElementsManager.clearExternalStrikeContext();
            }

            Vec3d tc = target.getBoundingBox().getCenter();
            world.playSound(null, tc.x, tc.y, tc.z,
                    ModSounds.MYRIAD_SLASH_HIT, SoundCategory.PLAYERS, 0.52f, p.sideSign > 0 ? 1.24f : 1.42f);
        }
    }

    private static void detonateCloudDiveSlam(ServerPlayerEntity player, AgilityState st) {
        ServerWorld world = player.getServerWorld();
        Vec3d center = player.getPos();
        double dropHeight = Math.max(0.0, st.diveStartPos.y - center.y);
        float heightBonus = (float) MathHelper.clamp(dropHeight * 0.45, 0.0, 6.0);
        float slamDmg = (float) (9.5 + st.diveRealm * 3.0 + heightBonus);

        double radius = 5.2;
        Box slamBox = new Box(center.x - radius, center.y - 1.5, center.z - radius,
                center.x + radius, center.y + 3.2, center.z + radius);
        List<LivingEntity> victims = world.getEntitiesByClass(LivingEntity.class, slamBox,
                e -> isValidVictim(e, player) && e.squaredDistanceTo(center) <= radius * radius);

        FiveElementsManager.setExternalStrikeContext(st.diveSwordSnapshot);
        try {
            for (LivingEntity v : victims) {
                applyInternalDamage(world, player, v, slamDmg);
                Vec3d push = v.getPos().subtract(center);
                Vec3d h = new Vec3d(push.x, 0.0, push.z);
                if (h.lengthSquared() > 1.0e-4) {
                    h = h.normalize();
                } else {
                    h = new Vec3d(1.0, 0.0, 0.0);
                }
                v.addVelocity(h.x * 0.85, 0.42, h.z * 0.85);
                v.velocityModified = true;
            }
        } finally {
            FiveElementsManager.clearExternalStrikeContext();
        }

        int rawId = Registries.ITEM.getRawId(st.diveSwordSnapshot.getItem());
        broadcastVfx(world, AgilityVfxPayload.KIND_CLOUD_SLAM,
                st.diveStartPos, center,
                rawId, st.diveR, st.diveG, st.diveB, 1.55f);
        world.playSound(null, center.x, center.y, center.z,
                ModSounds.MYRIAD_IMPACT_STAB, SoundCategory.PLAYERS, 1.15f, 0.84f);
        world.playSound(null, center.x, center.y, center.z,
                ModSounds.MYRIAD_GIANT_SWEEP, SoundCategory.PLAYERS, 0.90f, 1.18f);
        player.sendMessage(Text.literal("「剑舞流云 · 云坠下劈！」").formatted(Formatting.AQUA), true);
    }

    /**
     * 按玩家朝向 yaw 与 WASD 输入计算精确世界水平移动方向（MC 中 strafe > 0 为 A 左移，< 0 为 D 右移）。
     */
    public static Vec3d computeWasdHorizontalDir(float yawDeg, float forward, float strafe) {
        float rad = yawDeg * MathHelper.RADIANS_PER_DEGREE;
        Vec3d fwd = new Vec3d(-MathHelper.sin(rad), 0.0, MathHelper.cos(rad));
        Vec3d left = new Vec3d(MathHelper.cos(rad), 0.0, MathHelper.sin(rad));
        Vec3d combined = fwd.multiply(forward).add(left.multiply(strafe));
        if (combined.lengthSquared() < 1.0e-4) {
            return fwd;
        }
        return combined.normalize();
    }

    private static ItemStack findCloudDanceSword(ServerPlayerEntity player) {
        ItemStack main = player.getMainHandStack();
        SwordNurtureData md = SwordCombatHelper.getActiveOwnedData(player, main);
        if (md != null && md.arts().contains(SwordArt.CLOUD_DANCE.getId()) && !md.isSpiritOverdrafted() && md.spiritEnergy() > 0) {
            return main;
        }
        PlayerInventory inv = player.getInventory();
        for (int i = 0; i < inv.size(); i++) {
            ItemStack s = inv.getStack(i);
            SwordNurtureData d = SwordCombatHelper.getActiveOwnedData(player, s);
            if (d != null && d.arts().contains(SwordArt.CLOUD_DANCE.getId()) && !d.isSpiritOverdrafted() && d.spiritEnergy() > 0) {
                return s;
            }
        }
        return ItemStack.EMPTY;
    }

    private static double distanceSqPointToSegment(Vec3d p, Vec3d a, Vec3d b) {
        Vec3d ab = b.subtract(a);
        double lenSq = ab.lengthSquared();
        if (lenSq < 1.0e-6) {
            return p.squaredDistanceTo(a);
        }
        double t = MathHelper.clamp(p.subtract(a).dotProduct(ab) / lenSq, 0.0, 1.0);
        return p.squaredDistanceTo(a.add(ab.multiply(t)));
    }

    private static void applyInternalDamage(ServerWorld world, ServerPlayerEntity player, LivingEntity target, float amount) {
        INTERNAL_AGILITY_DAMAGE.set(true);
        try {
            target.hurtTime = 0;
            target.timeUntilRegen = 0;
            target.damage(world.getDamageSources().playerAttack(player), amount);
        } finally {
            INTERNAL_AGILITY_DAMAGE.set(false);
        }
    }

    private static SwordNurtureData consumeMainHandSpirit(ServerPlayerEntity player, ItemStack stack, SwordNurtureData data, int cost) {
        SwordNurtureData updated = data.withAddedSpiritEnergy(-cost);
        stack.set(ModComponents.SWORD_DATA, updated);
        SwordCombatHelper.updatePlayerAttributes(player, stack);
        return updated;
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

    private static float[] resolveAgilityColor(SwordNurtureData data, float dr, float dg, float db) {
        if (data != null && data.elementActive()) {
            SwordArt elem = SwordArt.getSwordElement(data);
            if (elem != null) {
                return switch (elem) {
                    case ELEMENT_METAL -> new float[]{1.00f, 0.88f, 0.30f};
                    case ELEMENT_WOOD -> new float[]{0.32f, 0.96f, 0.54f};
                    case ELEMENT_WATER -> new float[]{0.42f, 0.90f, 1.00f};
                    case ELEMENT_FIRE -> new float[]{1.00f, 0.45f, 0.20f};
                    case ELEMENT_EARTH -> new float[]{0.94f, 0.76f, 0.36f};
                    default -> new float[]{dr, dg, db};
                };
            }
        }
        return new float[]{dr, dg, db};
    }

    private static boolean isValidVictim(LivingEntity e, ServerPlayerEntity owner) {
        if (!e.isAlive() || e == owner || e.isSpectator() || e.isTeammate(owner) || e instanceof ArmorStandEntity) {
            return false;
        }
        if (e instanceof TameableEntity tame && tame.isTamed() && owner.getUuid().equals(tame.getOwnerUuid())) {
            return false;
        }
        return true;
    }

    private static void broadcastVfx(
            ServerWorld world, int kind, Vec3d from, Vec3d to,
            int swordRawId, float r, float g, float b, float scale
    ) {
        AgilityVfxPayload payload = new AgilityVfxPayload(
                kind, from.x, from.y, from.z, to.x, to.y, to.z, swordRawId, r, g, b, scale
        );
        for (ServerPlayerEntity viewer : world.getPlayers()) {
            if (viewer.squaredDistanceTo(to) <= 96.0 * 96.0) {
                ServerPlayNetworking.send(viewer, payload);
            }
        }
    }

    private static AgilityState getState(UUID uuid) {
        return STATES.computeIfAbsent(uuid, k -> new AgilityState());
    }

    private static final class AgilityState {
        int airStepsLeft = MAX_AIR_STEPS;
        int thrustCharges = MAX_THRUST_CHARGES;
        int thrustRechargeTicks = 0;
        long thrustMicroCooldownUntil = 0L;
        long thrustAttackLockUntil = 0L;

        boolean divingSlam = false;
        int diveTicks = 0;
        Vec3d diveStartPos = Vec3d.ZERO;
        Vec3d diveVel = new Vec3d(0.0, -1.65, 0.0);
        ItemStack diveSwordSnapshot = ItemStack.EMPTY;
        int diveRealm = 1;
        float diveR = 0.72f, diveG = 0.96f, diveB = 1.00f;

        long lastAirStepTick = 0L;
        long lastGroundStepTick = 0L;
        long swiftFollowCooldownUntil = 0L;
        long cloudSlamCooldownUntil = 0L;
    }

    private record PendingFollowSlash(
            UUID playerUuid,
            UUID targetUuid,
            ItemStack swordSnapshot,
            int swordRawId,
            float damage,
            long triggerTick,
            float r, float g, float b,
            float sideSign
    ) {
    }
}

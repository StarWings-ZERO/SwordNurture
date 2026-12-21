package com.starwings.swordnurture.combat;

import com.starwings.swordnurture.component.SwordArt;
import com.starwings.swordnurture.component.SwordNurtureData;
import com.starwings.swordnurture.entity.AutoAttackSwordEntity;
import com.starwings.swordnurture.entity.SwordMountEntity;
import com.starwings.swordnurture.entity.VoidRiftEntity;
import com.starwings.swordnurture.flight.SwordFlightManager;
import com.starwings.swordnurture.network.SyncVoidWalkStatePayload;
import com.starwings.swordnurture.registry.ModComponents;
import com.starwings.swordnurture.registry.ModEntities;
import com.starwings.swordnurture.registry.ModSounds;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ai.brain.MemoryModuleType;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.RegistryKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;
import net.minecraft.util.TypedActionResult;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 仙品空间神通「斩破虚空」（{@code void_slash}）管理器：
 * <ul>
 *     <li>挥剑在身前斩开空间裂隙，步入裂隙后进入「虚空行走」状态（类观察者无碰撞自由移动）。</li>
 *     <li>虚空行走期间佩剑持续大量消耗灵力护持剑主；移至有空间之处再次释放「斩破虚空」即可斩开出口离开。</li>
 *     <li>若灵力耗尽仍未离开：普通剑将令剑主迷失虚空直接死亡；拥有「剑来·破界」的剑则会强行撕开虚空送回入口并进入 60 秒透支状态。</li>
 * </ul>
 */
public final class VoidWalkManager {
    public static final int OPEN_RIFT_BASE_COST = 15;
    public static final int MIN_START_ENERGY = 25;
    public static final int COOLDOWN_TICKS = 160;             // 8 秒冷却
    public static final int EXIT_FALL_IMMUNE_TICKS = 40;      // 离开后 2 秒防摔
    public static final long OVERDRAFT_DURATION_MS = 60_000L; // 60 秒限时灵力透支

    private static final Map<UUID, VoidWalkSession> ACTIVE_SESSIONS = new HashMap<>();
    private static final Map<UUID, UUID> OPEN_ENTRY_RIFTS = new HashMap<>();
    private static final Map<UUID, Long> COOLDOWN_UNTIL = new HashMap<>();
    private static final Map<UUID, Long> FALL_IMMUNE_UNTIL = new HashMap<>();
    private static final Set<UUID> VOID_DEATH_BYPASS = new HashSet<>();

    private VoidWalkManager() {
    }

    public static void register() {
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            ServerPlayerEntity player = handler.player;
            UUID uuid = player.getUuid();
            VoidWalkSession session = ACTIVE_SESSIONS.remove(uuid);
            if (session != null) {
                restorePlayerPhysics(player, session);
                SwordPatrolManager.returnSuspendedPatrol(player, session.takeSuspendedPatrolSword());
                ServerWorld entryWorld = server.getWorld(session.entryWorldKey);
                if (entryWorld != null && player.getServerWorld() == entryWorld) {
                    Vec3d safe = findSafeReturnPos(entryWorld, player, session.entryPos);
                    player.refreshPositionAndAngles(safe.x, safe.y, safe.z, session.entryYaw, session.entryPitch);
                }
            }
            OPEN_ENTRY_RIFTS.remove(uuid);
            FALL_IMMUNE_UNTIL.remove(uuid);
            VOID_DEATH_BYPASS.remove(uuid);
        });

        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (entity instanceof ServerPlayerEntity player) {
                UUID uuid = player.getUuid();
                VoidWalkSession session = ACTIVE_SESSIONS.remove(uuid);
                if (session != null) {
                    restorePlayerPhysics(player, session);
                    SwordPatrolManager.returnSuspendedPatrol(player, session.takeSuspendedPatrolSword());
                    broadcastVoidState(player, false, 0, 0, 0, false, false);
                }
                OPEN_ENTRY_RIFTS.remove(uuid);
                FALL_IMMUNE_UNTIL.remove(uuid);
                VOID_DEATH_BYPASS.remove(uuid);
            }
        });

        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            for (Map.Entry<UUID, VoidWalkSession> entry : ACTIVE_SESSIONS.entrySet()) {
                ServerPlayerEntity player = server.getPlayerManager().getPlayer(entry.getKey());
                if (player != null) {
                    restorePlayerPhysics(player, entry.getValue());
                    SwordPatrolManager.returnSuspendedPatrol(player, entry.getValue().takeSuspendedPatrolSword());
                }
            }
            ACTIVE_SESSIONS.clear();
            OPEN_ENTRY_RIFTS.clear();
            COOLDOWN_UNTIL.clear();
            FALL_IMMUNE_UNTIL.clear();
            VOID_DEATH_BYPASS.clear();
        });

        ServerTickEvents.END_SERVER_TICK.register(VoidWalkManager::onEndServerTick);

        // 虚空行走期间彻底阻断与现实世界的方块、物品及实体交互
        UseBlockCallback.EVENT.register((player, world, hand, hitResult) ->
                !world.isClient && isVoidWalking(player) ? ActionResult.FAIL : ActionResult.PASS);
        UseItemCallback.EVENT.register((player, world, hand) ->
                !world.isClient && isVoidWalking(player)
                        ? TypedActionResult.fail(player.getStackInHand(hand))
                        : TypedActionResult.pass(player.getStackInHand(hand)));
        UseEntityCallback.EVENT.register((player, world, hand, entity, hitResult) ->
                !world.isClient && isVoidWalking(player) ? ActionResult.FAIL : ActionResult.PASS);
        AttackBlockCallback.EVENT.register((player, world, hand, pos, direction) ->
                !world.isClient && isVoidWalking(player) ? ActionResult.FAIL : ActionResult.PASS);
        AttackEntityCallback.EVENT.register((player, world, hand, entity, hitResult) ->
                !world.isClient && isVoidWalking(player) ? ActionResult.FAIL : ActionResult.PASS);
    }

    public static boolean isVoidWalking(Entity entity) {
        return entity != null && ACTIVE_SESSIONS.containsKey(entity.getUuid());
    }

    public static boolean isVoidDeathBypass(ServerPlayerEntity player) {
        return player != null && VOID_DEATH_BYPASS.contains(player.getUuid());
    }

    public static boolean hasFallImmunity(ServerPlayerEntity player) {
        if (player == null) {
            return false;
        }
        if (ACTIVE_SESSIONS.containsKey(player.getUuid())) {
            return true;
        }
        Long until = FALL_IMMUNE_UNTIL.get(player.getUuid());
        return until != null && player.getServerWorld().getTime() < until;
    }

    public static boolean isBoundVoidSword(ServerPlayerEntity player, ItemStack stack) {
        if (player == null || stack.isEmpty()) {
            return false;
        }
        VoidWalkSession session = ACTIVE_SESSIONS.get(player.getUuid());
        if (session == null) {
            return false;
        }
        SwordNurtureData data = stack.get(ModComponents.SWORD_DATA);
        return data != null && session.swordId.equals(data.swordId());
    }

    public static void triggerVoidSlash(ServerPlayerEntity player) {
        if (player == null || !player.isAlive() || player.isSpectator()) {
            return;
        }
        if (ACTIVE_SESSIONS.containsKey(player.getUuid())) {
            tryExitVoidWalk(player);
            return;
        }
        if (SkyCleaveManager.isCharging(player)) {
            player.sendMessage(Text.literal("裂穹蓄势期间不可兼施「斩破虚空」！").formatted(Formatting.GRAY), true);
            return;
        }
        if (SpaceArtsManager.isDashing(player)) {
            return;
        }

        boolean ridingSword = player.getVehicle() instanceof SwordMountEntity;
        if (player.hasVehicle() && !ridingSword) {
            player.sendMessage(Text.literal("请先离开当前坐骑，再施展「斩破虚空」！").formatted(Formatting.YELLOW), true);
            return;
        }

        ServerWorld world = player.getServerWorld();
        UUID uuid = player.getUuid();
        long now = world.getTime();
        long cdUntil = COOLDOWN_UNTIL.getOrDefault(uuid, 0L);
        if (cdUntil > now) {
            double sec = (cdUntil - now) / 20.0;
            player.sendMessage(Text.literal(String.format("「斩破虚空」调息中（剩余 %.1f 秒）", sec)).formatted(Formatting.GRAY), true);
            return;
        }

        ResolvedSword sword = resolveBestVoidSword(player);
        if (sword == null) {
            player.sendMessage(Text.literal("当前并未持有领悟「斩破虚空」的本命剑！").formatted(Formatting.GRAY), true);
            return;
        }
        if (sword.data().isSpiritOverdrafted()) {
            player.sendMessage(
                    Text.literal(String.format("佩剑正处于灵力透支状态（剩余 %.1f 秒），无法催动「斩破虚空」！",
                            sword.data().getOverdraftRemainingSeconds())).formatted(Formatting.RED),
                    true
            );
            return;
        }

        int openCost = computeSpiritCost(OPEN_RIFT_BASE_COST, sword.data());
        int minRequired = Math.max(MIN_START_ENERGY, openCost);
        if (sword.data().spiritEnergy() < minRequired) {
            player.sendMessage(
                    Text.literal("剑身灵力不足（至少需要 " + minRequired + " 点），难以斩破虚空！").formatted(Formatting.RED),
                    true
            );
            return;
        }

        UUID selectedSwordId = sword.data().swordId();
        boolean fromPatrol = sword.source() == SwordSource.PATROL;

        // 从剑巡或御剑收回本命剑前先校验背包空位，防止满包导致佩剑掉落在地上
        if ((fromPatrol || ridingSword) && player.getInventory().getEmptySlot() < 0) {
            player.sendMessage(
                    Text.literal("背包已满，请先空出一格以收回佩剑再施展「斩破虚空」！").formatted(Formatting.YELLOW),
                    true
            );
            return;
        }

        if (ridingSword && player.getVehicle() instanceof SwordMountEntity mount) {
            SwordFlightManager.forceDismountAndReturn(player, mount, false);
        }
        if (fromPatrol) {
            SwordPatrolManager.recallPatrolSilently(player);
        }
        // 确保挥剑斩裂虚空时该本命剑位于主手（避免剑巡/背包释放时出现空手挥斩）
        if (sword.source() != SwordSource.MAIN_HAND) {
            swapSwordToMainHand(player, selectedSwordId);
            sword = findSwordById(player, selectedSwordId);
            if (sword == null) {
                return;
            }
        }

        // 若场上已有该玩家未闭合的旧入口裂隙，先将其闭合
        UUID oldRiftUuid = OPEN_ENTRY_RIFTS.remove(uuid);
        if (oldRiftUuid != null && world.getEntity(oldRiftUuid) instanceof VoidRiftEntity oldRift) {
            oldRift.beginClosingSoon();
        }

        consumeSpirit(player, sword, openCost);
        player.swingHand(Hand.MAIN_HAND, true);

        // 在玩家身前约 2.2 格处斩开竖向空间裂隙
        float yawRad = player.getYaw() * MathHelper.RADIANS_PER_DEGREE;
        double fwdX = -MathHelper.sin(yawRad);
        double fwdZ = MathHelper.cos(yawRad);
        Vec3d riftPos = new Vec3d(
                player.getX() + fwdX * 2.2,
                player.getY() + 0.05,
                player.getZ() + fwdZ * 2.2
        );

        VoidRiftEntity rift = new VoidRiftEntity(ModEntities.VOID_RIFT, world);
        rift.setPosition(riftPos.x, riftPos.y, riftPos.z);
        rift.initEntryRift(uuid, sword.data().swordId(), player.getYaw());
        world.spawnEntity(rift);
        OPEN_ENTRY_RIFTS.put(uuid, rift.getUuid());

        world.playSound(null, riftPos.x, riftPos.y + 1.4, riftPos.z,
                SoundEvents.ENTITY_PLAYER_ATTACK_SWEEP, SoundCategory.PLAYERS, 0.85f, 0.85f);
        world.playSound(null, riftPos.x, riftPos.y + 1.4, riftPos.z,
                SoundEvents.BLOCK_GLASS_BREAK, SoundCategory.PLAYERS, 1.0f, 0.72f);
        world.playSound(null, riftPos.x, riftPos.y + 1.4, riftPos.z,
                SoundEvents.BLOCK_AMETHYST_CLUSTER_BREAK, SoundCategory.PLAYERS, 0.85f, 0.65f);

        broadcastVoidState(player, false, sword.data().spiritEnergy() - openCost,
                sword.data().getEffectiveMaxSpiritEnergy(), 0, false, true);

        player.sendMessage(
                Text.literal("「斩破虚空！」步入身前空间裂隙即可虚空行走（耗灵 " + openCost + "）")
                        .formatted(Formatting.DARK_AQUA),
                true
        );
    }

    public static boolean enterVoidWalk(ServerPlayerEntity player, VoidRiftEntity rift) {
        if (player == null || !player.isAlive() || player.isSpectator() || ACTIVE_SESSIONS.containsKey(player.getUuid())) {
            return false;
        }
        UUID swordId = rift.getSwordId();
        ResolvedSword sword = findSwordById(player, swordId);
        if (sword == null || sword.data().isSpiritOverdrafted() || sword.data().spiritEnergy() <= 0) {
            player.sendMessage(Text.literal("本命剑灵力不足，无法护持进入虚空！").formatted(Formatting.RED), true);
            return false;
        }

        if (player.getVehicle() instanceof SwordMountEntity mount) {
            SwordFlightManager.forceDismountAndReturn(player, mount, false);
        } else if (player.hasVehicle()) {
            player.stopRiding();
        }
        // 步入虚空前暂存任何仍在剑巡的飞剑（不占背包空位、满包也不会掉落，离虚空后自动恢复）
        ItemStack suspendedPatrol = SwordPatrolManager.isPatrolEnabled(player)
                ? SwordPatrolManager.suspendPatrolForVoidWalk(player)
                : ItemStack.EMPTY;
        if (player.currentScreenHandler != player.playerScreenHandler) {
            player.closeHandledScreen();
        }

        boolean prevNoGravity = player.hasNoGravity();
        ServerWorld world = player.getServerWorld();
        Vec3d safeEntry = findSafeReturnPos(world, player, rift.getPos());
        VoidWalkSession session = new VoidWalkSession(
                world.getRegistryKey(),
                safeEntry,
                player.getYaw(),
                player.getPitch(),
                swordId,
                prevNoGravity,
                suspendedPatrol
        );
        ACTIVE_SESSIONS.put(player.getUuid(), session);
        OPEN_ENTRY_RIFTS.remove(player.getUuid());

        // 开启无碰撞无重力状态，由客户端按御剑同款操作驱动三维缓慢穿行
        player.noClip = true;
        player.setNoGravity(true);
        player.setOnGround(false);
        player.setSwimming(false);
        player.setPose(net.minecraft.entity.EntityPose.STANDING);
        player.fallDistance = 0.0f;

        // 立即清除周围已锁定该玩家的生物仇恨（含 Brain 记忆）
        clearNearbyMobAggro(world, player);

        world.playSound(null, player.getX(), player.getY() + 1.0, player.getZ(),
                SoundEvents.BLOCK_GLASS_BREAK, SoundCategory.PLAYERS, 0.9f, 0.60f);
        world.playSound(null, player.getX(), player.getY() + 1.0, player.getZ(),
                SoundEvents.BLOCK_AMETHYST_CLUSTER_BREAK, SoundCategory.PLAYERS, 0.75f, 0.58f);

        int drainPerSec = computeDrainPerSec(sword.data());
        boolean canExit = findExitPosition(world, player) != null;
        broadcastVoidState(player, true, sword.data().spiritEnergy(),
                sword.data().getEffectiveMaxSpiritEnergy(), drainPerSec, canExit, false);
        return true;
    }

    private static void tryExitVoidWalk(ServerPlayerEntity player) {
        VoidWalkSession session = ACTIVE_SESSIONS.get(player.getUuid());
        if (session == null) {
            return;
        }
        ServerWorld world = player.getServerWorld();
        Vec3d exitPos = findExitPosition(world, player);
        if (exitPos == null) {
            player.sendMessage(
                    Text.literal("此处空间实阻，请移至空旷处再释放「斩破虚空」！").formatted(Formatting.YELLOW),
                    true
            );
            world.playSound(null, player.getX(), player.getY() + 1.0, player.getZ(),
                    SoundEvents.BLOCK_GLASS_HIT, SoundCategory.PLAYERS, 0.6f, 0.65f);
            return;
        }

        ACTIVE_SESSIONS.remove(player.getUuid());
        restorePlayerPhysics(player, session);

        long now = world.getTime();
        COOLDOWN_UNTIL.put(player.getUuid(), now + COOLDOWN_TICKS);
        FALL_IMMUNE_UNTIL.put(player.getUuid(), now + EXIT_FALL_IMMUNE_TICKS);
        player.fallDistance = 0.0f;

        player.networkHandler.requestTeleport(exitPos.x, exitPos.y, exitPos.z, player.getYaw(), player.getPitch());
        player.setVelocity(Vec3d.ZERO);
        player.velocityModified = true;
        player.swingHand(Hand.MAIN_HAND, true);

        // 无缝恢复进入虚空前被暂存的剑巡飞剑
        SwordPatrolManager.resumePatrolFromVoidWalk(player, session.takeSuspendedPatrolSword());

        // 在出口位置斩开一道迅速愈合的空间裂隙
        VoidRiftEntity exitRift = new VoidRiftEntity(ModEntities.VOID_RIFT, world);
        exitRift.setPosition(exitPos.x, exitPos.y + 0.05, exitPos.z);
        exitRift.initExitRift(player.getYaw());
        world.spawnEntity(exitRift);

        world.playSound(null, exitPos.x, exitPos.y + 1.2, exitPos.z,
                SoundEvents.ENTITY_PLAYER_ATTACK_SWEEP, SoundCategory.PLAYERS, 0.85f, 1.10f);
        world.playSound(null, exitPos.x, exitPos.y + 1.2, exitPos.z,
                SoundEvents.BLOCK_GLASS_BREAK, SoundCategory.PLAYERS, 1.0f, 0.82f);
        world.playSound(null, exitPos.x, exitPos.y + 1.2, exitPos.z,
                SoundEvents.BLOCK_AMETHYST_CLUSTER_BREAK, SoundCategory.PLAYERS, 0.80f, 0.75f);

        broadcastVoidState(player, false, 0, 0, 0, false, true);

        player.sendMessage(Text.literal("「斩破虚空！」已撕开裂隙重返现世").formatted(Formatting.AQUA), true);
    }

    private static void onEndServerTick(MinecraftServer server) {
        if (ACTIVE_SESSIONS.isEmpty()) {
            return;
        }

        Iterator<Map.Entry<UUID, VoidWalkSession>> it = ACTIVE_SESSIONS.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, VoidWalkSession> entry = it.next();
            UUID uuid = entry.getKey();
            VoidWalkSession session = entry.getValue();
            ServerPlayerEntity player = server.getPlayerManager().getPlayer(uuid);
            if (player == null || !player.isAlive()) {
                it.remove();
                continue;
            }

            ServerWorld world = player.getServerWorld();
            session.elapsedTicks++;

            // 持续维持无碰撞、无重力与免疫窒息/火焰
            player.noClip = true;
            player.setNoGravity(true);
            player.setOnGround(false);
            player.fallDistance = 0.0f;
            player.setAir(player.getMaxAir());
            if (player.isOnFire()) {
                player.extinguish();
            }
            if (player.currentScreenHandler != player.playerScreenHandler) {
                player.closeHandledScreen();
            }
            if (SwordPatrolManager.isPatrolEnabled(player)) {
                ItemStack extra = SwordPatrolManager.suspendPatrolForVoidWalk(player);
                if (!extra.isEmpty() && session.suspendedPatrolSword.isEmpty()) {
                    session.suspendedPatrolSword = extra;
                } else if (!extra.isEmpty()) {
                    SwordPatrolManager.returnSuspendedPatrol(player, extra);
                }
            }

            ResolvedSword sword = findSwordById(player, session.swordId);
            if (sword == null || sword.data().isSpiritOverdrafted()) {
                it.remove();
                handleSpiritDepleted(server, player, session, sword);
                continue;
            }

            int drainPerSec = computeDrainPerSec(sword.data());
            session.drainAccumulator += drainPerSec / 20.0;

            boolean shouldSync = (session.elapsedTicks % 4 == 0);
            int currentEnergy = sword.data().spiritEnergy();
            int maxEnergy = sword.data().getEffectiveMaxSpiritEnergy();

            if (shouldSync) {
                int toDrain = (int) Math.floor(session.drainAccumulator);
                if (toDrain > 0) {
                    session.drainAccumulator -= toDrain;
                    int nextEnergy = Math.max(0, currentEnergy - toDrain);
                    consumeSpirit(player, sword, toDrain);
                    currentEnergy = nextEnergy;

                    if (currentEnergy <= 0) {
                        it.remove();
                        handleSpiritDepleted(server, player, session, findSwordById(player, session.swordId));
                        continue;
                    }
                }

                boolean canExit = findExitPosition(world, player) != null;
                broadcastVoidState(player, true, currentEnergy, maxEnergy, drainPerSec, canExit, false);
            }
        }
    }

    private static void handleSpiritDepleted(
            MinecraftServer server,
            ServerPlayerEntity player,
            VoidWalkSession session,
            ResolvedSword sword
    ) {
        restorePlayerPhysics(player, session);
        broadcastVoidState(player, false, 0, 0, 0, false, false);

        boolean hasWorldBreaker = sword != null && sword.data().arts().contains(SwordArt.WORLD_BREAKER.getId());
        if (hasWorldBreaker) {
            // 拥有「剑来·破界」：强行送回入口空间裂隙处，并令佩剑进入 60 秒透支状态
            applySpiritOverdraft(player, sword, OVERDRAFT_DURATION_MS);

            ServerWorld targetWorld = server.getWorld(session.entryWorldKey);
            if (targetWorld == null) {
                targetWorld = player.getServerWorld();
            }
            Vec3d returnPos = findSafeReturnPos(targetWorld, player, session.entryPos);

            FALL_IMMUNE_UNTIL.put(player.getUuid(), targetWorld.getTime() + EXIT_FALL_IMMUNE_TICKS);
            COOLDOWN_UNTIL.put(player.getUuid(), targetWorld.getTime() + COOLDOWN_TICKS);
            player.fallDistance = 0.0f;

            if (player.getServerWorld() != targetWorld) {
                player.teleport(targetWorld, returnPos.x, returnPos.y, returnPos.z, session.entryYaw, session.entryPitch);
            } else {
                player.networkHandler.requestTeleport(returnPos.x, returnPos.y, returnPos.z, session.entryYaw, session.entryPitch);
            }
            player.setVelocity(Vec3d.ZERO);
            player.velocityModified = true;

            SwordPatrolManager.resumePatrolFromVoidWalk(player, session.takeSuspendedPatrolSword());

            VoidRiftEntity rescueRift = new VoidRiftEntity(ModEntities.VOID_RIFT, targetWorld);
            rescueRift.setPosition(returnPos.x, returnPos.y + 0.05, returnPos.z);
            rescueRift.initExitRift(session.entryYaw);
            targetWorld.spawnEntity(rescueRift);

            targetWorld.playSound(null, returnPos.x, returnPos.y + 1.2, returnPos.z,
                    SoundEvents.BLOCK_GLASS_BREAK, SoundCategory.PLAYERS, 1.1f, 0.58f);
            targetWorld.playSound(null, returnPos.x, returnPos.y + 1.2, returnPos.z,
                    SoundEvents.BLOCK_AMETHYST_CLUSTER_BREAK, SoundCategory.PLAYERS, 0.95f, 0.62f);

            player.sendMessage(
                    Text.literal("灵力耗尽！「剑来·破界」强行撕裂虚空将你送回入口，佩剑陷入透支状态（60 秒）！")
                            .formatted(Formatting.GOLD),
                    false
            );
            return;
        }

        // 无「剑来·破界」：迷失虚空直接死亡（绕过护主与跨界救主）
        SwordPatrolManager.returnSuspendedPatrol(player, session.takeSuspendedPatrolSword());
        ServerWorld world = player.getServerWorld();
        world.playSound(null, player.getX(), player.getY() + 1.0, player.getZ(),
                SoundEvents.BLOCK_GLASS_BREAK, SoundCategory.PLAYERS, 1.0f, 0.55f);
        player.sendMessage(Text.literal("灵力枯竭，你彻底迷失于无尽虚空之中……").formatted(Formatting.DARK_RED), false);

        UUID uuid = player.getUuid();
        VOID_DEATH_BYPASS.add(uuid);
        try {
            player.damage(world.getDamageSources().outOfWorld(), Float.MAX_VALUE);
            if (player.isAlive()) {
                player.kill();
            }
        } finally {
            VOID_DEATH_BYPASS.remove(uuid);
        }
    }

    private static void clearNearbyMobAggro(ServerWorld world, ServerPlayerEntity player) {
        Box range = player.getBoundingBox().expand(64.0);
        for (MobEntity mob : world.getEntitiesByClass(MobEntity.class, range, Entity::isAlive)) {
            if (mob.getTarget() == player) {
                mob.setTarget(null);
            }
            if (mob.getAttacker() == player) {
                mob.setAttacker(null);
            }
            if (mob.getBrain().hasMemoryModule(MemoryModuleType.ATTACK_TARGET)) {
                mob.getBrain().getOptionalRegisteredMemory(MemoryModuleType.ATTACK_TARGET).ifPresent(t -> {
                    if (t == player) {
                        mob.getBrain().forget(MemoryModuleType.ATTACK_TARGET);
                    }
                });
            }
            if (mob.getBrain().hasMemoryModule(MemoryModuleType.ANGRY_AT)) {
                mob.getBrain().getOptionalRegisteredMemory(MemoryModuleType.ANGRY_AT).ifPresent(angryUuid -> {
                    if (player.getUuid().equals(angryUuid)) {
                        mob.getBrain().forget(MemoryModuleType.ANGRY_AT);
                    }
                });
            }
        }
    }

    private static void restorePlayerPhysics(ServerPlayerEntity player, VoidWalkSession session) {
        player.noClip = player.isSpectator();
        player.setNoGravity(session.prevNoGravity);
    }

    private static int computeDrainPerSec(SwordNurtureData data) {
        int base = 12 + data.realm() * 3;
        return computeSpiritCost(base, data);
    }

    private static int computeSpiritCost(int baseCost, SwordNurtureData data) {
        float mult = 1.0f;
        if (data.elementActive() && data.arts().contains(SwordArt.ELEMENT_WATER.getId())) {
            mult *= 0.80f;
        }
        if ("通玄".equals(data.temperament())) {
            mult *= 0.85f;
        }
        return Math.max(1, Math.round(baseCost * mult));
    }

    private static Vec3d findExitPosition(ServerWorld world, ServerPlayerEntity player) {
        Vec3d base = player.getPos();
        if (isSpaceFree(world, player, base)) {
            return base;
        }
        // 允许微小偏移（例如贴着地面/天花板边缘时自动微调至邻近空位）
        double[] yOffsets = {0.35, -0.35, 0.75, -0.75};
        for (double dy : yOffsets) {
            Vec3d candidate = base.add(0.0, dy, 0.0);
            if (isSpaceFree(world, player, candidate)) {
                return candidate;
            }
        }
        Vec3d look = player.getRotationVec(1.0f).normalize();
        Vec3d ahead = base.add(look.x * 0.9, look.y * 0.6, look.z * 0.9);
        if (isSpaceFree(world, player, ahead)) {
            return ahead;
        }
        return null;
    }

    private static Vec3d findSafeReturnPos(ServerWorld world, ServerPlayerEntity player, Vec3d preferred) {
        if (isSpaceFree(world, player, preferred)) {
            return preferred;
        }
        for (int dy = 1; dy <= 6; dy++) {
            Vec3d up = preferred.add(0.0, dy, 0.0);
            if (isSpaceFree(world, player, up)) {
                return up;
            }
        }
        double[][] offsets = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {-1, -1}, {1, -1}, {-1, 1}};
        for (double[] o : offsets) {
            Vec3d side = preferred.add(o[0], 0.0, o[1]);
            if (isSpaceFree(world, player, side)) {
                return side;
            }
        }
        return preferred;
    }

    private static boolean isSpaceFree(ServerWorld world, Entity entity, Vec3d pos) {
        double hw = entity.getWidth() * 0.48;
        double h = Math.max(1.75, entity.getHeight());
        Box box = new Box(
                pos.x - hw, pos.y + 0.02, pos.z - hw,
                pos.x + hw, pos.y + h, pos.z + hw
        );
        return world.isSpaceEmpty(entity, box);
    }

    private static void broadcastVoidState(
            ServerPlayerEntity player,
            boolean active,
            int spiritEnergy,
            int maxSpiritEnergy,
            int drainPerSec,
            boolean canExitHere,
            boolean triggerSlashAnim
    ) {
        SyncVoidWalkStatePayload selfPayload = new SyncVoidWalkStatePayload(
                player.getId(), active, spiritEnergy, maxSpiritEnergy, drainPerSec, canExitHere, triggerSlashAnim
        );
        ServerPlayNetworking.send(player, selfPayload);

        SyncVoidWalkStatePayload otherPayload = new SyncVoidWalkStatePayload(
                player.getId(), active, 0, 0, 0, false, triggerSlashAnim
        );
        ServerWorld world = player.getServerWorld();
        for (ServerPlayerEntity viewer : world.getPlayers()) {
            if (viewer != player && viewer.squaredDistanceTo(player) <= 128.0 * 128.0) {
                ServerPlayNetworking.send(viewer, otherPayload);
            }
        }
    }

    /**
     * 严格遵循选剑优先级：主手中的剑 -> 正在剑巡的剑 -> 脚下御剑 -> 背包里的剑。
     */
    private static ResolvedSword resolveBestVoidSword(ServerPlayerEntity player) {
        String artId = SwordArt.VOID_SLASH.getId();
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

    private static void swapSwordToMainHand(ServerPlayerEntity player, UUID swordId) {
        if (swordId == null) {
            return;
        }
        PlayerInventory inv = player.getInventory();
        ItemStack currentMain = inv.getMainHandStack();
        SwordNurtureData mainData = SwordCombatHelper.getActiveOwnedData(player, currentMain);
        if (mainData != null && swordId.equals(mainData.swordId())) {
            return;
        }
        for (int i = 0; i < inv.size(); i++) {
            if (i == inv.selectedSlot) {
                continue;
            }
            ItemStack stack = inv.getStack(i);
            SwordNurtureData data = SwordCombatHelper.getActiveOwnedData(player, stack);
            if (data != null && swordId.equals(data.swordId())) {
                inv.setStack(inv.selectedSlot, stack);
                inv.setStack(i, currentMain);
                inv.markDirty();
                SwordCombatHelper.updatePlayerAttributes(player, inv.getMainHandStack());
                return;
            }
        }
    }

    private static ResolvedSword findSwordById(ServerPlayerEntity player, UUID swordId) {
        if (swordId == null) {
            return null;
        }
        ItemStack mainHand = player.getMainHandStack();
        SwordNurtureData mainData = SwordCombatHelper.getActiveOwnedData(player, mainHand);
        if (mainData != null && swordId.equals(mainData.swordId())) {
            return new ResolvedSword(mainHand, mainData, SwordSource.MAIN_HAND, -1, null, null);
        }

        AutoAttackSwordEntity patrol = SwordPatrolManager.getActivePatrolEntity(player);
        if (patrol != null) {
            ItemStack patrolStack = patrol.getHostedSword();
            SwordNurtureData patrolData = SwordCombatHelper.getActiveOwnedData(player, patrolStack);
            if (patrolData != null && swordId.equals(patrolData.swordId())) {
                return new ResolvedSword(patrolStack, patrolData, SwordSource.PATROL, -1, patrol, null);
            }
        }

        PlayerInventory inv = player.getInventory();
        for (int i = 0; i < inv.size(); i++) {
            ItemStack stack = inv.getStack(i);
            SwordNurtureData data = SwordCombatHelper.getActiveOwnedData(player, stack);
            if (data != null && swordId.equals(data.swordId())) {
                return new ResolvedSword(stack, data, SwordSource.INVENTORY, i, null, null);
            }
        }
        return null;
    }

    private static void consumeSpirit(ServerPlayerEntity player, ResolvedSword resolved, int cost) {
        if (resolved == null || cost <= 0) {
            return;
        }
        writeSwordData(player, resolved, resolved.data().withAddedSpiritEnergy(-cost));
    }

    private static void applySpiritOverdraft(ServerPlayerEntity player, ResolvedSword resolved, long durationMs) {
        if (resolved == null) {
            return;
        }
        writeSwordData(player, resolved, resolved.data().withSpiritOverdraft(durationMs));
    }

    private static void writeSwordData(ServerPlayerEntity player, ResolvedSword resolved, SwordNurtureData updated) {
        switch (resolved.source()) {
            case MAIN_HAND -> {
                ItemStack main = player.getMainHandStack();
                main.set(ModComponents.SWORD_DATA, updated);
                SwordCombatHelper.updatePlayerAttributes(player, main);
            }
            case PATROL -> {
                resolved.patrol().getHostedSword().set(ModComponents.SWORD_DATA, updated);
                resolved.patrol().syncHostedVisualsPublic();
            }
            case MOUNT -> {
                ItemStack hosted = resolved.mount().getHostedSword();
                hosted.set(ModComponents.SWORD_DATA, updated);
                resolved.mount().setSwordStack(hosted);
                resolved.mount().refreshElementResonance();
            }
            case INVENTORY -> {
                ItemStack invStack = player.getInventory().getStack(resolved.invSlot());
                invStack.set(ModComponents.SWORD_DATA, updated);
                player.getInventory().markDirty();
            }
        }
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

    private static final class VoidWalkSession {
        final RegistryKey<World> entryWorldKey;
        final Vec3d entryPos;
        final float entryYaw;
        final float entryPitch;
        final UUID swordId;
        final boolean prevNoGravity;
        ItemStack suspendedPatrolSword;
        int elapsedTicks = 0;
        double drainAccumulator = 0.0;

        VoidWalkSession(
                RegistryKey<World> entryWorldKey,
                Vec3d entryPos,
                float entryYaw,
                float entryPitch,
                UUID swordId,
                boolean prevNoGravity,
                ItemStack suspendedPatrolSword
        ) {
            this.entryWorldKey = entryWorldKey;
            this.entryPos = entryPos;
            this.entryYaw = entryYaw;
            this.entryPitch = entryPitch;
            this.swordId = swordId;
            this.prevNoGravity = prevNoGravity;
            this.suspendedPatrolSword = suspendedPatrolSword == null ? ItemStack.EMPTY : suspendedPatrolSword;
        }

        ItemStack takeSuspendedPatrolSword() {
            ItemStack out = this.suspendedPatrolSword;
            this.suspendedPatrolSword = ItemStack.EMPTY;
            return out;
        }
    }
}

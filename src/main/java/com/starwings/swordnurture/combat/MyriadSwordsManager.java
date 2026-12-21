package com.starwings.swordnurture.combat;

import com.starwings.swordnurture.component.SwordArt;
import com.starwings.swordnurture.component.SwordNurtureData;
import com.starwings.swordnurture.entity.AutoAttackSwordEntity;
import com.starwings.swordnurture.entity.SwordMountEntity;
import com.starwings.swordnurture.network.GuardianVfxPayload;
import com.starwings.swordnurture.network.MyriadSwordsActionPayload;
import com.starwings.swordnurture.network.SyncMyriadSwordsPayload;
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
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.passive.TameableEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameRules;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 仙品神通「万剑归宗」（{@code myriad_swords}）服务端核心状态机：
 * <ul>
 *     <li>模式 1（{@code MODE_ARRAY}）：以玩家为中心地面显化 36 把插地剑；每只闯入阵域的敌对生物最多分配 3 把飞剑离地攻击。</li>
 *     <li>模式 2（{@code MODE_SWARM}）：36 把飞剑群自动锁敌 + 准星甩动拉扯；左右键控距离，点按 C 强锁/解锁，长按 C 汇巨剑。</li>
 *     <li>模式 3（{@code MODE_GIANT_SWORD}）：36 剑合一为法相巨剑；左右键控距离，鼠标挥舞达到速度阈值即对扫过敌人造成高额伤害，点按 C 散剑回群。</li>
 *     <li>开启期间禁止除「御剑」外所有其他神通，X 轮盘接管为万剑专属轮盘（关闭万剑 / 回归剑阵）。</li>
 * </ul>
 */
public final class MyriadSwordsManager {
    public static final int BLADE_COUNT = 64;
    public static final int OPEN_BASE_COST = 35;
    public static final int MIN_START_ENERGY = 60;
    public static final int COOLDOWN_TICKS = 160; // 8 秒冷却

    public static final double ARRAY_RADIUS = 10.0;
    public static final double ARRAY_MAX_OWNER_DIST = 36.0;
    public static final double SWARM_LOCK_RANGE = 26.0;
    public static final double SWARM_LOCK_KEEP_RANGE = 52.0;
    public static final float SWARM_MIN_DIST = 4.0f;
    public static final float SWARM_MAX_DIST = 26.0f;
    public static final float GIANT_MIN_DIST = 6.0f;
    public static final float GIANT_MAX_DIST = 32.0f;

    private static final Map<UUID, MyriadSession> ACTIVE_SESSIONS = new HashMap<>();
    private static final Map<UUID, Long> COOLDOWN_UNTIL = new HashMap<>();

    private MyriadSwordsManager() {
    }

    public static void register() {
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            ServerPlayerEntity player = handler.player;
            MyriadSession session = ACTIVE_SESSIONS.remove(player.getUuid());
            if (session != null) {
                returnSessionSwords(player, session, false);
            }
            COOLDOWN_UNTIL.remove(player.getUuid());
        });

        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (entity instanceof ServerPlayerEntity player) {
                MyriadSession session = ACTIVE_SESSIONS.remove(player.getUuid());
                if (session != null) {
                    ItemStack hosted = session.takeHostedSword();
                    if (!hosted.isEmpty()) {
                        if (player.getServerWorld().getGameRules().getBoolean(GameRules.KEEP_INVENTORY)) {
                            giveSwordSilently(player, hosted);
                        } else {
                            player.dropItem(hosted, true, false);
                        }
                    }
                    SwordPatrolManager.returnSuspendedPatrol(player, session.takeSuspendedPatrol());
                    broadcastInactive(player);
                }
            }
        });

        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            for (Map.Entry<UUID, MyriadSession> e : ACTIVE_SESSIONS.entrySet()) {
                ServerPlayerEntity p = server.getPlayerManager().getPlayer(e.getKey());
                if (p != null) {
                    returnSessionSwords(p, e.getValue(), false);
                }
            }
            ACTIVE_SESSIONS.clear();
            COOLDOWN_UNTIL.clear();
        });

        ServerTickEvents.END_SERVER_TICK.register(MyriadSwordsManager::onEndServerTick);
    }

    public static boolean isActive(Entity entity) {
        return entity != null && ACTIVE_SESSIONS.containsKey(entity.getUuid());
    }

    public static boolean isOrbitMode(Entity entity) {
        if (entity == null) {
            return false;
        }
        MyriadSession session = ACTIVE_SESSIONS.get(entity.getUuid());
        return session != null && session.mode == SyncMyriadSwordsPayload.MODE_ORBIT;
    }

    public static boolean isMyriadSwordId(Entity entity, UUID swordId) {
        if (entity == null || swordId == null) {
            return false;
        }
        MyriadSession session = ACTIVE_SESSIONS.get(entity.getUuid());
        return session != null && swordId.equals(session.swordId);
    }

    /**
     * 获取当前托管在万剑归宗中的本命剑（若正处于御剑乘骑中则返回空栈，由 SwordMountEntity 托管）。
     */
    public static ItemStack getHostedSword(ServerPlayerEntity player) {
        if (player == null) {
            return ItemStack.EMPTY;
        }
        MyriadSession session = ACTIVE_SESSIONS.get(player.getUuid());
        return session != null ? session.hostedSword : ItemStack.EMPTY;
    }

    /**
     * 供「护主」在环身护主模式下查询万剑本命剑（含正在御剑中的本命剑）。
     */
    public static ItemStack getOrbitGuardSword(ServerPlayerEntity player) {
        if (player == null) {
            return ItemStack.EMPTY;
        }
        MyriadSession session = ACTIVE_SESSIONS.get(player.getUuid());
        if (session == null || session.mode != SyncMyriadSwordsPayload.MODE_ORBIT) {
            return ItemStack.EMPTY;
        }
        ResolvedSword resolved = findSwordById(player, session);
        return resolved != null ? resolved.stack() : ItemStack.EMPTY;
    }

    /**
     * 当万剑托管剑数据被外部（如护主扣灵、属性模式切换）修改时，同步回写与视觉刷新。
     */
    public static void syncHostedSwordMutation(ServerPlayerEntity player, ItemStack mutated) {
        if (player == null || mutated == null || mutated.isEmpty()) {
            return;
        }
        MyriadSession session = ACTIVE_SESSIONS.get(player.getUuid());
        if (session == null) {
            return;
        }
        if (player.getVehicle() instanceof SwordMountEntity mount && isSameSwordId(mount.getHostedSword(), session.swordId)) {
            mount.setSwordStack(mutated);
            mount.refreshElementResonance();
        }
        refreshHostedElementVisuals(player);
    }

    /**
     * 属性模式开启/关闭或耗尽后，立即刷新万剑 64 剑灵光配色并同步给客户端（含 R 轮盘状态）。
     */
    public static void refreshHostedElementVisuals(ServerPlayerEntity player) {
        if (player == null) {
            return;
        }
        MyriadSession session = ACTIVE_SESSIONS.get(player.getUuid());
        if (session == null) {
            return;
        }
        ResolvedSword resolved = findSwordById(player, session);
        if (resolved != null) {
            float[] rgb = resolveColor(resolved.data());
            session.r = rgb[0];
            session.g = rgb[1];
            session.b = rgb[2];
        }
        broadcastState(player, session);
    }

    /**
     * 供「御剑」在万剑运转期间无缝借用托管在万剑中的本命剑起飞（不破坏万剑运转，下剑后自动归还万剑托管）。
     */
    public static ItemStack borrowHostedSwordForFlight(ServerPlayerEntity player, int minSpirit) {
        if (player == null) {
            return ItemStack.EMPTY;
        }
        MyriadSession session = ACTIVE_SESSIONS.get(player.getUuid());
        if (session == null || session.hostedSword.isEmpty()) {
            return ItemStack.EMPTY;
        }
        SwordNurtureData data = SwordCombatHelper.getActiveOwnedData(player, session.hostedSword);
        if (data == null || !data.arts().contains(SwordArt.SWORD_FLIGHT.getId()) || data.spiritEnergy() < minSpirit) {
            return ItemStack.EMPTY;
        }
        return session.takeHostedSword();
    }

    /**
     * 玩家在万剑运转期间结束御剑下剑时，若所御之剑正是万剑本命剑，则无缝收回万剑托管（不放回背包）。
     */
    public static boolean reclaimDismountedMyriadSword(ServerPlayerEntity player, ItemStack dismounted) {
        if (player == null || dismounted == null || dismounted.isEmpty()) {
            return false;
        }
        MyriadSession session = ACTIVE_SESSIONS.get(player.getUuid());
        if (session == null || !isSameSwordId(dismounted, session.swordId)) {
            return false;
        }
        session.hostedSword = dismounted.copy();
        refreshHostedElementVisuals(player);
        return true;
    }

    public static void beginMyriadSwords(ServerPlayerEntity player) {
        if (player == null || !player.isAlive() || player.isSpectator()) {
            return;
        }
        UUID uuid = player.getUuid();
        if (ACTIVE_SESSIONS.containsKey(uuid)) {
            player.sendMessage(
                    Text.literal("「万剑归宗」运转中（按 [")
                            .append(Text.keybind("key.swordnurture.ability_wheel"))
                            .append("] 轮盘收阵）").formatted(Formatting.AQUA),
                    true
            );
            return;
        }
        if (VoidWalkManager.isVoidWalking(player) || SkyCleaveManager.isCharging(player) || SpaceArtsManager.isDashing(player)) {
            player.sendMessage(Text.literal("当前状态不可开启「万剑归宗」！").formatted(Formatting.GRAY), true);
            return;
        }

        ServerWorld world = player.getServerWorld();
        long now = world.getTime();
        long cdUntil = COOLDOWN_UNTIL.getOrDefault(uuid, 0L);
        if (cdUntil > now) {
            double sec = (cdUntil - now) / 20.0;
            player.sendMessage(Text.literal(String.format("「万剑归宗」调息中（剩余 %.1f 秒）", sec)).formatted(Formatting.GRAY), true);
            return;
        }

        ResolvedSword resolved = resolveBestMyriadSword(player);
        if (resolved == null) {
            player.sendMessage(Text.literal("当前并未持有领悟「万剑归宗」的本命剑！").formatted(Formatting.GRAY), true);
            return;
        }
        if (resolved.data().isSpiritOverdrafted()) {
            player.sendMessage(
                    Text.literal(String.format("佩剑正处于灵力透支状态（剩余 %.1f 秒），无法催动万剑！",
                            resolved.data().getOverdraftRemainingSeconds())).formatted(Formatting.RED),
                    true
            );
            return;
        }

        int openCost = computeCost(OPEN_BASE_COST, resolved.data());
        int minReq = Math.max(MIN_START_ENERGY, openCost);
        if (resolved.data().spiritEnergy() < minReq) {
            player.sendMessage(
                    Text.literal("剑身灵力不足（至少需要 " + minReq + " 点），难以展开「万剑归宗」！").formatted(Formatting.RED),
                    true
            );
            return;
        }

        // 若开启前有剑巡在外面飘着，先满包安全暂存，关闭万剑后再恢复
        ItemStack suspendedPatrol = SwordPatrolManager.isPatrolEnabled(player)
                ? SwordPatrolManager.suspendPatrolForVoidWalk(player)
                : ItemStack.EMPTY;

        // 取出本命剑归入万剑托管（本命剑本身化作六十四剑之一，不再滞留背包；若当前正踩在脚下御剑则继续由坐骑托管）
        UUID swordId = resolved.data().swordId();
        ItemStack hostedSword = ItemStack.EMPTY;
        boolean wasPatrolBeforeMyriad = false;
        ItemStack swordSnapshot;

        if (!suspendedPatrol.isEmpty() && isSameSwordId(suspendedPatrol, swordId)) {
            // 本命剑原本就在剑巡中：直接由万剑托管，关闭后自动恢复剑巡
            hostedSword = suspendedPatrol;
            suspendedPatrol = ItemStack.EMPTY;
            wasPatrolBeforeMyriad = true;
            SwordNurtureData d = hostedSword.get(ModComponents.SWORD_DATA);
            if (d != null) {
                hostedSword.set(ModComponents.SWORD_DATA, d.withAddedSpiritEnergy(-openCost));
            }
            swordSnapshot = hostedSword.copy();
        } else if (resolved.source() == SwordSource.MOUNT && resolved.mount() != null) {
            // 本命剑正被玩家踩在脚下御剑：留在 SwordMountEntity 上，下剑时自动由万剑接管
            ItemStack mountStack = resolved.mount().getHostedSword();
            SwordNurtureData d = mountStack.get(ModComponents.SWORD_DATA);
            if (d != null) {
                mountStack.set(ModComponents.SWORD_DATA, d.withAddedSpiritEnergy(-openCost));
                resolved.mount().setSwordStack(mountStack);
                resolved.mount().refreshElementResonance();
            }
            swordSnapshot = mountStack.copy();
        } else {
            // 本命剑在主手或背包中：从背包取出并交由万剑托管
            if (resolved.source() == SwordSource.MAIN_HAND) {
                hostedSword = player.getMainHandStack().copy();
                player.setStackInHand(Hand.MAIN_HAND, ItemStack.EMPTY);
                SwordCombatHelper.updatePlayerAttributes(player, ItemStack.EMPTY);
            } else if (resolved.source() == SwordSource.INVENTORY && resolved.invSlot() >= 0) {
                hostedSword = player.getInventory().getStack(resolved.invSlot()).copy();
                player.getInventory().setStack(resolved.invSlot(), ItemStack.EMPTY);
                player.getInventory().markDirty();
            } else {
                hostedSword = resolved.stack().copy();
            }
            SwordNurtureData d = hostedSword.get(ModComponents.SWORD_DATA);
            if (d != null) {
                hostedSword.set(ModComponents.SWORD_DATA, d.withAddedSpiritEnergy(-openCost));
            }
            swordSnapshot = hostedSword.copy();
        }

        float[] rgb = resolveColor(swordSnapshot.get(ModComponents.SWORD_DATA));
        MyriadSession session = new MyriadSession(
                world.getRegistryKey(),
                swordId,
                hostedSword,
                wasPatrolBeforeMyriad,
                Registries.ITEM.getRawId(swordSnapshot.getItem()),
                rgb[0], rgb[1], rgb[2],
                player.getPos(),
                suspendedPatrol
        );
        session.prevYaw = player.getYaw();
        session.prevPitch = player.getPitch();
        session.simulator.initArraySlots(world, session.arrayCenter, true);
        ACTIVE_SESSIONS.put(uuid, session);

        world.playSound(null, player.getX(), player.getY() + 1.0, player.getZ(),
                ModSounds.MYRIAD_SUMMON_RING, SoundCategory.PLAYERS, 1.05f, 1.02f);
        world.playSound(null, player.getX(), player.getY() + 1.0, player.getZ(),
                ModSounds.MYRIAD_IMPACT_STAB, SoundCategory.PLAYERS, 0.55f, 1.15f);

        broadcastState(player, session);
        session.simulator.broadcastSnapshot(world, player);
    }

    public static void handleClientAction(ServerPlayerEntity player, MyriadSwordsActionPayload payload) {
        if (player == null || !player.isAlive()) {
            return;
        }
        MyriadSession session = ACTIVE_SESSIONS.get(player.getUuid());
        if (session == null) {
            return;
        }
        ServerWorld world = player.getServerWorld();

        switch (payload.action()) {
            case MyriadSwordsActionPayload.ACTION_TO_SWARM -> {
                if (session.mode != SyncMyriadSwordsPayload.MODE_SWARM) {
                    boolean fromGiant = session.mode == SyncMyriadSwordsPayload.MODE_GIANT_SWORD;
                    session.mode = SyncMyriadSwordsPayload.MODE_SWARM;
                    session.modeElapsedTicks = 0;
                    session.forceLocked = false;
                    session.controlDist = MathHelper.clamp(session.controlDist, SWARM_MIN_DIST, SWARM_MAX_DIST);
                    session.prevGiantHilt = null;
                    session.prevGiantTip = null;
                    session.lastArrayTargetIds = new int[0];
                    session.simulator.onEnterSwarm(player.getPos());

                    world.playSound(null, player.getX(), player.getY() + 1.2, player.getZ(),
                            ModSounds.MYRIAD_BLADE_FLICK, SoundCategory.PLAYERS, 0.95f, fromGiant ? 1.18f : 1.04f);
                    world.playSound(null, player.getX(), player.getY() + 1.2, player.getZ(),
                            ModSounds.MYRIAD_WHOOSH_LIGHT, SoundCategory.PLAYERS, 0.85f, fromGiant ? 1.22f : 1.08f);
                    broadcastState(player, session);
                    session.simulator.broadcastSnapshot(world, player);
                }
            }
            case MyriadSwordsActionPayload.ACTION_TOGGLE_LOCK -> {
                if (session.mode == SyncMyriadSwordsPayload.MODE_SWARM) {
                    if (session.forceLocked) {
                        session.forceLocked = false;
                        world.playSound(null, player.getX(), player.getEyeY(), player.getZ(),
                                SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.55f, 0.85f);
                        player.sendMessage(Text.literal("已取消强制锁定，恢复准星自动锁敌").formatted(Formatting.GRAY), true);
                    } else {
                        LivingEntity target = resolveValidTarget(world, session.lockedTargetUuid);
                        if (target == null) {
                            target = findCrosshairTarget(world, player, null, session.hostileOnly);
                        }
                        if (target != null) {
                            session.lockedTargetUuid = target.getUuid();
                            session.lockedTargetEntityId = target.getId();
                            session.forceLocked = true;
                            world.playSound(null, player.getX(), player.getEyeY(), player.getZ(),
                                    SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.70f, 1.55f);
                            player.sendMessage(
                                    Text.literal("已强制锁定目标：「" + target.getName().getString() + "」（再点按 C 取消）")
                                            .formatted(Formatting.GOLD),
                                    true
                            );
                        } else {
                            player.sendMessage(Text.literal("准星附近暂无可锁定的敌对目标").formatted(Formatting.GRAY), true);
                        }
                    }
                    broadcastState(player, session);
                }
            }
            case MyriadSwordsActionPayload.ACTION_TOGGLE_ORBIT -> {
                if (session.mode != SyncMyriadSwordsPayload.MODE_ORBIT) {
                    session.mode = SyncMyriadSwordsPayload.MODE_ORBIT;
                    session.modeElapsedTicks = 0;
                    session.forceLocked = false;
                    session.lockedTargetUuid = null;
                    session.lockedTargetEntityId = -1;
                    session.prevGiantHilt = null;
                    session.prevGiantTip = null;
                    session.lastArrayTargetIds = new int[0];
                    session.simulator.resetSpecialState();

                    world.playSound(null, player.getX(), player.getEyeY(), player.getZ(),
                            ModSounds.MYRIAD_BLADE_FLICK, SoundCategory.PLAYERS, 0.85f, 1.16f);
                    world.playSound(null, player.getX(), player.getEyeY(), player.getZ(),
                            ModSounds.MYRIAD_SUMMON_RING, SoundCategory.PLAYERS, 0.45f, 1.32f);
                    broadcastState(player, session);
                    session.simulator.broadcastSnapshot(world, player);
                    player.sendMessage(
                            Text.literal("「环身护主！」六十四剑化作剑屏星轨护体（X 轮盘可切回飞剑群）")
                                    .formatted(Formatting.AQUA),
                            true
                    );
                } else {
                    session.mode = SyncMyriadSwordsPayload.MODE_SWARM;
                    session.modeElapsedTicks = 0;
                    session.controlDist = MathHelper.clamp(session.controlDist, SWARM_MIN_DIST, SWARM_MAX_DIST);
                    session.simulator.onEnterSwarm(player.getPos());

                    world.playSound(null, player.getX(), player.getEyeY(), player.getZ(),
                            ModSounds.MYRIAD_BLADE_FLICK, SoundCategory.PLAYERS, 0.90f, 1.06f);
                    world.playSound(null, player.getX(), player.getEyeY(), player.getZ(),
                            ModSounds.MYRIAD_WHOOSH_LIGHT, SoundCategory.PLAYERS, 0.80f, 1.12f);
                    broadcastState(player, session);
                    session.simulator.broadcastSnapshot(world, player);
                }
            }
            case MyriadSwordsActionPayload.ACTION_TO_GIANT -> {
                if (session.mode == SyncMyriadSwordsPayload.MODE_SWARM || session.mode == SyncMyriadSwordsPayload.MODE_ORBIT) {
                    session.mode = SyncMyriadSwordsPayload.MODE_GIANT_SWORD;
                    session.forceLocked = false;
                    session.lockedTargetUuid = null;
                    session.lockedTargetEntityId = -1;
                    session.controlDist = MathHelper.clamp(Math.max(session.controlDist, 12.0f), GIANT_MIN_DIST, GIANT_MAX_DIST);
                    session.prevGiantHilt = null;
                    session.prevGiantTip = null;
                    session.giantSwipeYawAccum = 0.0f;
                    session.giantSwipePitchAccum = 0.0f;
                    session.giantSlashTicksLeft = 0;
                    session.lastArrayTargetIds = new int[0];

                    world.playSound(null, player.getX(), player.getEyeY(), player.getZ(),
                            ModSounds.MYRIAD_SUMMON_RING, SoundCategory.PLAYERS, 1.05f, 0.82f);
                    world.playSound(null, player.getX(), player.getEyeY(), player.getZ(),
                            ModSounds.MYRIAD_GIANT_SWEEP, SoundCategory.PLAYERS, 0.80f, 0.88f);
                    broadcastState(player, session);
                }
            }
            case MyriadSwordsActionPayload.ACTION_RETURN_ARRAY -> {
                if (session.mode != SyncMyriadSwordsPayload.MODE_ARRAY) {
                    session.mode = SyncMyriadSwordsPayload.MODE_ARRAY;
                    session.modeElapsedTicks = 0;
                    session.arrayCenter = player.getPos();
                    session.forceLocked = false;
                    session.lockedTargetUuid = null;
                    session.lockedTargetEntityId = -1;
                    session.prevGiantHilt = null;
                    session.prevGiantTip = null;
                    session.simulator.initArraySlots(world, session.arrayCenter, false);

                    world.playSound(null, player.getX(), player.getY() + 0.8, player.getZ(),
                            ModSounds.MYRIAD_IMPACT_STAB, SoundCategory.PLAYERS, 0.85f, 1.05f);
                    world.playSound(null, player.getX(), player.getY() + 0.8, player.getZ(),
                            ModSounds.MYRIAD_BLADE_FLICK, SoundCategory.PLAYERS, 0.65f, 0.95f);
                    broadcastState(player, session);
                    session.simulator.broadcastSnapshot(world, player);
                    player.sendMessage(Text.literal("「回归剑阵！」六十四剑重落大地结阵护持").formatted(Formatting.AQUA), true);
                }
            }
            case MyriadSwordsActionPayload.ACTION_TOGGLE_HOSTILE_ONLY -> {
                session.hostileOnly = !session.hostileOnly;
                session.simulator.setHostileOnly(session.hostileOnly);
                if (session.hostileOnly && session.lockedTargetUuid != null) {
                    LivingEntity cur = resolveValidTarget(world, session.lockedTargetUuid);
                    if (cur != null && !isValidTarget(cur, player, true)) {
                        session.forceLocked = false;
                        session.lockedTargetUuid = null;
                        session.lockedTargetEntityId = -1;
                    }
                }
                world.playSound(null, player.getX(), player.getEyeY(), player.getZ(),
                        SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.70f,
                        session.hostileOnly ? 1.10f : 1.55f);
                broadcastState(player, session);
                player.sendMessage(
                        Text.literal(session.hostileOnly
                                ? "「剑意择敌」已切换为：仅斩敌对生物"
                                : "「剑意择敌」已切换为：众生皆斩（攻击所有非友方生物）")
                                .formatted(session.hostileOnly ? Formatting.AQUA : Formatting.GOLD),
                        true
                );
            }
            case MyriadSwordsActionPayload.ACTION_CLOSE -> closeMyriadSwords(player, true, "「万剑归宗」已收阵归鞘");
            case MyriadSwordsActionPayload.ACTION_CONTROL_SYNC -> {
                float minD = session.mode == SyncMyriadSwordsPayload.MODE_GIANT_SWORD ? GIANT_MIN_DIST : SWARM_MIN_DIST;
                float maxD = session.mode == SyncMyriadSwordsPayload.MODE_GIANT_SWORD ? GIANT_MAX_DIST : SWARM_MAX_DIST;
                session.controlDist = MathHelper.clamp(payload.controlDist(), minD, maxD);
                session.clientAngularSpeedDeg = Math.max(0.0f, payload.angularSpeedDeg());
            }
        }
    }

    public static void closeMyriadSwords(ServerPlayerEntity player, boolean playSound, String reason) {
        if (player == null) {
            return;
        }
        MyriadSession session = ACTIVE_SESSIONS.remove(player.getUuid());
        if (session == null) {
            return;
        }
        returnSessionSwords(player, session, true);
        COOLDOWN_UNTIL.put(player.getUuid(), player.getServerWorld().getTime() + COOLDOWN_TICKS);
        broadcastInactive(player);

        if (playSound) {
            player.getServerWorld().playSound(null, player.getX(), player.getEyeY(), player.getZ(),
                    ModSounds.SWORD_DRAW, SoundCategory.PLAYERS, 0.70f, 1.15f);
        }
        if (reason != null && !reason.isEmpty()) {
            player.sendMessage(Text.literal(reason).formatted(Formatting.GRAY), true);
        }
    }

    private static void onEndServerTick(MinecraftServer server) {
        if (ACTIVE_SESSIONS.isEmpty()) {
            return;
        }
        Iterator<Map.Entry<UUID, MyriadSession>> it = ACTIVE_SESSIONS.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, MyriadSession> entry = it.next();
            UUID uuid = entry.getKey();
            MyriadSession session = entry.getValue();
            ServerPlayerEntity player = server.getPlayerManager().getPlayer(uuid);
            if (player == null || !player.isAlive() || player.isSpectator()) {
                it.remove();
                if (player != null) {
                    returnSessionSwords(player, session, false);
                    broadcastInactive(player);
                }
                continue;
            }

            ServerWorld world = player.getServerWorld();
            if (!world.getRegistryKey().equals(session.worldKey)) {
                it.remove();
                returnSessionSwords(player, session, true);
                broadcastInactive(player);
                continue;
            }

            session.elapsedTicks++;
            session.modeElapsedTicks++;

            // 1. 持续灵力消耗（剑阵/护主 8/s · 飞剑群 12/s · 巨剑 15/s）
            ResolvedSword sword = findSwordById(player, session);
            if (sword == null || sword.data().isSpiritOverdrafted() || sword.data().spiritEnergy() <= 0) {
                it.remove();
                returnSessionSwords(player, session, true);
                COOLDOWN_UNTIL.put(uuid, world.getTime() + COOLDOWN_TICKS);
                broadcastInactive(player);
                player.sendMessage(Text.literal("剑内灵力已涸，「万剑归宗」自行消散！").formatted(Formatting.RED), true);
                continue;
            }

            // 同步属性模式配色变化（例如御剑或万剑期间开关五灵附刃）
            float[] curRgb = resolveColor(sword.data());
            boolean colorChanged = Math.abs(curRgb[0] - session.r) > 0.01f
                    || Math.abs(curRgb[1] - session.g) > 0.01f
                    || Math.abs(curRgb[2] - session.b) > 0.01f;
            if (colorChanged) {
                session.r = curRgb[0];
                session.g = curRgb[1];
                session.b = curRgb[2];
            }

            int baseDrain = switch (session.mode) {
                case SyncMyriadSwordsPayload.MODE_ARRAY, SyncMyriadSwordsPayload.MODE_ORBIT -> 8;
                case SyncMyriadSwordsPayload.MODE_GIANT_SWORD -> 15;
                default -> 12;
            };
            int drainPerSec = computeCost(baseDrain, sword.data());
            session.drainAccumulator += drainPerSec / 20.0;
            if (session.elapsedTicks % 10 == 0) {
                int toDrain = (int) Math.floor(session.drainAccumulator);
                if (toDrain > 0) {
                    session.drainAccumulator -= toDrain;
                    consumeSpiritResolved(player, sword, toDrain);
                    if (sword.data().spiritEnergy() - toDrain <= 0) {
                        it.remove();
                        returnSessionSwords(player, session, true);
                        COOLDOWN_UNTIL.put(uuid, world.getTime() + COOLDOWN_TICKS);
                        broadcastInactive(player);
                        player.sendMessage(Text.literal("剑内灵力已涸，「万剑归宗」自行消散！").formatted(Formatting.RED), true);
                        continue;
                    }
                }
            }

            // 2. 分形态执行逻辑（ARRAY 与 SWARM 均由 MyriadBladeSimulator 执行真实 64 剑物理、方块避障碰撞与真剑穿刺伤害）
            float yawDelta = MathHelper.wrapDegrees(player.getYaw() - session.prevYaw);
            float pitchDelta = player.getPitch() - session.prevPitch;
            boolean needBroadcast = colorChanged || (session.elapsedTicks % 6 == 0);
            if (session.mode == SyncMyriadSwordsPayload.MODE_ARRAY) {
                if (player.getPos().squaredDistanceTo(session.arrayCenter) > ARRAY_MAX_OWNER_DIST * ARRAY_MAX_OWNER_DIST) {
                    it.remove();
                    returnSessionSwords(player, session, true);
                    COOLDOWN_UNTIL.put(uuid, world.getTime() + COOLDOWN_TICKS);
                    broadcastInactive(player);
                    player.sendMessage(Text.literal("远离地面剑阵，万剑已自行归鞘").formatted(Formatting.GRAY), true);
                    continue;
                }
                List<LivingEntity> arrayTargets = collectArrayTargets(world, player, session);
                session.simulator.tick(
                        world, player, session.mode, session.modeElapsedTicks,
                        session.arrayCenter, arrayTargets, null, session.controlDist,
                        yawDelta, pitchDelta, sword.stack(), sword.data().realm(),
                        session.r, session.g, session.b
                );
                if (session.elapsedTicks % 2 == 0) {
                    session.simulator.broadcastSnapshot(world, player);
                }
            } else if (session.mode == SyncMyriadSwordsPayload.MODE_ORBIT) {
                session.simulator.tick(
                        world, player, session.mode, session.modeElapsedTicks,
                        session.arrayCenter, List.of(), null, session.controlDist,
                        yawDelta, pitchDelta, sword.stack(), sword.data().realm(),
                        session.r, session.g, session.b
                );
                if (session.elapsedTicks % 2 == 0) {
                    session.simulator.broadcastSnapshot(world, player);
                }
            } else if (session.mode == SyncMyriadSwordsPayload.MODE_SWARM) {
                if (updateSwarmLock(world, player, session)) {
                    needBroadcast = true;
                }
                LivingEntity lockedTarget = resolveValidTarget(world, session.lockedTargetUuid);
                session.simulator.tick(
                        world, player, session.mode, session.modeElapsedTicks,
                        session.arrayCenter, List.of(), lockedTarget, session.controlDist,
                        yawDelta, pitchDelta, sword.stack(), sword.data().realm(),
                        session.r, session.g, session.b
                );
                int specialCost = session.simulator.pollSpecialSpiritCost();
                if (specialCost > 0) {
                    consumeSpiritResolved(player, sword, computeCost(specialCost, sword.data()));
                }
                if (session.elapsedTicks % 2 == 0) {
                    session.simulator.broadcastSnapshot(world, player);
                }
            } else if (session.mode == SyncMyriadSwordsPayload.MODE_GIANT_SWORD) {
                tickGiantSwordMode(world, player, session, sword);
            }

            session.prevYaw = player.getYaw();
            session.prevPitch = player.getPitch();

            if (needBroadcast) {
                broadcastState(player, session);
            }
        }
    }

    /**
     * 收集剑阵范围内（半径 10 格）的敌对生物，每只生物最多分配 3 把插地剑离地穿刺。
     */
    private static List<LivingEntity> collectArrayTargets(ServerWorld world, ServerPlayerEntity player, MyriadSession session) {
        Vec3d center = session.arrayCenter;
        Box box = new Box(center.x - ARRAY_RADIUS, center.y - 3.0, center.z - ARRAY_RADIUS,
                center.x + ARRAY_RADIUS, center.y + 6.0, center.z + ARRAY_RADIUS);
        List<LivingEntity> hostiles = world.getEntitiesByClass(LivingEntity.class, box, e -> isValidTarget(e, player, session.hostileOnly));
        hostiles.sort(Comparator.comparingDouble(e -> e.squaredDistanceTo(center)));
        int maxTargets = Math.min(BLADE_COUNT / 3, hostiles.size());
        List<LivingEntity> chosen = hostiles.subList(0, maxTargets);
        int[] ids = new int[maxTargets];
        for (int i = 0; i < maxTargets; i++) {
            ids[i] = chosen.get(i).getId();
        }
        session.lastArrayTargetIds = ids;
        return chosen;
    }

    /**
     * 飞剑群模式：准星自动锁敌（含 20% 迟滞防抖）与强制锁定状态维护（实际伤害由 64 把真剑碰撞目标结算）。
     * 非强制锁定时，若准星附近没有下一个新目标，则保留上一个锁定目标直至其死亡或超出锁定保留距离，防止轻易拉脱。
     */
    private static boolean updateSwarmLock(ServerWorld world, ServerPlayerEntity player, MyriadSession session) {
        boolean changed = false;
        LivingEntity currentTarget = resolveValidTarget(world, session.lockedTargetUuid);

        if (session.forceLocked) {
            if (currentTarget == null || currentTarget.squaredDistanceTo(player) > SWARM_LOCK_KEEP_RANGE * SWARM_LOCK_KEEP_RANGE) {
                session.forceLocked = false;
                session.lockedTargetUuid = null;
                session.lockedTargetEntityId = -1;
                changed = true;
            }
        } else {
            // 若当前锁定目标已失效或超出锁定保留距离，先清理旧锁
            if (currentTarget == null || currentTarget.squaredDistanceTo(player) > SWARM_LOCK_KEEP_RANGE * SWARM_LOCK_KEEP_RANGE) {
                if (session.lockedTargetUuid != null) {
                    session.lockedTargetUuid = null;
                    session.lockedTargetEntityId = -1;
                    changed = true;
                }
                currentTarget = null;
            }

            if (session.elapsedTicks % 2 == 0) {
                LivingEntity best = findCrosshairTarget(world, player, currentTarget, session.hostileOnly);
                // 仅当准星找到新的可锁定目标时才切换；若无新目标则保留上一个锁定目标，防止轻易拉脱
                if (best != null && !best.getUuid().equals(session.lockedTargetUuid)) {
                    session.lockedTargetUuid = best.getUuid();
                    session.lockedTargetEntityId = best.getId();
                    changed = true;
                }
            }
        }
        return changed;
    }

    /**
     * 巨剑模式：玩家快速朝任意方向拖动视角时，巨剑立即沿拖动方向发动大范围定向斩击（横斩/纵劈/斜斩皆可）。
     */
    private static void tickGiantSwordMode(ServerWorld world, ServerPlayerEntity player, MyriadSession session, ResolvedSword sword) {
        long now = world.getTime();
        Vec3d eyePos = player.getEyePos();
        Vec3d look = player.getRotationVec(1.0f).normalize();
        Vec3d right = look.crossProduct(new Vec3d(0.0, 1.0, 0.0));
        if (right.lengthSquared() < 1.0e-4) {
            float yawRad = player.getYaw() * MathHelper.RADIANS_PER_DEGREE;
            right = new Vec3d(-MathHelper.cos(yawRad), 0.0, -MathHelper.sin(yawRad));
        } else {
            right = right.normalize();
        }
        Vec3d up = right.crossProduct(look).normalize();

        // 1. 监听玩家视角快速拖动方向以触发巨剑定向斩击
        float dyaw = MathHelper.wrapDegrees(player.getYaw() - session.prevYaw);
        float dpitch = player.getPitch() - session.prevPitch;
        float instSpeed = MathHelper.sqrt(dyaw * dyaw + dpitch * dpitch);
        if (instSpeed >= 3.8f) {
            session.giantSwipeYawAccum = session.giantSwipeYawAccum * 0.55f + dyaw;
            session.giantSwipePitchAccum = session.giantSwipePitchAccum * 0.55f + dpitch;
        } else {
            session.giantSwipeYawAccum *= 0.45f;
            session.giantSwipePitchAccum *= 0.45f;
        }

        float swipeMag = MathHelper.sqrt(
                session.giantSwipeYawAccum * session.giantSwipeYawAccum
                        + session.giantSwipePitchAccum * session.giantSwipePitchAccum
        );
        if (session.giantSlashTicksLeft <= 0 && now >= session.giantSlashCooldownUntil
                && (instSpeed >= 13.0f || swipeMag >= 17.5f)) {
            Vec3d dragDir = right.multiply(session.giantSwipeYawAccum).add(up.multiply(-session.giantSwipePitchAccum));
            if (dragDir.lengthSquared() > 1.0e-4) {
                session.giantSlashDir = dragDir.normalize();
                session.giantSlashOrigin = eyePos.add(look.multiply(session.controlDist));
                session.giantSlashForward = look;
                session.giantSlashSeq++;
                session.giantSlashTicksLeft = 6;
                session.giantSlashCooldownUntil = now + 11L; // 0.55s 斩击间隔
                session.giantSwipeYawAccum = 0.0f;
                session.giantSwipePitchAccum = 0.0f;
                session.lastHitTick.clear();

                // 消耗少量灵力并立即同步给客户端驱动定向巨剑挥斩动作
                consumeSpiritResolved(player, sword, computeCost(8, sword.data()));
                broadcastState(player, session);

                Vec3d sPos = session.giantSlashOrigin;
                float sweepPitch = 0.88f + world.getRandom().nextFloat() * 0.16f;
                world.playSound(null, sPos.x, sPos.y, sPos.z,
                        ModSounds.MYRIAD_GIANT_SWEEP, SoundCategory.PLAYERS, 1.25f, sweepPitch);
                world.playSound(null, sPos.x, sPos.y, sPos.z,
                        ModSounds.MYRIAD_WHOOSH_LIGHT, SoundCategory.PLAYERS, 0.75f, 0.72f);
                world.playSound(null, player.getX(), player.getEyeY(), player.getZ(),
                        ModSounds.MYRIAD_GIANT_SWEEP, SoundCategory.PLAYERS, 0.65f, sweepPitch);
            }
        }

        // 2. 正在执行定向巨剑斩击弧面扫描结算（6 ticks 覆盖约 140° 巨型扇面，全长 ~20 格）
        if (session.giantSlashTicksLeft > 0) {
            int stepIdx = 6 - session.giantSlashTicksLeft; // 0..5
            session.giantSlashTicksLeft--;

            double frac0 = stepIdx / 6.0;
            double frac1 = (stepIdx + 1) / 6.0;
            Vec3d pivot = session.giantSlashOrigin.subtract(session.giantSlashForward.multiply(2.8));
            Vec3d sDir = session.giantSlashDir;
            Vec3d sFwd = session.giantSlashForward;

            Box scanBox = new Box(session.giantSlashOrigin, session.giantSlashOrigin).expand(16.0);
            List<LivingEntity> candidates = world.getEntitiesByClass(
                    LivingEntity.class,
                    scanBox,
                    e -> isValidTarget(e, player, session.hostileOnly)
            );

            if (!candidates.isEmpty()) {
                float damage = (float) (15.5 + sword.data().realm() * 4.8);
                boolean hitAny = false;

                FiveElementsManager.setExternalStrikeContext(sword.stack());
                try {
                    for (LivingEntity target : candidates) {
                        if (session.lastHitTick.containsKey(target.getUuid())) {
                            continue;
                        }
                        Vec3d targetCenter = target.getBoundingBox().getCenter();
                        double hitRadius = 3.1 + target.getWidth() * 0.5;
                        double hitRadiusSq = hitRadius * hitRadius;

                        boolean touched = false;
                        for (int s = 0; s <= 4; s++) {
                            double u = MathHelper.lerp(s / 4.0, frac0, frac1);
                            // 沿拖动方向从 -65° 猛劈至 +75°
                            double ang = MathHelper.lerp(u, -1.13, 1.31);
                            Vec3d bladeDir = sFwd.multiply(Math.cos(ang)).add(sDir.multiply(Math.sin(ang))).normalize();
                            Vec3d segA = pivot.subtract(bladeDir.multiply(4.0));
                            Vec3d segB = pivot.add(bladeDir.multiply(15.5));
                            if (distanceSqPointToSegment(targetCenter, segA, segB) <= hitRadiusSq) {
                                touched = true;
                                break;
                            }
                        }
                        if (!touched) {
                            continue;
                        }

                        session.lastHitTick.put(target.getUuid(), now);
                        target.hurtTime = 0;
                        target.timeUntilRegen = 0;
                        if (target.damage(world.getDamageSources().playerAttack(player), damage)) {
                            hitAny = true;
                            target.addVelocity(sDir.x * 0.95, Math.max(0.22, sDir.y * 0.55 + 0.22), sDir.z * 0.95);
                            target.velocityModified = true;
                            broadcastVfx(world, GuardianVfxPayload.KIND_ARMOR_BREAKER,
                                    session.giantSlashOrigin, targetCenter, session.r, session.g, session.b, 1.45f);
                        }
                    }
                } finally {
                    FiveElementsManager.clearExternalStrikeContext();
                }

                if (hitAny) {
                    world.playSound(null, session.giantSlashOrigin.x, session.giantSlashOrigin.y, session.giantSlashOrigin.z,
                            ModSounds.MYRIAD_IMPACT_STAB, SoundCategory.PLAYERS, 0.95f, 0.85f);
                    world.playSound(null, session.giantSlashOrigin.x, session.giantSlashOrigin.y, session.giantSlashOrigin.z,
                            ModSounds.MYRIAD_SLASH_HIT, SoundCategory.PLAYERS, 0.85f, 0.90f);
                }
            }
        }
    }

    private static LivingEntity findCrosshairTarget(ServerWorld world, ServerPlayerEntity player, LivingEntity current, boolean hostileOnly) {
        Vec3d eye = player.getEyePos();
        Vec3d look = player.getRotationVec(1.0f).normalize();
        Box box = player.getBoundingBox().expand(SWARM_LOCK_RANGE);
        List<LivingEntity> candidates = world.getEntitiesByClass(LivingEntity.class, box, e -> isValidTarget(e, player, hostileOnly));

        double maxAngleCos = Math.cos(Math.toRadians(22.0));
        LivingEntity best = null;
        double bestAngle = Double.MAX_VALUE;
        double currentAngle = Double.MAX_VALUE;

        for (LivingEntity e : candidates) {
            Vec3d toTarget = e.getBoundingBox().getCenter().subtract(eye);
            double distSq = toTarget.lengthSquared();
            if (distSq > SWARM_LOCK_RANGE * SWARM_LOCK_RANGE || distSq < 0.25) {
                continue;
            }
            Vec3d dir = toTarget.normalize();
            double dot = MathHelper.clamp(look.dotProduct(dir), -1.0, 1.0);
            if (dot < maxAngleCos) {
                continue;
            }
            double angle = Math.acos(dot);
            if (e == current) {
                currentAngle = angle;
            }
            if (angle < bestAngle) {
                bestAngle = angle;
                best = e;
            }
        }

        // 20% 迟滞防抖：仅当新目标明显更靠近准星时才切换锁定
        if (current != null && current.isAlive() && currentAngle < Double.MAX_VALUE) {
            if (best == null || best == current || bestAngle >= currentAngle * 0.80) {
                return current;
            }
        }
        return best;
    }

    private static LivingEntity resolveValidTarget(ServerWorld world, UUID uuid) {
        if (uuid == null) {
            return null;
        }
        Entity e = world.getEntity(uuid);
        return (e instanceof LivingEntity living && living.isAlive()) ? living : null;
    }

    private static boolean isValidTarget(LivingEntity e, ServerPlayerEntity owner, boolean hostileOnly) {
        if (!e.isAlive() || e == owner || e.isSpectator() || e.isTeammate(owner) || e instanceof ArmorStandEntity) {
            return false;
        }
        if (e instanceof TameableEntity tame && tame.isTamed() && owner.getUuid().equals(tame.getOwnerUuid())) {
            return false;
        }
        if (!hostileOnly) {
            return true;
        }
        if (e instanceof HostileEntity) {
            return true;
        }
        return e instanceof MobEntity mob && mob.getTarget() == owner;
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

    private static void broadcastState(ServerPlayerEntity player, MyriadSession session) {
        boolean hasFlight = false;
        String elemId = "";
        boolean elemActive = false;
        ResolvedSword resolved = findSwordById(player, session);
        if (resolved != null && resolved.data() != null) {
            hasFlight = resolved.data().arts().contains(SwordArt.SWORD_FLIGHT.getId());
            SwordArt elem = SwordArt.getSwordElement(resolved.data());
            if (elem != null) {
                elemId = elem.getId();
                elemActive = resolved.data().elementActive();
            }
        }
        SyncMyriadSwordsPayload payload = new SyncMyriadSwordsPayload(
                player.getId(),
                session.mode,
                session.arrayCenter.x,
                session.arrayCenter.y,
                session.arrayCenter.z,
                session.lockedTargetEntityId,
                session.forceLocked,
                session.controlDist,
                session.swordItemRawId,
                session.r, session.g, session.b,
                session.lastArrayTargetIds,
                hasFlight,
                elemId,
                elemActive,
                session.giantSlashSeq,
                (float) session.giantSlashDir.x,
                (float) session.giantSlashDir.y,
                (float) session.giantSlashDir.z,
                session.hostileOnly
        );
        ServerWorld world = player.getServerWorld();
        for (ServerPlayerEntity viewer : world.getPlayers()) {
            if (viewer.squaredDistanceTo(player) <= 128.0 * 128.0) {
                ServerPlayNetworking.send(viewer, payload);
            }
        }
    }

    private static void broadcastInactive(ServerPlayerEntity player) {
        SyncMyriadSwordsPayload payload = new SyncMyriadSwordsPayload(
                player.getId(), SyncMyriadSwordsPayload.MODE_INACTIVE,
                0, 0, 0, -1, false, 8.5f, 0, 0.6f, 0.9f, 1.0f, new int[0],
                false, "", false, 0, 0.0f, 0.0f, 0.0f, true
        );
        ServerWorld world = player.getServerWorld();
        for (ServerPlayerEntity viewer : world.getPlayers()) {
            if (viewer.squaredDistanceTo(player) <= 160.0 * 160.0) {
                ServerPlayNetworking.send(viewer, payload);
            }
        }
    }

    private static void broadcastVfx(ServerWorld world, int kind, Vec3d from, Vec3d to, float r, float g, float b, float scale) {
        GuardianVfxPayload payload = new GuardianVfxPayload(
                kind, from.x, from.y, from.z, to.x, to.y, to.z, r, g, b, scale
        );
        for (ServerPlayerEntity viewer : world.getPlayers()) {
            if (viewer.squaredDistanceTo(to) <= 96.0 * 96.0) {
                ServerPlayNetworking.send(viewer, payload);
            }
        }
    }

    private static float[] resolveColor(SwordNurtureData data) {
        if (data != null && data.elementActive()) {
            SwordArt elem = SwordArt.getSwordElement(data);
            if (elem != null) {
                return switch (elem) {
                    case ELEMENT_METAL -> new float[]{1.00f, 0.86f, 0.24f};
                    case ELEMENT_WOOD -> new float[]{0.28f, 0.96f, 0.48f};
                    case ELEMENT_WATER -> new float[]{0.34f, 0.88f, 1.00f};
                    case ELEMENT_FIRE -> new float[]{1.00f, 0.40f, 0.16f};
                    case ELEMENT_EARTH -> new float[]{0.94f, 0.72f, 0.30f};
                    default -> new float[]{0.56f, 0.92f, 1.00f};
                };
            }
        }
        return new float[]{0.56f, 0.92f, 1.00f};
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

    private static boolean isSameSwordId(ItemStack stack, UUID swordId) {
        if (stack.isEmpty() || swordId == null) return false;
        SwordNurtureData d = stack.get(ModComponents.SWORD_DATA);
        return d != null && swordId.equals(d.swordId());
    }

    private static ResolvedSword resolveBestMyriadSword(ServerPlayerEntity player) {
        String artId = SwordArt.MYRIAD_SWORDS.getId();
        ItemStack mainHand = player.getMainHandStack();
        SwordNurtureData mainData = SwordCombatHelper.getActiveOwnedData(player, mainHand);
        if (mainData != null && mainData.arts().contains(artId)) {
            return new ResolvedSword(mainHand, mainData, SwordSource.MAIN_HAND, -1, null, null);
        }

        AutoAttackSwordEntity patrol = SwordPatrolManager.getActivePatrolEntity(player);
        if (patrol != null) {
            ItemStack ps = patrol.getHostedSword();
            SwordNurtureData pd = SwordCombatHelper.getActiveOwnedData(player, ps);
            if (pd != null && pd.arts().contains(artId)) {
                return new ResolvedSword(ps, pd, SwordSource.PATROL, -1, patrol, null);
            }
        }

        if (player.getVehicle() instanceof SwordMountEntity mount) {
            ItemStack ms = mount.getHostedSword();
            SwordNurtureData md = SwordCombatHelper.getActiveOwnedData(player, ms);
            if (md != null && md.arts().contains(artId)) {
                return new ResolvedSword(ms, md, SwordSource.MOUNT, -1, null, mount);
            }
        }

        PlayerInventory inv = player.getInventory();
        int bestSlot = -1;
        SwordNurtureData bestData = null;
        for (int i = 0; i < inv.size(); i++) {
            if (i == inv.selectedSlot) continue;
            ItemStack s = inv.getStack(i);
            SwordNurtureData d = SwordCombatHelper.getActiveOwnedData(player, s);
            if (d == null || !d.arts().contains(artId)) continue;
            if (bestData == null || d.realm() > bestData.realm()
                    || (d.realm() == bestData.realm() && d.spiritEnergy() > bestData.spiritEnergy())) {
                bestSlot = i;
                bestData = d;
            }
        }
        return bestSlot >= 0 ? new ResolvedSword(inv.getStack(bestSlot), bestData, SwordSource.INVENTORY, bestSlot, null, null) : null;
    }

    private static void returnSessionSwords(ServerPlayerEntity player, MyriadSession session, boolean allowResumePatrol) {
        ItemStack hosted = session.takeHostedSword();
        if (!hosted.isEmpty()) {
            if (allowResumePatrol && session.wasPatrolBeforeMyriad) {
                SwordPatrolManager.resumePatrolFromVoidWalk(player, hosted);
            } else {
                giveSwordSilently(player, hosted);
            }
        }
        ItemStack suspended = session.takeSuspendedPatrol();
        if (!suspended.isEmpty()) {
            if (allowResumePatrol) {
                SwordPatrolManager.resumePatrolFromVoidWalk(player, suspended);
            } else {
                SwordPatrolManager.returnSuspendedPatrol(player, suspended);
            }
        }
    }

    private static void giveSwordSilently(ServerPlayerEntity player, ItemStack stack) {
        if (player == null || stack == null || stack.isEmpty()) {
            return;
        }
        ItemStack copy = stack.copy();
        if (player.getMainHandStack().isEmpty()) {
            player.setStackInHand(Hand.MAIN_HAND, copy);
            SwordCombatHelper.updatePlayerAttributes(player, player.getMainHandStack());
        } else if (!player.getInventory().insertStack(copy)) {
            player.dropItem(copy, false, true);
        }
    }

    private static ResolvedSword findSwordById(ServerPlayerEntity player, MyriadSession session) {
        if (session == null || session.swordId == null) return null;
        if (!session.hostedSword.isEmpty() && isSameSwordId(session.hostedSword, session.swordId)) {
            SwordNurtureData d = SwordCombatHelper.getActiveOwnedData(player, session.hostedSword);
            if (d != null) return new ResolvedSword(session.hostedSword, d, SwordSource.HOSTED, -1, null, null);
        }
        if (player.getVehicle() instanceof SwordMountEntity mount) {
            ItemStack ms = mount.getHostedSword();
            SwordNurtureData mountData = SwordCombatHelper.getActiveOwnedData(player, ms);
            if (mountData != null && session.swordId.equals(mountData.swordId())) {
                return new ResolvedSword(ms, mountData, SwordSource.MOUNT, -1, null, mount);
            }
        }
        if (!session.suspendedPatrolSword.isEmpty() && isSameSwordId(session.suspendedPatrolSword, session.swordId)) {
            SwordNurtureData d = SwordCombatHelper.getActiveOwnedData(player, session.suspendedPatrolSword);
            if (d != null) return new ResolvedSword(session.suspendedPatrolSword, d, SwordSource.SUSPENDED_PATROL, -1, null, null);
        }
        ItemStack main = player.getMainHandStack();
        SwordNurtureData md = SwordCombatHelper.getActiveOwnedData(player, main);
        if (md != null && session.swordId.equals(md.swordId())) {
            return new ResolvedSword(main, md, SwordSource.MAIN_HAND, -1, null, null);
        }
        PlayerInventory inv = player.getInventory();
        for (int i = 0; i < inv.size(); i++) {
            ItemStack s = inv.getStack(i);
            SwordNurtureData d = SwordCombatHelper.getActiveOwnedData(player, s);
            if (d != null && session.swordId.equals(d.swordId())) {
                return new ResolvedSword(s, d, SwordSource.INVENTORY, i, null, null);
            }
        }
        return null;
    }

    private static void consumeSpiritResolved(ServerPlayerEntity player, ResolvedSword resolved, int cost) {
        if (resolved == null || cost <= 0) return;
        SwordNurtureData updated = resolved.data().withAddedSpiritEnergy(-cost);
        switch (resolved.source()) {
            case HOSTED, SUSPENDED_PATROL -> resolved.stack().set(ModComponents.SWORD_DATA, updated);
            case MAIN_HAND -> {
                ItemStack main = player.getMainHandStack();
                main.set(ModComponents.SWORD_DATA, updated);
                SwordCombatHelper.updatePlayerAttributes(player, main);
            }
            case MOUNT -> {
                ItemStack hosted = resolved.mount().getHostedSword();
                hosted.set(ModComponents.SWORD_DATA, updated);
                resolved.mount().setSwordStack(hosted);
                resolved.mount().refreshElementResonance();
            }
            case INVENTORY -> {
                player.getInventory().getStack(resolved.invSlot()).set(ModComponents.SWORD_DATA, updated);
                player.getInventory().markDirty();
            }
            case PATROL -> {
                resolved.patrol().getHostedSword().set(ModComponents.SWORD_DATA, updated);
                resolved.patrol().syncHostedVisualsPublic();
            }
        }
    }

    private enum SwordSource {
        HOSTED, MAIN_HAND, PATROL, MOUNT, INVENTORY, SUSPENDED_PATROL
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

    private static final class MyriadSession {
        final RegistryKey<World> worldKey;
        final UUID swordId;
        ItemStack hostedSword;
        final boolean wasPatrolBeforeMyriad;
        final int swordItemRawId;
        float r, g, b;
        Vec3d arrayCenter;
        ItemStack suspendedPatrolSword;

        int mode = SyncMyriadSwordsPayload.MODE_ARRAY;
        boolean hostileOnly = true;
        UUID lockedTargetUuid = null;
        int lockedTargetEntityId = -1;
        boolean forceLocked = false;
        float controlDist = 8.5f;
        float clientAngularSpeedDeg = 0.0f;
        float prevYaw = 0.0f;
        float prevPitch = 0.0f;
        Vec3d prevGiantHilt = null;
        Vec3d prevGiantTip = null;
        float giantSwipeYawAccum = 0.0f;
        float giantSwipePitchAccum = 0.0f;
        int giantSlashSeq = 0;
        int giantSlashTicksLeft = 0;
        long giantSlashCooldownUntil = 0L;
        Vec3d giantSlashDir = new Vec3d(1.0, 0.0, 0.0);
        Vec3d giantSlashOrigin = Vec3d.ZERO;
        Vec3d giantSlashForward = new Vec3d(0.0, 0.0, 1.0);
        int[] lastArrayTargetIds = new int[0];
        final Map<UUID, Long> lastHitTick = new HashMap<>();
        final MyriadBladeSimulator simulator = new MyriadBladeSimulator();
        int elapsedTicks = 0;
        int modeElapsedTicks = 0;
        double drainAccumulator = 0.0;

        MyriadSession(
                RegistryKey<World> worldKey,
                UUID swordId,
                ItemStack hostedSword,
                boolean wasPatrolBeforeMyriad,
                int swordItemRawId,
                float r, float g, float b,
                Vec3d arrayCenter,
                ItemStack suspendedPatrolSword
        ) {
            this.worldKey = worldKey;
            this.swordId = swordId;
            this.hostedSword = hostedSword == null ? ItemStack.EMPTY : hostedSword;
            this.wasPatrolBeforeMyriad = wasPatrolBeforeMyriad;
            this.swordItemRawId = swordItemRawId;
            this.r = r;
            this.g = g;
            this.b = b;
            this.arrayCenter = arrayCenter;
            this.suspendedPatrolSword = suspendedPatrolSword == null ? ItemStack.EMPTY : suspendedPatrolSword;
        }

        ItemStack takeHostedSword() {
            ItemStack out = this.hostedSword;
            this.hostedSword = ItemStack.EMPTY;
            return out;
        }

        ItemStack takeSuspendedPatrol() {
            ItemStack out = this.suspendedPatrolSword;
            this.suspendedPatrolSword = ItemStack.EMPTY;
            return out;
        }
    }
}

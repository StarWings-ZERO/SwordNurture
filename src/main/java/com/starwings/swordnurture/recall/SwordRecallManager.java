package com.starwings.swordnurture.recall;

import com.starwings.swordnurture.block.entity.SwordAltarBlockEntity;
import com.starwings.swordnurture.combat.SwordArrayManager;
import com.starwings.swordnurture.combat.SwordCombatHelper;
import com.starwings.swordnurture.component.SwordArt;
import com.starwings.swordnurture.component.SwordNurtureData;
import com.starwings.swordnurture.entity.DimensionalRiftEntity;
import com.starwings.swordnurture.entity.DimensionalRiftEntity.RiftTheme;
import com.starwings.swordnurture.entity.FlyingSwordEntity;
import com.starwings.swordnurture.entity.SwordArrayEntity;
import com.starwings.swordnurture.network.SyncRecallListPayload;
import com.starwings.swordnurture.network.SyncRecallListPayload.RecallOption;
import com.starwings.swordnurture.registry.ModComponents;
import com.starwings.swordnurture.registry.ModEntities;
import com.starwings.swordnurture.registry.ModSounds;
import com.starwings.swordnurture.state.SwordAltarIndexState;
import com.starwings.swordnurture.state.SwordAltarIndexState.AltarEntry;
import com.starwings.swordnurture.state.SwordAltarIndexState.LastAltarLocation;
import com.starwings.swordnurture.state.SwordAltarIndexState.PendingFlight;
import com.starwings.swordnurture.state.SwordAltarIndexState.PendingReturn;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.RegistryKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 「剑来」「剑来·破界」与「剑归坛中」管理器：
 * <ul>
 *     <li>召剑（V）：按距离计算飞行时间与灵力消耗；领悟「剑来·破界」时，任何地点均直接撕开空间裂缝召回。</li>
 *     <li>归坛（潜行 + V）：将手中本命剑按「剑来」或「剑来·破界」原路送回上一次驻留的剑坛继续自主修炼。</li>
 *     <li>所有飞行途中的剑由 {@link SwordAltarIndexState} 持久托管，杜绝丢剑或刷剑。</li>
 * </ul>
 */
public class SwordRecallManager {
    private static final double IMMEDIATE_SPAWN_DISTANCE = 96.0;
    private static final double DISTANT_SPAWN_DISTANCE = 42.0;
    private static final int DISTANT_SPAWN_THRESHOLD_TICKS = 28;
    private static final double FLIGHT_SPEED_BLOCKS_PER_TICK = 1.5; // 30 格/秒

    private static final int CROSS_DIM_BASE_SPIRIT_COST = 60;
    private static final int RIFT_TOTAL_FLIGHT_TICKS = 14;
    private static final int RIFT_EMERGE_REMAINING_TICKS = 6;
    private static final int RIFT_RETURN_FLIGHT_TICKS = 9;

    public static void register() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            tickPendingFlights(server);
            tickPendingReturns(server);
        });

        // 断线前尽量先把还在飞来手中的剑交还玩家，防止离线失联（归坛中的剑则可继续由服务端托管完成归坛）
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            ServerPlayerEntity player = handler.player;
            SwordAltarIndexState state = SwordAltarIndexState.get(server);
            for (PendingFlight flight : state.getPendingFlightsForOwner(player.getUuid())) {
                state.removePendingFlight(flight.swordId);
                giveSwordSilentlyOnLogout(player, flight.swordStack);
            }
        });

        // 重连时若有未归鞘的飞剑，立即归还玩家
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            ServerPlayerEntity player = handler.player;
            SwordAltarIndexState state = SwordAltarIndexState.get(server);
            List<PendingFlight> pending = state.getPendingFlightsForOwner(player.getUuid());
            if (!pending.isEmpty()) {
                for (PendingFlight flight : pending) {
                    state.removePendingFlight(flight.swordId);
                    giveSwordToPlayer(player, flight.swordStack, false);
                }
                player.sendMessage(Text.literal("先前未归鞘的飞剑已循灵息回到手中。").formatted(Formatting.AQUA), true);
            }
        });

        // 飞行途中玩家死亡：原地掉落飞剑，防止丢剑
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, damageSource) -> {
            if (!(entity instanceof ServerPlayerEntity player)) {
                return;
            }
            MinecraftServer server = player.getServer();
            if (server == null) {
                return;
            }
            SwordAltarIndexState state = SwordAltarIndexState.get(server);
            for (PendingFlight flight : state.getPendingFlightsForOwner(player.getUuid())) {
                state.removePendingFlight(flight.swordId);
                player.dropItem(flight.swordStack.copy(), true, false);
            }
        });
    }

    /**
     * 单键智能切换：主手持有已领悟「剑来 / 剑来·破界」的本命剑时自动飞返剑坛；否则从剑坛召回佩剑。
     */
    public static void handleWheelAction(ServerPlayerEntity player, int action) {
        switch (action) {
            case com.starwings.swordnurture.network.RecallWheelActionPayload.ACTION_RECALL -> requestRecall(player);
            case com.starwings.swordnurture.network.RecallWheelActionPayload.ACTION_RETURN -> requestReturn(player);
            case com.starwings.swordnurture.network.RecallWheelActionPayload.ACTION_BIND_ALTAR -> bindHomeAltar(player);
            case com.starwings.swordnurture.network.RecallWheelActionPayload.ACTION_TOGGLE -> toggleRecallOrReturn(player);
            default -> {}
        }
    }

    /**
     * V 键轮盘「定坛为归」：优先绑定准星所指剑坛，否则绑定 6 格内最近的剑坛为专属主剑坛。
     */
    public static void bindHomeAltar(ServerPlayerEntity player) {
        MinecraftServer server = player.getServer();
        if (server == null) return;
        ServerWorld world = player.getServerWorld();

        BlockPos targetAltarPos = null;
        net.minecraft.util.hit.HitResult hit = player.raycast(6.0, 0.0f, false);
        if (hit instanceof net.minecraft.util.hit.BlockHitResult bhr) {
            BlockPos bp = bhr.getBlockPos();
            if (world.getBlockEntity(bp) instanceof SwordAltarBlockEntity) {
                targetAltarPos = bp.toImmutable();
            }
        }
        if (targetAltarPos == null) {
            BlockPos center = player.getBlockPos();
            double bestDistSq = Double.MAX_VALUE;
            for (BlockPos p : BlockPos.iterate(center.add(-6, -3, -6), center.add(6, 3, 6))) {
                if (world.getBlockEntity(p) instanceof SwordAltarBlockEntity) {
                    double d2 = p.getSquaredDistance(player.getPos());
                    if (d2 < bestDistSq) {
                        bestDistSq = d2;
                        targetAltarPos = p.toImmutable();
                    }
                }
            }
        }
        if (targetAltarPos == null) {
            player.sendMessage(Text.literal("附近无剑坛").formatted(Formatting.YELLOW), true);
            return;
        }

        SwordAltarIndexState state = SwordAltarIndexState.get(server);
        state.setBoundHomeAltar(player.getUuid(), world.getRegistryKey(), targetAltarPos);
        world.spawnParticles(net.minecraft.particle.ParticleTypes.END_ROD,
                targetAltarPos.getX() + 0.5, targetAltarPos.getY() + 0.7, targetAltarPos.getZ() + 0.5,
                22, 0.35, 0.3, 0.35, 0.05);
        world.playSound(null, targetAltarPos, SoundEvents.BLOCK_BEACON_ACTIVATE, SoundCategory.BLOCKS, 0.85f, 1.3f);
        player.sendMessage(Text.literal("主坛已定").formatted(Formatting.AQUA), true);
    }

    public static void toggleRecallOrReturn(ServerPlayerEntity player) {
        ItemStack mainHand = player.getMainHandStack();
        SwordNurtureData data = mainHand.isEmpty() ? null : mainHand.get(ModComponents.SWORD_DATA);
        if (data != null && data.isAwakened() && data.isOwnedBy(player)) {
            boolean hasArt = data.arts().contains(SwordArt.WORLD_BREAKER.getId())
                    || data.arts().contains(SwordArt.SWORD_COME.getId());
            if (hasArt) {
                requestReturn(player);
                return;
            }
        }
        requestRecall(player);
    }

    public static void requestRecall(ServerPlayerEntity player) {
        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }
        SwordAltarIndexState state = SwordAltarIndexState.get(server);

        if (!state.getPendingFlightsForOwner(player.getUuid()).isEmpty()
                || !state.getPendingReturnsForOwner(player.getUuid()).isEmpty()) {
            player.sendMessage(Text.literal("已有飞剑正在飞行途中，请稍候！").formatted(Formatting.AQUA), true);
            return;
        }

        ServerWorld playerWorld = player.getServerWorld();
        RegistryKey<World> playerDim = playerWorld.getRegistryKey();
        List<AltarEntry> ownerEntries = state.getEntriesForOwner(player.getUuid());
        List<GroundEntry> groundEntries = collectGroundEntries(server, player);
        List<ArrayEntry> arrayEntries = collectArrayEntries(player);

        if (ownerEntries.isEmpty() && groundEntries.isEmpty() && arrayEntries.isEmpty()) {
            player.sendMessage(Text.literal("当前没有任何你的剑留在已知剑坛、剑阵或掉落于地上。").formatted(Formatting.GRAY), true);
            return;
        }

        List<RecallSource> allSources = collectRecallSources(player, playerDim, ownerEntries, groundEntries, arrayEntries);

        // 1. 凡领悟「剑来·破界」的佩剑（含剑坛与地上掉落），无论同界还是异界、远近任何地点，均直接撕开空间裂缝召回
        List<RecallSource> worldBreakerSources = allSources.stream()
                .filter(RecallSource::hasWorldBreaker)
                .sorted(Comparator
                        .comparing((RecallSource s) -> !s.sameDim(playerDim))
                        .thenComparingDouble(s -> s.sameDim(playerDim) ? s.distSq(player) : 0.0))
                .toList();

        if (!worldBreakerSources.isEmpty()) {
            RecallAttemptResult crossResult = tryWorldBreakerSources(server, player, playerWorld, playerDim, state, worldBreakerSources);
            if (crossResult != RecallAttemptResult.NO_VALID_ENTRY) {
                return;
            }
        }

        // 2. 否则尝试同维度普通「剑来」（含剑坛与地上掉落）
        List<RecallSource> sameDimSources = allSources.stream()
                .filter(s -> s.sameDim(playerDim))
                .sorted(Comparator.comparingDouble(s -> s.distSq(player)))
                .toList();

        List<RecallSource> sameDimCallable = sameDimSources.stream()
                .filter(RecallSource::hasSwordCome)
                .toList();

        if (!sameDimCallable.isEmpty()) {
            RecallAttemptResult sameResult = trySameDimensionSources(server, player, playerWorld, playerDim, state, sameDimCallable);
            if (sameResult != RecallAttemptResult.NO_VALID_ENTRY) {
                return;
            }
        }

        // 3. 根据现有佩剑情况给出精确提示
        List<RecallSource> otherDimSources = allSources.stream()
                .filter(s -> !s.sameDim(playerDim))
                .toList();

        if (!sameDimSources.isEmpty()) {
            player.sendMessage(Text.literal("剑坛或地上的佩剑尚未领悟神通「剑来」。").formatted(Formatting.RED), true);
        } else if (!otherDimSources.isEmpty()) {
            RecallSource other = otherDimSources.get(0);
            player.sendMessage(
                    Text.literal("你的剑位于其他维度（" + formatDimensionName(other.dimensionKey()) + "），需要领悟「剑来·破界」方可跨界召唤。")
                            .formatted(Formatting.YELLOW),
                    true
            );
        } else {
            player.sendMessage(Text.literal("未能找到可召唤的佩剑。").formatted(Formatting.GRAY), true);
        }
    }

    /**
     * 服务端响应 V 键召剑轮盘查询：收集所有当前可召唤的佩剑（剑坛 + 地上掉落，最多 8 把）。
     */
    public static void sendRecallOptions(ServerPlayerEntity player) {
        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }
        SwordAltarIndexState state = SwordAltarIndexState.get(server);
        if (!state.getPendingFlightsForOwner(player.getUuid()).isEmpty()
                || !state.getPendingReturnsForOwner(player.getUuid()).isEmpty()) {
            ServerPlayNetworking.send(player, new SyncRecallListPayload(List.of()));
            return;
        }

        ServerWorld playerWorld = player.getServerWorld();
        RegistryKey<World> playerDim = playerWorld.getRegistryKey();
        List<AltarEntry> ownerEntries = state.getEntriesForOwner(player.getUuid());
        List<GroundEntry> groundEntries = collectGroundEntries(server, player);
        List<ArrayEntry> arrayEntries = collectArrayEntries(player);

        Map<UUID, RecallOptionCandidate> dedup = new LinkedHashMap<>();

        for (ArrayEntry arr : arrayEntries) {
            boolean sameDim = arr.dimensionKey().equals(playerDim);
            if (!arr.hasWorldBreaker() && !(sameDim && arr.hasSwordCome())) {
                continue;
            }
            int dist = sameDim ? (int) Math.round(Math.sqrt(player.squaredDistanceTo(arr.arrayEntity().getPos()))) : -1;
            int cost = arr.hasWorldBreaker() && !sameDim
                    ? computeCrossDimSpiritCost(arr.data())
                    : computeSameDimSpiritCost(Math.max(0, dist), arr.data());
            RecallOption opt = new RecallOption(
                    arr.swordId(),
                    arr.swordName() + "（剑阵）",
                    arr.data().realm(),
                    true,
                    arr.hasWorldBreaker(),
                    sameDim,
                    dist,
                    formatDimensionName(arr.dimensionKey()),
                    arr.data().spiritEnergy(),
                    cost
            );
            dedup.putIfAbsent(arr.swordId(), new RecallOptionCandidate(opt, sameDim ? dist : Integer.MAX_VALUE));
        }

        for (GroundEntry ground : groundEntries) {
            boolean sameDim = ground.dimensionKey().equals(playerDim);
            if (!ground.hasWorldBreaker() && !(sameDim && ground.hasSwordCome())) {
                continue;
            }
            int dist = sameDim ? (int) Math.round(Math.sqrt(player.squaredDistanceTo(ground.itemEntity().getPos()))) : -1;
            int cost = ground.hasWorldBreaker() && !sameDim
                    ? computeCrossDimSpiritCost(ground.data())
                    : computeSameDimSpiritCost(Math.max(0, dist), ground.data());
            RecallOption opt = new RecallOption(
                    ground.swordId(),
                    ground.swordName(),
                    ground.data().realm(),
                    true,
                    ground.hasWorldBreaker(),
                    sameDim,
                    dist,
                    formatDimensionName(ground.dimensionKey()),
                    ground.data().spiritEnergy(),
                    cost
            );
            dedup.putIfAbsent(ground.swordId(), new RecallOptionCandidate(opt, sameDim ? dist : Integer.MAX_VALUE));
        }

        for (AltarEntry entry : ownerEntries) {
            boolean sameDim = entry.dimensionKey.equals(playerDim);
            boolean hasCome = entry.hasSwordCome;
            boolean hasWB = entry.hasWorldBreaker;
            String swordName = entry.swordName;
            int realm = entry.realm;
            int spiritEnergy = 9999;

            ServerWorld altarWorld = server.getWorld(entry.dimensionKey);
            if (altarWorld != null && altarWorld.isChunkLoaded(entry.altarPos)) {
                if (!(altarWorld.getBlockEntity(entry.altarPos) instanceof SwordAltarBlockEntity altar) || !altar.hasSword()) {
                    state.removeAltarEntryBySwordId(entry.swordId);
                    continue;
                }
                if (altar.isAwakening() || altar.isPreparingBreakthrough() || altar.hasPendingBreakthrough()) {
                    continue;
                }
                SwordNurtureData liveData = altar.getSwordData();
                if (liveData == null || !liveData.swordId().equals(entry.swordId) || !liveData.isOwnedBy(player)) {
                    state.removeAltarEntryBySwordId(entry.swordId);
                    continue;
                }
                hasWB = liveData.arts().contains(SwordArt.WORLD_BREAKER.getId());
                hasCome = liveData.arts().contains(SwordArt.SWORD_COME.getId());
                realm = liveData.realm();
                spiritEnergy = liveData.spiritEnergy();
                swordName = altar.getStoredSword().getName().getString();
            }

            if (!hasWB && !(sameDim && hasCome)) {
                continue;
            }
            int dist = sameDim ? (int) Math.round(Math.sqrt(player.squaredDistanceTo(entry.altarPos.toCenterPos()))) : -1;
            int dummyCost = hasWB && !sameDim
                    ? CROSS_DIM_BASE_SPIRIT_COST
                    : Math.min(50, 15 + (int) Math.round(Math.max(0, dist) * 0.05));
            RecallOption opt = new RecallOption(
                    entry.swordId,
                    swordName,
                    realm,
                    false,
                    hasWB,
                    sameDim,
                    dist,
                    formatDimensionName(entry.dimensionKey),
                    spiritEnergy,
                    dummyCost
            );
            dedup.putIfAbsent(entry.swordId, new RecallOptionCandidate(opt, sameDim ? dist : Integer.MAX_VALUE));
        }

        List<RecallOption> sorted = dedup.values().stream()
                .sorted(Comparator
                        .comparing((RecallOptionCandidate c) -> !c.option().sameDimension())
                        .thenComparingInt(RecallOptionCandidate::sortDist))
                .limit(8)
                .map(RecallOptionCandidate::option)
                .toList();

        ServerPlayNetworking.send(player, new SyncRecallListPayload(sorted));
    }

    /**
     * 按指定的 {@code targetSwordId} 定向召唤某把剑（支持剑坛及地上掉落的飞剑）。
     */
    public static void recallSpecificSword(ServerPlayerEntity player, UUID targetSwordId) {
        if (targetSwordId == null) {
            toggleRecallOrReturn(player);
            return;
        }
        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }
        SwordAltarIndexState state = SwordAltarIndexState.get(server);
        if (!state.getPendingFlightsForOwner(player.getUuid()).isEmpty()
                || !state.getPendingReturnsForOwner(player.getUuid()).isEmpty()) {
            player.sendMessage(Text.literal("已有飞剑正在飞行途中，请稍候！").formatted(Formatting.AQUA), true);
            return;
        }

        ServerWorld playerWorld = player.getServerWorld();
        RegistryKey<World> playerDim = playerWorld.getRegistryKey();

        for (ArrayEntry arr : collectArrayEntries(player)) {
            if (!targetSwordId.equals(arr.swordId())) {
                continue;
            }
            boolean sameDim = arr.dimensionKey().equals(playerDim);
            if (!arr.hasWorldBreaker() && !(sameDim && arr.hasSwordCome())) {
                player.sendMessage(
                        Text.literal(sameDim ? "该阵眼佩剑尚未领悟「剑来」。" : "该阵眼佩剑位于异界，需要「剑来·破界」方可召唤。")
                                .formatted(Formatting.YELLOW),
                        true
                );
                return;
            }
            RecallSource src = RecallSource.ofArray(arr);
            if (arr.hasWorldBreaker()) {
                tryWorldBreakerSources(server, player, playerWorld, playerDim, state, List.of(src));
            } else {
                trySameDimensionSources(server, player, playerWorld, playerDim, state, List.of(src));
            }
            return;
        }

        for (GroundEntry ground : collectGroundEntries(server, player)) {
            if (!targetSwordId.equals(ground.swordId())) {
                continue;
            }
            boolean sameDim = ground.dimensionKey().equals(playerDim);
            if (!ground.hasWorldBreaker() && !(sameDim && ground.hasSwordCome())) {
                player.sendMessage(
                        Text.literal(sameDim ? "该佩剑尚未领悟「剑来」。" : "该佩剑位于异界，需要「剑来·破界」方可召唤。")
                                .formatted(Formatting.YELLOW),
                        true
                );
                return;
            }
            RecallSource src = RecallSource.ofGround(ground);
            if (ground.hasWorldBreaker()) {
                tryWorldBreakerSources(server, player, playerWorld, playerDim, state, List.of(src));
            } else {
                trySameDimensionSources(server, player, playerWorld, playerDim, state, List.of(src));
            }
            return;
        }

        for (AltarEntry entry : state.getEntriesForOwner(player.getUuid())) {
            if (!targetSwordId.equals(entry.swordId)) {
                continue;
            }
            boolean sameDim = entry.dimensionKey.equals(playerDim);
            if (!entry.hasWorldBreaker && !(sameDim && entry.hasSwordCome)) {
                player.sendMessage(
                        Text.literal(sameDim ? "该剑坛佩剑尚未领悟「剑来」。" : "该佩剑位于异界，需要「剑来·破界」方可召唤。")
                                .formatted(Formatting.YELLOW),
                        true
                );
                return;
            }
            RecallSource src = RecallSource.ofAltar(entry);
            if (entry.hasWorldBreaker) {
                tryWorldBreakerSources(server, player, playerWorld, playerDim, state, List.of(src));
            } else {
                trySameDimensionSources(server, player, playerWorld, playerDim, state, List.of(src));
            }
            return;
        }

        player.sendMessage(Text.literal("目标佩剑已不在原处。").formatted(Formatting.GRAY), true);
    }

    /**
     * 潜行 + 剑来键：让手中本命剑自行返回此前驻留过的剑坛继续修炼。
     */
    public static void requestReturn(ServerPlayerEntity player) {
        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }
        SwordAltarIndexState state = SwordAltarIndexState.get(server);

        if (!state.getPendingFlightsForOwner(player.getUuid()).isEmpty()
                || !state.getPendingReturnsForOwner(player.getUuid()).isEmpty()) {
            player.sendMessage(Text.literal("已有飞剑正在飞行途中，请稍候！").formatted(Formatting.AQUA), true);
            return;
        }

        ItemStack mainHand = player.getMainHandStack();
        SwordNurtureData data = mainHand.isEmpty() ? null : mainHand.get(ModComponents.SWORD_DATA);
        if (data == null || !data.isAwakened() || !data.isOwnedBy(player)) {
            player.sendMessage(Text.literal("请先在主手握持属于你的已启灵佩剑，再令其归坛。").formatted(Formatting.GRAY), true);
            return;
        }

        boolean hasWorldBreaker = data.arts().contains(SwordArt.WORLD_BREAKER.getId());
        boolean hasSwordCome = data.arts().contains(SwordArt.SWORD_COME.getId());
        if (!hasWorldBreaker && !hasSwordCome) {
            player.sendMessage(Text.literal("此剑尚未领悟「剑来」或「剑来·破界」，无法自行归坛。").formatted(Formatting.RED), true);
            return;
        }

        LastAltarLocation boundHome = state.getBoundHomeAltar(player.getUuid());
        LastAltarLocation home = boundHome != null ? boundHome : state.getLastAltar(data.swordId());
        if (home == null) {
            player.sendMessage(Text.literal("尚未定主坛（望向剑坛，于《养剑录》定归）").formatted(Formatting.YELLOW), true);
            return;
        }

        ServerWorld playerWorld = player.getServerWorld();
        RegistryKey<World> playerDim = playerWorld.getRegistryKey();
        boolean sameDim = home.dimensionKey().equals(playerDim);

        if (!sameDim && !hasWorldBreaker) {
            player.sendMessage(
                    Text.literal("原剑坛位于其他维度（" + formatDimensionName(home.dimensionKey()) + "），需要领悟「剑来·破界」方可跨界归坛。")
                            .formatted(Formatting.YELLOW),
                    true
            );
            return;
        }

        ServerWorld altarWorld = server.getWorld(home.dimensionKey());
        if (altarWorld == null || !(altarWorld.getBlockEntity(home.altarPos()) instanceof SwordAltarBlockEntity altar)) {
            if (boundHome != null) {
                state.removeBoundHomeAltar(player.getUuid());
            } else {
                state.removeLastAltar(data.swordId());
            }
            player.sendMessage(Text.literal("主剑坛已损毁或不存在，请重新用 V 键轮盘「定坛为归」。").formatted(Formatting.RED), true);
            return;
        }

        if (altar.hasSword() || altar.isAwakening() || altar.isPreparingBreakthrough() || altar.hasPendingBreakthrough()) {
            player.sendMessage(Text.literal("原剑坛上已有佩剑或正在仪式中，暂无法归坛！").formatted(Formatting.GOLD), true);
            return;
        }

        // 全部校验通过：取下主手佩剑、清除玩家灵威加成，启程飞返剑坛
        ItemStack returningSword = mainHand.copy();
        player.setStackInHand(Hand.MAIN_HAND, ItemStack.EMPTY);
        SwordCombatHelper.updatePlayerAttributes(player, ItemStack.EMPTY);

        Vec3d startPos = player.getPos().add(0.0, player.getStandingEyeHeight() * 0.72, 0.0);

        if (hasWorldBreaker) {
            RiftTheme theme = RiftTheme.resolve(playerDim, home.dimensionKey());
            DimensionalRiftEntity rift = spawnRiftAtPlayerRight(player, theme);
            Vec3d riftBasePos = rift.getPos();
            Vec3d riftCenterPos = riftBasePos.add(0.0, 1.40, 0.0);

            playerWorld.playSound(null, riftBasePos.x, riftBasePos.y + 1.4, riftBasePos.z,
                    SoundEvents.BLOCK_GLASS_BREAK, SoundCategory.PLAYERS, 0.55f, 0.55f);
            playerWorld.playSound(null, riftBasePos.x, riftBasePos.y + 1.4, riftBasePos.z,
                    SoundEvents.BLOCK_BEACON_ACTIVATE, SoundCategory.PLAYERS, 0.85f, 1.35f);
            playerWorld.playSound(null, player.getX(), player.getY(), player.getZ(),
                    ModSounds.SWORD_CALL, SoundCategory.PLAYERS, 0.75f, 1.15f);

            PendingReturn pendingReturn = new PendingReturn(
                    data.swordId(),
                    player.getUuid(),
                    home.dimensionKey(),
                    home.altarPos(),
                    returningSword,
                    RIFT_RETURN_FLIGHT_TICKS,
                    RIFT_RETURN_FLIGHT_TICKS,
                    true
            );
            state.addPendingReturn(pendingReturn);

            spawnReturnSwordEntity(playerWorld, data.swordId(), returningSword, startPos, riftCenterPos, RIFT_RETURN_FLIGHT_TICKS, 0.55);

            String destDesc = sameDim ? "剑坛" : formatDimensionName(home.dimensionKey()) + "剑坛";
            player.sendMessage(
                    Text.literal("「剑归·破界！」" + returningSword.getName().getString() + " 已遁入右前方裂隙返回" + destDesc + "。")
                            .formatted(Formatting.LIGHT_PURPLE),
                    true
            );
        } else {
            double dist = Math.sqrt(player.squaredDistanceTo(home.altarPos().toCenterPos()));
            int totalTicks = MathHelper.clamp((int) Math.round(dist / FLIGHT_SPEED_BLOCKS_PER_TICK), 16, 120);

            PendingReturn pendingReturn = new PendingReturn(
                    data.swordId(),
                    player.getUuid(),
                    home.dimensionKey(),
                    home.altarPos(),
                    returningSword,
                    totalTicks,
                    totalTicks,
                    false
            );
            state.addPendingReturn(pendingReturn);

            playerWorld.playSound(null, player.getX(), player.getY(), player.getZ(),
                    ModSounds.SWORD_CALL, SoundCategory.PLAYERS, 0.75f, 1.15f);

            if (dist <= IMMEDIATE_SPAWN_DISTANCE) {
                Vec3d altarTarget = Vec3d.ofCenter(home.altarPos()).add(0.0, 0.35, 0.0);
                spawnReturnSwordEntity(playerWorld, data.swordId(), returningSword, startPos, altarTarget, totalTicks, 0.35);
            } else {
                Vec3d altarCenter = Vec3d.ofCenter(home.altarPos());
                Vec3d dir = altarCenter.subtract(startPos);
                Vec3d horizDir = new Vec3d(dir.x, 0.0, dir.z);
                horizDir = horizDir.lengthSquared() < 1.0e-4 ? new Vec3d(1.0, 0.0, 0.0) : horizDir.normalize();
                Vec3d skyExit = startPos.add(horizDir.multiply(DISTANT_SPAWN_DISTANCE)).add(0.0, 10.0, 0.0);
                spawnReturnSwordEntity(playerWorld, data.swordId(), returningSword, startPos, skyExit, DISTANT_SPAWN_THRESHOLD_TICKS, FLIGHT_SPEED_BLOCKS_PER_TICK);
            }

            double seconds = totalTicks / 20.0;
            player.sendMessage(
                    Text.literal(String.format("「剑归！」%s 正飞返 %.0f 格外的剑坛（约 %.1f 秒）",
                            returningSword.getName().getString(), dist, seconds))
                            .formatted(Formatting.AQUA),
                    true
            );
        }
    }

    private enum RecallAttemptResult {
        STARTED,
        BLOCKED,
        NO_VALID_ENTRY
    }

    private static RecallAttemptResult trySameDimensionSources(
            MinecraftServer server,
            ServerPlayerEntity player,
            ServerWorld playerWorld,
            RegistryKey<World> playerDim,
            SwordAltarIndexState state,
            List<RecallSource> candidates
    ) {
        for (RecallSource src : candidates) {
            if (src.array != null) {
                SwordArrayEntity arrayEntity = src.array.arrayEntity();
                if (arrayEntity.isRemoved() || arrayEntity.isReturnedHandled() || arrayEntity.getSwordStack().isEmpty()) {
                    continue;
                }
                SwordNurtureData currentData = arrayEntity.getSwordStack().get(ModComponents.SWORD_DATA);
                if (currentData == null || !currentData.isAwakened() || !currentData.isOwnedBy(player)
                        || !currentData.arts().contains(SwordArt.SWORD_COME.getId())) {
                    continue;
                }
                Vec3d arrayPos = arrayEntity.getPos().add(0.0, 0.7, 0.0);
                BlockPos blockPos = arrayEntity.getBlockPos();
                double dist = Math.sqrt(player.squaredDistanceTo(arrayPos));
                int cost = computeSameDimSpiritCost(dist, currentData);
                if (currentData.spiritEnergy() < cost) {
                    player.sendMessage(
                            Text.literal("剑身灵力不足（需要 " + cost + "，当前 " + currentData.spiritEnergy() + "），无法御剑而来。")
                                    .formatted(Formatting.RED),
                            true
                    );
                    return RecallAttemptResult.BLOCKED;
                }
                ItemStack recalledSword = SwordArrayManager.extractSwordForRecall(player, arrayEntity);
                if (recalledSword.isEmpty()) {
                    continue;
                }
                SwordNurtureData updatedData = currentData.withAddedSpiritEnergy(-cost);
                recalledSword.set(ModComponents.SWORD_DATA, updatedData);
                startDirectRecall(player, playerWorld, playerDim, state, blockPos, arrayPos, true, recalledSword, updatedData, dist, cost);
                return RecallAttemptResult.STARTED;
            }

            if (src.ground != null) {
                ItemEntity itemEntity = src.ground.itemEntity();
                if (itemEntity.isRemoved() || !itemEntity.isAlive() || itemEntity.getStack().isEmpty()) {
                    continue;
                }
                SwordNurtureData currentData = itemEntity.getStack().get(ModComponents.SWORD_DATA);
                if (currentData == null || !currentData.isAwakened() || !currentData.isOwnedBy(player)
                        || !currentData.arts().contains(SwordArt.SWORD_COME.getId())) {
                    continue;
                }
                Vec3d groundPos = itemEntity.getPos();
                double dist = Math.sqrt(player.squaredDistanceTo(groundPos));
                int cost = computeSameDimSpiritCost(dist, currentData);
                if (currentData.spiritEnergy() < cost) {
                    player.sendMessage(
                            Text.literal("剑身灵力不足（需要 " + cost + "，当前 " + currentData.spiritEnergy() + "），无法御剑而来。")
                                    .formatted(Formatting.RED),
                            true
                    );
                    return RecallAttemptResult.BLOCKED;
                }
                ItemStack recalledSword = itemEntity.getStack().split(1);
                if (itemEntity.getStack().isEmpty()) {
                    itemEntity.discard();
                }
                SwordNurtureData updatedData = currentData.withAddedSpiritEnergy(-cost);
                recalledSword.set(ModComponents.SWORD_DATA, updatedData);
                startDirectRecall(player, playerWorld, playerDim, state, itemEntity.getBlockPos(), groundPos, true, recalledSword, updatedData, dist, cost);
                return RecallAttemptResult.STARTED;
            }

            AltarEntry entry = src.altar;
            if (!(playerWorld.getBlockEntity(entry.altarPos) instanceof SwordAltarBlockEntity altar)) {
                state.removeAltarEntryBySwordId(entry.swordId);
                continue;
            }
            if (!altar.hasSword()) {
                state.removeAltarEntryBySwordId(entry.swordId);
                continue;
            }

            SwordNurtureData currentData = altar.getSwordData();
            if (currentData == null || !currentData.swordId().equals(entry.swordId) || !currentData.isOwnedBy(player)) {
                state.removeAltarEntryBySwordId(entry.swordId);
                continue;
            }

            if (altar.isAwakening() || altar.isPreparingBreakthrough() || altar.hasPendingBreakthrough()) {
                player.sendMessage(Text.literal("剑坛正在启灵或突破仪式中，暂不可召回佩剑。").formatted(Formatting.GOLD), true);
                return RecallAttemptResult.BLOCKED;
            }

            altar.applyOfflineCultivationCatchUp(playerWorld);
            currentData = altar.getSwordData();
            if (currentData == null || !currentData.arts().contains(SwordArt.SWORD_COME.getId())) {
                state.removeAltarEntryBySwordId(entry.swordId);
                continue;
            }

            Vec3d altarCenter = entry.altarPos.toCenterPos();
            double dist = Math.sqrt(player.squaredDistanceTo(altarCenter));
            int cost = computeSameDimSpiritCost(dist, currentData);
            if (currentData.spiritEnergy() < cost) {
                player.sendMessage(
                        Text.literal("剑身灵力不足（需要 " + cost + "，当前 " + currentData.spiritEnergy() + "），无法御剑而来。")
                                .formatted(Formatting.RED),
                        true
                );
                return RecallAttemptResult.BLOCKED;
            }

            ItemStack recalledSword = altar.takeSword();
            SwordNurtureData updatedData = currentData.withAddedSpiritEnergy(-cost);
            recalledSword.set(ModComponents.SWORD_DATA, updatedData);
            startDirectRecall(player, playerWorld, playerDim, state, entry.altarPos, altarCenter, false, recalledSword, updatedData, dist, cost);
            return RecallAttemptResult.STARTED;
        }
        return RecallAttemptResult.NO_VALID_ENTRY;
    }

    private static void startDirectRecall(
            ServerPlayerEntity player,
            ServerWorld playerWorld,
            RegistryKey<World> playerDim,
            SwordAltarIndexState state,
            BlockPos originBlockPos,
            Vec3d originVec,
            boolean fromGround,
            ItemStack recalledSword,
            SwordNurtureData updatedData,
            double dist,
            int cost
    ) {
        int totalTicks = MathHelper.clamp((int) Math.round(dist / FLIGHT_SPEED_BLOCKS_PER_TICK), fromGround ? 8 : 16, 120);
        boolean spawnNow = dist <= IMMEDIATE_SPAWN_DISTANCE;

        PendingFlight flight = new PendingFlight(
                updatedData.swordId(),
                player.getUuid(),
                playerDim,
                originBlockPos,
                recalledSword,
                totalTicks,
                totalTicks,
                spawnNow
        );
        state.addPendingFlight(flight);

        if (dist <= 16.0) {
            playerWorld.playSound(
                    null,
                    originVec.x,
                    originVec.y + 0.3,
                    originVec.z,
                    ModSounds.SWORD_DRAW,
                    fromGround ? SoundCategory.PLAYERS : SoundCategory.BLOCKS,
                    fromGround ? 0.7f : 0.85f,
                    fromGround ? 1.15f : 1.0f
            );
        }

        if (spawnNow) {
            Vec3d startPos = originVec.add(0.0, fromGround ? 0.25 : 0.4, 0.0);
            spawnFlyingSwordEntity(playerWorld, player, flight, startPos, FLIGHT_SPEED_BLOCKS_PER_TICK);
        }

        double seconds = totalTicks / 20.0;
        String originText = fromGround ? "地上" : "剑坛";
        player.sendMessage(
                Text.literal(String.format("「剑来！」%s 正从 %.0f 格外的%s御空驰来（约 %.1f 秒，消耗灵力 %d）",
                        recalledSword.getName().getString(), dist, originText, seconds, cost))
                        .formatted(Formatting.AQUA),
                true
        );
    }

    private static RecallAttemptResult tryWorldBreakerSources(
            MinecraftServer server,
            ServerPlayerEntity player,
            ServerWorld playerWorld,
            RegistryKey<World> playerDim,
            SwordAltarIndexState state,
            List<RecallSource> candidates
    ) {
        for (RecallSource src : candidates) {
            if (src.array != null) {
                SwordArrayEntity arrayEntity = src.array.arrayEntity();
                if (arrayEntity.isRemoved() || arrayEntity.isReturnedHandled() || arrayEntity.getSwordStack().isEmpty()) {
                    continue;
                }
                SwordNurtureData currentData = arrayEntity.getSwordStack().get(ModComponents.SWORD_DATA);
                if (currentData == null || !currentData.isAwakened() || !currentData.isOwnedBy(player)
                        || !currentData.arts().contains(SwordArt.WORLD_BREAKER.getId())) {
                    continue;
                }
                boolean sameDim = src.dimensionKey().equals(playerDim);
                int cost = sameDim
                        ? computeSameDimSpiritCost(Math.sqrt(player.squaredDistanceTo(arrayEntity.getPos())), currentData)
                        : computeCrossDimSpiritCost(currentData);
                if (currentData.spiritEnergy() < cost) {
                    player.sendMessage(
                            Text.literal("剑身灵力不足（破界召回需要 " + cost + "，当前 " + currentData.spiritEnergy() + "），无法撕裂空间。")
                                    .formatted(Formatting.RED),
                            true
                    );
                    return RecallAttemptResult.BLOCKED;
                }
                BlockPos originPos = arrayEntity.getBlockPos();
                ItemStack recalledSword = SwordArrayManager.extractSwordForRecall(player, arrayEntity);
                if (recalledSword.isEmpty()) {
                    continue;
                }
                SwordNurtureData updatedData = currentData.withAddedSpiritEnergy(-cost);
                recalledSword.set(ModComponents.SWORD_DATA, updatedData);
                startRiftRecall(player, playerWorld, playerDim, state, src.dimensionKey(), originPos, recalledSword, updatedData, cost);
                return RecallAttemptResult.STARTED;
            }

            if (src.ground != null) {
                ItemEntity itemEntity = src.ground.itemEntity();
                if (itemEntity.isRemoved() || !itemEntity.isAlive() || itemEntity.getStack().isEmpty()) {
                    continue;
                }
                SwordNurtureData currentData = itemEntity.getStack().get(ModComponents.SWORD_DATA);
                if (currentData == null || !currentData.isAwakened() || !currentData.isOwnedBy(player)
                        || !currentData.arts().contains(SwordArt.WORLD_BREAKER.getId())) {
                    continue;
                }
                boolean sameDim = src.dimensionKey().equals(playerDim);
                int cost = sameDim
                        ? computeSameDimSpiritCost(Math.sqrt(player.squaredDistanceTo(itemEntity.getPos())), currentData)
                        : computeCrossDimSpiritCost(currentData);
                if (currentData.spiritEnergy() < cost) {
                    player.sendMessage(
                            Text.literal("剑身灵力不足（破界召回需要 " + cost + "，当前 " + currentData.spiritEnergy() + "），无法撕裂空间。")
                                    .formatted(Formatting.RED),
                            true
                    );
                    return RecallAttemptResult.BLOCKED;
                }
                ItemStack recalledSword = itemEntity.getStack().split(1);
                if (itemEntity.getStack().isEmpty()) {
                    itemEntity.discard();
                }
                SwordNurtureData updatedData = currentData.withAddedSpiritEnergy(-cost);
                recalledSword.set(ModComponents.SWORD_DATA, updatedData);
                startRiftRecall(player, playerWorld, playerDim, state, src.dimensionKey(), itemEntity.getBlockPos(), recalledSword, updatedData, cost);
                return RecallAttemptResult.STARTED;
            }

            AltarEntry entry = src.altar;
            ServerWorld altarWorld = server.getWorld(entry.dimensionKey);
            if (altarWorld == null) {
                state.removeAltarEntryBySwordId(entry.swordId);
                continue;
            }
            if (!(altarWorld.getBlockEntity(entry.altarPos) instanceof SwordAltarBlockEntity altar)) {
                state.removeAltarEntryBySwordId(entry.swordId);
                continue;
            }
            if (!altar.hasSword()) {
                state.removeAltarEntryBySwordId(entry.swordId);
                continue;
            }

            SwordNurtureData currentData = altar.getSwordData();
            if (currentData == null || !currentData.swordId().equals(entry.swordId) || !currentData.isOwnedBy(player)) {
                state.removeAltarEntryBySwordId(entry.swordId);
                continue;
            }

            if (altar.isAwakening() || altar.isPreparingBreakthrough() || altar.hasPendingBreakthrough()) {
                player.sendMessage(Text.literal("剑坛正在启灵或突破仪式中，暂不可破界召回。").formatted(Formatting.GOLD), true);
                return RecallAttemptResult.BLOCKED;
            }

            altar.applyOfflineCultivationCatchUp(altarWorld);
            currentData = altar.getSwordData();
            if (currentData == null || !currentData.arts().contains(SwordArt.WORLD_BREAKER.getId())) {
                state.removeAltarEntryBySwordId(entry.swordId);
                continue;
            }

            boolean sameDim = entry.dimensionKey.equals(playerDim);
            int cost = sameDim
                    ? computeSameDimSpiritCost(Math.sqrt(player.squaredDistanceTo(entry.altarPos.toCenterPos())), currentData)
                    : computeCrossDimSpiritCost(currentData);
            if (currentData.spiritEnergy() < cost) {
                player.sendMessage(
                        Text.literal("剑身灵力不足（破界召回需要 " + cost + "，当前 " + currentData.spiritEnergy() + "），无法撕裂空间。")
                                .formatted(Formatting.RED),
                        true
                );
                return RecallAttemptResult.BLOCKED;
            }

            ItemStack recalledSword = altar.takeSword();
            SwordNurtureData updatedData = currentData.withAddedSpiritEnergy(-cost);
            recalledSword.set(ModComponents.SWORD_DATA, updatedData);
            startRiftRecall(player, playerWorld, playerDim, state, entry.dimensionKey, entry.altarPos, recalledSword, updatedData, cost);
            return RecallAttemptResult.STARTED;
        }
        return RecallAttemptResult.NO_VALID_ENTRY;
    }

    private static void startRiftRecall(
            ServerPlayerEntity player,
            ServerWorld playerWorld,
            RegistryKey<World> playerDim,
            SwordAltarIndexState state,
            RegistryKey<World> originDim,
            BlockPos originPos,
            ItemStack recalledSword,
            SwordNurtureData updatedData,
            int cost
    ) {
        boolean sameDim = originDim.equals(playerDim);
        RiftTheme theme = RiftTheme.resolve(playerDim, originDim);
        DimensionalRiftEntity rift = spawnRiftAtPlayerRight(player, theme);
        Vec3d riftBasePos = rift.getPos();

        playerWorld.playSound(null, riftBasePos.x, riftBasePos.y + 1.4, riftBasePos.z,
                SoundEvents.BLOCK_GLASS_BREAK, SoundCategory.PLAYERS, 0.55f, 0.55f);
        playerWorld.playSound(null, riftBasePos.x, riftBasePos.y + 1.4, riftBasePos.z,
                SoundEvents.BLOCK_BEACON_ACTIVATE, SoundCategory.PLAYERS, 0.85f, 1.35f);

        Vec3d riftCenterPos = riftBasePos.add(0.0, 1.40, 0.0);
        PendingFlight flight = new PendingFlight(
                updatedData.swordId(),
                player.getUuid(),
                playerDim,
                originPos,
                recalledSword,
                RIFT_TOTAL_FLIGHT_TICKS,
                RIFT_TOTAL_FLIGHT_TICKS,
                false,
                true,
                riftCenterPos.x,
                riftCenterPos.y,
                riftCenterPos.z,
                RIFT_EMERGE_REMAINING_TICKS
        );
        state.addPendingFlight(flight);

        String originDesc = sameDim ? "空间裂隙" : formatDimensionName(originDim);
        player.sendMessage(
                Text.literal(String.format("「剑来·破界！」空间裂隙已于右前方洞开，%s 将从%s而来（消耗灵力 %d）",
                        recalledSword.getName().getString(), originDesc, cost))
                        .formatted(Formatting.LIGHT_PURPLE),
                true
        );
    }

    private static List<GroundEntry> collectGroundEntries(MinecraftServer server, ServerPlayerEntity player) {
        List<GroundEntry> list = new ArrayList<>();
        for (ServerWorld world : server.getWorlds()) {
            RegistryKey<World> dimKey = world.getRegistryKey();
            for (ItemEntity itemEntity : world.getEntitiesByType(
                    EntityType.ITEM,
                    entity -> !entity.isRemoved() && entity.isAlive() && !entity.getStack().isEmpty())) {
                SwordNurtureData data = itemEntity.getStack().get(ModComponents.SWORD_DATA);
                if (data == null || !data.isAwakened() || !data.isOwnedBy(player)) {
                    continue;
                }
                boolean hasCome = data.arts().contains(SwordArt.SWORD_COME.getId());
                boolean hasWB = data.arts().contains(SwordArt.WORLD_BREAKER.getId());
                if (!hasCome && !hasWB) {
                    continue;
                }
                list.add(new GroundEntry(
                        data.swordId(),
                        dimKey,
                        itemEntity,
                        data,
                        hasCome,
                        hasWB,
                        itemEntity.getStack().getName().getString()
                ));
            }
        }
        return list;
    }

    private static List<ArrayEntry> collectArrayEntries(ServerPlayerEntity player) {
        SwordArrayEntity array = SwordArrayManager.getActiveArray(player);
        if (array == null || array.getSwordStack().isEmpty()) {
            return List.of();
        }
        SwordNurtureData data = array.getSwordStack().get(ModComponents.SWORD_DATA);
        if (data == null || !data.isAwakened() || !data.isOwnedBy(player)) {
            return List.of();
        }
        boolean hasCome = data.arts().contains(SwordArt.SWORD_COME.getId());
        boolean hasWB = data.arts().contains(SwordArt.WORLD_BREAKER.getId());
        if (!hasCome && !hasWB) {
            return List.of();
        }
        return List.of(new ArrayEntry(
                data.swordId(),
                array.getWorld().getRegistryKey(),
                array,
                data,
                hasCome,
                hasWB,
                array.getSwordStack().getName().getString()
        ));
    }

    private static List<RecallSource> collectRecallSources(
            ServerPlayerEntity player,
            RegistryKey<World> playerDim,
            List<AltarEntry> ownerEntries,
            List<GroundEntry> groundEntries,
            List<ArrayEntry> arrayEntries
    ) {
        Map<UUID, RecallSource> map = new LinkedHashMap<>();
        for (ArrayEntry a : arrayEntries) {
            map.putIfAbsent(a.swordId(), RecallSource.ofArray(a));
        }
        for (GroundEntry g : groundEntries) {
            map.putIfAbsent(g.swordId(), RecallSource.ofGround(g));
        }
        for (AltarEntry e : ownerEntries) {
            map.putIfAbsent(e.swordId, RecallSource.ofAltar(e));
        }
        return new ArrayList<>(map.values());
    }

    private record ArrayEntry(
            UUID swordId,
            RegistryKey<World> dimensionKey,
            SwordArrayEntity arrayEntity,
            SwordNurtureData data,
            boolean hasSwordCome,
            boolean hasWorldBreaker,
            String swordName
    ) {
    }

    private record GroundEntry(
            UUID swordId,
            RegistryKey<World> dimensionKey,
            ItemEntity itemEntity,
            SwordNurtureData data,
            boolean hasSwordCome,
            boolean hasWorldBreaker,
            String swordName
    ) {
    }

    private record RecallSource(AltarEntry altar, GroundEntry ground, ArrayEntry array) {
        static RecallSource ofAltar(AltarEntry altar) {
            return new RecallSource(altar, null, null);
        }

        static RecallSource ofGround(GroundEntry ground) {
            return new RecallSource(null, ground, null);
        }

        static RecallSource ofArray(ArrayEntry array) {
            return new RecallSource(null, null, array);
        }

        RegistryKey<World> dimensionKey() {
            if (array != null) return array.dimensionKey();
            return ground != null ? ground.dimensionKey() : altar.dimensionKey;
        }

        boolean sameDim(RegistryKey<World> playerDim) {
            return dimensionKey().equals(playerDim);
        }

        boolean hasWorldBreaker() {
            if (array != null) return array.hasWorldBreaker();
            return ground != null ? ground.hasWorldBreaker() : altar.hasWorldBreaker;
        }

        boolean hasSwordCome() {
            if (array != null) return array.hasSwordCome();
            return ground != null ? ground.hasSwordCome() : altar.hasSwordCome;
        }

        double distSq(ServerPlayerEntity player) {
            if (array != null) {
                return player.squaredDistanceTo(array.arrayEntity().getPos());
            }
            if (ground != null) {
                return player.squaredDistanceTo(ground.itemEntity().getPos());
            }
            return player.squaredDistanceTo(altar.altarPos.toCenterPos());
        }
    }

    private record RecallOptionCandidate(RecallOption option, int sortDist) {
    }

    /**
     * 在玩家靠右手侧前下方生成一扇朝向玩家的空间裂缝，同时可供调试指令复用。
     */
    public static DimensionalRiftEntity spawnRiftAtPlayerRight(ServerPlayerEntity player, RiftTheme theme) {
        ServerWorld world = player.getServerWorld();
        Vec3d look = player.getRotationVec(1.0f);
        Vec3d horizLook = new Vec3d(look.x, 0.0, look.z);
        if (horizLook.lengthSquared() < 1.0e-4) {
            float yawRad = player.getYaw() * MathHelper.RADIANS_PER_DEGREE;
            horizLook = new Vec3d(-MathHelper.sin(yawRad), 0.0, MathHelper.cos(yawRad));
        } else {
            horizLook = horizLook.normalize();
        }
        // Minecraft 世界中 horizLook × (0, 1, 0) = (-horizLook.z, 0, horizLook.x) 指向玩家右手侧
        Vec3d rightVec = new Vec3d(-horizLook.z, 0.0, horizLook.x);

        Vec3d riftBasePos = player.getPos()
                .add(horizLook.multiply(2.4))
                .add(rightVec.multiply(1.5))
                .add(0.0, 0.10, 0.0);

        Vec3d toPlayer = player.getPos().subtract(riftBasePos);
        float facingYaw = (float) (Math.atan2(-toPlayer.x, toPlayer.z) * MathHelper.DEGREES_PER_RADIAN);

        DimensionalRiftEntity rift = new DimensionalRiftEntity(ModEntities.DIMENSIONAL_RIFT, world);
        rift.setPosition(riftBasePos);
        rift.initRift(theme, facingYaw);
        world.spawnEntity(rift);
        return rift;
    }

    private static void tickPendingFlights(MinecraftServer server) {
        SwordAltarIndexState state = SwordAltarIndexState.get(server);
        for (PendingFlight flight : state.getAllPendingFlights()) {
            ServerPlayerEntity target = server.getPlayerManager().getPlayer(flight.ownerUuid);
            if (target == null) {
                continue;
            }

            if (!target.isAlive()) {
                state.removePendingFlight(flight.swordId);
                target.dropItem(flight.swordStack.copy(), true, false);
                continue;
            }

            if (!target.getWorld().getRegistryKey().equals(flight.dimensionKey)) {
                state.removePendingFlight(flight.swordId);
                giveSwordToPlayer(target, flight.swordStack, true);
                target.sendMessage(Text.literal("御剑途中察觉你已跨越维度，飞剑提前归入手中。").formatted(Formatting.AQUA), true);
                continue;
            }

            flight.safetyAgeTicks++;

            if (!flight.entitySpawned) {
                flight.remainingTicks = Math.max(0, flight.remainingTicks - 1);
                state.markDirty();

                int triggerAt = flight.hasSpawnOverride
                        ? flight.spawnTriggerRemainingTicks
                        : DISTANT_SPAWN_THRESHOLD_TICKS;

                if (flight.remainingTicks <= triggerAt) {
                    Vec3d spawnPos;
                    double initialSpeed;
                    if (flight.hasSpawnOverride) {
                        spawnPos = flight.getSpawnOverridePos();
                        initialSpeed = 0.85;
                    } else {
                        Vec3d playerPos = target.getPos().add(0.0, target.getStandingEyeHeight() * 0.72, 0.0);
                        Vec3d altarCenter = Vec3d.ofCenter(flight.altarPos);
                        Vec3d dirToAltar = altarCenter.subtract(playerPos);
                        Vec3d horizDir = new Vec3d(dirToAltar.x, 0.0, dirToAltar.z);
                        if (horizDir.lengthSquared() < 1.0e-4) {
                            horizDir = new Vec3d(1.0, 0.0, 0.0);
                        } else {
                            horizDir = horizDir.normalize();
                        }
                        spawnPos = playerPos.add(horizDir.multiply(DISTANT_SPAWN_DISTANCE)).add(0.0, 10.0, 0.0);
                        initialSpeed = FLIGHT_SPEED_BLOCKS_PER_TICK;
                    }
                    spawnFlyingSwordEntity(target.getServerWorld(), target, flight, spawnPos, initialSpeed);
                    flight.entitySpawned = true;
                    state.markDirty();
                }
            } else if (flight.safetyAgeTicks > flight.totalTicks + 80) {
                state.removePendingFlight(flight.swordId);
                giveSwordToPlayer(target, flight.swordStack, true);
            }
        }
    }

    private static void tickPendingReturns(MinecraftServer server) {
        SwordAltarIndexState state = SwordAltarIndexState.get(server);
        for (PendingReturn ret : state.getAllPendingReturns()) {
            ret.remainingTicks = Math.max(0, ret.remainingTicks - 1);
            state.markDirty();
            if (ret.remainingTicks <= 0) {
                state.removePendingReturn(ret.swordId);
                completePendingReturn(server, state, ret);
            }
        }
    }

    private static void spawnFlyingSwordEntity(
            ServerWorld world,
            ServerPlayerEntity target,
            PendingFlight flight,
            Vec3d spawnPos,
            double initialSpeed
    ) {
        FlyingSwordEntity entity = new FlyingSwordEntity(ModEntities.FLYING_SWORD, world);
        entity.setPosition(spawnPos);
        int ticksLeft = Math.max(2, flight.remainingTicks);
        entity.initFlight(target.getUuid(), flight.swordId, flight.swordStack, flight.totalTicks, ticksLeft, initialSpeed);

        Vec3d targetPos = target.getPos().add(0.0, target.getStandingEyeHeight() * 0.72, 0.0);
        Vec3d initialVel = targetPos.subtract(spawnPos);
        if (initialVel.lengthSquared() > 1.0e-4) {
            entity.setVelocity(initialVel.normalize().multiply(initialSpeed));
        }
        world.spawnEntity(entity);
    }

    private static void spawnReturnSwordEntity(
            ServerWorld world,
            UUID swordId,
            ItemStack stack,
            Vec3d startPos,
            Vec3d targetPos,
            int ticks,
            double minSpeed
    ) {
        FlyingSwordEntity entity = new FlyingSwordEntity(ModEntities.FLYING_SWORD, world);
        entity.setPosition(startPos);
        entity.initReturnFlight(swordId, stack, targetPos, ticks, ticks, minSpeed);

        Vec3d initialVel = targetPos.subtract(startPos);
        if (initialVel.lengthSquared() > 1.0e-4) {
            double speed = Math.max(minSpeed, initialVel.length() / Math.max(1, ticks));
            entity.setVelocity(initialVel.normalize().multiply(speed));
        }
        world.spawnEntity(entity);
    }

    public static void onFlyingSwordArrived(
            MinecraftServer server,
            ServerPlayerEntity player,
            UUID swordId,
            ItemStack entityStack
    ) {
        SwordAltarIndexState state = SwordAltarIndexState.get(server);
        PendingFlight flight = state.removePendingFlight(swordId);
        ItemStack toGive = (flight != null && !flight.swordStack.isEmpty()) ? flight.swordStack : entityStack;
        if (toGive == null || toGive.isEmpty()) {
            return;
        }
        giveSwordToPlayer(player, toGive, true);
    }

    public static void onReturnVisualArrived(MinecraftServer server, UUID swordId, ItemStack entityStack) {
        SwordAltarIndexState state = SwordAltarIndexState.get(server);
        PendingReturn ret = state.getPendingReturn(swordId);
        if (ret == null) {
            return;
        }
        ret.visualCompleted = true;
        // 若是破界遁入空间裂缝或近距离已飞抵剑坛上方，立刻完成入坛
        if (ret.viaRift || ret.remainingTicks <= 3) {
            state.removePendingReturn(swordId);
            if (ret.swordStack.isEmpty() && entityStack != null && !entityStack.isEmpty()) {
                completePendingReturn(server, state, new PendingReturn(
                        ret.swordId, ret.ownerUuid, ret.targetDimensionKey, ret.targetAltarPos,
                        entityStack, ret.totalTicks, 0, ret.viaRift
                ));
            } else {
                completePendingReturn(server, state, ret);
            }
        }
    }

    private static void completePendingReturn(
            MinecraftServer server,
            SwordAltarIndexState state,
            PendingReturn ret
    ) {
        ServerWorld altarWorld = server.getWorld(ret.targetDimensionKey);
        ServerPlayerEntity owner = server.getPlayerManager().getPlayer(ret.ownerUuid);

        if (altarWorld != null
                && altarWorld.getBlockEntity(ret.targetAltarPos) instanceof SwordAltarBlockEntity altar
                && !altar.hasSword()
                && !altar.isAwakening()
                && !altar.isPreparingBreakthrough()
                && !altar.hasPendingBreakthrough()) {
            altar.setStoredSword(ret.swordStack.copy());

            // 仅在附近时才在剑坛处播放插剑声，远距或跨界静默入坛
            if (owner != null
                    && owner.getWorld() == altarWorld
                    && owner.squaredDistanceTo(ret.targetAltarPos.toCenterPos()) <= 24.0 * 24.0) {
                altarWorld.playSound(
                        null,
                        ret.targetAltarPos.getX() + 0.5,
                        ret.targetAltarPos.getY() + 0.5,
                        ret.targetAltarPos.getZ() + 0.5,
                        ModSounds.SWORD_INSERT,
                        SoundCategory.BLOCKS,
                        0.9f,
                        1.0f
                );
            }
            if (owner != null) {
                owner.sendMessage(Text.literal("佩剑已稳稳归入剑坛，继续自主吸收天地灵气。").formatted(Formatting.AQUA), true);
            }
            return;
        }

        // 兜底：若飞行途中原剑坛被毁或被占用，安全退还给主人，绝不丢剑
        if (owner != null) {
            giveSwordToPlayer(owner, ret.swordStack, false);
            owner.sendMessage(Text.literal("目标剑坛已变更或被占用，飞剑已自行折返手中！").formatted(Formatting.YELLOW), true);
        } else {
            // 主人不在线：转入 PendingFlight 等上线立即自动交还
            state.addPendingFlight(new PendingFlight(
                    ret.swordId,
                    ret.ownerUuid,
                    ret.targetDimensionKey,
                    ret.targetAltarPos,
                    ret.swordStack,
                    2,
                    0,
                    false
            ));
        }
    }

    public static void handleMissingTargetDuringEntityFlight(
            MinecraftServer server,
            UUID swordId,
            UUID targetPlayerUuid,
            ItemStack entityStack
    ) {
        SwordAltarIndexState state = SwordAltarIndexState.get(server);
        PendingFlight flight = state.getPendingFlight(swordId);
        ServerPlayerEntity target = server.getPlayerManager().getPlayer(targetPlayerUuid);

        if (target == null) {
            if (flight != null) {
                flight.entitySpawned = false;
                state.markDirty();
            }
            return;
        }

        state.removePendingFlight(swordId);
        ItemStack toGive = (flight != null && !flight.swordStack.isEmpty()) ? flight.swordStack : entityStack;
        if (toGive == null || toGive.isEmpty()) {
            return;
        }

        if (!target.isAlive()) {
            target.dropItem(toGive.copy(), true, false);
        } else {
            giveSwordToPlayer(target, toGive, true);
        }
    }

    public static void giveSwordToPlayer(ServerPlayerEntity player, ItemStack swordStack, boolean withEffects) {
        ItemStack swordCopy = swordStack.copy();
        PlayerInventory inventory = player.getInventory();
        ItemStack currentMain = player.getMainHandStack();
        boolean placedInMainHand = false;

        if (currentMain.isEmpty()) {
            player.setStackInHand(Hand.MAIN_HAND, swordCopy);
            placedInMainHand = true;
        } else {
            int emptySlot = inventory.getEmptySlot();
            if (emptySlot >= 0) {
                inventory.setStack(emptySlot, currentMain.copy());
                player.setStackInHand(Hand.MAIN_HAND, swordCopy);
                placedInMainHand = true;
            } else if (inventory.insertStack(swordCopy)) {
                placedInMainHand = false;
            } else {
                player.dropItem(swordCopy, false, true);
                player.sendMessage(Text.literal("背包已满，飞剑已落于脚下！").formatted(Formatting.YELLOW), true);
            }
        }

        if (placedInMainHand) {
            SwordCombatHelper.updatePlayerAttributes(player, player.getMainHandStack());
        }

        if (withEffects) {
            ServerWorld world = player.getServerWorld();
            world.playSound(null, player.getX(), player.getY(), player.getZ(), ModSounds.SWORD_CALL, SoundCategory.PLAYERS, 1.0f, 1.0f);
            if (placedInMainHand) {
                player.sendMessage(Text.literal("佩剑已归入掌中！").formatted(Formatting.AQUA), true);
            }
            SwordNurtureData recalledData = swordCopy.get(ModComponents.SWORD_DATA);
            boolean crossDim = recalledData != null && recalledData.arts().contains(SwordArt.WORLD_BREAKER.getId());
            com.starwings.swordnurture.combat.SwordWisdomManager.onWisdomRecall(player, swordCopy, crossDim);
        }
    }

    private static void giveSwordSilentlyOnLogout(ServerPlayerEntity player, ItemStack swordStack) {
        ItemStack copy = swordStack.copy();
        if (!player.getInventory().insertStack(copy)) {
            player.dropItem(copy, false, true);
        }
    }

    public static int computeSameDimSpiritCost(double dist, SwordNurtureData data) {
        int baseCost = Math.min(50, 15 + (int) Math.round(dist * 0.05));
        boolean waterActive = data.elementActive() && data.arts().contains("element_water");
        if ("通玄".equals(data.temperament()) || waterActive) {
            return Math.max(1, Math.round(baseCost * 0.8f));
        }
        return baseCost;
    }

    public static int computeCrossDimSpiritCost(SwordNurtureData data) {
        boolean waterActive = data.elementActive() && data.arts().contains("element_water");
        if ("通玄".equals(data.temperament()) || waterActive) {
            return Math.max(1, Math.round(CROSS_DIM_BASE_SPIRIT_COST * 0.8f));
        }
        return CROSS_DIM_BASE_SPIRIT_COST;
    }

    public static String formatDimensionName(RegistryKey<World> dimKey) {
        if (World.OVERWORLD.equals(dimKey)) return "主世界";
        if (World.NETHER.equals(dimKey)) return "下界";
        if (World.END.equals(dimKey)) return "末地";
        return dimKey.getValue().toString();
    }
}

package com.starwings.swordnurture.state;

import com.starwings.swordnurture.component.SwordArt;
import com.starwings.swordnurture.component.SwordNurtureData;
import net.minecraft.datafixer.DataFixTypes;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.PersistentState;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 持久化记录全服剑坛上的佩剑索引、每把剑最近所在的归属剑坛，以及「剑来」/「归坛」飞行中的状态。
 * 统一保存在主世界 PersistentState 中，避免因区块未加载或重启导致飞剑丢失或复制。
 */
public class SwordAltarIndexState extends PersistentState {
    public static final String STATE_KEY = "swordnurture_altar_index";

    public static final Type<SwordAltarIndexState> TYPE = new Type<>(
            SwordAltarIndexState::new,
            SwordAltarIndexState::fromNbt,
            DataFixTypes.LEVEL
    );

    public record LastAltarLocation(RegistryKey<World> dimensionKey, BlockPos altarPos) {
    }

    public static class AltarEntry {
        public final UUID swordId;
        public final UUID ownerUuid;
        public final RegistryKey<World> dimensionKey;
        public final BlockPos altarPos;
        public final long insertedWorldTime;
        public final boolean hasSwordCome;
        public final boolean hasWorldBreaker;
        public final boolean hasSwordWisdom;
        public final int realm;
        public final String swordName;

        public AltarEntry(
                UUID swordId,
                UUID ownerUuid,
                RegistryKey<World> dimensionKey,
                BlockPos altarPos,
                long insertedWorldTime,
                boolean hasSwordCome,
                boolean hasWorldBreaker,
                boolean hasSwordWisdom,
                int realm,
                String swordName
        ) {
            this.swordId = swordId;
            this.ownerUuid = ownerUuid;
            this.dimensionKey = dimensionKey;
            this.altarPos = altarPos.toImmutable();
            this.insertedWorldTime = insertedWorldTime;
            this.hasSwordCome = hasSwordCome;
            this.hasWorldBreaker = hasWorldBreaker;
            this.hasSwordWisdom = hasSwordWisdom;
            this.realm = realm;
            this.swordName = swordName == null ? "飞剑" : swordName;
        }
    }

    public static class PendingFlight {
        public final UUID swordId;
        public final UUID ownerUuid;
        public final RegistryKey<World> dimensionKey;
        public final BlockPos altarPos;
        public final ItemStack swordStack;
        public final int totalTicks;
        public int remainingTicks;
        public boolean entitySpawned;
        public int safetyAgeTicks;
        public final boolean hasSpawnOverride;
        public final double spawnOverrideX;
        public final double spawnOverrideY;
        public final double spawnOverrideZ;
        public final int spawnTriggerRemainingTicks;

        public PendingFlight(
                UUID swordId,
                UUID ownerUuid,
                RegistryKey<World> dimensionKey,
                BlockPos altarPos,
                ItemStack swordStack,
                int totalTicks,
                int remainingTicks,
                boolean entitySpawned
        ) {
            this(swordId, ownerUuid, dimensionKey, altarPos, swordStack, totalTicks, remainingTicks, entitySpawned,
                    false, 0.0, 0.0, 0.0, 28);
        }

        public PendingFlight(
                UUID swordId,
                UUID ownerUuid,
                RegistryKey<World> dimensionKey,
                BlockPos altarPos,
                ItemStack swordStack,
                int totalTicks,
                int remainingTicks,
                boolean entitySpawned,
                boolean hasSpawnOverride,
                double spawnOverrideX,
                double spawnOverrideY,
                double spawnOverrideZ,
                int spawnTriggerRemainingTicks
        ) {
            this.swordId = swordId;
            this.ownerUuid = ownerUuid;
            this.dimensionKey = dimensionKey;
            this.altarPos = altarPos.toImmutable();
            this.swordStack = swordStack.copy();
            this.totalTicks = Math.max(1, totalTicks);
            this.remainingTicks = Math.max(0, remainingTicks);
            this.entitySpawned = entitySpawned;
            this.safetyAgeTicks = 0;
            this.hasSpawnOverride = hasSpawnOverride;
            this.spawnOverrideX = spawnOverrideX;
            this.spawnOverrideY = spawnOverrideY;
            this.spawnOverrideZ = spawnOverrideZ;
            this.spawnTriggerRemainingTicks = spawnTriggerRemainingTicks;
        }

        public Vec3d getSpawnOverridePos() {
            return new Vec3d(spawnOverrideX, spawnOverrideY, spawnOverrideZ);
        }
    }

    public static class PendingReturn {
        public final UUID swordId;
        public final UUID ownerUuid;
        public final RegistryKey<World> targetDimensionKey;
        public final BlockPos targetAltarPos;
        public final ItemStack swordStack;
        public final int totalTicks;
        public int remainingTicks;
        public final boolean viaRift;
        public boolean visualCompleted;

        public PendingReturn(
                UUID swordId,
                UUID ownerUuid,
                RegistryKey<World> targetDimensionKey,
                BlockPos targetAltarPos,
                ItemStack swordStack,
                int totalTicks,
                int remainingTicks,
                boolean viaRift
        ) {
            this.swordId = swordId;
            this.ownerUuid = ownerUuid;
            this.targetDimensionKey = targetDimensionKey;
            this.targetAltarPos = targetAltarPos.toImmutable();
            this.swordStack = swordStack.copy();
            this.totalTicks = Math.max(1, totalTicks);
            this.remainingTicks = Math.max(0, remainingTicks);
            this.viaRift = viaRift;
            this.visualCompleted = false;
        }
    }

    private final Map<UUID, AltarEntry> altarsBySwordId = new LinkedHashMap<>();
    private final Map<UUID, LastAltarLocation> lastAltarBySwordId = new LinkedHashMap<>();
    private final Map<UUID, LastAltarLocation> boundHomeAltarByOwner = new LinkedHashMap<>();
    private final Map<UUID, PendingFlight> pendingFlightsBySwordId = new LinkedHashMap<>();
    private final Map<UUID, PendingReturn> pendingReturnsBySwordId = new LinkedHashMap<>();

    public static SwordAltarIndexState get(MinecraftServer server) {
        return server.getOverworld().getPersistentStateManager().getOrCreate(TYPE, STATE_KEY);
    }

    public void putAltarEntry(
            RegistryKey<World> dimensionKey,
            BlockPos altarPos,
            ItemStack swordStack,
            SwordNurtureData data,
            long worldTime
    ) {
        if (data == null || swordStack.isEmpty()) {
            return;
        }
        boolean hasCome = data.arts().contains(SwordArt.SWORD_COME.getId());
        boolean hasWorldBreaker = data.arts().contains(SwordArt.WORLD_BREAKER.getId());
        boolean hasWisdom = data.arts().contains(SwordArt.SWORD_WISDOM.getId());
        String name = swordStack.getName().getString();
        BlockPos immutablePos = altarPos.toImmutable();

        LastAltarLocation existingHome = lastAltarBySwordId.get(data.swordId());
        if (existingHome == null
                || !existingHome.dimensionKey().equals(dimensionKey)
                || !existingHome.altarPos().equals(immutablePos)) {
            lastAltarBySwordId.put(data.swordId(), new LastAltarLocation(dimensionKey, immutablePos));
            markDirty();
        }

        AltarEntry existing = altarsBySwordId.get(data.swordId());
        if (existing != null
                && existing.ownerUuid.equals(data.ownerUuid())
                && existing.dimensionKey.equals(dimensionKey)
                && existing.altarPos.equals(immutablePos)
                && existing.hasSwordCome == hasCome
                && existing.hasWorldBreaker == hasWorldBreaker
                && existing.hasSwordWisdom == hasWisdom
                && existing.realm == data.realm()
                && existing.swordName.equals(name)) {
            return;
        }
        AltarEntry entry = new AltarEntry(
                data.swordId(),
                data.ownerUuid(),
                dimensionKey,
                immutablePos,
                worldTime,
                hasCome,
                hasWorldBreaker,
                hasWisdom,
                data.realm(),
                name
        );
        altarsBySwordId.put(data.swordId(), entry);
        markDirty();
    }

    public void removeAltarEntryBySwordId(UUID swordId) {
        if (swordId != null && altarsBySwordId.remove(swordId) != null) {
            markDirty();
        }
    }

    public void removeAltarEntryByPos(RegistryKey<World> dimensionKey, BlockPos pos) {
        boolean changed = altarsBySwordId.values().removeIf(entry ->
                entry.dimensionKey.equals(dimensionKey) && entry.altarPos.equals(pos));
        if (changed) {
            markDirty();
        }
    }

    public void setBoundHomeAltar(UUID ownerUuid, RegistryKey<World> dimensionKey, BlockPos altarPos) {
        if (ownerUuid == null || dimensionKey == null || altarPos == null) {
            return;
        }
        boundHomeAltarByOwner.put(ownerUuid, new LastAltarLocation(dimensionKey, altarPos.toImmutable()));
        markDirty();
    }

    public LastAltarLocation getBoundHomeAltar(UUID ownerUuid) {
        return ownerUuid == null ? null : boundHomeAltarByOwner.get(ownerUuid);
    }

    public void removeBoundHomeAltar(UUID ownerUuid) {
        if (ownerUuid != null && boundHomeAltarByOwner.remove(ownerUuid) != null) {
            markDirty();
        }
    }

    public LastAltarLocation getLastAltar(UUID swordId) {
        return swordId == null ? null : lastAltarBySwordId.get(swordId);
    }

    public void removeLastAltar(UUID swordId) {
        if (swordId != null && lastAltarBySwordId.remove(swordId) != null) {
            markDirty();
        }
    }

    public void removeLastAltarByPos(RegistryKey<World> dimensionKey, BlockPos pos) {
        boolean changed = lastAltarBySwordId.values().removeIf(loc ->
                loc.dimensionKey().equals(dimensionKey) && loc.altarPos().equals(pos));
        boolean homeChanged = boundHomeAltarByOwner.values().removeIf(loc ->
                loc.dimensionKey().equals(dimensionKey) && loc.altarPos().equals(pos));
        if (changed || homeChanged) {
            markDirty();
        }
    }

    public List<AltarEntry> getEntriesForOwner(UUID ownerUuid) {
        List<AltarEntry> result = new ArrayList<>();
        for (AltarEntry entry : altarsBySwordId.values()) {
            if (entry.ownerUuid.equals(ownerUuid)) {
                result.add(entry);
            }
        }
        return result;
    }

    public List<AltarEntry> getAllAltarEntries() {
        return new ArrayList<>(altarsBySwordId.values());
    }

    public void addPendingFlight(PendingFlight flight) {
        pendingFlightsBySwordId.put(flight.swordId, flight);
        markDirty();
    }

    public PendingFlight getPendingFlight(UUID swordId) {
        return pendingFlightsBySwordId.get(swordId);
    }

    public PendingFlight removePendingFlight(UUID swordId) {
        PendingFlight removed = pendingFlightsBySwordId.remove(swordId);
        if (removed != null) {
            markDirty();
        }
        return removed;
    }

    public Collection<PendingFlight> getAllPendingFlights() {
        return new ArrayList<>(pendingFlightsBySwordId.values());
    }

    public List<PendingFlight> getPendingFlightsForOwner(UUID ownerUuid) {
        List<PendingFlight> result = new ArrayList<>();
        for (PendingFlight flight : pendingFlightsBySwordId.values()) {
            if (flight.ownerUuid.equals(ownerUuid)) {
                result.add(flight);
            }
        }
        return result;
    }

    public void addPendingReturn(PendingReturn pendingReturn) {
        pendingReturnsBySwordId.put(pendingReturn.swordId, pendingReturn);
        markDirty();
    }

    public PendingReturn getPendingReturn(UUID swordId) {
        return pendingReturnsBySwordId.get(swordId);
    }

    public PendingReturn removePendingReturn(UUID swordId) {
        PendingReturn removed = pendingReturnsBySwordId.remove(swordId);
        if (removed != null) {
            markDirty();
        }
        return removed;
    }

    public Collection<PendingReturn> getAllPendingReturns() {
        return new ArrayList<>(pendingReturnsBySwordId.values());
    }

    public List<PendingReturn> getPendingReturnsForOwner(UUID ownerUuid) {
        List<PendingReturn> result = new ArrayList<>();
        for (PendingReturn ret : pendingReturnsBySwordId.values()) {
            if (ret.ownerUuid.equals(ownerUuid)) {
                result.add(ret);
            }
        }
        return result;
    }

    @Override
    public NbtCompound writeNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup registryLookup) {
        NbtList entryList = new NbtList();
        for (AltarEntry entry : altarsBySwordId.values()) {
            NbtCompound tag = new NbtCompound();
            tag.putUuid("SwordId", entry.swordId);
            tag.putUuid("OwnerUuid", entry.ownerUuid);
            tag.putString("Dimension", entry.dimensionKey.getValue().toString());
            tag.putLong("Pos", entry.altarPos.asLong());
            tag.putLong("InsertedTime", entry.insertedWorldTime);
            tag.putBoolean("HasSwordCome", entry.hasSwordCome);
            tag.putBoolean("HasWorldBreaker", entry.hasWorldBreaker);
            tag.putBoolean("HasSwordWisdom", entry.hasSwordWisdom);
            tag.putInt("Realm", entry.realm);
            tag.putString("SwordName", entry.swordName);
            entryList.add(tag);
        }
        nbt.put("AltarEntries", entryList);

        NbtList lastList = new NbtList();
        for (Map.Entry<UUID, LastAltarLocation> e : lastAltarBySwordId.entrySet()) {
            NbtCompound tag = new NbtCompound();
            tag.putUuid("SwordId", e.getKey());
            tag.putString("Dimension", e.getValue().dimensionKey().getValue().toString());
            tag.putLong("Pos", e.getValue().altarPos().asLong());
            lastList.add(tag);
        }
        nbt.put("LastAltars", lastList);

        NbtList homeList = new NbtList();
        for (Map.Entry<UUID, LastAltarLocation> e : boundHomeAltarByOwner.entrySet()) {
            NbtCompound tag = new NbtCompound();
            tag.putUuid("OwnerUuid", e.getKey());
            tag.putString("Dimension", e.getValue().dimensionKey().getValue().toString());
            tag.putLong("Pos", e.getValue().altarPos().asLong());
            homeList.add(tag);
        }
        nbt.put("BoundHomeAltars", homeList);

        NbtList flightList = new NbtList();
        for (PendingFlight flight : pendingFlightsBySwordId.values()) {
            if (flight.swordStack.isEmpty()) {
                continue;
            }
            NbtCompound tag = new NbtCompound();
            tag.putUuid("SwordId", flight.swordId);
            tag.putUuid("OwnerUuid", flight.ownerUuid);
            tag.putString("Dimension", flight.dimensionKey.getValue().toString());
            tag.putLong("Pos", flight.altarPos.asLong());
            tag.put("SwordStack", flight.swordStack.encode(registryLookup));
            tag.putInt("TotalTicks", flight.totalTicks);
            tag.putInt("RemainingTicks", flight.remainingTicks);
            tag.putBoolean("HasSpawnOverride", flight.hasSpawnOverride);
            if (flight.hasSpawnOverride) {
                tag.putDouble("SpawnX", flight.spawnOverrideX);
                tag.putDouble("SpawnY", flight.spawnOverrideY);
                tag.putDouble("SpawnZ", flight.spawnOverrideZ);
                tag.putInt("SpawnTriggerTicks", flight.spawnTriggerRemainingTicks);
            }
            flightList.add(tag);
        }
        nbt.put("PendingFlights", flightList);

        NbtList returnList = new NbtList();
        for (PendingReturn ret : pendingReturnsBySwordId.values()) {
            if (ret.swordStack.isEmpty()) {
                continue;
            }
            NbtCompound tag = new NbtCompound();
            tag.putUuid("SwordId", ret.swordId);
            tag.putUuid("OwnerUuid", ret.ownerUuid);
            tag.putString("Dimension", ret.targetDimensionKey.getValue().toString());
            tag.putLong("Pos", ret.targetAltarPos.asLong());
            tag.put("SwordStack", ret.swordStack.encode(registryLookup));
            tag.putInt("TotalTicks", ret.totalTicks);
            tag.putInt("RemainingTicks", ret.remainingTicks);
            tag.putBoolean("ViaRift", ret.viaRift);
            returnList.add(tag);
        }
        nbt.put("PendingReturns", returnList);

        return nbt;
    }

    public static SwordAltarIndexState fromNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup registryLookup) {
        SwordAltarIndexState state = new SwordAltarIndexState();

        if (nbt.contains("AltarEntries", NbtElement.LIST_TYPE)) {
            NbtList entryList = nbt.getList("AltarEntries", NbtElement.COMPOUND_TYPE);
            for (int i = 0; i < entryList.size(); i++) {
                NbtCompound tag = entryList.getCompound(i);
                if (!tag.containsUuid("SwordId") || !tag.containsUuid("OwnerUuid")) {
                    continue;
                }
                Identifier dimId = Identifier.tryParse(tag.getString("Dimension"));
                if (dimId == null) {
                    continue;
                }
                RegistryKey<World> dimKey = RegistryKey.of(RegistryKeys.WORLD, dimId);
                AltarEntry entry = new AltarEntry(
                        tag.getUuid("SwordId"),
                        tag.getUuid("OwnerUuid"),
                        dimKey,
                        BlockPos.fromLong(tag.getLong("Pos")),
                        tag.getLong("InsertedTime"),
                        tag.getBoolean("HasSwordCome"),
                        tag.getBoolean("HasWorldBreaker"),
                        !tag.contains("HasSwordWisdom") || tag.getBoolean("HasSwordWisdom"),
                        tag.getInt("Realm"),
                        tag.getString("SwordName")
                );
                state.altarsBySwordId.put(entry.swordId, entry);
            }
        }

        if (nbt.contains("LastAltars", NbtElement.LIST_TYPE)) {
            NbtList lastList = nbt.getList("LastAltars", NbtElement.COMPOUND_TYPE);
            for (int i = 0; i < lastList.size(); i++) {
                NbtCompound tag = lastList.getCompound(i);
                if (!tag.containsUuid("SwordId")) {
                    continue;
                }
                Identifier dimId = Identifier.tryParse(tag.getString("Dimension"));
                if (dimId == null) {
                    continue;
                }
                state.lastAltarBySwordId.put(
                        tag.getUuid("SwordId"),
                        new LastAltarLocation(RegistryKey.of(RegistryKeys.WORLD, dimId), BlockPos.fromLong(tag.getLong("Pos")).toImmutable())
                );
            }
        }

        if (nbt.contains("BoundHomeAltars", NbtElement.LIST_TYPE)) {
            NbtList homeList = nbt.getList("BoundHomeAltars", NbtElement.COMPOUND_TYPE);
            for (int i = 0; i < homeList.size(); i++) {
                NbtCompound tag = homeList.getCompound(i);
                if (!tag.containsUuid("OwnerUuid")) {
                    continue;
                }
                Identifier dimId = Identifier.tryParse(tag.getString("Dimension"));
                if (dimId == null) {
                    continue;
                }
                state.boundHomeAltarByOwner.put(
                        tag.getUuid("OwnerUuid"),
                        new LastAltarLocation(RegistryKey.of(RegistryKeys.WORLD, dimId), BlockPos.fromLong(tag.getLong("Pos")).toImmutable())
                );
            }
        }

        if (nbt.contains("PendingFlights", NbtElement.LIST_TYPE)) {
            NbtList flightList = nbt.getList("PendingFlights", NbtElement.COMPOUND_TYPE);
            for (int i = 0; i < flightList.size(); i++) {
                NbtCompound tag = flightList.getCompound(i);
                if (!tag.containsUuid("SwordId") || !tag.containsUuid("OwnerUuid")) {
                    continue;
                }
                Identifier dimId = Identifier.tryParse(tag.getString("Dimension"));
                if (dimId == null) {
                    continue;
                }
                ItemStack stack = ItemStack.fromNbt(registryLookup, tag.getCompound("SwordStack"))
                        .orElse(ItemStack.EMPTY);
                if (stack.isEmpty()) {
                    continue;
                }
                RegistryKey<World> dimKey = RegistryKey.of(RegistryKeys.WORLD, dimId);
                boolean hasOverride = tag.getBoolean("HasSpawnOverride");
                PendingFlight flight = new PendingFlight(
                        tag.getUuid("SwordId"),
                        tag.getUuid("OwnerUuid"),
                        dimKey,
                        BlockPos.fromLong(tag.getLong("Pos")),
                        stack,
                        tag.getInt("TotalTicks"),
                        tag.getInt("RemainingTicks"),
                        false,
                        hasOverride,
                        tag.getDouble("SpawnX"),
                        tag.getDouble("SpawnY"),
                        tag.getDouble("SpawnZ"),
                        tag.contains("SpawnTriggerTicks") ? tag.getInt("SpawnTriggerTicks") : 28
                );
                state.pendingFlightsBySwordId.put(flight.swordId, flight);
            }
        }

        if (nbt.contains("PendingReturns", NbtElement.LIST_TYPE)) {
            NbtList returnList = nbt.getList("PendingReturns", NbtElement.COMPOUND_TYPE);
            for (int i = 0; i < returnList.size(); i++) {
                NbtCompound tag = returnList.getCompound(i);
                if (!tag.containsUuid("SwordId") || !tag.containsUuid("OwnerUuid")) {
                    continue;
                }
                Identifier dimId = Identifier.tryParse(tag.getString("Dimension"));
                if (dimId == null) {
                    continue;
                }
                ItemStack stack = ItemStack.fromNbt(registryLookup, tag.getCompound("SwordStack"))
                        .orElse(ItemStack.EMPTY);
                if (stack.isEmpty()) {
                    continue;
                }
                PendingReturn ret = new PendingReturn(
                        tag.getUuid("SwordId"),
                        tag.getUuid("OwnerUuid"),
                        RegistryKey.of(RegistryKeys.WORLD, dimId),
                        BlockPos.fromLong(tag.getLong("Pos")),
                        stack,
                        tag.getInt("TotalTicks"),
                        tag.getInt("RemainingTicks"),
                        tag.getBoolean("ViaRift")
                );
                state.pendingReturnsBySwordId.put(ret.swordId, ret);
            }
        }

        return state;
    }
}

package com.starwings.swordnurture.state;

import net.minecraft.datafixer.DataFixTypes;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.PersistentState;
import net.minecraft.world.World;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * 持久化索引各维度已生成的「悟剑碑」坐标，供「悟剑玉」零卡顿远程寻碑感应使用。
 */
public class SwordSteleIndexState extends PersistentState {
    public static final String STATE_KEY = "swordnurture_stele_index";

    public static final Type<SwordSteleIndexState> TYPE = new Type<>(
            SwordSteleIndexState::new,
            SwordSteleIndexState::fromNbt,
            DataFixTypes.LEVEL
    );

    private final Map<RegistryKey<World>, Set<BlockPos>> stelesByDim = new HashMap<>();

    public static SwordSteleIndexState get(MinecraftServer server) {
        return server.getWorld(World.OVERWORLD)
                .getPersistentStateManager()
                .getOrCreate(TYPE, STATE_KEY);
    }

    public void registerStele(RegistryKey<World> dim, BlockPos pos) {
        if (stelesByDim.computeIfAbsent(dim, k -> new HashSet<>()).add(pos.toImmutable())) {
            markDirty();
        }
    }

    public void removeStele(RegistryKey<World> dim, BlockPos pos) {
        Set<BlockPos> set = stelesByDim.get(dim);
        if (set != null && set.remove(pos)) {
            markDirty();
        }
    }

    @Nullable
    public BlockPos findNearest(RegistryKey<World> dim, BlockPos origin, double maxRadius) {
        Set<BlockPos> set = stelesByDim.get(dim);
        if (set == null || set.isEmpty()) {
            return null;
        }
        double maxDistSq = maxRadius * maxRadius;
        BlockPos best = null;
        double bestSq = Double.MAX_VALUE;
        for (BlockPos p : set) {
            double d2 = p.getSquaredDistance(origin);
            if (d2 <= maxDistSq && d2 < bestSq) {
                bestSq = d2;
                best = p;
            }
        }
        return best;
    }

    @Override
    public NbtCompound writeNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup registryLookup) {
        NbtList list = new NbtList();
        for (Map.Entry<RegistryKey<World>, Set<BlockPos>> e : stelesByDim.entrySet()) {
            String dimStr = e.getKey().getValue().toString();
            for (BlockPos p : e.getValue()) {
                NbtCompound tag = new NbtCompound();
                tag.putString("Dim", dimStr);
                tag.putLong("Pos", p.asLong());
                list.add(tag);
            }
        }
        nbt.put("Steles", list);
        return nbt;
    }

    private static SwordSteleIndexState fromNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup registryLookup) {
        SwordSteleIndexState state = new SwordSteleIndexState();
        if (nbt.contains("Steles", NbtElement.LIST_TYPE)) {
            NbtList list = nbt.getList("Steles", NbtElement.COMPOUND_TYPE);
            for (int i = 0; i < list.size(); i++) {
                NbtCompound tag = list.getCompound(i);
                Identifier dimId = Identifier.tryParse(tag.getString("Dim"));
                if (dimId != null) {
                    RegistryKey<World> dim = RegistryKey.of(RegistryKeys.WORLD, dimId);
                    state.stelesByDim.computeIfAbsent(dim, k -> new HashSet<>())
                            .add(BlockPos.fromLong(tag.getLong("Pos")).toImmutable());
                }
            }
        }
        return state;
    }
}

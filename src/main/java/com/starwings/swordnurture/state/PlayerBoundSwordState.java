package com.starwings.swordnurture.state;

import net.minecraft.datafixer.DataFixTypes;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.PersistentState;
import net.minecraft.world.World;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 持久化记录每位玩家当前唯一绑定的本命剑 UUID（一人仅可温养一柄本命剑）。
 */
public class PlayerBoundSwordState extends PersistentState {
    public static final String STATE_KEY = "swordnurture_bound_swords";

    public static final Type<PlayerBoundSwordState> TYPE = new Type<>(
            PlayerBoundSwordState::new,
            PlayerBoundSwordState::fromNbt,
            DataFixTypes.LEVEL
    );

    private final Map<UUID, UUID> boundSwords = new HashMap<>();

    public static PlayerBoundSwordState get(MinecraftServer server) {
        return server.getWorld(World.OVERWORLD)
                .getPersistentStateManager()
                .getOrCreate(TYPE, STATE_KEY);
    }

    public boolean hasBoundSword(UUID playerUuid) {
        return boundSwords.containsKey(playerUuid);
    }

    @Nullable
    public UUID getBoundSwordId(UUID playerUuid) {
        return boundSwords.get(playerUuid);
    }

    public void bindSword(UUID playerUuid, UUID swordUuid) {
        boundSwords.put(playerUuid, swordUuid);
        markDirty();
    }

    public boolean unbindSword(UUID playerUuid) {
        if (boundSwords.remove(playerUuid) != null) {
            markDirty();
            return true;
        }
        return false;
    }

    @Override
    public NbtCompound writeNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup registryLookup) {
        NbtList list = new NbtList();
        for (Map.Entry<UUID, UUID> entry : boundSwords.entrySet()) {
            NbtCompound tag = new NbtCompound();
            tag.putUuid("Player", entry.getKey());
            tag.putUuid("Sword", entry.getValue());
            list.add(tag);
        }
        nbt.put("Bindings", list);
        return nbt;
    }

    private static PlayerBoundSwordState fromNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup registryLookup) {
        PlayerBoundSwordState state = new PlayerBoundSwordState();
        if (nbt.contains("Bindings", NbtElement.LIST_TYPE)) {
            NbtList list = nbt.getList("Bindings", NbtElement.COMPOUND_TYPE);
            for (int i = 0; i < list.size(); i++) {
                NbtCompound tag = list.getCompound(i);
                if (tag.containsUuid("Player") && tag.containsUuid("Sword")) {
                    state.boundSwords.put(tag.getUuid("Player"), tag.getUuid("Sword"));
                }
            }
        }
        return state;
    }
}

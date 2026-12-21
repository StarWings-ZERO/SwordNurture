package com.starwings.swordnurture.state;

import net.minecraft.datafixer.DataFixTypes;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtString;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.PersistentState;
import net.minecraft.world.World;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * 记录已领取过初始赠书《养剑录》的玩家 UUID，避免重复发放。
 */
public class PlayerManualGiftState extends PersistentState {
    public static final String STATE_KEY = "swordnurture_manual_gifts";

    public static final Type<PlayerManualGiftState> TYPE = new Type<>(
            PlayerManualGiftState::new,
            PlayerManualGiftState::fromNbt,
            DataFixTypes.LEVEL
    );

    private final Set<UUID> giftedPlayers = new HashSet<>();

    public static PlayerManualGiftState get(MinecraftServer server) {
        return server.getWorld(World.OVERWORLD)
                .getPersistentStateManager()
                .getOrCreate(TYPE, STATE_KEY);
    }

    public boolean markGiftedIfFirst(UUID playerUuid) {
        if (giftedPlayers.add(playerUuid)) {
            markDirty();
            return true;
        }
        return false;
    }

    @Override
    public NbtCompound writeNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup registryLookup) {
        NbtList list = new NbtList();
        for (UUID u : giftedPlayers) {
            list.add(NbtString.of(u.toString()));
        }
        nbt.put("Gifted", list);
        return nbt;
    }

    private static PlayerManualGiftState fromNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup registryLookup) {
        PlayerManualGiftState state = new PlayerManualGiftState();
        if (nbt.contains("Gifted", NbtElement.LIST_TYPE)) {
            NbtList list = nbt.getList("Gifted", NbtElement.STRING_TYPE);
            for (int i = 0; i < list.size(); i++) {
                try {
                    state.giftedPlayers.add(UUID.fromString(list.getString(i)));
                } catch (IllegalArgumentException ignored) {
                }
            }
        }
        return state;
    }
}

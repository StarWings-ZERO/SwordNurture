package com.starwings.swordnurture.network;

import com.starwings.swordnurture.SwordNurture;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

public record SyncPatrolStatePayload(boolean enabled) implements CustomPayload {
    public static final Id<SyncPatrolStatePayload> ID =
            new Id<>(Identifier.of(SwordNurture.MOD_ID, "sync_patrol_state"));
    public static final PacketCodec<RegistryByteBuf, SyncPatrolStatePayload> CODEC =
            PacketCodec.tuple(
                    PacketCodecs.BOOL, SyncPatrolStatePayload::enabled,
                    SyncPatrolStatePayload::new
            );

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}

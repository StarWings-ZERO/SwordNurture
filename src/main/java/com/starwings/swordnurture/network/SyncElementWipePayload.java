package com.starwings.swordnurture.network;

import com.starwings.swordnurture.SwordNurture;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

public record SyncElementWipePayload(
        int entityId,
        String elementId,
        boolean patrolMode,
        int durationTicks
) implements CustomPayload {
    public static final Id<SyncElementWipePayload> ID =
            new Id<>(Identifier.of(SwordNurture.MOD_ID, "sync_element_wipe"));

    public static final PacketCodec<RegistryByteBuf, SyncElementWipePayload> CODEC = PacketCodec.tuple(
            PacketCodecs.VAR_INT, SyncElementWipePayload::entityId,
            PacketCodecs.STRING, SyncElementWipePayload::elementId,
            PacketCodecs.BOOL, SyncElementWipePayload::patrolMode,
            PacketCodecs.VAR_INT, SyncElementWipePayload::durationTicks,
            SyncElementWipePayload::new
    );

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}

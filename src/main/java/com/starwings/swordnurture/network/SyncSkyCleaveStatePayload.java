package com.starwings.swordnurture.network;

import com.starwings.swordnurture.SwordNurture;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

public record SyncSkyCleaveStatePayload(
        int entityId,
        boolean active,
        boolean vertical,
        int ascendTicks,
        int fullChargeTicks,
        int maxHoldTicks,
        float r,
        float g,
        float b
) implements CustomPayload {
    public static final Id<SyncSkyCleaveStatePayload> ID =
            new Id<>(Identifier.of(SwordNurture.MOD_ID, "sync_sky_cleave_state"));

    public static final PacketCodec<RegistryByteBuf, SyncSkyCleaveStatePayload> CODEC = PacketCodec.of(
            (value, buf) -> {
                buf.writeVarInt(value.entityId());
                buf.writeBoolean(value.active());
                buf.writeBoolean(value.vertical());
                buf.writeVarInt(value.ascendTicks());
                buf.writeVarInt(value.fullChargeTicks());
                buf.writeVarInt(value.maxHoldTicks());
                buf.writeFloat(value.r());
                buf.writeFloat(value.g());
                buf.writeFloat(value.b());
            },
            buf -> new SyncSkyCleaveStatePayload(
                    buf.readVarInt(),
                    buf.readBoolean(),
                    buf.readBoolean(),
                    buf.readVarInt(),
                    buf.readVarInt(),
                    buf.readVarInt(),
                    buf.readFloat(),
                    buf.readFloat(),
                    buf.readFloat()
            )
    );

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}

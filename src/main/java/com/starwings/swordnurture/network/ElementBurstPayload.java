package com.starwings.swordnurture.network;

import com.starwings.swordnurture.SwordNurture;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

public record ElementBurstPayload(
        String elementId,
        int targetEntityId,
        double x,
        double y,
        double z,
        int attackerEntityId
) implements CustomPayload {
    public static final Id<ElementBurstPayload> ID =
            new Id<>(Identifier.of(SwordNurture.MOD_ID, "element_burst"));

    public static final PacketCodec<RegistryByteBuf, ElementBurstPayload> CODEC = PacketCodec.of(
            (value, buf) -> {
                buf.writeString(value.elementId());
                buf.writeVarInt(value.targetEntityId());
                buf.writeDouble(value.x());
                buf.writeDouble(value.y());
                buf.writeDouble(value.z());
                buf.writeVarInt(value.attackerEntityId());
            },
            buf -> new ElementBurstPayload(
                    buf.readString(),
                    buf.readVarInt(),
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readVarInt()
            )
    );

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}

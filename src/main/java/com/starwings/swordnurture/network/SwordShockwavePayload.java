package com.starwings.swordnurture.network;

import com.starwings.swordnurture.SwordNurture;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

public record SwordShockwavePayload(
        double x,
        double y,
        double z,
        float maxRadius
) implements CustomPayload {
    public static final Id<SwordShockwavePayload> ID =
            new Id<>(Identifier.of(SwordNurture.MOD_ID, "sword_shockwave"));

    public static final PacketCodec<RegistryByteBuf, SwordShockwavePayload> CODEC = PacketCodec.of(
            (value, buf) -> {
                buf.writeDouble(value.x());
                buf.writeDouble(value.y());
                buf.writeDouble(value.z());
                buf.writeFloat(value.maxRadius());
            },
            buf -> new SwordShockwavePayload(
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readFloat()
            )
    );

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}

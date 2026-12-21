package com.starwings.swordnurture.network;

import com.starwings.swordnurture.SwordNurture;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

public record SkyCleaveWavePayload(
        double startX,
        double startY,
        double startZ,
        double dirX,
        double dirY,
        double dirZ,
        boolean vertical,
        float halfSpan,
        float maxRange,
        float speedPerSec,
        int ownerEntityId,
        int swordItemRawId,
        float r,
        float g,
        float b
) implements CustomPayload {
    public static final Id<SkyCleaveWavePayload> ID =
            new Id<>(Identifier.of(SwordNurture.MOD_ID, "sky_cleave_wave"));

    public static final PacketCodec<RegistryByteBuf, SkyCleaveWavePayload> CODEC = PacketCodec.of(
            (value, buf) -> {
                buf.writeDouble(value.startX());
                buf.writeDouble(value.startY());
                buf.writeDouble(value.startZ());
                buf.writeDouble(value.dirX());
                buf.writeDouble(value.dirY());
                buf.writeDouble(value.dirZ());
                buf.writeBoolean(value.vertical());
                buf.writeFloat(value.halfSpan());
                buf.writeFloat(value.maxRange());
                buf.writeFloat(value.speedPerSec());
                buf.writeVarInt(value.ownerEntityId());
                buf.writeVarInt(value.swordItemRawId());
                buf.writeFloat(value.r());
                buf.writeFloat(value.g());
                buf.writeFloat(value.b());
            },
            buf -> new SkyCleaveWavePayload(
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readBoolean(),
                    buf.readFloat(),
                    buf.readFloat(),
                    buf.readFloat(),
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

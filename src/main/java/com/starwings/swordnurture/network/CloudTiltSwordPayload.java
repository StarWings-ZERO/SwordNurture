package com.starwings.swordnurture.network;

import com.starwings.swordnurture.SwordNurture;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/**
 * 「云剑·天倾」S2C 视觉与动画广播包。
 */
public record CloudTiltSwordPayload(
        int casterEntityId,
        double originX,
        double originY,
        double originZ,
        double impactX,
        double impactY,
        double impactZ,
        float yawDeg,
        float killRadius,
        float visualWaveRadius
) implements CustomPayload {
    public static final Id<CloudTiltSwordPayload> ID =
            new Id<>(Identifier.of(SwordNurture.MOD_ID, "cloud_tilt_sword"));

    public static final PacketCodec<RegistryByteBuf, CloudTiltSwordPayload> CODEC =
            PacketCodec.of(
                    (value, buf) -> {
                        buf.writeVarInt(value.casterEntityId);
                        buf.writeDouble(value.originX);
                        buf.writeDouble(value.originY);
                        buf.writeDouble(value.originZ);
                        buf.writeDouble(value.impactX);
                        buf.writeDouble(value.impactY);
                        buf.writeDouble(value.impactZ);
                        buf.writeFloat(value.yawDeg);
                        buf.writeFloat(value.killRadius);
                        buf.writeFloat(value.visualWaveRadius);
                    },
                    buf -> new CloudTiltSwordPayload(
                            buf.readVarInt(),
                            buf.readDouble(),
                            buf.readDouble(),
                            buf.readDouble(),
                            buf.readDouble(),
                            buf.readDouble(),
                            buf.readDouble(),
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

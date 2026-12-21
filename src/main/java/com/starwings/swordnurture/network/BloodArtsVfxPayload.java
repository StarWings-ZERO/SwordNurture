package com.starwings.swordnurture.network;

import com.starwings.swordnurture.SwordNurture;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/**
 * 血魔系一次性 3D 剑气/血契/血海特效广播包。
 */
public record BloodArtsVfxPayload(
        int kind,
        int casterEntityId,
        double x,
        double y,
        double z,
        double tx,
        double ty,
        double tz,
        float yawDeg,
        float scale
) implements CustomPayload {
    public static final int KIND_BLOODTHIRST_SLASH = 1;
    public static final int KIND_SYMBIOSIS_PACT = 2;
    public static final int KIND_SYMBIOSIS_RESCUE = 3;
    public static final int KIND_CRIMSON_DOMAIN_OPEN = 4;
    public static final int KIND_CRIMSON_AVATAR_SLASH = 5;
    public static final int KIND_CRIMSON_FINALE_EXEC = 6;

    public static final Id<BloodArtsVfxPayload> ID =
            new Id<>(Identifier.of(SwordNurture.MOD_ID, "blood_arts_vfx"));

    public static final PacketCodec<RegistryByteBuf, BloodArtsVfxPayload> CODEC =
            PacketCodec.of(
                    (value, buf) -> {
                        buf.writeVarInt(value.kind);
                        buf.writeVarInt(value.casterEntityId);
                        buf.writeDouble(value.x);
                        buf.writeDouble(value.y);
                        buf.writeDouble(value.z);
                        buf.writeDouble(value.tx);
                        buf.writeDouble(value.ty);
                        buf.writeDouble(value.tz);
                        buf.writeFloat(value.yawDeg);
                        buf.writeFloat(value.scale);
                    },
                    buf -> new BloodArtsVfxPayload(
                            buf.readVarInt(),
                            buf.readVarInt(),
                            buf.readDouble(),
                            buf.readDouble(),
                            buf.readDouble(),
                            buf.readDouble(),
                            buf.readDouble(),
                            buf.readDouble(),
                            buf.readFloat(),
                            buf.readFloat()
                    )
            );

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}

package com.starwings.swordnurture.network;

import com.starwings.swordnurture.SwordNurture;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/**
 * 服务端 -> 客户端：身法系 3D 修仙剑气特效同步包。
 */
public record AgilityVfxPayload(
        int kind,
        double x,
        double y,
        double z,
        double tx,
        double ty,
        double tz,
        int swordItemRawId,
        float r,
        float g,
        float b,
        float scale
) implements CustomPayload {
    public static final int KIND_CLOUD_THRUST = 0;
    public static final int KIND_SWIFT_FOLLOW = 1;
    public static final int KIND_CLOUD_STEP = 2;
    public static final int KIND_CLOUD_COMBO = 3;
    public static final int KIND_CLOUD_SLAM = 4;

    public static final Id<AgilityVfxPayload> ID =
            new Id<>(Identifier.of(SwordNurture.MOD_ID, "agility_vfx"));

    public static final PacketCodec<RegistryByteBuf, AgilityVfxPayload> CODEC = PacketCodec.of(
            (v, buf) -> {
                buf.writeVarInt(v.kind());
                buf.writeDouble(v.x());
                buf.writeDouble(v.y());
                buf.writeDouble(v.z());
                buf.writeDouble(v.tx());
                buf.writeDouble(v.ty());
                buf.writeDouble(v.tz());
                buf.writeVarInt(v.swordItemRawId());
                buf.writeFloat(v.r());
                buf.writeFloat(v.g());
                buf.writeFloat(v.b());
                buf.writeFloat(v.scale());
            },
            buf -> new AgilityVfxPayload(
                    buf.readVarInt(),
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readVarInt(),
                    buf.readFloat(),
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

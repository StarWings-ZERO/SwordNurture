package com.starwings.swordnurture.network;

import com.starwings.swordnurture.SwordNurture;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.List;

public record FlashSlashVfxPayload(
        int ownerEntityId,
        List<Vec3d> pathPoints,
        float yaw,
        float pitch,
        boolean ridingSword,
        int itemRawId,
        float r, float g, float b,
        int dashTicks
) implements CustomPayload {
    public static final Id<FlashSlashVfxPayload> ID =
            new Id<>(Identifier.of(SwordNurture.MOD_ID, "flash_slash_vfx"));

    public static final PacketCodec<RegistryByteBuf, FlashSlashVfxPayload> CODEC = PacketCodec.of(
            (value, buf) -> {
                buf.writeVarInt(value.ownerEntityId());
                List<Vec3d> pts = value.pathPoints();
                int count = Math.min(pts.size(), 256);
                buf.writeVarInt(count);
                for (int i = 0; i < count; i++) {
                    Vec3d p = pts.get(i);
                    buf.writeDouble(p.x);
                    buf.writeDouble(p.y);
                    buf.writeDouble(p.z);
                }
                buf.writeFloat(value.yaw());
                buf.writeFloat(value.pitch());
                buf.writeBoolean(value.ridingSword());
                buf.writeVarInt(value.itemRawId());
                buf.writeFloat(value.r());
                buf.writeFloat(value.g());
                buf.writeFloat(value.b());
                buf.writeVarInt(value.dashTicks());
            },
            buf -> {
                int ownerId = buf.readVarInt();
                int count = buf.readVarInt();
                if (count < 0 || count > 256) {
                    throw new IllegalArgumentException("Invalid FlashSlashVfxPayload point count: " + count);
                }
                List<Vec3d> pts = new ArrayList<>(count);
                for (int i = 0; i < count; i++) {
                    pts.add(new Vec3d(buf.readDouble(), buf.readDouble(), buf.readDouble()));
                }
                return new FlashSlashVfxPayload(
                        ownerId,
                        pts,
                        buf.readFloat(),
                        buf.readFloat(),
                        buf.readBoolean(),
                        buf.readVarInt(),
                        buf.readFloat(), buf.readFloat(), buf.readFloat(),
                        buf.readVarInt()
                );
            }
    );

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}

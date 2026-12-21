package com.starwings.swordnurture.network;

import com.starwings.swordnurture.SwordNurture;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/**
 * 服务端 -> 客户端：64 把真实物理飞剑的紧凑定点快照同步包（单包 ~450 字节，避免 64 个独立实体卡顿）。
 */
public record SyncMyriadBladesPayload(
        int ownerEntityId,
        double originX,
        double originY,
        double originZ,
        byte[] flags,
        short[] relX,
        short[] relY,
        short[] relZ,
        byte[] dirX,
        byte[] dirY,
        byte[] dirZ
) implements CustomPayload {
    public static final int FLAG_VISIBLE = 1;
    public static final int FLAG_AIRBORNE = 2;

    public static final Id<SyncMyriadBladesPayload> ID =
            new Id<>(Identifier.of(SwordNurture.MOD_ID, "sync_myriad_blades"));

    public static final PacketCodec<RegistryByteBuf, SyncMyriadBladesPayload> CODEC = PacketCodec.of(
            (v, buf) -> {
                buf.writeVarInt(v.ownerEntityId());
                buf.writeDouble(v.originX());
                buf.writeDouble(v.originY());
                buf.writeDouble(v.originZ());
                int n = v.flags().length;
                buf.writeVarInt(n);
                for (int i = 0; i < n; i++) {
                    buf.writeByte(v.flags()[i]);
                    buf.writeShort(v.relX()[i]);
                    buf.writeShort(v.relY()[i]);
                    buf.writeShort(v.relZ()[i]);
                    buf.writeByte(v.dirX()[i]);
                    buf.writeByte(v.dirY()[i]);
                    buf.writeByte(v.dirZ()[i]);
                }
            },
            buf -> {
                int ownerId = buf.readVarInt();
                double ox = buf.readDouble();
                double oy = buf.readDouble();
                double oz = buf.readDouble();
                int n = Math.min(128, Math.max(0, buf.readVarInt()));
                byte[] flags = new byte[n];
                short[] rx = new short[n];
                short[] ry = new short[n];
                short[] rz = new short[n];
                byte[] dx = new byte[n];
                byte[] dy = new byte[n];
                byte[] dz = new byte[n];
                for (int i = 0; i < n; i++) {
                    flags[i] = buf.readByte();
                    rx[i] = buf.readShort();
                    ry[i] = buf.readShort();
                    rz[i] = buf.readShort();
                    dx[i] = buf.readByte();
                    dy[i] = buf.readByte();
                    dz[i] = buf.readByte();
                }
                return new SyncMyriadBladesPayload(ownerId, ox, oy, oz, flags, rx, ry, rz, dx, dy, dz);
            }
    );

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}

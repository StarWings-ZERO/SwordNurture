package com.starwings.swordnurture.network;

import com.starwings.swordnurture.SwordNurture;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/**
 * 服务端 -> 客户端：「万剑归宗」全状态同步包（驱动 36 把虚拟灵剑、剑阵插地攻击目标、锁定标与合体巨剑）。
 */
public record SyncMyriadSwordsPayload(
        int ownerEntityId,
        int mode,
        double arrayX,
        double arrayY,
        double arrayZ,
        int lockedTargetId,
        boolean forceLocked,
        float controlDist,
        int swordItemRawId,
        float r,
        float g,
        float b,
        int[] arrayTargetIds,
        boolean hostedHasFlight,
        String hostedElementId,
        boolean hostedElementActive,
        int giantSlashSeq,
        float giantSlashDirX,
        float giantSlashDirY,
        float giantSlashDirZ,
        boolean hostileOnly
) implements CustomPayload {
    public static final int MODE_INACTIVE = 0;
    public static final int MODE_ARRAY = 1;
    public static final int MODE_SWARM = 2;
    public static final int MODE_GIANT_SWORD = 3;
    public static final int MODE_ORBIT = 4;

    public static final Id<SyncMyriadSwordsPayload> ID =
            new Id<>(Identifier.of(SwordNurture.MOD_ID, "sync_myriad_swords"));

    public static final PacketCodec<RegistryByteBuf, SyncMyriadSwordsPayload> CODEC = PacketCodec.of(
            (v, buf) -> {
                buf.writeVarInt(v.ownerEntityId());
                buf.writeVarInt(v.mode());
                buf.writeDouble(v.arrayX());
                buf.writeDouble(v.arrayY());
                buf.writeDouble(v.arrayZ());
                buf.writeVarInt(v.lockedTargetId());
                buf.writeBoolean(v.forceLocked());
                buf.writeFloat(v.controlDist());
                buf.writeVarInt(v.swordItemRawId());
                buf.writeFloat(v.r());
                buf.writeFloat(v.g());
                buf.writeFloat(v.b());
                int[] ids = v.arrayTargetIds() != null ? v.arrayTargetIds() : new int[0];
                buf.writeVarInt(ids.length);
                for (int id : ids) {
                    buf.writeVarInt(id);
                }
                buf.writeBoolean(v.hostedHasFlight());
                buf.writeString(v.hostedElementId() != null ? v.hostedElementId() : "");
                buf.writeBoolean(v.hostedElementActive());
                buf.writeVarInt(v.giantSlashSeq());
                buf.writeFloat(v.giantSlashDirX());
                buf.writeFloat(v.giantSlashDirY());
                buf.writeFloat(v.giantSlashDirZ());
                buf.writeBoolean(v.hostileOnly());
            },
            buf -> {
                int ownerId = buf.readVarInt();
                int mode = buf.readVarInt();
                double ax = buf.readDouble();
                double ay = buf.readDouble();
                double az = buf.readDouble();
                int lockedId = buf.readVarInt();
                boolean forceLocked = buf.readBoolean();
                float dist = buf.readFloat();
                int itemRawId = buf.readVarInt();
                float r = buf.readFloat();
                float g = buf.readFloat();
                float b = buf.readFloat();
                int len = Math.min(16, Math.max(0, buf.readVarInt()));
                int[] ids = new int[len];
                for (int i = 0; i < len; i++) {
                    ids[i] = buf.readVarInt();
                }
                boolean hasFlight = buf.readBoolean();
                String elemId = buf.readString(64);
                boolean elemActive = buf.readBoolean();
                int slashSeq = buf.readVarInt();
                float sdx = buf.readFloat();
                float sdy = buf.readFloat();
                float sdz = buf.readFloat();
                boolean hostileOnly = buf.readBoolean();
                return new SyncMyriadSwordsPayload(
                        ownerId, mode, ax, ay, az, lockedId, forceLocked, dist, itemRawId, r, g, b, ids,
                        hasFlight, elemId, elemActive, slashSeq, sdx, sdy, sdz, hostileOnly
                );
            }
    );

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}

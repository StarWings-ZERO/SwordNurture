package com.starwings.swordnurture.network;

import com.starwings.swordnurture.SwordNurture;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/**
 * 服务端同步玩家血魔系实时状态（煞气层数、共生血契、血海修罗领域）。
 */
public record SyncBloodArtsStatePayload(
        int playerEntityId,
        int auraStacks,
        boolean symbiosisActive,
        int symbiosisRealm,
        boolean domainActive,
        double domainX,
        double domainY,
        double domainZ,
        float domainRadius,
        int domainRemainingTicks,
        int domainMaxTicks
) implements CustomPayload {
    public static final Id<SyncBloodArtsStatePayload> ID =
            new Id<>(Identifier.of(SwordNurture.MOD_ID, "sync_blood_arts_state"));

    public static final PacketCodec<RegistryByteBuf, SyncBloodArtsStatePayload> CODEC =
            PacketCodec.of(
                    (value, buf) -> {
                        buf.writeVarInt(value.playerEntityId);
                        buf.writeVarInt(value.auraStacks);
                        buf.writeBoolean(value.symbiosisActive);
                        buf.writeVarInt(value.symbiosisRealm);
                        buf.writeBoolean(value.domainActive);
                        buf.writeDouble(value.domainX);
                        buf.writeDouble(value.domainY);
                        buf.writeDouble(value.domainZ);
                        buf.writeFloat(value.domainRadius);
                        buf.writeVarInt(value.domainRemainingTicks);
                        buf.writeVarInt(value.domainMaxTicks);
                    },
                    buf -> new SyncBloodArtsStatePayload(
                            buf.readVarInt(),
                            buf.readVarInt(),
                            buf.readBoolean(),
                            buf.readVarInt(),
                            buf.readBoolean(),
                            buf.readDouble(),
                            buf.readDouble(),
                            buf.readDouble(),
                            buf.readFloat(),
                            buf.readVarInt(),
                            buf.readVarInt()
                    )
            );

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}

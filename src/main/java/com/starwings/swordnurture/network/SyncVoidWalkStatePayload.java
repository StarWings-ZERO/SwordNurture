package com.starwings.swordnurture.network;

import com.starwings.swordnurture.SwordNurture;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/**
 * 同步「斩破虚空」虚空行走状态与挥剑动作触发包。
 */
public record SyncVoidWalkStatePayload(
        int playerEntityId,
        boolean active,
        int spiritEnergy,
        int maxSpiritEnergy,
        int drainPerSec,
        boolean canExitHere,
        boolean triggerSlashAnim
) implements CustomPayload {
    public static final Id<SyncVoidWalkStatePayload> ID =
            new Id<>(Identifier.of(SwordNurture.MOD_ID, "sync_void_walk_state"));

    public static final PacketCodec<RegistryByteBuf, SyncVoidWalkStatePayload> CODEC = PacketCodec.of(
            (value, buf) -> {
                buf.writeVarInt(value.playerEntityId());
                buf.writeBoolean(value.active());
                buf.writeVarInt(value.spiritEnergy());
                buf.writeVarInt(value.maxSpiritEnergy());
                buf.writeVarInt(value.drainPerSec());
                buf.writeBoolean(value.canExitHere());
                buf.writeBoolean(value.triggerSlashAnim());
            },
            buf -> new SyncVoidWalkStatePayload(
                    buf.readVarInt(),
                    buf.readBoolean(),
                    buf.readVarInt(),
                    buf.readVarInt(),
                    buf.readVarInt(),
                    buf.readBoolean(),
                    buf.readBoolean()
            )
    );

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}

package com.starwings.swordnurture.network;

import com.starwings.swordnurture.SwordNurture;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public record SyncRecallListPayload(List<RecallOption> options) implements CustomPayload {
    public static final Id<SyncRecallListPayload> ID =
            new Id<>(Identifier.of(SwordNurture.MOD_ID, "sync_recall_list"));

    public static final PacketCodec<RegistryByteBuf, SyncRecallListPayload> CODEC = PacketCodec.of(
            (value, buf) -> {
                List<RecallOption> list = value.options();
                int count = Math.min(list.size(), 32);
                buf.writeVarInt(count);
                for (int i = 0; i < count; i++) {
                    RecallOption opt = list.get(i);
                    buf.writeUuid(opt.swordId());
                    buf.writeString(opt.swordName());
                    buf.writeVarInt(opt.realm());
                    buf.writeBoolean(opt.fromGround());
                    buf.writeBoolean(opt.hasWorldBreaker());
                    buf.writeBoolean(opt.sameDimension());
                    buf.writeVarInt(opt.distanceBlocks());
                    buf.writeString(opt.dimLabel());
                    buf.writeVarInt(opt.spiritEnergy());
                    buf.writeVarInt(opt.spiritCost());
                }
            },
            buf -> {
                int count = buf.readVarInt();
                if (count < 0 || count > 32) {
                    throw new IllegalArgumentException("Invalid SyncRecallListPayload option count: " + count);
                }
                List<RecallOption> list = new ArrayList<>(count);
                for (int i = 0; i < count; i++) {
                    list.add(new RecallOption(
                            buf.readUuid(),
                            buf.readString(),
                            buf.readVarInt(),
                            buf.readBoolean(),
                            buf.readBoolean(),
                            buf.readBoolean(),
                            buf.readVarInt(),
                            buf.readString(),
                            buf.readVarInt(),
                            buf.readVarInt()
                    ));
                }
                return new SyncRecallListPayload(list);
            }
    );

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }

    public record RecallOption(
            UUID swordId,
            String swordName,
            int realm,
            boolean fromGround,
            boolean hasWorldBreaker,
            boolean sameDimension,
            int distanceBlocks,
            String dimLabel,
            int spiritEnergy,
            int spiritCost
    ) {
        public boolean hasEnoughSpirit() {
            return spiritEnergy >= spiritCost;
        }
    }
}

package com.starwings.swordnurture.network;

import com.starwings.swordnurture.SwordNurture;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

import java.util.UUID;

public record RecallSwordPayload(boolean hasTarget, UUID targetSwordId) implements CustomPayload {
    public static final UUID NIL_UUID = new UUID(0L, 0L);
    public static final RecallSwordPayload DEFAULT = new RecallSwordPayload(false, NIL_UUID);

    public static final Id<RecallSwordPayload> ID =
            new Id<>(Identifier.of(SwordNurture.MOD_ID, "recall_sword"));
    public static final PacketCodec<RegistryByteBuf, RecallSwordPayload> CODEC = PacketCodec.of(
            (value, buf) -> {
                buf.writeBoolean(value.hasTarget());
                if (value.hasTarget()) {
                    buf.writeUuid(value.targetSwordId() != null ? value.targetSwordId() : NIL_UUID);
                }
            },
            buf -> {
                boolean hasTarget = buf.readBoolean();
                UUID id = hasTarget ? buf.readUuid() : NIL_UUID;
                return new RecallSwordPayload(hasTarget, id);
            }
    );

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}

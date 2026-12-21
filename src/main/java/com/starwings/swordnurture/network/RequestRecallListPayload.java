package com.starwings.swordnurture.network;

import com.starwings.swordnurture.SwordNurture;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

public record RequestRecallListPayload() implements CustomPayload {
    public static final RequestRecallListPayload INSTANCE = new RequestRecallListPayload();
    public static final Id<RequestRecallListPayload> ID =
            new Id<>(Identifier.of(SwordNurture.MOD_ID, "request_recall_list"));
    public static final PacketCodec<RegistryByteBuf, RequestRecallListPayload> CODEC =
            PacketCodec.unit(INSTANCE);

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}

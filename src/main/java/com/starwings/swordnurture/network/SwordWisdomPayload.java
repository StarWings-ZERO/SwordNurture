package com.starwings.swordnurture.network;

import com.starwings.swordnurture.SwordNurture;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

public record SwordWisdomPayload(
        String swordName,
        String temperament,
        String message,
        boolean urgent
) implements CustomPayload {
    public static final Id<SwordWisdomPayload> ID =
            new Id<>(Identifier.of(SwordNurture.MOD_ID, "sword_wisdom"));
    public static final PacketCodec<RegistryByteBuf, SwordWisdomPayload> CODEC =
            PacketCodec.tuple(
                    PacketCodecs.STRING, SwordWisdomPayload::swordName,
                    PacketCodecs.STRING, SwordWisdomPayload::temperament,
                    PacketCodecs.STRING, SwordWisdomPayload::message,
                    PacketCodecs.BOOL, SwordWisdomPayload::urgent,
                    SwordWisdomPayload::new
            );

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}

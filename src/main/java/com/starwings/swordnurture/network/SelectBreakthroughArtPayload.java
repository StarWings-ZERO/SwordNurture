package com.starwings.swordnurture.network;

import com.starwings.swordnurture.SwordNurture;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;

public record SelectBreakthroughArtPayload(BlockPos altarPos, int choiceIndex) implements CustomPayload {
    public static final Id<SelectBreakthroughArtPayload> ID =
            new Id<>(Identifier.of(SwordNurture.MOD_ID, "select_breakthrough_art"));

    public static final PacketCodec<RegistryByteBuf, SelectBreakthroughArtPayload> CODEC = PacketCodec.tuple(
            BlockPos.PACKET_CODEC, SelectBreakthroughArtPayload::altarPos,
            PacketCodecs.VAR_INT, SelectBreakthroughArtPayload::choiceIndex,
            SelectBreakthroughArtPayload::new
    );

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}
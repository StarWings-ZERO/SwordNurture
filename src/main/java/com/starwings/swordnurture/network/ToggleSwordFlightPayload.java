package com.starwings.swordnurture.network;

import com.starwings.swordnurture.SwordNurture;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

public record ToggleSwordFlightPayload() implements CustomPayload {
    public static final ToggleSwordFlightPayload INSTANCE = new ToggleSwordFlightPayload();
    public static final Id<ToggleSwordFlightPayload> ID =
            new Id<>(Identifier.of(SwordNurture.MOD_ID, "toggle_sword_flight"));
    public static final PacketCodec<RegistryByteBuf, ToggleSwordFlightPayload> CODEC =
            PacketCodec.unit(INSTANCE);

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}

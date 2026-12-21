package com.starwings.swordnurture.network;

import com.starwings.swordnurture.SwordNurture;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

public record FlashSlashExecutePayload(float yaw) implements CustomPayload {
    public static final Id<FlashSlashExecutePayload> ID =
            new Id<>(Identifier.of(SwordNurture.MOD_ID, "flash_slash_execute"));

    public static final PacketCodec<RegistryByteBuf, FlashSlashExecutePayload> CODEC = PacketCodec.of(
            (value, buf) -> buf.writeFloat(value.yaw()),
            buf -> new FlashSlashExecutePayload(buf.readFloat())
    );

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}

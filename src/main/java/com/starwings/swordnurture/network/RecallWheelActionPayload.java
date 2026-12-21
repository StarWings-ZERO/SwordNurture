package com.starwings.swordnurture.network;

import com.starwings.swordnurture.SwordNurture;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/**
 * V 键「剑来轮盘」操作包：
 * 0 = 剑来·召剑，1 = 剑归主坛，2 = 定坛为归（绑定专属主剑坛）。
 */
public record RecallWheelActionPayload(int action) implements CustomPayload {
    public static final int ACTION_RECALL = 0;
    public static final int ACTION_RETURN = 1;
    public static final int ACTION_BIND_ALTAR = 2;
    public static final int ACTION_TOGGLE = 3;

    public static final Id<RecallWheelActionPayload> ID =
            new Id<>(Identifier.of(SwordNurture.MOD_ID, "recall_wheel_action"));

    public static final PacketCodec<RegistryByteBuf, RecallWheelActionPayload> CODEC = PacketCodec.tuple(
            PacketCodecs.VAR_INT, RecallWheelActionPayload::action,
            RecallWheelActionPayload::new
    );

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}

package com.starwings.swordnurture.network;

import com.starwings.swordnurture.SwordNurture;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/**
 * 客户端 -> 服务端：「万剑归宗」形态切换、强制锁定、收阵与飞剑/巨剑操控同步包。
 */
public record MyriadSwordsActionPayload(
        int action,
        float controlDist,
        float angularSpeedDeg
) implements CustomPayload {
    public static final int ACTION_TO_SWARM = 0;
    public static final int ACTION_TOGGLE_LOCK = 1;
    public static final int ACTION_TO_GIANT = 2;
    public static final int ACTION_RETURN_ARRAY = 3;
    public static final int ACTION_CLOSE = 4;
    public static final int ACTION_CONTROL_SYNC = 5;
    public static final int ACTION_TOGGLE_ORBIT = 6;
    public static final int ACTION_TOGGLE_HOSTILE_ONLY = 7;

    public static final Id<MyriadSwordsActionPayload> ID =
            new Id<>(Identifier.of(SwordNurture.MOD_ID, "myriad_swords_action"));

    public static final PacketCodec<RegistryByteBuf, MyriadSwordsActionPayload> CODEC = PacketCodec.of(
            (v, buf) -> {
                buf.writeVarInt(v.action());
                buf.writeFloat(v.controlDist());
                buf.writeFloat(v.angularSpeedDeg());
            },
            buf -> new MyriadSwordsActionPayload(
                    buf.readVarInt(),
                    buf.readFloat(),
                    buf.readFloat()
            )
    );

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}

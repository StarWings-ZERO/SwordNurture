package com.starwings.swordnurture.network;

import com.starwings.swordnurture.SwordNurture;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/**
 * 客户端 -> 服务端：身法系仙品神通「剑舞流云」WASD 踏剑腾挪、定速流云滑翔与空中云坠下劈操作包。
 */
public record CloudDanceActionPayload(
        int action,
        float moveForward,
        float moveStrafe
) implements CustomPayload {
    public static final int ACTION_AIR_STEP = 0;
    public static final int ACTION_GLIDE_TICK = 1;
    public static final int ACTION_GROUND_STEP = 2;
    public static final int ACTION_CLOUD_SLAM = 3;

    public static final Id<CloudDanceActionPayload> ID =
            new Id<>(Identifier.of(SwordNurture.MOD_ID, "cloud_dance_action"));

    public static final PacketCodec<RegistryByteBuf, CloudDanceActionPayload> CODEC = PacketCodec.of(
            (v, buf) -> {
                buf.writeVarInt(v.action());
                buf.writeFloat(v.moveForward());
                buf.writeFloat(v.moveStrafe());
            },
            buf -> new CloudDanceActionPayload(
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

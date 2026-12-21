package com.starwings.swordnurture.network;

import com.starwings.swordnurture.SwordNurture;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/**
 * 客户端在「裂穹一剑」蓄势状态中发送的操作包：
 * <ul>
 *     <li>{@code 0}: 右键切换横向/纵向劈砍</li>
 *     <li>{@code 1}: 左键挥剑斩出巨型剑气</li>
 *     <li>{@code 2}: 取消蓄势（如按潜行或切换物品）</li>
 * </ul>
 */
public record SkyCleaveActionPayload(int action) implements CustomPayload {
    public static final int ACTION_TOGGLE_AXIS = 0;
    public static final int ACTION_RELEASE = 1;
    public static final int ACTION_CANCEL = 2;

    public static final Id<SkyCleaveActionPayload> ID =
            new Id<>(Identifier.of(SwordNurture.MOD_ID, "sky_cleave_action"));

    public static final PacketCodec<RegistryByteBuf, SkyCleaveActionPayload> CODEC = PacketCodec.of(
            (value, buf) -> buf.writeVarInt(value.action()),
            buf -> new SkyCleaveActionPayload(buf.readVarInt())
    );

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}

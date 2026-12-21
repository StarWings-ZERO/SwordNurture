package com.starwings.swordnurture.network;

import com.starwings.swordnurture.SwordNurture;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/**
 * 守护系修仙剑气 3D 视效同步包：
 * <ul>
 *     <li>{@link #KIND_AEGIS_BURST}：「剑罡震锋」八方剑芒齐发 + 护体道纹罡环；</li>
 *     <li>{@link #KIND_ARMOR_BREAKER}：「破甲重剑」炽金断甲重剑芒 + 碎甲裂纹；</li>
 *     <li>{@link #KIND_ARRAY_SLASH}：「插剑成阵」阵眼引动交叉剑气斩击敌人/截矢。</li>
 * </ul>
 */
public record GuardianVfxPayload(
        int kind,
        double x,
        double y,
        double z,
        double tx,
        double ty,
        double tz,
        float r,
        float g,
        float b,
        float scale
) implements CustomPayload {
    public static final int KIND_AEGIS_BURST = 0;
    public static final int KIND_ARMOR_BREAKER = 1;
    public static final int KIND_ARRAY_SLASH = 2;

    public static final Id<GuardianVfxPayload> ID =
            new Id<>(Identifier.of(SwordNurture.MOD_ID, "guardian_vfx"));

    public static final PacketCodec<RegistryByteBuf, GuardianVfxPayload> CODEC = PacketCodec.of(
            (v, buf) -> {
                buf.writeVarInt(v.kind());
                buf.writeDouble(v.x());
                buf.writeDouble(v.y());
                buf.writeDouble(v.z());
                buf.writeDouble(v.tx());
                buf.writeDouble(v.ty());
                buf.writeDouble(v.tz());
                buf.writeFloat(v.r());
                buf.writeFloat(v.g());
                buf.writeFloat(v.b());
                buf.writeFloat(v.scale());
            },
            buf -> new GuardianVfxPayload(
                    buf.readVarInt(),
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readDouble(),
                    buf.readFloat(),
                    buf.readFloat(),
                    buf.readFloat(),
                    buf.readFloat()
            )
    );

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}

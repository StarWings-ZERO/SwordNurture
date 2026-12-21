package com.starwings.swordnurture.network;

import com.starwings.swordnurture.SwordNurture;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/**
 * 双向轻量动画状态同步包（C2S 仅在状态变化时上报，S2C 广播给 96 格内其他玩家）：
 * 解决「瞬身斩蓄力」「剑舞流云踏剑/滑翔/下劈/突刺」在他人视角无动画与无滑翔拖尾的问题。
 */
public record SyncPlayerAnimStatePayload(int playerEntityId, int animCode, boolean active) implements CustomPayload {
    public static final int ANIM_FLASH_PREVIEW = 1;
    public static final int ANIM_CLOUD_GLIDE = 2;
    public static final int ANIM_CLOUD_DIVE = 3;
    public static final int ANIM_CLOUD_STEP = 4;
    public static final int ANIM_CLOUD_THRUST = 5;

    public static final Id<SyncPlayerAnimStatePayload> ID =
            new Id<>(Identifier.of(SwordNurture.MOD_ID, "sync_player_anim_state"));

    public static final PacketCodec<RegistryByteBuf, SyncPlayerAnimStatePayload> CODEC = PacketCodec.tuple(
            PacketCodecs.VAR_INT, SyncPlayerAnimStatePayload::playerEntityId,
            PacketCodecs.VAR_INT, SyncPlayerAnimStatePayload::animCode,
            PacketCodecs.BOOL, SyncPlayerAnimStatePayload::active,
            SyncPlayerAnimStatePayload::new
    );

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}

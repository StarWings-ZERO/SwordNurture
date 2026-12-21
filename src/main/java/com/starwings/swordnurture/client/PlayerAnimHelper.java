package com.starwings.swordnurture.client;

import dev.kosmx.playerAnim.api.layered.IAnimation;
import dev.kosmx.playerAnim.api.layered.KeyframeAnimationPlayer;
import dev.kosmx.playerAnim.api.layered.ModifierLayer;
import dev.kosmx.playerAnim.core.data.KeyframeAnimation;
import dev.kosmx.playerAnim.core.util.Ease;
import dev.kosmx.playerAnim.minecraftApi.PlayerAnimationAccess;
import dev.kosmx.playerAnim.minecraftApi.PlayerAnimationFactory;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.util.Identifier;
import org.jetbrains.annotations.Nullable;

/**
 * {@code playerAnimator} 动画图层与关键帧构建共用辅助类：
 * 统一按优先级管理各神通的 {@link ModifierLayer}，避免各自写入时互相覆盖骨骼姿态。
 */
public final class PlayerAnimHelper {
    private PlayerAnimHelper() {
    }

    public static void registerLayer(Identifier id, int priority) {
        PlayerAnimationFactory.ANIMATION_DATA_FACTORY.registerFactory(
                id,
                priority,
                player -> new ModifierLayer<>()
        );
    }

    @SuppressWarnings("unchecked")
    public static @Nullable ModifierLayer<IAnimation> getLayer(
            @Nullable AbstractClientPlayerEntity player,
            Identifier id
    ) {
        if (player == null) {
            return null;
        }
        IAnimation anim = PlayerAnimationAccess.getPlayerAssociatedData(player).get(id);
        if (anim instanceof ModifierLayer<?> layer) {
            return (ModifierLayer<IAnimation>) layer;
        }
        return null;
    }

    public static boolean isLayerActive(@Nullable AbstractClientPlayerEntity player, Identifier id) {
        ModifierLayer<IAnimation> layer = getLayer(player, id);
        return layer != null && layer.isActive();
    }

    public static boolean isPlayingAnim(ModifierLayer<IAnimation> layer, KeyframeAnimation target) {
        return layer.getAnimation() instanceof KeyframeAnimationPlayer kap
                && kap.getData() == target
                && kap.isActive();
    }

    public static void clearModifiers(ModifierLayer<?> layer) {
        while (layer.size() > 0) {
            layer.removeModifier(0);
        }
    }

    public static void addDeg(
            KeyframeAnimation.StateCollection.State state,
            int tick,
            float deg,
            Ease ease
    ) {
        state.addKeyFrame(tick, deg, ease, 0, true);
    }

    public static void addVal(
            KeyframeAnimation.StateCollection.State state,
            int tick,
            float val,
            Ease ease
    ) {
        state.addKeyFrame(tick, val, ease);
    }
}

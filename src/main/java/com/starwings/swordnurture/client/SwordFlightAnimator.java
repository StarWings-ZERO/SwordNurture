package com.starwings.swordnurture.client;

import com.starwings.swordnurture.SwordNurture;
import dev.kosmx.playerAnim.api.firstPerson.FirstPersonMode;
import dev.kosmx.playerAnim.api.layered.IAnimation;
import dev.kosmx.playerAnim.api.layered.KeyframeAnimationPlayer;
import dev.kosmx.playerAnim.api.layered.ModifierLayer;
import dev.kosmx.playerAnim.api.layered.modifier.AbstractFadeModifier;
import dev.kosmx.playerAnim.core.data.AnimationFormat;
import dev.kosmx.playerAnim.core.data.KeyframeAnimation;
import dev.kosmx.playerAnim.core.util.Ease;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.util.Identifier;
import org.jetbrains.annotations.Nullable;

import static com.starwings.swordnurture.client.PlayerAnimHelper.addDeg;

/**
 * 基于 {@code playerAnimator} 驱动「御剑飞行」站姿：
 * <ul>
 *     <li>双腿站直并顺剑身微张稳立，上身保持挺拔，头部偏置由 {@link com.starwings.swordnurture.mixin.SwordFlightPlayerModelMixin} 维持；</li>
 *     <li>空手时双手屈肘背在身后；</li>
 *     <li>主手持有物品或挥手时仅保留左手背于身后，右手完全交还原版正常持物与挥动动作。</li>
 * </ul>
 */
public final class SwordFlightAnimator {
    public static final Identifier LAYER_ID = Identifier.of(SwordNurture.MOD_ID, "sword_flight");

    private static final KeyframeAnimation FLIGHT_STANCE_EMPTY = buildFlightStance(true);
    private static final KeyframeAnimation FLIGHT_STANCE_HOLDING = buildFlightStance(false);

    private static boolean registered = false;

    private SwordFlightAnimator() {
    }

    public static void register() {
        if (registered) {
            return;
        }
        registered = true;
        PlayerAnimHelper.registerLayer(LAYER_ID, 900);
    }

    public static void syncFlightState(
            @Nullable AbstractClientPlayerEntity player,
            boolean flying,
            boolean holdingMainItem
    ) {
        ModifierLayer<IAnimation> layer = PlayerAnimHelper.getLayer(player, LAYER_ID);
        if (layer == null) {
            return;
        }
        if (flying) {
            KeyframeAnimation target = holdingMainItem ? FLIGHT_STANCE_HOLDING : FLIGHT_STANCE_EMPTY;
            if (!PlayerAnimHelper.isPlayingAnim(layer, target)) {
                layer.replaceAnimationWithFade(
                        AbstractFadeModifier.standardFadeIn(3, Ease.OUTCUBIC),
                        new KeyframeAnimationPlayer(target)
                                .setFirstPersonMode(FirstPersonMode.NONE)
                );
            }
        } else if (PlayerAnimHelper.isPlayingAnim(layer, FLIGHT_STANCE_EMPTY)
                || PlayerAnimHelper.isPlayingAnim(layer, FLIGHT_STANCE_HOLDING)) {
            layer.replaceAnimationWithFade(
                    AbstractFadeModifier.standardFadeIn(4, Ease.INOUTSINE),
                    null
            );
        }
    }

    public static boolean isFlying(@Nullable AbstractClientPlayerEntity player) {
        return PlayerAnimHelper.isLayerActive(player, LAYER_ID);
    }

    private static KeyframeAnimation buildFlightStance(boolean claspRightArm) {
        var b = new KeyframeAnimation.AnimationBuilder(AnimationFormat.UNKNOWN);
        b.beginTick = 0;
        b.endTick = 40;
        b.stopTick = 42;
        b.isLooped = true;
        b.returnTick = 0;
        b.isEasingBefore = false;

        // 双腿站直（不弯膝、不弯腰），仅沿剑身略微外展双脚稳立
        addDeg(b.rightLeg.pitch, 0, 2f, Ease.LINEAR);
        addDeg(b.rightLeg.roll, 0, 10f, Ease.LINEAR);

        addDeg(b.leftLeg.pitch, 0, -2f, Ease.LINEAR);
        addDeg(b.leftLeg.roll, 0, -10f, Ease.LINEAR);

        // 左臂始终自然屈肘向脊柱中线背在身后（IBendable 使用正向 bendAxis，负角度使左臂向内并拢）
        addDeg(b.leftArm.pitch, 0, 28f, Ease.INOUTSINE);
        addDeg(b.leftArm.yaw, 0, -10f, Ease.INOUTSINE);
        addDeg(b.leftArm.roll, 0, 16f, Ease.INOUTSINE);
        addDeg(b.leftArm.bendDirection, 0, -65f, Ease.LINEAR);
        addDeg(b.leftArm.bend, 0, -22f, Ease.INOUTSINE);
        addDeg(b.leftArm.bend, 20, -24f, Ease.INOUTSINE);
        addDeg(b.leftArm.bend, 40, -22f, Ease.INOUTSINE);

        // 仅当空手时才将右臂也向脊柱中线弯折并拢在背后；持有物品时留空右臂关键帧，交还原版正常持物动作
        if (claspRightArm) {
            addDeg(b.rightArm.pitch, 0, 28f, Ease.INOUTSINE);
            addDeg(b.rightArm.yaw, 0, 10f, Ease.INOUTSINE);
            addDeg(b.rightArm.roll, 0, -16f, Ease.INOUTSINE);
            addDeg(b.rightArm.bendDirection, 0, 65f, Ease.LINEAR);
            addDeg(b.rightArm.bend, 0, -22f, Ease.INOUTSINE);
            addDeg(b.rightArm.bend, 20, -24f, Ease.INOUTSINE);
            addDeg(b.rightArm.bend, 40, -22f, Ease.INOUTSINE);
        }

        return b.optimizeEmote().build();
    }
}

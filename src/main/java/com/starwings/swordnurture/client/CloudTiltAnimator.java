package com.starwings.swordnurture.client;

import com.starwings.swordnurture.SwordNurture;
import dev.kosmx.playerAnim.api.firstPerson.FirstPersonConfiguration;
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
 * 「云剑·天倾」专属骨骼动作（{@code playerAnimator + bendy-lib}）：
 * <ul>
 *     <li>0~50 tick（云霄聚剑）：右臂擎剑直指苍穹、左手胸前结剑诀、仰首引云；</li>
 *     <li>52~76 tick（天倾劈落）：沉腰倾身、双臂合势自九霄轰然下压挥斩。</li>
 * </ul>
 */
public final class CloudTiltAnimator {
    public static final Identifier LAYER_ID = Identifier.of(SwordNurture.MOD_ID, "cloud_tilt_sword");

    private static final FirstPersonConfiguration CLOUD_FP_CONFIG =
            new FirstPersonConfiguration(true, false, true, false);

    private static final KeyframeAnimation RITUAL_ANIM = buildRitualAnim();
    private static boolean registered = false;

    private CloudTiltAnimator() {
    }

    public static void register() {
        if (registered) {
            return;
        }
        registered = true;
        PlayerAnimHelper.registerLayer(LAYER_ID, 1170);
    }

    public static void playRitual(@Nullable AbstractClientPlayerEntity player) {
        ModifierLayer<IAnimation> layer = PlayerAnimHelper.getLayer(player, LAYER_ID);
        if (layer == null) return;
        layer.replaceAnimationWithFade(
                AbstractFadeModifier.standardFadeIn(3, Ease.OUTCUBIC),
                new KeyframeAnimationPlayer(RITUAL_ANIM)
                        .setFirstPersonMode(FirstPersonMode.THIRD_PERSON_MODEL)
                        .setFirstPersonConfiguration(CLOUD_FP_CONFIG)
        );
    }

    private static KeyframeAnimation buildRitualAnim() {
        KeyframeAnimation.AnimationBuilder b = new KeyframeAnimation.AnimationBuilder(AnimationFormat.UNKNOWN);
        b.beginTick = 0;
        b.endTick = 84;
        b.stopTick = 85;
        b.isLooped = false;
        b.isEasingBefore = false;

        KeyframeAnimation.StateCollection torso = b.getOrCreatePart("torso");
        addDeg(torso.pitch, 0, 0f, Ease.LINEAR);
        addDeg(torso.pitch, 12, -16f, Ease.OUTCUBIC);
        addDeg(torso.pitch, 50, -20f, Ease.INOUTSINE);
        addDeg(torso.pitch, 72, 26f, Ease.INCUBIC);
        addDeg(torso.pitch, 84, 0f, Ease.OUTCUBIC);

        KeyframeAnimation.StateCollection rightArm = b.getOrCreatePart("rightArm");
        addDeg(rightArm.pitch, 0, -20f, Ease.LINEAR);
        addDeg(rightArm.pitch, 12, -168f, Ease.OUTCUBIC);
        addDeg(rightArm.pitch, 52, -172f, Ease.INOUTSINE);
        addDeg(rightArm.pitch, 72, -18f, Ease.INEXPO);
        addDeg(rightArm.pitch, 84, 0f, Ease.OUTCUBIC);
        addDeg(rightArm.roll, 0, 0f, Ease.LINEAR);
        addDeg(rightArm.roll, 12, 12f, Ease.OUTCUBIC);
        addDeg(rightArm.roll, 52, 16f, Ease.INOUTSINE);
        addDeg(rightArm.roll, 72, -8f, Ease.INEXPO);
        addDeg(rightArm.roll, 84, 0f, Ease.OUTCUBIC);

        KeyframeAnimation.StateCollection leftArm = b.getOrCreatePart("leftArm");
        addDeg(leftArm.pitch, 0, -10f, Ease.LINEAR);
        addDeg(leftArm.pitch, 12, -82f, Ease.OUTCUBIC);
        addDeg(leftArm.pitch, 52, -92f, Ease.INOUTSINE);
        addDeg(leftArm.pitch, 72, -25f, Ease.INEXPO);
        addDeg(leftArm.pitch, 84, 0f, Ease.OUTCUBIC);
        addDeg(leftArm.yaw, 0, 0f, Ease.LINEAR);
        addDeg(leftArm.yaw, 12, -38f, Ease.OUTCUBIC);
        addDeg(leftArm.yaw, 52, -42f, Ease.INOUTSINE);
        addDeg(leftArm.yaw, 72, 18f, Ease.INEXPO);
        addDeg(leftArm.yaw, 84, 0f, Ease.OUTCUBIC);

        return b.build();
    }
}

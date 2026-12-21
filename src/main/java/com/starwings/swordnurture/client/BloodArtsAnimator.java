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
import static com.starwings.swordnurture.client.PlayerAnimHelper.addVal;

/**
 * 基于 {@code playerAnimator + bendy-lib} 的血魔系定制骨骼动作：
 * <ul>
 *     <li>「共生」立契：左手按心划刃、右臂横剑振气；</li>
 *     <li>「血海修罗」开阵：沉身张臂蓄势后重剑贯地铺开血海；</li>
 *     <li>「血海归元」终结：横拉绝斩收剑合握，引动万血倒卷。</li>
 * </ul>
 */
public final class BloodArtsAnimator {
    public static final Identifier LAYER_ID = Identifier.of(SwordNurture.MOD_ID, "blood_arts");

    private static final FirstPersonConfiguration BLOOD_FP_CONFIG =
            new FirstPersonConfiguration(true, false, true, false);

    private static final KeyframeAnimation SYMBIOSIS_PACT_ANIM = buildSymbiosisPactAnim();
    private static final KeyframeAnimation CRIMSON_DOMAIN_ANIM = buildCrimsonDomainAnim();
    private static final KeyframeAnimation CRIMSON_FINALE_ANIM = buildCrimsonFinaleAnim();

    private static boolean registered = false;

    private BloodArtsAnimator() {
    }

    public static void register() {
        if (registered) {
            return;
        }
        registered = true;
        PlayerAnimHelper.registerLayer(LAYER_ID, 1160);
    }

    public static void playSymbiosisPact(@Nullable AbstractClientPlayerEntity player) {
        ModifierLayer<IAnimation> layer = PlayerAnimHelper.getLayer(player, LAYER_ID);
        if (layer == null) return;
        layer.replaceAnimationWithFade(
                AbstractFadeModifier.standardFadeIn(2, Ease.OUTCUBIC),
                new KeyframeAnimationPlayer(SYMBIOSIS_PACT_ANIM)
                        .setFirstPersonMode(FirstPersonMode.THIRD_PERSON_MODEL)
                        .setFirstPersonConfiguration(BLOOD_FP_CONFIG)
        );
    }

    public static void playCrimsonDomainCast(@Nullable AbstractClientPlayerEntity player) {
        ModifierLayer<IAnimation> layer = PlayerAnimHelper.getLayer(player, LAYER_ID);
        if (layer == null) return;
        layer.replaceAnimationWithFade(
                AbstractFadeModifier.standardFadeIn(2, Ease.OUTEXPO),
                new KeyframeAnimationPlayer(CRIMSON_DOMAIN_ANIM)
                        .setFirstPersonMode(FirstPersonMode.THIRD_PERSON_MODEL)
                        .setFirstPersonConfiguration(BLOOD_FP_CONFIG)
        );
    }

    public static void playCrimsonFinale(@Nullable AbstractClientPlayerEntity player) {
        ModifierLayer<IAnimation> layer = PlayerAnimHelper.getLayer(player, LAYER_ID);
        if (layer == null) return;
        layer.replaceAnimationWithFade(
                AbstractFadeModifier.standardFadeIn(1, Ease.OUTEXPO),
                new KeyframeAnimationPlayer(CRIMSON_FINALE_ANIM)
                        .setFirstPersonMode(FirstPersonMode.THIRD_PERSON_MODEL)
                        .setFirstPersonConfiguration(BLOOD_FP_CONFIG)
        );
    }

    private static KeyframeAnimation buildSymbiosisPactAnim() {
        KeyframeAnimation.AnimationBuilder b = new KeyframeAnimation.AnimationBuilder(AnimationFormat.UNKNOWN);
        b.beginTick = 0;
        b.endTick = 16;
        b.stopTick = 17;
        b.isLooped = false;
        b.isEasingBefore = false;

        KeyframeAnimation.StateCollection torso = b.getOrCreatePart("torso");
        addDeg(torso.pitch, 0, 0f, Ease.LINEAR);
        addDeg(torso.pitch, 5, 10f, Ease.OUTCUBIC);
        addDeg(torso.pitch, 10, -8f, Ease.OUTEXPO);
        addDeg(torso.pitch, 16, 0f, Ease.INOUTSINE);

        KeyframeAnimation.StateCollection rightArm = b.getOrCreatePart("rightArm");
        addDeg(rightArm.pitch, 0, -25f, Ease.LINEAR);
        addDeg(rightArm.pitch, 5, -72f, Ease.OUTCUBIC);
        addDeg(rightArm.pitch, 10, -110f, Ease.OUTEXPO);
        addDeg(rightArm.pitch, 16, 0f, Ease.INOUTSINE);
        addDeg(rightArm.yaw, 0, 0f, Ease.LINEAR);
        addDeg(rightArm.yaw, 5, 22f, Ease.OUTCUBIC);
        addDeg(rightArm.yaw, 10, -28f, Ease.OUTEXPO);
        addDeg(rightArm.yaw, 16, 0f, Ease.INOUTSINE);

        KeyframeAnimation.StateCollection leftArm = b.getOrCreatePart("leftArm");
        addDeg(leftArm.pitch, 0, -20f, Ease.LINEAR);
        addDeg(leftArm.pitch, 5, -68f, Ease.OUTCUBIC);
        addDeg(leftArm.pitch, 10, -35f, Ease.OUTEXPO);
        addDeg(leftArm.pitch, 16, 0f, Ease.INOUTSINE);
        addDeg(leftArm.yaw, 0, 0f, Ease.LINEAR);
        addDeg(leftArm.yaw, 5, -42f, Ease.OUTCUBIC);
        addDeg(leftArm.yaw, 10, 32f, Ease.OUTEXPO);
        addDeg(leftArm.yaw, 16, 0f, Ease.INOUTSINE);

        return b.build();
    }

    private static KeyframeAnimation buildCrimsonDomainAnim() {
        KeyframeAnimation.AnimationBuilder b = new KeyframeAnimation.AnimationBuilder(AnimationFormat.UNKNOWN);
        b.beginTick = 0;
        b.endTick = 20;
        b.stopTick = 21;
        b.isLooped = false;
        b.isEasingBefore = false;

        KeyframeAnimation.StateCollection body = b.getOrCreatePart("body");
        addVal(body.y, 0, 0.0f, Ease.LINEAR);
        addVal(body.y, 5, 0.18f, Ease.OUTCUBIC);
        addVal(body.y, 11, -0.14f, Ease.OUTEXPO);
        addVal(body.y, 20, 0.0f, Ease.INOUTSINE);

        KeyframeAnimation.StateCollection torso = b.getOrCreatePart("torso");
        addDeg(torso.pitch, 0, 0f, Ease.LINEAR);
        addDeg(torso.pitch, 5, -18f, Ease.OUTCUBIC);
        addDeg(torso.pitch, 11, 24f, Ease.OUTEXPO);
        addDeg(torso.pitch, 20, 0f, Ease.INOUTSINE);

        KeyframeAnimation.StateCollection rightArm = b.getOrCreatePart("rightArm");
        addDeg(rightArm.pitch, 0, -30f, Ease.LINEAR);
        addDeg(rightArm.pitch, 5, -148f, Ease.OUTCUBIC);
        addDeg(rightArm.pitch, 11, -12f, Ease.OUTEXPO);
        addDeg(rightArm.pitch, 20, 0f, Ease.INOUTSINE);
        addDeg(rightArm.roll, 0, 0f, Ease.LINEAR);
        addDeg(rightArm.roll, 5, 28f, Ease.OUTCUBIC);
        addDeg(rightArm.roll, 11, 14f, Ease.OUTEXPO);
        addDeg(rightArm.roll, 20, 0f, Ease.INOUTSINE);

        KeyframeAnimation.StateCollection leftArm = b.getOrCreatePart("leftArm");
        addDeg(leftArm.pitch, 0, -15f, Ease.LINEAR);
        addDeg(leftArm.pitch, 5, -110f, Ease.OUTCUBIC);
        addDeg(leftArm.pitch, 11, 24f, Ease.OUTEXPO);
        addDeg(leftArm.pitch, 20, 0f, Ease.INOUTSINE);
        addDeg(leftArm.roll, 0, 0f, Ease.LINEAR);
        addDeg(leftArm.roll, 5, -36f, Ease.OUTCUBIC);
        addDeg(leftArm.roll, 11, -26f, Ease.OUTEXPO);
        addDeg(leftArm.roll, 20, 0f, Ease.INOUTSINE);

        return b.build();
    }

    private static KeyframeAnimation buildCrimsonFinaleAnim() {
        KeyframeAnimation.AnimationBuilder b = new KeyframeAnimation.AnimationBuilder(AnimationFormat.UNKNOWN);
        b.beginTick = 0;
        b.endTick = 16;
        b.stopTick = 17;
        b.isLooped = false;
        b.isEasingBefore = false;

        KeyframeAnimation.StateCollection torso = b.getOrCreatePart("torso");
        addDeg(torso.yaw, 0, -28f, Ease.LINEAR);
        addDeg(torso.yaw, 6, 36f, Ease.OUTEXPO);
        addDeg(torso.yaw, 16, 0f, Ease.INOUTSINE);
        addDeg(torso.pitch, 0, 8f, Ease.LINEAR);
        addDeg(torso.pitch, 6, 16f, Ease.OUTEXPO);
        addDeg(torso.pitch, 16, 0f, Ease.INOUTSINE);

        KeyframeAnimation.StateCollection rightArm = b.getOrCreatePart("rightArm");
        addDeg(rightArm.pitch, 0, -95f, Ease.LINEAR);
        addDeg(rightArm.pitch, 6, -42f, Ease.OUTEXPO);
        addDeg(rightArm.pitch, 16, 0f, Ease.INOUTSINE);
        addDeg(rightArm.yaw, 0, -58f, Ease.LINEAR);
        addDeg(rightArm.yaw, 6, 62f, Ease.OUTEXPO);
        addDeg(rightArm.yaw, 16, 0f, Ease.INOUTSINE);

        KeyframeAnimation.StateCollection leftArm = b.getOrCreatePart("leftArm");
        addDeg(leftArm.pitch, 0, -45f, Ease.LINEAR);
        addDeg(leftArm.pitch, 6, -68f, Ease.OUTEXPO);
        addDeg(leftArm.pitch, 16, 0f, Ease.INOUTSINE);
        addDeg(leftArm.yaw, 0, -18f, Ease.LINEAR);
        addDeg(leftArm.yaw, 6, -34f, Ease.OUTEXPO);
        addDeg(leftArm.yaw, 16, 0f, Ease.INOUTSINE);

        return b.build();
    }
}

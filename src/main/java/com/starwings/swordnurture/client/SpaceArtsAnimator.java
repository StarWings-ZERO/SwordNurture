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
 * 基于 {@code playerAnimator}（KosmX Animation Library + BendyLib）驱动空间系神通玩家动作：
 * 支持膝盖（{@code rightLeg}/{@code leftLeg} bend）、手肘（{@code rightArm}/{@code leftArm} bend）、
 * 腰腹屈伸（{@code body} bend）以及手腕剑势（{@code rightItem} 旋转/微调）的全关节联动。
 */
public final class SpaceArtsAnimator {
    public static final Identifier LAYER_ID = Identifier.of(SwordNurture.MOD_ID, "space_arts");

    private static final FirstPersonConfiguration FLASH_FP_CONFIG =
            new FirstPersonConfiguration(true, false, true, false);

    private static final KeyframeAnimation FLASH_PREVIEW_ANIM = buildFlashPreviewAnim();
    private static final KeyframeAnimation FLASH_SLASH_ANIM = buildFlashSlashAnim();
    private static final KeyframeAnimation VOID_SLASH_ANIM = buildVoidSlashAnim();

    private static boolean registered = false;

    private SpaceArtsAnimator() {
    }

    public static void register() {
        if (registered) {
            return;
        }
        registered = true;
        PlayerAnimHelper.registerLayer(LAYER_ID, 1200);
    }

    /**
     * 控制按住 {@code C} 键期间的「居合拔刀蓄势」循环动作（曲膝、弯腰、曲肘收刀、手腕横锋）。
     */
    public static void setPreviewActive(@Nullable AbstractClientPlayerEntity player, boolean active) {
        ModifierLayer<IAnimation> layer = PlayerAnimHelper.getLayer(player, LAYER_ID);
        if (layer == null) {
            return;
        }
        boolean playingPreview = PlayerAnimHelper.isPlayingAnim(layer, FLASH_PREVIEW_ANIM);
        if (active) {
            if (!playingPreview) {
                layer.replaceAnimationWithFade(
                        AbstractFadeModifier.standardFadeIn(3, Ease.OUTCUBIC),
                        new KeyframeAnimationPlayer(FLASH_PREVIEW_ANIM)
                                .setFirstPersonMode(FirstPersonMode.THIRD_PERSON_MODEL)
                                .setFirstPersonConfiguration(FLASH_FP_CONFIG)
                );
            }
        } else if (playingPreview) {
            layer.replaceAnimationWithFade(
                    AbstractFadeModifier.standardFadeIn(4, Ease.INOUTSINE),
                    null
            );
        }
    }

    /**
     * 触发「瞬身斩」三段式关节挥剑动作：深蹲蓄力 -> 扭腰展肘甩腕横斩 -> 屈膝残心突进收势。
     */
    public static void playFlashSlash(@Nullable AbstractClientPlayerEntity player) {
        ModifierLayer<IAnimation> layer = PlayerAnimHelper.getLayer(player, LAYER_ID);
        if (layer == null) {
            return;
        }
        layer.replaceAnimationWithFade(
                AbstractFadeModifier.standardFadeIn(1, Ease.OUTQUAD),
                new KeyframeAnimationPlayer(FLASH_SLASH_ANIM)
                        .setFirstPersonMode(FirstPersonMode.THIRD_PERSON_MODEL)
                        .setFirstPersonConfiguration(FLASH_FP_CONFIG)
        );
    }

    public static void playVoidSlash(@Nullable AbstractClientPlayerEntity player) {
        ModifierLayer<IAnimation> layer = PlayerAnimHelper.getLayer(player, LAYER_ID);
        if (layer == null) {
            return;
        }
        layer.replaceAnimationWithFade(
                AbstractFadeModifier.standardFadeIn(1, Ease.OUTQUAD),
                new KeyframeAnimationPlayer(VOID_SLASH_ANIM)
                        .setFirstPersonMode(FirstPersonMode.THIRD_PERSON_MODEL)
                        .setFirstPersonConfiguration(FLASH_FP_CONFIG)
        );
    }

    public static boolean isPlayingSpaceAnim(@Nullable AbstractClientPlayerEntity player) {
        return PlayerAnimHelper.isLayerActive(player, LAYER_ID);
    }

    private static KeyframeAnimation buildFlashPreviewAnim() {
        var b = new KeyframeAnimation.AnimationBuilder(AnimationFormat.UNKNOWN);
        b.beginTick = 0;
        b.endTick = 20;
        b.stopTick = 22;
        b.isLooped = true;
        b.returnTick = 0;
        b.isEasingBefore = false;

        addVal(b.body.y, 0, -0.22f, Ease.INOUTSINE);
        addVal(b.body.y, 10, -0.25f, Ease.INOUTSINE);
        addVal(b.body.y, 20, -0.22f, Ease.INOUTSINE);

        addDeg(b.body.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.body.bend, 0, 24f, Ease.INOUTSINE);
        addDeg(b.body.bend, 10, 27f, Ease.INOUTSINE);
        addDeg(b.body.bend, 20, 24f, Ease.INOUTSINE);

        addDeg(b.body.yaw, 0, 18f, Ease.INOUTSINE);
        addDeg(b.torso.yaw, 0, 16f, Ease.INOUTSINE);
        addDeg(b.torso.yaw, 10, 19f, Ease.INOUTSINE);
        addDeg(b.torso.yaw, 20, 16f, Ease.INOUTSINE);

        addDeg(b.head.pitch, 0, 14f, Ease.INOUTSINE);
        addDeg(b.head.yaw, 0, -28f, Ease.INOUTSINE);

        addDeg(b.rightLeg.pitch, 0, -42f, Ease.INOUTSINE);
        addDeg(b.rightLeg.yaw, 0, 14f, Ease.INOUTSINE);
        addDeg(b.rightLeg.roll, 0, 12f, Ease.INOUTSINE);
        addDeg(b.rightLeg.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.rightLeg.bend, 0, 78f, Ease.INOUTSINE);
        addDeg(b.rightLeg.bend, 10, 82f, Ease.INOUTSINE);
        addDeg(b.rightLeg.bend, 20, 78f, Ease.INOUTSINE);

        addDeg(b.leftLeg.pitch, 0, 26f, Ease.INOUTSINE);
        addDeg(b.leftLeg.yaw, 0, -18f, Ease.INOUTSINE);
        addDeg(b.leftLeg.roll, 0, -14f, Ease.INOUTSINE);
        addDeg(b.leftLeg.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.leftLeg.bend, 0, 54f, Ease.INOUTSINE);
        addDeg(b.leftLeg.bend, 10, 58f, Ease.INOUTSINE);
        addDeg(b.leftLeg.bend, 20, 54f, Ease.INOUTSINE);

        addDeg(b.rightArm.pitch, 0, -16f, Ease.INOUTSINE);
        addDeg(b.rightArm.yaw, 0, 24f, Ease.INOUTSINE);
        addDeg(b.rightArm.roll, 0, 28f, Ease.INOUTSINE);
        addDeg(b.rightArm.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.rightArm.bend, 0, -80f, Ease.INOUTSINE);
        addDeg(b.rightArm.bend, 10, -83f, Ease.INOUTSINE);
        addDeg(b.rightArm.bend, 20, -80f, Ease.INOUTSINE);

        // 剑身严格垂直于手/小臂平面（90°）并放平横指右侧，同时补偿握柄旋转偏心
        addVal(b.rightItem.x, 0, 0.78f, Ease.LINEAR);
        addVal(b.rightItem.y, 0, -2.16f, Ease.LINEAR);
        addVal(b.rightItem.z, 0, -0.15f, Ease.LINEAR);
        addDeg(b.rightItem.pitch, 0, -10f, Ease.INOUTSINE);
        addDeg(b.rightItem.yaw, 0, -15f, Ease.INOUTSINE);
        addDeg(b.rightItem.roll, 0, -115f, Ease.INOUTSINE);

        addDeg(b.leftArm.pitch, 0, -58f, Ease.INOUTSINE);
        addDeg(b.leftArm.yaw, 0, 36f, Ease.INOUTSINE);
        addDeg(b.leftArm.roll, 0, -20f, Ease.INOUTSINE);
        addDeg(b.leftArm.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.leftArm.bend, 0, -76f, Ease.INOUTSINE);

        return b.optimizeEmote().build();
    }

    private static KeyframeAnimation buildFlashSlashAnim() {
        var b = new KeyframeAnimation.AnimationBuilder(AnimationFormat.UNKNOWN);
        b.beginTick = 0;
        b.endTick = 15;
        b.stopTick = 16;
        b.isLooped = false;
        b.returnTick = 0;
        b.isEasingBefore = false;

        addVal(b.body.y, 0, -0.16f, Ease.OUTCUBIC);
        addVal(b.body.y, 3, -0.21f, Ease.OUTEXPO);
        addVal(b.body.y, 8, -0.15f, Ease.OUTCUBIC);
        addVal(b.body.y, 11, -0.10f, Ease.INOUTSINE);
        addVal(b.body.y, 15, 0.0f, Ease.INOUTQUAD);

        addDeg(b.body.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.body.bend, 0, 18f, Ease.OUTCUBIC);
        addDeg(b.body.bend, 3, 28f, Ease.OUTEXPO);
        addDeg(b.body.bend, 8, 22f, Ease.OUTCUBIC);
        addDeg(b.body.bend, 11, 14f, Ease.INOUTSINE);
        addDeg(b.body.bend, 15, 0f, Ease.INOUTQUAD);

        addDeg(b.body.yaw, 0, 18f, Ease.OUTCUBIC);
        addDeg(b.body.yaw, 2, 24f, Ease.OUTEXPO);
        addDeg(b.body.yaw, 6, -24f, Ease.OUTCUBIC);
        addDeg(b.body.yaw, 10, -12f, Ease.INOUTSINE);
        addDeg(b.body.yaw, 15, 0f, Ease.INOUTQUAD);

        addDeg(b.torso.yaw, 0, 16f, Ease.OUTCUBIC);
        addDeg(b.torso.yaw, 2, 20f, Ease.OUTEXPO);
        addDeg(b.torso.yaw, 6, -22f, Ease.OUTCUBIC);
        addDeg(b.torso.yaw, 10, -14f, Ease.INOUTSINE);
        addDeg(b.torso.yaw, 15, 0f, Ease.INOUTQUAD);

        addDeg(b.head.pitch, 0, 12f, Ease.OUTCUBIC);
        addDeg(b.head.pitch, 6, 14f, Ease.OUTCUBIC);
        addDeg(b.head.pitch, 11, 8f, Ease.INOUTSINE);
        addDeg(b.head.pitch, 15, 0f, Ease.INOUTQUAD);
        addDeg(b.head.yaw, 0, -28f, Ease.OUTCUBIC);
        addDeg(b.head.yaw, 2, -36f, Ease.OUTEXPO);
        addDeg(b.head.yaw, 6, 36f, Ease.OUTCUBIC);
        addDeg(b.head.yaw, 10, 20f, Ease.INOUTSINE);
        addDeg(b.head.yaw, 15, 0f, Ease.INOUTQUAD);

        addDeg(b.rightLeg.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.rightLeg.pitch, 0, -34f, Ease.OUTCUBIC);
        addDeg(b.rightLeg.pitch, 3, -48f, Ease.OUTEXPO);
        addDeg(b.rightLeg.pitch, 9, -40f, Ease.INOUTSINE);
        addDeg(b.rightLeg.pitch, 15, 0f, Ease.INOUTQUAD);

        addDeg(b.rightLeg.yaw, 0, 12f, Ease.OUTCUBIC);
        addDeg(b.rightLeg.yaw, 6, 18f, Ease.INOUTSINE);
        addDeg(b.rightLeg.yaw, 15, 0f, Ease.INOUTQUAD);

        addDeg(b.rightLeg.bend, 0, 62f, Ease.OUTCUBIC);
        addDeg(b.rightLeg.bend, 3, 76f, Ease.OUTEXPO);
        addDeg(b.rightLeg.bend, 9, 54f, Ease.INOUTSINE);
        addDeg(b.rightLeg.bend, 15, 0f, Ease.INOUTQUAD);

        addDeg(b.leftLeg.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.leftLeg.pitch, 0, 26f, Ease.OUTCUBIC);
        addDeg(b.leftLeg.pitch, 4, 42f, Ease.OUTEXPO);
        addDeg(b.leftLeg.pitch, 9, 32f, Ease.INOUTSINE);
        addDeg(b.leftLeg.pitch, 15, 0f, Ease.INOUTQUAD);

        addDeg(b.leftLeg.yaw, 0, -16f, Ease.OUTCUBIC);
        addDeg(b.leftLeg.yaw, 6, -20f, Ease.INOUTSINE);
        addDeg(b.leftLeg.yaw, 15, 0f, Ease.INOUTQUAD);

        addDeg(b.leftLeg.bend, 0, 44f, Ease.OUTCUBIC);
        addDeg(b.leftLeg.bend, 4, 24f, Ease.OUTEXPO);
        addDeg(b.leftLeg.bend, 9, 34f, Ease.INOUTSINE);
        addDeg(b.leftLeg.bend, 15, 0f, Ease.INOUTQUAD);

        addDeg(b.rightArm.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.rightArm.pitch, 0, -16f, Ease.OUTCUBIC);
        addDeg(b.rightArm.pitch, 2, -48f, Ease.OUTEXPO);
        addDeg(b.rightArm.pitch, 5, -78f, Ease.OUTCUBIC);
        addDeg(b.rightArm.pitch, 7, -74f, Ease.OUTCUBIC);
        addDeg(b.rightArm.pitch, 10, -84f, Ease.INOUTSINE);
        addDeg(b.rightArm.pitch, 15, 0f, Ease.INOUTQUAD);

        addDeg(b.rightArm.yaw, 0, 24f, Ease.OUTCUBIC);
        addDeg(b.rightArm.yaw, 2, 52f, Ease.OUTEXPO);
        addDeg(b.rightArm.yaw, 5, 6f, Ease.OUTCUBIC);
        addDeg(b.rightArm.yaw, 7, -44f, Ease.OUTCUBIC);
        addDeg(b.rightArm.yaw, 10, -4f, Ease.INOUTSINE);
        addDeg(b.rightArm.yaw, 15, 0f, Ease.INOUTQUAD);

        addDeg(b.rightArm.roll, 0, 28f, Ease.OUTCUBIC);
        addDeg(b.rightArm.roll, 2, 36f, Ease.OUTEXPO);
        addDeg(b.rightArm.roll, 5, 6f, Ease.OUTCUBIC);
        addDeg(b.rightArm.roll, 7, -14f, Ease.OUTCUBIC);
        addDeg(b.rightArm.roll, 10, 4f, Ease.INOUTSINE);
        addDeg(b.rightArm.roll, 15, 0f, Ease.INOUTQUAD);

        addDeg(b.rightArm.bend, 0, -80f, Ease.OUTCUBIC);
        addDeg(b.rightArm.bend, 2, -48f, Ease.OUTEXPO);
        addDeg(b.rightArm.bend, 5, -24f, Ease.OUTCUBIC);
        addDeg(b.rightArm.bend, 7, -26f, Ease.OUTCUBIC);
        addDeg(b.rightArm.bend, 10, -18f, Ease.INOUTSINE);
        addDeg(b.rightArm.bend, 15, 0f, Ease.INOUTQUAD);

        addVal(b.rightItem.x, 0, 0.78f, Ease.OUTCUBIC);
        addVal(b.rightItem.x, 2, 0.80f, Ease.OUTEXPO);
        addVal(b.rightItem.x, 5, 0.26f, Ease.OUTCUBIC);
        addVal(b.rightItem.x, 7, 0.37f, Ease.OUTCUBIC);
        addVal(b.rightItem.x, 10, 0.0f, Ease.INOUTSINE);
        addVal(b.rightItem.x, 15, 0.0f, Ease.INOUTQUAD);

        addVal(b.rightItem.y, 0, -2.16f, Ease.OUTCUBIC);
        addVal(b.rightItem.y, 2, -1.85f, Ease.OUTEXPO);
        addVal(b.rightItem.y, 5, -1.33f, Ease.OUTCUBIC);
        addVal(b.rightItem.y, 7, -1.06f, Ease.OUTCUBIC);
        addVal(b.rightItem.y, 10, -1.75f, Ease.INOUTSINE);
        addVal(b.rightItem.y, 15, 0.0f, Ease.INOUTQUAD);

        addVal(b.rightItem.z, 0, -0.15f, Ease.OUTCUBIC);
        addVal(b.rightItem.z, 2, -0.27f, Ease.OUTEXPO);
        addVal(b.rightItem.z, 5, -0.50f, Ease.OUTCUBIC);
        addVal(b.rightItem.z, 7, -0.46f, Ease.OUTCUBIC);
        addVal(b.rightItem.z, 10, -0.47f, Ease.INOUTSINE);
        addVal(b.rightItem.z, 15, 0.0f, Ease.INOUTQUAD);

        addDeg(b.rightItem.pitch, 0, -10f, Ease.OUTCUBIC);
        addDeg(b.rightItem.pitch, 2, -15f, Ease.OUTEXPO);
        addDeg(b.rightItem.pitch, 5, -35f, Ease.OUTCUBIC);
        addDeg(b.rightItem.pitch, 7, -30f, Ease.OUTCUBIC);
        addDeg(b.rightItem.pitch, 10, -55f, Ease.INOUTSINE);
        addDeg(b.rightItem.pitch, 15, 0f, Ease.INOUTQUAD);

        addDeg(b.rightItem.yaw, 0, -15f, Ease.OUTCUBIC);
        addDeg(b.rightItem.yaw, 2, -10f, Ease.OUTEXPO);
        addDeg(b.rightItem.yaw, 5, 0f, Ease.OUTCUBIC);
        addDeg(b.rightItem.yaw, 7, 5f, Ease.OUTCUBIC);
        addDeg(b.rightItem.yaw, 10, 0f, Ease.INOUTSINE);
        addDeg(b.rightItem.yaw, 15, 0f, Ease.INOUTQUAD);

        addDeg(b.rightItem.roll, 0, -115f, Ease.OUTCUBIC);
        addDeg(b.rightItem.roll, 2, -105f, Ease.OUTEXPO);
        addDeg(b.rightItem.roll, 5, -90f, Ease.OUTCUBIC);
        addDeg(b.rightItem.roll, 7, -75f, Ease.OUTCUBIC);
        addDeg(b.rightItem.roll, 10, 0f, Ease.INOUTSINE);
        addDeg(b.rightItem.roll, 15, 0f, Ease.INOUTQUAD);

        addDeg(b.leftArm.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.leftArm.pitch, 0, -40f, Ease.OUTCUBIC);
        addDeg(b.leftArm.pitch, 6, 26f, Ease.OUTCUBIC);
        addDeg(b.leftArm.pitch, 10, 18f, Ease.INOUTSINE);
        addDeg(b.leftArm.pitch, 15, 0f, Ease.INOUTQUAD);

        addDeg(b.leftArm.yaw, 0, 32f, Ease.OUTCUBIC);
        addDeg(b.leftArm.yaw, 6, -24f, Ease.OUTCUBIC);
        addDeg(b.leftArm.yaw, 15, 0f, Ease.INOUTQUAD);

        addDeg(b.leftArm.roll, 0, -14f, Ease.OUTCUBIC);
        addDeg(b.leftArm.roll, 6, -34f, Ease.OUTCUBIC);
        addDeg(b.leftArm.roll, 15, 0f, Ease.INOUTQUAD);

        addDeg(b.leftArm.bend, 0, -70f, Ease.OUTCUBIC);
        addDeg(b.leftArm.bend, 6, -46f, Ease.OUTCUBIC);
        addDeg(b.leftArm.bend, 15, 0f, Ease.INOUTQUAD);

        return b.optimizeEmote().build();
    }

    private static KeyframeAnimation buildVoidSlashAnim() {
        var b = new KeyframeAnimation.AnimationBuilder(AnimationFormat.UNKNOWN);
        b.beginTick = 0;
        b.endTick = 12;
        b.stopTick = 13;
        b.isLooped = false;
        b.returnTick = 0;
        b.isEasingBefore = false;

        // 抬臂高举 -> 凌厉竖劈斩裂虚空 -> 收势
        addDeg(b.torso.yaw, 0, -14f, Ease.OUTQUAD);
        addDeg(b.torso.yaw, 3, -22f, Ease.OUTCUBIC);
        addDeg(b.torso.yaw, 7, 18f, Ease.OUTEXPO);
        addDeg(b.torso.yaw, 12, 0f, Ease.INOUTQUAD);

        addDeg(b.body.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.body.bend, 0, -6f, Ease.OUTQUAD);
        addDeg(b.body.bend, 3, -10f, Ease.OUTCUBIC);
        addDeg(b.body.bend, 7, 16f, Ease.OUTEXPO);
        addDeg(b.body.bend, 12, 0f, Ease.INOUTQUAD);

        addDeg(b.rightArm.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.rightArm.pitch, 0, -110f, Ease.OUTQUAD);
        addDeg(b.rightArm.pitch, 3, -155f, Ease.OUTCUBIC);
        addDeg(b.rightArm.pitch, 7, -18f, Ease.OUTEXPO);
        addDeg(b.rightArm.pitch, 12, 0f, Ease.INOUTQUAD);

        addDeg(b.rightArm.yaw, 0, 12f, Ease.OUTQUAD);
        addDeg(b.rightArm.yaw, 3, 18f, Ease.OUTCUBIC);
        addDeg(b.rightArm.yaw, 7, -26f, Ease.OUTEXPO);
        addDeg(b.rightArm.yaw, 12, 0f, Ease.INOUTQUAD);

        addDeg(b.rightArm.roll, 0, 14f, Ease.OUTQUAD);
        addDeg(b.rightArm.roll, 7, -18f, Ease.OUTEXPO);
        addDeg(b.rightArm.roll, 12, 0f, Ease.INOUTQUAD);

        addDeg(b.rightArm.bend, 0, -35f, Ease.OUTQUAD);
        addDeg(b.rightArm.bend, 3, -45f, Ease.OUTCUBIC);
        addDeg(b.rightArm.bend, 7, -12f, Ease.OUTEXPO);
        addDeg(b.rightArm.bend, 12, 0f, Ease.INOUTQUAD);

        addDeg(b.leftArm.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.leftArm.pitch, 0, -32f, Ease.OUTQUAD);
        addDeg(b.leftArm.pitch, 7, 18f, Ease.OUTEXPO);
        addDeg(b.leftArm.pitch, 12, 0f, Ease.INOUTQUAD);
        addDeg(b.leftArm.bend, 0, -45f, Ease.OUTQUAD);
        addDeg(b.leftArm.bend, 12, 0f, Ease.INOUTQUAD);

        return b.optimizeEmote().build();
    }
}

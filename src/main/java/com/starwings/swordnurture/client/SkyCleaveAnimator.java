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
import static com.starwings.swordnurture.client.PlayerAnimHelper.addVal;

/**
 * 基于 {@code playerAnimator}（带膝盖/手肘/腰腹/手腕弯折）驱动「裂穹一剑」动作：
 * <ul>
 *     <li>蓄势期：纵劈双手举剑过顶 / 横劈引剑至右身侧，并支持切换模式时顺滑过渡；</li>
 *     <li>释放期：在挥出剑气瞬间触发大开大合的纵劈重斩或横扫破空挥剑动作，衔接越肩镜头收势。</li>
 * </ul>
 */
public final class SkyCleaveAnimator {
    public static final Identifier LAYER_ID = Identifier.of(SwordNurture.MOD_ID, "sky_cleave");

    private static final KeyframeAnimation CHARGE_VERT = buildChargeVertAnim();
    private static final KeyframeAnimation CHARGE_HORIZ = buildChargeHorizAnim();
    private static final KeyframeAnimation SLASH_VERT = buildSlashVertAnim();
    private static final KeyframeAnimation SLASH_HORIZ = buildSlashHorizAnim();

    private static boolean registered = false;

    private SkyCleaveAnimator() {
    }

    public static void register() {
        if (registered) {
            return;
        }
        registered = true;
        PlayerAnimHelper.registerLayer(LAYER_ID, 1300);
    }

    public static void syncChargeState(
            @Nullable AbstractClientPlayerEntity player,
            boolean charging,
            boolean vertical
    ) {
        ModifierLayer<IAnimation> layer = PlayerAnimHelper.getLayer(player, LAYER_ID);
        if (layer == null) {
            return;
        }
        if (charging) {
            KeyframeAnimation target = vertical ? CHARGE_VERT : CHARGE_HORIZ;
            if (!PlayerAnimHelper.isPlayingAnim(layer, target)) {
                boolean switchingMode = PlayerAnimHelper.isPlayingAnim(layer, CHARGE_VERT)
                        || PlayerAnimHelper.isPlayingAnim(layer, CHARGE_HORIZ);
                layer.replaceAnimationWithFade(
                        AbstractFadeModifier.standardFadeIn(switchingMode ? 4 : 3, Ease.INOUTSINE),
                        new KeyframeAnimationPlayer(target)
                                .setFirstPersonMode(FirstPersonMode.NONE)
                );
            }
        } else {
            // 若刚刚进入释放挥斩动作，则不能因为 SyncSkyCleaveState(false) 到达而中断挥剑收招
            boolean playingCharge = PlayerAnimHelper.isPlayingAnim(layer, CHARGE_VERT)
                    || PlayerAnimHelper.isPlayingAnim(layer, CHARGE_HORIZ);
            if (playingCharge) {
                layer.replaceAnimationWithFade(
                        AbstractFadeModifier.standardFadeIn(4, Ease.INOUTSINE),
                        null
                );
            }
        }
    }

    public static void playSlash(@Nullable AbstractClientPlayerEntity player, boolean vertical) {
        ModifierLayer<IAnimation> layer = PlayerAnimHelper.getLayer(player, LAYER_ID);
        if (layer == null) {
            return;
        }
        KeyframeAnimation anim = vertical ? SLASH_VERT : SLASH_HORIZ;
        layer.replaceAnimationWithFade(
                AbstractFadeModifier.standardFadeIn(1, Ease.OUTQUAD),
                new KeyframeAnimationPlayer(anim)
                        .setFirstPersonMode(FirstPersonMode.NONE)
        );
    }

    public static boolean isPlaying(@Nullable AbstractClientPlayerEntity player) {
        return PlayerAnimHelper.isLayerActive(player, LAYER_ID);
    }

    private static KeyframeAnimation buildChargeVertAnim() {
        var b = new KeyframeAnimation.AnimationBuilder(AnimationFormat.UNKNOWN);
        b.beginTick = 0;
        b.endTick = 24;
        b.stopTick = 26;
        b.isLooped = true;
        b.returnTick = 0;
        b.isEasingBefore = false;

        // 凌空微沉蓄气（起伏呼吸）
        addVal(b.body.y, 0, -0.07f, Ease.INOUTSINE);
        addVal(b.body.y, 12, -0.10f, Ease.INOUTSINE);
        addVal(b.body.y, 24, -0.07f, Ease.INOUTSINE);

        // 挺胸微仰，腰腹反弓提气
        addDeg(b.body.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.body.bend, 0, -10f, Ease.INOUTSINE);
        addDeg(b.body.bend, 12, -13f, Ease.INOUTSINE);
        addDeg(b.body.bend, 24, -10f, Ease.INOUTSINE);

        // 御空屈膝踏步（右膝高抬、左腿后蹬微曲）
        addDeg(b.rightLeg.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.rightLeg.pitch, 0, -34f, Ease.INOUTSINE);
        addDeg(b.rightLeg.yaw, 0, 10f, Ease.INOUTSINE);
        addDeg(b.rightLeg.roll, 0, 10f, Ease.INOUTSINE);
        addDeg(b.rightLeg.bend, 0, 68f, Ease.INOUTSINE);
        addDeg(b.rightLeg.bend, 12, 72f, Ease.INOUTSINE);
        addDeg(b.rightLeg.bend, 24, 68f, Ease.INOUTSINE);

        addDeg(b.leftLeg.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.leftLeg.pitch, 0, 22f, Ease.INOUTSINE);
        addDeg(b.leftLeg.yaw, 0, -10f, Ease.INOUTSINE);
        addDeg(b.leftLeg.roll, 0, -10f, Ease.INOUTSINE);
        addDeg(b.leftLeg.bend, 0, 38f, Ease.INOUTSINE);
        addDeg(b.leftLeg.bend, 12, 42f, Ease.INOUTSINE);
        addDeg(b.leftLeg.bend, 24, 38f, Ease.INOUTSINE);

        // 双臂屈肘高举过顶合握剑柄
        addDeg(b.rightArm.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.rightArm.pitch, 0, -150f, Ease.INOUTSINE);
        addDeg(b.rightArm.pitch, 12, -154f, Ease.INOUTSINE);
        addDeg(b.rightArm.pitch, 24, -150f, Ease.INOUTSINE);
        addDeg(b.rightArm.yaw, 0, -22f, Ease.INOUTSINE);
        addDeg(b.rightArm.roll, 0, 18f, Ease.INOUTSINE);
        addDeg(b.rightArm.bend, 0, -32f, Ease.INOUTSINE);

        addDeg(b.leftArm.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.leftArm.pitch, 0, -142f, Ease.INOUTSINE);
        addDeg(b.leftArm.pitch, 12, -146f, Ease.INOUTSINE);
        addDeg(b.leftArm.pitch, 24, -142f, Ease.INOUTSINE);
        addDeg(b.leftArm.yaw, 0, 24f, Ease.INOUTSINE);
        addDeg(b.leftArm.roll, 0, -18f, Ease.INOUTSINE);
        addDeg(b.leftArm.bend, 0, -36f, Ease.INOUTSINE);

        // 剑锋居中靠向双手正中，竖直指天微向后蓄力，并补偿手腕旋转带来的握柄偏移
        addVal(b.rightItem.x, 0, -1.2f, Ease.LINEAR);
        addVal(b.rightItem.y, 0, -0.75f, Ease.LINEAR);
        addVal(b.rightItem.z, 0, -0.43f, Ease.LINEAR);
        addDeg(b.rightItem.pitch, 0, -25f, Ease.INOUTSINE);
        addDeg(b.rightItem.roll, 0, 14f, Ease.INOUTSINE);

        return b.optimizeEmote().build();
    }

    private static KeyframeAnimation buildChargeHorizAnim() {
        var b = new KeyframeAnimation.AnimationBuilder(AnimationFormat.UNKNOWN);
        b.beginTick = 0;
        b.endTick = 24;
        b.stopTick = 26;
        b.isLooped = true;
        b.returnTick = 0;
        b.isEasingBefore = false;

        // 沉腰拧身蓄势
        addVal(b.body.y, 0, -0.14f, Ease.INOUTSINE);
        addVal(b.body.y, 12, -0.17f, Ease.INOUTSINE);
        addVal(b.body.y, 24, -0.14f, Ease.INOUTSINE);

        addDeg(b.body.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.body.bend, 0, 16f, Ease.INOUTSINE);
        addDeg(b.body.bend, 12, 19f, Ease.INOUTSINE);
        addDeg(b.body.bend, 24, 16f, Ease.INOUTSINE);

        addDeg(b.body.yaw, 0, 8f, Ease.INOUTSINE);
        addDeg(b.torso.yaw, 0, 8f, Ease.INOUTSINE);
        addDeg(b.head.pitch, 0, 8f, Ease.INOUTSINE);
        addDeg(b.head.yaw, 0, -16f, Ease.INOUTSINE);

        // 双膝屈步稳立
        addDeg(b.rightLeg.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.rightLeg.pitch, 0, -38f, Ease.INOUTSINE);
        addDeg(b.rightLeg.yaw, 0, 12f, Ease.INOUTSINE);
        addDeg(b.rightLeg.roll, 0, 10f, Ease.INOUTSINE);
        addDeg(b.rightLeg.bend, 0, 68f, Ease.INOUTSINE);
        addDeg(b.rightLeg.bend, 12, 72f, Ease.INOUTSINE);
        addDeg(b.rightLeg.bend, 24, 68f, Ease.INOUTSINE);

        addDeg(b.leftLeg.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.leftLeg.pitch, 0, 26f, Ease.INOUTSINE);
        addDeg(b.leftLeg.yaw, 0, -16f, Ease.INOUTSINE);
        addDeg(b.leftLeg.roll, 0, -12f, Ease.INOUTSINE);
        addDeg(b.leftLeg.bend, 0, 46f, Ease.INOUTSINE);

        // 双手向外侧自然引剑置于右身侧，紧贴剑柄区间
        addDeg(b.rightArm.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.rightArm.pitch, 0, -50f, Ease.INOUTSINE);
        addDeg(b.rightArm.yaw, 0, -8f, Ease.INOUTSINE);
        addDeg(b.rightArm.roll, 0, 16f, Ease.INOUTSINE);
        addDeg(b.rightArm.bend, 0, -52f, Ease.INOUTSINE);
        addDeg(b.rightArm.bend, 12, -55f, Ease.INOUTSINE);
        addDeg(b.rightArm.bend, 24, -52f, Ease.INOUTSINE);

        addDeg(b.leftArm.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.leftArm.pitch, 0, -72f, Ease.INOUTSINE);
        addDeg(b.leftArm.yaw, 0, 52f, Ease.INOUTSINE);
        addDeg(b.leftArm.roll, 0, -12f, Ease.INOUTSINE);
        addDeg(b.leftArm.bend, 0, -22f, Ease.INOUTSINE);
        addDeg(b.leftArm.bend, 12, -25f, Ease.INOUTSINE);
        addDeg(b.leftArm.bend, 24, -22f, Ease.INOUTSINE);

        // 剑锋垂直于手/小臂平面（90°）、平展水平略向前倾，并补偿 handheld.json 旋转偏心锁在拳心
        addVal(b.rightItem.x, 0, 0.90f, Ease.LINEAR);
        addVal(b.rightItem.y, 0, -1.96f, Ease.LINEAR);
        addVal(b.rightItem.z, 0, -0.18f, Ease.LINEAR);
        addDeg(b.rightItem.pitch, 0, -10f, Ease.INOUTSINE);
        addDeg(b.rightItem.yaw, 0, -10f, Ease.INOUTSINE);
        addDeg(b.rightItem.roll, 0, -110f, Ease.INOUTSINE);

        return b.optimizeEmote().build();
    }

    private static KeyframeAnimation buildSlashVertAnim() {
        var b = new KeyframeAnimation.AnimationBuilder(AnimationFormat.UNKNOWN);
        b.beginTick = 0;
        b.endTick = 15;
        b.stopTick = 16;
        b.isLooped = false;
        b.returnTick = 0;
        b.isEasingBefore = false;

        // 重心反弓 -> 下劈砸落深屈膝 -> 起身回正
        addVal(b.body.y, 0, -0.08f, Ease.OUTCUBIC);
        addVal(b.body.y, 4, -0.20f, Ease.OUTEXPO);
        addVal(b.body.y, 9, -0.12f, Ease.INOUTSINE);
        addVal(b.body.y, 15, 0.0f, Ease.INOUTQUAD);

        addDeg(b.body.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.body.bend, 0, -12f, Ease.OUTCUBIC);
        addDeg(b.body.bend, 4, 30f, Ease.OUTEXPO);
        addDeg(b.body.bend, 9, 20f, Ease.INOUTSINE);
        addDeg(b.body.bend, 15, 0f, Ease.INOUTQUAD);

        addDeg(b.rightLeg.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.rightLeg.pitch, 0, -34f, Ease.OUTCUBIC);
        addDeg(b.rightLeg.pitch, 4, -44f, Ease.OUTEXPO);
        addDeg(b.rightLeg.pitch, 15, 0f, Ease.INOUTQUAD);
        addDeg(b.rightLeg.bend, 0, 68f, Ease.OUTCUBIC);
        addDeg(b.rightLeg.bend, 4, 78f, Ease.OUTEXPO);
        addDeg(b.rightLeg.bend, 15, 0f, Ease.INOUTQUAD);

        addDeg(b.leftLeg.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.leftLeg.pitch, 0, 22f, Ease.OUTCUBIC);
        addDeg(b.leftLeg.pitch, 4, 36f, Ease.OUTEXPO);
        addDeg(b.leftLeg.pitch, 15, 0f, Ease.INOUTQUAD);
        addDeg(b.leftLeg.bend, 0, 38f, Ease.OUTCUBIC);
        addDeg(b.leftLeg.bend, 4, 52f, Ease.OUTEXPO);
        addDeg(b.leftLeg.bend, 15, 0f, Ease.INOUTQUAD);

        // 双臂合握自头顶狂劈而下 -> 定势 -> 归位
        addDeg(b.rightArm.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.rightArm.pitch, 0, -155f, Ease.OUTCUBIC);
        addDeg(b.rightArm.pitch, 4, -38f, Ease.OUTEXPO);
        addDeg(b.rightArm.pitch, 9, -24f, Ease.INOUTSINE);
        addDeg(b.rightArm.pitch, 15, 0f, Ease.INOUTQUAD);
        addDeg(b.rightArm.yaw, 0, -22f, Ease.OUTCUBIC);
        addDeg(b.rightArm.yaw, 4, -22f, Ease.OUTEXPO);
        addDeg(b.rightArm.yaw, 15, 0f, Ease.INOUTQUAD);
        addDeg(b.rightArm.roll, 0, 18f, Ease.OUTCUBIC);
        addDeg(b.rightArm.roll, 4, 12f, Ease.OUTEXPO);
        addDeg(b.rightArm.roll, 15, 0f, Ease.INOUTQUAD);
        addDeg(b.rightArm.bend, 0, -34f, Ease.OUTCUBIC);
        addDeg(b.rightArm.bend, 4, -22f, Ease.OUTEXPO);
        addDeg(b.rightArm.bend, 15, 0f, Ease.INOUTQUAD);

        addDeg(b.leftArm.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.leftArm.pitch, 0, -148f, Ease.OUTCUBIC);
        addDeg(b.leftArm.pitch, 4, -38f, Ease.OUTEXPO);
        addDeg(b.leftArm.pitch, 9, -24f, Ease.INOUTSINE);
        addDeg(b.leftArm.pitch, 15, 0f, Ease.INOUTQUAD);
        addDeg(b.leftArm.yaw, 0, 24f, Ease.OUTCUBIC);
        addDeg(b.leftArm.yaw, 4, 22f, Ease.OUTEXPO);
        addDeg(b.leftArm.yaw, 15, 0f, Ease.INOUTQUAD);
        addDeg(b.leftArm.roll, 0, -18f, Ease.OUTCUBIC);
        addDeg(b.leftArm.roll, 4, -12f, Ease.OUTEXPO);
        addDeg(b.leftArm.roll, 15, 0f, Ease.INOUTQUAD);
        addDeg(b.leftArm.bend, 0, -36f, Ease.OUTCUBIC);
        addDeg(b.leftArm.bend, 4, -24f, Ease.OUTEXPO);
        addDeg(b.leftArm.bend, 15, 0f, Ease.INOUTQUAD);

        // 手腕顺势前甩剑锋重劈并恢复握心偏移
        addVal(b.rightItem.x, 0, -1.2f, Ease.OUTCUBIC);
        addVal(b.rightItem.x, 4, 0.0f, Ease.OUTEXPO);
        addVal(b.rightItem.x, 15, 0.0f, Ease.INOUTQUAD);

        addDeg(b.rightItem.pitch, 0, -25f, Ease.OUTCUBIC);
        addDeg(b.rightItem.pitch, 4, -72f, Ease.OUTEXPO);
        addDeg(b.rightItem.pitch, 9, -60f, Ease.INOUTSINE);
        addDeg(b.rightItem.pitch, 15, 0f, Ease.INOUTQUAD);

        addDeg(b.rightItem.roll, 0, 14f, Ease.OUTCUBIC);
        addDeg(b.rightItem.roll, 4, 0f, Ease.OUTEXPO);
        addDeg(b.rightItem.roll, 15, 0f, Ease.INOUTQUAD);

        return b.optimizeEmote().build();
    }

    private static KeyframeAnimation buildSlashHorizAnim() {
        var b = new KeyframeAnimation.AnimationBuilder(AnimationFormat.UNKNOWN);
        b.beginTick = 0;
        b.endTick = 15;
        b.stopTick = 16;
        b.isLooped = false;
        b.returnTick = 0;
        b.isEasingBefore = false;

        // 沉腰右蓄 -> 大幅左拧横扫 -> 回正
        addVal(b.body.y, 0, -0.15f, Ease.OUTCUBIC);
        addVal(b.body.y, 4, -0.19f, Ease.OUTEXPO);
        addVal(b.body.y, 9, -0.12f, Ease.INOUTSINE);
        addVal(b.body.y, 15, 0.0f, Ease.INOUTQUAD);

        addDeg(b.body.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.body.bend, 0, 16f, Ease.OUTCUBIC);
        addDeg(b.body.bend, 4, 24f, Ease.OUTEXPO);
        addDeg(b.body.bend, 9, 16f, Ease.INOUTSINE);
        addDeg(b.body.bend, 15, 0f, Ease.INOUTQUAD);

        addDeg(b.body.yaw, 0, 10f, Ease.OUTCUBIC);
        addDeg(b.body.yaw, 4, -12f, Ease.OUTEXPO);
        addDeg(b.body.yaw, 7, -28f, Ease.OUTCUBIC);
        addDeg(b.body.yaw, 15, 0f, Ease.INOUTQUAD);

        addDeg(b.torso.yaw, 0, 10f, Ease.OUTCUBIC);
        addDeg(b.torso.yaw, 7, -24f, Ease.OUTCUBIC);
        addDeg(b.torso.yaw, 15, 0f, Ease.INOUTQUAD);

        addDeg(b.head.yaw, 0, -18f, Ease.OUTCUBIC);
        addDeg(b.head.yaw, 7, 36f, Ease.OUTCUBIC);
        addDeg(b.head.yaw, 15, 0f, Ease.INOUTQUAD);

        addDeg(b.rightLeg.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.rightLeg.pitch, 0, -38f, Ease.OUTCUBIC);
        addDeg(b.rightLeg.pitch, 5, -46f, Ease.OUTEXPO);
        addDeg(b.rightLeg.pitch, 15, 0f, Ease.INOUTQUAD);
        addDeg(b.rightLeg.bend, 0, 68f, Ease.OUTCUBIC);
        addDeg(b.rightLeg.bend, 5, 74f, Ease.OUTEXPO);
        addDeg(b.rightLeg.bend, 15, 0f, Ease.INOUTQUAD);

        addDeg(b.leftLeg.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.leftLeg.pitch, 0, 26f, Ease.OUTCUBIC);
        addDeg(b.leftLeg.pitch, 5, 38f, Ease.OUTEXPO);
        addDeg(b.leftLeg.pitch, 15, 0f, Ease.INOUTQUAD);
        addDeg(b.leftLeg.bend, 0, 46f, Ease.OUTCUBIC);
        addDeg(b.leftLeg.bend, 5, 30f, Ease.OUTEXPO);
        addDeg(b.leftLeg.bend, 15, 0f, Ease.INOUTQUAD);

        // 右臂自右侧引剑横蓄 -> 舒展平掠正前 -> 横扫甩至左身侧
        addDeg(b.rightArm.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.rightArm.pitch, 0, -50f, Ease.OUTCUBIC);
        addDeg(b.rightArm.pitch, 4, -76f, Ease.OUTEXPO);
        addDeg(b.rightArm.pitch, 7, -68f, Ease.OUTCUBIC);
        addDeg(b.rightArm.pitch, 15, 0f, Ease.INOUTQUAD);

        addDeg(b.rightArm.yaw, 0, -8f, Ease.OUTCUBIC);
        addDeg(b.rightArm.yaw, 2, 24f, Ease.OUTEXPO);
        addDeg(b.rightArm.yaw, 4, 4f, Ease.OUTEXPO);
        addDeg(b.rightArm.yaw, 7, -44f, Ease.OUTCUBIC);
        addDeg(b.rightArm.yaw, 15, 0f, Ease.INOUTQUAD);

        addDeg(b.rightArm.roll, 0, 16f, Ease.OUTCUBIC);
        addDeg(b.rightArm.roll, 4, 8f, Ease.OUTEXPO);
        addDeg(b.rightArm.roll, 7, -14f, Ease.OUTCUBIC);
        addDeg(b.rightArm.roll, 15, 0f, Ease.INOUTQUAD);

        addDeg(b.rightArm.bend, 0, -52f, Ease.OUTCUBIC);
        addDeg(b.rightArm.bend, 4, -22f, Ease.OUTEXPO);
        addDeg(b.rightArm.bend, 7, -24f, Ease.OUTCUBIC);
        addDeg(b.rightArm.bend, 15, 0f, Ease.INOUTQUAD);

        // 左臂顺势辅助发力后张开保持平衡
        addDeg(b.leftArm.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.leftArm.pitch, 0, -72f, Ease.OUTCUBIC);
        addDeg(b.leftArm.pitch, 4, -68f, Ease.OUTEXPO);
        addDeg(b.leftArm.pitch, 7, 28f, Ease.OUTCUBIC);
        addDeg(b.leftArm.pitch, 15, 0f, Ease.INOUTQUAD);
        addDeg(b.leftArm.yaw, 0, 52f, Ease.OUTCUBIC);
        addDeg(b.leftArm.yaw, 7, -26f, Ease.OUTCUBIC);
        addDeg(b.leftArm.yaw, 15, 0f, Ease.INOUTQUAD);
        addDeg(b.leftArm.roll, 0, -12f, Ease.OUTCUBIC);
        addDeg(b.leftArm.roll, 7, -32f, Ease.OUTCUBIC);
        addDeg(b.leftArm.roll, 15, 0f, Ease.INOUTQUAD);
        addDeg(b.leftArm.bend, 0, -22f, Ease.OUTCUBIC);
        addDeg(b.leftArm.bend, 7, -44f, Ease.OUTCUBIC);
        addDeg(b.leftArm.bend, 15, 0f, Ease.INOUTQUAD);

        // 手腕平刃自垂直手平面的水平起势向前横扫甩尾（全程锁定剑柄于拳心）
        addVal(b.rightItem.x, 0, 0.90f, Ease.OUTCUBIC);
        addVal(b.rightItem.x, 4, 0.26f, Ease.OUTEXPO);
        addVal(b.rightItem.x, 7, 0.37f, Ease.OUTCUBIC);
        addVal(b.rightItem.x, 15, 0.0f, Ease.INOUTQUAD);

        addVal(b.rightItem.y, 0, -1.96f, Ease.OUTCUBIC);
        addVal(b.rightItem.y, 4, -1.33f, Ease.OUTEXPO);
        addVal(b.rightItem.y, 7, -1.06f, Ease.OUTCUBIC);
        addVal(b.rightItem.y, 15, 0.0f, Ease.INOUTQUAD);

        addVal(b.rightItem.z, 0, -0.18f, Ease.OUTCUBIC);
        addVal(b.rightItem.z, 4, -0.50f, Ease.OUTEXPO);
        addVal(b.rightItem.z, 7, -0.46f, Ease.OUTCUBIC);
        addVal(b.rightItem.z, 15, 0.0f, Ease.INOUTQUAD);

        addDeg(b.rightItem.pitch, 0, -10f, Ease.OUTCUBIC);
        addDeg(b.rightItem.pitch, 4, -35f, Ease.OUTEXPO);
        addDeg(b.rightItem.pitch, 7, -30f, Ease.OUTCUBIC);
        addDeg(b.rightItem.pitch, 15, 0f, Ease.INOUTQUAD);

        addDeg(b.rightItem.yaw, 0, -10f, Ease.OUTCUBIC);
        addDeg(b.rightItem.yaw, 4, 0f, Ease.OUTEXPO);
        addDeg(b.rightItem.yaw, 7, 5f, Ease.OUTCUBIC);
        addDeg(b.rightItem.yaw, 15, 0f, Ease.INOUTQUAD);

        addDeg(b.rightItem.roll, 0, -110f, Ease.OUTCUBIC);
        addDeg(b.rightItem.roll, 4, -90f, Ease.OUTEXPO);
        addDeg(b.rightItem.roll, 7, -75f, Ease.OUTCUBIC);
        addDeg(b.rightItem.roll, 15, 0f, Ease.INOUTQUAD);

        return b.optimizeEmote().build();
    }
}

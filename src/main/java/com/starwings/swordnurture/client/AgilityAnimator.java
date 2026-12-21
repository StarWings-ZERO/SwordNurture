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
 * 基于 {@code playerAnimator}（KosmX Animation Library + BendyLib）驱动身法系「剑舞流云」全套玩家动作，
 * 严格参照三组双视角参考图（动作 1：空中收膝跃掠；动作 2：低伏大步蓄剑疾冲；动作 3：跨身右上→左下斜劈收势）：
 * <ul>
 *     <li><b>踏剑腾挪 / 流云滑翔</b>：对应参考动作 1（双膝向后收屈、躯干前倾、右臂后扬执剑斜指后上、左臂前下垂）；</li>
 *     <li><b>云坠下劈（空中俯冲）</b>：对应参考动作 2（极低前倾、大步拉开、右肘后拉高举剑斜指后上）；</li>
 *     <li><b>踏流云突刺</b>：参考动作 2（疾冲蓄势）→ 参考动作 3（跨身斜劈至左下残心定格）；</li>
 *     <li><b>云坠下劈（触地重劈）</b>：对应参考动作 3（低膝拧腰跨身斜斩定格后回正）。</li>
 * </ul>
 */
public final class AgilityAnimator {
    public static final Identifier LAYER_ID = Identifier.of(SwordNurture.MOD_ID, "agility_arts");

    private static final FirstPersonConfiguration AGILITY_FP_CONFIG =
            new FirstPersonConfiguration(true, false, true, false);

    private static final KeyframeAnimation CLOUD_STEP_ANIM = buildCloudStepAnim();
    private static final KeyframeAnimation CLOUD_THRUST_ANIM = buildCloudThrustAnim();
    private static final KeyframeAnimation CLOUD_DIVE_LOOP_ANIM = buildCloudDiveLoopAnim();
    private static final KeyframeAnimation CLOUD_SLAM_IMPACT_ANIM = buildCloudSlamImpactAnim();
    private static final KeyframeAnimation CLOUD_GLIDE_LOOP_ANIM = buildCloudGlideLoopAnim();

    private static boolean registered = false;

    private AgilityAnimator() {
    }

    public static void register() {
        if (registered) {
            return;
        }
        registered = true;
        PlayerAnimHelper.registerLayer(LAYER_ID, 1150);
    }

    public static void playCloudStep(@Nullable AbstractClientPlayerEntity player) {
        ModifierLayer<IAnimation> layer = PlayerAnimHelper.getLayer(player, LAYER_ID);
        if (layer == null) return;
        layer.replaceAnimationWithFade(
                AbstractFadeModifier.standardFadeIn(2, Ease.OUTCUBIC),
                new KeyframeAnimationPlayer(CLOUD_STEP_ANIM)
                        .setFirstPersonMode(FirstPersonMode.THIRD_PERSON_MODEL)
                        .setFirstPersonConfiguration(AGILITY_FP_CONFIG)
        );
    }

    public static void playCloudThrust(@Nullable AbstractClientPlayerEntity player) {
        ModifierLayer<IAnimation> layer = PlayerAnimHelper.getLayer(player, LAYER_ID);
        if (layer == null) return;
        layer.replaceAnimationWithFade(
                AbstractFadeModifier.standardFadeIn(1, Ease.OUTEXPO),
                new KeyframeAnimationPlayer(CLOUD_THRUST_ANIM)
                        .setFirstPersonMode(FirstPersonMode.THIRD_PERSON_MODEL)
                        .setFirstPersonConfiguration(AGILITY_FP_CONFIG)
        );
    }

    public static void setDiveSlamActive(@Nullable AbstractClientPlayerEntity player, boolean active) {
        ModifierLayer<IAnimation> layer = PlayerAnimHelper.getLayer(player, LAYER_ID);
        if (layer == null) return;
        boolean playingDive = PlayerAnimHelper.isPlayingAnim(layer, CLOUD_DIVE_LOOP_ANIM);
        if (active) {
            if (!playingDive) {
                layer.replaceAnimationWithFade(
                        AbstractFadeModifier.standardFadeIn(2, Ease.OUTQUAD),
                        new KeyframeAnimationPlayer(CLOUD_DIVE_LOOP_ANIM)
                                .setFirstPersonMode(FirstPersonMode.THIRD_PERSON_MODEL)
                                .setFirstPersonConfiguration(AGILITY_FP_CONFIG)
                );
            }
        } else if (playingDive) {
            layer.replaceAnimationWithFade(AbstractFadeModifier.standardFadeIn(3, Ease.INOUTSINE), null);
        }
    }

    public static void playDiveSlamImpact(@Nullable AbstractClientPlayerEntity player) {
        ModifierLayer<IAnimation> layer = PlayerAnimHelper.getLayer(player, LAYER_ID);
        if (layer == null) return;
        layer.replaceAnimationWithFade(
                AbstractFadeModifier.standardFadeIn(1, Ease.OUTEXPO),
                new KeyframeAnimationPlayer(CLOUD_SLAM_IMPACT_ANIM)
                        .setFirstPersonMode(FirstPersonMode.THIRD_PERSON_MODEL)
                        .setFirstPersonConfiguration(AGILITY_FP_CONFIG)
        );
    }

    public static void setGlideActive(@Nullable AbstractClientPlayerEntity player, boolean active) {
        ModifierLayer<IAnimation> layer = PlayerAnimHelper.getLayer(player, LAYER_ID);
        if (layer == null) return;
        boolean playingGlide = PlayerAnimHelper.isPlayingAnim(layer, CLOUD_GLIDE_LOOP_ANIM);
        if (active) {
            if (!playingGlide) {
                layer.replaceAnimationWithFade(
                        AbstractFadeModifier.standardFadeIn(3, Ease.OUTCUBIC),
                        new KeyframeAnimationPlayer(CLOUD_GLIDE_LOOP_ANIM)
                                .setFirstPersonMode(FirstPersonMode.THIRD_PERSON_MODEL)
                                .setFirstPersonConfiguration(AGILITY_FP_CONFIG)
                );
            }
        } else if (playingGlide) {
            layer.replaceAnimationWithFade(AbstractFadeModifier.standardFadeIn(4, Ease.INOUTSINE), null);
        }
    }

    /**
     * 参考动作 1（图 1 & 图 2）—— 踏剑腾挪：
     * 躯干深度前倾、双膝并拢向后大幅屈收、右臂向右侧后上方扬起并屈肘持剑斜指后上方、左臂自然下垂前探。
     */
    private static KeyframeAnimation buildCloudStepAnim() {
        var b = new KeyframeAnimation.AnimationBuilder(AnimationFormat.UNKNOWN);
        b.beginTick = 0;
        b.endTick = 12;
        b.stopTick = 13;
        b.isLooped = false;
        b.returnTick = 0;
        b.isEasingBefore = false;

        addVal(b.body.y, 0, -0.05f, Ease.OUTCUBIC);
        addVal(b.body.y, 3, -0.10f, Ease.OUTEXPO);
        addVal(b.body.y, 8, -0.08f, Ease.INOUTSINE);
        addVal(b.body.y, 12, 0.0f, Ease.INOUTQUAD);

        // 躯干前倾约 44°，微向右展肩
        addDeg(b.body.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.body.bend, 0, 22f, Ease.OUTCUBIC);
        addDeg(b.body.bend, 3, 44f, Ease.OUTEXPO);
        addDeg(b.body.bend, 8, 38f, Ease.INOUTSINE);
        addDeg(b.body.bend, 12, 0f, Ease.INOUTQUAD);

        addDeg(b.body.yaw, 0, -10f, Ease.OUTCUBIC);
        addDeg(b.body.yaw, 3, -18f, Ease.OUTEXPO);
        addDeg(b.body.yaw, 8, -14f, Ease.INOUTSINE);
        addDeg(b.body.yaw, 12, 0f, Ease.INOUTQUAD);

        addDeg(b.torso.yaw, 0, -8f, Ease.OUTCUBIC);
        addDeg(b.torso.yaw, 3, -16f, Ease.OUTEXPO);
        addDeg(b.torso.yaw, 12, 0f, Ease.INOUTQUAD);

        // 头部微抬前视
        addDeg(b.head.pitch, 0, -14f, Ease.OUTCUBIC);
        addDeg(b.head.pitch, 3, -26f, Ease.OUTEXPO);
        addDeg(b.head.pitch, 8, -22f, Ease.INOUTSINE);
        addDeg(b.head.pitch, 12, 0f, Ease.INOUTQUAD);
        addDeg(b.head.yaw, 0, 14f, Ease.OUTCUBIC);
        addDeg(b.head.yaw, 3, 28f, Ease.OUTEXPO);
        addDeg(b.head.yaw, 12, 0f, Ease.INOUTQUAD);

        // 右臂：向右侧后上方抬肘持剑（图 1/2 剑锋斜指后上方）
        addDeg(b.rightArm.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.rightArm.pitch, 0, 28f, Ease.OUTCUBIC);
        addDeg(b.rightArm.pitch, 3, 56f, Ease.OUTEXPO);
        addDeg(b.rightArm.pitch, 8, 50f, Ease.INOUTSINE);
        addDeg(b.rightArm.pitch, 12, 0f, Ease.INOUTQUAD);
        addDeg(b.rightArm.roll, 0, 24f, Ease.OUTCUBIC);
        addDeg(b.rightArm.roll, 3, 46f, Ease.OUTEXPO);
        addDeg(b.rightArm.roll, 8, 40f, Ease.INOUTSINE);
        addDeg(b.rightArm.roll, 12, 0f, Ease.INOUTQUAD);
        addDeg(b.rightArm.bend, 0, -40f, Ease.OUTCUBIC);
        addDeg(b.rightArm.bend, 3, -72f, Ease.OUTEXPO);
        addDeg(b.rightArm.bend, 8, -64f, Ease.INOUTSINE);
        addDeg(b.rightArm.bend, 12, 0f, Ease.INOUTQUAD);

        addDeg(b.rightItem.pitch, 0, 14f, Ease.OUTCUBIC);
        addDeg(b.rightItem.pitch, 3, 26f, Ease.OUTEXPO);
        addDeg(b.rightItem.pitch, 12, 0f, Ease.INOUTQUAD);
        addDeg(b.rightItem.roll, 0, 12f, Ease.OUTCUBIC);
        addDeg(b.rightItem.roll, 3, 24f, Ease.OUTEXPO);
        addDeg(b.rightItem.roll, 12, 0f, Ease.INOUTQUAD);

        // 左臂：顺势垂落前下方扶鞘平衡
        addDeg(b.leftArm.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.leftArm.pitch, 0, -22f, Ease.OUTCUBIC);
        addDeg(b.leftArm.pitch, 3, -38f, Ease.OUTEXPO);
        addDeg(b.leftArm.pitch, 8, -32f, Ease.INOUTSINE);
        addDeg(b.leftArm.pitch, 12, 0f, Ease.INOUTQUAD);
        addDeg(b.leftArm.yaw, 0, 10f, Ease.OUTCUBIC);
        addDeg(b.leftArm.yaw, 3, 18f, Ease.OUTEXPO);
        addDeg(b.leftArm.yaw, 12, 0f, Ease.INOUTQUAD);
        addDeg(b.leftArm.bend, 0, -14f, Ease.OUTCUBIC);
        addDeg(b.leftArm.bend, 3, -24f, Ease.OUTEXPO);
        addDeg(b.leftArm.bend, 12, 0f, Ease.INOUTQUAD);

        // 双腿：空中并拢向后大幅屈膝收腿（还原图 1 & 图 2 轻盈跃空剪影）
        addDeg(b.rightLeg.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.rightLeg.pitch, 0, 20f, Ease.OUTCUBIC);
        addDeg(b.rightLeg.pitch, 3, 44f, Ease.OUTEXPO);
        addDeg(b.rightLeg.pitch, 8, 38f, Ease.INOUTSINE);
        addDeg(b.rightLeg.pitch, 12, 0f, Ease.INOUTQUAD);
        addDeg(b.rightLeg.bend, 0, 46f, Ease.OUTCUBIC);
        addDeg(b.rightLeg.bend, 3, 82f, Ease.OUTEXPO);
        addDeg(b.rightLeg.bend, 8, 72f, Ease.INOUTSINE);
        addDeg(b.rightLeg.bend, 12, 0f, Ease.INOUTQUAD);

        addDeg(b.leftLeg.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.leftLeg.pitch, 0, 12f, Ease.OUTCUBIC);
        addDeg(b.leftLeg.pitch, 3, 30f, Ease.OUTEXPO);
        addDeg(b.leftLeg.pitch, 8, 24f, Ease.INOUTSINE);
        addDeg(b.leftLeg.pitch, 12, 0f, Ease.INOUTQUAD);
        addDeg(b.leftLeg.bend, 0, 42f, Ease.OUTCUBIC);
        addDeg(b.leftLeg.bend, 3, 74f, Ease.OUTEXPO);
        addDeg(b.leftLeg.bend, 8, 66f, Ease.INOUTSINE);
        addDeg(b.leftLeg.bend, 12, 0f, Ease.INOUTQUAD);

        return b.optimizeEmote().build();
    }

    /**
     * 参考动作 2（图 3 & 图 4 起手冲刺）→ 参考动作 3（图 5 & 图 6 跨身右上→左下斜劈定格）—— 踏流云突刺：
     * <ul>
     *     <li>0..3 tick（动作 2）：低伏前倾大步冲刺、右肘高拉后蓄、剑尖斜指后上方；</li>
     *     <li>3..6 tick（爆发切入动作 3）：腰身向左拧转、右臂自右上狠狠斜劈跨过身前至左下、双膝紧扣微屈刹停；</li>
     *     <li>6..11 tick（动作 3 残心定格）：保持图 5 & 图 6 的帅气斜刀残心与冷冽前视；</li>
     *     <li>11..15 tick：顺滑归位。</li>
     * </ul>
     */
    private static KeyframeAnimation buildCloudThrustAnim() {
        var b = new KeyframeAnimation.AnimationBuilder(AnimationFormat.UNKNOWN);
        b.beginTick = 0;
        b.endTick = 15;
        b.stopTick = 16;
        b.isLooped = false;
        b.returnTick = 0;
        b.isEasingBefore = false;

        // 重心：起手大步压低(-0.24) -> 斜劈刹停微屈(-0.18) -> 归位
        addVal(b.body.y, 0, -0.18f, Ease.OUTQUAD);
        addVal(b.body.y, 3, -0.24f, Ease.OUTCUBIC);
        addVal(b.body.y, 6, -0.20f, Ease.OUTEXPO);
        addVal(b.body.y, 11, -0.16f, Ease.INOUTSINE);
        addVal(b.body.y, 15, 0.0f, Ease.INOUTQUAD);

        // 躯干前倾：动作 2 极低冲刺(46°) -> 动作 3 斜劈收势(28°)
        addDeg(b.body.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.body.bend, 0, 34f, Ease.OUTQUAD);
        addDeg(b.body.bend, 3, 46f, Ease.OUTCUBIC);
        addDeg(b.body.bend, 6, 28f, Ease.OUTEXPO);
        addDeg(b.body.bend, 11, 24f, Ease.INOUTSINE);
        addDeg(b.body.bend, 15, 0f, Ease.INOUTQUAD);

        // 腰身扭转：动作 2 右侧蓄力(-24°) -> 动作 3 劈向左下(+30°)
        addDeg(b.body.yaw, 0, -18f, Ease.OUTQUAD);
        addDeg(b.body.yaw, 3, -24f, Ease.OUTCUBIC);
        addDeg(b.body.yaw, 6, 30f, Ease.OUTEXPO);
        addDeg(b.body.yaw, 11, 26f, Ease.INOUTSINE);
        addDeg(b.body.yaw, 15, 0f, Ease.INOUTQUAD);

        addDeg(b.torso.yaw, 0, -14f, Ease.OUTQUAD);
        addDeg(b.torso.yaw, 3, -20f, Ease.OUTCUBIC);
        addDeg(b.torso.yaw, 6, 24f, Ease.OUTEXPO);
        addDeg(b.torso.yaw, 11, 20f, Ease.INOUTSINE);
        addDeg(b.torso.yaw, 15, 0f, Ease.INOUTQUAD);

        // 头部始终死盯前方目标（动作 2 抬头前看 -> 动作 3 反拧冷冽凝视）
        addDeg(b.head.pitch, 0, -24f, Ease.OUTQUAD);
        addDeg(b.head.pitch, 3, -34f, Ease.OUTCUBIC);
        addDeg(b.head.pitch, 6, -16f, Ease.OUTEXPO);
        addDeg(b.head.pitch, 11, -14f, Ease.INOUTSINE);
        addDeg(b.head.pitch, 15, 0f, Ease.INOUTQUAD);

        addDeg(b.head.yaw, 0, 24f, Ease.OUTQUAD);
        addDeg(b.head.yaw, 3, 34f, Ease.OUTCUBIC);
        addDeg(b.head.yaw, 6, -44f, Ease.OUTEXPO);
        addDeg(b.head.yaw, 11, -38f, Ease.INOUTSINE);
        addDeg(b.head.yaw, 15, 0f, Ease.INOUTQUAD);

        // 右臂：动作 2 右肘高拉后蓄(pitch +48, roll +48, bend -86) -> 动作 3 跨身斜劈左下(pitch -40, yaw +48, roll -24, bend -42)
        addDeg(b.rightArm.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.rightArm.pitch, 0, 32f, Ease.OUTQUAD);
        addDeg(b.rightArm.pitch, 3, 48f, Ease.OUTCUBIC);
        addDeg(b.rightArm.pitch, 6, -40f, Ease.OUTEXPO);
        addDeg(b.rightArm.pitch, 11, -36f, Ease.INOUTSINE);
        addDeg(b.rightArm.pitch, 15, 0f, Ease.INOUTQUAD);

        addDeg(b.rightArm.yaw, 0, -14f, Ease.OUTQUAD);
        addDeg(b.rightArm.yaw, 3, -20f, Ease.OUTCUBIC);
        addDeg(b.rightArm.yaw, 6, 48f, Ease.OUTEXPO);
        addDeg(b.rightArm.yaw, 11, 44f, Ease.INOUTSINE);
        addDeg(b.rightArm.yaw, 15, 0f, Ease.INOUTQUAD);

        addDeg(b.rightArm.roll, 0, 34f, Ease.OUTQUAD);
        addDeg(b.rightArm.roll, 3, 48f, Ease.OUTCUBIC);
        addDeg(b.rightArm.roll, 6, -26f, Ease.OUTEXPO);
        addDeg(b.rightArm.roll, 11, -22f, Ease.INOUTSINE);
        addDeg(b.rightArm.roll, 15, 0f, Ease.INOUTQUAD);

        addDeg(b.rightArm.bend, 0, -64f, Ease.OUTQUAD);
        addDeg(b.rightArm.bend, 3, -86f, Ease.OUTCUBIC);
        addDeg(b.rightArm.bend, 6, -42f, Ease.OUTEXPO);
        addDeg(b.rightArm.bend, 11, -38f, Ease.INOUTSINE);
        addDeg(b.rightArm.bend, 15, 0f, Ease.INOUTQUAD);

        // 剑身角度：动作 2 斜指后上 -> 动作 3 横斜跨于身前指向左下方（图 5 & 图 6）
        addDeg(b.rightItem.pitch, 0, 22f, Ease.OUTQUAD);
        addDeg(b.rightItem.pitch, 3, 34f, Ease.OUTCUBIC);
        addDeg(b.rightItem.pitch, 6, -24f, Ease.OUTEXPO);
        addDeg(b.rightItem.pitch, 11, -20f, Ease.INOUTSINE);
        addDeg(b.rightItem.pitch, 15, 0f, Ease.INOUTQUAD);

        addDeg(b.rightItem.roll, 0, 18f, Ease.OUTQUAD);
        addDeg(b.rightItem.roll, 3, 28f, Ease.OUTCUBIC);
        addDeg(b.rightItem.roll, 6, -86f, Ease.OUTEXPO);
        addDeg(b.rightItem.roll, 11, -80f, Ease.INOUTSINE);
        addDeg(b.rightItem.roll, 15, 0f, Ease.INOUTQUAD);

        // 左臂：动作 2 压低护身 -> 动作 3 向左后腰际拉回平衡（图 5 & 图 6）
        addDeg(b.leftArm.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.leftArm.pitch, 0, -24f, Ease.OUTQUAD);
        addDeg(b.leftArm.pitch, 3, -32f, Ease.OUTCUBIC);
        addDeg(b.leftArm.pitch, 6, 44f, Ease.OUTEXPO);
        addDeg(b.leftArm.pitch, 11, 38f, Ease.INOUTSINE);
        addDeg(b.leftArm.pitch, 15, 0f, Ease.INOUTQUAD);

        addDeg(b.leftArm.roll, 0, -10f, Ease.OUTQUAD);
        addDeg(b.leftArm.roll, 6, -24f, Ease.OUTEXPO);
        addDeg(b.leftArm.roll, 15, 0f, Ease.INOUTQUAD);

        addDeg(b.leftArm.bend, 0, -22f, Ease.OUTQUAD);
        addDeg(b.leftArm.bend, 6, -38f, Ease.OUTEXPO);
        addDeg(b.leftArm.bend, 15, 0f, Ease.INOUTQUAD);

        // 双腿：动作 2 大弓步疾冲（右腿前跨、左腿大幅后蹬）-> 动作 3 优雅并膝微屈刹停（图 5 & 图 6）
        addDeg(b.rightLeg.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.rightLeg.pitch, 0, -32f, Ease.OUTQUAD);
        addDeg(b.rightLeg.pitch, 3, -44f, Ease.OUTCUBIC);
        addDeg(b.rightLeg.pitch, 6, -28f, Ease.OUTEXPO);
        addDeg(b.rightLeg.pitch, 11, -24f, Ease.INOUTSINE);
        addDeg(b.rightLeg.pitch, 15, 0f, Ease.INOUTQUAD);

        addDeg(b.rightLeg.bend, 0, 42f, Ease.OUTQUAD);
        addDeg(b.rightLeg.bend, 3, 54f, Ease.OUTCUBIC);
        addDeg(b.rightLeg.bend, 6, 68f, Ease.OUTEXPO);
        addDeg(b.rightLeg.bend, 11, 60f, Ease.INOUTSINE);
        addDeg(b.rightLeg.bend, 15, 0f, Ease.INOUTQUAD);

        addDeg(b.leftLeg.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.leftLeg.pitch, 0, 38f, Ease.OUTQUAD);
        addDeg(b.leftLeg.pitch, 3, 54f, Ease.OUTCUBIC);
        addDeg(b.leftLeg.pitch, 6, 18f, Ease.OUTEXPO);
        addDeg(b.leftLeg.pitch, 11, 16f, Ease.INOUTSINE);
        addDeg(b.leftLeg.pitch, 15, 0f, Ease.INOUTQUAD);

        addDeg(b.leftLeg.bend, 0, 18f, Ease.OUTQUAD);
        addDeg(b.leftLeg.bend, 3, 14f, Ease.OUTCUBIC);
        addDeg(b.leftLeg.bend, 6, 58f, Ease.OUTEXPO);
        addDeg(b.leftLeg.bend, 11, 52f, Ease.INOUTSINE);
        addDeg(b.leftLeg.bend, 15, 0f, Ease.INOUTQUAD);

        return b.optimizeEmote().build();
    }

    /**
     * 参考动作 2（图 3 & 图 4）—— 云坠下劈（空中斜劈俯冲循环）：
     * 躯干极低前倾、右肘高拉后蓄执剑斜指后上方、左臂前压护身、双腿前后大幅拉展破空俯冲。
     */
    private static KeyframeAnimation buildCloudDiveLoopAnim() {
        var b = new KeyframeAnimation.AnimationBuilder(AnimationFormat.UNKNOWN);
        b.beginTick = 0;
        b.endTick = 12;
        b.stopTick = 14;
        b.isLooped = true;
        b.returnTick = 0;
        b.isEasingBefore = false;

        addDeg(b.body.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.body.bend, 0, 44f, Ease.INOUTSINE);
        addDeg(b.body.bend, 6, 48f, Ease.INOUTSINE);
        addDeg(b.body.bend, 12, 44f, Ease.INOUTSINE);

        addDeg(b.body.yaw, 0, -22f, Ease.INOUTSINE);
        addDeg(b.torso.yaw, 0, -18f, Ease.INOUTSINE);

        addDeg(b.head.pitch, 0, -32f, Ease.INOUTSINE);
        addDeg(b.head.yaw, 0, 32f, Ease.INOUTSINE);

        addDeg(b.rightArm.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.rightArm.pitch, 0, 46f, Ease.INOUTSINE);
        addDeg(b.rightArm.pitch, 6, 52f, Ease.INOUTSINE);
        addDeg(b.rightArm.pitch, 12, 46f, Ease.INOUTSINE);
        addDeg(b.rightArm.yaw, 0, -18f, Ease.INOUTSINE);
        addDeg(b.rightArm.roll, 0, 48f, Ease.INOUTSINE);
        addDeg(b.rightArm.bend, 0, -86f, Ease.INOUTSINE);

        addDeg(b.rightItem.pitch, 0, 34f, Ease.INOUTSINE);
        addDeg(b.rightItem.roll, 0, 26f, Ease.INOUTSINE);

        addDeg(b.leftArm.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.leftArm.pitch, 0, -30f, Ease.INOUTSINE);
        addDeg(b.leftArm.bend, 0, -26f, Ease.INOUTSINE);

        addDeg(b.rightLeg.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.rightLeg.pitch, 0, -40f, Ease.INOUTSINE);
        addDeg(b.rightLeg.bend, 0, 52f, Ease.INOUTSINE);

        addDeg(b.leftLeg.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.leftLeg.pitch, 0, 52f, Ease.INOUTSINE);
        addDeg(b.leftLeg.bend, 0, 16f, Ease.INOUTSINE);

        return b.optimizeEmote().build();
    }

    /**
     * 参考动作 3（图 5 & 图 6）—— 云坠下劈（触地重劈收势）：
     * 落地瞬间腰身向左狠拧、右臂跨身斜劈左下甩出横斜剑刃、左臂后掠、双膝紧扣微屈卸力后回正。
     */
    private static KeyframeAnimation buildCloudSlamImpactAnim() {
        var b = new KeyframeAnimation.AnimationBuilder(AnimationFormat.UNKNOWN);
        b.beginTick = 0;
        b.endTick = 12;
        b.stopTick = 13;
        b.isLooped = false;
        b.returnTick = 0;
        b.isEasingBefore = false;

        addVal(b.body.y, 0, -0.22f, Ease.OUTEXPO);
        addVal(b.body.y, 3, -0.26f, Ease.OUTCUBIC);
        addVal(b.body.y, 8, -0.18f, Ease.INOUTSINE);
        addVal(b.body.y, 12, 0.0f, Ease.INOUTQUAD);

        addDeg(b.body.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.body.bend, 0, 32f, Ease.OUTEXPO);
        addDeg(b.body.bend, 7, 26f, Ease.INOUTSINE);
        addDeg(b.body.bend, 12, 0f, Ease.INOUTQUAD);

        addDeg(b.body.yaw, 0, 32f, Ease.OUTEXPO);
        addDeg(b.body.yaw, 7, 26f, Ease.INOUTSINE);
        addDeg(b.body.yaw, 12, 0f, Ease.INOUTQUAD);

        addDeg(b.torso.yaw, 0, 26f, Ease.OUTEXPO);
        addDeg(b.torso.yaw, 7, 20f, Ease.INOUTSINE);
        addDeg(b.torso.yaw, 12, 0f, Ease.INOUTQUAD);

        addDeg(b.head.pitch, 0, -18f, Ease.OUTEXPO);
        addDeg(b.head.pitch, 12, 0f, Ease.INOUTQUAD);
        addDeg(b.head.yaw, 0, -46f, Ease.OUTEXPO);
        addDeg(b.head.yaw, 7, -38f, Ease.INOUTSINE);
        addDeg(b.head.yaw, 12, 0f, Ease.INOUTQUAD);

        addDeg(b.rightArm.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.rightArm.pitch, 0, -42f, Ease.OUTEXPO);
        addDeg(b.rightArm.pitch, 7, -36f, Ease.INOUTSINE);
        addDeg(b.rightArm.pitch, 12, 0f, Ease.INOUTQUAD);
        addDeg(b.rightArm.yaw, 0, 50f, Ease.OUTEXPO);
        addDeg(b.rightArm.yaw, 7, 44f, Ease.INOUTSINE);
        addDeg(b.rightArm.yaw, 12, 0f, Ease.INOUTQUAD);
        addDeg(b.rightArm.roll, 0, -26f, Ease.OUTEXPO);
        addDeg(b.rightArm.roll, 12, 0f, Ease.INOUTQUAD);
        addDeg(b.rightArm.bend, 0, -42f, Ease.OUTEXPO);
        addDeg(b.rightArm.bend, 12, 0f, Ease.INOUTQUAD);

        addDeg(b.rightItem.pitch, 0, -24f, Ease.OUTEXPO);
        addDeg(b.rightItem.pitch, 12, 0f, Ease.INOUTQUAD);
        addDeg(b.rightItem.roll, 0, -86f, Ease.OUTEXPO);
        addDeg(b.rightItem.roll, 12, 0f, Ease.INOUTQUAD);

        addDeg(b.leftArm.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.leftArm.pitch, 0, 46f, Ease.OUTEXPO);
        addDeg(b.leftArm.pitch, 12, 0f, Ease.INOUTQUAD);
        addDeg(b.leftArm.roll, 0, -24f, Ease.OUTEXPO);
        addDeg(b.leftArm.roll, 12, 0f, Ease.INOUTQUAD);
        addDeg(b.leftArm.bend, 0, -38f, Ease.OUTEXPO);
        addDeg(b.leftArm.bend, 12, 0f, Ease.INOUTQUAD);

        addDeg(b.rightLeg.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.rightLeg.pitch, 0, -30f, Ease.OUTEXPO);
        addDeg(b.rightLeg.pitch, 12, 0f, Ease.INOUTQUAD);
        addDeg(b.rightLeg.bend, 0, 70f, Ease.OUTEXPO);
        addDeg(b.rightLeg.bend, 12, 0f, Ease.INOUTQUAD);

        addDeg(b.leftLeg.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.leftLeg.pitch, 0, 20f, Ease.OUTEXPO);
        addDeg(b.leftLeg.pitch, 12, 0f, Ease.INOUTQUAD);
        addDeg(b.leftLeg.bend, 0, 60f, Ease.OUTEXPO);
        addDeg(b.leftLeg.bend, 12, 0f, Ease.INOUTQUAD);

        return b.optimizeEmote().build();
    }

    /**
     * 参考动作 1（图 1 & 图 2 持续态）—— 流云滑翔：
     * 保持空中并膝后屈、前倾掠空、右臂后扬持剑斜指后上的飘逸滑翔循环姿态，并带轻柔呼吸浮动。
     */
    private static KeyframeAnimation buildCloudGlideLoopAnim() {
        var b = new KeyframeAnimation.AnimationBuilder(AnimationFormat.UNKNOWN);
        b.beginTick = 0;
        b.endTick = 24;
        b.stopTick = 26;
        b.isLooped = true;
        b.returnTick = 0;
        b.isEasingBefore = false;

        addDeg(b.body.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.body.bend, 0, 38f, Ease.INOUTSINE);
        addDeg(b.body.bend, 12, 42f, Ease.INOUTSINE);
        addDeg(b.body.bend, 24, 38f, Ease.INOUTSINE);

        addDeg(b.body.yaw, 0, -14f, Ease.INOUTSINE);
        addDeg(b.torso.yaw, 0, -12f, Ease.INOUTSINE);

        addDeg(b.head.pitch, 0, -24f, Ease.INOUTSINE);
        addDeg(b.head.yaw, 0, 22f, Ease.INOUTSINE);

        addDeg(b.rightArm.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.rightArm.pitch, 0, 50f, Ease.INOUTSINE);
        addDeg(b.rightArm.pitch, 12, 56f, Ease.INOUTSINE);
        addDeg(b.rightArm.pitch, 24, 50f, Ease.INOUTSINE);
        addDeg(b.rightArm.roll, 0, 42f, Ease.INOUTSINE);
        addDeg(b.rightArm.roll, 12, 46f, Ease.INOUTSINE);
        addDeg(b.rightArm.roll, 24, 42f, Ease.INOUTSINE);
        addDeg(b.rightArm.bend, 0, -68f, Ease.INOUTSINE);

        addDeg(b.rightItem.pitch, 0, 24f, Ease.INOUTSINE);
        addDeg(b.rightItem.roll, 0, 22f, Ease.INOUTSINE);

        addDeg(b.leftArm.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.leftArm.pitch, 0, -34f, Ease.INOUTSINE);
        addDeg(b.leftArm.pitch, 12, -38f, Ease.INOUTSINE);
        addDeg(b.leftArm.pitch, 24, -34f, Ease.INOUTSINE);
        addDeg(b.leftArm.yaw, 0, 14f, Ease.INOUTSINE);
        addDeg(b.leftArm.bend, 0, -22f, Ease.INOUTSINE);

        addDeg(b.rightLeg.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.rightLeg.pitch, 0, 38f, Ease.INOUTSINE);
        addDeg(b.rightLeg.pitch, 12, 44f, Ease.INOUTSINE);
        addDeg(b.rightLeg.pitch, 24, 38f, Ease.INOUTSINE);
        addDeg(b.rightLeg.bend, 0, 74f, Ease.INOUTSINE);

        addDeg(b.leftLeg.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.leftLeg.pitch, 0, 26f, Ease.INOUTSINE);
        addDeg(b.leftLeg.pitch, 12, 32f, Ease.INOUTSINE);
        addDeg(b.leftLeg.pitch, 24, 26f, Ease.INOUTSINE);
        addDeg(b.leftLeg.bend, 0, 68f, Ease.INOUTSINE);

        return b.optimizeEmote().build();
    }
}

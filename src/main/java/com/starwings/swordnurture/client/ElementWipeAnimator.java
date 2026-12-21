package com.starwings.swordnurture.client;

import com.starwings.swordnurture.SwordNurture;
import dev.kosmx.playerAnim.api.firstPerson.FirstPersonMode;
import dev.kosmx.playerAnim.api.layered.IAnimation;
import dev.kosmx.playerAnim.api.layered.KeyframeAnimationPlayer;
import dev.kosmx.playerAnim.api.layered.ModifierLayer;
import dev.kosmx.playerAnim.api.layered.modifier.SpeedModifier;
import dev.kosmx.playerAnim.core.data.AnimationFormat;
import dev.kosmx.playerAnim.core.data.KeyframeAnimation;
import dev.kosmx.playerAnim.core.util.Ease;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.util.Identifier;
import org.jetbrains.annotations.Nullable;

import static com.starwings.swordnurture.client.PlayerAnimHelper.addDeg;
import static com.starwings.swordnurture.client.PlayerAnimHelper.addVal;

/**
 * 基于 {@code playerAnimator} 驱动第三人称「五灵启封·左手抚过剑刃」动作：
 * 仅接管腰腹微倾与双臂/手腕关键帧，不锁定双腿与头部，完整保留施法期间的自由行走与视角转动；
 * 第一人称仍保留精调过的 {@code HeldItemRendererMixin} 铭文拂剑表现（{@code FirstPersonMode.NONE}）。
 */
public final class ElementWipeAnimator {
    public static final Identifier LAYER_ID = Identifier.of(SwordNurture.MOD_ID, "element_wipe");
    private static final int BASE_TICKS = 20;

    private static final KeyframeAnimation HANDHELD_WIPE = buildHandheldWipeAnim();
    private static final KeyframeAnimation PATROL_WIPE = buildPatrolWipeAnim();

    private static boolean registered = false;

    private ElementWipeAnimator() {
    }

    public static void register() {
        if (registered) {
            return;
        }
        registered = true;
        PlayerAnimHelper.registerLayer(LAYER_ID, 1100);
    }

    public static void startWipe(
            @Nullable AbstractClientPlayerEntity player,
            boolean patrolMode,
            int durationTicks
    ) {
        ModifierLayer<IAnimation> layer = PlayerAnimHelper.getLayer(player, LAYER_ID);
        if (layer == null) {
            return;
        }
        float speed = (float) BASE_TICKS / Math.max(1, durationTicks);
        PlayerAnimHelper.clearModifiers(layer);
        layer.addModifierLast(new SpeedModifier(speed));
        layer.setAnimation(
                new KeyframeAnimationPlayer(patrolMode ? PATROL_WIPE : HANDHELD_WIPE)
                        .setFirstPersonMode(FirstPersonMode.NONE)
        );
    }

    public static boolean isWiping(@Nullable AbstractClientPlayerEntity player) {
        return PlayerAnimHelper.isLayerActive(player, LAYER_ID);
    }

    private static KeyframeAnimation buildHandheldWipeAnim() {
        var b = new KeyframeAnimation.AnimationBuilder(AnimationFormat.UNKNOWN);
        b.beginTick = 0;
        b.endTick = BASE_TICKS;
        b.stopTick = BASE_TICKS + 1;
        b.isLooped = false;
        b.returnTick = 0;
        b.isEasingBefore = false;

        // 仅微俯上半身聚焦剑刃（不设置腿部关键帧，保留行走）
        addDeg(b.body.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.body.bend, 0, 0f, Ease.OUTCUBIC);
        addDeg(b.body.bend, 3, 10f, Ease.INOUTSINE);
        addDeg(b.body.bend, 17, 10f, Ease.INOUTSINE);
        addDeg(b.body.bend, 20, 0f, Ease.INOUTQUAD);

        // 右手屈肘前引略向外展，避免剑身与剑尖贴近胸口穿模
        addDeg(b.rightArm.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.rightArm.pitch, 0, 0f, Ease.OUTCUBIC);
        addDeg(b.rightArm.pitch, 3, -58f, Ease.INOUTSINE);
        addDeg(b.rightArm.pitch, 17, -58f, Ease.INOUTSINE);
        addDeg(b.rightArm.pitch, 20, 0f, Ease.INOUTQUAD);

        addDeg(b.rightArm.yaw, 0, 0f, Ease.OUTCUBIC);
        addDeg(b.rightArm.yaw, 3, 4f, Ease.INOUTSINE);
        addDeg(b.rightArm.yaw, 17, 4f, Ease.INOUTSINE);
        addDeg(b.rightArm.yaw, 20, 0f, Ease.INOUTQUAD);

        addDeg(b.rightArm.roll, 0, 0f, Ease.OUTCUBIC);
        addDeg(b.rightArm.roll, 3, 14f, Ease.INOUTSINE);
        addDeg(b.rightArm.roll, 17, 14f, Ease.INOUTSINE);
        addDeg(b.rightArm.roll, 20, 0f, Ease.INOUTQUAD);

        addDeg(b.rightArm.bend, 0, 0f, Ease.OUTCUBIC);
        addDeg(b.rightArm.bend, 3, -64f, Ease.INOUTSINE);
        addDeg(b.rightArm.bend, 17, -64f, Ease.INOUTSINE);
        addDeg(b.rightArm.bend, 20, 0f, Ease.INOUTQUAD);

        // 手腕横剑略向前外斜（远离身体胸前，剑柄补偿锁在拳心）
        addVal(b.rightItem.x, 0, 0.0f, Ease.OUTCUBIC);
        addVal(b.rightItem.x, 3, -0.55f, Ease.INOUTSINE);
        addVal(b.rightItem.x, 17, -0.55f, Ease.INOUTSINE);
        addVal(b.rightItem.x, 20, 0.0f, Ease.INOUTQUAD);

        addVal(b.rightItem.y, 0, 0.0f, Ease.OUTCUBIC);
        addVal(b.rightItem.y, 3, 0.28f, Ease.INOUTSINE);
        addVal(b.rightItem.y, 17, 0.28f, Ease.INOUTSINE);
        addVal(b.rightItem.y, 20, 0.0f, Ease.INOUTQUAD);

        addVal(b.rightItem.z, 0, 0.0f, Ease.OUTCUBIC);
        addVal(b.rightItem.z, 3, 0.47f, Ease.INOUTSINE);
        addVal(b.rightItem.z, 17, 0.47f, Ease.INOUTSINE);
        addVal(b.rightItem.z, 20, 0.0f, Ease.INOUTQUAD);

        addDeg(b.rightItem.pitch, 0, 0f, Ease.OUTCUBIC);
        addDeg(b.rightItem.pitch, 3, -35f, Ease.INOUTSINE);
        addDeg(b.rightItem.pitch, 17, -35f, Ease.INOUTSINE);
        addDeg(b.rightItem.pitch, 20, 0f, Ease.INOUTQUAD);

        addDeg(b.rightItem.yaw, 0, 0f, Ease.OUTCUBIC);
        addDeg(b.rightItem.yaw, 3, -60f, Ease.INOUTSINE);
        addDeg(b.rightItem.yaw, 17, -60f, Ease.INOUTSINE);
        addDeg(b.rightItem.yaw, 20, 0f, Ease.INOUTQUAD);

        addDeg(b.rightItem.roll, 0, 0f, Ease.OUTCUBIC);
        addDeg(b.rightItem.roll, 3, 100f, Ease.INOUTSINE);
        addDeg(b.rightItem.roll, 17, 100f, Ease.INOUTSINE);
        addDeg(b.rightItem.roll, 20, 0f, Ease.INOUTQUAD);

        // 左臂屈肘保持前探距离，顺外展剑刃自右向左稳稳抚过不穿模
        addDeg(b.leftArm.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.leftArm.pitch, 0, 0f, Ease.OUTCUBIC);
        addDeg(b.leftArm.pitch, 3, -86f, Ease.INOUTSINE);
        addDeg(b.leftArm.pitch, 10, -88f, Ease.INOUTSINE);
        addDeg(b.leftArm.pitch, 17, -88f, Ease.INOUTSINE);
        addDeg(b.leftArm.pitch, 20, 0f, Ease.INOUTQUAD);

        addDeg(b.leftArm.yaw, 0, 0f, Ease.OUTCUBIC);
        addDeg(b.leftArm.yaw, 3, 36f, Ease.INOUTSINE);
        addDeg(b.leftArm.yaw, 10, 24f, Ease.INOUTSINE);
        addDeg(b.leftArm.yaw, 17, 11f, Ease.INOUTSINE);
        addDeg(b.leftArm.yaw, 20, 0f, Ease.INOUTQUAD);

        addDeg(b.leftArm.roll, 0, 0f, Ease.OUTCUBIC);
        addDeg(b.leftArm.roll, 3, -14f, Ease.INOUTSINE);
        addDeg(b.leftArm.roll, 10, -15f, Ease.INOUTSINE);
        addDeg(b.leftArm.roll, 17, -20f, Ease.INOUTSINE);
        addDeg(b.leftArm.roll, 20, 0f, Ease.INOUTQUAD);

        addDeg(b.leftArm.bend, 0, 0f, Ease.OUTCUBIC);
        addDeg(b.leftArm.bend, 3, -22f, Ease.INOUTSINE);
        addDeg(b.leftArm.bend, 10, -24f, Ease.INOUTSINE);
        addDeg(b.leftArm.bend, 17, -20f, Ease.INOUTSINE);
        addDeg(b.leftArm.bend, 20, 0f, Ease.INOUTQUAD);

        return b.optimizeEmote().build();
    }

    private static KeyframeAnimation buildPatrolWipeAnim() {
        var b = new KeyframeAnimation.AnimationBuilder(AnimationFormat.UNKNOWN);
        b.beginTick = 0;
        b.endTick = BASE_TICKS;
        b.stopTick = BASE_TICKS + 1;
        b.isLooped = false;
        b.returnTick = 0;
        b.isEasingBefore = false;

        // 剑巡模式：飞剑悬停于身前，仅腰腹微前探并以左臂屈肘抚过身前剑身
        addDeg(b.body.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.body.bend, 0, 0f, Ease.OUTCUBIC);
        addDeg(b.body.bend, 3, 8f, Ease.INOUTSINE);
        addDeg(b.body.bend, 17, 8f, Ease.INOUTSINE);
        addDeg(b.body.bend, 20, 0f, Ease.INOUTQUAD);

        addDeg(b.leftArm.bendDirection, 0, 0f, Ease.LINEAR);
        addDeg(b.leftArm.pitch, 0, 0f, Ease.OUTCUBIC);
        addDeg(b.leftArm.pitch, 3, -58f, Ease.INOUTSINE);
        addDeg(b.leftArm.pitch, 10, -62f, Ease.INOUTSINE);
        addDeg(b.leftArm.pitch, 17, -64f, Ease.INOUTSINE);
        addDeg(b.leftArm.pitch, 20, 0f, Ease.INOUTQUAD);

        addDeg(b.leftArm.yaw, 0, 0f, Ease.OUTCUBIC);
        addDeg(b.leftArm.yaw, 3, 28f, Ease.INOUTSINE);
        addDeg(b.leftArm.yaw, 10, 8f, Ease.INOUTSINE);
        addDeg(b.leftArm.yaw, 17, -14f, Ease.INOUTSINE);
        addDeg(b.leftArm.yaw, 20, 0f, Ease.INOUTQUAD);

        addDeg(b.leftArm.roll, 0, 0f, Ease.OUTCUBIC);
        addDeg(b.leftArm.roll, 3, -6f, Ease.INOUTSINE);
        addDeg(b.leftArm.roll, 17, -14f, Ease.INOUTSINE);
        addDeg(b.leftArm.roll, 20, 0f, Ease.INOUTQUAD);

        addDeg(b.leftArm.bend, 0, 0f, Ease.OUTCUBIC);
        addDeg(b.leftArm.bend, 3, -56f, Ease.INOUTSINE);
        addDeg(b.leftArm.bend, 10, -48f, Ease.INOUTSINE);
        addDeg(b.leftArm.bend, 17, -38f, Ease.INOUTSINE);
        addDeg(b.leftArm.bend, 20, 0f, Ease.INOUTQUAD);

        return b.optimizeEmote().build();
    }
}

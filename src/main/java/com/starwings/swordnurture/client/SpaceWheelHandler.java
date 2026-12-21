package com.starwings.swordnurture.client;

import net.minecraft.entity.player.PlayerEntity;

/**
 * 兼容代理类：原 X 键战术轮盘已并入唯一动态主轮盘 {@link AbilityWheelHandler}，
 * 此处仅保留静态方法转发以兼容历史调用点，不再注册独立按键或渲染。
 */
public final class SpaceWheelHandler {
    private SpaceWheelHandler() {
    }

    public static void register() {
        // 已并入 AbilityWheelHandler
    }

    public static boolean isWheelOpen() {
        return false;
    }

    public static String getSelectedSpaceArt(PlayerEntity player) {
        return AbilityWheelHandler.getSelectedCombatArt(player);
    }
}

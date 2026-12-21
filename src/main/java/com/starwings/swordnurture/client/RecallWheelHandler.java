package com.starwings.swordnurture.client;

import com.starwings.swordnurture.client.ui.ModKeybinds;
import com.starwings.swordnurture.network.RecallWheelActionPayload;
import com.starwings.swordnurture.network.SyncRecallListPayload;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.MinecraftClient;

/**
 * 「剑来」单键智能切态处理器（默认 {@code V} 键）：
 * <ul>
 *     <li>未握持本命剑时轻点：立刻「剑来 · 召剑」；</li>
 *     <li>主手握持本命剑时轻点：立刻「剑归主坛」；</li>
 *     <li>「定坛为归」已移入《养剑录》望坛定归按钮，彻底取消冗余轮盘。</li>
 * </ul>
 */
public class RecallWheelHandler {
    private static int recallCooldownTicks = 0;

    public static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(RecallWheelHandler::onClientTick);
    }

    public static boolean isWheelOpen() {
        return false;
    }

    public static void onSyncRecallList(SyncRecallListPayload payload) {
        // 保留兼容旧包接收口
    }

    private static void onClientTick(MinecraftClient client) {
        if (recallCooldownTicks > 0) {
            recallCooldownTicks--;
        }
        if (ModKeybinds.swordComeKey == null) {
            return;
        }
        boolean pressed = false;
        while (ModKeybinds.swordComeKey.wasPressed()) {
            pressed = true;
        }
        if (!pressed) {
            return;
        }
        if (client.player == null || client.world == null || client.currentScreen != null
                || AbilityWheelHandler.isWheelOpen() || recallCooldownTicks > 0) {
            return;
        }
        ClientPlayNetworking.send(new RecallWheelActionPayload(RecallWheelActionPayload.ACTION_TOGGLE));
        recallCooldownTicks = 12;
    }
}

package com.starwings.swordnurture.client.ui;

import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import org.lwjgl.glfw.GLFW;

/**
 * 集中管理全模组三大核心热键并提供动态显示名称（改键后全界面实时生效）。
 * <ul>
 *     <li>{@link #ABILITY_WHEEL}（默认 R）：唯一动态神通轮盘（仅展示当前剑已领悟神通，万剑期间切万剑盘）</li>
 *     <li>{@link #COMBAT_CAST}（默认 C）：施展/蓄势当前已选战技，或特殊态控剑（虚空斩出、血海归元、万剑控剑）</li>
 *     <li>{@link #SWORD_COME}（默认 V）：点击「剑来 · 召剑」，在手再点「剑归主坛」</li>
 * </ul>
 */
public final class ModKeybinds {
    public static final String KEY_ABILITY_WHEEL = "key.swordnurture.ability_wheel";
    public static final String KEY_COMBAT_CAST = "key.swordnurture.space_cast";
    public static final String KEY_SWORD_COME = "key.swordnurture.sword_come";
    private static final String CATEGORY = "category.swordnurture.main";

    public static KeyBinding abilityWheelKey;
    public static KeyBinding combatCastKey;
    public static KeyBinding swordComeKey;

    private ModKeybinds() {
    }

    public static void register() {
        abilityWheelKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                KEY_ABILITY_WHEEL,
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_R,
                CATEGORY
        ));
        combatCastKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                KEY_COMBAT_CAST,
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_C,
                CATEGORY
        ));
        swordComeKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                KEY_SWORD_COME,
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_V,
                CATEGORY
        ));
    }

    public static String getKeyLabel(KeyBinding keyBinding, String fallback) {
        if (keyBinding == null) {
            return fallback;
        }
        String text = keyBinding.getBoundKeyLocalizedText().getString();
        return (text == null || text.isEmpty()) ? fallback : text;
    }

    public static String getWheelKeyLabel() {
        return getKeyLabel(abilityWheelKey, "R");
    }

    public static String getCastKeyLabel() {
        return getKeyLabel(combatCastKey, "C");
    }

    public static String getSwordComeKeyLabel() {
        return getKeyLabel(swordComeKey, "V");
    }
}

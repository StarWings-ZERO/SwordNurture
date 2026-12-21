package com.starwings.swordnurture.client.ui;

/**
 * 全模组统一水墨丹青 / 玄铁枯金视觉色板（与《养剑录》保持一致）。
 */
public final class ModUiTheme {
    // 沉墨黛青暗底（铸剑炉、战斗 HUD）
    public static final int INK_OUTER = 0xFF14191F;
    public static final int INK_BG = 0xE61C232B;
    public static final int INK_PANEL = 0xFF222A33;
    public static final int INK_INNER = 0xFF29323D;
    public static final int INK_SLOT_BG = 0xFF171D25;
    public static final int INK_SLOT_INNER = 0xFF1F2732;

    // 熟宣古纸亮底（《养剑录》、浮空金纸悬停浮卡）
    public static final int PAPER_OUTER = 0xFF2B241B;
    public static final int PAPER_BG = 0xF2EFE3CA;
    public static final int PAPER_INNER = 0xF5F6ECD6;
    public static final int PAPER_LINE = 0xFF8B7351;
    public static final int PAPER_INK = 0xFF2B241C;
    public static final int PAPER_INK_SUB = 0xFF5D4F3E;

    // 枯金与古铜高亮
    public static final int GOLD_BRIGHT = 0xFFE8C87A;
    public static final int GOLD_MID = 0xFFB89242;
    public static final int GOLD_DIM = 0xFF7D622D;

    // 灵青（灵力 / 修为 / 剑意）
    public static final int SPIRIT_BRIGHT = 0xFF7CE8F8;
    public static final int SPIRIT_MID = 0xFF3FB4CC;
    public static final int SPIRIT_DEEP = 0xFF1F5D70;

    // 朱砂红（激活印章 / 危急 / 透支 / 重铸按钮）
    public static final int CINNABAR_BRIGHT = 0xFFE25A48;
    public static final int CINNABAR_MID = 0xFFB43B2E;
    public static final int CINNABAR_DARK = 0xFF6B221B;

    // 浅灰文字（暗底上）
    public static final int TEXT_LIGHT = 0xFFF2E6CA;
    public static final int TEXT_MUTED = 0xFF9EA7B3;
    public static final int TEXT_DIM = 0xFF6E7785;

    private ModUiTheme() {
    }

    public static int withAlpha(int argb, float alphaScale) {
        int a = (argb >>> 24) & 0xFF;
        int scaled = Math.max(0, Math.min(255, Math.round(a * alphaScale)));
        return (scaled << 24) | (argb & 0x00FFFFFF);
    }

    public static int rgbWithAlpha(int rgb, int alpha) {
        int a = Math.max(0, Math.min(255, alpha));
        return (a << 24) | (rgb & 0x00FFFFFF);
    }
}

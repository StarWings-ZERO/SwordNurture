package com.starwings.swordnurture.client.ui;

import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.Text;

/**
 * 全模组共享的古风 UI 绘制原语（边框、枯金包角、灵力条、方印、自定义按钮）。
 */
public final class ModUiWidgets {
    private ModUiWidgets() {
    }

    /**
     * 绘制沉墨黛青暗底面板 + 枯金双边 + 四角包角。
     */
    public static void drawInkPanel(DrawContext ctx, int x, int y, int w, int h, float alpha) {
        if (alpha <= 0.01f) {
            return;
        }
        int outer = ModUiTheme.withAlpha(ModUiTheme.INK_OUTER, alpha);
        int bg = ModUiTheme.withAlpha(ModUiTheme.INK_BG, alpha);
        int border = ModUiTheme.withAlpha(ModUiTheme.GOLD_DIM, alpha);
        int corner = ModUiTheme.withAlpha(ModUiTheme.GOLD_BRIGHT, alpha);

        ctx.fill(x - 1, y - 1, x + w + 1, y + h + 1, outer);
        ctx.fill(x, y, x + w, y + h, bg);

        // 细金内框
        ctx.fill(x + 1, y + 1, x + w - 1, y + 2, border);
        ctx.fill(x + 1, y + h - 2, x + w - 1, y + h - 1, border);
        ctx.fill(x + 1, y + 1, x + 2, y + h - 1, border);
        ctx.fill(x + w - 2, y + 1, x + w - 1, y + h - 1, border);

        drawCornerBrackets(ctx, x, y, w, h, 4, corner);
    }

    /**
     * 绘制熟宣古纸浮卡（用于浮空金纸悬停提示等）。
     */
    public static void drawPaperCard(DrawContext ctx, int x, int y, int w, int h, int accentRgb, float alpha) {
        if (alpha <= 0.01f) {
            return;
        }
        int outer = ModUiTheme.withAlpha(ModUiTheme.PAPER_OUTER, alpha);
        int bg = ModUiTheme.withAlpha(ModUiTheme.PAPER_BG, alpha);
        int inner = ModUiTheme.withAlpha(ModUiTheme.PAPER_INNER, alpha);
        int line = ModUiTheme.withAlpha(ModUiTheme.PAPER_LINE, alpha);
        int accent = ModUiTheme.rgbWithAlpha(accentRgb, Math.round(235 * alpha));

        ctx.fill(x - 1, y - 1, x + w + 1, y + h + 1, outer);
        ctx.fill(x, y, x + w, y + h, bg);
        ctx.fill(x + 2, y + 2, x + w - 2, y + h - 2, inner);

        // 宣纸内框线
        ctx.fill(x + 2, y + 2, x + w - 2, y + 3, line);
        ctx.fill(x + 2, y + h - 3, x + w - 2, y + h - 2, line);
        ctx.fill(x + 2, y + 2, x + 3, y + h - 2, line);
        ctx.fill(x + w - 3, y + 2, x + w - 2, y + h - 2, line);

        // 顶部品阶色饰条与四角金点
        ctx.fill(x + 3, y + 3, x + w - 3, y + 5, accent);
        drawCornerBrackets(ctx, x, y, w, h, 3, accent);
    }

    /**
     * 四角枯金/高亮包角。
     */
    public static void drawCornerBrackets(DrawContext ctx, int x, int y, int w, int h, int len, int color) {
        // 左上
        ctx.fill(x, y, x + len, y + 1, color);
        ctx.fill(x, y, x + 1, y + len, color);
        // 右上
        ctx.fill(x + w - len, y, x + w, y + 1, color);
        ctx.fill(x + w - 1, y, x + w, y + len, color);
        // 左下
        ctx.fill(x, y + h - 1, x + len, y + h, color);
        ctx.fill(x, y + h - len, x + 1, y + h, color);
        // 右下
        ctx.fill(x + w - len, y + h - 1, x + w, y + h, color);
        ctx.fill(x + w - 1, y + h - len, x + w, y + h, color);
    }

    /**
     * 绘制古风凹槽格框（铸剑炉等容器用）。
     */
    public static void drawSlotBox(DrawContext ctx, int x, int y, int borderColor) {
        ctx.fill(x - 1, y - 1, x + 19, y + 19, borderColor);
        ctx.fill(x, y, x + 18, y + 18, ModUiTheme.INK_SLOT_BG);
        ctx.fill(x + 1, y + 1, x + 17, y + 17, ModUiTheme.INK_SLOT_INNER);
    }

    /**
     * 绘制细长灵力/修为水墨条。
     */
    public static void drawSpiritBar(DrawContext ctx, int x, int y, int w, int h,
                                     float ratio, int fillColor, int highlightColor, float alpha) {
        float clamped = Math.max(0.0f, Math.min(1.0f, ratio));
        int frame = ModUiTheme.withAlpha(ModUiTheme.INK_OUTER, alpha);
        int track = ModUiTheme.withAlpha(0xCC12171E, alpha);
        ctx.fill(x - 1, y - 1, x + w + 1, y + h + 1, frame);
        ctx.fill(x, y, x + w, y + h, track);
        int fillW = Math.round(w * clamped);
        if (fillW > 0) {
            ctx.fill(x, y, x + fillW, y + h, ModUiTheme.withAlpha(fillColor, alpha));
            if (h >= 4) {
                ctx.fill(x, y + 1, x + fillW, y + 2, ModUiTheme.withAlpha(highlightColor, alpha));
            }
        }
    }

    /**
     * 绘制古风状态小方印（12x12 或自适应）。
     */
    public static void drawSealBadge(DrawContext ctx, TextRenderer tr, int x, int y,
                                     String glyph, int bgRgb, int borderRgb, int textRgb, float alpha) {
        int size = 13;
        int bg = ModUiTheme.rgbWithAlpha(bgRgb, Math.round(215 * alpha));
        int border = ModUiTheme.rgbWithAlpha(borderRgb, Math.round(240 * alpha));
        int textCol = ModUiTheme.rgbWithAlpha(textRgb, Math.round(255 * alpha));

        ctx.fill(x, y, x + size, y + size, border);
        ctx.fill(x + 1, y + 1, x + size - 1, y + size - 1, bg);
        int tw = tr.getWidth(glyph);
        ctx.drawText(tr, glyph, x + (size - tw) / 2 + 1, y + 3, textCol, false);
    }

    /**
     * 绘制古风扁平按钮（供铸剑炉、《养剑录》内交互按钮共用）。
     */
    public static void drawGuFengButton(DrawContext ctx, TextRenderer tr, int x, int y, int w, int h,
                                        Text label, boolean enabled, boolean hovered, boolean cinnabarStyle) {
        int border;
        int bg;
        int textCol;
        if (!enabled) {
            border = 0xFF4C535E;
            bg = 0xFF262C35;
            textCol = 0xFF7B838E;
        } else if (cinnabarStyle) {
            border = hovered ? ModUiTheme.GOLD_BRIGHT : ModUiTheme.GOLD_MID;
            bg = hovered ? ModUiTheme.CINNABAR_BRIGHT : ModUiTheme.CINNABAR_MID;
            textCol = 0xFFFFF4DC;
        } else {
            border = hovered ? ModUiTheme.GOLD_BRIGHT : ModUiTheme.GOLD_MID;
            bg = hovered ? 0xFF3A4452 : 0xFF2A323D;
            textCol = hovered ? 0xFFFFF4D2 : ModUiTheme.TEXT_LIGHT;
        }

        ctx.fill(x - 1, y - 1, x + w + 1, y + h + 1, ModUiTheme.INK_OUTER);
        ctx.fill(x, y, x + w, y + h, border);
        ctx.fill(x + 1, y + 1, x + w - 1, y + h - 1, bg);
        if (enabled) {
            drawCornerBrackets(ctx, x, y, w, h, 3, hovered ? 0xFFFFE4A0 : ModUiTheme.GOLD_BRIGHT);
        }
        int tw = tr.getWidth(label);
        ctx.drawText(tr, label, x + (w - tw) / 2, y + (h - 8) / 2, textCol, false);
    }
}

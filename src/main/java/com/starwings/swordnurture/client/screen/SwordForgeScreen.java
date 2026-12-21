package com.starwings.swordnurture.client.screen;

import com.starwings.swordnurture.block.entity.SwordForgeBlockEntity;
import com.starwings.swordnurture.client.ui.ModUiTheme;
import com.starwings.swordnurture.client.ui.ModUiWidgets;
import com.starwings.swordnurture.screen.SwordForgeScreenHandler;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;

/**
 * 「铸剑炉」沉墨黛青玄铁鎏金国风界面（复用统一主题色板、古风自绘按钮与实时温养/重铸预览）。
 */
public class SwordForgeScreen extends HandledScreen<SwordForgeScreenHandler> {
    private static final int BTN_REL_X = 87;
    private static final int BTN_REL_Y = 55;
    private static final int BTN_W = 46;
    private static final int BTN_H = 18;

    public SwordForgeScreen(SwordForgeScreenHandler handler, PlayerInventory inventory, Text title) {
        super(handler, inventory, title);
        this.backgroundWidth = 176;
        this.backgroundHeight = 192;
        this.titleY = 6;
        this.playerInventoryTitleY = 96;
    }

    @Override
    protected void init() {
        super.init();
        this.titleX = (this.backgroundWidth - this.textRenderer.getWidth(this.title)) / 2;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && isOverReforgeButton(mouseX, mouseY) && this.handler.canClickReforge()) {
            if (this.client != null && this.client.interactionManager != null) {
                this.client.interactionManager.clickButton(this.handler.syncId, SwordForgeScreenHandler.BUTTON_START_REFORGE);
                if (this.client.player != null) {
                    this.client.player.playSound(SoundEvents.UI_BUTTON_CLICK.value(), 0.6f, 1.05f);
                }
            }
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    private boolean isOverReforgeButton(double mouseX, double mouseY) {
        int bx = this.x + BTN_REL_X;
        int by = this.y + BTN_REL_Y;
        return mouseX >= bx && mouseX <= bx + BTN_W && mouseY >= by && mouseY <= by + BTN_H;
    }

    @Override
    protected void drawBackground(DrawContext context, float delta, int mouseX, int mouseY) {
        int x = this.x;
        int y = this.y;
        int w = this.backgroundWidth;
        int h = this.backgroundHeight;

        // 统一沉墨黛青 + 枯金双边 + 四角包角
        ModUiWidgets.drawInkPanel(context, x, y, w, h, 1.0f);
        // 标题底分隔金线 & 背包分隔线
        context.fill(x + 8, y + 17, x + w - 8, y + 18, ModUiTheme.GOLD_DIM);
        context.fill(x + 6, y + 92, x + w - 6, y + 93, 0xFF454E5E);

        // 4 个铸剑炉槽位凹框
        ModUiWidgets.drawSlotBox(context, x + 23, y + 41, ModUiTheme.SPIRIT_MID); // 本命剑槽
        ModUiWidgets.drawSlotBox(context, x + 63, y + 27, ModUiTheme.GOLD_MID);   // 新剑体槽
        ModUiWidgets.drawSlotBox(context, x + 63, y + 59, ModUiTheme.SPIRIT_MID); // 灵石槽
        ModUiWidgets.drawSlotBox(context, x + 139, y + 41, ModUiTheme.GOLD_BRIGHT); // 成品槽

        // 槽位间的引导细线（本命剑 + 新剑体 + 灵石 -> 地火进度条 -> 成品）
        context.fill(x + 43, y + 50, x + 60, y + 51, ModUiTheme.GOLD_DIM);
        context.fill(x + 83, y + 40, x + 87, y + 41, ModUiTheme.GOLD_DIM);
        context.fill(x + 133, y + 40, x + 138, y + 41, ModUiTheme.GOLD_DIM);

        // 玩家背包 3x9 + 9 槽位凹框
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                ModUiWidgets.drawSlotBox(context, x + 7 + col * 18, y + 105 + row * 18, 0xFF424B5A);
            }
        }
        for (int col = 0; col < 9; col++) {
            ModUiWidgets.drawSlotBox(context, x + 7 + col * 18, y + 163, 0xFF424B5A);
        }

        // 中央地火铸造进度条
        int barX = x + 88;
        int barY = y + 37;
        int barW = 44;
        int barH = 7;
        float prog = this.handler.getForgeProgress();
        ModUiWidgets.drawSpiritBar(context, barX, barY, barW, barH, prog,
                ModUiTheme.SPIRIT_MID, ModUiTheme.GOLD_BRIGHT, 1.0f);

        // 古风自定义「重铸剑胎」按钮
        boolean canReforge = this.handler.canClickReforge();
        boolean hovered = isOverReforgeButton(mouseX, mouseY);
        ModUiWidgets.drawGuFengButton(context, this.textRenderer,
                x + BTN_REL_X, y + BTN_REL_Y, BTN_W, BTN_H,
                Text.literal(this.handler.isForging() ? "重铸中" : "重铸剑胎"),
                canReforge, hovered, true);

        // 槽位标签
        context.drawText(this.textRenderer, "本命剑", x + 17, y + 30, ModUiTheme.SPIRIT_BRIGHT, false);
        context.drawText(this.textRenderer, "新剑体", x + 57, y + 18, ModUiTheme.GOLD_BRIGHT, false);
        context.drawText(this.textRenderer, "灵石×2", x + 57, y + 79, ModUiTheme.SPIRIT_BRIGHT, false);
        context.drawText(this.textRenderer, "成品", x + 139, y + 30, ModUiTheme.GOLD_BRIGHT, false);

        // 底部动态状态提示（温养修补 / 重铸继承预览）
        String statusHint = getForgeStatusHint(canReforge, prog);
        if (!statusHint.isEmpty()) {
            int sw = this.textRenderer.getWidth(statusHint);
            int color = canReforge ? ModUiTheme.GOLD_BRIGHT
                    : (this.handler.isForging() ? ModUiTheme.SPIRIT_BRIGHT : ModUiTheme.TEXT_MUTED);
            context.drawText(this.textRenderer, statusHint, x + (w - sw) / 2, y + 81, color, false);
        }
    }

    private String getForgeStatusHint(boolean canReforge, float prog) {
        if (this.handler.isForging()) {
            return "地火重铸中 " + Math.round(prog * 100) + "%";
        }
        if (canReforge) {
            return "继承修为神通 · 合并附魔";
        }
        ItemStack bound = this.handler.slots.get(SwordForgeBlockEntity.SLOT_BOUND_SWORD).getStack();
        ItemStack target = this.handler.slots.get(SwordForgeBlockEntity.SLOT_NEW_SWORD).getStack();
        if (!bound.isEmpty() && target.isEmpty() && bound.isDamaged()) {
            return "炉火温养 · 自动修补耐久";
        }
        return "";
    }

    @Override
    protected void drawForeground(DrawContext context, int mouseX, int mouseY) {
        context.drawText(this.textRenderer, this.title, this.titleX, this.titleY, ModUiTheme.GOLD_BRIGHT, false);
        context.drawText(this.textRenderer, this.playerInventoryTitle, this.playerInventoryTitleX, this.playerInventoryTitleY, ModUiTheme.TEXT_MUTED, false);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        this.drawMouseoverTooltip(context, mouseX, mouseY);
    }
}

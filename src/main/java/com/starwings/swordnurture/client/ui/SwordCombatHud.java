package com.starwings.swordnurture.client.ui;

import com.mojang.blaze3d.systems.RenderSystem;
import com.starwings.swordnurture.client.AbilityWheelHandler;
import com.starwings.swordnurture.client.BloodArtsClientState;
import com.starwings.swordnurture.client.MyriadSwordsClientState;
import com.starwings.swordnurture.client.VoidWalkClientState;
import com.starwings.swordnurture.component.SwordArt;
import com.starwings.swordnurture.component.SwordNurtureData;
import com.starwings.swordnurture.entity.SwordMountEntity;
import com.starwings.swordnurture.network.SyncMyriadSwordsPayload;
import com.starwings.swordnurture.registry.ModComponents;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.MathHelper;

import java.util.ArrayList;
import java.util.List;

/**
 * 极简悬浮道符风战斗 HUD（与 R 键 3D 八卦道符轮盘同源美学：无厚重黑底板，通透古宣纸符牌 + 纤细枯金灵力丝线 + 微缩朱砂道印）：
 * <ul>
 *     <li>上排：小巧半透明古宣纸道符牌（实时显示动态按键 + 当前战技/形态）与激活状态微印；</li>
 *     <li>下排：3px 纤细枯金丝灵力剑尺 + 轻盈悬浮灵力值/透支倒计时；</li>
 *     <li>位置（右下角/左下角/隐藏）与空闲自动淡出均可在《养剑录》设置页实时切换。</li>
 * </ul>
 */
public final class SwordCombatHud {
    private static final int BAR_W = 92;
    private static final int BAR_H = 3;
    private static final int TALISMAN_H = 14;
    private static final int MARGIN_X = 10;
    private static final int MARGIN_Y = 9;

    private static float currentAlpha = 0.0f;
    private static float smoothedSpiritRatio = 1.0f;
    private static long lastRenderNano = 0L;

    private SwordCombatHud() {
    }

    public static void register() {
        HudRenderCallback.EVENT.register(SwordCombatHud::onHudRender);
    }

    private static void onHudRender(DrawContext ctx, RenderTickCounter tickCounter) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null || client.world == null || client.options.hudHidden) {
            return;
        }
        ClientUiConfig.HudPosition pos = ClientUiConfig.getHudPosition();
        if (pos == ClientUiConfig.HudPosition.HIDDEN) {
            currentAlpha = 0.0f;
            return;
        }

        PlayerEntity player = client.player;
        SwordNurtureData data = AbilityWheelHandler.findPrimaryBoundSwordData(player);
        boolean myriadActive = MyriadSwordsClientState.isLocalActive();
        boolean voidWalking = VoidWalkClientState.isLocalVoidWalking();
        boolean flying = player.getVehicle() instanceof SwordMountEntity;

        if (data == null && !myriadActive && !voidWalking) {
            currentAlpha = 0.0f;
            return;
        }

        long now = System.nanoTime();
        float dt = lastRenderNano == 0L ? 0.016f : MathHelper.clamp((now - lastRenderNano) / 1_000_000_000.0f, 0.0f, 0.1f);
        lastRenderNano = now;

        boolean holdingSword = isHoldingOwnedAwakenedSword(player);
        boolean patrolActive = AbilityWheelHandler.isPatrolEnabled();
        boolean crimsonActive = BloodArtsClientState.isLocalCrimsonDomainActive();
        boolean symbiosisActive = BloodArtsClientState.isLocalSymbiosisActive();
        SwordArt activeElement = getActiveElement(player, data);
        boolean elementActive = activeElement != null;

        int maxSpirit = data != null ? Math.max(1, data.getEffectiveMaxSpiritEnergy()) : 100;
        int spirit = data != null ? MathHelper.clamp(data.spiritEnergy(), 0, maxSpirit) : maxSpirit;
        boolean overdrafted = data != null && data.isSpiritOverdrafted();
        boolean spiritNotFull = data != null && spirit < maxSpirit;

        boolean engaged = holdingSword || flying || myriadActive || voidWalking
                || patrolActive || elementActive || crimsonActive || symbiosisActive
                || overdrafted || spiritNotFull || AbilityWheelHandler.isWheelOpen();

        float targetAlpha = (!ClientUiConfig.isHudAutoFade() || engaged) ? 1.0f : 0.0f;
        float fadeSpeed = targetAlpha > currentAlpha ? 7.5f : 3.4f;
        currentAlpha = MathHelper.clamp(currentAlpha + (targetAlpha - currentAlpha) * Math.min(1.0f, dt * fadeSpeed), 0.0f, 1.0f);
        if (currentAlpha <= 0.02f) {
            return;
        }

        float targetRatio = data != null ? (spirit / (float) maxSpirit) : 1.0f;
        smoothedSpiritRatio += (targetRatio - smoothedSpiritRatio) * Math.min(1.0f, dt * 10.0f);

        TextRenderer tr = client.textRenderer;
        int sw = ctx.getScaledWindowWidth();
        int sh = ctx.getScaledWindowHeight();
        boolean alignRight = (pos == ClientUiConfig.HudPosition.BOTTOM_RIGHT);

        RenderSystem.enableBlend();

        // ===== 下排：纤细枯金灵力剑尺 + 轻盈数值 =====
        int barY = sh - MARGIN_Y - BAR_H - 2;
        String spiritText;
        int spiritTextRgb;
        if (overdrafted) {
            spiritText = String.format("透支 %.1fs", data.getOverdraftRemainingSeconds());
            spiritTextRgb = 0xFF6B58;
        } else if (data != null) {
            spiritText = String.valueOf(spirit);
            spiritTextRgb = spirit <= 0 ? 0xFF6B58 : 0xF4DF9E;
        } else {
            spiritText = "";
            spiritTextRgb = 0xF4DF9E;
        }

        int numW = spiritText.isEmpty() ? 0 : (tr.getWidth(spiritText) + 5);
        int barX = alignRight ? (sw - MARGIN_X - BAR_W) : (MARGIN_X + numW);
        int numX = alignRight ? (barX - numW) : MARGIN_X;

        boolean lowOrDanger = overdrafted || (data != null && (spirit <= 0 || spirit < maxSpirit * 0.18f));
        float pulse = lowOrDanger
                ? (0.72f + 0.28f * MathHelper.sin((player.age + tickCounter.getTickDelta(false)) * 0.35f))
                : 1.0f;
        drawTalismanSpiritRibbon(ctx, barX, barY, BAR_W, BAR_H, smoothedSpiritRatio, lowOrDanger, currentAlpha * pulse);

        if (!spiritText.isEmpty()) {
            ctx.drawText(tr, spiritText, numX, barY - 3,
                    ModUiTheme.rgbWithAlpha(spiritTextRgb, Math.round(235 * currentAlpha)), true);
        }

        // ===== 上排：古宣纸迷你道符牌 + 悬浮朱砂/青金微印 =====
        String castKey = ModKeybinds.getCastKeyLabel();
        String talismanLabel = buildTalismanLabel(player, castKey, flying, myriadActive, voidWalking, crimsonActive);
        int talismanY = barY - TALISMAN_H - 5;

        int talismanW = 0;
        int talismanX = alignRight ? (sw - MARGIN_X) : MARGIN_X;
        if (!talismanLabel.isEmpty()) {
            talismanW = tr.getWidth(talismanLabel) + 14;
            talismanX = alignRight ? (sw - MARGIN_X - talismanW) : MARGIN_X;
            boolean accentCinnabar = crimsonActive || (voidWalking && !VoidWalkClientState.canLocalExitHere());
            boolean accentSpirit = myriadActive || (voidWalking && VoidWalkClientState.canLocalExitHere()) || flying;
            drawMiniTalismanCard(ctx, tr, talismanX, talismanY, talismanW, TALISMAN_H,
                    talismanLabel, accentCinnabar, accentSpirit, currentAlpha);
        }

        // 收集激活状态微印（巡 / 五灵 / 血 / 共）
        List<SealInfo> seals = new ArrayList<>(4);
        if (patrolActive) {
            seals.add(new SealInfo("巡", 0x22687C));
        }
        if (elementActive) {
            Integer col = activeElement.getCategory().getColor().getColorValue();
            seals.add(new SealInfo(getElementGlyph(activeElement), col != null ? col : 0x3A8CA0));
        }
        if (crimsonActive) {
            seals.add(new SealInfo("血", 0xB82E22));
        }
        if (symbiosisActive) {
            seals.add(new SealInfo("共", 0x9C283C));
        }

        if (!seals.isEmpty()) {
            int sealSize = 12;
            int gap = 3;
            int cursorX = alignRight
                    ? (talismanW > 0 ? talismanX - gap - sealSize : sw - MARGIN_X - sealSize)
                    : (talismanW > 0 ? talismanX + talismanW + gap : MARGIN_X);
            int sealY = talismanY + 1;
            for (SealInfo s : seals) {
                drawFloatingTalismanSeal(ctx, tr, cursorX, sealY, sealSize, s.glyph(), s.inkRgb(), currentAlpha);
                cursorX += alignRight ? -(sealSize + gap) : (sealSize + gap);
            }
        }

        RenderSystem.disableBlend();
    }

    /**
     * 仿 R 键轮盘古宣纸道符牌：半透淡宣纸 + 枯金双轴细边 + 侧边一点朱砂封条 + 墨色字，零黑箱遮挡。
     */
    private static void drawMiniTalismanCard(
            DrawContext ctx, TextRenderer tr,
            int x, int y, int w, int h,
            String label, boolean accentCinnabar, boolean accentSpirit, float alpha
    ) {
        int paperBg = ModUiTheme.rgbWithAlpha(0xF5E8C4, Math.round(188 * alpha));
        int goldTrim = ModUiTheme.rgbWithAlpha(accentCinnabar ? 0xD44C38 : (accentSpirit ? 0xE6C468 : 0xCFA452),
                Math.round(225 * alpha));
        int sealStrip = ModUiTheme.rgbWithAlpha(accentCinnabar ? 0xC42E22 : 0xB83624, Math.round(230 * alpha));
        int inkText = ModUiTheme.rgbWithAlpha(accentCinnabar ? 0x7A1810 : 0x2B1906, Math.round(245 * alpha));

        // 极轻柔外晕（仿 3D 轮盘仙气光晕）
        int auraRgb = accentCinnabar ? 0xD84836 : (accentSpirit ? 0x76D4EC : 0xE8C87A);
        ctx.fill(x - 1, y - 1, x + w + 1, y + h + 1, ModUiTheme.rgbWithAlpha(auraRgb, Math.round(44 * alpha)));

        // 古宣纸主面
        ctx.fill(x, y, x + w, y + h, paperBg);

        // 上下枯金细玉轴边
        ctx.fill(x, y, x + w, y + 1, goldTrim);
        ctx.fill(x, y + h - 1, x + w, y + h, goldTrim);
        ctx.fill(x, y, x + 1, y + h, goldTrim);
        ctx.fill(x + w - 1, y, x + w, y + h, goldTrim);

        // 左侧竖向朱砂道封条
        ctx.fill(x + 2, y + 2, x + 4, y + h - 2, sealStrip);

        // 墨色文字
        ctx.drawText(tr, label, x + 8, y + 3, inkText, false);
    }

    /**
     * 纤细枯金丝灵力剑尺：无黑底框，仅柔淡底轨 + 灵青/朱砂剑气内芯 + 枯金双端金芒。
     */
    private static void drawTalismanSpiritRibbon(
            DrawContext ctx, int x, int y, int w, int h,
            float ratio, boolean danger, float alpha
    ) {
        float clamped = MathHelper.clamp(ratio, 0.0f, 1.0f);
        int goldLine = ModUiTheme.rgbWithAlpha(danger ? 0xD8503C : 0xDCBA68, Math.round(195 * alpha));
        int track = ModUiTheme.rgbWithAlpha(0x1E1810, Math.round(88 * alpha));
        int core = ModUiTheme.rgbWithAlpha(danger ? 0xD63E2E : 0x4ED0E8, Math.round(230 * alpha));
        int gleam = ModUiTheme.rgbWithAlpha(danger ? 0xFF9C84 : 0xE8FAFF, Math.round(210 * alpha));

        // 淡透底轨与上下极细金丝
        ctx.fill(x, y, x + w, y + h, track);
        ctx.fill(x, y - 1, x + w, y, ModUiTheme.rgbWithAlpha(0xE8C87A, Math.round(110 * alpha)));
        ctx.fill(x, y + h, x + w, y + h + 1, ModUiTheme.rgbWithAlpha(0xB89242, Math.round(95 * alpha)));

        // 灵气剑意内芯
        int fillW = Math.round(w * clamped);
        if (fillW > 0) {
            ctx.fill(x, y, x + fillW, y + h, core);
            ctx.fill(x, y, x + fillW, y + 1, gleam);
        }

        // 左右两端小金芒菱点
        ctx.fill(x - 2, y + 1, x, y + 2, goldLine);
        ctx.fill(x + w, y + 1, x + w + 2, y + 2, goldLine);
    }

    /**
     * 悬浮微缩古印（淡宣纸底 + 细色框 + 单字篆意）。
     */
    private static void drawFloatingTalismanSeal(
            DrawContext ctx, TextRenderer tr,
            int x, int y, int size, String glyph, int inkRgb, float alpha
    ) {
        int paper = ModUiTheme.rgbWithAlpha(0xF4E6BE, Math.round(182 * alpha));
        int border = ModUiTheme.rgbWithAlpha(inkRgb, Math.round(225 * alpha));
        int text = ModUiTheme.rgbWithAlpha(inkRgb, Math.round(245 * alpha));

        ctx.fill(x, y, x + size, y + size, border);
        ctx.fill(x + 1, y + 1, x + size - 1, y + size - 1, paper);
        int tw = tr.getWidth(glyph);
        ctx.drawText(tr, glyph, x + (size - tw) / 2 + 1, y + 2, text, false);
    }

    private static String buildTalismanLabel(PlayerEntity player, String castKey,
                                             boolean flying, boolean myriadActive, boolean voidWalking, boolean crimsonActive) {
        if (voidWalking) {
            return VoidWalkClientState.canLocalExitHere()
                    ? "[" + castKey + "] 斩出虚空"
                    : "虚空 · 寻空处";
        }
        if (myriadActive) {
            return switch (MyriadSwordsClientState.getLocalMode()) {
                case SyncMyriadSwordsPayload.MODE_ARRAY -> "万剑阵 · [" + castKey + "] 起剑";
                case SyncMyriadSwordsPayload.MODE_SWARM -> "飞剑群 · [" + castKey + "] 锁/巨剑";
                case SyncMyriadSwordsPayload.MODE_GIANT_SWORD -> "法相巨剑 · [" + castKey + "] 散剑";
                case SyncMyriadSwordsPayload.MODE_ORBIT -> "环身护主 · [" + castKey + "] 起剑";
                default -> "万剑归宗";
            };
        }
        if (crimsonActive) {
            return "[" + castKey + "] 血海归元";
        }
        String artId = AbilityWheelHandler.getSelectedCombatArt(player);
        if (artId != null && !artId.isEmpty()) {
            SwordArt art = SwordArt.byId(artId);
            if (art != null) {
                return "[" + castKey + "] " + art.getDisplayName();
            }
        }
        if (flying) {
            return "御剑凌空";
        }
        return "";
    }

    private static boolean isHoldingOwnedAwakenedSword(PlayerEntity player) {
        SwordNurtureData main = player.getMainHandStack().get(ModComponents.SWORD_DATA);
        if (main != null && main.isAwakened() && main.isOwnedBy(player)) {
            return true;
        }
        SwordNurtureData off = player.getOffHandStack().get(ModComponents.SWORD_DATA);
        return off != null && off.isAwakened() && off.isOwnedBy(player);
    }

    private static SwordArt getActiveElement(PlayerEntity player, SwordNurtureData primaryData) {
        if (MyriadSwordsClientState.isLocalActive() && MyriadSwordsClientState.isLocalHostedElementActive()) {
            return SwordArt.byId(MyriadSwordsClientState.getLocalHostedElementId());
        }
        if (primaryData != null && primaryData.elementActive()) {
            return SwordArt.getSwordElement(primaryData);
        }
        SwordNurtureData elemData = AbilityWheelHandler.findActiveOrBestElementSwordData(player);
        if (elemData != null && elemData.elementActive()) {
            return SwordArt.getSwordElement(elemData);
        }
        return null;
    }

    private static String getElementGlyph(SwordArt art) {
        if (art == SwordArt.ELEMENT_METAL) return "金";
        if (art == SwordArt.ELEMENT_WOOD) return "木";
        if (art == SwordArt.ELEMENT_WATER) return "水";
        if (art == SwordArt.ELEMENT_FIRE) return "火";
        if (art == SwordArt.ELEMENT_EARTH) return "土";
        return "灵";
    }

    private record SealInfo(String glyph, int inkRgb) {}
}

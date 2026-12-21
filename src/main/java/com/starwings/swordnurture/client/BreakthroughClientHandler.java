package com.starwings.swordnurture.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.starwings.swordnurture.block.BreakthroughPaperLayout;
import com.starwings.swordnurture.block.SwordAltarBlock;
import com.starwings.swordnurture.block.SwordSteleBlock;
import com.starwings.swordnurture.block.entity.SwordAltarBlockEntity;
import com.starwings.swordnurture.block.entity.SwordSteleBlockEntity;
import com.starwings.swordnurture.client.ui.ModUiTheme;
import com.starwings.swordnurture.component.SwordArt;
import com.starwings.swordnurture.network.SelectBreakthroughArtPayload;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

/**
 * 破境 / 悟剑碑浮空金纸准星瞄准与右键直选，配套准星下方熟宣古纸浮卡（替代原单行 ActionBar 刷屏）。
 */
public class BreakthroughClientHandler {
    private static final Set<BlockPos> ACTIVE_ALTARS = new HashSet<>();
    private static BlockPos hoveredAltarPos = null;
    private static int hoveredPaperIndex = -1;
    private static SwordArt hoveredArt = null;
    private static float cardAlpha = 0.0f;

    public static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(BreakthroughClientHandler::onClientTick);
        HudRenderCallback.EVENT.register(BreakthroughClientHandler::onHudRender);
    }

    public static void trackAltar(BlockPos pos) {
        ACTIVE_ALTARS.add(pos.toImmutable());
    }

    public static boolean isHovered(BlockPos pos, int index) {
        return hoveredPaperIndex == index && pos.equals(hoveredAltarPos);
    }

    public static boolean trySelectHoveredPaper(MinecraftClient client) {
        if (hoveredAltarPos == null || hoveredPaperIndex < 0 || client.player == null) {
            return false;
        }
        ClientPlayNetworking.send(new SelectBreakthroughArtPayload(hoveredAltarPos, hoveredPaperIndex));
        client.player.swingHand(Hand.MAIN_HAND);
        hoveredAltarPos = null;
        hoveredPaperIndex = -1;
        hoveredArt = null;
        return true;
    }

    private static void onClientTick(MinecraftClient client) {
        if (client.world == null || client.player == null) {
            ACTIVE_ALTARS.clear();
            hoveredAltarPos = null;
            hoveredPaperIndex = -1;
            hoveredArt = null;
            return;
        }

        Vec3d eyePos = client.player.getEyePos();
        Vec3d lookVec = client.player.getRotationVec(1.0f);
        float time = client.world.getTime();

        BlockPos bestAltar = null;
        int bestIdx = -1;
        double bestDistToRay = Double.MAX_VALUE;
        SwordArt bestArt = null;

        Iterator<BlockPos> it = ACTIVE_ALTARS.iterator();
        while (it.hasNext()) {
            BlockPos pos = it.next();
            BlockEntity be = client.world.getBlockEntity(pos);
            boolean isAltar = be instanceof SwordAltarBlockEntity altar && altar.hasPendingBreakthrough();
            boolean isStele = be instanceof SwordSteleBlockEntity stele && stele.hasPendingInsight();
            if (!isAltar && !isStele) {
                it.remove();
                continue;
            }
            if (eyePos.squaredDistanceTo(pos.toCenterPos()) > 49.0) {
                continue;
            }

            BlockState state = be.getCachedState();
            Direction facing;
            List<String> pending;
            if (isAltar) {
                SwordAltarBlockEntity altar = (SwordAltarBlockEntity) be;
                facing = state.contains(SwordAltarBlock.FACING) ? state.get(SwordAltarBlock.FACING) : Direction.NORTH;
                pending = altar.getPendingArts();
            } else {
                SwordSteleBlockEntity stele = (SwordSteleBlockEntity) be;
                facing = state.contains(SwordSteleBlock.FACING) ? state.get(SwordSteleBlock.FACING) : Direction.NORTH;
                pending = stele.getPendingArts();
            }

            for (int i = 0; i < pending.size() && i < 3; i++) {
                Vec3d center = isAltar
                        ? BreakthroughPaperLayout.getPaperWorldCenter(pos, facing, i, time)
                        : BreakthroughPaperLayout.getStelePaperWorldCenter(pos, facing, i, time);
                Vec3d toCenter = center.subtract(eyePos);
                double t = toCenter.dotProduct(lookVec);
                if (t <= 0.0 || t > 5.5) continue;

                Vec3d closest = eyePos.add(lookVec.multiply(t));
                double dist = closest.distanceTo(center);
                if (dist <= 0.36 && dist < bestDistToRay) {
                    bestDistToRay = dist;
                    bestAltar = pos;
                    bestIdx = i;
                    bestArt = SwordArt.byId(pending.get(i));
                }
            }
        }

        hoveredAltarPos = bestAltar;
        hoveredPaperIndex = bestIdx;
        hoveredArt = bestArt;
    }

    private static void onHudRender(DrawContext ctx, RenderTickCounter tickCounter) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null || client.currentScreen != null || client.options.hudHidden) {
            cardAlpha = 0.0f;
            return;
        }
        float step = MathHelper.clamp(tickCounter.getLastFrameDuration() * 0.25f, 0.05f, 0.35f);
        if (hoveredArt != null) {
            cardAlpha = Math.min(1.0f, cardAlpha + step);
        } else {
            cardAlpha = Math.max(0.0f, cardAlpha - step * 1.4f);
        }
        if (cardAlpha <= 0.02f || hoveredArt == null) {
            return;
        }

        TextRenderer tr = client.textRenderer;
        int sw = ctx.getScaledWindowWidth();
        int sh = ctx.getScaledWindowHeight();

        int cardW = 186;
        int contentW = cardW - 22;
        List<OrderedText> descLines = tr.wrapLines(Text.literal(hoveredArt.getDescription()), contentW);
        int cardH = 34 + descLines.size() * 10;

        int x = (sw - cardW) / 2;
        int y = Math.min(sh - cardH - 42, sh / 2 + 18);

        Integer rarityRgbObj = hoveredArt.getRarity().getColor().getColorValue();
        int accentRgb = rarityRgbObj != null ? rarityRgbObj : 0xD4A84C;

        RenderSystem.enableBlend();

        // 与 R 键 3D 八卦道符盘 & 战斗 HUD 同源的通透古宣纸道符牌风格（无厚重实心黑框）
        int auraCol = ModUiTheme.rgbWithAlpha(accentRgb, Math.round(48 * cardAlpha));
        int paperBg = ModUiTheme.rgbWithAlpha(0xF5E8C4, Math.round(196 * cardAlpha));
        int goldTrim = ModUiTheme.rgbWithAlpha(0xCFA452, Math.round(228 * cardAlpha));
        int accentStrip = ModUiTheme.rgbWithAlpha(accentRgb, Math.round(235 * cardAlpha));
        int cinnabar = ModUiTheme.rgbWithAlpha(0xB83624, Math.round(235 * cardAlpha));
        int inkMain = ModUiTheme.rgbWithAlpha(0x2B1906, Math.round(248 * cardAlpha));
        int inkSub = ModUiTheme.rgbWithAlpha(0x4E3A22, Math.round(238 * cardAlpha));

        // 1. 轻柔外晕
        ctx.fill(x - 1, y - 1, x + cardW + 1, y + cardH + 1, auraCol);
        // 2. 半透明古宣纸主面
        ctx.fill(x, y, x + cardW, y + cardH, paperBg);
        // 3. 纤细枯金双轴四边框
        ctx.fill(x, y, x + cardW, y + 1, goldTrim);
        ctx.fill(x, y + cardH - 1, x + cardW, y + cardH, goldTrim);
        ctx.fill(x, y, x + 1, y + cardH, goldTrim);
        ctx.fill(x + cardW - 1, y, x + cardW, y + cardH, goldTrim);
        // 4. 左侧竖向品阶道封条 + 右侧极细金丝
        ctx.fill(x + 2, y + 2, x + 5, y + cardH - 2, accentStrip);
        ctx.fill(x + cardW - 3, y + 3, x + cardW - 2, y + cardH - 3, ModUiTheme.rgbWithAlpha(0xCFA452, Math.round(130 * cardAlpha)));

        // 标题行：[品阶] 神通名（左） · 流派（右）
        String title = "[" + hoveredArt.getRarity().getLabel() + "] " + hoveredArt.getDisplayName();
        String category = hoveredArt.getCategory().getDisplayName();
        ctx.drawText(tr, title, x + 10, y + 6, inkMain, false);
        int cw = tr.getWidth(category);
        ctx.drawText(tr, category, x + cardW - 8 - cw, y + 6, inkSub, false);

        // 细金分隔丝线
        ctx.fill(x + 9, y + 17, x + cardW - 8, y + 18, ModUiTheme.rgbWithAlpha(0xB89242, Math.round(140 * cardAlpha)));

        // 自动换行描述
        int ly = y + 21;
        for (OrderedText line : descLines) {
            ctx.drawText(tr, line, x + 10, ly, inkSub, false);
            ly += 10;
        }

        // 底部朱砂落款
        String actionHint = "· 右键铭刻 ·";
        int ahw = tr.getWidth(actionHint);
        ctx.drawText(tr, actionHint, x + (cardW - ahw) / 2, y + cardH - 11, cinnabar, false);
        RenderSystem.disableBlend();
    }
}

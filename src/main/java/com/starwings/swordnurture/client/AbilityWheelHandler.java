package com.starwings.swordnurture.client;

import com.starwings.swordnurture.client.ui.ModKeybinds;
import com.starwings.swordnurture.component.SwordArt;
import com.starwings.swordnurture.component.SwordNurtureData;
import com.starwings.swordnurture.entity.AutoAttackSwordEntity;
import com.starwings.swordnurture.entity.SwordMountEntity;
import com.starwings.swordnurture.network.MyriadSwordsActionPayload;
import com.starwings.swordnurture.network.SyncMyriadSwordsPayload;
import com.starwings.swordnurture.network.UseWheelAbilityPayload;
import com.starwings.swordnurture.registry.ModComponents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.MathHelper;

import java.util.ArrayList;
import java.util.List;

/**
 * 唯一动态 3D 悬浮神通轮盘（默认 {@code R} 键，实时跟随改键）：
 * <ul>
 *     <li>仅动态展示当前本命剑「已领悟」的主动神通，彻底消除未解锁灰格冗余；</li>
 *     <li>直放/开关类神通（御剑、剑巡、五灵、裂穹、万剑、共生、云剑）：划选松手立刻施放/切换；</li>
 *     <li>战技类神通（瞬身斩、斩破虚空、插剑成阵、剑舞流云、血海修罗）：划选松手仅切换为当前战技，再按战技键施放；</li>
 *     <li>万剑归宗运转期间：自动切为「万剑指令 + 御剑/五灵」专属盘。</li>
 * </ul>
 */
public class AbilityWheelHandler {
    private static final int MAX_LIGHT = XianxiaWheel3DRenderer.MAX_LIGHT;
    private static final float BAGUA_OUTER_R = XianxiaWheel3DRenderer.BAGUA_OUTER_R;
    private static final float TALISMAN_R = XianxiaWheel3DRenderer.TALISMAN_R;

    private static final String MYRIAD_CLOSE_ID = "myriad_close";
    private static final String MYRIAD_ORBIT_ID = "myriad_orbit";
    private static final String MYRIAD_TARGET_MODE_ID = "myriad_target_mode";
    private static final String MYRIAD_RETURN_ARRAY_ID = "myriad_return_array";

    private static final List<WheelEntry> DIRECT_CATALOG = List.of(
            new WheelEntry(SwordArt.SWORD_FLIGHT.getId(), SwordArt.SWORD_FLIGHT.getDisplayName(), EntryKind.DIRECT),
            new WheelEntry(SwordArt.SWORD_PATROL.getId(), SwordArt.SWORD_PATROL.getDisplayName(), EntryKind.DIRECT),
            new WheelEntry("element_mode", "五灵附刃", EntryKind.DIRECT),
            new WheelEntry(SwordArt.SKY_CLEAVE.getId(), SwordArt.SKY_CLEAVE.getDisplayName(), EntryKind.DIRECT),
            new WheelEntry(SwordArt.MYRIAD_SWORDS.getId(), SwordArt.MYRIAD_SWORDS.getDisplayName(), EntryKind.DIRECT),
            new WheelEntry(SwordArt.SYMBIOSIS.getId(), SwordArt.SYMBIOSIS.getDisplayName(), EntryKind.DIRECT),
            new WheelEntry(SwordArt.CLOUD_TILT_SWORD.getId(), SwordArt.CLOUD_TILT_SWORD.getDisplayName(), EntryKind.DIRECT)
    );

    private static final List<WheelEntry> COMBAT_CATALOG = List.of(
            new WheelEntry(SwordArt.FLASH_SLASH.getId(), SwordArt.FLASH_SLASH.getDisplayName(), EntryKind.COMBAT_SELECT),
            new WheelEntry(SwordArt.VOID_SLASH.getId(), SwordArt.VOID_SLASH.getDisplayName(), EntryKind.COMBAT_SELECT),
            new WheelEntry(SwordArt.SWORD_SANCTUARY.getId(), SwordArt.SWORD_SANCTUARY.getDisplayName(), EntryKind.COMBAT_SELECT),
            new WheelEntry(SwordArt.CLOUD_DANCE.getId(), SwordArt.CLOUD_DANCE.getDisplayName(), EntryKind.COMBAT_SELECT),
            new WheelEntry(SwordArt.CRIMSON_TEMPEST.getId(), SwordArt.CRIMSON_TEMPEST.getDisplayName(), EntryKind.COMBAT_SELECT)
    );

    private static final List<WheelEntry> MYRIAD_ENTRIES = List.of(
            new WheelEntry(MYRIAD_CLOSE_ID, "关闭万剑", EntryKind.MYRIAD_CMD),
            new WheelEntry(MYRIAD_ORBIT_ID, "环身护主", EntryKind.MYRIAD_CMD),
            new WheelEntry(MYRIAD_TARGET_MODE_ID, "剑意择敌", EntryKind.MYRIAD_CMD),
            new WheelEntry(MYRIAD_RETURN_ARRAY_ID, "回归剑阵", EntryKind.MYRIAD_CMD)
    );

    private static boolean wheelOpen = false;
    private static List<WheelEntry> activeEntries = List.of();
    private static String selectedCombatArt = SwordArt.FLASH_SLASH.getId();

    private static float openProgress = 0.0f;
    private static float outerRingAngle = 0.0f;
    private static float elapsedTime = 0.0f;
    private static double cursorX = 0.0;
    private static double cursorY = 0.0;
    private static int hoveredIndex = -1;
    private static int triggerCooldownTicks = 0;

    // 服务端同步的「剑巡」开关状态
    private static boolean patrolEnabled = false;

    public static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(AbilityWheelHandler::onClientTick);
        WorldRenderEvents.LAST.register(AbilityWheelHandler::onWorldRenderLast);
    }

    public static boolean isWheelOpen() {
        return wheelOpen;
    }

    public static boolean isPatrolEnabled() {
        return patrolEnabled;
    }

    public static void setPatrolEnabled(boolean enabled) {
        patrolEnabled = enabled;
    }

    /**
     * 获取当前绑定到战技键（默认 C）的战技 ID；若当前未持有对应剑，自动回落至已领悟的首个战技，无则返回空串。
     */
    public static String getSelectedCombatArt(PlayerEntity player) {
        if (player == null) {
            return selectedCombatArt;
        }
        if (selectedCombatArt != null && !selectedCombatArt.isEmpty()
                && !findClientSwordForArt(player, selectedCombatArt).isEmpty()) {
            return selectedCombatArt;
        }
        for (WheelEntry entry : COMBAT_CATALOG) {
            if (!findClientSwordForArt(player, entry.id()).isEmpty()) {
                selectedCombatArt = entry.id();
                return selectedCombatArt;
            }
        }
        return "";
    }

    public static void onMouseDelta(double deltaX, double deltaY) {
        if (!wheelOpen || activeEntries.isEmpty()) {
            return;
        }
        MinecraftClient client = MinecraftClient.getInstance();
        double scale = 0.45;
        if (client.getWindow() != null && client.getWindow().getWidth() > 0) {
            scale = 0.65 * client.getWindow().getScaledWidth() / (double) client.getWindow().getWidth();
        }
        cursorX += deltaX * scale;
        cursorY += deltaY * scale;

        double dist = Math.hypot(cursorX, cursorY);
        if (dist > XianxiaWheel3DRenderer.CURSOR_MAX_RADIUS) {
            double clampFactor = XianxiaWheel3DRenderer.CURSOR_MAX_RADIUS / dist;
            cursorX *= clampFactor;
            cursorY *= clampFactor;
        }
        hoveredIndex = XianxiaWheel3DRenderer.computeHoveredSector(cursorX, cursorY, activeEntries.size());
    }

    private static List<WheelEntry> buildDynamicEntries(PlayerEntity player) {
        if (player == null) {
            return List.of();
        }
        List<WheelEntry> list = new ArrayList<>();
        if (MyriadSwordsClientState.isLocalActive()) {
            list.addAll(MYRIAD_ENTRIES);
            if (isDirectUnlocked(player, SwordArt.SWORD_FLIGHT.getId())) {
                list.add(DIRECT_CATALOG.get(0));
            }
            if (isDirectUnlocked(player, "element_mode")) {
                list.add(DIRECT_CATALOG.get(2));
            }
            return list;
        }

        for (WheelEntry entry : DIRECT_CATALOG) {
            if (isDirectUnlocked(player, entry.id())) {
                list.add(entry);
            }
        }
        for (WheelEntry entry : COMBAT_CATALOG) {
            if (!findClientSwordForArt(player, entry.id()).isEmpty()) {
                list.add(entry);
            }
        }
        return list;
    }

    private static void onClientTick(MinecraftClient client) {
        if (triggerCooldownTicks > 0) {
            triggerCooldownTicks--;
        }
        if (ModKeybinds.abilityWheelKey == null) {
            return;
        }
        while (ModKeybinds.abilityWheelKey.wasPressed()) {
            // 仅使用持续按压态
        }

        boolean canInteract = client.player != null
                && client.world != null
                && client.currentScreen == null;
        boolean keyHeld = canInteract && ModKeybinds.abilityWheelKey.isPressed();

        if (keyHeld && !wheelOpen) {
            activeEntries = buildDynamicEntries(client.player);
            openWheel();
        } else if (keyHeld && wheelOpen) {
            activeEntries = buildDynamicEntries(client.player);
            if (hoveredIndex >= activeEntries.size()) {
                hoveredIndex = -1;
            }
        } else if (!keyHeld && wheelOpen) {
            if (canInteract && triggerCooldownTicks <= 0 && hoveredIndex >= 0 && hoveredIndex < activeEntries.size()) {
                executeEntry(client, activeEntries.get(hoveredIndex));
                triggerCooldownTicks = 5;
            }
            closeWheel();
        } else if (!canInteract && wheelOpen) {
            closeWheel();
        }
    }

    private static void executeEntry(MinecraftClient client, WheelEntry entry) {
        if (client.player == null) {
            return;
        }
        switch (entry.kind()) {
            case DIRECT -> ClientPlayNetworking.send(new UseWheelAbilityPayload(entry.id()));
            case COMBAT_SELECT -> {
                selectedCombatArt = entry.id();
                client.player.playSound(SoundEvents.UI_BUTTON_CLICK.value(), 0.45f, 1.35f);
            }
            case MYRIAD_CMD -> {
                int action = switch (entry.id()) {
                    case MYRIAD_CLOSE_ID -> MyriadSwordsActionPayload.ACTION_CLOSE;
                    case MYRIAD_ORBIT_ID -> MyriadSwordsActionPayload.ACTION_TOGGLE_ORBIT;
                    case MYRIAD_TARGET_MODE_ID -> MyriadSwordsActionPayload.ACTION_TOGGLE_HOSTILE_ONLY;
                    case MYRIAD_RETURN_ARRAY_ID -> MyriadSwordsActionPayload.ACTION_RETURN_ARRAY;
                    default -> -1;
                };
                if (action >= 0) {
                    ClientPlayNetworking.send(new MyriadSwordsActionPayload(action, 0.0f, 0.0f));
                }
            }
        }
    }

    private static void openWheel() {
        wheelOpen = true;
        cursorX = 0.0;
        cursorY = 0.0;
        hoveredIndex = -1;
    }

    private static void closeWheel() {
        wheelOpen = false;
        hoveredIndex = -1;
    }

    private static void onWorldRenderLast(WorldRenderContext context) {
        float frameTicks = context.tickCounter().getLastFrameDuration();
        float deltaSec = MathHelper.clamp(frameTicks * 0.05f, 0.0f, 0.1f);

        if (wheelOpen) {
            openProgress = Math.min(1.0f, openProgress + deltaSec * 8.5f);
        } else {
            openProgress = Math.max(0.0f, openProgress - deltaSec * 10.5f);
        }
        if (openProgress <= 0.01f) {
            return;
        }

        MinecraftClient client = MinecraftClient.getInstance();
        MatrixStack matrices = context.matrixStack();
        VertexConsumerProvider consumers = context.consumers();
        if (client.player == null || client.world == null || client.currentScreen != null
                || matrices == null || consumers == null) {
            return;
        }

        elapsedTime += deltaSec;
        outerRingAngle += deltaSec * 0.45f;

        float ease = 1.0f - (float) Math.pow(1.0f - openProgress, 3);
        float scale = 0.65f + 0.35f * ease;

        XianxiaWheel3DRenderer.pushRightFrontTransform(matrices, context.camera(), elapsedTime, scale);

        VertexConsumer solidVc = consumers.getBuffer(RenderLayer.getText(XianxiaWheel3DRenderer.WHITE_TEX));
        MatrixStack.Entry entry = matrices.peek();

        XianxiaWheel3DRenderer.renderBaguaRings(entry, solidVc, outerRingAngle, ease);
        if (!activeEntries.isEmpty()) {
            renderAbilityTalismanBodies(matrices, solidVc, client.player, ease);
        }
        XianxiaWheel3DRenderer.renderCenterSealAndPointer(
                entry, solidVc, activeEntries.size(), hoveredIndex, wheelOpen, cursorX, cursorY, ease
        );

        VertexConsumer auraVc = consumers.getBuffer(RenderLayer.getEntityTranslucent(XianxiaWheel3DRenderer.WHITE_TEX, false));
        XianxiaWheel3DRenderer.renderBaguaAura(matrices.peek(), auraVc, ease);
        if (!activeEntries.isEmpty()) {
            renderAbilityTalismanAuras(matrices, auraVc, ease);
        }

        render3DCalligraphyLabels(matrices, consumers, client, ease);

        matrices.pop();

        if (consumers instanceof VertexConsumerProvider.Immediate immediate) {
            immediate.draw();
        }
    }

    private static float getTalismanRadius(int count) {
        if (count >= 8) return 0.252f;
        if (count >= 7) return 0.242f;
        if (count >= 6) return 0.232f;
        return TALISMAN_R;
    }

    private static float getCardHalfW(int count) {
        if (count >= 8) return 0.068f;
        if (count >= 7) return 0.075f;
        if (count >= 6) return 0.082f;
        return 0.088f;
    }

    private static float getCardHalfH(int count) {
        if (count >= 8) return 0.038f;
        if (count >= 7) return 0.041f;
        if (count >= 6) return 0.044f;
        return 0.052f;
    }

    private static void renderAbilityTalismanAuras(MatrixStack matrices, VertexConsumer vc, float alphaScale) {
        int count = activeEntries.size();
        float sectorSpan = MathHelper.TAU / count;
        float firstCenter = MathHelper.HALF_PI;
        float talismanR = getTalismanRadius(count);
        float halfW = getCardHalfW(count);
        float halfH = getCardHalfH(count);

        for (int i = 0; i < count; i++) {
            boolean hovered = (i == hoveredIndex);
            float centerAngle = firstCenter - i * sectorSpan;
            float aStart = centerAngle - sectorSpan * 0.5f + 0.05f;
            float aEnd = centerAngle + sectorSpan * 0.5f - 0.05f;
            XianxiaWheel3DRenderer.renderTalismanSectorAura(
                    matrices, vc, centerAngle, aStart, aEnd,
                    talismanR, halfW, halfH, true, hovered, alphaScale
            );
        }
    }

    private static void renderAbilityTalismanBodies(MatrixStack matrices, VertexConsumer vc, PlayerEntity player, float alphaScale) {
        int count = activeEntries.size();
        float sectorSpan = MathHelper.TAU / count;
        float firstCenter = MathHelper.HALF_PI;
        float talismanR = getTalismanRadius(count);
        float halfW = getCardHalfW(count);
        float halfH = getCardHalfH(count);

        for (int i = 0; i < count; i++) {
            WheelEntry entry = activeEntries.get(i);
            boolean hovered = (i == hoveredIndex);
            float centerAngle = firstCenter - i * sectorSpan;
            float aStart = centerAngle - sectorSpan * 0.5f + 0.05f;
            float aEnd = centerAngle + sectorSpan * 0.5f - 0.05f;
            boolean activeNow = isEntryHighlighted(player, entry);
            XianxiaWheel3DRenderer.renderTalismanCardBody(
                    matrices, vc, centerAngle, aStart, aEnd,
                    talismanR, halfW, halfH, true, hovered, activeNow, alphaScale
            );
        }
    }

    private static void render3DCalligraphyLabels(
            MatrixStack matrices,
            VertexConsumerProvider consumers,
            MinecraftClient client,
            float alphaScale
    ) {
        if (alphaScale < 0.25f) {
            return;
        }
        TextRenderer textRenderer = client.textRenderer;
        int count = activeEntries.size();
        int alphaBits = MathHelper.clamp((int) (alphaScale * 255.0f), 20, 255) << 24;

        if (count > 0) {
            float sectorSpan = MathHelper.TAU / count;
            float firstCenter = MathHelper.HALF_PI;
            float talismanR = getTalismanRadius(count);
            float baseTextScale = count >= 8 ? 0.0033f : (count >= 7 ? 0.0037f : (count >= 6 ? 0.0040f : 0.0046f));

            for (int i = 0; i < count; i++) {
                WheelEntry entry = activeEntries.get(i);
                boolean hovered = (i == hoveredIndex);

                float centerAngle = firstCenter - i * sectorSpan;
                float lx = MathHelper.cos(centerAngle) * talismanR;
                float ly = MathHelper.sin(centerAngle) * talismanR;
                float lz = (hovered ? 0.022f : 0.006f) + 0.008f;
                float cardScale = hovered ? 1.13f : 1.0f;

                matrices.push();
                matrices.translate(lx, ly, lz);
                matrices.scale(cardScale * baseTextScale, -cardScale * baseTextScale, cardScale * baseTextScale);

                int titleColor = alphaBits | (hovered ? 0x7A1C10 : 0x2B1906);
                String title = getEntryDisplayTitle(client.player, entry);
                textRenderer.draw(title, -textRenderer.getWidth(title) * 0.5f, -9.0f, titleColor, false,
                        matrices.peek().getPositionMatrix(), consumers, TextRenderer.TextLayerType.NORMAL, 0, MAX_LIGHT);

                String status = getEntryStatusText(client.player, entry);
                int statusColor = alphaBits | (hovered ? 0x9C2B1A : (entry.kind() == EntryKind.COMBAT_SELECT ? 0x1F5D70 : 0x6A4816));
                textRenderer.draw(status, -textRenderer.getWidth(status) * 0.5f, 3.0f, statusColor, false,
                        matrices.peek().getPositionMatrix(), consumers, TextRenderer.TextLayerType.NORMAL, 0, MAX_LIGHT);

                matrices.pop();
            }
        }

        // 中心朱砂阵眼文字
        String centerLabel;
        if (count == 0) {
            centerLabel = "暂无神通";
        } else if (hoveredIndex >= 0 && hoveredIndex < count) {
            centerLabel = getEntryDisplayTitle(client.player, activeEntries.get(hoveredIndex));
        } else {
            centerLabel = MyriadSwordsClientState.isLocalActive() ? "万剑" : "剑诀";
        }
        matrices.push();
        matrices.translate(0.0f, 0.0f, 0.010f);
        matrices.scale(0.0046f, -0.0046f, 0.0046f);
        textRenderer.draw(centerLabel, -textRenderer.getWidth(centerLabel) * 0.5f, -4.0f,
                alphaBits | 0x7C1E12, false,
                matrices.peek().getPositionMatrix(), consumers, TextRenderer.TextLayerType.NORMAL, 0, MAX_LIGHT);
        matrices.pop();

        // 底部动态按键提示
        String wheelKey = ModKeybinds.getWheelKeyLabel();
        String castKey = ModKeybinds.getCastKeyLabel();
        String hint;
        if (count == 0) {
            hint = "当前佩剑尚未领悟主动神通";
        } else if (MyriadSwordsClientState.isLocalActive()) {
            hint = "松开 [" + wheelKey + "] 执行指令 · [" + castKey + "] 控剑";
        } else if (hoveredIndex >= 0 && hoveredIndex < count
                && activeEntries.get(hoveredIndex).kind() == EntryKind.COMBAT_SELECT) {
            hint = "松开 [" + wheelKey + "] 切换战技 · [" + castKey + "] 施放";
        } else {
            hint = "松开 [" + wheelKey + "] 催动神通 · 战技切至 [" + castKey + "]";
        }
        matrices.push();
        matrices.translate(0.0f, -(BAGUA_OUTER_R + 0.075f), 0.008f);
        matrices.scale(0.0041f, -0.0041f, 0.0041f);
        textRenderer.draw(hint, -textRenderer.getWidth(hint) * 0.5f, -4.0f,
                alphaBits | 0xF7DF9A, true,
                matrices.peek().getPositionMatrix(), consumers, TextRenderer.TextLayerType.NORMAL, 0, MAX_LIGHT);
        matrices.pop();
    }

    private static String getEntryDisplayTitle(PlayerEntity player, WheelEntry entry) {
        if ("element_mode".equals(entry.id())) {
            SwordNurtureData elemData = findActiveOrBestElementSwordData(player);
            SwordArt elem = SwordArt.getSwordElement(elemData);
            if (elem != null) {
                return elem.getDisplayName();
            }
            if (MyriadSwordsClientState.isLocalActive()) {
                SwordArt hostedElem = SwordArt.byId(MyriadSwordsClientState.getLocalHostedElementId());
                if (hostedElem != null) {
                    return hostedElem.getDisplayName();
                }
            }
        }
        return entry.title();
    }

    private static boolean isEntryHighlighted(PlayerEntity player, WheelEntry entry) {
        if (entry.kind() == EntryKind.COMBAT_SELECT) {
            return entry.id().equals(getSelectedCombatArt(player));
        }
        if (entry.kind() == EntryKind.MYRIAD_CMD) {
            if (MYRIAD_ORBIT_ID.equals(entry.id())) {
                return MyriadSwordsClientState.getLocalMode() == SyncMyriadSwordsPayload.MODE_ORBIT;
            }
            if (MYRIAD_RETURN_ARRAY_ID.equals(entry.id())) {
                return MyriadSwordsClientState.getLocalMode() == SyncMyriadSwordsPayload.MODE_ARRAY;
            }
            return false;
        }
        String abilityId = entry.id();
        if (SwordArt.SWORD_FLIGHT.getId().equals(abilityId)) {
            return player.getVehicle() instanceof SwordMountEntity;
        }
        if (SwordArt.SWORD_PATROL.getId().equals(abilityId)) {
            return patrolEnabled;
        }
        if ("element_mode".equals(abilityId)) {
            SwordNurtureData data = findActiveOrBestElementSwordData(player);
            if (data != null && data.elementActive()) {
                return true;
            }
            return MyriadSwordsClientState.isLocalActive() && MyriadSwordsClientState.isLocalHostedElementActive();
        }
        if (SwordArt.SKY_CLEAVE.getId().equals(abilityId)) {
            return SkyCleaveClientState.isCharging(player.getId());
        }
        if (SwordArt.SYMBIOSIS.getId().equals(abilityId)) {
            return BloodArtsClientState.isLocalSymbiosisActive();
        }
        return false;
    }

    private static String getEntryStatusText(PlayerEntity player, WheelEntry entry) {
        String castKey = ModKeybinds.getCastKeyLabel();
        if (entry.kind() == EntryKind.COMBAT_SELECT) {
            boolean selected = entry.id().equals(getSelectedCombatArt(player));
            return selected ? "★ 当前 [" + castKey + "]" : "切至 [" + castKey + "]";
        }
        if (entry.kind() == EntryKind.MYRIAD_CMD) {
            return switch (entry.id()) {
                case MYRIAD_CLOSE_ID -> "收剑归鞘";
                case MYRIAD_ORBIT_ID -> MyriadSwordsClientState.getLocalMode() == SyncMyriadSwordsPayload.MODE_ORBIT
                        ? "★ 护主开启" : "开启护主";
                case MYRIAD_TARGET_MODE_ID -> MyriadSwordsClientState.isLocalHostileOnly()
                        ? "唯斩敌怪" : "敌我皆斩";
                case MYRIAD_RETURN_ARRAY_ID -> MyriadSwordsClientState.getLocalMode() == SyncMyriadSwordsPayload.MODE_ARRAY
                        ? "★ 已结剑阵" : "重归大地";
                default -> "";
            };
        }
        String abilityId = entry.id();
        if (SwordArt.SWORD_FLIGHT.getId().equals(abilityId)) {
            return (player.getVehicle() instanceof SwordMountEntity) ? "收剑降落" : "凌空御剑";
        }
        if (SwordArt.SWORD_PATROL.getId().equals(abilityId)) {
            return patrolEnabled ? "巡护中" : "剑出巡护";
        }
        if ("element_mode".equals(abilityId)) {
            SwordNurtureData data = findActiveOrBestElementSwordData(player);
            boolean active = (data != null && data.elementActive())
                    || (MyriadSwordsClientState.isLocalActive() && MyriadSwordsClientState.isLocalHostedElementActive());
            return active ? "解放中" : "拂刃开启";
        }
        if (SwordArt.SKY_CLEAVE.getId().equals(abilityId)) {
            return SkyCleaveClientState.isCharging(player.getId()) ? "蓄势中" : "凌空蓄势";
        }
        if (SwordArt.SYMBIOSIS.getId().equals(abilityId)) {
            return BloodArtsClientState.isLocalSymbiosisActive() ? "共生中" : "结血共生";
        }
        if (SwordArt.CLOUD_TILT_SWORD.getId().equals(abilityId)) {
            return "引云天倾";
        }
        return "可催动";
    }

    private static boolean isDirectUnlocked(PlayerEntity player, String abilityId) {
        if (player == null) {
            return false;
        }
        if (MyriadSwordsClientState.isLocalActive()) {
            if (SwordArt.SWORD_FLIGHT.getId().equals(abilityId)) {
                return (player.getVehicle() instanceof SwordMountEntity)
                        || MyriadSwordsClientState.localHostedHasFlight()
                        || !findClientSwordForArt(player, abilityId).isEmpty();
            }
            if ("element_mode".equals(abilityId)) {
                return !MyriadSwordsClientState.getLocalHostedElementId().isEmpty()
                        || findActiveOrBestElementSwordData(player) != null;
            }
            return false;
        }
        if ("element_mode".equals(abilityId)) {
            return findActiveOrBestElementSwordData(player) != null;
        }
        if (SwordArt.SWORD_PATROL.getId().equals(abilityId) && patrolEnabled) {
            return true;
        }
        return !findClientSwordForArt(player, abilityId).isEmpty();
    }

    public static ItemStack findClientSwordForArt(PlayerEntity player, String abilityId) {
        if (player == null) {
            return ItemStack.EMPTY;
        }
        if (swordHasArt(player, player.getMainHandStack(), abilityId)) {
            return player.getMainHandStack();
        }
        if (patrolEnabled && player.getWorld() != null) {
            List<AutoAttackSwordEntity> patrols = player.getWorld().getEntitiesByClass(
                    AutoAttackSwordEntity.class,
                    player.getBoundingBox().expand(24.0),
                    e -> e.getOwnerEntityId() == player.getId()
            );
            for (AutoAttackSwordEntity patrol : patrols) {
                if (swordHasArt(player, patrol.getSwordStack(), abilityId)) {
                    return patrol.getSwordStack();
                }
            }
        }
        if (player.getVehicle() instanceof SwordMountEntity mount && swordHasArt(player, mount.getSwordStack(), abilityId)) {
            return mount.getSwordStack();
        }
        PlayerInventory inv = player.getInventory();
        ItemStack bestStack = ItemStack.EMPTY;
        int bestRealm = -1;
        for (int i = 0; i < inv.size(); i++) {
            if (i == inv.selectedSlot) {
                continue;
            }
            ItemStack s = inv.getStack(i);
            if (swordHasArt(player, s, abilityId)) {
                SwordNurtureData d = s.get(ModComponents.SWORD_DATA);
                if (d != null && d.realm() > bestRealm) {
                    bestRealm = d.realm();
                    bestStack = s;
                }
            }
        }
        return bestStack;
    }

    public static SwordNurtureData findActiveOrBestElementSwordData(PlayerEntity player) {
        if (player == null) {
            return null;
        }
        SwordNurtureData main = extractElementData(player, player.getMainHandStack());
        if (main != null) {
            return main;
        }
        if (patrolEnabled && player.getWorld() != null) {
            List<AutoAttackSwordEntity> patrols = player.getWorld().getEntitiesByClass(
                    AutoAttackSwordEntity.class,
                    player.getBoundingBox().expand(24.0),
                    e -> e.getOwnerEntityId() == player.getId()
            );
            for (AutoAttackSwordEntity patrol : patrols) {
                SwordNurtureData d = extractElementData(player, patrol.getSwordStack());
                if (d != null) {
                    return d;
                }
            }
        }
        if (player.getVehicle() instanceof SwordMountEntity mount) {
            SwordNurtureData d = extractElementData(player, mount.getSwordStack());
            if (d != null) {
                return d;
            }
        }
        SwordNurtureData best = null;
        PlayerInventory inv = player.getInventory();
        for (int i = 0; i < inv.size(); i++) {
            if (i == inv.selectedSlot) {
                continue;
            }
            SwordNurtureData d = extractElementData(player, inv.getStack(i));
            if (d == null) {
                continue;
            }
            if (best == null || (d.elementActive() && !best.elementActive()) || d.realm() > best.realm()) {
                best = d;
            }
        }
        return best;
    }

    /**
     * 供战斗 HUD 读取玩家当前最相关的已觉醒本命剑数据（优先主手 → 御剑 → 剑巡 → 背包）。
     */
    public static SwordNurtureData findPrimaryBoundSwordData(PlayerEntity player) {
        if (player == null) {
            return null;
        }
        SwordNurtureData main = extractOwnedAwakenedData(player, player.getMainHandStack());
        if (main != null) {
            return main;
        }
        if (player.getVehicle() instanceof SwordMountEntity mount) {
            SwordNurtureData d = extractOwnedAwakenedData(player, mount.getSwordStack());
            if (d != null) {
                return d;
            }
        }
        if (patrolEnabled && player.getWorld() != null) {
            List<AutoAttackSwordEntity> patrols = player.getWorld().getEntitiesByClass(
                    AutoAttackSwordEntity.class,
                    player.getBoundingBox().expand(24.0),
                    e -> e.getOwnerEntityId() == player.getId()
            );
            for (AutoAttackSwordEntity patrol : patrols) {
                SwordNurtureData d = extractOwnedAwakenedData(player, patrol.getSwordStack());
                if (d != null) {
                    return d;
                }
            }
        }
        PlayerInventory inv = player.getInventory();
        for (int i = 0; i < inv.size(); i++) {
            if (i == inv.selectedSlot) {
                continue;
            }
            SwordNurtureData d = extractOwnedAwakenedData(player, inv.getStack(i));
            if (d != null) {
                return d;
            }
        }
        return null;
    }

    private static SwordNurtureData extractOwnedAwakenedData(PlayerEntity player, ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        SwordNurtureData data = stack.get(ModComponents.SWORD_DATA);
        return (data != null && data.isAwakened() && data.isOwnedBy(player)) ? data : null;
    }

    private static SwordNurtureData extractElementData(PlayerEntity player, ItemStack stack) {
        SwordNurtureData data = extractOwnedAwakenedData(player, stack);
        if (data == null) {
            return null;
        }
        return SwordArt.getSwordElement(data) != null ? data : null;
    }

    private static boolean swordHasArt(PlayerEntity player, ItemStack stack, String abilityId) {
        SwordNurtureData data = extractOwnedAwakenedData(player, stack);
        return data != null && data.arts().contains(abilityId);
    }

    private enum EntryKind {
        DIRECT,
        COMBAT_SELECT,
        MYRIAD_CMD
    }

    private record WheelEntry(String id, String title, EntryKind kind) {}
}

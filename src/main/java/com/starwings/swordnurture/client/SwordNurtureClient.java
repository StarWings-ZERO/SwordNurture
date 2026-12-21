package com.starwings.swordnurture.client;

import com.starwings.swordnurture.client.render.AutoAttackSwordEntityRenderer;
import com.starwings.swordnurture.client.render.DimensionalRiftEntityRenderer;
import com.starwings.swordnurture.client.render.EmissiveModelPlugin;
import com.starwings.swordnurture.client.render.FlyingSwordEntityRenderer;
import com.starwings.swordnurture.client.render.GuardSwordEntityRenderer;
import com.starwings.swordnurture.client.render.SwordAltarBlockEntityRenderer;
import com.starwings.swordnurture.client.render.SwordArrayEntityRenderer;
import com.starwings.swordnurture.client.render.SwordForgeBlockEntityRenderer;
import com.starwings.swordnurture.client.render.SwordMountEntityRenderer;
import com.starwings.swordnurture.client.render.SwordSteleBlockEntityRenderer;
import com.starwings.swordnurture.client.screen.SwordForgeScreen;
import com.starwings.swordnurture.client.screen.SwordManualScreen;
import com.starwings.swordnurture.client.ui.ClientUiConfig;
import com.starwings.swordnurture.client.ui.ModKeybinds;
import com.starwings.swordnurture.client.ui.SwordCombatHud;
import com.starwings.swordnurture.client.render.VoidRiftEntityRenderer;
import com.starwings.swordnurture.client.sound.SwordFlightSoundInstance;
import com.starwings.swordnurture.combat.SwordCombatHelper;
import com.starwings.swordnurture.component.SwordArt;
import com.starwings.swordnurture.component.SwordNurtureData;
import com.starwings.swordnurture.component.SwordRealm;
import com.starwings.swordnurture.entity.SwordMountEntity;
import com.starwings.swordnurture.network.AgilityVfxPayload;
import com.starwings.swordnurture.network.BloodArtsVfxPayload;
import com.starwings.swordnurture.network.CloudTiltSwordPayload;
import com.starwings.swordnurture.network.ElementBurstPayload;
import com.starwings.swordnurture.network.FlashSlashExecutePayload;
import com.starwings.swordnurture.network.FlashSlashVfxPayload;
import com.starwings.swordnurture.network.GuardianVfxPayload;
import com.starwings.swordnurture.network.SkyCleaveWavePayload;
import com.starwings.swordnurture.network.SwordShockwavePayload;
import com.starwings.swordnurture.network.SwordWisdomPayload;
import com.starwings.swordnurture.network.SyncBloodArtsStatePayload;
import com.starwings.swordnurture.network.SyncElementWipePayload;
import com.starwings.swordnurture.network.SyncMyriadBladesPayload;
import com.starwings.swordnurture.network.SyncMyriadSwordsPayload;
import com.starwings.swordnurture.network.SyncPatrolStatePayload;
import com.starwings.swordnurture.network.SyncPlayerAnimStatePayload;
import com.starwings.swordnurture.network.SyncRecallListPayload;
import com.starwings.swordnurture.network.SyncSkyCleaveStatePayload;
import com.starwings.swordnurture.network.SyncVoidWalkStatePayload;
import com.starwings.swordnurture.network.UseWheelAbilityPayload;
import com.starwings.swordnurture.registry.ModBlockEntities;
import com.starwings.swordnurture.registry.ModBlocks;
import com.starwings.swordnurture.registry.ModComponents;
import com.starwings.swordnurture.registry.ModEntities;
import com.starwings.swordnurture.registry.ModScreenHandlers;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.blockrenderlayer.v1.BlockRenderLayerMap;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.block.entity.BlockEntityRendererFactories;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

public class SwordNurtureClient implements ClientModInitializer {
    private static SwordFlightSoundInstance activeFlightSound = null;
    private static boolean wasSpaceCastDown = false;
    private static boolean holdingFlashSlashPreview = false;

    @Override
    public void onInitializeClient() {
        ModelLoadingPlugin.register(new EmissiveModelPlugin());
        BlockEntityRendererFactories.register(
                ModBlockEntities.SWORD_ALTAR,
                SwordAltarBlockEntityRenderer::new
        );
        BlockEntityRendererFactories.register(
                ModBlockEntities.SWORD_STELE,
                SwordSteleBlockEntityRenderer::new
        );
        BlockEntityRendererFactories.register(
                ModBlockEntities.SWORD_FORGE,
                SwordForgeBlockEntityRenderer::new
        );
        net.minecraft.client.gui.screen.ingame.HandledScreens.register(
                ModScreenHandlers.SWORD_FORGE,
                SwordForgeScreen::new
        );
        com.starwings.swordnurture.item.SwordManualItem.setClientScreenOpener(SwordManualScreen::open);
        BlockRenderLayerMap.INSTANCE.putBlocks(
                net.minecraft.client.render.RenderLayer.getCutout(),
                ModBlocks.SMALL_SPIRIT_BUD,
                ModBlocks.MEDIUM_SPIRIT_BUD,
                ModBlocks.LARGE_SPIRIT_BUD,
                ModBlocks.SPIRIT_CLUSTER
        );
        EntityRendererRegistry.register(
                ModEntities.FLYING_SWORD,
                FlyingSwordEntityRenderer::new
        );
        EntityRendererRegistry.register(
                ModEntities.DIMENSIONAL_RIFT,
                DimensionalRiftEntityRenderer::new
        );
        EntityRendererRegistry.register(
                ModEntities.VOID_RIFT,
                VoidRiftEntityRenderer::new
        );
        EntityRendererRegistry.register(
                ModEntities.SWORD_MOUNT,
                SwordMountEntityRenderer::new
        );
        EntityRendererRegistry.register(
                ModEntities.GUARD_SWORD,
                GuardSwordEntityRenderer::new
        );
        EntityRendererRegistry.register(
                ModEntities.AUTO_ATTACK_SWORD,
                AutoAttackSwordEntityRenderer::new
        );
        EntityRendererRegistry.register(
                ModEntities.SWORD_ARRAY,
                SwordArrayEntityRenderer::new
        );

        ClientPlayNetworking.registerGlobalReceiver(SyncPatrolStatePayload.ID, (payload, context) ->
                context.client().execute(() -> AbilityWheelHandler.setPatrolEnabled(payload.enabled()))
        );
        ClientPlayNetworking.registerGlobalReceiver(SwordWisdomPayload.ID, (payload, context) ->
                context.client().execute(() -> SwordWisdomClientRenderer.showWhisper(payload))
        );
        ClientPlayNetworking.registerGlobalReceiver(SwordShockwavePayload.ID, (payload, context) ->
                context.client().execute(() -> SwordShockwaveClientRenderer.spawnShockwave(payload))
        );
        ClientPlayNetworking.registerGlobalReceiver(SyncElementWipePayload.ID, (payload, context) ->
                context.client().execute(() -> ElementWipeClientState.startWipe(payload))
        );
        ClientPlayNetworking.registerGlobalReceiver(ElementBurstPayload.ID, (payload, context) ->
                context.client().execute(() -> ElementEffectClientRenderer.spawnBurst(payload))
        );
        ClientPlayNetworking.registerGlobalReceiver(SyncSkyCleaveStatePayload.ID, (payload, context) ->
                context.client().execute(() -> SkyCleaveClientState.onSyncState(payload))
        );
        ClientPlayNetworking.registerGlobalReceiver(SkyCleaveWavePayload.ID, (payload, context) ->
                context.client().execute(() -> SkyCleaveClientRenderer.spawnWave(payload))
        );
        ClientPlayNetworking.registerGlobalReceiver(SyncRecallListPayload.ID, (payload, context) ->
                context.client().execute(() -> RecallWheelHandler.onSyncRecallList(payload))
        );
        ClientPlayNetworking.registerGlobalReceiver(FlashSlashVfxPayload.ID, (payload, context) ->
                context.client().execute(() -> SpaceArtsClientRenderer.onFlashSlashVfx(payload))
        );
        ClientPlayNetworking.registerGlobalReceiver(SyncVoidWalkStatePayload.ID, (payload, context) ->
                context.client().execute(() -> VoidWalkClientState.onSyncState(payload))
        );
        ClientPlayNetworking.registerGlobalReceiver(GuardianVfxPayload.ID, (payload, context) ->
                context.client().execute(() -> GuardianVfxClientRenderer.spawnVfx(payload))
        );
        ClientPlayNetworking.registerGlobalReceiver(SyncMyriadSwordsPayload.ID, (payload, context) ->
                context.client().execute(() -> MyriadSwordsClientState.onSyncState(payload))
        );
        ClientPlayNetworking.registerGlobalReceiver(SyncMyriadBladesPayload.ID, (payload, context) ->
                context.client().execute(() -> MyriadSwordsClientRenderer.onBladeSnapshot(payload))
        );
        ClientPlayNetworking.registerGlobalReceiver(AgilityVfxPayload.ID, (payload, context) ->
                context.client().execute(() -> AgilityVfxClientRenderer.spawnVfx(payload))
        );
        ClientPlayNetworking.registerGlobalReceiver(SyncPlayerAnimStatePayload.ID, (payload, context) ->
                context.client().execute(() -> {
                    MinecraftClient mc = context.client();
                    if (mc.world == null) return;
                    net.minecraft.entity.Entity e = mc.world.getEntityById(payload.playerEntityId());
                    if (!(e instanceof net.minecraft.client.network.AbstractClientPlayerEntity remote) || remote == mc.player) {
                        return;
                    }
                    if (payload.animCode() == SyncPlayerAnimStatePayload.ANIM_FLASH_PREVIEW) {
                        SpaceArtsAnimator.setPreviewActive(remote, payload.active());
                    } else {
                        AgilityVfxClientRenderer.onRemoteAnimState(remote, payload.animCode(), payload.active());
                    }
                })
        );
        ClientPlayNetworking.registerGlobalReceiver(SyncBloodArtsStatePayload.ID, (payload, context) ->
                context.client().execute(() -> BloodArtsClientState.onSyncState(payload))
        );
        ClientPlayNetworking.registerGlobalReceiver(BloodArtsVfxPayload.ID, (payload, context) ->
                context.client().execute(() -> BloodArtsClientRenderer.spawnVfx(payload))
        );
        ClientPlayNetworking.registerGlobalReceiver(CloudTiltSwordPayload.ID, (payload, context) ->
                context.client().execute(() -> CloudTiltClientRenderer.onPayload(payload))
        );

        ClientUiConfig.load();
        ModKeybinds.register();
        AbilityWheelHandler.register();
        RecallWheelHandler.register();
        SwordCombatHud.register();
        SwordWisdomClientRenderer.register();
        SwordShockwaveClientRenderer.register();
        SwordFlightAnimator.register();
        ElementWipeClientState.register();
        ElementWipeAnimator.register();
        ElementEffectClientRenderer.register();
        SkyCleaveClientState.register();
        SkyCleaveAnimator.register();
        SkyCleaveClientRenderer.register();
        SpaceArtsAnimator.register();
        SpaceArtsClientRenderer.register();
        VoidWalkClientState.register();
        GuardianVfxClientRenderer.register();
        MyriadSwordsClientState.register();
        MyriadSwordsClientRenderer.register();
        AgilityAnimator.register();
        AgilityVfxClientRenderer.register();
        BloodArtsClientState.register();
        BloodArtsAnimator.register();
        BloodArtsClientRenderer.register();
        CloudTiltAnimator.register();
        CloudTiltClientRenderer.register();

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (ModKeybinds.combatCastKey != null && ModKeybinds.combatCastKey.wasPressed()) {
                // 由按压/松开边沿状态统一驱动瞬身斩蓄势预览与战技施放
            }
            boolean canSpaceCast = client.player != null
                    && client.world != null
                    && client.currentScreen == null
                    && !AbilityWheelHandler.isWheelOpen()
                    && !SkyCleaveClientState.isLocalPlayerCharging();
            boolean castDown = canSpaceCast && ModKeybinds.combatCastKey != null && ModKeybinds.combatCastKey.isPressed();
            if (MyriadSwordsClientState.isLocalActive()) {
                holdingFlashSlashPreview = false;
                SpaceArtsClientRenderer.setFlashPreviewHeld(false);
                MyriadSwordsClientState.handleLocalCKey(castDown, canSpaceCast);
                wasSpaceCastDown = castDown;
            } else {
                MyriadSwordsClientState.handleLocalCKey(false, false);
                boolean voidWalking = VoidWalkClientState.isLocalVoidWalking();
                String selectedSpace = voidWalking
                        ? SwordArt.VOID_SLASH.getId()
                        : (canSpaceCast ? AbilityWheelHandler.getSelectedCombatArt(client.player) : "");

                if (castDown && !selectedSpace.isEmpty()) {
                    if (SwordArt.FLASH_SLASH.getId().equals(selectedSpace)) {
                        if (client.player.getVehicle() instanceof SwordMountEntity) {
                            holdingFlashSlashPreview = false;
                            SpaceArtsClientRenderer.setFlashPreviewHeld(false);
                            if (!wasSpaceCastDown) {
                                client.player.sendMessage(
                                        Text.literal("御剑飞行期间禁止施展「瞬身斩」！").formatted(Formatting.YELLOW),
                                        true
                                );
                            }
                        } else {
                            holdingFlashSlashPreview = true;
                            SpaceArtsClientRenderer.setFlashPreviewHeld(true);
                        }
                    } else if (!wasSpaceCastDown) {
                        holdingFlashSlashPreview = false;
                        SpaceArtsClientRenderer.setFlashPreviewHeld(false);
                        String castId = voidWalking ? SwordArt.VOID_SLASH.getId() : selectedSpace;
                        ClientPlayNetworking.send(new UseWheelAbilityPayload(castId));
                    }
                } else {
                    if (holdingFlashSlashPreview) {
                        holdingFlashSlashPreview = false;
                        SpaceArtsClientRenderer.setFlashPreviewHeld(false);
                        if (canSpaceCast) {
                            ClientPlayNetworking.send(new FlashSlashExecutePayload(client.player.getYaw()));
                        }
                    } else {
                        SpaceArtsClientRenderer.setFlashPreviewHeld(false);
                    }
                }
                wasSpaceCastDown = castDown;
            }
            if (client.player != null && client.player.getVehicle() instanceof SwordMountEntity mount) {
                mount.setClientInputs(
                        client.player.input.movementForward,
                        client.player.input.movementSideways,
                        client.player.input.jumping,
                        client.options.sneakKey.isPressed(),
                        client.options.sprintKey.isPressed()
                );
                if (activeFlightSound == null || activeFlightSound.isDone()) {
                    activeFlightSound = new SwordFlightSoundInstance(client.player);
                    client.getSoundManager().play(activeFlightSound);
                }
            } else {
                activeFlightSound = null;
            }
            if (client.world != null) {
                for (net.minecraft.client.network.AbstractClientPlayerEntity worldPlayer : client.world.getPlayers()) {
                    boolean flying = worldPlayer.getVehicle() instanceof SwordMountEntity;
                    boolean holdingMain = !worldPlayer.getMainHandStack().isEmpty() || worldPlayer.handSwinging;
                    SwordFlightAnimator.syncFlightState(worldPlayer, flying, holdingMain);
                }
            }
        });

        BreakthroughClientHandler.register();

        ItemTooltipCallback.EVENT.register((stack, tooltipContext, tooltipType, lines) -> {
            SwordNurtureData data = stack.get(ModComponents.SWORD_DATA);
            if (data == null) {
                return;
            }

            SwordRealm realm = SwordRealm.byLevel(data.realm());
            if (!data.isAwakened()) {
                lines.add(Text.literal("血契未启 · 剑主：" + data.ownerName()).formatted(Formatting.GRAY));
                return;
            }

            // 第 1 行：境界 · 剑格
            MutableText realmLine = Text.literal(realm.getDisplayName()).formatted(realm.getColor());
            if (data.temperament() != null && !data.temperament().isEmpty()) {
                realmLine.append(Text.literal(" · ").formatted(Formatting.DARK_GRAY))
                        .append(Text.literal(data.temperament()).formatted(Formatting.GOLD));
            }
            lines.add(realmLine);

            // 第 2 行：修为与灵力合并精简显示
            String cultivationCap = realm.getMaxCultivation() == Integer.MAX_VALUE
                    ? "圆满"
                    : String.valueOf(realm.getMaxCultivation());
            lines.add(Text.literal("修为 " + data.cultivation() + "/" + cultivationCap).formatted(Formatting.AQUA)
                    .append(Text.literal("  灵力 " + data.spiritEnergy() + "/" + data.getEffectiveMaxSpiritEnergy()).formatted(Formatting.BLUE)));

            // 第 3 行（仅关键状态时显示）：非剑主 / 灵力透支 / 灵力枯竭 / 五灵已启
            MinecraftClient mc = MinecraftClient.getInstance();
            boolean isOwner = mc.player == null || data.isOwnedBy(mc.player);
            if (!isOwner) {
                lines.add(Text.literal("非剑主，灵威沉寂").formatted(Formatting.RED));
            } else if (data.isSpiritOverdrafted()) {
                lines.add(Text.literal(String.format("灵力透支（%.1f 秒）", data.getOverdraftRemainingSeconds())).formatted(Formatting.RED));
            } else if (data.spiritEnergy() <= 0) {
                lines.add(Text.literal("灵力枯竭（威能减半）").formatted(Formatting.RED));
            } else {
                SwordArt elementArt = SwordArt.getSwordElement(data);
                if (elementArt != null && data.elementActive()) {
                    lines.add(Text.literal("五灵已启 · " + elementArt.getDisplayName())
                            .formatted(elementArt.getCategory().getColor()));
                }
            }

            // 尾行：剑主与《养剑录》索引提示
            lines.add(Text.literal("剑主：" + data.ownerName() + " · 详阅《养剑录》").formatted(Formatting.DARK_GRAY));
        });
    }
}
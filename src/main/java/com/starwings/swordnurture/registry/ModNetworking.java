package com.starwings.swordnurture.registry;

import com.starwings.swordnurture.block.entity.SwordAltarBlockEntity;
import com.starwings.swordnurture.combat.AgilityArtsManager;
import com.starwings.swordnurture.combat.BloodArtsManager;
import com.starwings.swordnurture.combat.CloudTiltSwordManager;
import com.starwings.swordnurture.combat.ElementModeManager;
import com.starwings.swordnurture.combat.MyriadSwordsManager;
import com.starwings.swordnurture.combat.SkyCleaveManager;
import com.starwings.swordnurture.combat.SpaceArtsManager;
import com.starwings.swordnurture.combat.SwordArrayManager;
import com.starwings.swordnurture.combat.SwordPatrolManager;
import com.starwings.swordnurture.combat.VoidWalkManager;
import com.starwings.swordnurture.component.SwordArt;
import com.starwings.swordnurture.flight.SwordFlightManager;
import com.starwings.swordnurture.network.AgilityVfxPayload;
import com.starwings.swordnurture.network.BloodArtsVfxPayload;
import com.starwings.swordnurture.network.CloudDanceActionPayload;
import com.starwings.swordnurture.network.CloudTiltSwordPayload;
import com.starwings.swordnurture.network.ElementBurstPayload;
import com.starwings.swordnurture.network.FlashSlashExecutePayload;
import com.starwings.swordnurture.network.FlashSlashVfxPayload;
import com.starwings.swordnurture.network.GuardianVfxPayload;
import com.starwings.swordnurture.network.MyriadSwordsActionPayload;
import com.starwings.swordnurture.network.RecallSwordPayload;
import com.starwings.swordnurture.network.RecallWheelActionPayload;
import com.starwings.swordnurture.network.RequestRecallListPayload;
import com.starwings.swordnurture.network.SelectBreakthroughArtPayload;
import com.starwings.swordnurture.network.SkyCleaveActionPayload;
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
import com.starwings.swordnurture.network.ToggleSwordFlightPayload;
import com.starwings.swordnurture.network.UseWheelAbilityPayload;
import com.starwings.swordnurture.recall.SwordRecallManager;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.network.ServerPlayerEntity;

public class ModNetworking {
    public static void register() {
        PayloadTypeRegistry.playC2S().register(SelectBreakthroughArtPayload.ID, SelectBreakthroughArtPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(RecallSwordPayload.ID, RecallSwordPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(RecallWheelActionPayload.ID, RecallWheelActionPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(RequestRecallListPayload.ID, RequestRecallListPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(ToggleSwordFlightPayload.ID, ToggleSwordFlightPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(UseWheelAbilityPayload.ID, UseWheelAbilityPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(SkyCleaveActionPayload.ID, SkyCleaveActionPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(FlashSlashExecutePayload.ID, FlashSlashExecutePayload.CODEC);
        PayloadTypeRegistry.playC2S().register(MyriadSwordsActionPayload.ID, MyriadSwordsActionPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(CloudDanceActionPayload.ID, CloudDanceActionPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(SyncPlayerAnimStatePayload.ID, SyncPlayerAnimStatePayload.CODEC);
        PayloadTypeRegistry.playS2C().register(SyncPlayerAnimStatePayload.ID, SyncPlayerAnimStatePayload.CODEC);
        PayloadTypeRegistry.playS2C().register(SyncPatrolStatePayload.ID, SyncPatrolStatePayload.CODEC);
        PayloadTypeRegistry.playS2C().register(SwordWisdomPayload.ID, SwordWisdomPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(SwordShockwavePayload.ID, SwordShockwavePayload.CODEC);
        PayloadTypeRegistry.playS2C().register(SyncElementWipePayload.ID, SyncElementWipePayload.CODEC);
        PayloadTypeRegistry.playS2C().register(ElementBurstPayload.ID, ElementBurstPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(SyncSkyCleaveStatePayload.ID, SyncSkyCleaveStatePayload.CODEC);
        PayloadTypeRegistry.playS2C().register(SkyCleaveWavePayload.ID, SkyCleaveWavePayload.CODEC);
        PayloadTypeRegistry.playS2C().register(SyncRecallListPayload.ID, SyncRecallListPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(FlashSlashVfxPayload.ID, FlashSlashVfxPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(SyncVoidWalkStatePayload.ID, SyncVoidWalkStatePayload.CODEC);
        PayloadTypeRegistry.playS2C().register(GuardianVfxPayload.ID, GuardianVfxPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(SyncMyriadSwordsPayload.ID, SyncMyriadSwordsPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(SyncMyriadBladesPayload.ID, SyncMyriadBladesPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(AgilityVfxPayload.ID, AgilityVfxPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(SyncBloodArtsStatePayload.ID, SyncBloodArtsStatePayload.CODEC);
        PayloadTypeRegistry.playS2C().register(BloodArtsVfxPayload.ID, BloodArtsVfxPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(CloudTiltSwordPayload.ID, CloudTiltSwordPayload.CODEC);

        ServerPlayNetworking.registerGlobalReceiver(SelectBreakthroughArtPayload.ID, (payload, context) -> {
            ServerPlayerEntity player = context.player();
            context.server().execute(() -> {
                if (player.squaredDistanceTo(payload.altarPos().toCenterPos()) > 64.0) {
                    return;
                }
                if (player.getWorld().getBlockEntity(payload.altarPos()) instanceof SwordAltarBlockEntity altar) {
                    altar.confirmBreakthrough(player, payload.choiceIndex());
                } else if (player.getWorld().getBlockEntity(payload.altarPos()) instanceof com.starwings.swordnurture.block.entity.SwordSteleBlockEntity stele) {
                    stele.confirmSelection(player, payload.choiceIndex());
                }
            });
        });

        ServerPlayNetworking.registerGlobalReceiver(RecallSwordPayload.ID, (payload, context) -> {
            ServerPlayerEntity player = context.player();
            context.server().execute(() -> {
                if (VoidWalkManager.isVoidWalking(player) || MyriadSwordsManager.isActive(player)) {
                    return;
                }
                if (payload.hasTarget()) {
                    SwordRecallManager.recallSpecificSword(player, payload.targetSwordId());
                } else {
                    SwordRecallManager.toggleRecallOrReturn(player);
                }
            });
        });

        ServerPlayNetworking.registerGlobalReceiver(RecallWheelActionPayload.ID, (payload, context) -> {
            ServerPlayerEntity player = context.player();
            context.server().execute(() -> {
                if (VoidWalkManager.isVoidWalking(player) || MyriadSwordsManager.isActive(player)) {
                    return;
                }
                SwordRecallManager.handleWheelAction(player, payload.action());
            });
        });

        ServerPlayNetworking.registerGlobalReceiver(RequestRecallListPayload.ID, (payload, context) -> {
            ServerPlayerEntity player = context.player();
            context.server().execute(() -> SwordRecallManager.sendRecallOptions(player));
        });

        ServerPlayNetworking.registerGlobalReceiver(ToggleSwordFlightPayload.ID, (payload, context) -> {
            ServerPlayerEntity player = context.player();
            context.server().execute(() -> {
                if (!VoidWalkManager.isVoidWalking(player)) {
                    SwordFlightManager.toggleFlight(player);
                }
            });
        });

        ServerPlayNetworking.registerGlobalReceiver(UseWheelAbilityPayload.ID, (payload, context) -> {
            ServerPlayerEntity player = context.player();
            context.server().execute(() -> {
                String id = payload.abilityId();
                if (SwordArt.VOID_SLASH.getId().equals(id)) {
                    if (MyriadSwordsManager.isActive(player)) {
                        player.sendMessage(net.minecraft.text.Text.literal("「万剑归宗」运转中，禁止除御剑外其他神通！").formatted(net.minecraft.util.Formatting.GRAY), true);
                        return;
                    }
                    VoidWalkManager.triggerVoidSlash(player);
                    return;
                }
                if (VoidWalkManager.isVoidWalking(player)) {
                    return;
                }
                if (SwordArt.SWORD_FLIGHT.getId().equals(id)) {
                    SwordFlightManager.toggleFlight(player);
                    return;
                }
                if ("element_mode".equals(id)) {
                    ElementModeManager.toggleElementMode(player);
                    return;
                }
                if (SwordArt.MYRIAD_SWORDS.getId().equals(id)) {
                    MyriadSwordsManager.beginMyriadSwords(player);
                    return;
                }
                // 万剑归宗开启期间，禁止除御剑与五灵附刃外所有其他神通
                if (MyriadSwordsManager.isActive(player)) {
                    player.sendMessage(net.minecraft.text.Text.literal("「万剑归宗」运转中，仅可兼施「御剑」与「五灵附刃」！").formatted(net.minecraft.util.Formatting.GRAY), true);
                    return;
                }
                if (SwordArt.SWORD_PATROL.getId().equals(id)) {
                    SwordPatrolManager.togglePatrol(player);
                } else if (SwordArt.SKY_CLEAVE.getId().equals(id)) {
                    SkyCleaveManager.beginCharge(player);
                } else if (SwordArt.FLASH_SLASH.getId().equals(id)) {
                    SpaceArtsManager.triggerFlashSlash(player);
                } else if (SwordArt.SWORD_SANCTUARY.getId().equals(id)) {
                    SwordArrayManager.triggerSwordSanctuary(player);
                } else if (SwordArt.CLOUD_DANCE.getId().equals(id)) {
                    AgilityArtsManager.triggerCloudThrust(player);
                } else if (SwordArt.SYMBIOSIS.getId().equals(id)) {
                    BloodArtsManager.triggerSymbiosis(player);
                } else if (SwordArt.CRIMSON_TEMPEST.getId().equals(id)) {
                    BloodArtsManager.triggerCrimsonTempest(player);
                } else if (SwordArt.CLOUD_TILT_SWORD.getId().equals(id)) {
                    CloudTiltSwordManager.triggerCloudTiltSword(player);
                }
            });
        });

        ServerPlayNetworking.registerGlobalReceiver(MyriadSwordsActionPayload.ID, (payload, context) -> {
            ServerPlayerEntity player = context.player();
            context.server().execute(() -> MyriadSwordsManager.handleClientAction(player, payload));
        });

        ServerPlayNetworking.registerGlobalReceiver(CloudDanceActionPayload.ID, (payload, context) -> {
            ServerPlayerEntity player = context.player();
            context.server().execute(() -> AgilityArtsManager.handleCloudDanceAction(
                    player, payload.action(), payload.moveForward(), payload.moveStrafe()));
        });

        ServerPlayNetworking.registerGlobalReceiver(SyncPlayerAnimStatePayload.ID, (payload, context) -> {
            ServerPlayerEntity sender = context.player();
            context.server().execute(() -> {
                SyncPlayerAnimStatePayload broadcast = new SyncPlayerAnimStatePayload(
                        sender.getId(), payload.animCode(), payload.active());
                for (ServerPlayerEntity other : sender.getServerWorld().getPlayers()) {
                    if (other != sender && other.squaredDistanceTo(sender) <= 96.0 * 96.0) {
                        ServerPlayNetworking.send(other, broadcast);
                    }
                }
            });
        });

        ServerPlayNetworking.registerGlobalReceiver(SkyCleaveActionPayload.ID, (payload, context) -> {
            ServerPlayerEntity player = context.player();
            context.server().execute(() -> SkyCleaveManager.handleClientAction(player, payload.action()));
        });

        ServerPlayNetworking.registerGlobalReceiver(FlashSlashExecutePayload.ID, (payload, context) -> {
            ServerPlayerEntity player = context.player();
            context.server().execute(() -> SpaceArtsManager.triggerFlashSlash(player, payload.yaw()));
        });
    }
}
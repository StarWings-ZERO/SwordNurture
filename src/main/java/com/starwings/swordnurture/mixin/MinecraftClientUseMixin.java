package com.starwings.swordnurture.mixin;

import com.starwings.swordnurture.client.AgilityVfxClientRenderer;
import com.starwings.swordnurture.client.BreakthroughClientHandler;
import com.starwings.swordnurture.client.MyriadSwordsClientState;
import com.starwings.swordnurture.client.SkyCleaveClientState;
import com.starwings.swordnurture.client.VoidWalkClientState;
import com.starwings.swordnurture.network.SkyCleaveActionPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.GameOptions;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.util.Hand;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MinecraftClient.class)
public class MinecraftClientUseMixin {
    @Shadow
    private int itemUseCooldown;

    @Shadow
    @Final
    public GameOptions options;

    @Inject(method = "handleInputEvents", at = @At("HEAD"))
    private void swordnurture$disableInventoryAndInteractDuringVoidWalk(CallbackInfo ci) {
        if (!VoidWalkClientState.isLocalVoidWalking()) {
            return;
        }
        // 虚空行走期间关闭背包、快捷栏切换、换手、丢弃、取方块与左右键交互（保留 F5 切视角与聊天）
        while (this.options.inventoryKey.wasPressed()) {
        }
        while (this.options.swapHandsKey.wasPressed()) {
        }
        while (this.options.dropKey.wasPressed()) {
        }
        while (this.options.pickItemKey.wasPressed()) {
        }
        while (this.options.useKey.wasPressed()) {
        }
        while (this.options.attackKey.wasPressed()) {
        }
        for (KeyBinding hotbarKey : this.options.hotbarKeys) {
            while (hotbarKey.wasPressed()) {
            }
        }
    }

    @Inject(method = "doItemUse", at = @At("HEAD"), cancellable = true)
    private void swordnurture$selectFloatingPaperOrToggleSkyCleave(CallbackInfo ci) {
        if (VoidWalkClientState.isLocalVoidWalking() || MyriadSwordsClientState.isLocalControllingBlades()) {
            ci.cancel();
            return;
        }
        if (SkyCleaveClientState.isLocalPlayerCharging()) {
            this.itemUseCooldown = 5;
            if (SkyCleaveClientState.tryConsumeRightClickToggle()) {
                ClientPlayNetworking.send(new SkyCleaveActionPayload(SkyCleaveActionPayload.ACTION_TOGGLE_AXIS));
            }
            ci.cancel();
            return;
        }
        if (BreakthroughClientHandler.trySelectHoveredPaper((MinecraftClient) (Object) this)) {
            ci.cancel();
        }
    }

    @Inject(method = "doAttack", at = @At("HEAD"), cancellable = true)
    private void swordnurture$releaseSkyCleaveOnAttack(CallbackInfoReturnable<Boolean> cir) {
        if (VoidWalkClientState.isLocalVoidWalking()
                || MyriadSwordsClientState.isLocalControllingBlades()
                || AgilityVfxClientRenderer.isLocalBlockingVanillaAttack()) {
            cir.setReturnValue(false);
            cir.cancel();
            return;
        }
        if (AgilityVfxClientRenderer.tryTriggerCloudSlamOnAttack((MinecraftClient) (Object) this)) {
            cir.setReturnValue(false);
            cir.cancel();
            return;
        }
        if (SkyCleaveClientState.isLocalPlayerCharging()) {
            MinecraftClient client = (MinecraftClient) (Object) this;
            if (client.player != null) {
                client.player.swingHand(Hand.MAIN_HAND);
            }
            ClientPlayNetworking.send(new SkyCleaveActionPayload(SkyCleaveActionPayload.ACTION_RELEASE));
            cir.setReturnValue(true);
            cir.cancel();
        }
    }

    @Inject(method = "handleBlockBreaking", at = @At("HEAD"), cancellable = true)
    private void swordnurture$cancelBlockBreakDuringSkyCleave(boolean breaking, CallbackInfo ci) {
        if (VoidWalkClientState.isLocalVoidWalking()
                || MyriadSwordsClientState.isLocalControllingBlades()
                || SkyCleaveClientState.isLocalPlayerCharging()
                || AgilityVfxClientRenderer.isLocalBlockingVanillaAttack()) {
            ci.cancel();
        }
    }
}
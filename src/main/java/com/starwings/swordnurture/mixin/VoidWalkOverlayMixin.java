package com.starwings.swordnurture.mixin;

import com.starwings.swordnurture.client.VoidWalkClientState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.hud.InGameOverlayRenderer;
import net.minecraft.client.texture.Sprite;
import net.minecraft.client.util.math.MatrixStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 虚空行走穿墙期间屏蔽原版「方块内窒息遮挡贴图」，保持观察者般的清晰视野。
 */
@Mixin(InGameOverlayRenderer.class)
public class VoidWalkOverlayMixin {
    @Inject(method = "renderInWallOverlay", at = @At("HEAD"), cancellable = true)
    private static void swordnurture$skipWallOverlayDuringVoidWalk(
            Sprite sprite,
            MatrixStack matrices,
            CallbackInfo ci
    ) {
        if (VoidWalkClientState.isLocalVoidWalking()) {
            ci.cancel();
        }
    }

    @Inject(method = "renderFireOverlay", at = @At("HEAD"), cancellable = true)
    private static void swordnurture$skipFireOverlayDuringVoidWalk(
            MinecraftClient client,
            MatrixStack matrices,
            CallbackInfo ci
    ) {
        if (VoidWalkClientState.isLocalVoidWalking()) {
            ci.cancel();
        }
    }
}

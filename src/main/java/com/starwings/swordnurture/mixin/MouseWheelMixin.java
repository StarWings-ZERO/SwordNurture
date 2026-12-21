package com.starwings.swordnurture.mixin;

import com.starwings.swordnurture.client.AbilityWheelHandler;
import com.starwings.swordnurture.client.VoidWalkClientState;
import net.minecraft.client.Mouse;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 在按住神通轮盘快捷键期间拦截视角鼠标偏移，
 * 将其转发给轮盘虚拟指针，同时保持移动按键与御剑飞行完全不受打断。
 */
@Mixin(Mouse.class)
public class MouseWheelMixin {
    @Shadow
    private double cursorDeltaX;

    @Shadow
    private double cursorDeltaY;

    @Inject(method = "updateMouse(D)V", at = @At("HEAD"), cancellable = true)
    private void swordnurture$interceptMouseForWheel(double timeDelta, CallbackInfo ci) {
        if (AbilityWheelHandler.isWheelOpen()) {
            AbilityWheelHandler.onMouseDelta(this.cursorDeltaX, this.cursorDeltaY);
            ci.cancel();
        }
    }

    @Inject(method = "onMouseScroll", at = @At("HEAD"), cancellable = true)
    private void swordnurture$blockHotbarScrollDuringVoidWalk(long window, double horizontal, double vertical, CallbackInfo ci) {
        if (VoidWalkClientState.isLocalVoidWalking()) {
            ci.cancel();
        }
    }
}

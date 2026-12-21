package com.starwings.swordnurture.mixin;

import com.starwings.swordnurture.client.SkyCleaveVfxController;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.util.math.MathHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 「裂穹一剑」顿帧瞬间 FOV 收紧与解冻回弹张力注入。
 */
@Mixin(GameRenderer.class)
public class SkyCleaveGameRendererMixin {
    @Inject(method = "getFov", at = @At("RETURN"), cancellable = true)
    private void swordnurture$applySkyCleaveFovPunch(
            Camera camera,
            float tickDelta,
            boolean changingFov,
            CallbackInfoReturnable<Double> cir
    ) {
        if (!changingFov) {
            return;
        }
        double delta = SkyCleaveVfxController.getFovDelta();
        if (Math.abs(delta) > 0.001) {
            cir.setReturnValue(MathHelper.clamp(cir.getReturnValue() + delta, 25.0, 140.0));
        }
    }
}

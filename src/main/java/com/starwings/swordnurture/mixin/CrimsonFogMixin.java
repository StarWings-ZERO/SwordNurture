package com.starwings.swordnurture.mixin;

import com.mojang.blaze3d.systems.RenderSystem;
import com.starwings.swordnurture.client.BloodArtsClientState;
import net.minecraft.client.render.BackgroundRenderer;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.FogShape;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.MathHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 「血海修罗」阵法内血红色雾气渲染 Mixin：
 * 当相机位于任意「血海修罗界」半径范围内时，平滑将环境雾色染为深邃猩红并大幅收紧雾效距离，
 * 与 3D 体积云雾粒子层共同营造沉浸式血海迷雾氛围。
 */
@Mixin(BackgroundRenderer.class)
public class CrimsonFogMixin {
    @Shadow
    private static float red;
    @Shadow
    private static float green;
    @Shadow
    private static float blue;

    @Inject(method = "render", at = @At("TAIL"))
    private static void swordnurture$tintCrimsonDomainFogColor(
            Camera camera,
            float tickDelta,
            ClientWorld world,
            int viewDistance,
            float skyDarkness,
            CallbackInfo ci
    ) {
        if (camera == null) {
            return;
        }
        float strength = BloodArtsClientState.getLocalCrimsonFogStrength(camera.getPos());
        if (strength <= 0.005f) {
            return;
        }
        float blend = MathHelper.clamp(strength * 0.92f, 0.0f, 0.94f);
        red = MathHelper.lerp(blend, red, 0.36f);
        green = MathHelper.lerp(blend, green, 0.025f);
        blue = MathHelper.lerp(blend, blue, 0.040f);
        RenderSystem.clearColor(red, green, blue, 0.0f);
    }

    @Inject(method = "applyFog", at = @At("TAIL"))
    private static void swordnurture$applyCrimsonDomainFogDistance(
            Camera camera,
            BackgroundRenderer.FogType fogType,
            float viewDistance,
            boolean thickFog,
            float tickDelta,
            CallbackInfo ci
    ) {
        if (camera == null) {
            return;
        }
        float strength = BloodArtsClientState.getLocalCrimsonFogStrength(camera.getPos());
        if (strength <= 0.005f) {
            return;
        }
        float targetStart = fogType == BackgroundRenderer.FogType.FOG_SKY ? 0.0f : 1.5f;
        float targetEnd = fogType == BackgroundRenderer.FogType.FOG_SKY
                ? Math.min(viewDistance, 26.0f)
                : Math.min(viewDistance, 22.0f);

        float curStart = RenderSystem.getShaderFogStart();
        float curEnd = RenderSystem.getShaderFogEnd();
        RenderSystem.setShaderFogStart(MathHelper.lerp(strength, curStart, targetStart));
        RenderSystem.setShaderFogEnd(MathHelper.lerp(strength, curEnd, targetEnd));
        RenderSystem.setShaderFogColor(red, green, blue, 1.0f);
        RenderSystem.setShaderFogShape(FogShape.SPHERE);
    }
}

package com.starwings.swordnurture.mixin;

import com.starwings.swordnurture.client.VoidWalkClientState;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.EntityRenderDispatcher;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.world.WorldView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 虚空行走玩家对普通玩家同时隐藏地面阴影。
 */
@Mixin(EntityRenderDispatcher.class)
public class VoidWalkShadowMixin {
    @Inject(method = "renderShadow", at = @At("HEAD"), cancellable = true)
    private static void swordnurture$hideShadowForNormalPlayers(
            MatrixStack matrices,
            VertexConsumerProvider vertexConsumers,
            Entity entity,
            float opacity,
            float tickDelta,
            WorldView world,
            float radius,
            CallbackInfo ci
    ) {
        if (entity instanceof PlayerEntity
                && VoidWalkClientState.isVoidWalking(entity.getId())
                && !VoidWalkClientState.isLocalVoidWalking()) {
            ci.cancel();
        }
    }
}

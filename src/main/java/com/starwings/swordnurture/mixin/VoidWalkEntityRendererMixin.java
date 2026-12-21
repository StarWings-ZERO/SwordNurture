package com.starwings.swordnurture.mixin;

import com.starwings.swordnurture.client.VoidWalkClientState;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.render.entity.LivingEntityRenderer;
import net.minecraft.client.render.entity.model.EntityModel;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 虚空行走玩家模型可见性与视觉表现控制：
 * <ul>
 *     <li>对处于现实世界的普通玩家：完全隐藏虚空行走者模型与名牌；</li>
 *     <li>对行走者自身及同样处于虚空行走的玩家：模型略微半透明并叠加紫色发光浮光外层。</li>
 * </ul>
 */
@Mixin(LivingEntityRenderer.class)
public abstract class VoidWalkEntityRendererMixin<T extends LivingEntity, M extends EntityModel<T>> extends EntityRenderer<T> {
    @Unique
    private static final Identifier SWORDNURTURE_WHITE_TEX = Identifier.ofVanilla("textures/misc/white.png");

    @Unique
    private T swordnurture$renderingEntity;
    @Unique
    private VertexConsumerProvider swordnurture$renderingConsumers;
    @Unique
    private float swordnurture$renderingTickDelta;

    protected VoidWalkEntityRendererMixin(EntityRendererFactory.Context ctx) {
        super(ctx);
    }

    @Inject(
            method = "render(Lnet/minecraft/entity/LivingEntity;FFLnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;I)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private void swordnurture$hideVoidWalkerFromNormalPlayers(
            T entity,
            float yaw,
            float tickDelta,
            MatrixStack matrices,
            VertexConsumerProvider consumers,
            int light,
            CallbackInfo ci
    ) {
        if (entity instanceof PlayerEntity && VoidWalkClientState.isVoidWalking(entity.getId())) {
            if (!VoidWalkClientState.isLocalVoidWalking()) {
                ci.cancel();
                return;
            }
            this.swordnurture$renderingEntity = entity;
            this.swordnurture$renderingConsumers = consumers;
            this.swordnurture$renderingTickDelta = tickDelta;
        } else {
            this.swordnurture$renderingEntity = null;
            this.swordnurture$renderingConsumers = null;
        }
    }

    @Inject(method = "getRenderLayer", at = @At("HEAD"), cancellable = true)
    private void swordnurture$useTranslucentLayerForVoidWalker(
            T entity,
            boolean showBody,
            boolean translucent,
            boolean showOutline,
            CallbackInfoReturnable<RenderLayer> cir
    ) {
        if (entity instanceof PlayerEntity
                && VoidWalkClientState.isVoidWalking(entity.getId())
                && VoidWalkClientState.isLocalVoidWalking()) {
            cir.setReturnValue(RenderLayer.getEntityTranslucent(this.getTexture(entity)));
        }
    }

    @Redirect(
            method = "render(Lnet/minecraft/entity/LivingEntity;FFLnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;I)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/render/entity/model/EntityModel;render(Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumer;III)V"
            )
    )
    private void swordnurture$renderVoidWalkerTranslucentAndPurpleAura(
            EntityModel<T> model,
            MatrixStack matrices,
            VertexConsumer vertices,
            int light,
            int overlay,
            int color
    ) {
        T entity = this.swordnurture$renderingEntity;
        VertexConsumerProvider consumers = this.swordnurture$renderingConsumers;
        if (entity != null && consumers != null) {
            // 1. 本体高透明幽灵质感（约 38% 不透明度 + 淡紫幽光色调）
            model.render(matrices, vertices, light, overlay, 0x62DDD6F5);

            // 2. 轻薄淡紫浮光外层（柔和微弱的幽灵灵雾轮廓）
            float pulse = 0.80f + 0.20f * MathHelper.sin((entity.age + this.swordnurture$renderingTickDelta) * 0.16f);
            int auraAlpha = MathHelper.clamp((int) (30 * pulse), 16, 42);
            int auraColor = (auraAlpha << 24) | 0x9C68FF;
            VertexConsumer auraVc = consumers.getBuffer(RenderLayer.getEntityTranslucent(SWORDNURTURE_WHITE_TEX, false));

            matrices.push();
            matrices.translate(0.0f, 0.75f, 0.0f);
            matrices.scale(1.045f, 1.030f, 1.045f);
            matrices.translate(0.0f, -0.75f, 0.0f);
            model.render(matrices, auraVc, LightmapTextureManager.MAX_LIGHT_COORDINATE, OverlayTexture.DEFAULT_UV, auraColor);
            matrices.pop();
            return;
        }
        model.render(matrices, vertices, light, overlay, color);
    }

    @Inject(
            method = "render(Lnet/minecraft/entity/LivingEntity;FFLnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;I)V",
            at = @At("RETURN")
    )
    private void swordnurture$clearVoidRenderContext(
            T entity,
            float yaw,
            float tickDelta,
            MatrixStack matrices,
            VertexConsumerProvider consumers,
            int light,
            CallbackInfo ci
    ) {
        this.swordnurture$renderingEntity = null;
        this.swordnurture$renderingConsumers = null;
    }
}

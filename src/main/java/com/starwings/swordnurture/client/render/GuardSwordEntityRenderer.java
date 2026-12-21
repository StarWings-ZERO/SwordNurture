package com.starwings.swordnurture.client.render;

import com.starwings.swordnurture.entity.GuardSwordEntity;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.render.item.ItemRenderer;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.render.model.BakedQuad;
import net.minecraft.client.texture.SpriteAtlasTexture;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.random.Random;

/**
 * 「护主」灵剑虚影掠过渲染器：
 * 去除多余繁杂光效，仅保留半透明青白飞剑虚影随弧线疾掠而过、残影重影与一缕纤细剑痕白线。
 */
public class GuardSwordEntityRenderer extends EntityRenderer<GuardSwordEntity> {
    private static final Identifier WHITE_TEX = Identifier.ofVanilla("textures/misc/white.png");
    private static final int FULLBRIGHT = 0x00F000F0;

    private final ItemRenderer itemRenderer;

    public GuardSwordEntityRenderer(EntityRendererFactory.Context context) {
        super(context);
        this.itemRenderer = context.getItemRenderer();
    }

    @Override
    public void render(
            GuardSwordEntity entity,
            float yaw,
            float tickDelta,
            MatrixStack matrices,
            VertexConsumerProvider vertexConsumers,
            int light
    ) {
        ItemStack stack = entity.getSwordStack();
        if (stack.isEmpty()) {
            return;
        }

        float time = entity.age + tickDelta;
        float progress = MathHelper.clamp(time / (GuardSwordEntity.LIFETIME_TICKS - 1.0f), 0.0f, 1.0f);
        if (progress >= 1.0f) {
            return;
        }

        float guardYaw = entity.getGuardYaw();
        float side = entity.getParrySide();

        // 整体淡入淡出包络（初现即亮，末段平稳隐去）
        float globalFade = MathHelper.sin(MathHelper.clamp(progress * 0.92f + 0.08f, 0.0f, 1.0f) * MathHelper.PI);
        if (globalFade <= 0.02f) {
            return;
        }

        matrices.push();
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-guardYaw));

        // 1. 剑身掠过留下的纤细纯白剑痕轨迹线
        renderSweepTrail(matrices, vertexConsumers, side, progress, globalFade);

        // 2. 主体半透明灵剑虚影 + 3 道紧随其后的淡化残影
        for (int idx = 3; idx >= 0; idx--) {
            float sampleT = progress - idx * 0.085f;
            if (sampleT < 0.0f) {
                continue;
            }
            float ease = easeOutCubic(sampleT);
            Vec3d pos = evalSweepPos(side, ease);
            float zTilt = evalSweepAngle(side, ease);

            float layerAlpha = switch (idx) {
                case 0 -> 0.86f * globalFade;
                case 1 -> 0.48f * globalFade;
                case 2 -> 0.26f * globalFade;
                default -> 0.12f * globalFade;
            };
            if (layerAlpha <= 0.02f) {
                continue;
            }

            // 主虚影偏炽白青，尾随残影偏幽青
            float r = idx == 0 ? 0.78f : 0.42f;
            float g = idx == 0 ? 0.96f : 0.88f;
            float b = 1.00f;
            float scale = 1.42f - idx * 0.06f;

            matrices.push();
            matrices.translate(pos.x, pos.y, pos.z);
            renderPhantomSword(stack, entity, matrices, vertexConsumers, zTilt, -18.0f, scale, r, g, b, layerAlpha);
            matrices.pop();
        }

        matrices.pop();
        super.render(entity, yaw, tickDelta, matrices, vertexConsumers, light);
    }

    private Vec3d evalSweepPos(float side, float s) {
        float x = side * MathHelper.lerp(s, -1.25f, 1.25f);
        float y = MathHelper.lerp(s, -0.55f, 0.65f) + 0.14f * MathHelper.sin(s * MathHelper.PI);
        float z = 0.18f * MathHelper.sin(s * MathHelper.PI);
        return new Vec3d(x, y, z);
    }

    private float evalSweepAngle(float side, float s) {
        float pitch = MathHelper.lerp(s, 16.0f, 36.0f);
        return side >= 0.0f ? pitch : (180.0f - pitch);
    }

    private float easeOutCubic(float t) {
        float inv = 1.0f - MathHelper.clamp(t, 0.0f, 1.0f);
        return 1.0f - inv * inv * inv;
    }

    private void renderSweepTrail(
            MatrixStack matrices,
            VertexConsumerProvider vertexConsumers,
            float side,
            float progress,
            float globalFade
    ) {
        float headEase = easeOutCubic(progress);
        float tailT = Math.max(0.0f, progress - 0.45f);
        float tailEase = easeOutCubic(tailT);
        if (headEase - tailEase < 0.02f) {
            return;
        }

        VertexConsumer vc = vertexConsumers.getBuffer(RenderLayer.getEntityTranslucent(WHITE_TEX, false));
        MatrixStack.Entry entry = matrices.peek();

        int segs = 10;
        for (int i = 0; i < segs; i++) {
            float f0 = (float) i / segs;
            float f1 = (float) (i + 1) / segs;
            Vec3d p0 = evalSweepPos(side, MathHelper.lerp(f0, tailEase, headEase));
            Vec3d p1 = evalSweepPos(side, MathHelper.lerp(f1, tailEase, headEase));
            Vec3d seg = p1.subtract(p0);
            if (seg.lengthSquared() < 1.0e-6) {
                continue;
            }
            Vec3d dir = seg.normalize();
            Vec3d perp = new Vec3d(-dir.y, dir.x, 0.0);
            if (perp.lengthSquared() < 1.0e-6) {
                perp = new Vec3d(0.0, 1.0, 0.0);
            } else {
                perp = perp.normalize();
            }

            float w0 = 0.022f * f0;
            float w1 = 0.022f * f1;
            int a0 = MathHelper.clamp((int) (210 * globalFade * f0 * f0), 0, 255);
            int a1 = MathHelper.clamp((int) (235 * globalFade * f1 * f1), 0, 255);

            float x0a = (float) (p0.x - perp.x * w0), y0a = (float) (p0.y - perp.y * w0), z0a = (float) p0.z;
            float x0b = (float) (p0.x + perp.x * w0), y0b = (float) (p0.y + perp.y * w0), z0b = (float) p0.z;
            float x1b = (float) (p1.x + perp.x * w1), y1b = (float) (p1.y + perp.y * w1), z1b = (float) p1.z;
            float x1a = (float) (p1.x - perp.x * w1), y1a = (float) (p1.y - perp.y * w1), z1a = (float) p1.z;

            vc.vertex(entry, x0a, y0a, z0a).color(220, 250, 255, a0).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, 1f);
            vc.vertex(entry, x0b, y0b, z0b).color(220, 250, 255, a0).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, 1f);
            vc.vertex(entry, x1b, y1b, z1b).color(255, 255, 255, a1).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, 1f);
            vc.vertex(entry, x1a, y1a, z1a).color(255, 255, 255, a1).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, 1f);

            vc.vertex(entry, x1a, y1a, z1a).color(255, 255, 255, a1).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, -1f);
            vc.vertex(entry, x1b, y1b, z1b).color(255, 255, 255, a1).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, -1f);
            vc.vertex(entry, x0b, y0b, z0b).color(220, 250, 255, a0).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, -1f);
            vc.vertex(entry, x0a, y0a, z0a).color(220, 250, 255, a0).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, -1f);
        }
    }

    private void renderPhantomSword(
            ItemStack stack,
            GuardSwordEntity entity,
            MatrixStack matrices,
            VertexConsumerProvider vertexConsumers,
            float zTiltDeg,
            float xLeanDeg,
            float scale,
            float r, float g, float b, float alpha
    ) {
        BakedModel model = this.itemRenderer.getModel(stack, entity.getWorld(), null, entity.getId());
        VertexConsumer vc = vertexConsumers.getBuffer(
                RenderLayer.getEntityTranslucent(SpriteAtlasTexture.BLOCK_ATLAS_TEXTURE, false)
        );
        Random random = Random.create();

        matrices.push();
        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(xLeanDeg));
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(zTiltDeg));
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(-45.0f));
        matrices.scale(scale, scale, scale);
        matrices.translate(-0.5f, -0.5f, -0.5f);

        MatrixStack.Entry entry = matrices.peek();
        for (Direction dir : Direction.values()) {
            random.setSeed(42L);
            for (BakedQuad quad : model.getQuads(null, dir, random)) {
                vc.quad(entry, quad, r, g, b, alpha, FULLBRIGHT, OverlayTexture.DEFAULT_UV);
            }
        }
        random.setSeed(42L);
        for (BakedQuad quad : model.getQuads(null, null, random)) {
            vc.quad(entry, quad, r, g, b, alpha, FULLBRIGHT, OverlayTexture.DEFAULT_UV);
        }
        matrices.pop();
    }

    @Override
    public Identifier getTexture(GuardSwordEntity entity) {
        return SpriteAtlasTexture.BLOCK_ATLAS_TEXTURE;
    }
}

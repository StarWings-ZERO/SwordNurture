package com.starwings.swordnurture.client.render;

import com.starwings.swordnurture.entity.FlyingSwordEntity;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.render.item.ItemRenderer;
import net.minecraft.client.render.model.json.ModelTransformationMode;
import net.minecraft.client.texture.SpriteAtlasTexture;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.List;

/**
 * 飞剑实体渲染器：使用真实物品 3D 模型（{@link ModelTransformationMode#FIXED}）平稳沿速度方向破空飞行（不旋转），
 * 并在剑尾绘制渐隐发光白线作为御剑飞行轨迹。
 */
public class FlyingSwordEntityRenderer extends EntityRenderer<FlyingSwordEntity> {
    private static final Identifier WHITE_TEX = Identifier.ofVanilla("textures/misc/white.png");
    private static final int FULLBRIGHT = 0x00F000F0;

    private final ItemRenderer itemRenderer;

    public FlyingSwordEntityRenderer(EntityRendererFactory.Context context) {
        super(context);
        this.itemRenderer = context.getItemRenderer();
    }

    @Override
    public void render(
            FlyingSwordEntity entity,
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

        double lerpedX = MathHelper.lerp(tickDelta, entity.prevX, entity.getX());
        double lerpedY = MathHelper.lerp(tickDelta, entity.prevY, entity.getY());
        double lerpedZ = MathHelper.lerp(tickDelta, entity.prevZ, entity.getZ());
        Vec3d lerpedEntityPos = new Vec3d(lerpedX, lerpedY, lerpedZ);

        // 1. 渲染白色飞行轨迹线
        renderWhiteTrail(entity, lerpedEntityPos, matrices, vertexConsumers);

        // 2. 渲染不旋转的真实 3D 飞剑模型
        Vec3d vel = entity.getVelocity();
        if (vel.lengthSquared() < 1.0e-5) {
            vel = new Vec3d(1.0, 0.0, 0.0);
        }

        double horiz = Math.sqrt(vel.x * vel.x + vel.z * vel.z);
        float yawDeg = (float) (Math.atan2(vel.z, vel.x) * MathHelper.DEGREES_PER_RADIAN);
        float pitchDeg = (float) (Math.atan2(vel.y, horiz) * MathHelper.DEGREES_PER_RADIAN);

        matrices.push();
        matrices.translate(0.0, 0.25, 0.0);

        // 在 ModelTransformationMode.FIXED 下，剑尖初始指向 (-1, +1)（+135°）。
        // 绕 Z 轴 -135° 让剑尖正对 +X，随后直接按俯仰与偏航对准速度方向，飞行途中不做自旋。
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-yawDeg));
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(pitchDeg));
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(-135.0f));

        matrices.scale(1.45f, 1.45f, 1.45f);

        this.itemRenderer.renderItem(
                stack,
                ModelTransformationMode.FIXED,
                FULLBRIGHT,
                OverlayTexture.DEFAULT_UV,
                matrices,
                vertexConsumers,
                entity.getWorld(),
                entity.getId()
        );

        matrices.pop();
        super.render(entity, yaw, tickDelta, matrices, vertexConsumers, light);
    }

    private void renderWhiteTrail(
            FlyingSwordEntity entity,
            Vec3d lerpedEntityPos,
            MatrixStack matrices,
            VertexConsumerProvider vertexConsumers
    ) {
        List<Vec3d> recorded = entity.getClientTrailPoints();
        List<Vec3d> points = new ArrayList<>(recorded.size() + 1);
        points.addAll(recorded);

        Vec3d headWorld = lerpedEntityPos.add(0.0, 0.25, 0.0);
        if (points.isEmpty() || points.get(points.size() - 1).squaredDistanceTo(headWorld) > 1.0e-4) {
            points.add(headWorld);
        }
        if (points.size() < 2) {
            return;
        }

        VertexConsumer vc = vertexConsumers.getBuffer(RenderLayer.getEntityTranslucent(WHITE_TEX, false));
        MatrixStack.Entry entry = matrices.peek();

        int count = points.size();
        for (int i = 0; i < count - 1; i++) {
            Vec3d p0 = points.get(i).subtract(lerpedEntityPos);
            Vec3d p1 = points.get(i + 1).subtract(lerpedEntityPos);
            Vec3d seg = p1.subtract(p0);
            if (seg.lengthSquared() < 1.0e-6) {
                continue;
            }
            Vec3d dir = seg.normalize();

            float t0 = (float) i / (count - 1);
            float t1 = (float) (i + 1) / (count - 1);

            float w0 = 0.022f * t0;
            float w1 = 0.022f * t1;
            int a0 = MathHelper.clamp((int) (210 * t0 * t0), 0, 255);
            int a1 = MathHelper.clamp((int) (235 * t1 * t1), 0, 255);

            Vec3d ref = Math.abs(dir.y) < 0.9 ? new Vec3d(0.0, 1.0, 0.0) : new Vec3d(1.0, 0.0, 0.0);
            Vec3d right = dir.crossProduct(ref).normalize();
            Vec3d up = right.crossProduct(dir).normalize();

            emitDoubleSidedRibbon(vc, entry, p0, p1, right, w0, w1, a0, a1);
            emitDoubleSidedRibbon(vc, entry, p0, p1, up, w0, w1, a0, a1);
        }
    }

    private void emitDoubleSidedRibbon(
            VertexConsumer vc,
            MatrixStack.Entry entry,
            Vec3d p0,
            Vec3d p1,
            Vec3d axis,
            float w0,
            float w1,
            int a0,
            int a1
    ) {
        float x0a = (float) (p0.x - axis.x * w0), y0a = (float) (p0.y - axis.y * w0), z0a = (float) (p0.z - axis.z * w0);
        float x0b = (float) (p0.x + axis.x * w0), y0b = (float) (p0.y + axis.y * w0), z0b = (float) (p0.z + axis.z * w0);
        float x1b = (float) (p1.x + axis.x * w1), y1b = (float) (p1.y + axis.y * w1), z1b = (float) (p1.z + axis.z * w1);
        float x1a = (float) (p1.x - axis.x * w1), y1a = (float) (p1.y - axis.y * w1), z1a = (float) (p1.z - axis.z * w1);

        // 正面
        vc.vertex(entry, x0a, y0a, z0a).color(255, 255, 255, a0).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
        vc.vertex(entry, x0b, y0b, z0b).color(255, 255, 255, a0).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
        vc.vertex(entry, x1b, y1b, z1b).color(255, 255, 255, a1).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
        vc.vertex(entry, x1a, y1a, z1a).color(255, 255, 255, a1).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);

        // 背面（保证任意视角均可见）
        vc.vertex(entry, x1a, y1a, z1a).color(255, 255, 255, a1).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, -1f, 0f);
        vc.vertex(entry, x1b, y1b, z1b).color(255, 255, 255, a1).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, -1f, 0f);
        vc.vertex(entry, x0b, y0b, z0b).color(255, 255, 255, a0).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, -1f, 0f);
        vc.vertex(entry, x0a, y0a, z0a).color(255, 255, 255, a0).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, -1f, 0f);
    }

    @Override
    public Identifier getTexture(FlyingSwordEntity entity) {
        return SpriteAtlasTexture.BLOCK_ATLAS_TEXTURE;
    }
}

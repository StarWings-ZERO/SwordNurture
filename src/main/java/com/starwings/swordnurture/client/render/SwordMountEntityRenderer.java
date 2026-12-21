package com.starwings.swordnurture.client.render;

import com.starwings.swordnurture.entity.SwordMountEntity;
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
 * 御剑骑乘飞剑渲染器：
 * - 剑身平铺于脚下，剑尖朝向飞行朝向，伴随俯仰与转弯压弯倾斜。
 * - 从 3D 剑柄尾部精确生成尾流，长度、粗细、亮度及外层剑芒光晕全部随当前飞行速度连续平滑变化。
 */
public class SwordMountEntityRenderer extends EntityRenderer<SwordMountEntity> {
    private static final Identifier WHITE_TEX = Identifier.ofVanilla("textures/misc/white.png");
    private static final int FULLBRIGHT = 0x00F000F0;

    private final ItemRenderer itemRenderer;

    public SwordMountEntityRenderer(EntityRendererFactory.Context context) {
        super(context);
        this.itemRenderer = context.getItemRenderer();
    }

    @Override
    public void render(
            SwordMountEntity entity,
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

        // 1. 渲染随速度连续变化的剑尾尾流
        renderTrail(entity, lerpedEntityPos, tickDelta, matrices, vertexConsumers);

        // 2. 渲染脚下平放的 3D 飞剑模型
        float mountYaw = MathHelper.lerpAngleDegrees(tickDelta, entity.prevYaw, entity.getYaw());
        float pitch = entity.getBladePitch(tickDelta);
        float bankRoll = entity.getBankRoll(tickDelta);
        float hoverBob = MathHelper.sin((entity.age + tickDelta) * 0.14f) * 0.025f;

        matrices.push();
        matrices.translate(0.0, 0.06 + hoverBob, 0.0);

        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-mountYaw - 90.0f));
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(pitch));
        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(bankRoll));
        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(90.0f));
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(-135.0f));

        matrices.scale(1.55f, 1.55f, 1.55f);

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
        ElementVisualHelper.renderSwordElementAura(
                stack,
                ModelTransformationMode.FIXED,
                false,
                matrices,
                vertexConsumers,
                entity.getWorld(),
                entity.getId(),
                entity.getElementRevealProgress()
        );

        matrices.pop();
        super.render(entity, yaw, tickDelta, matrices, vertexConsumers, light);
    }

    private void renderTrail(
            SwordMountEntity entity,
            Vec3d lerpedEntityPos,
            float tickDelta,
            MatrixStack matrices,
            VertexConsumerProvider vertexConsumers
    ) {
        float speed = entity.getDisplaySpeed(tickDelta);
        // 静止悬空时隐去尾流，加速至高速疾驰（约 1.75 格/tick）逐步拉满长度与光晕
        float speedRatio = MathHelper.clamp((speed - 0.05f) / 1.70f, 0.0f, 1.0f);
        if (speedRatio <= 0.02f) {
            return;
        }

        int maxPoints = MathHelper.clamp(Math.round(MathHelper.lerp(speedRatio, 3.0f, 28.0f)), 2, 28);
        List<Vec3d> recorded = entity.getClientTrailPoints();
        int startIdx = Math.max(0, recorded.size() - maxPoints);
        List<Vec3d> points = new ArrayList<>(maxPoints + 1);
        for (int i = startIdx; i < recorded.size(); i++) {
            points.add(recorded.get(i));
        }

        Vec3d tailWorld = lerpedEntityPos.add(entity.getTailOffset(tickDelta));
        if (points.isEmpty() || points.get(points.size() - 1).squaredDistanceTo(tailWorld) > 1.0e-4) {
            points.add(tailWorld);
        }
        if (points.size() < 2) {
            return;
        }

        VertexConsumer vc = vertexConsumers.getBuffer(RenderLayer.getEntityTranslucent(WHITE_TEX, false));
        MatrixStack.Entry entry = matrices.peek();
        boolean fiery = entity.hasFieryResonance();

        float startFade = MathHelper.clamp(speedRatio / 0.18f, 0.0f, 1.0f);
        float coreMaxWidth = MathHelper.lerp(speedRatio, 0.008f, 0.034f);
        float coreMaxAlpha = MathHelper.lerp(speedRatio, 120.0f, 255.0f) * startFade;

        // 当速度越过巡航中段（speedRatio > 0.35），逐步绽放外层破空光晕带
        float auraFactor = MathHelper.clamp((speedRatio - 0.35f) / 0.65f, 0.0f, 1.0f);
        float auraMaxWidth = fiery
                ? MathHelper.lerp(auraFactor, 0.022f, 0.090f)
                : MathHelper.lerp(auraFactor, 0.020f, 0.072f);
        float auraMaxAlpha = (fiery ? 225.0f : 165.0f) * auraFactor;

        int coreR = fiery ? 255 : 255;
        int coreG = fiery ? (int) MathHelper.lerp(speedRatio, 155.0f, 245.0f) : 255;
        int coreB = fiery ? (int) MathHelper.lerp(speedRatio, 55.0f, 170.0f) : 255;

        int auraR = fiery ? 255 : 165;
        int auraG = fiery ? 65 : 230;
        int auraB = fiery ? 15 : 255;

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

            Vec3d ref = Math.abs(dir.y) < 0.9 ? new Vec3d(0.0, 1.0, 0.0) : new Vec3d(1.0, 0.0, 0.0);
            Vec3d right = dir.crossProduct(ref).normalize();
            Vec3d up = right.crossProduct(dir).normalize();

            if (auraFactor > 0.02f) {
                float ow0 = auraMaxWidth * t0;
                float ow1 = auraMaxWidth * t1;
                int oa0 = MathHelper.clamp((int) (auraMaxAlpha * t0 * t0), 0, 255);
                int oa1 = MathHelper.clamp((int) (auraMaxAlpha * t1 * t1), 0, 255);
                emitDoubleSidedRibbon(vc, entry, p0, p1, right, ow0, ow1, auraR, auraG, auraB, oa0, oa1);
                emitDoubleSidedRibbon(vc, entry, p0, p1, up, ow0, ow1, auraR, auraG, auraB, oa0, oa1);
            }

            float iw0 = coreMaxWidth * t0;
            float iw1 = coreMaxWidth * t1;
            int ia0 = MathHelper.clamp((int) (coreMaxAlpha * t0 * t0), 0, 255);
            int ia1 = MathHelper.clamp((int) (coreMaxAlpha * t1 * t1), 0, 255);
            emitDoubleSidedRibbon(vc, entry, p0, p1, right, iw0, iw1, coreR, coreG, coreB, ia0, ia1);
            emitDoubleSidedRibbon(vc, entry, p0, p1, up, iw0, iw1, coreR, coreG, coreB, ia0, ia1);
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
            int r, int g, int b,
            int a0, int a1
    ) {
        float x0a = (float) (p0.x - axis.x * w0), y0a = (float) (p0.y - axis.y * w0), z0a = (float) (p0.z - axis.z * w0);
        float x0b = (float) (p0.x + axis.x * w0), y0b = (float) (p0.y + axis.y * w0), z0b = (float) (p0.z + axis.z * w0);
        float x1b = (float) (p1.x + axis.x * w1), y1b = (float) (p1.y + axis.y * w1), z1b = (float) (p1.z + axis.z * w1);
        float x1a = (float) (p1.x - axis.x * w1), y1a = (float) (p1.y - axis.y * w1), z1a = (float) (p1.z - axis.z * w1);

        vc.vertex(entry, x0a, y0a, z0a).color(r, g, b, a0).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
        vc.vertex(entry, x0b, y0b, z0b).color(r, g, b, a0).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
        vc.vertex(entry, x1b, y1b, z1b).color(r, g, b, a1).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
        vc.vertex(entry, x1a, y1a, z1a).color(r, g, b, a1).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);

        vc.vertex(entry, x1a, y1a, z1a).color(r, g, b, a1).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, -1f, 0f);
        vc.vertex(entry, x1b, y1b, z1b).color(r, g, b, a1).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, -1f, 0f);
        vc.vertex(entry, x0b, y0b, z0b).color(r, g, b, a0).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, -1f, 0f);
        vc.vertex(entry, x0a, y0a, z0a).color(r, g, b, a0).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, -1f, 0f);
    }

    @Override
    public Identifier getTexture(SwordMountEntity entity) {
        return SpriteAtlasTexture.BLOCK_ATLAS_TEXTURE;
    }
}

package com.starwings.swordnurture.client.render;

import com.starwings.swordnurture.block.SwordForgeBlock;
import com.starwings.swordnurture.block.entity.SwordForgeBlockEntity;
import net.minecraft.block.BlockState;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.block.entity.BlockEntityRenderer;
import net.minecraft.client.render.block.entity.BlockEntityRendererFactory;
import net.minecraft.client.render.item.ItemRenderer;
import net.minecraft.client.render.model.json.ModelTransformationMode;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.world.World;

/**
 * 「铸剑炉」方块实体渲染器：炉口上方横悬本命剑受地火淬炼，重铸期双剑高速旋融。
 */
public class SwordForgeBlockEntityRenderer implements BlockEntityRenderer<SwordForgeBlockEntity> {
    private final ItemRenderer itemRenderer;

    public SwordForgeBlockEntityRenderer(BlockEntityRendererFactory.Context context) {
        this.itemRenderer = context.getItemRenderer();
    }

    @Override
    public void render(SwordForgeBlockEntity entity, float tickDelta, MatrixStack matrices,
                       VertexConsumerProvider vertexConsumers, int light, int overlay) {
        ItemStack sword = entity.getDisplaySword();
        if (sword.isEmpty()) {
            return;
        }
        World world = entity.getWorld();
        float time = world != null ? (world.getTime() + tickDelta) : 0f;
        int maxLight = LightmapTextureManager.MAX_LIGHT_COORDINATE;

        BlockState state = entity.getCachedState();
        Direction facing = state.contains(SwordForgeBlock.FACING) ? state.get(SwordForgeBlock.FACING) : Direction.NORTH;
        float facingYaw = switch (facing) {
            case EAST -> -90f;
            case SOUTH -> 180f;
            case WEST -> 90f;
            default -> 0f;
        };

        boolean forging = entity.isForging();
        float prog = forging ? entity.getForgeProgress(tickDelta) : 0f;
        float bob = 0.04f * MathHelper.sin(time * 0.12f);

        matrices.push();
        matrices.translate(0.5, (forging ? 1.12 + prog * 0.25 : 1.04) + bob, 0.5);
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(forging ? (time * 14f) % 360f : facingYaw));
        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(90f));
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(45f));
        matrices.scale(0.76f, 0.76f, 0.76f);
        this.itemRenderer.renderItem(sword, ModelTransformationMode.FIXED, maxLight, OverlayTexture.DEFAULT_UV,
                matrices, vertexConsumers, world, (int) entity.getPos().asLong());
        matrices.pop();

        // 重铸期间：目标新剑环绕炉口加速旋拢融合
        ItemStack target = entity.getTargetSword();
        if (forging && !target.isEmpty()) {
            float gather = 1.0f - prog * prog;
            float angle = time * 0.45f;
            float ox = MathHelper.cos(angle) * 0.52f * gather;
            float oz = MathHelper.sin(angle) * 0.52f * gather;
            float scale = MathHelper.lerp(prog * prog, 0.58f, 0.12f);

            matrices.push();
            matrices.translate(0.5 + ox, 1.15 + prog * 0.22, 0.5 + oz);
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees((float) Math.toDegrees(-angle)));
            matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(-45f));
            matrices.scale(scale, scale, scale);
            this.itemRenderer.renderItem(target, ModelTransformationMode.FIXED, maxLight, OverlayTexture.DEFAULT_UV,
                    matrices, vertexConsumers, world, (int) entity.getPos().asLong() + 17);
            matrices.pop();
        }
    }
}

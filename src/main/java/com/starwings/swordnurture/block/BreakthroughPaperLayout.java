package com.starwings.swordnurture.block;

import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

public class BreakthroughPaperLayout {
    // 相对剑坛中心 (0.5, 0, 0.5) 的本地坐标 (北向视角下：左、中、右)
    public static final float[][] LOCAL_OFFSETS = {
            { 0.85f, 1.30f, -0.22f}, // 0: 左侧金纸
            { 0.00f, 1.48f, -0.32f}, // 1: 中间金纸
            {-0.85f, 1.30f, -0.22f}  // 2: 右侧金纸
    };

    public static final float[] LOCAL_YAWS = { 20f, 0f, -20f };

    public static float getFacingYaw(Direction facing) {
        return switch (facing) {
            case NORTH -> 0f;
            case EAST -> -90f;
            case SOUTH -> 180f;
            case WEST -> 90f;
            default -> 0f;
        };
    }

    // 相对悟剑碑中心 (0.5, 0, 0.5) 的本地坐标 (北向视角下：左、中、右)
    public static final float[][] STELE_OFFSETS = {
            { 0.78f, 1.90f, -0.56f}, // 0: 左侧金纸
            { 0.00f, 2.08f, -0.44f}, // 1: 中间金纸
            {-0.78f, 1.90f, -0.56f}  // 2: 右侧金纸
    };

    public static final float[] STELE_YAWS = { 18f, 0f, -18f };

    public static Vec3d getPaperWorldCenter(BlockPos altarPos, Direction facing, int index, float time) {
        return getLocalPaperWorldCenter(altarPos, facing, LOCAL_OFFSETS, index, time);
    }

    public static Vec3d getStelePaperWorldCenter(BlockPos stelePos, Direction facing, int index, float time) {
        return getLocalPaperWorldCenter(stelePos, facing, STELE_OFFSETS, index, time);
    }

    private static Vec3d getLocalPaperWorldCenter(BlockPos pos, Direction facing, float[][] offsets, int index, float time) {
        float ox = offsets[index][0];
        float oy = offsets[index][1] + 0.04f * MathHelper.sin(time * 0.08f + index * 1.8f);
        float oz = offsets[index][2];

        float rad = getFacingYaw(facing) * MathHelper.RADIANS_PER_DEGREE;
        float cos = MathHelper.cos(rad);
        float sin = MathHelper.sin(rad);

        double wx = pos.getX() + 0.5 + (ox * cos + oz * sin);
        double wy = pos.getY() + oy;
        double wz = pos.getZ() + 0.5 + (-ox * sin + oz * cos);
        return new Vec3d(wx, wy, wz);
    }
}
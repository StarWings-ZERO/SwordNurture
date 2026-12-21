package com.starwings.swordnurture.combat;

import net.minecraft.block.BlockState;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.List;

/**
 * 「瞬身斩」贴地路径求解器（客户端预览与服务端实放共用，确保预测落点与实际轨迹完全一致）：
 * <ul>
 *     <li>仅沿水平准星方向贴地推进，不可浮空；</li>
 *     <li>遇地上突起或凹陷（最高/最深 3 格台阶/坑洼）时紧贴地表高度起伏延伸；</li>
 *     <li>遇陡壁或深渊时提前截断，同时不被不足 1 格高的低矮方块误阻挡。</li>
 * </ul>
 */
public final class SpacePathHelper {
    private static final double STEP_SIZE = 0.25;
    private static final double MAX_STEP_UP = 3.15;
    private static final double MAX_DROP_DOWN = 3.15;

    private SpacePathHelper() {
    }

    public static double getFlashSlashRange(int realm) {
        return Math.min(18.75, 12.75 + realm * 0.975);
    }

    /**
     * 从起点起计算贴合地面轮廓的突进轨迹点；若当前悬空过深（下方 2.2 格内无落脚地面）则返回空列表。
     */
    public static List<Vec3d> computeGroundDashPath(
            World world,
            Entity mover,
            Vec3d startPos,
            float yawDeg,
            double maxDist
    ) {
        List<Vec3d> path = new ArrayList<>();
        if (world == null || mover == null) {
            return path;
        }

        double startGroundY = findStandableY(world, mover, startPos.x, startPos.y, startPos.z, 1.35, 2.2);
        if (Double.isNaN(startGroundY)) {
            if (mover.isOnGround()) {
                startGroundY = startPos.y;
            } else {
                return path;
            }
        }

        float yawRad = yawDeg * MathHelper.RADIANS_PER_DEGREE;
        Vec3d horizDir = new Vec3d(-MathHelper.sin(yawRad), 0.0, MathHelper.cos(yawRad));
        if (horizDir.lengthSquared() < 1.0e-6) {
            return path;
        }
        horizDir = horizDir.normalize();

        Vec3d first = new Vec3d(startPos.x, startGroundY, startPos.z);
        path.add(first);

        double curX = first.x;
        double curY = first.y;
        double curZ = first.z;

        int steps = Math.max(1, (int) Math.floor(maxDist / STEP_SIZE));
        for (int i = 1; i <= steps; i++) {
            double nextX = first.x + horizDir.x * (i * STEP_SIZE);
            double nextZ = first.z + horizDir.z * (i * STEP_SIZE);

            double nextY = findStandableY(world, mover, nextX, curY, nextZ, MAX_STEP_UP, MAX_DROP_DOWN);
            if (Double.isNaN(nextY)) {
                break;
            }
            curX = nextX;
            curY = nextY;
            curZ = nextZ;
            path.add(new Vec3d(curX, curY, curZ));
        }

        while (path.size() >= 2) {
            Vec3d last = path.get(path.size() - 1);
            if (isFullBodyStandable(world, mover, last.x, last.y, last.z)) {
                break;
            }
            path.remove(path.size() - 1);
        }

        if (path.size() < 2) {
            path.clear();
        }
        return path;
    }

    private static boolean isFullBodyStandable(World world, Entity mover, double x, double footY, double z) {
        // 下半身抬高至 0.55 格以上，防止脚边半砖、地毯、活板门等不足 1 格高方块误截断终点
        double hw = Math.min(0.24, mover.getWidth() * 0.38);
        double h = Math.max(1.60, mover.getHeight());
        Box upperBox = new Box(
                x - hw, footY + 0.55, z - hw,
                x + hw, footY + h, z + hw
        );
        return world.isSpaceEmpty(mover, upperBox);
    }

    /**
     * 按归一化进度 {@code t in [0, 1]} 沿着折线轨迹做弧长线性插值。
     */
    public static Vec3d samplePath(List<Vec3d> path, float t) {
        if (path == null || path.isEmpty()) {
            return Vec3d.ZERO;
        }
        if (path.size() == 1 || t <= 0.0f) {
            return path.get(0);
        }
        if (t >= 1.0f) {
            return path.get(path.size() - 1);
        }
        double scaled = MathHelper.clamp(t, 0.0f, 1.0f) * (path.size() - 1);
        int idx = Math.min(path.size() - 2, (int) Math.floor(scaled));
        double local = scaled - idx;
        return path.get(idx).lerp(path.get(idx + 1), local);
    }

    /**
     * 在 {@code (x, z)} 垂直柱范围内寻找贴近 {@code refY} 的可站立地面高度；不可站立或悬空返回 {@code Double.NaN}。
     */
    public static double findStandableY(
            World world,
            Entity mover,
            double x,
            double refY,
            double z,
            double maxUp,
            double maxDown
    ) {
        int bx = MathHelper.floor(x);
        int bz = MathHelper.floor(z);
        int topCheck = MathHelper.floor(refY + maxUp);
        int bottomCheck = MathHelper.floor(refY - maxDown);

        BlockPos.Mutable pos = new BlockPos.Mutable();
        double bestY = Double.NaN;
        double bestCost = Double.MAX_VALUE;

        for (int y = topCheck; y >= bottomCheck; y--) {
            pos.set(bx, y, bz);
            BlockState state = world.getBlockState(pos);
            if (!state.getFluidState().isEmpty() && state.getCollisionShape(world, pos).isEmpty()) {
                continue;
            }
            VoxelShape shape = state.getCollisionShape(world, pos);
            if (shape.isEmpty()) {
                continue;
            }
            double topY = y + shape.getMax(Direction.Axis.Y);
            double dy = topY - refY;
            if (dy > maxUp + 0.05 || dy < -maxDown - 0.05) {
                continue;
            }
            if (!isSpaceStandable(world, mover, x, topY, z)) {
                continue;
            }
            // 优先选距离 refY 最近的地面，同级优先贴合向上突起（防止穿过台阶下层空腔）
            double cost = Math.abs(dy) - (dy >= 0.0 ? 0.05 : 0.0);
            if (cost < bestCost) {
                bestCost = cost;
                bestY = topY;
            }
        }
        return bestY;
    }

    /**
     * 供地面范围矩形顶点查询精确地表顶面高度；若下方为空洞则返回 {@code Double.NaN}。
     */
    public static double findSurfaceHeightNear(World world, double x, double refY, double z, double maxUp, double maxDown) {
        int bx = MathHelper.floor(x);
        int bz = MathHelper.floor(z);
        int topCheck = MathHelper.floor(refY + maxUp);
        int bottomCheck = MathHelper.floor(refY - maxDown);

        BlockPos.Mutable pos = new BlockPos.Mutable();
        BlockPos.Mutable above = new BlockPos.Mutable();
        double bestY = Double.NaN;
        double bestCost = Double.MAX_VALUE;

        for (int y = topCheck; y >= bottomCheck; y--) {
            pos.set(bx, y, bz);
            BlockState state = world.getBlockState(pos);
            VoxelShape shape = state.getCollisionShape(world, pos);
            if (shape.isEmpty()) {
                continue;
            }
            above.set(bx, y + 1, bz);
            if (world.getBlockState(above).isOpaqueFullCube(world, above)) {
                continue;
            }
            double topY = y + shape.getMax(Direction.Axis.Y);
            double dy = topY - refY;
            if (dy > maxUp + 0.1 || dy < -maxDown - 0.1) {
                continue;
            }
            double cost = Math.abs(dy);
            if (cost < bestCost) {
                bestCost = cost;
                bestY = topY;
            }
        }
        return bestY;
    }

    private static boolean isSpaceStandable(World world, Entity mover, double x, double footY, double z) {
        // 将探测盒居中于当前方格中心 (bx+0.5, bz+0.5)，彻底避免紧贴相邻方格的半砖/箱子/活板门等低矮方块时误触阻挡
        double cx = MathHelper.floor(x) + 0.5;
        double cz = MathHelper.floor(z) + 0.5;
        double hw = 0.18;
        double h = Math.max(1.55, mover.getHeight());
        Box box = new Box(
                cx - hw, footY + 0.04, cz - hw,
                cx + hw, footY + h, cz + hw
        );
        return world.isSpaceEmpty(mover, box);
    }
}

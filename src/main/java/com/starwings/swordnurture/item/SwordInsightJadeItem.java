package com.starwings.swordnurture.item;

import com.starwings.swordnurture.state.SwordSteleIndexState;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;
import net.minecraft.util.TypedActionResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

/**
 * 「悟剑玉」：对悟剑碑右键开启悟道三选一；野外直接右键空气可感应 600 格内最近的「悟剑碑」方位（不消耗）。
 */
public class SwordInsightJadeItem extends TooltipItem {
    private static final double SENSE_RADIUS = 600.0;

    public SwordInsightJadeItem(Settings settings) {
        super(settings,
                "悟剑碑 · 空槽悟道玉",
                Formatting.GOLD,
                "对悟剑碑右键悟道；野外右键可感应附近悟剑碑方位");
    }

    @Override
    public TypedActionResult<ItemStack> use(World world, PlayerEntity user, Hand hand) {
        ItemStack stack = user.getStackInHand(hand);
        if (!world.isClient && world instanceof ServerWorld serverWorld) {
            user.getItemCooldownManager().set(this, 60);
            SwordSteleIndexState index = SwordSteleIndexState.get(serverWorld.getServer());
            BlockPos nearest = index.findNearest(serverWorld.getRegistryKey(), user.getBlockPos(), SENSE_RADIUS);

            if (nearest == null) {
                world.playSound(null, user.getBlockPos(), SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.7f, 0.75f);
                user.sendMessage(Text.literal("悟剑玉沉寂无声：方圆 600 格内未感应到悟剑碑，不妨向更远方云游探索。").formatted(Formatting.GRAY), true);
            } else {
                Vec3d start = user.getEyePos().subtract(0, 0.35, 0);
                Vec3d target = Vec3d.ofCenter(nearest);
                Vec3d dir = target.subtract(start).normalize();
                int dist = (int) Math.round(Math.sqrt(user.getBlockPos().getSquaredDistance(nearest)));

                for (int step = 1; step <= 14; step++) {
                    double d = 0.8 + step * 0.65;
                    double px = start.x + dir.x * d;
                    double py = start.y + dir.y * d + Math.sin(step * 0.45) * 0.12;
                    double pz = start.z + dir.z * d;
                    serverWorld.spawnParticles(ParticleTypes.SOUL_FIRE_FLAME, px, py, pz, 1, 0.03, 0.03, 0.03, 0.005);
                    if (step % 2 == 0) {
                        serverWorld.spawnParticles(ParticleTypes.END_ROD, px, py, pz, 1, 0.02, 0.02, 0.02, 0.005);
                    }
                }
                world.playSound(null, user.getBlockPos(), SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 1.0f, 1.35f);
                String compass = formatCompass(nearest.getX() - user.getBlockX(), nearest.getZ() - user.getBlockZ());
                user.sendMessage(
                        Text.literal("悟剑玉微颤：" + compass + "方向约 " + dist + " 格处隐有古碑剑意共鸣！")
                                .formatted(Formatting.AQUA),
                        true
                );
            }
        }
        return TypedActionResult.success(stack, world.isClient());
    }

    private static String formatCompass(int dx, int dz) {
        if (Math.abs(dx) < 8 && Math.abs(dz) < 8) {
            return "近在咫尺";
        }
        double angle = Math.toDegrees(Math.atan2(dz, dx));
        if (angle >= -22.5 && angle < 22.5) return "正东";
        if (angle >= 22.5 && angle < 67.5) return "东南";
        if (angle >= 67.5 && angle < 112.5) return "正南";
        if (angle >= 112.5 && angle < 157.5) return "西南";
        if (angle >= 157.5 || angle < -157.5) return "正西";
        if (angle >= -157.5 && angle < -112.5) return "西北";
        if (angle >= -112.5 && angle < -67.5) return "正北";
        return "东北";
    }
}

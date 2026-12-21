package com.starwings.swordnurture.combat;

import com.starwings.swordnurture.component.SwordArt;
import com.starwings.swordnurture.component.SwordNurtureData;
import com.starwings.swordnurture.entity.SwordMountEntity;
import com.starwings.swordnurture.network.CloudTiltSwordPayload;
import com.starwings.swordnurture.registry.ModComponents;
import com.starwings.swordnurture.registry.ModSounds;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.RegistryKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Heightmap;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 天地奇遇系四阶仙品「云剑·天倾」（{@code cloud_tilt_sword}）服务端管理器：
 * <ul>
 *     <li>引九霄云海凝聚百丈蓬松巨剑从天际轰然劈落，<b>绝不破坏任何方块</b>；</li>
 *     <li>剑锋触地后化作 150 格翻涌云浪席卷天地，随云浪推进波次灭杀 <b>120 格半径（直径 240 格）</b>内
 *     除剑主外的一切存活生物（众生平等，仅豁免创造/旁观模式玩家与盔甲架）。</li>
 * </ul>
 */
public final class CloudTiltSwordManager {
    public static final float KILL_RADIUS = 150.0f;
    public static final float VISUAL_WAVE_RADIUS = 185.0f;

    public static final int GATHER_TICKS = 52;       // 2.6 秒：云霄聚剑
    public static final int CLEAVE_TICKS = 32;       // 1.6 秒：0° -> -135° 贯地竖劈全流程
    public static final int IMPACT_TICK = 66;        // 3.3 秒：剑锋贯入大地瞬间触发云浪
    public static final int WAVE_SPREAD_TICKS = 52;  // 2.6 秒：云浪席卷 0 -> 150 格
    public static final int TOTAL_TICKS = IMPACT_TICK + WAVE_SPREAD_TICKS + 24;

    private static final float BASE_DAMAGE = 320.0f;
    private static final float MAX_HP_BONUS_RATIO = 0.30f;

    private static final int SPIRIT_COST = 400;
    private static final int COOLDOWN_TICKS = 1200; // 60 秒

    private static final Map<UUID, Long> COOLDOWN_UNTIL = new HashMap<>();
    private static final List<ActiveCleave> ACTIVE = new ArrayList<>();
    private static long serverTicks = 0L;

    private CloudTiltSwordManager() {
    }

    public static void register() {
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) ->
                COOLDOWN_UNTIL.remove(handler.player.getUuid()));
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            COOLDOWN_UNTIL.clear();
            ACTIVE.clear();
            serverTicks = 0L;
        });
        ServerTickEvents.END_SERVER_TICK.register(CloudTiltSwordManager::onServerTick);
    }

    public static void triggerCloudTiltSword(ServerPlayerEntity player) {
        SwordHolder holder = findSwordForArt(player, SwordArt.CLOUD_TILT_SWORD.getId());
        if (holder == null) {
            player.sendMessage(Text.literal("未持有领悟「云剑·天倾」的本命剑！").formatted(Formatting.GRAY), true);
            return;
        }
        if (holder.data.isSpiritOverdrafted()) {
            player.sendMessage(Text.literal("本命剑灵力透支中，无法引动九霄云剑！").formatted(Formatting.RED), true);
            return;
        }
        long cdUntil = COOLDOWN_UNTIL.getOrDefault(player.getUuid(), 0L);
        if (serverTicks < cdUntil) {
            long sec = Math.max(1L, (cdUntil - serverTicks + 19) / 20);
            player.sendMessage(Text.literal("「云剑·天倾」天地灵气未复（冷却剩余 " + sec + " 秒）").formatted(Formatting.GRAY), true);
            return;
        }
        int curSpirit = holder.data.spiritEnergy();
        if (curSpirit <= 0) {
            player.sendMessage(Text.literal("剑内灵力枯竭，无法引动「云剑·天倾」！").formatted(Formatting.RED), true);
            return;
        }

        // 消耗 400 灵力；若不足 400 则倾尽余灵并进入 10 秒透支
        if (curSpirit >= SPIRIT_COST) {
            holder.updateData(player, holder.data.withAddedSpiritEnergy(-SPIRIT_COST));
        } else {
            holder.updateData(player, holder.data.withSpiritOverdraft(10_000L));
        }
        COOLDOWN_UNTIL.put(player.getUuid(), serverTicks + COOLDOWN_TICKS);

        ServerWorld world = player.getServerWorld();
        float yaw = player.getYaw();
        Vec3d forward = Vec3d.fromPolar(0.0f, yaw).normalize();
        Vec3d origin = player.getPos();

        // 计算前方约 42 格处的云剑贯地中心，贴合地表高度（配合 380 格巨剑低空 135° 贯地竖劈）
        double targetX = origin.x + forward.x * 42.0;
        double targetZ = origin.z + forward.z * 42.0;
        int surfaceY = world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, MathHelper.floor(targetX), MathHelper.floor(targetZ));
        double targetY = Math.abs(surfaceY - origin.y) <= 45.0 ? surfaceY : origin.y;
        Vec3d impact = new Vec3d(targetX, targetY, targetZ);

        ActiveCleave cleave = new ActiveCleave(
                player.getUuid(),
                world.getRegistryKey(),
                origin,
                impact,
                yaw,
                serverTicks
        );
        ACTIVE.add(cleave);

        // 广播给 320 格内的所有玩家（百丈巨剑远处同样蔚为壮观）
        CloudTiltSwordPayload payload = new CloudTiltSwordPayload(
                player.getId(),
                origin.x, origin.y, origin.z,
                impact.x, impact.y, impact.z,
                yaw,
                KILL_RADIUS,
                VISUAL_WAVE_RADIUS
        );
        for (ServerPlayerEntity viewer : world.getPlayers()) {
            if (viewer == player || viewer.squaredDistanceTo(impact) <= 420.0 * 420.0) {
                ServerPlayNetworking.send(viewer, payload);
            }
        }

        // 起手引云音效
        world.playSound(null, origin.x, origin.y, origin.z,
                SoundEvents.ENTITY_ENDER_DRAGON_FLAP, SoundCategory.PLAYERS, 1.4f, 0.52f);
        world.playSound(null, origin.x, origin.y, origin.z,
                ModSounds.MYRIAD_SUMMON_RING, SoundCategory.PLAYERS, 1.2f, 0.58f);

        player.sendMessage(
                Text.literal("「云剑·天倾」！九霄云海聚剑成形，天穹倾覆！").formatted(Formatting.WHITE, Formatting.BOLD),
                true
        );
    }

    private static void onServerTick(MinecraftServer server) {
        serverTicks++;
        if (ACTIVE.isEmpty()) {
            return;
        }
        Iterator<ActiveCleave> it = ACTIVE.iterator();
        while (it.hasNext()) {
            ActiveCleave cleave = it.next();
            int elapsed = (int) (serverTicks - cleave.startTick);
            if (elapsed > TOTAL_TICKS) {
                it.remove();
                continue;
            }
            ServerWorld world = server.getWorld(cleave.worldKey);
            if (world == null) {
                it.remove();
                continue;
            }
            ServerPlayerEntity caster = server.getPlayerManager().getPlayer(cleave.casterUuid);

            // 阶段音效节奏
            if (elapsed == 24) {
                world.playSound(null, cleave.impact.x, cleave.impact.y + 30.0, cleave.impact.z,
                        SoundEvents.ENTITY_LIGHTNING_BOLT_THUNDER, SoundCategory.WEATHER, 2.2f, 0.55f);
            } else if (elapsed == GATHER_TICKS + 4) {
                // 天倾开始加速劈落：巨风呼啸
                world.playSound(null, cleave.impact.x, cleave.impact.y + 20.0, cleave.impact.z,
                        ModSounds.MYRIAD_GIANT_SWEEP, SoundCategory.PLAYERS, 2.8f, 0.42f);
                world.playSound(null, cleave.impact.x, cleave.impact.y + 20.0, cleave.impact.z,
                        SoundEvents.ITEM_ELYTRA_FLYING, SoundCategory.PLAYERS, 2.0f, 0.55f);
            } else if (elapsed == IMPACT_TICK) {
                // 剑锋触地瞬间：天崩地裂的云爆轰鸣
                world.playSound(null, cleave.impact.x, cleave.impact.y, cleave.impact.z,
                        SoundEvents.ENTITY_LIGHTNING_BOLT_THUNDER, SoundCategory.WEATHER, 4.5f, 0.45f);
                world.playSound(null, cleave.impact.x, cleave.impact.y, cleave.impact.z,
                        SoundEvents.ENTITY_WARDEN_SONIC_BOOM, SoundCategory.PLAYERS, 3.2f, 0.48f);
                world.playSound(null, cleave.impact.x, cleave.impact.y, cleave.impact.z,
                        SoundEvents.ENTITY_GENERIC_EXPLODE.value(), SoundCategory.PLAYERS, 3.5f, 0.42f);
            }

            // 云浪扩散期：随气浪前锋同步扫荡灭杀 120 格半径内除剑主外一切生物（绝不破坏方块）
            if (elapsed >= IMPACT_TICK && elapsed <= IMPACT_TICK + WAVE_SPREAD_TICKS) {
                float waveT = (float) (elapsed - IMPACT_TICK) / WAVE_SPREAD_TICKS;
                // 与客户端滚涌云墙同款的缓出扩散曲线
                float ease = 1.0f - (1.0f - waveT) * (1.0f - waveT);
                double currentR = Math.max(6.0, ease * KILL_RADIUS);
                sweepKillWithinWave(world, caster, cleave, currentR);
            }
        }
    }

    private static void sweepKillWithinWave(
            ServerWorld world,
            ServerPlayerEntity caster,
            ActiveCleave cleave,
            double currentR
    ) {
        Vec3d c = cleave.impact;
        Box box = new Box(
                c.x - currentR, c.y - 48.0, c.z - currentR,
                c.x + currentR, c.y + 96.0, c.z + currentR
        );
        double rSq = currentR * currentR;
        List<LivingEntity> entities = world.getEntitiesByClass(
                LivingEntity.class,
                box,
                e -> {
                    if (!e.isAlive() || e instanceof ArmorStandEntity) return false;
                    if (e.getUuid().equals(cleave.casterUuid)) return false;
                    if (e instanceof PlayerEntity p && (p.isCreative() || p.isSpectator())) return false;
                    if (cleave.killedIds.contains(e.getUuid())) return false;
                    double dx = e.getX() - c.x;
                    double dz = e.getZ() - c.z;
                    return (dx * dx + dz * dz) <= rSq;
                }
        );

        for (LivingEntity target : entities) {
            cleave.killedIds.add(target.getUuid());
            // 云气浪强力掀飞
            Vec3d out = target.getPos().subtract(c);
            double horiz = Math.max(0.25, out.horizontalLength());
            target.addVelocity((out.x / horiz) * 2.4, 1.15, (out.z / horiz) * 2.4);
            target.velocityModified = true;

            // 众生平等极高数值伤害（保留护甲/图腾/模组 Boss 机制交互，不再强制 /kill 秒杀）
            float massiveDamage = BASE_DAMAGE + target.getMaxHealth() * MAX_HP_BONUS_RATIO;
            if (caster != null) {
                target.damage(world.getDamageSources().playerAttack(caster), massiveDamage);
            } else {
                target.damage(world.getDamageSources().magic(), massiveDamage);
            }
        }
    }

    private static SwordHolder findSwordForArt(ServerPlayerEntity player, String artId) {
        ItemStack main = player.getMainHandStack();
        SwordNurtureData mainData = SwordCombatHelper.getActiveOwnedData(player, main);
        if (mainData != null && mainData.arts().contains(artId)) {
            return new SwordHolder(main, mainData, null, true);
        }
        ItemStack patrolStack = SwordPatrolManager.getActivePatrolSword(player);
        if (patrolStack != null && !patrolStack.isEmpty()) {
            SwordNurtureData patrolData = SwordCombatHelper.getActiveOwnedData(player, patrolStack);
            if (patrolData != null && patrolData.arts().contains(artId)) {
                return new SwordHolder(patrolStack, patrolData, null, false);
            }
        }
        if (player.getVehicle() instanceof SwordMountEntity mount) {
            ItemStack mountStack = mount.getSwordStack();
            SwordNurtureData mountData = SwordCombatHelper.getActiveOwnedData(player, mountStack);
            if (mountData != null && mountData.arts().contains(artId)) {
                return new SwordHolder(mountStack, mountData, mount, false);
            }
        }
        PlayerInventory inv = player.getInventory();
        ItemStack bestStack = null;
        SwordNurtureData bestData = null;
        for (int i = 0; i < inv.size(); i++) {
            if (i == inv.selectedSlot) continue;
            ItemStack s = inv.getStack(i);
            SwordNurtureData d = SwordCombatHelper.getActiveOwnedData(player, s);
            if (d != null && d.arts().contains(artId)) {
                if (bestData == null || d.realm() > bestData.realm()) {
                    bestStack = s;
                    bestData = d;
                }
            }
        }
        if (bestStack != null && bestData != null) {
            return new SwordHolder(bestStack, bestData, null, false);
        }
        return null;
    }

    private record SwordHolder(ItemStack stack, SwordNurtureData data, SwordMountEntity mount, boolean isMainHand) {
        void updateData(ServerPlayerEntity player, SwordNurtureData updated) {
            if (updated == data) return;
            stack.set(ModComponents.SWORD_DATA, updated);
            if (mount != null) {
                mount.setSwordStack(stack);
            }
            if (isMainHand) {
                SwordCombatHelper.updatePlayerAttributes(player, stack);
            }
        }
    }

    private static final class ActiveCleave {
        final UUID casterUuid;
        final RegistryKey<World> worldKey;
        final Vec3d origin;
        final Vec3d impact;
        final float yawDeg;
        final long startTick;
        final Set<UUID> killedIds = new HashSet<>();

        ActiveCleave(UUID casterUuid, RegistryKey<World> worldKey, Vec3d origin, Vec3d impact, float yawDeg, long startTick) {
            this.casterUuid = casterUuid;
            this.worldKey = worldKey;
            this.origin = origin;
            this.impact = impact;
            this.yawDeg = yawDeg;
            this.startTick = startTick;
        }
    }
}

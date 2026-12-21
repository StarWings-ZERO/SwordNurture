package com.starwings.swordnurture.combat;

import com.starwings.swordnurture.component.SwordArt;
import com.starwings.swordnurture.component.SwordNurtureData;
import com.starwings.swordnurture.entity.SwordMountEntity;
import com.starwings.swordnurture.network.SwordWisdomPayload;
import com.starwings.swordnurture.registry.ModComponents;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.mob.Monster;
import net.minecraft.entity.passive.IronGolemEntity;
import net.minecraft.entity.passive.MerchantEntity;
import net.minecraft.entity.passive.TameableEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 「灵智」（{@code sword_wisdom}）剑灵感知与 3D 悬浮传音系统：
 * <ul>
 *     <li>按五大先天剑格（灵动、嗜血、重锋、通玄、孤傲）赋予独立说话风格。</li>
 *     <li>支持视野外周围敌意生物预警（含相对方位与怪名提示）、突破初醒、护主/低血警示、灵力告急、召回/切剑与杀敌互动。</li>
 *     <li>内置严格冷却与单个敌怪去重，保证生动有灵气而不刷屏。</li>
 * </ul>
 */
public class SwordWisdomManager {
    private static final double THREAT_SCAN_RANGE = 14.0;
    private static final double BLIND_CORNER_RANGE = 8.5;

    private static final Map<UUID, Long> GLOBAL_NORMAL_COOLDOWN = new HashMap<>();
    private static final Map<UUID, Long> GLOBAL_URGENT_COOLDOWN = new HashMap<>();
    private static final Map<UUID, Map<String, Long>> CATEGORY_COOLDOWN = new HashMap<>();
    private static final Map<UUID, Map<UUID, Long>> WARNED_THREAT_MOBS = new HashMap<>();

    public static void register() {
        SwordWisdomLinesConfig.loadOrCreate();

        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            UUID uuid = handler.player.getUuid();
            GLOBAL_NORMAL_COOLDOWN.remove(uuid);
            GLOBAL_URGENT_COOLDOWN.remove(uuid);
            CATEGORY_COOLDOWN.remove(uuid);
            WARNED_THREAT_MOBS.remove(uuid);
        });

        ServerEntityEvents.EQUIPMENT_CHANGE.register((entity, slot, previousStack, currentStack) -> {
            if (!(entity instanceof ServerPlayerEntity player) || slot != EquipmentSlot.MAINHAND) {
                return;
            }
            if (!isOwnedWisdomSword(player, currentStack)) {
                return;
            }
            SwordNurtureData data = currentStack.get(ModComponents.SWORD_DATA);
            trySpeak(player, currentStack, data, "equip", 800, 120, false,
                    () -> pickFromConfig(player, data, "equip", null));
        });

        ServerLivingEntityEvents.AFTER_DEATH.register((entity, damageSource) -> {
            if (!(entity instanceof Monster) && !(entity instanceof MobEntity)) {
                return;
            }
            if (!(damageSource.getAttacker() instanceof ServerPlayerEntity player)) {
                return;
            }
            SwordMatch match = findBestWisdomSword(player);
            if (match == null || player.getRandom().nextFloat() > 0.28f) {
                return;
            }
            String mobName = entity.getDisplayName().getString();
            trySpeak(player, match.stack, match.data, "kill", 700, 120, false,
                    () -> pickFromConfig(player, match.data, "kill", Map.of("mob", mobName)));
        });

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            long tick = server.getTicks();
            if (tick % 10 != 0) {
                return;
            }
            for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
                if (!player.isAlive() || player.isSpectator()) {
                    continue;
                }
                SwordMatch match = findBestWisdomSword(player);
                if (match == null) {
                    continue;
                }
                checkOutOfViewThreats(player, match, tick);
                if (tick % 40 == 0) {
                    checkVitalsAndEnergy(player, match);
                }
            }
        });
    }

    public static void onWisdomBreakthrough(ServerPlayerEntity player, ItemStack swordStack, SwordArt chosenArt) {
        if (player == null || swordStack.isEmpty()) {
            return;
        }
        SwordNurtureData data = swordStack.get(ModComponents.SWORD_DATA);
        if (data == null || !data.arts().contains(SwordArt.SWORD_WISDOM.getId())) {
            return;
        }
        boolean justAwakenedWisdom = chosenArt == SwordArt.SWORD_WISDOM;
        String line = justAwakenedWisdom
                ? pickFromConfig(player, data, "first_wisdom", null)
                : pickFromConfig(player, data, "breakthrough", Map.of(
                        "art", chosenArt != null ? chosenArt.getDisplayName() : "新境"
                ));
        sendImmediate(player, swordStack, data, line, justAwakenedWisdom);
    }

    public static void onWisdomRecall(ServerPlayerEntity player, ItemStack swordStack, boolean crossDim) {
        if (!isOwnedWisdomSword(player, swordStack)) {
            return;
        }
        SwordNurtureData data = swordStack.get(ModComponents.SWORD_DATA);
        String key = crossDim ? "recall_cross" : "recall_same";
        trySpeak(player, swordStack, data, "recall", 240, 80, false, () -> pickFromConfig(player, data, key, null));
    }

    public static void onGuardParry(ServerPlayerEntity player, ItemStack swordStack) {
        if (!isOwnedWisdomSword(player, swordStack)) {
            return;
        }
        SwordNurtureData data = swordStack.get(ModComponents.SWORD_DATA);
        trySpeak(player, swordStack, data, "guard_parry", 420, 80, true,
                () -> pickFromConfig(player, data, "guard_parry", null));
    }

    public static void onCrossDimRescue(ServerPlayerEntity player, ItemStack swordStack) {
        if (!isOwnedWisdomSword(player, swordStack)) {
            return;
        }
        SwordNurtureData data = swordStack.get(ModComponents.SWORD_DATA);
        String line = pickFromConfig(player, data, "cross_dim_rescue", null);
        sendImmediate(player, swordStack, data, line, true);
    }

    public static void onPatrolToggle(ServerPlayerEntity player, ItemStack swordStack, boolean enabled) {
        if (!isOwnedWisdomSword(player, swordStack)) {
            return;
        }
        SwordNurtureData data = swordStack.get(ModComponents.SWORD_DATA);
        String key = enabled ? "patrol_on" : "patrol_off";
        trySpeak(player, swordStack, data, "patrol_toggle", 260, 60, false,
                () -> pickFromConfig(player, data, key, null));
    }

    private static void checkOutOfViewThreats(ServerPlayerEntity player, SwordMatch match, long nowTick) {
        ServerWorld world = player.getServerWorld();
        UUID playerUuid = player.getUuid();

        Map<UUID, Long> warned = WARNED_THREAT_MOBS.computeIfAbsent(playerUuid, k -> new HashMap<>());
        Iterator<Map.Entry<UUID, Long>> it = warned.entrySet().iterator();
        while (it.hasNext()) {
            if (nowTick >= it.next().getValue()) {
                it.remove();
            }
        }

        double yawRad = Math.toRadians(player.getYaw());
        Vec3d lookFlat = new Vec3d(-Math.sin(yawRad), 0.0, Math.cos(yawRad));
        Vec3d rightFlat = new Vec3d(-lookFlat.z, 0.0, lookFlat.x);

        Box box = player.getBoundingBox().expand(THREAT_SCAN_RANGE);
        List<LivingEntity> candidates = world.getEntitiesByClass(
                LivingEntity.class,
                box,
                entity -> isHiddenThreat(player, entity, lookFlat, warned)
        );
        if (candidates.isEmpty()) {
            return;
        }

        LivingEntity nearest = candidates.stream()
                .min(Comparator.comparingDouble(entity -> entity.squaredDistanceTo(player)))
                .orElse(null);
        if (nearest == null) {
            return;
        }

        Vec3d toMobFlat = new Vec3d(nearest.getX() - player.getX(), 0.0, nearest.getZ() - player.getZ());
        double dist = Math.sqrt(nearest.squaredDistanceTo(player));
        String dirLabel = resolveDirectionLabel(lookFlat, rightFlat, toMobFlat);
        String mobName = nearest.getDisplayName().getString();
        int steps = Math.max(1, (int) Math.round(dist));

        boolean spoke = trySpeak(
                player,
                match.stack,
                match.data,
                "out_of_view",
                140,
                90,
                true,
                () -> pickFromConfig(player, match.data, "out_of_view", Map.of(
                        "dir", dirLabel,
                        "mob", mobName,
                        "steps", String.valueOf(steps)
                ))
        );
        if (spoke) {
            warned.put(nearest.getUuid(), nowTick + 500L);
        }
    }

    private static boolean isHiddenThreat(
            ServerPlayerEntity player,
            LivingEntity entity,
            Vec3d lookFlat,
            Map<UUID, Long> warned
    ) {
        if (entity == player || !entity.isAlive() || entity.isSpectator() || player.isTeammate(entity)) {
            return false;
        }
        if (warned.containsKey(entity.getUuid())) {
            return false;
        }
        if (entity instanceof MerchantEntity || entity instanceof IronGolemEntity) {
            return false;
        }
        if (entity instanceof TameableEntity tame && tame.isTamed()) {
            return false;
        }
        boolean hostile = entity instanceof Monster
                || (entity instanceof MobEntity mob && mob.getTarget() == player);
        if (!hostile) {
            return false;
        }

        double distSq = entity.squaredDistanceTo(player);
        if (distSq > THREAT_SCAN_RANGE * THREAT_SCAN_RANGE || distSq < 0.25) {
            return false;
        }

        // 视线不可达时只提示极近距离（如墙角/门后埋伏）
        if (!player.canSee(entity) && distSq > BLIND_CORNER_RANGE * BLIND_CORNER_RANGE) {
            return false;
        }

        Vec3d toMobFlat = new Vec3d(entity.getX() - player.getX(), 0.0, entity.getZ() - player.getZ());
        if (toMobFlat.lengthSquared() < 0.04) {
            return false;
        }
        double forwardDot = lookFlat.dotProduct(toMobFlat.normalize());
        // forwardDot < 0.35 表示处于玩家前向视锥之外（侧翼或身后）
        return forwardDot < 0.35;
    }

    private static String resolveDirectionLabel(Vec3d lookFlat, Vec3d rightFlat, Vec3d toMobFlat) {
        if (toMobFlat.lengthSquared() < 0.04) {
            return "身旁";
        }
        Vec3d dir = toMobFlat.normalize();
        double fwdDot = lookFlat.dotProduct(dir);
        double rightDot = rightFlat.dotProduct(dir);

        if (fwdDot < -0.58) {
            return "正后方";
        }
        if (fwdDot < 0.05) {
            return rightDot >= 0 ? "右后方" : "左后方";
        }
        return rightDot >= 0 ? "右侧" : "左侧";
    }

    private static void checkVitalsAndEnergy(ServerPlayerEntity player, SwordMatch match) {
        if (player.getHealth() <= player.getMaxHealth() * 0.30f) {
            boolean spokeLowHp = trySpeak(
                    player, match.stack, match.data,
                    "low_hp", 700, 90, true,
                    () -> pickFromConfig(player, match.data, "low_hp", null)
            );
            if (spokeLowHp) {
                return;
            }
        }

        int maxEnergy = match.data.getEffectiveMaxSpiritEnergy();
        if (maxEnergy > 0 && match.data.spiritEnergy() <= Math.max(10, Math.round(maxEnergy * 0.15f))) {
            String key = match.data.spiritEnergy() <= 0 ? "empty_energy" : "low_energy";
            trySpeak(
                    player, match.stack, match.data,
                    "low_energy", 1100, 120, false,
                    () -> pickFromConfig(player, match.data, key, null)
            );
        }
    }

    private static boolean trySpeak(
            ServerPlayerEntity player,
            ItemStack swordStack,
            SwordNurtureData data,
            String category,
            int categoryCooldownTicks,
            int globalCooldownTicks,
            boolean urgent,
            java.util.function.Supplier<String> lineSupplier
    ) {
        if (player == null || data == null) {
            return false;
        }
        long now = player.getServerWorld().getTime();
        UUID uuid = player.getUuid();

        if (urgent) {
            if (now < GLOBAL_URGENT_COOLDOWN.getOrDefault(uuid, 0L)) {
                return false;
            }
        } else {
            if (now < GLOBAL_NORMAL_COOLDOWN.getOrDefault(uuid, 0L)) {
                return false;
            }
        }

        Map<String, Long> perCat = CATEGORY_COOLDOWN.computeIfAbsent(uuid, k -> new HashMap<>());
        if (now < perCat.getOrDefault(category, 0L)) {
            return false;
        }

        perCat.put(category, now + categoryCooldownTicks);
        if (urgent) {
            GLOBAL_URGENT_COOLDOWN.put(uuid, now + globalCooldownTicks);
            GLOBAL_NORMAL_COOLDOWN.put(uuid, now + Math.min(80, globalCooldownTicks));
        } else {
            GLOBAL_NORMAL_COOLDOWN.put(uuid, now + globalCooldownTicks);
        }

        sendImmediate(player, swordStack, data, lineSupplier.get(), urgent);
        return true;
    }

    private static void sendImmediate(
            ServerPlayerEntity player,
            ItemStack swordStack,
            SwordNurtureData data,
            String message,
            boolean urgent
    ) {
        String swordName = swordStack.getName().getString();
        String temper = (data.temperament() == null || data.temperament().isEmpty()) ? "灵剑" : data.temperament();
        ServerPlayNetworking.send(player, new SwordWisdomPayload(swordName, temper, message, urgent));
    }

    private static boolean isOwnedWisdomSword(ServerPlayerEntity player, ItemStack stack) {
        if (player == null || stack == null || stack.isEmpty()) {
            return false;
        }
        SwordNurtureData data = stack.get(ModComponents.SWORD_DATA);
        return data != null
                && data.isAwakened()
                && data.isOwnedBy(player)
                && data.arts().contains(SwordArt.SWORD_WISDOM.getId());
    }

    private static SwordMatch findBestWisdomSword(ServerPlayerEntity player) {
        ItemStack main = player.getMainHandStack();
        if (isOwnedWisdomSword(player, main)) {
            return new SwordMatch(main, main.get(ModComponents.SWORD_DATA));
        }
        ItemStack patrol = SwordPatrolManager.getActivePatrolSword(player);
        if (isOwnedWisdomSword(player, patrol)) {
            return new SwordMatch(patrol, patrol.get(ModComponents.SWORD_DATA));
        }
        if (player.getVehicle() instanceof SwordMountEntity mount) {
            ItemStack hosted = mount.getHostedSword();
            if (isOwnedWisdomSword(player, hosted)) {
                return new SwordMatch(hosted, hosted.get(ModComponents.SWORD_DATA));
            }
        }

        SwordMatch best = null;
        PlayerInventory inv = player.getInventory();
        for (int i = 0; i < inv.size(); i++) {
            ItemStack stack = inv.getStack(i);
            if (!isOwnedWisdomSword(player, stack)) {
                continue;
            }
            SwordNurtureData data = stack.get(ModComponents.SWORD_DATA);
            if (best == null || data.realm() > best.data.realm()) {
                best = new SwordMatch(stack, data);
            }
        }
        return best;
    }

    private static String pickFromConfig(
            ServerPlayerEntity player,
            SwordNurtureData data,
            String category,
            Map<String, String> placeholders
    ) {
        String temper = (data.temperament() == null || data.temperament().isEmpty()) ? "default" : data.temperament();
        String line = SwordWisdomLinesConfig.pick(category, temper, player.getRandom(), placeholders);
        return (line == null || line.isBlank()) ? "……" : line;
    }

    private record SwordMatch(ItemStack stack, SwordNurtureData data) {}
}

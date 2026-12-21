package com.starwings.swordnurture.combat;

import com.starwings.swordnurture.component.SwordArt;
import com.starwings.swordnurture.component.SwordNurtureData;
import com.starwings.swordnurture.entity.AutoAttackSwordEntity;
import com.starwings.swordnurture.entity.SwordMountEntity;
import com.starwings.swordnurture.network.FlashSlashVfxPayload;
import com.starwings.swordnurture.registry.ModComponents;
import com.starwings.swordnurture.registry.ModSounds;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.CropBlock;
import net.minecraft.block.PlantBlock;
import net.minecraft.block.SaplingBlock;
import net.minecraft.block.VineBlock;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.passive.TameableEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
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
 * 空间系机动神通管理器：「瞬身斩」（{@code flash_slash}）：
 * <ul>
 *     <li>严格遵循选剑优先级：主手中的剑 -&gt; 正在剑巡的剑 -&gt; 脚下御剑 -&gt; 背包里的剑。</li>
 *     <li>「瞬身斩」：禁止御剑与浮空释放，沿地面攀升/下降最高 3 格高速突进，同时破坏路径上的草/花并触发居合斩击（联动五灵积蓄）。</li>
 *     <li>「斩破虚空」（{@code void_slash}）由 {@link VoidWalkManager} 独立管理。</li>
 * </ul>
 */
public class SpaceArtsManager {
    public static final int FLASH_SLASH_COOLDOWN_TICKS = 70; // 3.5 秒
    public static final int FLASH_SLASH_DASH_TICKS = 9;     // 0.45 秒跟随较长轨迹平顺突进

    private static final int FLASH_SLASH_BASE_COST = 14;
    private static final int FLASH_SLASH_FALL_IMMUNE_TICKS = 40;

    private static final Map<UUID, Long> FLASH_COOLDOWN_UNTIL = new HashMap<>();
    private static final Map<UUID, Long> FALL_IMMUNE_UNTIL_TICK = new HashMap<>();
    private static final Map<UUID, ActiveDash> ACTIVE_DASHES = new HashMap<>();

    public static void register() {
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            UUID uuid = handler.player.getUuid();
            restoreNoClip(handler.player);
            ACTIVE_DASHES.remove(uuid);
            FLASH_COOLDOWN_UNTIL.remove(uuid);
            FALL_IMMUNE_UNTIL_TICK.remove(uuid);
        });

        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (entity instanceof ServerPlayerEntity player) {
                restoreNoClip(player);
                ACTIVE_DASHES.remove(player.getUuid());
                FALL_IMMUNE_UNTIL_TICK.remove(player.getUuid());
            }
        });

        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            for (UUID uuid : ACTIVE_DASHES.keySet()) {
                ServerPlayerEntity p = server.getPlayerManager().getPlayer(uuid);
                if (p != null) {
                    restoreNoClip(p);
                }
            }
            FLASH_COOLDOWN_UNTIL.clear();
            FALL_IMMUNE_UNTIL_TICK.clear();
            ACTIVE_DASHES.clear();
        });

        ServerTickEvents.END_SERVER_TICK.register(SpaceArtsManager::onEndServerTick);
    }

    public static boolean isDashing(ServerPlayerEntity player) {
        return player != null && ACTIVE_DASHES.containsKey(player.getUuid());
    }

    public static boolean hasFallImmunity(ServerPlayerEntity player) {
        if (player == null) {
            return false;
        }
        if (ACTIVE_DASHES.containsKey(player.getUuid())) {
            return true;
        }
        Long until = FALL_IMMUNE_UNTIL_TICK.get(player.getUuid());
        return until != null && player.getServerWorld().getTime() < until;
    }

    public static void triggerFlashSlash(ServerPlayerEntity player) {
        if (player != null) {
            triggerFlashSlash(player, player.getYaw());
        }
    }

    public static void triggerFlashSlash(ServerPlayerEntity player, float aimYaw) {
        if (player == null || !player.isAlive() || player.isSpectator()) {
            return;
        }
        if (VoidWalkManager.isVoidWalking(player)) {
            player.sendMessage(Text.literal("虚空行走期间不可施展「瞬身斩」！").formatted(Formatting.GRAY), true);
            return;
        }
        if (SkyCleaveManager.isCharging(player)) {
            player.sendMessage(Text.literal("裂穹蓄势期间不可兼施瞬身斩！").formatted(Formatting.GRAY), true);
            return;
        }

        UUID uuid = player.getUuid();
        if (ACTIVE_DASHES.containsKey(uuid)) {
            return;
        }

        if (player.getVehicle() instanceof SwordMountEntity) {
            player.sendMessage(Text.literal("御剑飞行期间禁止施展「瞬身斩」！").formatted(Formatting.YELLOW), true);
            return;
        }
        if (player.hasVehicle()) {
            player.sendMessage(Text.literal("请先离开当前坐骑，再施展「瞬身斩」！").formatted(Formatting.YELLOW), true);
            return;
        }

        ServerWorld world = player.getServerWorld();
        long now = world.getTime();
        long cdUntil = FLASH_COOLDOWN_UNTIL.getOrDefault(uuid, 0L);
        if (cdUntil > now) {
            double sec = (cdUntil - now) / 20.0;
            player.sendMessage(Text.literal(String.format("「瞬身斩」回气中（剩余 %.1f 秒）", sec)).formatted(Formatting.GRAY), true);
            return;
        }

        ResolvedSword sword = resolveBestArtSword(player, SwordArt.FLASH_SLASH.getId());
        if (sword == null) {
            player.sendMessage(Text.literal("当前并未持有领悟「瞬身斩」的本命剑！").formatted(Formatting.GRAY), true);
            return;
        }

        int cost = computeSpiritCost(FLASH_SLASH_BASE_COST, sword.data());
        if (sword.data().spiritEnergy() < cost) {
            player.sendMessage(
                    Text.literal("剑身灵力不足（需要 " + cost + " 点），难以发动「瞬身斩」。").formatted(Formatting.RED),
                    true
            );
            return;
        }

        double maxDashDist = SpacePathHelper.getFlashSlashRange(sword.data().realm());
        List<Vec3d> pathPoints = SpacePathHelper.computeGroundDashPath(
                world, player, player.getPos(), aimYaw, maxDashDist
        );

        if (pathPoints.size() < 2) {
            player.sendMessage(Text.literal("「瞬身斩」不可浮空，需贴近地面且前方可行方可施展！").formatted(Formatting.GRAY), true);
            return;
        }

        consumeSpirit(player, sword, cost);
        FLASH_COOLDOWN_UNTIL.put(uuid, now + FLASH_SLASH_COOLDOWN_TICKS);
        FALL_IMMUNE_UNTIL_TICK.put(uuid, now + FLASH_SLASH_FALL_IMMUNE_TICKS);
        player.fallDistance = 0.0f;

        Vec3d startPos = pathPoints.get(0);
        Vec3d endPos = pathPoints.get(pathPoints.size() - 1);

        // 突进期间短暂开启 noClip 避免翻越最高 3 格突起或穿敌时被服务端拉回
        player.noClip = true;

        float[] rgb = resolveSpaceArtColor(sword.data(), true);
        float damage = (float) (10.0 + sword.data().realm() * 3.0 + SwordCombatHelper.getEffectiveRealmDamage(sword.data()) * 0.45);
        ACTIVE_DASHES.put(uuid, new ActiveDash(
                world.getRegistryKey(),
                uuid,
                sword.stack().copy(),
                pathPoints,
                false,
                damage,
                FLASH_SLASH_DASH_TICKS
        ));

        world.playSound(null, startPos.x, startPos.y + 1.0, startPos.z,
                SoundEvents.ENTITY_PLAYER_ATTACK_SWEEP, SoundCategory.PLAYERS, 0.85f, 1.45f);
        world.playSound(null, startPos.x, startPos.y + 1.0, startPos.z,
                ModSounds.SWORD_CALL, SoundCategory.PLAYERS, 0.55f, 1.65f);

        FlashSlashVfxPayload payload = new FlashSlashVfxPayload(
                player.getId(),
                pathPoints,
                aimYaw,
                player.getPitch(),
                false,
                Registries.ITEM.getRawId(sword.stack().getItem()),
                rgb[0], rgb[1], rgb[2],
                FLASH_SLASH_DASH_TICKS
        );
        broadcastVfx(world, endPos, payload);

        player.sendMessage(
                Text.literal("「瞬身斩！」（耗灵 " + cost + "）").formatted(Formatting.AQUA),
                true
        );
    }

    private static void onEndServerTick(MinecraftServer server) {
        // 推进「瞬身斩」沿地形折线的平顺突进并在收尾瞬间触发路径居合斩击
        Iterator<Map.Entry<UUID, ActiveDash>> it = ACTIVE_DASHES.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, ActiveDash> entry = it.next();
            ActiveDash dash = entry.getValue();
            ServerPlayerEntity owner = server.getPlayerManager().getPlayer(dash.ownerUuid);
            ServerWorld world = server.getWorld(dash.worldKey);
            if (owner == null || !owner.isAlive() || world == null || owner.getServerWorld() != world) {
                if (owner != null) {
                    restoreNoClip(owner);
                }
                it.remove();
                continue;
            }

            float prevFrac = MathHelper.clamp((float) dash.elapsedTicks / dash.totalTicks, 0.0f, 1.0f);
            dash.elapsedTicks++;
            float curFrac = MathHelper.clamp((float) dash.elapsedTicks / dash.totalTicks, 0.0f, 1.0f);
            owner.fallDistance = 0.0f;
            breakPathFoliageSlice(world, owner, dash, prevFrac, curFrac);

            if (dash.elapsedTicks >= dash.totalTicks) {
                it.remove();
                restoreNoClip(owner);
                Vec3d endPos = dash.pathPoints.get(dash.pathPoints.size() - 1);
                if (owner.getPos().squaredDistanceTo(endPos) > 6.25) {
                    // 仅当客户端包严重失步（偏离超过 2.5 格）时才兜底纠正坐标，平时不强制拉回以免视角闪现
                    owner.networkHandler.requestTeleport(
                            endPos.x, endPos.y, endPos.z,
                            owner.getYaw(), owner.getPitch()
                    );
                }
                executePathSlash(world, owner, dash);
            }
        }
    }

    private static void breakPathFoliageSlice(
            ServerWorld world,
            ServerPlayerEntity owner,
            ActiveDash dash,
            float prevFrac,
            float curFrac
    ) {
        int samples = 4;
        BlockPos.Mutable pos = new BlockPos.Mutable();
        for (int s = 0; s <= samples; s++) {
            float f = MathHelper.lerp((float) s / samples, prevFrac, curFrac);
            Vec3d center = SpacePathHelper.samplePath(dash.pathPoints, f);
            int minX = MathHelper.floor(center.x - 2.35);
            int maxX = MathHelper.floor(center.x + 2.35);
            int minY = MathHelper.floor(center.y - 0.5);
            int maxY = MathHelper.floor(center.y + 2.5);
            int minZ = MathHelper.floor(center.z - 2.35);
            int maxZ = MathHelper.floor(center.z + 2.35);

            for (int bx = minX; bx <= maxX; bx++) {
                double dx = (bx + 0.5) - center.x;
                for (int bz = minZ; bz <= maxZ; bz++) {
                    double dz = (bz + 0.5) - center.z;
                    if (dx * dx + dz * dz > 2.35 * 2.35) {
                        continue;
                    }
                    for (int by = minY; by <= maxY; by++) {
                        pos.set(bx, by, bz);
                        long packed = pos.asLong();
                        if (!dash.checkedFoliageBlocks.add(packed)) {
                            continue;
                        }
                        BlockState state = world.getBlockState(pos);
                        if (isFragilePathFoliage(state)) {
                            world.breakBlock(pos, true, owner);
                        }
                    }
                }
            }
        }
    }

    private static boolean isFragilePathFoliage(BlockState state) {
        if (state.isAir() || !state.getFluidState().isEmpty()) {
            return false;
        }
        if (state.isIn(BlockTags.FLOWERS)
                || state.isIn(BlockTags.SMALL_FLOWERS)
                || state.isIn(BlockTags.TALL_FLOWERS)) {
            return true;
        }
        Block block = state.getBlock();
        if (block instanceof PlantBlock) {
            return !(block instanceof CropBlock) && !(block instanceof SaplingBlock);
        }
        return block instanceof VineBlock;
    }

    private static void restoreNoClip(ServerPlayerEntity player) {
        player.noClip = player.isSpectator();
        if (player.getVehicle() instanceof SwordMountEntity mount) {
            mount.noClip = false;
        }
    }

    private static void executePathSlash(ServerWorld world, ServerPlayerEntity owner, ActiveDash dash) {
        List<Vec3d> pts = dash.pathPoints;
        if (pts.size() < 2) {
            return;
        }
        double minX = Double.POSITIVE_INFINITY, minY = Double.POSITIVE_INFINITY, minZ = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;
        for (Vec3d p : pts) {
            minX = Math.min(minX, p.x);
            minY = Math.min(minY, p.y);
            minZ = Math.min(minZ, p.z);
            maxX = Math.max(maxX, p.x);
            maxY = Math.max(maxY, p.y);
            maxZ = Math.max(maxZ, p.z);
        }
        Box searchBox = new Box(minX, minY, minZ, maxX, maxY + 2.0, maxZ).expand(3.0);

        List<LivingEntity> candidates = world.getEntitiesByClass(
                LivingEntity.class,
                searchBox,
                e -> isValidSlashTarget(e, owner)
        );

        boolean hitAny = false;
        FiveElementsManager.setExternalStrikeContext(dash.sourceSword);
        try {
            for (LivingEntity target : candidates) {
                Vec3d targetCenter = target.getBoundingBox().getCenter();
                double minDistSq = Double.MAX_VALUE;
                for (int i = 0; i < pts.size() - 1; i++) {
                    Vec3d a = pts.get(i).add(0.0, 0.9, 0.0);
                    Vec3d b = pts.get(i + 1).add(0.0, 0.9, 0.0);
                    minDistSq = Math.min(minDistSq, distanceSqPointToSegment(targetCenter, a, b));
                }
                double hitRadius = 2.4 + target.getWidth() * 0.45;
                if (minDistSq <= hitRadius * hitRadius) {
                    target.hurtTime = 0;
                    target.timeUntilRegen = 0;
                    if (target.damage(world.getDamageSources().playerAttack(owner), dash.damage)) {
                        hitAny = true;
                        Vec3d endDir = pts.get(pts.size() - 1).subtract(pts.get(0));
                        if (endDir.lengthSquared() > 1.0e-4) {
                            Vec3d dir = endDir.normalize();
                            target.addVelocity(dir.x * 0.25, 0.14, dir.z * 0.25);
                            target.velocityModified = true;
                        }
                    }
                }
            }
        } finally {
            FiveElementsManager.clearExternalStrikeContext();
        }

        if (hitAny) {
            Vec3d endPos = pts.get(pts.size() - 1);
            world.playSound(null, endPos.x, endPos.y + 1.0, endPos.z,
                    SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.8f, 1.55f);
        }
    }

    private static boolean isValidSlashTarget(LivingEntity target, ServerPlayerEntity owner) {
        if (!target.isAlive() || target == owner || target.isSpectator()) {
            return false;
        }
        if (target instanceof TameableEntity tameable && tameable.isTamed() && owner.getUuid().equals(tameable.getOwnerUuid())) {
            return false;
        }
        return true;
    }

    private static double distanceSqPointToSegment(Vec3d p, Vec3d a, Vec3d b) {
        Vec3d ab = b.subtract(a);
        double lenSq = ab.lengthSquared();
        if (lenSq < 1.0e-6) {
            return p.squaredDistanceTo(a);
        }
        double t = MathHelper.clamp(p.subtract(a).dotProduct(ab) / lenSq, 0.0, 1.0);
        Vec3d proj = a.add(ab.multiply(t));
        return p.squaredDistanceTo(proj);
    }

    /**
     * 严格遵循选剑优先级：主手中的剑 -> 正在剑巡的剑 -> 脚下御剑 -> 背包里的剑。
     */
    private static ResolvedSword resolveBestArtSword(ServerPlayerEntity player, String artId) {
        ItemStack mainHand = player.getMainHandStack();
        SwordNurtureData mainData = SwordCombatHelper.getActiveOwnedData(player, mainHand);
        if (mainData != null && mainData.arts().contains(artId)) {
            return new ResolvedSword(mainHand, mainData, SwordSource.MAIN_HAND, -1, null, null);
        }

        AutoAttackSwordEntity patrol = SwordPatrolManager.getActivePatrolEntity(player);
        if (patrol != null) {
            ItemStack patrolStack = patrol.getHostedSword();
            SwordNurtureData patrolData = SwordCombatHelper.getActiveOwnedData(player, patrolStack);
            if (patrolData != null && patrolData.arts().contains(artId)) {
                return new ResolvedSword(patrolStack, patrolData, SwordSource.PATROL, -1, patrol, null);
            }
        }

        if (player.getVehicle() instanceof SwordMountEntity mount) {
            ItemStack mountStack = mount.getHostedSword();
            SwordNurtureData mountData = SwordCombatHelper.getActiveOwnedData(player, mountStack);
            if (mountData != null && mountData.arts().contains(artId)) {
                return new ResolvedSword(mountStack, mountData, SwordSource.MOUNT, -1, null, mount);
            }
        }

        PlayerInventory inv = player.getInventory();
        int bestSlot = -1;
        SwordNurtureData bestData = null;
        for (int i = 0; i < inv.size(); i++) {
            if (i == inv.selectedSlot) {
                continue;
            }
            ItemStack stack = inv.getStack(i);
            SwordNurtureData data = SwordCombatHelper.getActiveOwnedData(player, stack);
            if (data == null || !data.arts().contains(artId)) {
                continue;
            }
            if (bestData == null || data.realm() > bestData.realm()
                    || (data.realm() == bestData.realm() && data.spiritEnergy() > bestData.spiritEnergy())) {
                bestSlot = i;
                bestData = data;
            }
        }
        if (bestSlot >= 0) {
            return new ResolvedSword(inv.getStack(bestSlot), bestData, SwordSource.INVENTORY, bestSlot, null, null);
        }
        return null;
    }

    private static int computeSpiritCost(int baseCost, SwordNurtureData data) {
        float mult = 1.0f;
        if (data.elementActive() && data.arts().contains(SwordArt.ELEMENT_WATER.getId())) {
            mult *= 0.80f;
        }
        if ("通玄".equals(data.temperament())) {
            mult *= 0.85f;
        }
        return Math.max(1, Math.round(baseCost * mult));
    }

    private static void consumeSpirit(ServerPlayerEntity player, ResolvedSword resolved, int cost) {
        SwordNurtureData updated = resolved.data().withAddedSpiritEnergy(-cost);
        switch (resolved.source()) {
            case MAIN_HAND -> {
                ItemStack main = player.getMainHandStack();
                main.set(ModComponents.SWORD_DATA, updated);
                SwordCombatHelper.updatePlayerAttributes(player, main);
            }
            case PATROL -> {
                resolved.patrol().getHostedSword().set(ModComponents.SWORD_DATA, updated);
                resolved.patrol().syncHostedVisualsPublic();
            }
            case MOUNT -> {
                ItemStack hosted = resolved.mount().getHostedSword();
                hosted.set(ModComponents.SWORD_DATA, updated);
                resolved.mount().setSwordStack(hosted);
                resolved.mount().refreshElementResonance();
            }
            case INVENTORY -> {
                ItemStack invStack = player.getInventory().getStack(resolved.invSlot());
                invStack.set(ModComponents.SWORD_DATA, updated);
                player.getInventory().markDirty();
            }
        }
    }

    private static float[] resolveSpaceArtColor(SwordNurtureData data, boolean flashSlash) {
        if (data.elementActive()) {
            SwordArt elem = SwordArt.getSwordElement(data);
            if (elem != null) {
                return switch (elem) {
                    case ELEMENT_METAL -> new float[]{1.00f, 0.86f, 0.34f};
                    case ELEMENT_WOOD -> new float[]{0.38f, 0.94f, 0.56f};
                    case ELEMENT_WATER -> new float[]{0.44f, 0.84f, 1.00f};
                    case ELEMENT_FIRE -> new float[]{1.00f, 0.44f, 0.24f};
                    case ELEMENT_EARTH -> new float[]{0.92f, 0.72f, 0.36f};
                    default -> new float[]{0.62f, 0.92f, 1.00f};
                };
            }
        }
        return flashSlash
                ? new float[]{0.62f, 0.92f, 1.00f} // 银青居合光
                : new float[]{0.42f, 0.96f, 0.88f}; // 青金缩地灵光
    }

    private static void broadcastVfx(ServerWorld world, Vec3d origin, net.minecraft.network.packet.CustomPayload payload) {
        for (ServerPlayerEntity viewer : world.getPlayers()) {
            if (viewer.squaredDistanceTo(origin) <= 128.0 * 128.0) {
                ServerPlayNetworking.send(viewer, payload);
            }
        }
    }

    private enum SwordSource {
        MAIN_HAND,
        PATROL,
        MOUNT,
        INVENTORY
    }

    private record ResolvedSword(
            ItemStack stack,
            SwordNurtureData data,
            SwordSource source,
            int invSlot,
            AutoAttackSwordEntity patrol,
            SwordMountEntity mount
    ) {
    }

    private static final class ActiveDash {
        final RegistryKey<World> worldKey;
        final UUID ownerUuid;
        final ItemStack sourceSword;
        final List<Vec3d> pathPoints;
        final boolean ridingSword;
        final float damage;
        final int totalTicks;
        final Set<Long> checkedFoliageBlocks = new HashSet<>();
        int elapsedTicks = 0;

        ActiveDash(
                RegistryKey<World> worldKey,
                UUID ownerUuid,
                ItemStack sourceSword,
                List<Vec3d> pathPoints,
                boolean ridingSword,
                float damage,
                int totalTicks
        ) {
            this.worldKey = worldKey;
            this.ownerUuid = ownerUuid;
            this.sourceSword = sourceSword;
            this.pathPoints = pathPoints;
            this.ridingSword = ridingSword;
            this.damage = damage;
            this.totalTicks = totalTicks;
        }
    }
}

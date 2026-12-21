package com.starwings.swordnurture.entity;

import com.starwings.swordnurture.combat.SwordArrayManager;
import com.starwings.swordnurture.component.SwordArt;
import com.starwings.swordnurture.component.SwordNurtureData;
import com.starwings.swordnurture.network.GuardianVfxPayload;
import com.starwings.swordnurture.registry.ModComponents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.data.DataTracker;
import net.minecraft.entity.data.TrackedData;
import net.minecraft.entity.data.TrackedDataHandlerRegistry;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.passive.TameableEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.projectile.PersistentProjectileEntity;
import net.minecraft.entity.projectile.ProjectileEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 「插剑成阵」（{@code sword_sanctuary}）阵眼实体：
 * <ul>
 *     <li>本命剑倒竖直插大地，以剑为阵眼撑开半径 5 格的剑气庇护界域。</li>
 *     <li>界域阻滞震退敌对生物、凌空斩碎外部投射物、持续润养友方气血，并与剑身开启的五灵属性产生深度共鸣。</li>
 *     <li>剑主右键阵眼实剑可随时拔剑收阵。</li>
 * </ul>
 */
public class SwordArrayEntity extends Entity {
    public static final float DEFAULT_RADIUS = 5.0f;
    public static final int DEFAULT_DURATION_TICKS = 240; // 12 秒
    public static final int EXPAND_TICKS = 7;

    private static final TrackedData<ItemStack> SWORD_STACK = DataTracker.registerData(
            SwordArrayEntity.class,
            TrackedDataHandlerRegistry.ITEM_STACK
    );
    private static final TrackedData<Float> FACING_YAW = DataTracker.registerData(
            SwordArrayEntity.class,
            TrackedDataHandlerRegistry.FLOAT
    );
    private static final TrackedData<Float> ARRAY_RADIUS = DataTracker.registerData(
            SwordArrayEntity.class,
            TrackedDataHandlerRegistry.FLOAT
    );
    private static final TrackedData<String> ELEMENT_ID = DataTracker.registerData(
            SwordArrayEntity.class,
            TrackedDataHandlerRegistry.STRING
    );

    private UUID ownerUuid;
    private ItemStack hostedSword = ItemStack.EMPTY;
    private boolean returnedHandled = false;
    private int maxDurationTicks = DEFAULT_DURATION_TICKS;
    private final Map<UUID, Long> lastRepelTick = new HashMap<>();

    public SwordArrayEntity(EntityType<? extends SwordArrayEntity> type, World world) {
        super(type, world);
        this.noClip = true;
        this.setNoGravity(true);
    }

    public void initArray(ServerPlayerEntity owner, ItemStack swordStack, float facingYaw) {
        this.ownerUuid = owner.getUuid();
        this.hostedSword = swordStack.copy();
        this.returnedHandled = false;
        this.maxDurationTicks = DEFAULT_DURATION_TICKS;
        this.dataTracker.set(SWORD_STACK, this.hostedSword.copy());
        this.dataTracker.set(FACING_YAW, facingYaw);
        this.dataTracker.set(ARRAY_RADIUS, DEFAULT_RADIUS);
        syncElementIdFromHosted();
    }

    private void syncElementIdFromHosted() {
        SwordNurtureData data = this.hostedSword.get(ModComponents.SWORD_DATA);
        if (data != null && data.isAwakened() && data.elementActive() && data.spiritEnergy() > 0) {
            SwordArt elem = SwordArt.getSwordElement(data);
            this.dataTracker.set(ELEMENT_ID, elem != null ? elem.getId() : "");
        } else {
            this.dataTracker.set(ELEMENT_ID, "");
        }
    }

    public UUID getOwnerUuid() {
        return ownerUuid;
    }

    public ItemStack getSwordStack() {
        return this.dataTracker.get(SWORD_STACK);
    }

    public float getFacingYaw() {
        return this.dataTracker.get(FACING_YAW);
    }

    public float getArrayRadius() {
        return this.dataTracker.get(ARRAY_RADIUS);
    }

    public String getActiveElementId() {
        return this.dataTracker.get(ELEMENT_ID);
    }

    public boolean isReturnedHandled() {
        return returnedHandled;
    }

    public ItemStack takeHostedSword() {
        this.returnedHandled = true;
        ItemStack out = this.hostedSword;
        this.hostedSword = ItemStack.EMPTY;
        this.dataTracker.set(SWORD_STACK, ItemStack.EMPTY);
        return out;
    }

    /**
     * 计算剑阵展开进度 [0, 1] 与插剑入地进度 [0, 1]。
     */
    public float getExpandProgress(float tickDelta) {
        float t = MathHelper.clamp((this.age + tickDelta) / (float) EXPAND_TICKS, 0.0f, 1.0f);
        return 1.0f - (1.0f - t) * (1.0f - t) * (1.0f - t);
    }

    public float getPlantProgress(float tickDelta) {
        float t = MathHelper.clamp((this.age + tickDelta) / 4.0f, 0.0f, 1.0f);
        return 1.0f - (1.0f - t) * (1.0f - t);
    }

    @Override
    protected void initDataTracker(DataTracker.Builder builder) {
        builder.add(SWORD_STACK, ItemStack.EMPTY);
        builder.add(FACING_YAW, 0.0f);
        builder.add(ARRAY_RADIUS, DEFAULT_RADIUS);
        builder.add(ELEMENT_ID, "");
    }

    @Override
    public boolean shouldRender(double distance) {
        return distance < 128.0 * 128.0;
    }

    @Override
    public boolean shouldSave() {
        return false;
    }

    @Override
    public boolean isCollidable() {
        return false;
    }

    @Override
    public boolean canHit() {
        return true;
    }

    @Override
    public ActionResult interact(PlayerEntity player, Hand hand) {
        if (hand != Hand.MAIN_HAND) {
            return ActionResult.PASS;
        }
        if (getWorld().isClient) {
            return ActionResult.SUCCESS;
        }
        if (player instanceof ServerPlayerEntity sp && sp.getUuid().equals(this.ownerUuid)) {
            SwordArrayManager.pullSwordOut(sp, this);
            return ActionResult.SUCCESS;
        }
        return ActionResult.PASS;
    }

    @Override
    public void tick() {
        super.tick();
        World world = getWorld();
        if (world.isClient) {
            return;
        }
        if (!(world instanceof ServerWorld serverWorld)) {
            return;
        }
        if (returnedHandled || hostedSword.isEmpty() || ownerUuid == null) {
            discard();
            return;
        }

        Entity ownerEntity = serverWorld.getEntity(ownerUuid);
        if (!(ownerEntity instanceof ServerPlayerEntity owner) || !owner.isAlive()) {
            SwordArrayManager.onArrayEnded(serverWorld, null, this, false);
            return;
        }

        // 持续时间届满或剑主远离超过 64 格则自动收阵归剑（留足距离便于玩家按 V 键「剑来」远距召回）
        if (owner.squaredDistanceTo(this) > 64.0 * 64.0 || this.age >= this.maxDurationTicks) {
            SwordArrayManager.onArrayEnded(serverWorld, owner, this, true);
            return;
        }

        SwordNurtureData data = this.hostedSword.get(ModComponents.SWORD_DATA);
        if (data == null || !data.isAwakened() || data.isSpiritOverdrafted() || data.spiritEnergy() <= 0) {
            SwordArrayManager.onArrayEnded(serverWorld, owner, this, true);
            return;
        }

        String elemId = getActiveElementId();
        boolean metal = SwordArt.ELEMENT_METAL.getId().equals(elemId);
        boolean wood = SwordArt.ELEMENT_WOOD.getId().equals(elemId);
        boolean water = SwordArt.ELEMENT_WATER.getId().equals(elemId);
        boolean fire = SwordArt.ELEMENT_FIRE.getId().equals(elemId);
        boolean earth = SwordArt.ELEMENT_EARTH.getId().equals(elemId);

        // 1. 每秒持续耗灵（水灵共鸣降耗 30%）
        if (this.age > 0 && this.age % 20 == 0) {
            int drain = computePeriodicDrain(data, water);
            if (!consumeHostedSpirit(drain)) {
                SwordArrayManager.onArrayEnded(serverWorld, owner, this, true);
                return;
            }
        }

        double radius = getArrayRadius();
        double radiusSq = radius * radius;
        Vec3d center = getPos();

        // 2. 润养友方气血（每 1.5 秒回血 1.0，木灵共鸣翻倍至 2.0）与土灵临时护盾
        if (this.age % 30 == 0) {
            float healAmount = wood ? 2.0f : 1.0f;
            Box allyBox = new Box(center.x - radius, center.y - 1.5, center.z - radius,
                    center.x + radius, center.y + 4.0, center.z + radius);
            List<LivingEntity> allies = serverWorld.getEntitiesByClass(LivingEntity.class, allyBox, e -> isAlly(e, owner));
            for (LivingEntity ally : allies) {
                if (horizontalDistSq(ally.getPos(), center) <= radiusSq && ally.getHealth() < ally.getMaxHealth()) {
                    ally.heal(healAmount);
                }
            }
        }
        if (earth && this.age % 60 == 0 && horizontalDistSq(owner.getPos(), center) <= radiusSq) {
            float nextAbs = Math.min(4.0f, owner.getAbsorptionAmount() + 2.0f);
            if (nextAbs > owner.getAbsorptionAmount()) {
                owner.setAbsorptionAmount(nextAbs);
            }
        }

        // 3. 剑幕截矢：每 tick 拦截进入阵域的外部敌方投射物
        Box projBox = new Box(center.x - radius - 0.5, center.y - 0.5, center.z - radius - 0.5,
                center.x + radius + 0.5, center.y + 3.2, center.z + radius + 0.5);
        List<ProjectileEntity> projectiles = serverWorld.getEntitiesByClass(ProjectileEntity.class, projBox, Entity::isAlive);
        for (ProjectileEntity proj : projectiles) {
            if (proj.getOwner() != null && ownerUuid.equals(proj.getOwner().getUuid())) {
                continue;
            }
            if (proj instanceof PersistentProjectileEntity arrow && arrow.isOnGround()) {
                continue;
            }
            if (horizontalDistSq(proj.getPos(), center) <= (radius + 0.35) * (radius + 0.35)) {
                Vec3d impact = proj.getPos();
                proj.discard();
                serverWorld.playSound(null, impact.x, impact.y, impact.z,
                        SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.PLAYERS, 0.70f, 1.65f);
                broadcastArraySlashVfx(serverWorld, center.add(0.0, 0.85, 0.0), impact, elemId, 0.75f);

                // 火灵共鸣：截矢迸发炽热剑花反伤附近敌对生物
                if (fire) {
                    serverWorld.spawnParticles(ParticleTypes.FLAME, impact.x, impact.y, impact.z, 8, 0.25, 0.25, 0.25, 0.04);
                    Box sparkBox = new Box(impact.x - 2.5, impact.y - 1.5, impact.z - 2.5,
                            impact.x + 2.5, impact.y + 1.5, impact.z + 2.5);
                    for (LivingEntity mob : serverWorld.getEntitiesByClass(LivingEntity.class, sparkBox, e -> isHostile(e, owner))) {
                        mob.setOnFireFor(3);
                        mob.damage(serverWorld.getDamageSources().onFire(), 2.5f);
                    }
                }
                consumeHostedSpirit(1);
            }
        }

        // 4. 阻敌结界：每 2 ticks 检测并震退企图闯入/滞留阵内的敌对生物
        if (this.age % 2 == 0) {
            long now = serverWorld.getTime();
            Box hostileBox = new Box(center.x - radius - 0.5, center.y - 1.0, center.z - radius - 0.5,
                    center.x + radius + 0.5, center.y + 3.2, center.z + radius + 0.5);
            List<LivingEntity> hostiles = serverWorld.getEntitiesByClass(LivingEntity.class, hostileBox, e -> isHostile(e, owner));
            for (LivingEntity mob : hostiles) {
                double distSq = horizontalDistSq(mob.getPos(), center);
                if (distSq > (radius + 0.35) * (radius + 0.35)) {
                    continue;
                }
                long last = lastRepelTick.getOrDefault(mob.getUuid(), 0L);
                if (now - last < 12L) {
                    continue;
                }
                lastRepelTick.put(mob.getUuid(), now);

                Vec3d diff = mob.getPos().subtract(center);
                Vec3d outDir = distSq > 1.0e-4
                        ? new Vec3d(diff.x, 0.0, diff.z).normalize()
                        : new Vec3d(1.0, 0.0, 0.0);

                double pushStrength = earth ? 0.36 : 0.24;
                mob.addVelocity(outDir.x * pushStrength, 0.06, outDir.z * pushStrength);
                mob.velocityModified = true;

                float cutDamage = (float) (2.0 + data.realm() * 0.8);
                if (metal) {
                    cutDamage *= 1.5f;
                    mob.damage(serverWorld.getDamageSources().indirectMagic(owner, owner), cutDamage);
                } else {
                    mob.damage(serverWorld.getDamageSources().playerAttack(owner), cutDamage);
                }

                // 触发修仙剑阵剑气斩击 3D 特效（阵眼剑丝引动 + 敌人身周交叉月牙剑芒）
                broadcastArraySlashVfx(serverWorld, center.add(0.0, 0.85, 0.0), mob.getPos().add(0.0, mob.getHeight() * 0.55, 0.0), elemId, 1.0f);
                serverWorld.playSound(null, mob.getX(), mob.getY() + 0.8, mob.getZ(),
                        SoundEvents.ENTITY_PLAYER_ATTACK_SWEEP, SoundCategory.PLAYERS, 0.42f, 1.55f);

                // 五灵阵法共鸣效果
                if (wood) {
                    mob.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, 45, 1, false, true));
                } else {
                    mob.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, 30, 0, false, false));
                }
                if (water) {
                    mob.setFrozenTicks(Math.min(mob.getMinFreezeDamageTicks() + 60, mob.getFrozenTicks() + 50));
                    serverWorld.playSound(null, mob.getX(), mob.getY() + 0.8, mob.getZ(),
                            SoundEvents.BLOCK_AMETHYST_BLOCK_RESONATE, SoundCategory.PLAYERS, 0.45f, 1.55f);
                }
                if (fire) {
                    mob.setOnFireFor(4);
                }

                consumeHostedSpirit(1);
            }
        }
    }

    private static void broadcastArraySlashVfx(ServerWorld world, Vec3d from, Vec3d to, String elemId, float scale) {
        float r = 0.48f, g = 0.92f, b = 1.00f;
        if (SwordArt.ELEMENT_METAL.getId().equals(elemId)) { r = 1.00f; g = 0.86f; b = 0.28f; }
        else if (SwordArt.ELEMENT_WOOD.getId().equals(elemId)) { r = 0.30f; g = 0.96f; b = 0.50f; }
        else if (SwordArt.ELEMENT_WATER.getId().equals(elemId)) { r = 0.36f; g = 0.88f; b = 1.00f; }
        else if (SwordArt.ELEMENT_FIRE.getId().equals(elemId)) { r = 1.00f; g = 0.42f; b = 0.18f; }
        else if (SwordArt.ELEMENT_EARTH.getId().equals(elemId)) { r = 0.94f; g = 0.72f; b = 0.30f; }

        GuardianVfxPayload payload = new GuardianVfxPayload(
                GuardianVfxPayload.KIND_ARRAY_SLASH,
                from.x, from.y, from.z,
                to.x, to.y, to.z,
                r, g, b, scale
        );
        for (ServerPlayerEntity viewer : world.getPlayers()) {
            if (viewer.squaredDistanceTo(to) <= 96.0 * 96.0) {
                ServerPlayNetworking.send(viewer, payload);
            }
        }
    }

    private boolean consumeHostedSpirit(int cost) {
        if (cost <= 0 || hostedSword.isEmpty()) {
            return true;
        }
        SwordNurtureData data = this.hostedSword.get(ModComponents.SWORD_DATA);
        if (data == null) {
            return false;
        }
        SwordNurtureData updated = data.withAddedSpiritEnergy(-cost);
        this.hostedSword.set(ModComponents.SWORD_DATA, updated);
        this.dataTracker.set(SWORD_STACK, this.hostedSword.copy());
        syncElementIdFromHosted();
        return updated.spiritEnergy() > 0;
    }

    private static int computePeriodicDrain(SwordNurtureData data, boolean waterActive) {
        float mult = 1.0f;
        if (waterActive) {
            mult *= 0.70f;
        }
        if ("通玄".equals(data.temperament())) {
            mult *= 0.85f;
        }
        return Math.max(2, Math.round(6.0f * mult));
    }

    private static boolean isAlly(LivingEntity entity, ServerPlayerEntity owner) {
        if (!entity.isAlive() || entity.isSpectator()) {
            return false;
        }
        if (entity == owner || entity.isTeammate(owner)) {
            return true;
        }
        return entity instanceof TameableEntity tame && tame.isTamed() && owner.getUuid().equals(tame.getOwnerUuid());
    }

    private static boolean isHostile(LivingEntity entity, ServerPlayerEntity owner) {
        if (!entity.isAlive() || entity == owner || entity.isSpectator() || entity.isTeammate(owner)) {
            return false;
        }
        if (entity instanceof TameableEntity tame && tame.isTamed() && owner.getUuid().equals(tame.getOwnerUuid())) {
            return false;
        }
        if (entity instanceof HostileEntity) {
            return true;
        }
        return entity instanceof MobEntity mob && mob.getTarget() == owner;
    }

    private static double horizontalDistSq(Vec3d a, Vec3d b) {
        double dx = a.x - b.x;
        double dz = a.z - b.z;
        return dx * dx + dz * dz;
    }

    @Override
    protected void readCustomDataFromNbt(NbtCompound nbt) {
        if (nbt.contains("FacingYaw")) {
            this.dataTracker.set(FACING_YAW, nbt.getFloat("FacingYaw"));
        }
        if (nbt.contains("ArrayRadius")) {
            this.dataTracker.set(ARRAY_RADIUS, nbt.getFloat("ArrayRadius"));
        }
        if (nbt.contains("ElementId")) {
            this.dataTracker.set(ELEMENT_ID, nbt.getString("ElementId"));
        }
    }

    @Override
    protected void writeCustomDataToNbt(NbtCompound nbt) {
        nbt.putFloat("FacingYaw", getFacingYaw());
        nbt.putFloat("ArrayRadius", getArrayRadius());
        nbt.putString("ElementId", getActiveElementId());
    }
}

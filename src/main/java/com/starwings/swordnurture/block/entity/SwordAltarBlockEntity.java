package com.starwings.swordnurture.block.entity;

import com.starwings.swordnurture.block.FormationHelper;
import com.starwings.swordnurture.component.SwordArt;
import com.starwings.swordnurture.component.SwordNurtureData;
import com.starwings.swordnurture.component.SwordRealm;
import com.starwings.swordnurture.registry.ModBlockEntities;
import com.starwings.swordnurture.registry.ModComponents;
import com.starwings.swordnurture.registry.ModItems;
import com.starwings.swordnurture.registry.ModSounds;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LightningEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.network.listener.ClientPlayPacketListener;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.s2c.play.BlockEntityUpdateS2CPacket;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.collection.DefaultedList;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.World;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class SwordAltarBlockEntity extends BlockEntity {
    public static final int CORNER_SLOT_COUNT = 4;
    public static final int AWAKEN_DURATION = 60; // 3秒启灵演出

    private static final List<String> TEMPERAMENTS = List.of("灵动", "嗜血", "重锋", "通玄", "孤傲");
    private static final DustParticleEffect JADE_DUST = new DustParticleEffect(new Vector3f(0.20f, 0.95f, 1.00f), 1.0f);
    private static final DustParticleEffect GOLD_DUST = new DustParticleEffect(new Vector3f(1.00f, 0.85f, 0.25f), 0.9f);

    private static final float[][] CORNER_WORLD_OFFSETS = {
            {-0.535f, -0.406f},
            { 0.535f, -0.406f},
            {-0.535f,  0.406f},
            { 0.535f,  0.406f}
    };

    private ItemStack storedSword = ItemStack.EMPTY;
    private final DefaultedList<ItemStack> cornerItems = DefaultedList.ofSize(CORNER_SLOT_COUNT, ItemStack.EMPTY);

    public static final int BREAKTHROUGH_PREP_DURATION = 45; // 2.25秒突破蓄力前奏
    public static final int PAPER_REVEAL_DURATION = 16;      // 0.8秒符箓展开动画

    private int breakthroughPrepTicks = 0;
    private int prevPaperRevealTicks = 0;
    private int paperRevealTicks = 0;

    private int awakenTicks = 0;
    @Nullable
    private UUID awakeningPlayerUuid = null;

    private int formationTier = 0;
    private long lastCultivateWorldTime = -1L;
    private static final int CORNER_SPIRIT_ABSORB_TICKS = 600; // 每 30 秒缓慢吸收 1 颗四角灵石
    private int cornerSpiritAbsorbTicks = 0;

    private int guideTicks = 0;
    private int guideTier = 1;
    private boolean guideSupreme = false;

    // 客户端圆圈展开/消散过渡动画（无需存 NBT）
    private int lastOuterTier = 2;
    private float prevInnerAnim = 0f;
    private float innerAnim = 0f;
    private float prevMiddleAnim = 0f;
    private float middleAnim = 0f;
    private float prevOuterAnim = 0f;
    private float outerAnim = 0f;

    private float prevSwordActiveAnim = 0f;
    private float swordActiveAnim = 0f;

    public int getBreakthroughPrepDuration() {
        SwordNurtureData data = getSwordData();
        int targetRealm = data != null ? data.realm() + 1 : 2;
        return switch (targetRealm) {
            case 2 -> 45; // 凝罡: 2.25秒
            case 3 -> 60; // 剑心: 3.0秒
            default -> 80; // 太虚: 4.0秒
        };
    }

    public boolean isPreparingBreakthrough() {
        return breakthroughPrepTicks > 0;
    }

    public int getBreakthroughPrepTicks() {
        return breakthroughPrepTicks;
    }

    public float getPaperRevealProgress(float tickDelta) {
        if (!hasPendingBreakthrough()) return 0f;
        float t = MathHelper.lerp(tickDelta, prevPaperRevealTicks, paperRevealTicks) / (float) PAPER_REVEAL_DURATION;
        return MathHelper.clamp(t, 0f, 1f);
    }

    private final List<String> pendingArts = new ArrayList<>();
    private boolean pendingAwakeningChoice = false;

    public List<String> getPendingArts() {
        return pendingArts;
    }

    public boolean hasPendingBreakthrough() {
        return !pendingArts.isEmpty();
    }

    public boolean hasItemInCorners(net.minecraft.item.Item item) {
        for (int i = 0; i < CORNER_SLOT_COUNT; i++) {
            if (cornerItems.get(i).isOf(item)) {
                return true;
            }
        }
        return false;
    }

    public boolean hasDragonBoneInCorners() {
        return hasItemInCorners(ModItems.DRAGON_BONE);
    }

    private net.minecraft.item.Item getRequiredBreakthroughMedium(int targetRealm) {
        return switch (targetRealm) {
            case 2 -> ModItems.SPIRIT_CRYSTAL;
            case 3 -> ModItems.SOUL_SWORD_CORE;
            case 4 -> ModItems.TAIXU_ESSENCE;
            default -> null;
        };
    }

    private String getRequiredBreakthroughMediumName(int targetRealm) {
        return switch (targetRealm) {
            case 2 -> "凝罡灵晶";
            case 3 -> "幽冥剑心";
            case 4 -> "太虚龙髓";
            default -> "";
        };
    }

    public boolean canTriggerBreakthrough() {
        SwordNurtureData data = getSwordData();
        if (data == null || !data.isAwakened()) return false;
        if (data.realm() >= SwordRealm.SWORD_IMMORTAL.getLevel()) return false;
        SwordRealm current = SwordRealm.byLevel(data.realm());
        return data.cultivation() >= current.getMaxCultivation();
    }

    public boolean startBreakthrough(PlayerEntity player) {
        if (world == null || !(world instanceof ServerWorld)) return false;
        if (isAwakening() || isPreparingBreakthrough()) return false;
        SwordNurtureData data = getSwordData();
        if (data == null || !data.isAwakened() || !data.isOwnedBy(player)) return false;

        if (data.realm() >= SwordRealm.SWORD_IMMORTAL.getLevel()) {
            player.sendMessage(Text.literal("此剑已至【太虚】圆满之境！"), true);
            return false;
        }
        SwordRealm current = SwordRealm.byLevel(data.realm());
        if (data.cultivation() < current.getMaxCultivation()) {
            player.sendMessage(Text.literal("修为尚未圆满（" + data.cultivation() + "/" + current.getMaxCultivation() + "）"), true);
            return false;
        }
        int targetRealm = data.realm() + 1;
        net.minecraft.item.Item reqMedium = getRequiredBreakthroughMedium(targetRealm);
        if (reqMedium != null && !hasItemInCorners(reqMedium)) {
            SwordRealm target = SwordRealm.byLevel(targetRealm);
            player.sendMessage(Text.literal("突破【" + target.getDisplayName() + "】境需在剑坛任意一角供奉【"
                    + getRequiredBreakthroughMediumName(targetRealm) + "】！"), true);
            return false;
        }
        if (hasPendingBreakthrough()) {
            player.sendMessage(Text.literal("请以准星瞄准上方金色神通符箓并右键选定！"), true);
            return true;
        }

        this.breakthroughPrepTicks = 1;
        this.awakeningPlayerUuid = player.getUuid();
        world.playSound(null, pos, SoundEvents.BLOCK_BEACON_POWER_SELECT, SoundCategory.BLOCKS, 1.0f, 1.1f);
        syncAndSave();
        player.sendMessage(Text.literal("剑意沸腾，引动大道天机..."), true);
        return true;
    }

    private void finishBreakthroughPrep(ServerWorld serverWorld) {
        this.breakthroughPrepTicks = 0;
        SwordNurtureData data = getSwordData();
        PlayerEntity owner = awakeningPlayerUuid != null ? serverWorld.getPlayerByUuid(awakeningPlayerUuid) : null;

        if (data != null && data.isAwakened()) {
            List<String> rolled = SwordArt.rollThreeChoices(serverWorld, pos, data, cornerItems);
            if (!rolled.isEmpty()) {
                this.pendingArts.clear();
                this.pendingAwakeningChoice = false;
                this.pendingArts.addAll(rolled);

                double cx = pos.getX() + 0.5, cy = pos.getY() + 0.9, cz = pos.getZ() + 0.5;
                serverWorld.spawnParticles(ParticleTypes.END_ROD, cx, cy, cz, 26, 0.35, 0.3, 0.35, 0.06);
                serverWorld.spawnParticles(ParticleTypes.ENCHANT, cx, cy + 0.2, cz, 35, 0.5, 0.4, 0.5, 0.5);
                serverWorld.playSound(null, pos, SoundEvents.BLOCK_ENCHANTMENT_TABLE_USE, SoundCategory.BLOCKS, 1.0f, 1.2f);
                serverWorld.playSound(null, pos, SoundEvents.BLOCK_BELL_RESONATE, SoundCategory.BLOCKS, 0.9f, 1.35f);

                if (owner != null) {
                    owner.sendMessage(Text.literal("大道显化，三符降世！请以准星右键选取一道神通"), true);
                }
            } else if (owner != null) {
                owner.sendMessage(Text.literal("暂无可铭刻的新神通！"), true);
            }
        }
        this.awakeningPlayerUuid = null;
        syncAndSave();
    }

    public boolean confirmBreakthrough(PlayerEntity player, int index) {
        if (world == null || !(world instanceof ServerWorld serverWorld)) return false;
        if (index < 0 || index >= pendingArts.size()) return false;

        SwordNurtureData data = getSwordData();
        if (data == null || !data.isAwakened() || !data.isOwnedBy(player)) return false;
        if (pendingAwakeningChoice) {
            String chosenId = pendingArts.get(index);
            SwordArt chosenArt = SwordArt.byId(chosenId);
            pendingArts.clear();
            pendingAwakeningChoice = false;

            SwordNurtureData updated = data.withAddedArt(chosenId);
            storedSword.set(ModComponents.SWORD_DATA, updated);
            double cx = pos.getX() + 0.5, cy = pos.getY() + 0.6, cz = pos.getZ() + 0.5;
            serverWorld.spawnParticles(ParticleTypes.END_ROD, cx, cy + 0.3, cz, 20, 0.35, 0.3, 0.35, 0.05);
            serverWorld.playSound(null, pos, SoundEvents.ENTITY_PLAYER_LEVELUP, SoundCategory.BLOCKS, 1.0f, 1.25f);
            if (chosenArt != null) {
                player.sendMessage(Text.literal("启灵神通【" + chosenArt.getDisplayName() + "】已铭刻剑身！"), true);
            }
            syncAndSave();
            syncIndexWithServer(serverWorld);
            return true;
        }

        int targetRealm = data.realm() + 1;
        net.minecraft.item.Item reqMedium = getRequiredBreakthroughMedium(targetRealm);
        if (reqMedium != null && !hasItemInCorners(reqMedium)) {
            SwordRealm target = SwordRealm.byLevel(targetRealm);
            player.sendMessage(Text.literal("突破【" + target.getDisplayName() + "】境需在剑坛角落保留【"
                    + getRequiredBreakthroughMediumName(targetRealm) + "】！"), true);
            return false;
        }

        String chosenId = pendingArts.get(index);
        SwordArt chosenArt = SwordArt.byId(chosenId);

        // 选定瞬间才真正消耗四角引导灵材（含龙骨）
        for (int i = 0; i < CORNER_SLOT_COUNT; i++) {
            cornerItems.set(i, ItemStack.EMPTY);
        }
        pendingArts.clear();

        SwordNurtureData updated = data.advanceRealmWithArt(chosenId);
        storedSword.set(ModComponents.SWORD_DATA, updated);

        double cx = pos.getX() + 0.5, cy = pos.getY() + 0.6, cz = pos.getZ() + 0.5;
        int newLevel = updated.realm();

        if (newLevel == 2) {
            // 凝罡：青色灵波
            for (int i = 0; i < 20; i++) {
                double ang = (Math.PI * 2.0 / 20.0) * i;
                serverWorld.spawnParticles(ParticleTypes.SOUL_FIRE_FLAME, cx, cy, cz, 0, Math.cos(ang) * 0.22, 0.03, Math.sin(ang) * 0.22, 1.0);
            }
            serverWorld.spawnParticles(ParticleTypes.END_ROD, cx, cy + 0.3, cz, 24, 0.4, 0.35, 0.4, 0.05);
            serverWorld.playSound(null, pos, SoundEvents.ENTITY_PLAYER_LEVELUP, SoundCategory.BLOCKS, 1.0f, 1.15f);
        } else if (newLevel == 3) {
            // 剑心：露天单道天雷 + 紫星逆门灵波 + 电弧 + 钟鸣
            if (serverWorld.isSkyVisible(pos.up())) {
                LightningEntity bolt = EntityType.LIGHTNING_BOLT.create(serverWorld);
                if (bolt != null) {
                    bolt.refreshPositionAfterTeleport(cx, pos.getY() + 0.25, cz);
                    bolt.setCosmetic(true);
                    serverWorld.spawnEntity(bolt);
                }
            } else {
                serverWorld.spawnParticles(ParticleTypes.FLASH, cx, cy + 0.4, cz, 1, 0, 0, 0, 0);
            }
            for (int i = 0; i < 28; i++) {
                double ang = (Math.PI * 2.0 / 28.0) * i;
                serverWorld.spawnParticles(ParticleTypes.REVERSE_PORTAL, cx, cy + 0.2, cz, 0, Math.cos(ang) * 0.28, 0.05, Math.sin(ang) * 0.28, 1.0);
                serverWorld.spawnParticles(ParticleTypes.TRIAL_SPAWNER_DETECTION_OMINOUS, cx + Math.cos(ang) * 0.6, cy, cz + Math.sin(ang) * 0.6, 1, 0, 0.04, 0, 0.02);
            }
            serverWorld.spawnParticles(ParticleTypes.ELECTRIC_SPARK, cx, cy + 0.5, cz, 35, 0.5, 0.5, 0.5, 0.12);
            serverWorld.playSound(null, pos, SoundEvents.BLOCK_BEACON_ACTIVATE, SoundCategory.BLOCKS, 1.0f, 1.1f);
            serverWorld.playSound(null, pos, SoundEvents.BLOCK_BELL_RESONATE, SoundCategory.BLOCKS, 1.1f, 1.0f);
        } else {
            // 太虚：四象方位天雷洗礼 + 金星图腾爆发 + 宏大钟鸣
            if (serverWorld.isSkyVisible(pos.up())) {
                double[][] boltOffsets = { {-2.0, -2.0}, {2.0, -2.0}, {-2.0, 2.0}, {2.0, 2.0} };
                for (double[] off : boltOffsets) {
                    LightningEntity bolt = EntityType.LIGHTNING_BOLT.create(serverWorld);
                    if (bolt != null) {
                        bolt.refreshPositionAfterTeleport(cx + off[0], pos.getY() + 0.25, cz + off[1]);
                        bolt.setCosmetic(true);
                        serverWorld.spawnEntity(bolt);
                    }
                }
            } else {
                serverWorld.spawnParticles(ParticleTypes.FLASH, cx, cy + 0.5, cz, 2, 0.3, 0.2, 0.3, 0);
            }
            for (int i = 0; i < 36; i++) {
                double ang = (Math.PI * 2.0 / 36.0) * i;
                serverWorld.spawnParticles(ParticleTypes.END_ROD, cx, cy, cz, 0, Math.cos(ang) * 0.35, 0.05, Math.sin(ang) * 0.35, 1.0);
                serverWorld.spawnParticles(ParticleTypes.TOTEM_OF_UNDYING, cx, cy + 0.3, cz, 0, Math.cos(ang) * 0.25, 0.12, Math.sin(ang) * 0.25, 1.0);
                serverWorld.spawnParticles(ParticleTypes.WAX_ON, cx + Math.cos(ang) * 0.9, cy + 0.2, cz + Math.sin(ang) * 0.9, 1, 0.05, 0.1, 0.05, 0.05);
            }
            serverWorld.playSound(null, pos, SoundEvents.BLOCK_BEACON_ACTIVATE, SoundCategory.BLOCKS, 1.2f, 0.9f);
            serverWorld.playSound(null, pos, SoundEvents.BLOCK_BELL_RESONATE, SoundCategory.BLOCKS, 1.3f, 0.85f);
            serverWorld.playSound(null, pos, SoundEvents.ITEM_TOTEM_USE, SoundCategory.BLOCKS, 0.7f, 1.2f);
        }

        SwordRealm newRealm = SwordRealm.byLevel(updated.realm());
        String artName = chosenArt != null ? chosenArt.getDisplayName() : chosenId;
        player.sendMessage(Text.literal("突破成功！晋入【" + newRealm.getDisplayName() + "】，铭刻神通：【" + artName + "】"), true);
        if (player instanceof net.minecraft.server.network.ServerPlayerEntity serverPlayer) {
            com.starwings.swordnurture.combat.SwordWisdomManager.onWisdomBreakthrough(serverPlayer, storedSword, chosenArt);
            if (newLevel >= 2) {
                com.starwings.swordnurture.util.ModAdvancements.grant(serverPlayer, com.starwings.swordnurture.util.ModAdvancements.REALM_NINGGANG);
            }
            if (newLevel >= 3) {
                com.starwings.swordnurture.util.ModAdvancements.grant(serverPlayer, com.starwings.swordnurture.util.ModAdvancements.REALM_JIANXIN);
            }
            if (newLevel >= 4) {
                com.starwings.swordnurture.util.ModAdvancements.grant(serverPlayer, com.starwings.swordnurture.util.ModAdvancements.REALM_TAIXU);
            }
            if (chosenArt == SwordArt.CLOUD_TILT_SWORD) {
                com.starwings.swordnurture.util.ModAdvancements.grant(serverPlayer, com.starwings.swordnurture.util.ModAdvancements.CLOUD_TILT);
            }
        }

        syncAndSave();
        return true;
    }

    public boolean hasAwakenedSword() {
        SwordNurtureData data = getSwordData();
        return data != null && data.isAwakened();
    }

    public float getSwordActiveAnim(float tickDelta) {
        return MathHelper.lerp(tickDelta, prevSwordActiveAnim, swordActiveAnim);
    }

    public float getInnerAnim(float tickDelta) {
        return MathHelper.lerp(tickDelta, prevInnerAnim, innerAnim);
    }

    public float getMiddleAnim(float tickDelta) {
        return MathHelper.lerp(tickDelta, prevMiddleAnim, middleAnim);
    }

    public float getOuterAnim(float tickDelta) {
        return MathHelper.lerp(tickDelta, prevOuterAnim, outerAnim);
    }

    public boolean hasVisibleFormation() {
        return formationTier > 0 || innerAnim > 0.001f || middleAnim > 0.001f || outerAnim > 0.001f;
    }

    private void tickFormationAnimation() {
        this.prevInnerAnim = this.innerAnim;
        this.prevMiddleAnim = this.middleAnim;
        this.prevOuterAnim = this.outerAnim;

        this.innerAnim = stepTowards(this.innerAnim, this.formationTier >= 1 ? 1.0f : 0.0f, 0.06f, 0.08f);
        this.middleAnim = stepTowards(this.middleAnim, this.formationTier >= 2 ? 1.0f : 0.0f, 0.055f, 0.08f);
        this.outerAnim = stepTowards(this.outerAnim, this.formationTier >= 3 ? 1.0f : 0.0f, 0.045f, 0.07f);

        this.prevSwordActiveAnim = this.swordActiveAnim;
        this.swordActiveAnim = stepTowards(this.swordActiveAnim, hasAwakenedSword() ? 1.0f : 0.0f, 0.07f, 0.09f);

        this.prevPaperRevealTicks = this.paperRevealTicks;
        if (hasPendingBreakthrough()) {
            if (this.paperRevealTicks < PAPER_REVEAL_DURATION) {
                this.paperRevealTicks++;
            }
        } else {
            this.paperRevealTicks = 0;
            this.prevPaperRevealTicks = 0;
        }
    }

    private void spawnClientSpiritParticles(World world, BlockPos pos) {
        if (this.formationTier <= 0 || !hasAwakenedSword()) {
            return;
        }

        // 按阵法阶位逐层递增频率：1阶每8tick、2阶每4tick、3阶每2tick生成1颗
        int interval = switch (this.formationTier) {
            case 1 -> 8;
            case 2 -> 4;
            default -> 2;
        };
        if (world.getTime() % interval != 0) {
            return;
        }

        float maxRadius = switch (this.formationTier) {
            case 1 -> 2.5f;
            case 2 -> 3.4f;
            default -> 5.2f;
        };

        double targetX = pos.getX() + 0.5;
        double targetY = pos.getY() + (hasSword() ? 0.65 : 0.45);
        double targetZ = pos.getZ() + 0.5;

        float angle = world.random.nextFloat() * MathHelper.TAU;
        float r = MathHelper.lerp(world.random.nextFloat(), 1.2f, maxRadius);
        double sx = targetX + MathHelper.cos(angle) * r;
        double sz = targetZ + MathHelper.sin(angle) * r;
        double sy = targetY + (world.random.nextDouble() - 0.15) * 0.9;

        double speed = 0.055;
        world.addParticle(
                ParticleTypes.SOUL_FIRE_FLAME,
                sx, sy, sz,
                (targetX - sx) * speed,
                (targetY - sy) * speed + 0.01,
                (targetZ - sz) * speed
        );
    }

    private static float stepTowards(float current, float target, float upSpeed, float downSpeed) {
        if (current < target) return Math.min(target, current + upSpeed);
        if (current > target) return Math.max(target, current - downSpeed);
        return current;
    }

    public void startGuide(int targetTier) {
        this.guideTicks = 200; // 10秒虚影
        this.guideTier = MathHelper.clamp(targetTier, 1, 3);
        syncAndSave();
    }

    public boolean isShowingGuide() {
        return guideTicks > 0;
    }

    public int getGuideTier() {
        return guideTier;
    }

    public int getLastOuterTier() {
        return lastOuterTier;
    }

    public void startGuide(boolean supreme) {
        this.guideTicks = 200; // 10秒虚影指引
        this.guideSupreme = supreme;
        syncAndSave();
    }

    public boolean isGuideSupreme() {
        return guideSupreme;
    }

    public SwordAltarBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.SWORD_ALTAR, pos, state);
    }

    public boolean hasSword() {
        return !storedSword.isEmpty();
    }

    public ItemStack getStoredSword() {
        return storedSword;
    }

    @Nullable
    public SwordNurtureData getSwordData() {
        return storedSword.isEmpty() ? null : storedSword.get(ModComponents.SWORD_DATA);
    }

    public void setStoredSword(ItemStack stack) {
        if (!stack.isEmpty()) {
            SwordNurtureData data = stack.get(ModComponents.SWORD_DATA);
            if (data != null && data.elementActive()) {
                ItemStack cleaned = stack.copy();
                cleaned.set(ModComponents.SWORD_DATA, data.withElementActive(false));
                stack = cleaned;
            }
        }
        this.storedSword = stack;
        if (this.world instanceof ServerWorld sw && !stack.isEmpty()) {
            this.lastCultivateWorldTime = sw.getTime();
        }
        syncAndSave();
        if (this.world instanceof ServerWorld sw) {
            syncIndexWithServer(sw);
        }
    }

    public ItemStack takeSword() {
        SwordNurtureData oldData = getSwordData();
        ItemStack result = this.storedSword.copy();
        this.storedSword = ItemStack.EMPTY;
        this.awakenTicks = 0;
        this.awakeningPlayerUuid = null;
        this.pendingArts.clear();
        this.pendingAwakeningChoice = false;
        this.breakthroughPrepTicks = 0;
        syncAndSave();
        if (this.world instanceof ServerWorld sw) {
            removeIndexFromServer(sw, oldData != null ? oldData.swordId() : null);
        }
        return result;
    }

    public void syncIndexWithServer(ServerWorld serverWorld) {
        if (serverWorld.getServer() == null) {
            return;
        }
        com.starwings.swordnurture.state.SwordAltarIndexState state =
                com.starwings.swordnurture.state.SwordAltarIndexState.get(serverWorld.getServer());
        SwordNurtureData data = getSwordData();
        if (this.storedSword.isEmpty() || data == null || !data.isAwakened()) {
            state.removeAltarEntryByPos(serverWorld.getRegistryKey(), this.pos);
        } else {
            state.putAltarEntry(
                    serverWorld.getRegistryKey(),
                    this.pos,
                    this.storedSword,
                    data,
                    serverWorld.getTime()
            );
        }
    }

    private void removeIndexFromServer(ServerWorld serverWorld, java.util.UUID swordId) {
        if (serverWorld.getServer() == null) {
            return;
        }
        com.starwings.swordnurture.state.SwordAltarIndexState state =
                com.starwings.swordnurture.state.SwordAltarIndexState.get(serverWorld.getServer());
        if (swordId != null) {
            state.removeAltarEntryBySwordId(swordId);
        }
        state.removeAltarEntryByPos(serverWorld.getRegistryKey(), this.pos);
    }

    public void applyOfflineCultivationCatchUp(ServerWorld serverWorld) {
        long now = serverWorld.getTime();
        SwordNurtureData data = getSwordData();
        if (data != null && data.isAwakened()) {
            FormationHelper.FormationTier tier = FormationHelper.FormationTier.byLevel(this.formationTier);
            if (this.lastCultivateWorldTime > 0 && now - this.lastCultivateWorldTime > 40) {
                long elapsedSeconds = Math.min(3600L, (now - this.lastCultivateWorldTime) / 20L);
                if (elapsedSeconds > 0) {
                    int rate = tier.getQiPerSecond();
                    if ("通玄".equals(data.temperament())) {
                        rate = Math.max(rate + 1, Math.round(rate * 1.25f));
                    }
                    if (data.arts().contains(SwordArt.CLEAR_INTENT.getId())) {
                        rate = Math.max(rate + 1, Math.round(rate * 1.35f));
                    }
                    addQi((int) (elapsedSeconds * rate));
                }
            }
            this.lastCultivateWorldTime = now;
        }
    }

    public boolean isAwakening() {
        return awakenTicks > 0;
    }

    public int getAwakenTicks() {
        return awakenTicks;
    }

    public int getCornerSpiritStoneCount() {
        int count = 0;
        for (int i = 0; i < CORNER_SLOT_COUNT; i++) {
            if (cornerItems.get(i).isOf(ModItems.SPIRIT_STONE)) {
                count++;
            }
        }
        return count;
    }

    public boolean hasAllCornerSpiritStones() {
        return getCornerSpiritStoneCount() == CORNER_SLOT_COUNT;
    }

    public boolean startAwakening(PlayerEntity player) {
        if (storedSword.isEmpty() || world == null || isAwakening()) return false;
        SwordNurtureData data = getSwordData();
        if (data == null || data.isAwakened() || !data.isOwnedBy(player)) {
            return false;
        }
        if (!hasAllCornerSpiritStones()) {
            return false;
        }

        this.awakenTicks = 1;
        this.awakeningPlayerUuid = player.getUuid();
        world.playSound(null, pos, SoundEvents.BLOCK_BEACON_POWER_SELECT, SoundCategory.BLOCKS, 1.0f, 0.8f);
        syncAndSave();
        return true;
    }

    public static void tick(World world, BlockPos pos, BlockState state, SwordAltarBlockEntity altar) {
        if (altar.guideTicks > 0) {
            altar.guideTicks--;
        }

        // 1. 启灵演出阶段
        if (altar.awakenTicks > 0) {
            if (world.isClient) {
                if (altar.awakenTicks < AWAKEN_DURATION) {
                    altar.awakenTicks++;
                }
                return;
            }
            if (world instanceof ServerWorld serverWorld) {
                if (!altar.hasSword() || !altar.hasAllCornerSpiritStones()) {
                    altar.awakenTicks = 0;
                    altar.awakeningPlayerUuid = null;
                    altar.syncAndSave();
                    return;
                }
                altar.spawnRitualParticles(serverWorld);
                altar.playRitualSounds(serverWorld);
                if (altar.awakenTicks >= AWAKEN_DURATION) {
                    altar.completeAwakening(serverWorld);
                } else {
                    altar.awakenTicks++;
                    altar.markDirty();
                }
            }
            return;
        }

        // 1.5 突破引动大道前奏阶段（按目标境界 2凝罡/3剑心/4太虚 呈现不同异象）
        if (altar.breakthroughPrepTicks > 0) {
            altar.tickFormationAnimation();
            int duration = altar.getBreakthroughPrepDuration();

            if (world.isClient) {
                if (altar.breakthroughPrepTicks < duration) {
                    altar.breakthroughPrepTicks++;
                }
                return;
            }
            if (world instanceof ServerWorld serverWorld) {
                if (!altar.hasSword()) {
                    altar.breakthroughPrepTicks = 0;
                    altar.awakeningPlayerUuid = null;
                    altar.syncAndSave();
                    return;
                }
                SwordNurtureData data = altar.getSwordData();
                int targetRealm = data != null ? data.realm() + 1 : 2;

                double cx = pos.getX() + 0.5, cy = pos.getY() + 0.7, cz = pos.getZ() + 0.5;
                float progress = (float) altar.breakthroughPrepTicks / duration;
                float a = altar.breakthroughPrepTicks * (0.45f + targetRealm * 0.08f);
                double r = 0.60 * (1.0 - progress * 0.45);

                if (targetRealm == 2) {
                    // 凝罡：青翠灵风 + 荧光星点（无粗烟）
                    serverWorld.spawnParticles(ParticleTypes.GLOW, cx + MathHelper.cos(a) * r, cy + progress * 0.55, cz + MathHelper.sin(a) * r, 1, 0.03, 0.03, 0.03, 0.01);
                    if (altar.breakthroughPrepTicks % 2 == 0) {
                        serverWorld.spawnParticles(ParticleTypes.SOUL_FIRE_FLAME, cx - MathHelper.cos(a) * r, cy + progress * 0.5, cz - MathHelper.sin(a) * r, 1, 0, 0.03, 0, 0);
                    }
                } else if (targetRealm == 3) {
                    // 剑心：纯净紫星点(REVERSE_PORTAL) + 幽紫灵焰(TRIAL_SPAWNER_DETECTION_OMINOUS) + 电弧
                    serverWorld.spawnParticles(ParticleTypes.REVERSE_PORTAL, cx + MathHelper.cos(a) * r, cy + progress * 0.75, cz + MathHelper.sin(a) * r, 2, 0.06, 0.06, 0.06, 0.02);
                    if (altar.breakthroughPrepTicks % 2 == 0) {
                        serverWorld.spawnParticles(ParticleTypes.TRIAL_SPAWNER_DETECTION_OMINOUS, cx - MathHelper.cos(a) * r, cy + progress * 0.75, cz - MathHelper.sin(a) * r, 1, 0, 0.02, 0, 0.01);
                    }
                    if (altar.breakthroughPrepTicks % 3 == 0) {
                        serverWorld.spawnParticles(ParticleTypes.ELECTRIC_SPARK, cx, cy + 0.3, cz, 3, 0.35, 0.35, 0.35, 0.06);
                    }
                    if (altar.breakthroughPrepTicks == 25) {
                        serverWorld.playSound(null, pos, SoundEvents.ENTITY_LIGHTNING_BOLT_THUNDER, SoundCategory.BLOCKS, 0.45f, 1.3f);
                    }
                } else {
                    // 太虚：金黄星芒(WAX_ON) + 逆门紫星 + 图腾星辉 + 冲霄白金剑柱
                    serverWorld.spawnParticles(ParticleTypes.WAX_ON, cx + MathHelper.cos(a) * r * 1.2, cy + progress * 0.95, cz + MathHelper.sin(a) * r * 1.2, 2, 0.05, 0.05, 0.05, 0.02);
                    serverWorld.spawnParticles(ParticleTypes.REVERSE_PORTAL, cx - MathHelper.cos(a) * r * 1.2, cy + progress * 0.95, cz - MathHelper.sin(a) * r * 1.2, 2, 0.05, 0.05, 0.05, 0.02);
                    if (altar.breakthroughPrepTicks % 2 == 0) {
                        serverWorld.spawnParticles(ParticleTypes.TOTEM_OF_UNDYING, cx, cy + 0.5, cz, 2, 0.45, 0.4, 0.45, 0.15);
                    }
                    if (altar.breakthroughPrepTicks >= 35) {
                        float h = (altar.breakthroughPrepTicks - 35) / (float) (duration - 35) * 4.8f;
                        serverWorld.spawnParticles(ParticleTypes.END_ROD, cx + MathHelper.cos(a * 1.5f) * 0.25, cy + h, cz + MathHelper.sin(a * 1.5f) * 0.25, 1, 0, 0.03, 0, 0);
                    }
                    if (altar.breakthroughPrepTicks == 30 || altar.breakthroughPrepTicks == 60) {
                        serverWorld.playSound(null, pos, SoundEvents.ENTITY_LIGHTNING_BOLT_THUNDER, SoundCategory.BLOCKS, 0.65f, 1.0f + progress * 0.3f);
                    }
                }

                // 四角灵材持续飞光入剑
                if (altar.breakthroughPrepTicks % 3 == 0) {
                    for (int i = 0; i < CORNER_SLOT_COUNT; i++) {
                        if (!altar.cornerItems.get(i).isEmpty()) {
                            double sx = cx + CORNER_WORLD_OFFSETS[i][0];
                            double sz = cz + CORNER_WORLD_OFFSETS[i][1];
                            serverWorld.spawnParticles(ParticleTypes.END_ROD, sx, pos.getY() + 0.65, sz, 0,
                                    (cx - sx) * 0.12, 0.05, (cz - sz) * 0.12, 0.8);
                        }
                    }
                }

                if (altar.breakthroughPrepTicks % 8 == 1) {
                    float pitch = 0.80f + progress * 0.90f;
                    serverWorld.playSound(null, pos, SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.BLOCKS, 1.0f, pitch);
                }

                if (altar.breakthroughPrepTicks >= duration) {
                    altar.finishBreakthroughPrep(serverWorld);
                } else {
                    altar.breakthroughPrepTicks++;
                    altar.markDirty();
                }
            }
            return;
        }

        // 2. 客户端推进圆圈过渡动画 + 生成四面八方汇聚剑身的蓝色灵气
        if (world.isClient) {
            altar.tickFormationAnimation();
            altar.spawnClientSpiritParticles(world, pos);
            return;
        }
        if (!(world instanceof ServerWorld serverWorld)) {
            return;
        }

        long now = world.getTime();

        // 每 10 tick (0.5秒) 刷新一次阵法阶位，破坏/摆好更快触发过渡动画
        if (now % 10 == 0 || altar.lastCultivateWorldTime < 0) {
            int detected = FormationHelper.detect(world, pos).getLevel();
            if (detected != altar.formationTier) {
                if (detected > altar.formationTier && altar.lastCultivateWorldTime >= 0) {
                    serverWorld.playSound(null, pos, SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.BLOCKS, 1.0f, 0.8f + detected * 0.2f);
                    if (detected >= 3) {
                        PlayerEntity nearest = serverWorld.getClosestPlayer(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 16.0, false);
                        if (nearest instanceof net.minecraft.server.network.ServerPlayerEntity sp) {
                            com.starwings.swordnurture.util.ModAdvancements.grant(sp, com.starwings.swordnurture.util.ModAdvancements.FORMATION_MASTER);
                        }
                    }
                }
                altar.formationTier = detected;
                altar.syncAndSave();
            }
        }

        // 坛上有已启灵的剑 -> 自动聚灵 & 离场时间补偿
        if (world instanceof ServerWorld sw) {
            altar.syncIndexWithServer(sw);
        }
        SwordNurtureData data = altar.getSwordData();
        if (data != null && data.isAwakened()) {
            FormationHelper.FormationTier tier = FormationHelper.FormationTier.byLevel(altar.formationTier);

            // 离线/远离区块重新加载补偿（单次最多补 3600 秒）
            if (world instanceof ServerWorld sw) {
                altar.applyOfflineCultivationCatchUp(sw);
            } else {
                altar.lastCultivateWorldTime = now;
            }

            // 每 20 tick (1秒) 聚灵一次
            if (now % 20 == 0) {
                int rate = tier.getQiPerSecond();
                if ("通玄".equals(data.temperament())) {
                    rate = Math.max(rate + 1, Math.round(rate * 1.25f));
                }
                if (data.arts().contains(SwordArt.CLEAR_INTENT.getId())) {
                    rate = Math.max(rate + 1, Math.round(rate * 1.35f));
                }
                altar.addQi(rate);
            }

            // 四角灵石缓慢吸收（每 30 秒消耗 1 颗转化为 +100 修为/灵力，期间飘出聚灵粒子）
            altar.tickCornerSpiritAbsorption(serverWorld);
        } else {
            altar.lastCultivateWorldTime = now;
            altar.cornerSpiritAbsorbTicks = 0;
        }
    }

    private void tickCornerSpiritAbsorption(ServerWorld serverWorld) {
        SwordNurtureData data = getSwordData();
        if (data == null || !data.isAwakened()) {
            cornerSpiritAbsorbTicks = 0;
            return;
        }

        SwordRealm realm = SwordRealm.byLevel(data.realm());
        boolean needCultivation = data.cultivation() < realm.getMaxCultivation();
        boolean needEnergy = data.spiritEnergy() < data.getEffectiveMaxSpiritEnergy();
        if (!needCultivation && !needEnergy) {
            cornerSpiritAbsorbTicks = 0;
            return;
        }

        int targetSlot = -1;
        for (int i = 0; i < CORNER_SLOT_COUNT; i++) {
            if (cornerItems.get(i).isOf(ModItems.SPIRIT_STONE)) {
                targetSlot = i;
                break;
            }
        }
        if (targetSlot < 0) {
            cornerSpiritAbsorbTicks = 0;
            return;
        }

        cornerSpiritAbsorbTicks++;
        if (cornerSpiritAbsorbTicks % 20 == 0) {
            double cx = pos.getX() + 0.5;
            double cz = pos.getZ() + 0.5;
            double sx = cx + CORNER_WORLD_OFFSETS[targetSlot][0];
            double sz = cz + CORNER_WORLD_OFFSETS[targetSlot][1];
            serverWorld.spawnParticles(ParticleTypes.END_ROD, sx, pos.getY() + 0.55, sz, 0,
                    (cx - sx) * 0.08, 0.03, (cz - sz) * 0.08, 0.6);
        }

        if (cornerSpiritAbsorbTicks >= CORNER_SPIRIT_ABSORB_TICKS) {
            cornerSpiritAbsorbTicks = 0;
            cornerItems.set(targetSlot, ItemStack.EMPTY);
            addQi(100);
            serverWorld.spawnParticles(ParticleTypes.END_ROD, pos.getX() + 0.5, pos.getY() + 0.6, pos.getZ() + 0.5, 8, 0.25, 0.2, 0.25, 0.02);
            serverWorld.playSound(null, pos, SoundEvents.ENTITY_EXPERIENCE_ORB_PICKUP, SoundCategory.BLOCKS, 0.5f, 1.3f);
        }
    }

    private void spawnRitualParticles(ServerWorld serverWorld) {
        float progress = (float) awakenTicks / AWAKEN_DURATION;
        double cx = pos.getX() + 0.5;
        double cy = pos.getY() + 0.28;
        double cz = pos.getZ() + 0.5;

        // 1. 双股反向旋转阵纹圆环（青色外环 + 金色内环）
        float outerAngle = awakenTicks * 0.35f;
        for (int k = 0; k < 2; k++) {
            float a = outerAngle + k * MathHelper.PI;
            serverWorld.spawnParticles(JADE_DUST, cx + MathHelper.cos(a) * 0.78, cy, cz + MathHelper.sin(a) * 0.78, 1, 0, 0, 0, 0);
            serverWorld.spawnParticles(GOLD_DUST, cx + MathHelper.cos(-a * 1.4f) * 0.45, cy + 0.03, cz + MathHelper.sin(-a * 1.4f) * 0.45, 1, 0, 0, 0, 0);
        }

        // 2. 四角向中心螺旋聚灵粒子流（前82%阶段）
        if (progress < 0.82f) {
            float t = progress / 0.82f;
            float gather = 1.0f - t * t;
            float orbit = t * t * MathHelper.TAU;
            for (int i = 0; i < CORNER_SLOT_COUNT; i++) {
                float ox = CORNER_WORLD_OFFSETS[i][0] * gather;
                float oz = CORNER_WORLD_OFFSETS[i][1] * gather;
                float rx = ox * MathHelper.cos(orbit) - oz * MathHelper.sin(orbit);
                float rz = ox * MathHelper.sin(orbit) + oz * MathHelper.cos(orbit);
                double px = cx + rx;
                double py = pos.getY() + 0.62 + t * 0.18;
                double pz = cz + rz;
                serverWorld.spawnParticles(ParticleTypes.SOUL_FIRE_FLAME, px, py, pz, 1, 0.02, 0.02, 0.02, 0.01);
                if (awakenTicks % 2 == 0) {
                    serverWorld.spawnParticles(ParticleTypes.ENCHANT, cx, pos.getY() + 0.85, cz, 1, rx * 0.6, 0.1, rz * 0.6, 0.4);
                }
            }
        }

        // 3. 中后期（30~52 tick）：双股螺旋剑气冲霄
        if (awakenTicks >= 30 && awakenTicks <= 52) {
            float h = (awakenTicks - 30) / 22.0f * 3.2f;
            float spiral = awakenTicks * 0.65f;
            for (int k = 0; k < 2; k++) {
                float a = spiral + k * MathHelper.PI;
                double r = 0.25 * (1.0 - h / 4.5);
                serverWorld.spawnParticles(ParticleTypes.END_ROD, cx + MathHelper.cos(a) * r, pos.getY() + 0.6 + h, cz + MathHelper.sin(a) * r, 1, 0, 0.02, 0, 0);
            }
            serverWorld.spawnParticles(ParticleTypes.ELECTRIC_SPARK, cx, pos.getY() + 0.75, cz, 2, 0.15, 0.2, 0.15, 0.05);
        }
    }

    private void playRitualSounds(ServerWorld serverWorld) {
        if (awakenTicks % 8 == 1 && awakenTicks < 52) {
            float pitch = 0.7f + (awakenTicks / 52.0f) * 1.0f;
            serverWorld.playSound(null, pos, SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.BLOCKS, 1.0f, pitch);
        }
    }

    private void completeAwakening(ServerWorld serverWorld) {
        SwordNurtureData data = getSwordData();
        this.awakenTicks = 0;

        if (data != null && !data.isAwakened()) {
            for (int i = 0; i < CORNER_SLOT_COUNT; i++) {
                cornerItems.set(i, ItemStack.EMPTY);
            }
            String temperament = TEMPERAMENTS.get(serverWorld.getRandom().nextInt(TEMPERAMENTS.size()));
            SwordNurtureData awakenedData = data.awaken(temperament, 100);
            storedSword.set(ModComponents.SWORD_DATA, awakenedData);

            // 启灵入【蕴芒】即赠第 1 项 1 阶神通三选一，告别前期白板期
            List<String> starterChoices = SwordArt.rollThreeChoicesForRealm(serverWorld, pos, awakenedData, List.of(), 1);
            if (!starterChoices.isEmpty()) {
                this.pendingArts.clear();
                this.pendingArts.addAll(starterChoices);
                this.pendingAwakeningChoice = true;
            }

            double cx = pos.getX() + 0.5;
            double cy = pos.getY() + 0.45;
            double cz = pos.getZ() + 0.5;

            // 露天召纯视觉天雷，室内触发耀眼灵光
            if (serverWorld.isSkyVisible(pos.up())) {
                LightningEntity lightning = EntityType.LIGHTNING_BOLT.create(serverWorld);
                if (lightning != null) {
                    lightning.refreshPositionAfterTeleport(cx, pos.getY() + 0.25, cz);
                    lightning.setCosmetic(true);
                    serverWorld.spawnEntity(lightning);
                }
            } else {
                serverWorld.spawnParticles(ParticleTypes.FLASH, cx, cy + 0.3, cz, 1, 0, 0, 0, 0);
            }

            // 360° 水平灵气冲击波
            for (int i = 0; i < 28; i++) {
                double angle = (Math.PI * 2.0 / 28.0) * i;
                double vx = Math.cos(angle) * 0.28;
                double vz = Math.sin(angle) * 0.28;
                serverWorld.spawnParticles(ParticleTypes.END_ROD, cx, cy, cz, 0, vx, 0.04, vz, 1.0);
                serverWorld.spawnParticles(ParticleTypes.SOUL_FIRE_FLAME, cx, cy, cz, 0, vx * 0.7, 0.02, vz * 0.7, 1.0);
            }
            serverWorld.spawnParticles(ParticleTypes.ENCHANT, cx, cy + 0.4, cz, 45, 0.4, 0.5, 0.4, 0.8);

            // 剑插落定 + 悠长剑鸣钟声 + 升级提示音
            serverWorld.playSound(null, pos, ModSounds.SWORD_INSERT, SoundCategory.BLOCKS, 1.0f, 0.9f);
            serverWorld.playSound(null, pos, SoundEvents.BLOCK_BELL_RESONATE, SoundCategory.BLOCKS, 1.2f, 1.2f);
            serverWorld.playSound(null, pos, SoundEvents.ENTITY_PLAYER_LEVELUP, SoundCategory.BLOCKS, 0.9f, 1.1f);

            if (awakeningPlayerUuid != null) {
                PlayerEntity owner = serverWorld.getPlayerByUuid(awakeningPlayerUuid);
                if (owner != null) {
                    owner.sendMessage(Text.literal("天雷引动，剑入【蕴芒】！先天剑格：【" + temperament + "】，请右键选取初始神通！"), true);
                    if (owner instanceof net.minecraft.server.network.ServerPlayerEntity sp) {
                        com.starwings.swordnurture.util.ModAdvancements.grant(sp, com.starwings.swordnurture.util.ModAdvancements.SWORD_AWAKENING);
                    }
                }
            }
        }

        this.awakeningPlayerUuid = null;
        syncAndSave();
    }

    public boolean addQi(int amount) {
        if (storedSword.isEmpty()) return false;
        SwordNurtureData current = getSwordData();
        if (current == null || !current.isAwakened()) {
            return false;
        }
        storedSword.set(ModComponents.SWORD_DATA, current.withAddedQi(amount));
        syncAndSave();
        return true;
    }

    // --- 四角灵材槽操作 ---

    public ItemStack getCornerItem(int slot) {
        if (slot < 0 || slot >= CORNER_SLOT_COUNT) return ItemStack.EMPTY;
        return cornerItems.get(slot);
    }

    public boolean hasCornerItem(int slot) {
        return !getCornerItem(slot).isEmpty();
    }

    public boolean setCornerItem(int slot, ItemStack stack) {
        if (slot < 0 || slot >= CORNER_SLOT_COUNT) return false;
        cornerItems.set(slot, stack);
        syncAndSave();
        return true;
    }

    public ItemStack takeCornerItem(int slot) {
        if (slot < 0 || slot >= CORNER_SLOT_COUNT) return ItemStack.EMPTY;
        ItemStack result = cornerItems.get(slot).copy();
        cornerItems.set(slot, ItemStack.EMPTY);
        syncAndSave();
        return result;
    }

    private void syncAndSave() {
        markDirty();
        if (world != null && !world.isClient) {
            world.updateListeners(pos, getCachedState(), getCachedState(), Block.NOTIFY_ALL);
        }
    }

    @Override
    protected void writeNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup registryLookup) {
        super.writeNbt(nbt, registryLookup);
        if (!storedSword.isEmpty()) {
            nbt.put("StoredSword", storedSword.encode(registryLookup));
        }
        for (int i = 0; i < CORNER_SLOT_COUNT; i++) {
            ItemStack corner = cornerItems.get(i);
            if (!corner.isEmpty()) {
                nbt.put("Corner" + i, corner.encode(registryLookup));
            }
        }
        nbt.putInt("AwakenTicks", awakenTicks);
        if (awakeningPlayerUuid != null) {
            nbt.putUuid("AwakeningPlayer", awakeningPlayerUuid);
        }
        nbt.putInt("FormationTier", formationTier);
        nbt.putLong("LastCultivateTime", lastCultivateWorldTime);

        nbt.putInt("GuideTicks", guideTicks);
        nbt.putInt("GuideTier", guideTier);

        if (!pendingArts.isEmpty()) {
            nbt.putString("PendingArts", String.join(",", pendingArts));
        }
        if (pendingAwakeningChoice) {
            nbt.putBoolean("PendingAwakeningChoice", true);
        }

        nbt.putInt("BreakthroughPrepTicks", breakthroughPrepTicks);
    }

    @Override
    protected void readNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup registryLookup) {
        super.readNbt(nbt, registryLookup);
        if (nbt.contains("StoredSword", NbtElement.COMPOUND_TYPE)) {
            this.storedSword = ItemStack.fromNbt(registryLookup, nbt.getCompound("StoredSword"))
                    .orElse(ItemStack.EMPTY);
        } else {
            this.storedSword = ItemStack.EMPTY;
        }

        for (int i = 0; i < CORNER_SLOT_COUNT; i++) {
            String key = "Corner" + i;
            if (nbt.contains(key, NbtElement.COMPOUND_TYPE)) {
                cornerItems.set(i, ItemStack.fromNbt(registryLookup, nbt.getCompound(key))
                        .orElse(ItemStack.EMPTY));
            } else {
                cornerItems.set(i, ItemStack.EMPTY);
            }
        }

        this.awakenTicks = nbt.getInt("AwakenTicks");
        this.awakeningPlayerUuid = nbt.containsUuid("AwakeningPlayer") ? nbt.getUuid("AwakeningPlayer") : null;
        this.formationTier = nbt.getInt("FormationTier");
        this.lastCultivateWorldTime = nbt.contains("LastCultivateTime", NbtElement.LONG_TYPE) ? nbt.getLong("LastCultivateTime") : -1L;

        this.guideTicks = nbt.getInt("GuideTicks");
        this.guideTier = nbt.contains("GuideTier", NbtElement.INT_TYPE) ? nbt.getInt("GuideTier") : 1;

        this.pendingArts.clear();
        this.pendingAwakeningChoice = nbt.getBoolean("PendingAwakeningChoice");
        if (nbt.contains("PendingArts", NbtElement.STRING_TYPE)) {
            String raw = nbt.getString("PendingArts");
            if (!raw.isEmpty()) {
                for (String s : raw.split(",")) {
                    if (!s.isEmpty()) this.pendingArts.add(s);
                }
            }
        }

        this.breakthroughPrepTicks = nbt.getInt("BreakthroughPrepTicks");
    }

    @Nullable
    @Override
    public Packet<ClientPlayPacketListener> toUpdatePacket() {
        return BlockEntityUpdateS2CPacket.create(this);
    }

    @Override
    public NbtCompound toInitialChunkDataNbt(RegistryWrapper.WrapperLookup registryLookup) {
        return createNbt(registryLookup);
    }

    public int getFormationTier() { return formationTier; }
}
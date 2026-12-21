package com.starwings.swordnurture.block.entity;

import com.starwings.swordnurture.component.SwordArt;
import com.starwings.swordnurture.component.SwordNurtureData;
import com.starwings.swordnurture.component.SwordRealm;
import com.starwings.swordnurture.registry.ModBlockEntities;
import com.starwings.swordnurture.registry.ModComponents;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtString;
import net.minecraft.network.listener.ClientPlayPacketListener;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.s2c.play.BlockEntityUpdateS2CPacket;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.collection.DefaultedList;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.World;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 「悟剑碑」方块实体：
 * <ul>
 *     <li>存放一把已启灵的本命剑与最多 4 枚流派引导道印；</li>
 *     <li>消耗「悟剑玉」触发 3 秒「碑文引灵」觉醒演出，随后展开三张浮空金纸，准星对准直接右键铭刻；</li>
 *     <li>消耗「忘尘露」洗去剑上最后一项神通并腾出空槽。</li>
 * </ul>
 */
public class SwordSteleBlockEntity extends BlockEntity {
    public static final int SEAL_SLOTS = 4;
    public static final int INSIGHT_PREP_DURATION = 60;
    public static final int PAPER_REVEAL_DURATION = 16;

    private ItemStack storedSword = ItemStack.EMPTY;
    private final DefaultedList<ItemStack> seals = DefaultedList.ofSize(SEAL_SLOTS, ItemStack.EMPTY);
    private final List<String> pendingArts = new ArrayList<>();
    private boolean preparingInsight = false;
    private int insightPrepTicks = 0;
    private int paperRevealTicks = 0;
    private UUID ritualOwnerUuid = null;

    public SwordSteleBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.SWORD_STELE, pos, state);
    }

    public static void tick(World world, BlockPos pos, BlockState state, SwordSteleBlockEntity stele) {
        if (stele.preparingInsight) {
            stele.insightPrepTicks++;
            if (!world.isClient && world instanceof ServerWorld sw) {
                float t = Math.min(1.0f, stele.insightPrepTicks / (float) INSIGHT_PREP_DURATION);
                double cx = pos.getX() + 0.5;
                double cy = pos.getY() + 0.9 + t * 0.75;
                double cz = pos.getZ() + 0.5;

                // 螺旋上升的青蓝碑文剑意粒子
                double angle = stele.insightPrepTicks * 0.42;
                double radius = MathHelper.lerp(t, 0.95, 0.12);
                for (int arm = 0; arm < 2; arm++) {
                    double a = angle + arm * Math.PI;
                    double px = cx + Math.cos(a) * radius;
                    double pz = cz + Math.sin(a) * radius;
                    sw.spawnParticles(ParticleTypes.SOUL_FIRE_FLAME, px, pos.getY() + 0.4 + t * 1.4, pz, 1, 0.02, 0.04, 0.02, 0.01);
                }
                if (stele.insightPrepTicks % 2 == 0) {
                    sw.spawnParticles(ParticleTypes.ENCHANT, cx, cy, cz, 5, 0.45, 0.4, 0.45, 0.35);
                }
                if (stele.insightPrepTicks % 6 == 0) {
                    sw.spawnParticles(ParticleTypes.END_ROD, cx, cy, cz, 2, 0.18, 0.25, 0.18, 0.03);
                }
                if (stele.insightPrepTicks % 12 == 0) {
                    sw.playSound(null, pos, SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.BLOCKS, 0.9f, 0.85f + t * 0.7f);
                }

                if (stele.insightPrepTicks >= INSIGHT_PREP_DURATION) {
                    stele.finishInsightPrep(sw);
                }
            }
            return;
        }

        if (!stele.pendingArts.isEmpty() && stele.paperRevealTicks < PAPER_REVEAL_DURATION) {
            stele.paperRevealTicks++;
        }
    }

    private void finishInsightPrep(ServerWorld serverWorld) {
        this.preparingInsight = false;
        this.insightPrepTicks = 0;

        SwordNurtureData data = storedSword.get(ModComponents.SWORD_DATA);
        if (data == null || !hasSword()) {
            syncAndSave();
            return;
        }

        List<String> rolled = SwordArt.rollThreeChoicesForRealm(serverWorld, pos, data, seals, data.realm());
        for (int i = 0; i < SEAL_SLOTS; i++) {
            seals.set(i, ItemStack.EMPTY);
        }

        this.pendingArts.clear();
        this.pendingArts.addAll(rolled);
        this.paperRevealTicks = 0;

        double cx = pos.getX() + 0.5;
        double cy = pos.getY() + 1.55;
        double cz = pos.getZ() + 0.5;
        serverWorld.spawnParticles(ParticleTypes.END_ROD, cx, cy, cz, 42, 0.45, 0.45, 0.45, 0.11);
        serverWorld.spawnParticles(ParticleTypes.SOUL_FIRE_FLAME, cx, cy, cz, 26, 0.55, 0.35, 0.55, 0.06);
        serverWorld.spawnParticles(ParticleTypes.ENCHANT, cx, cy, cz, 45, 0.6, 0.5, 0.6, 0.5);
        serverWorld.playSound(null, pos, SoundEvents.BLOCK_BEACON_POWER_SELECT, SoundCategory.BLOCKS, 1.0f, 1.2f);
        serverWorld.playSound(null, pos, SoundEvents.ENTITY_PLAYER_LEVELUP, SoundCategory.BLOCKS, 0.8f, 1.35f);

        if (ritualOwnerUuid != null) {
            PlayerEntity owner = serverWorld.getPlayerByUuid(ritualOwnerUuid);
            if (owner != null) {
                if (pendingArts.isEmpty()) {
                    owner.sendMessage(Text.literal("无可悟新神通").formatted(Formatting.GRAY), true);
                } else {
                    owner.sendMessage(Text.literal("碑韵显化").formatted(Formatting.GOLD), true);
                }
            }
        }
        syncAndSave();
    }

    public ItemStack getStoredSword() {
        return storedSword;
    }

    public boolean hasSword() {
        return !storedSword.isEmpty();
    }

    public void setStoredSword(ItemStack stack) {
        this.storedSword = stack == null ? ItemStack.EMPTY : stack;
        this.pendingArts.clear();
        this.preparingInsight = false;
        this.insightPrepTicks = 0;
        this.paperRevealTicks = 0;
        syncAndSave();
    }

    public DefaultedList<ItemStack> getSeals() {
        return seals;
    }

    public boolean addSeal(ItemStack stack) {
        for (int i = 0; i < SEAL_SLOTS; i++) {
            if (seals.get(i).isEmpty()) {
                seals.set(i, stack.copyWithCount(1));
                syncAndSave();
                return true;
            }
        }
        return false;
    }

    public ItemStack removeLastSeal() {
        for (int i = SEAL_SLOTS - 1; i >= 0; i--) {
            if (!seals.get(i).isEmpty()) {
                ItemStack taken = seals.get(i);
                seals.set(i, ItemStack.EMPTY);
                syncAndSave();
                return taken;
            }
        }
        return ItemStack.EMPTY;
    }

    public boolean isPreparingInsight() {
        return preparingInsight;
    }

    public float getInsightPrepProgress(float tickDelta) {
        if (!preparingInsight) return 0f;
        return Math.min(1.0f, (insightPrepTicks + tickDelta) / (float) INSIGHT_PREP_DURATION);
    }

    public float getPaperRevealProgress(float tickDelta) {
        if (pendingArts.isEmpty()) return 0f;
        return Math.min(1.0f, (paperRevealTicks + tickDelta) / (float) PAPER_REVEAL_DURATION);
    }

    public boolean hasPendingInsight() {
        return !pendingArts.isEmpty();
    }

    public List<String> getPendingArts() {
        return pendingArts;
    }

    /**
     * 消耗「悟剑玉」开启 3 秒碑文引灵蓄力，结束后展开三张浮空悟道金纸。
     */
    public boolean startInsight(PlayerEntity player) {
        if (!(world instanceof ServerWorld serverWorld) || !hasSword()) {
            return false;
        }
        if (preparingInsight) {
            player.sendMessage(Text.literal("悟剑碑道韵正在汇聚，请静候...").formatted(Formatting.AQUA), true);
            return false;
        }
        if (hasPendingInsight()) {
            player.sendMessage(Text.literal("请将准星对准上方浮空金纸，直接右键铭刻神通！").formatted(Formatting.GOLD), true);
            return false;
        }
        SwordNurtureData data = storedSword.get(ModComponents.SWORD_DATA);
        if (data == null || !data.isAwakened()) {
            player.sendMessage(Text.literal("只有已启灵的本命剑方可在悟剑碑悟道！").formatted(Formatting.RED), true);
            return false;
        }
        if (!data.isOwnedBy(player)) {
            player.sendMessage(Text.literal("非此剑之主，无法代其悟道！").formatted(Formatting.RED), true);
            return false;
        }
        SwordRealm realm = SwordRealm.byLevel(data.realm());
        if (data.arts().size() >= realm.getMaxSlots()) {
            player.sendMessage(Text.literal("槽位已满 " + data.arts().size() + "/" + realm.getMaxSlots()).formatted(Formatting.YELLOW), true);
            return false;
        }
        List<String> previewRoll = SwordArt.rollThreeChoicesForRealm(serverWorld, pos, data, seals, data.realm());
        if (previewRoll.isEmpty()) {
            player.sendMessage(Text.literal("当前境界已无可领悟的新神通！").formatted(Formatting.GRAY), true);
            return false;
        }

        this.preparingInsight = true;
        this.insightPrepTicks = 0;
        this.ritualOwnerUuid = player.getUuid();
        this.pendingArts.clear();
        this.paperRevealTicks = 0;

        serverWorld.playSound(null, pos, SoundEvents.BLOCK_ENCHANTMENT_TABLE_USE, SoundCategory.BLOCKS, 1.0f, 1.05f);
        serverWorld.playSound(null, pos, SoundEvents.BLOCK_BEACON_ACTIVATE, SoundCategory.BLOCKS, 0.85f, 1.2f);
        player.sendMessage(Text.literal("碑文共鸣...").formatted(Formatting.AQUA), true);
        syncAndSave();
        return true;
    }

    /**
     * 玩家准星对准指定浮空金纸并右键直接铭刻。
     */
    public boolean confirmSelection(PlayerEntity player, int choiceIndex) {
        if (!(world instanceof ServerWorld serverWorld) || !hasPendingInsight() || !hasSword()) {
            return false;
        }
        if (choiceIndex < 0 || choiceIndex >= pendingArts.size()) {
            return false;
        }
        SwordNurtureData data = storedSword.get(ModComponents.SWORD_DATA);
        if (data == null || !data.isOwnedBy(player)) {
            player.sendMessage(Text.literal("非此剑之主，无法铭刻其神通！").formatted(Formatting.RED), true);
            return false;
        }
        String chosenId = pendingArts.get(choiceIndex);
        SwordArt art = SwordArt.byId(chosenId);

        SwordNurtureData updated = data.withAddedArt(chosenId);
        storedSword.set(ModComponents.SWORD_DATA, updated);
        pendingArts.clear();
        paperRevealTicks = 0;
        syncAndSave();

        double cx = pos.getX() + 0.5, cy = pos.getY() + 1.2, cz = pos.getZ() + 0.5;
        serverWorld.spawnParticles(ParticleTypes.END_ROD, cx, cy, cz, 36, 0.45, 0.45, 0.45, 0.08);
        serverWorld.spawnParticles(ParticleTypes.SOUL_FIRE_FLAME, cx, cy, cz, 20, 0.35, 0.35, 0.35, 0.05);
        serverWorld.playSound(null, pos, SoundEvents.ENTITY_PLAYER_LEVELUP, SoundCategory.BLOCKS, 1.0f, 1.25f);
        if (art != null) {
            player.sendMessage(Text.literal("铭刻 · " + art.getDisplayName()).formatted(Formatting.GOLD), true);
        }
        if (player instanceof net.minecraft.server.network.ServerPlayerEntity sp) {
            com.starwings.swordnurture.util.ModAdvancements.grant(sp, com.starwings.swordnurture.util.ModAdvancements.SWORD_STELE_INSIGHT);
            if (art == SwordArt.CLOUD_TILT_SWORD) {
                com.starwings.swordnurture.util.ModAdvancements.grant(sp, com.starwings.swordnurture.util.ModAdvancements.CLOUD_TILT);
            }
        }
        return true;
    }

    /**
     * 消耗「忘尘露」洗去剑上最后一项神通。
     */
    public boolean cleanseLastArt(PlayerEntity player) {
        if (!(world instanceof ServerWorld serverWorld) || !hasSword() || preparingInsight) {
            return false;
        }
        SwordNurtureData data = storedSword.get(ModComponents.SWORD_DATA);
        if (data == null || !data.isAwakened() || !data.isOwnedBy(player)) {
            player.sendMessage(Text.literal("需先供奉已启灵的本命剑！").formatted(Formatting.RED), true);
            return false;
        }
        if (data.arts().isEmpty()) {
            player.sendMessage(Text.literal("此剑尚未铭刻任何神通，无需洗剑！").formatted(Formatting.GRAY), true);
            return false;
        }
        String removedId = data.arts().get(data.arts().size() - 1);
        SwordArt removed = SwordArt.byId(removedId);
        SwordNurtureData updated = data.withRemovedLastArt();
        storedSword.set(ModComponents.SWORD_DATA, updated);
        pendingArts.clear();
        paperRevealTicks = 0;
        syncAndSave();

        double cx = pos.getX() + 0.5, cy = pos.getY() + 1.0, cz = pos.getZ() + 0.5;
        serverWorld.spawnParticles(ParticleTypes.SPLASH, cx, cy, cz, 30, 0.35, 0.35, 0.35, 0.08);
        serverWorld.playSound(null, pos, SoundEvents.ITEM_BUCKET_EMPTY, SoundCategory.BLOCKS, 0.9f, 1.25f);
        player.sendMessage(
                Text.literal("洗去 · " + (removed != null ? removed.getDisplayName() : removedId)).formatted(Formatting.AQUA),
                true
        );
        return true;
    }

    public void syncAndSave() {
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
        NbtList sealList = new NbtList();
        for (int i = 0; i < SEAL_SLOTS; i++) {
            NbtCompound slotTag = new NbtCompound();
            if (!seals.get(i).isEmpty()) {
                slotTag.put("Item", seals.get(i).encode(registryLookup));
            }
            sealList.add(slotTag);
        }
        nbt.put("Seals", sealList);

        NbtList artList = new NbtList();
        for (String id : pendingArts) {
            artList.add(NbtString.of(id));
        }
        nbt.put("PendingArts", artList);
        nbt.putBoolean("PreparingInsight", preparingInsight);
        nbt.putInt("InsightPrepTicks", insightPrepTicks);
        nbt.putInt("PaperRevealTicks", paperRevealTicks);
        if (ritualOwnerUuid != null) {
            nbt.putUuid("RitualOwner", ritualOwnerUuid);
        }
    }

    @Override
    protected void readNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup registryLookup) {
        super.readNbt(nbt, registryLookup);
        storedSword = nbt.contains("StoredSword", NbtElement.COMPOUND_TYPE)
                ? ItemStack.fromNbt(registryLookup, nbt.getCompound("StoredSword")).orElse(ItemStack.EMPTY)
                : ItemStack.EMPTY;

        for (int i = 0; i < SEAL_SLOTS; i++) {
            seals.set(i, ItemStack.EMPTY);
        }
        if (nbt.contains("Seals", NbtElement.LIST_TYPE)) {
            NbtList sealList = nbt.getList("Seals", NbtElement.COMPOUND_TYPE);
            for (int i = 0; i < Math.min(SEAL_SLOTS, sealList.size()); i++) {
                NbtCompound slotTag = sealList.getCompound(i);
                if (slotTag.contains("Item", NbtElement.COMPOUND_TYPE)) {
                    seals.set(i, ItemStack.fromNbt(registryLookup, slotTag.getCompound("Item")).orElse(ItemStack.EMPTY));
                }
            }
        }

        pendingArts.clear();
        if (nbt.contains("PendingArts", NbtElement.LIST_TYPE)) {
            NbtList artList = nbt.getList("PendingArts", NbtElement.STRING_TYPE);
            for (int i = 0; i < artList.size(); i++) {
                pendingArts.add(artList.getString(i));
            }
        }
        preparingInsight = nbt.getBoolean("PreparingInsight");
        insightPrepTicks = nbt.getInt("InsightPrepTicks");
        paperRevealTicks = nbt.getInt("PaperRevealTicks");
        ritualOwnerUuid = nbt.containsUuid("RitualOwner") ? nbt.getUuid("RitualOwner") : null;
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
}

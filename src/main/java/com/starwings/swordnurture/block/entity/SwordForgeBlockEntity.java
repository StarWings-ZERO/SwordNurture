package com.starwings.swordnurture.block.entity;

import com.starwings.swordnurture.component.SwordNurtureData;
import com.starwings.swordnurture.registry.ModBlockEntities;
import com.starwings.swordnurture.registry.ModComponents;
import com.starwings.swordnurture.registry.ModItems;
import com.starwings.swordnurture.screen.SwordForgeScreenHandler;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.ItemEnchantmentsComponent;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.inventory.Inventories;
import net.minecraft.inventory.Inventory;
import net.minecraft.item.ItemStack;
import net.minecraft.item.SwordItem;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.network.listener.ClientPlayPacketListener;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.s2c.play.BlockEntityUpdateS2CPacket;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.screen.NamedScreenHandlerFactory;
import net.minecraft.screen.PropertyDelegate;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.collection.DefaultedList;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.jetbrains.annotations.Nullable;

/**
 * 「铸剑炉」方块实体：
 * <ul>
 *     <li>槽 0：已血契本命剑（单放时炉火缓慢自动修复耐久）；</li>
 *     <li>槽 1：未绑定的目标新剑（兼容原版及任意模组剑）；</li>
 *     <li>槽 2：灵石燃料（每次重铸消耗 2 颗）；</li>
 *     <li>槽 3：剑胎蜕变成品槽。</li>
 * </ul>
 */
public class SwordForgeBlockEntity extends BlockEntity implements NamedScreenHandlerFactory, Inventory {
    public static final int SLOT_BOUND_SWORD = 0;
    public static final int SLOT_NEW_SWORD = 1;
    public static final int SLOT_SPIRIT_STONE = 2;
    public static final int SLOT_OUTPUT = 3;
    public static final int INVENTORY_SIZE = 4;

    public static final int FORGE_DURATION = 60;
    public static final int SPIRIT_STONE_COST = 2;

    private final DefaultedList<ItemStack> items = DefaultedList.ofSize(INVENTORY_SIZE, ItemStack.EMPTY);
    private boolean forging = false;
    private int forgeTicks = 0;
    private int repairCounter = 0;

    private final PropertyDelegate propertyDelegate = new PropertyDelegate() {
        @Override
        public int get(int index) {
            return switch (index) {
                case 0 -> forgeTicks;
                case 1 -> FORGE_DURATION;
                case 2 -> forging ? 1 : 0;
                default -> 0;
            };
        }

        @Override
        public void set(int index, int value) {
            switch (index) {
                case 0 -> forgeTicks = value;
                case 2 -> forging = value != 0;
                default -> {}
            }
        }

        @Override
        public int size() {
            return 3;
        }
    };

    public SwordForgeBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.SWORD_FORGE, pos, state);
    }

    public static boolean isSwordItem(ItemStack stack) {
        return !stack.isEmpty() && (stack.getItem() instanceof SwordItem || stack.isIn(ItemTags.SWORDS));
    }

    public static void tick(World world, BlockPos pos, BlockState state, SwordForgeBlockEntity forge) {
        if (forge.forging) {
            if (!forge.hasValidForgeInputs()) {
                forge.forging = false;
                forge.forgeTicks = 0;
                forge.syncAndSave();
                return;
            }
            forge.forgeTicks++;
            if (!world.isClient && world instanceof ServerWorld sw) {
                double cx = pos.getX() + 0.5;
                double cy = pos.getY() + 0.92;
                double cz = pos.getZ() + 0.5;
                sw.spawnParticles(ParticleTypes.FLAME, cx, cy, cz, 2, 0.22, 0.12, 0.22, 0.03);
                sw.spawnParticles(ParticleTypes.SOUL_FIRE_FLAME, cx, cy + 0.15, cz, 2, 0.25, 0.18, 0.25, 0.03);
                if (forge.forgeTicks % 5 == 0) {
                    sw.spawnParticles(ParticleTypes.LAVA, cx, cy, cz, 1, 0.15, 0.08, 0.15, 0.02);
                }
                if (forge.forgeTicks == 18 || forge.forgeTicks == 38 || forge.forgeTicks == 54) {
                    sw.playSound(null, pos, SoundEvents.BLOCK_ANVIL_USE, SoundCategory.BLOCKS, 0.75f, 1.0f + forge.forgeTicks * 0.008f);
                }
                if (forge.forgeTicks >= FORGE_DURATION) {
                    forge.finishReforge(sw);
                }
            }
            return;
        }

        // 常态炉火温养：自动缓慢修复炉中本命剑耐久
        if (!world.isClient && world instanceof ServerWorld sw) {
            ItemStack bound = forge.items.get(SLOT_BOUND_SWORD);
            if (!bound.isEmpty() && bound.contains(ModComponents.SWORD_DATA) && bound.isDamaged()) {
                forge.repairCounter++;
                if (forge.repairCounter >= 10) {
                    forge.repairCounter = 0;
                    bound.setDamage(Math.max(0, bound.getDamage() - 2));
                    forge.markDirty();
                    sw.spawnParticles(ParticleTypes.SOUL_FIRE_FLAME,
                            pos.getX() + 0.5, pos.getY() + 0.95, pos.getZ() + 0.5,
                            1, 0.18, 0.08, 0.18, 0.01);
                }
            } else {
                forge.repairCounter = 0;
            }
        }
    }

    public boolean hasValidForgeInputs() {
        ItemStack bound = items.get(SLOT_BOUND_SWORD);
        ItemStack target = items.get(SLOT_NEW_SWORD);
        ItemStack fuel = items.get(SLOT_SPIRIT_STONE);
        ItemStack out = items.get(SLOT_OUTPUT);
        return !bound.isEmpty() && bound.contains(ModComponents.SWORD_DATA)
                && isSwordItem(target) && !target.contains(ModComponents.SWORD_DATA)
                && fuel.isOf(ModItems.SPIRIT_STONE) && fuel.getCount() >= SPIRIT_STONE_COST
                && out.isEmpty();
    }

    public boolean startReforge(PlayerEntity player) {
        if (world == null || world.isClient || forging) {
            return false;
        }
        if (!hasValidForgeInputs()) {
            player.sendMessage(Text.literal("请依次放入：本命剑 + 未绑定新剑 + 至少 2 颗灵石，并保持成品槽为空！").formatted(Formatting.YELLOW), true);
            return false;
        }
        ItemStack bound = items.get(SLOT_BOUND_SWORD);
        SwordNurtureData data = bound.get(ModComponents.SWORD_DATA);
        if (data == null || !data.isOwnedBy(player)) {
            player.sendMessage(Text.literal("非此剑血契之主，无法代其重铸剑胎！").formatted(Formatting.RED), true);
            return false;
        }
        this.forging = true;
        this.forgeTicks = 0;
        world.playSound(null, pos, SoundEvents.BLOCK_ANVIL_PLACE, SoundCategory.BLOCKS, 0.85f, 1.05f);
        world.playSound(null, pos, SoundEvents.ITEM_FIRECHARGE_USE, SoundCategory.BLOCKS, 0.7f, 1.2f);
        syncAndSave();
        return true;
    }

    private void finishReforge(ServerWorld sw) {
        this.forging = false;
        this.forgeTicks = 0;

        ItemStack oldSword = items.get(SLOT_BOUND_SWORD);
        ItemStack newSword = items.get(SLOT_NEW_SWORD);
        ItemStack fuel = items.get(SLOT_SPIRIT_STONE);
        if (!hasValidForgeInputs()) {
            syncAndSave();
            return;
        }

        SwordNurtureData data = oldSword.get(ModComponents.SWORD_DATA);
        ItemStack result = newSword.copyWithCount(1);
        if (data != null) {
            result.set(ModComponents.SWORD_DATA, data);
        }

        // 保留原剑自定义命名（若新剑未单独命名）
        Text customName = oldSword.get(DataComponentTypes.CUSTOM_NAME);
        if (customName != null && !result.contains(DataComponentTypes.CUSTOM_NAME)) {
            result.set(DataComponentTypes.CUSTOM_NAME, customName);
        }

        // 智能合并双剑附魔（保留更高等级）
        ItemEnchantmentsComponent oldEnch = EnchantmentHelper.getEnchantments(oldSword);
        if (!oldEnch.isEmpty()) {
            EnchantmentHelper.apply(result, builder -> {
                for (RegistryEntry<Enchantment> entry : oldEnch.getEnchantments()) {
                    int oldLv = oldEnch.getLevel(entry);
                    int curLv = builder.getLevel(entry);
                    if (oldLv > curLv) {
                        builder.set(entry, oldLv);
                    }
                }
            });
        }

        items.set(SLOT_BOUND_SWORD, ItemStack.EMPTY);
        items.set(SLOT_NEW_SWORD, ItemStack.EMPTY);
        fuel.decrement(SPIRIT_STONE_COST);
        if (fuel.isEmpty()) {
            items.set(SLOT_SPIRIT_STONE, ItemStack.EMPTY);
        }
        items.set(SLOT_OUTPUT, result);

        double cx = pos.getX() + 0.5, cy = pos.getY() + 1.05, cz = pos.getZ() + 0.5;
        sw.spawnParticles(ParticleTypes.END_ROD, cx, cy, cz, 32, 0.35, 0.35, 0.35, 0.08);
        sw.spawnParticles(ParticleTypes.SOUL_FIRE_FLAME, cx, cy, cz, 24, 0.35, 0.25, 0.35, 0.05);
        sw.playSound(null, pos, SoundEvents.BLOCK_SMITHING_TABLE_USE, SoundCategory.BLOCKS, 1.0f, 1.1f);
        sw.playSound(null, pos, SoundEvents.ENTITY_PLAYER_LEVELUP, SoundCategory.BLOCKS, 0.85f, 1.3f);
        if (data != null && data.ownerUuid() != null && sw.getPlayerByUuid(data.ownerUuid()) instanceof net.minecraft.server.network.ServerPlayerEntity sp) {
            com.starwings.swordnurture.util.ModAdvancements.grant(sp, com.starwings.swordnurture.util.ModAdvancements.REFORGE_SWORD);
        }
        syncAndSave();
    }

    public boolean isForging() {
        return forging;
    }

    public float getForgeProgress(float tickDelta) {
        if (!forging) return 0f;
        return Math.min(1.0f, (forgeTicks + tickDelta) / (float) FORGE_DURATION);
    }

    public ItemStack getDisplaySword() {
        if (!items.get(SLOT_OUTPUT).isEmpty()) return items.get(SLOT_OUTPUT);
        return items.get(SLOT_BOUND_SWORD);
    }

    public ItemStack getTargetSword() {
        return items.get(SLOT_NEW_SWORD);
    }

    public void syncAndSave() {
        markDirty();
        if (world != null && !world.isClient) {
            world.updateListeners(pos, getCachedState(), getCachedState(), Block.NOTIFY_ALL);
        }
    }

    @Override
    public Text getDisplayName() {
        return Text.translatable("block.swordnurture.sword_forge");
    }

    @Nullable
    @Override
    public ScreenHandler createMenu(int syncId, PlayerInventory playerInventory, PlayerEntity player) {
        return new SwordForgeScreenHandler(syncId, playerInventory, this, this.propertyDelegate);
    }

    // --- Inventory ---
    @Override
    public int size() {
        return INVENTORY_SIZE;
    }

    @Override
    public boolean isEmpty() {
        for (ItemStack s : items) {
            if (!s.isEmpty()) return false;
        }
        return true;
    }

    @Override
    public ItemStack getStack(int slot) {
        return items.get(slot);
    }

    @Override
    public ItemStack removeStack(int slot, int amount) {
        ItemStack res = Inventories.splitStack(items, slot, amount);
        if (!res.isEmpty()) {
            syncAndSave();
        }
        return res;
    }

    @Override
    public ItemStack removeStack(int slot) {
        ItemStack res = Inventories.removeStack(items, slot);
        if (!res.isEmpty()) {
            syncAndSave();
        }
        return res;
    }

    @Override
    public void setStack(int slot, ItemStack stack) {
        items.set(slot, stack);
        if (stack.getCount() > getMaxCountPerStack()) {
            stack.setCount(getMaxCountPerStack());
        }
        syncAndSave();
    }

    @Override
    public boolean canPlayerUse(PlayerEntity player) {
        return Inventory.canPlayerUse(this, player);
    }

    @Override
    public void clear() {
        items.clear();
        syncAndSave();
    }

    @Override
    protected void writeNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup registryLookup) {
        super.writeNbt(nbt, registryLookup);
        Inventories.writeNbt(nbt, items, registryLookup);
        nbt.putBoolean("Forging", forging);
        nbt.putInt("ForgeTicks", forgeTicks);
    }

    @Override
    protected void readNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup registryLookup) {
        super.readNbt(nbt, registryLookup);
        items.clear();
        Inventories.readNbt(nbt, items, registryLookup);
        forging = nbt.getBoolean("Forging");
        forgeTicks = nbt.getInt("ForgeTicks");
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

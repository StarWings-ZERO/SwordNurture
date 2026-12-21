package com.starwings.swordnurture.screen;

import com.starwings.swordnurture.block.entity.SwordForgeBlockEntity;
import com.starwings.swordnurture.registry.ModComponents;
import com.starwings.swordnurture.registry.ModItems;
import com.starwings.swordnurture.registry.ModScreenHandlers;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.inventory.Inventory;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.ArrayPropertyDelegate;
import net.minecraft.screen.PropertyDelegate;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;

/**
 * 「铸剑炉」4 槽位 UI 交互容器。
 */
public class SwordForgeScreenHandler extends ScreenHandler {
    public static final int BUTTON_START_REFORGE = 0;

    private final Inventory inventory;
    private final PropertyDelegate propertyDelegate;

    public SwordForgeScreenHandler(int syncId, PlayerInventory playerInventory) {
        this(syncId, playerInventory, new SimpleInventory(SwordForgeBlockEntity.INVENTORY_SIZE), new ArrayPropertyDelegate(3));
    }

    public SwordForgeScreenHandler(int syncId, PlayerInventory playerInventory, Inventory inventory, PropertyDelegate propertyDelegate) {
        super(ModScreenHandlers.SWORD_FORGE, syncId);
        checkSize(inventory, SwordForgeBlockEntity.INVENTORY_SIZE);
        this.inventory = inventory;
        this.propertyDelegate = propertyDelegate;
        this.addProperties(propertyDelegate);

        // 0: 本命剑槽 (左)
        this.addSlot(new Slot(inventory, SwordForgeBlockEntity.SLOT_BOUND_SWORD, 24, 42) {
            @Override
            public boolean canInsert(ItemStack stack) {
                return !isForging() && stack.contains(ModComponents.SWORD_DATA);
            }

            @Override
            public boolean canTakeItems(PlayerEntity playerEntity) {
                return !isForging();
            }

            @Override
            public int getMaxItemCount() {
                return 1;
            }
        });

        // 1: 新剑体槽 (中上)
        this.addSlot(new Slot(inventory, SwordForgeBlockEntity.SLOT_NEW_SWORD, 64, 28) {
            @Override
            public boolean canInsert(ItemStack stack) {
                return !isForging() && SwordForgeBlockEntity.isSwordItem(stack) && !stack.contains(ModComponents.SWORD_DATA);
            }

            @Override
            public boolean canTakeItems(PlayerEntity playerEntity) {
                return !isForging();
            }

            @Override
            public int getMaxItemCount() {
                return 1;
            }
        });

        // 2: 灵石燃料槽 (中下)
        this.addSlot(new Slot(inventory, SwordForgeBlockEntity.SLOT_SPIRIT_STONE, 64, 60) {
            @Override
            public boolean canInsert(ItemStack stack) {
                return stack.isOf(ModItems.SPIRIT_STONE);
            }

            @Override
            public boolean canTakeItems(PlayerEntity playerEntity) {
                return !isForging();
            }
        });

        // 3: 成品槽 (右)
        this.addSlot(new Slot(inventory, SwordForgeBlockEntity.SLOT_OUTPUT, 140, 42) {
            @Override
            public boolean canInsert(ItemStack stack) {
                return false;
            }
        });

        // 玩家背包 (3x9)
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                this.addSlot(new Slot(playerInventory, col + row * 9 + 9, 8 + col * 18, 106 + row * 18));
            }
        }
        // 玩家快捷栏 (9)
        for (int col = 0; col < 9; col++) {
            this.addSlot(new Slot(playerInventory, col, 8 + col * 18, 164));
        }
    }

    public boolean isForging() {
        return propertyDelegate.get(2) != 0;
    }

    public float getForgeProgress() {
        int total = Math.max(1, propertyDelegate.get(1));
        return Math.min(1.0f, propertyDelegate.get(0) / (float) total);
    }

    public boolean canClickReforge() {
        if (isForging()) return false;
        ItemStack bound = inventory.getStack(SwordForgeBlockEntity.SLOT_BOUND_SWORD);
        ItemStack target = inventory.getStack(SwordForgeBlockEntity.SLOT_NEW_SWORD);
        ItemStack fuel = inventory.getStack(SwordForgeBlockEntity.SLOT_SPIRIT_STONE);
        ItemStack out = inventory.getStack(SwordForgeBlockEntity.SLOT_OUTPUT);
        return !bound.isEmpty() && bound.contains(ModComponents.SWORD_DATA)
                && SwordForgeBlockEntity.isSwordItem(target) && !target.contains(ModComponents.SWORD_DATA)
                && fuel.isOf(ModItems.SPIRIT_STONE) && fuel.getCount() >= SwordForgeBlockEntity.SPIRIT_STONE_COST
                && out.isEmpty();
    }

    @Override
    public boolean onButtonClick(PlayerEntity player, int id) {
        if (id == BUTTON_START_REFORGE && inventory instanceof SwordForgeBlockEntity forge) {
            return forge.startReforge(player);
        }
        return false;
    }

    @Override
    public ItemStack quickMove(PlayerEntity player, int invSlot) {
        ItemStack newStack = ItemStack.EMPTY;
        Slot slot = this.slots.get(invSlot);
        if (slot != null && slot.hasStack()) {
            ItemStack original = slot.getStack();
            newStack = original.copy();
            if (invSlot < SwordForgeBlockEntity.INVENTORY_SIZE) {
                if (!this.insertItem(original, SwordForgeBlockEntity.INVENTORY_SIZE, this.slots.size(), true)) {
                    return ItemStack.EMPTY;
                }
            } else {
                if (original.contains(ModComponents.SWORD_DATA)) {
                    if (!this.insertItem(original, SwordForgeBlockEntity.SLOT_BOUND_SWORD, SwordForgeBlockEntity.SLOT_BOUND_SWORD + 1, false)) {
                        return ItemStack.EMPTY;
                    }
                } else if (original.isOf(ModItems.SPIRIT_STONE)) {
                    if (!this.insertItem(original, SwordForgeBlockEntity.SLOT_SPIRIT_STONE, SwordForgeBlockEntity.SLOT_SPIRIT_STONE + 1, false)) {
                        return ItemStack.EMPTY;
                    }
                } else if (SwordForgeBlockEntity.isSwordItem(original)) {
                    if (!this.insertItem(original, SwordForgeBlockEntity.SLOT_NEW_SWORD, SwordForgeBlockEntity.SLOT_NEW_SWORD + 1, false)) {
                        return ItemStack.EMPTY;
                    }
                } else {
                    return ItemStack.EMPTY;
                }
            }
            if (original.isEmpty()) {
                slot.setStack(ItemStack.EMPTY);
            } else {
                slot.markDirty();
            }
        }
        return newStack;
    }

    @Override
    public boolean canUse(PlayerEntity player) {
        return inventory.canPlayerUse(player);
    }
}

package com.starwings.swordnurture.item;

import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;
import net.minecraft.util.TypedActionResult;
import net.minecraft.world.World;

/**
 * 「养剑录」3D 线装修仙典籍：右键展开 3D 古籍界面查阅养剑全篇。
 */
public class SwordManualItem extends TooltipItem {
    private static Runnable clientScreenOpener = () -> {};

    public SwordManualItem(Settings settings) {
        super(settings, "青云剑宗古籍 · 养剑全录", Formatting.AQUA, "右键翻阅");
    }

    public static void setClientScreenOpener(Runnable opener) {
        clientScreenOpener = opener != null ? opener : () -> {};
    }

    @Override
    public TypedActionResult<ItemStack> use(World world, PlayerEntity user, Hand hand) {
        ItemStack stack = user.getStackInHand(hand);
        if (world.isClient) {
            world.playSound(user, user.getBlockPos(), SoundEvents.ITEM_BOOK_PAGE_TURN, SoundCategory.PLAYERS, 0.9f, 1.0f);
            clientScreenOpener.run();
        }
        return TypedActionResult.success(stack, world.isClient());
    }
}

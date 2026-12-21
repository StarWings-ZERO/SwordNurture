package com.starwings.swordnurture.item;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.tooltip.TooltipType;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.List;

/**
 * 带修仙用途说明的通用物品基类（用于突破媒介、六大道印与悟道/洗剑耗材）。
 */
public class TooltipItem extends Item {
    private final String line1;
    private final String line2;
    private final Formatting color1;

    public TooltipItem(Settings settings, String line1, Formatting color1, String line2) {
        super(settings);
        this.line1 = line1;
        this.color1 = color1;
        this.line2 = line2;
    }

    @Override
    public void appendTooltip(ItemStack stack, TooltipContext context, List<Text> tooltip, TooltipType type) {
        if (line1 != null && !line1.isEmpty()) {
            tooltip.add(Text.literal(line1).formatted(color1));
        }
        if (line2 != null && !line2.isEmpty()) {
            tooltip.add(Text.literal(line2).formatted(Formatting.GRAY));
        }
    }
}

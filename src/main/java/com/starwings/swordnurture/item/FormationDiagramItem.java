package com.starwings.swordnurture.item;

import com.starwings.swordnurture.block.FormationHelper;
import com.starwings.swordnurture.registry.ModComponents;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.tooltip.TooltipType;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;
import net.minecraft.util.TypedActionResult;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.World;

import java.util.List;

public class FormationDiagramItem extends Item {
    public FormationDiagramItem(Settings settings) {
        super(settings);
    }

    public static int getTargetTier(ItemStack stack) {
        return MathHelper.clamp(stack.getOrDefault(ModComponents.DIAGRAM_TIER, 1), 1, 3);
    }

    @Override
    public TypedActionResult<ItemStack> use(World world, PlayerEntity user, Hand hand) {
        ItemStack stack = user.getStackInHand(hand);
        int current = getTargetTier(stack);
        int next = current >= 3 ? 1 : current + 1;

        if (!world.isClient) {
            stack.set(ModComponents.DIAGRAM_TIER, next);
            FormationHelper.FormationTier tier = FormationHelper.FormationTier.byLevel(next);
            world.playSound(null, user.getBlockPos(), SoundEvents.ITEM_BOOK_PAGE_TURN, SoundCategory.PLAYERS, 0.9f, 1.1f);
            user.sendMessage(Text.literal("阵图切换为：【" + tier.getDisplayName() + "】(" + tier.getQiPerSecond() + " 灵气/秒)"), true);
        }

        return TypedActionResult.success(stack, world.isClient());
    }

    @Override
    public void appendTooltip(ItemStack stack, TooltipContext context, List<Text> tooltip, TooltipType type) {
        int tierLevel = getTargetTier(stack);
        FormationHelper.FormationTier tier = FormationHelper.FormationTier.byLevel(tierLevel);

        tooltip.add(Text.literal("当前阵法：").formatted(Formatting.GRAY)
                .append(Text.literal(tier.getDisplayName()).formatted(Formatting.AQUA)));

        String req = switch (tierLevel) {
            case 1 -> "斜角 4 个【聚灵阵眼】";
            case 2 -> "一阶基础上，正位外加 4 个【灵石块】";
            default -> "二阶基础上，外斜角再拓 4 个【玄灵阵枢】";
        };
        tooltip.add(Text.literal(req).formatted(Formatting.YELLOW));
        tooltip.add(Text.literal("右键空气切换阵图，右键剑坛显示虚影").formatted(Formatting.DARK_GRAY));
    }
}
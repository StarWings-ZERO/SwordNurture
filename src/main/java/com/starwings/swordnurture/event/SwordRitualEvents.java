package com.starwings.swordnurture.event;

import com.starwings.swordnurture.component.SwordNurtureData;
import com.starwings.swordnurture.registry.ModComponents;
import com.starwings.swordnurture.state.PlayerBoundSwordState;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.item.ItemStack;
import net.minecraft.item.SwordItem;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;
import net.minecraft.util.TypedActionResult;

public class SwordRitualEvents {
    private static final float BLOOD_PACT_COST = 4.0f; // 2颗心

    public static void register() {
        UseItemCallback.EVENT.register((player, world, hand) -> {
            if (hand != Hand.MAIN_HAND || !player.isSneaking() || !player.getOffHandStack().isEmpty()) {
                return TypedActionResult.pass(player.getStackInHand(hand));
            }

            ItemStack stack = player.getStackInHand(hand);
            if (!isValidSword(stack) || stack.contains(ModComponents.SWORD_DATA)) {
                return TypedActionResult.pass(stack);
            }

            if (!world.isClient && world instanceof ServerWorld serverWorld) {
                PlayerBoundSwordState boundState = PlayerBoundSwordState.get(serverWorld.getServer());
                if (boundState.hasBoundSword(player.getUuid())) {
                    player.sendMessage(
                            Text.literal("已有本命剑相伴").formatted(Formatting.YELLOW),
                            true
                    );
                    return TypedActionResult.fail(stack);
                }

                if (player.getHealth() <= BLOOD_PACT_COST) {
                    player.sendMessage(Text.literal("气血不足"), true);
                    return TypedActionResult.fail(stack);
                }

                player.damage(world.getDamageSources().magic(), BLOOD_PACT_COST);
                SwordNurtureData boundData = SwordNurtureData.createBloodBound(player);
                stack.set(ModComponents.SWORD_DATA, boundData);
                boundState.bindSword(player.getUuid(), boundData.swordId());

                serverWorld.spawnParticles(
                        DustParticleEffect.DEFAULT,
                        player.getX(), player.getBodyY(0.6), player.getZ(),
                        20, 0.25, 0.3, 0.25, 0.02
                );
                world.playSound(
                        null, player.getBlockPos(),
                        SoundEvents.BLOCK_ENCHANTMENT_TABLE_USE, SoundCategory.PLAYERS,
                        0.9f, 0.8f
                );
                player.sendMessage(Text.literal("血契已立"), true);
                if (player instanceof net.minecraft.server.network.ServerPlayerEntity serverPlayer) {
                    com.starwings.swordnurture.util.ModAdvancements.grant(serverPlayer, com.starwings.swordnurture.util.ModAdvancements.BLOOD_PACT);
                }
            }

            return TypedActionResult.success(stack, world.isClient());
        });
    }

    private static boolean isValidSword(ItemStack stack) {
        return !stack.isEmpty() && (stack.isIn(ItemTags.SWORDS) || stack.getItem() instanceof SwordItem);
    }
}
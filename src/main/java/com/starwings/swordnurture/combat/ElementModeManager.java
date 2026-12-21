package com.starwings.swordnurture.combat;

import com.starwings.swordnurture.component.SwordArt;
import com.starwings.swordnurture.component.SwordNurtureData;
import com.starwings.swordnurture.entity.AutoAttackSwordEntity;
import com.starwings.swordnurture.entity.SwordMountEntity;
import com.starwings.swordnurture.network.SyncElementWipePayload;
import com.starwings.swordnurture.registry.ModComponents;
import com.starwings.swordnurture.registry.ModSounds;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/**
 * 五灵属性模式管理器：
 * <ul>
 *     <li>平时剑身不带属性效果也不额外耗灵；通过 R 键轮盘开启「属性模式」后方激活五行力量。</li>
 *     <li>开启时演奏「右手持剑（或剑巡飞至身前），左手抚过剑刃」仪式动作（允许玩家自由移动）。</li>
 *     <li>开启期间每秒持续消耗灵力（约 2 点/秒，水灵 1.5 点/秒）；灵力耗尽、收剑或入坛自动关闭。</li>
 * </ul>
 */
public class ElementModeManager {
    public static final int WIPE_RITUAL_TICKS = 18;
    // 在第 15 tick（左手抚至剑尖瞬间）完成点亮激活并播放音效与提示
    private static final int ACTIVATE_AT_TICK = 15;

    private static final Map<UUID, ActiveWipeRitual> ACTIVE_RITUALS = new HashMap<>();

    public static void register() {
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) ->
                ACTIVE_RITUALS.remove(handler.player.getUuid())
        );

        ServerTickEvents.END_SERVER_TICK.register(ElementModeManager::onEndServerTick);
    }

    public static void toggleElementMode(ServerPlayerEntity player) {
        if (player == null || player.isSpectator()) {
            return;
        }
        UUID uuid = player.getUuid();
        if (ACTIVE_RITUALS.containsKey(uuid)) {
            return;
        }

        // 1. 优先检查主手中的剑
        ItemStack mainHand = player.getMainHandStack();
        SwordNurtureData mainData = SwordCombatHelper.getActiveOwnedData(player, mainHand);
        SwordArt mainElem = SwordArt.getSwordElement(mainData);
        if (mainElem != null) {
            if (mainData.elementActive()) {
                mainHand.set(ModComponents.SWORD_DATA, mainData.withElementActive(false));
                playDeactivateFeedback(player, mainElem);
            } else {
                if (mainData.spiritEnergy() <= 0) {
                    player.sendMessage(Text.literal("剑内灵力已涸，无法开启属性模式！").formatted(Formatting.RED), true);
                    return;
                }
                beginRitual(player, mainData.swordId(), mainElem, false);
            }
            return;
        }

        // 2. 其次检查正在「剑巡」中的剑（飞到剑主身前由左手抚刃开启）
        AutoAttackSwordEntity patrolEntity = SwordPatrolManager.getActivePatrolEntity(player);
        if (patrolEntity != null) {
            ItemStack patrolStack = patrolEntity.getHostedSword();
            SwordNurtureData patrolData = patrolStack.get(ModComponents.SWORD_DATA);
            SwordArt patrolElem = patrolData != null && patrolData.isAwakened() && patrolData.isOwnedBy(player)
                    ? SwordArt.getSwordElement(patrolData)
                    : null;
            if (patrolElem != null) {
                if (patrolData.elementActive()) {
                    patrolStack.set(ModComponents.SWORD_DATA, patrolData.withElementActive(false));
                    patrolEntity.syncHostedVisualsPublic();
                    playDeactivateFeedback(player, patrolElem);
                } else {
                    if (patrolData.spiritEnergy() <= 0) {
                        player.sendMessage(Text.literal("剑内灵力已涸，无法开启属性模式！").formatted(Formatting.RED), true);
                        return;
                    }
                    patrolEntity.beginElementRitual(player);
                    beginRitual(player, patrolData.swordId(), patrolElem, true);
                }
                return;
            }
        }

        // 3. 若正在御剑飞行中，检查脚下所御之剑
        if (player.getVehicle() instanceof SwordMountEntity mount) {
            ItemStack hosted = mount.getHostedSword();
            SwordNurtureData mountData = hosted.get(ModComponents.SWORD_DATA);
            SwordArt mountElem = mountData != null && mountData.isAwakened() && mountData.isOwnedBy(player)
                    ? SwordArt.getSwordElement(mountData)
                    : null;
            if (mountElem != null) {
                if (mountData.elementActive()) {
                    hosted.set(ModComponents.SWORD_DATA, mountData.withElementActive(false));
                    mount.setSwordStack(hosted);
                    mount.refreshElementResonance();
                    MyriadSwordsManager.refreshHostedElementVisuals(player);
                    playDeactivateFeedback(player, mountElem);
                } else {
                    if (mountData.spiritEnergy() <= 0) {
                        player.sendMessage(Text.literal("剑内灵力已涸，无法开启属性模式！").formatted(Formatting.RED), true);
                        return;
                    }
                    hosted.set(ModComponents.SWORD_DATA, mountData.withElementActive(true));
                    mount.setSwordStack(hosted);
                    mount.refreshElementResonance();
                    MyriadSwordsManager.refreshHostedElementVisuals(player);
                    playActivateSounds(player, mountElem);
                    player.sendMessage(Text.literal("已开启「" + mountElem.getDisplayName() + "」属性模式").formatted(mountElem.getCategory().getColor()), true);
                }
                return;
            }
        }

        // 3.5 若正在「万剑归宗」运转中，直接切换托管在万剑中的本命剑属性模式
        ItemStack myriadHosted = MyriadSwordsManager.getHostedSword(player);
        if (!myriadHosted.isEmpty()) {
            SwordNurtureData myriadData = myriadHosted.get(ModComponents.SWORD_DATA);
            SwordArt myriadElem = myriadData != null && myriadData.isAwakened() && myriadData.isOwnedBy(player)
                    ? SwordArt.getSwordElement(myriadData)
                    : null;
            if (myriadElem != null) {
                if (myriadData.elementActive()) {
                    myriadHosted.set(ModComponents.SWORD_DATA, myriadData.withElementActive(false));
                    MyriadSwordsManager.refreshHostedElementVisuals(player);
                    playDeactivateFeedback(player, myriadElem);
                } else {
                    if (myriadData.spiritEnergy() <= 0) {
                        player.sendMessage(Text.literal("剑内灵力已涸，无法开启属性模式！").formatted(Formatting.RED), true);
                        return;
                    }
                    myriadHosted.set(ModComponents.SWORD_DATA, myriadData.withElementActive(true));
                    MyriadSwordsManager.refreshHostedElementVisuals(player);
                    playActivateSounds(player, myriadElem);
                    player.sendMessage(Text.literal("万剑已开启「" + myriadElem.getDisplayName() + "」属性模式")
                            .formatted(myriadElem.getCategory().getColor()), true);
                }
                return;
            }
        }

        // 4. 最后检查背包中的本命属性剑并切至主手
        int foundSlot = findBestElementSwordSlot(player);
        if (foundSlot < 0) {
            player.sendMessage(Text.literal("当前并未持有蕴含五灵属性的本命剑！").formatted(Formatting.GRAY), true);
            return;
        }
        swapInventorySwordToMainHand(player, foundSlot);
        mainHand = player.getMainHandStack();
        mainData = SwordCombatHelper.getActiveOwnedData(player, mainHand);
        mainElem = SwordArt.getSwordElement(mainData);

        if (mainData == null || mainElem == null) {
            return;
        }

        if (mainData.elementActive()) {
            mainHand.set(ModComponents.SWORD_DATA, mainData.withElementActive(false));
            playDeactivateFeedback(player, mainElem);
            return;
        }

        if (mainData.spiritEnergy() <= 0) {
            player.sendMessage(Text.literal("剑内灵力已涸，无法开启属性模式！").formatted(Formatting.RED), true);
            return;
        }

        beginRitual(player, mainData.swordId(), mainElem, false);
    }

    private static void beginRitual(ServerPlayerEntity player, UUID swordId, SwordArt element, boolean patrolMode) {
        ACTIVE_RITUALS.put(player.getUuid(), new ActiveWipeRitual(swordId, element, patrolMode));

        ServerWorld world = player.getServerWorld();
        SyncElementWipePayload payload = new SyncElementWipePayload(
                player.getId(),
                element.getId(),
                patrolMode,
                WIPE_RITUAL_TICKS
        );
        for (ServerPlayerEntity viewer : world.getPlayers()) {
            if (viewer.squaredDistanceTo(player) <= 48.0 * 48.0) {
                ServerPlayNetworking.send(viewer, payload);
            }
        }

        world.playSound(null, player.getX(), player.getEyeY(), player.getZ(),
                SoundEvents.ITEM_ARMOR_EQUIP_IRON.value(), SoundCategory.PLAYERS, 0.55f, 1.45f);
    }

    private static void onEndServerTick(MinecraftServer server) {
        long tick = server.getTicks();

        // 1. 推进左手抚刃仪式状态
        Iterator<Map.Entry<UUID, ActiveWipeRitual>> it = ACTIVE_RITUALS.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, ActiveWipeRitual> entry = it.next();
            ServerPlayerEntity player = server.getPlayerManager().getPlayer(entry.getKey());
            if (player == null || !player.isAlive()) {
                it.remove();
                continue;
            }

            ActiveWipeRitual ritual = entry.getValue();
            ritual.ticksElapsed++;
            if (!ritual.activated && ritual.ticksElapsed >= ACTIVATE_AT_TICK) {
                ritual.activated = true;
                activateSwordInRitual(player, ritual);
            }
            if (ritual.ticksElapsed >= WIPE_RITUAL_TICKS) {
                it.remove();
            }
        }

        // 2. 持续灵力消耗（每 10 ticks 扣 1 点 = 2/秒；水灵按每 13 ticks 扣 1 点 ≈ 1.54/秒）
        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            if (!player.isAlive() || player.isSpectator()) {
                continue;
            }
            drainActiveElementEnergy(player, tick);
        }
    }

    private static void activateSwordInRitual(ServerPlayerEntity player, ActiveWipeRitual ritual) {
        if (ritual.patrolMode) {
            AutoAttackSwordEntity patrolEntity = SwordPatrolManager.getActivePatrolEntity(player);
            if (patrolEntity != null) {
                ItemStack hosted = patrolEntity.getHostedSword();
                SwordNurtureData data = hosted.get(ModComponents.SWORD_DATA);
                if (data != null && data.swordId().equals(ritual.swordId) && data.spiritEnergy() > 0) {
                    hosted.set(ModComponents.SWORD_DATA, data.withElementActive(true));
                    patrolEntity.syncHostedVisualsPublic();
                    playActivateSounds(player, ritual.element);
                    player.sendMessage(Text.literal("剑巡已开启「" + ritual.element.getDisplayName() + "」属性模式")
                            .formatted(ritual.element.getCategory().getColor()), true);
                }
            }
            return;
        }

        ItemStack mainHand = player.getMainHandStack();
        SwordNurtureData data = SwordCombatHelper.getActiveOwnedData(player, mainHand);
        if (data != null && data.swordId().equals(ritual.swordId) && data.spiritEnergy() > 0) {
            mainHand.set(ModComponents.SWORD_DATA, data.withElementActive(true));
            playActivateSounds(player, ritual.element);
            player.sendMessage(Text.literal("已开启「" + ritual.element.getDisplayName() + "」属性模式")
                    .formatted(ritual.element.getCategory().getColor()), true);
        }
    }

    private static void drainActiveElementEnergy(ServerPlayerEntity player, long tick) {
        // 检查背包中所有开启了属性模式的本命剑
        PlayerInventory inv = player.getInventory();
        for (int i = 0; i < inv.size(); i++) {
            ItemStack stack = inv.getStack(i);
            if (stack.isEmpty()) {
                continue;
            }
            SwordNurtureData data = stack.get(ModComponents.SWORD_DATA);
            if (data == null || !data.elementActive() || !data.isOwnedBy(player)) {
                continue;
            }
            if (shouldDrainThisTick(data, tick)) {
                SwordNurtureData next = data.withAddedSpiritEnergy(-1);
                stack.set(ModComponents.SWORD_DATA, next);
                if (!next.elementActive()) {
                    if (i == inv.selectedSlot) {
                        SwordCombatHelper.updatePlayerAttributes(player, stack);
                    }
                    notifyEnergyDepleted(player, stack);
                }
            }
        }

        // 检查「剑巡」托管中的剑
        AutoAttackSwordEntity patrol = SwordPatrolManager.getActivePatrolEntity(player);
        if (patrol != null) {
            ItemStack hosted = patrol.getHostedSword();
            SwordNurtureData data = hosted.get(ModComponents.SWORD_DATA);
            if (data != null && data.elementActive() && shouldDrainThisTick(data, tick)) {
                SwordNurtureData next = data.withAddedSpiritEnergy(-1);
                hosted.set(ModComponents.SWORD_DATA, next);
                patrol.syncHostedVisualsPublic();
                if (!next.elementActive()) {
                    notifyEnergyDepleted(player, hosted);
                }
            }
        }

        // 检查「御剑」托管中的剑
        if (player.getVehicle() instanceof SwordMountEntity mount) {
            ItemStack hosted = mount.getHostedSword();
            SwordNurtureData data = hosted.get(ModComponents.SWORD_DATA);
            if (data != null && data.elementActive() && shouldDrainThisTick(data, tick)) {
                SwordNurtureData next = data.withAddedSpiritEnergy(-1);
                hosted.set(ModComponents.SWORD_DATA, next);
                mount.setSwordStack(hosted);
                mount.refreshElementResonance();
                if (!next.elementActive()) {
                    MyriadSwordsManager.refreshHostedElementVisuals(player);
                    notifyEnergyDepleted(player, hosted);
                }
            }
        }

        // 检查「万剑归宗」托管中的剑
        ItemStack myriadHosted = MyriadSwordsManager.getHostedSword(player);
        if (!myriadHosted.isEmpty()) {
            SwordNurtureData data = myriadHosted.get(ModComponents.SWORD_DATA);
            if (data != null && data.elementActive() && shouldDrainThisTick(data, tick)) {
                SwordNurtureData next = data.withAddedSpiritEnergy(-1);
                myriadHosted.set(ModComponents.SWORD_DATA, next);
                if (!next.elementActive()) {
                    MyriadSwordsManager.refreshHostedElementVisuals(player);
                    notifyEnergyDepleted(player, myriadHosted);
                }
            }
        }
    }

    private static boolean shouldDrainThisTick(SwordNurtureData data, long tick) {
        SwordArt elem = SwordArt.getSwordElement(data);
        int interval = (elem == SwordArt.ELEMENT_WATER) ? 13 : 10;
        return tick % interval == 0;
    }

    private static void notifyEnergyDepleted(ServerPlayerEntity player, ItemStack stack) {
        player.getServerWorld().playSound(null, player.getX(), player.getEyeY(), player.getZ(),
                SoundEvents.BLOCK_FIRE_EXTINGUISH, SoundCategory.PLAYERS, 0.35f, 1.35f);
        player.sendMessage(
                Text.literal(stack.getName().getString() + " 灵力耗尽，属性模式已自动关闭").formatted(Formatting.GRAY),
                true
        );
    }

    private static void playActivateSounds(ServerPlayerEntity player, SwordArt element) {
        ServerWorld world = player.getServerWorld();
        SoundEvent elemSound = switch (element) {
            case ELEMENT_METAL -> SoundEvents.BLOCK_ANVIL_LAND;
            case ELEMENT_WOOD -> SoundEvents.BLOCK_AZALEA_LEAVES_STEP;
            case ELEMENT_WATER -> SoundEvents.BLOCK_AMETHYST_BLOCK_RESONATE;
            case ELEMENT_FIRE -> SoundEvents.ITEM_FIRECHARGE_USE;
            case ELEMENT_EARTH -> SoundEvents.BLOCK_BASALT_BREAK;
            default -> SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME;
        };
        world.playSound(null, player.getX(), player.getEyeY(), player.getZ(),
                ModSounds.SWORD_CALL, SoundCategory.PLAYERS, 0.50f, 1.35f);
        world.playSound(null, player.getX(), player.getEyeY(), player.getZ(),
                SoundEvents.BLOCK_ENCHANTMENT_TABLE_USE, SoundCategory.PLAYERS, 0.55f, 1.40f);
        world.playSound(null, player.getX(), player.getEyeY(), player.getZ(),
                elemSound, SoundCategory.PLAYERS, 0.45f, 1.25f);
    }

    private static void playDeactivateFeedback(ServerPlayerEntity player, SwordArt element) {
        player.getServerWorld().playSound(null, player.getX(), player.getEyeY(), player.getZ(),
                SoundEvents.BLOCK_AMETHYST_BLOCK_BREAK, SoundCategory.PLAYERS, 0.45f, 0.90f);
        player.sendMessage(Text.literal("已关闭「" + element.getDisplayName() + "」属性模式").formatted(Formatting.GRAY), true);
    }

    private static int findBestElementSwordSlot(ServerPlayerEntity player) {
        PlayerInventory inv = player.getInventory();
        int bestSlot = -1;
        SwordNurtureData bestData = null;
        for (int i = 0; i < inv.size(); i++) {
            ItemStack stack = inv.getStack(i);
            SwordNurtureData data = SwordCombatHelper.getActiveOwnedData(player, stack);
            if (data == null || SwordArt.getSwordElement(data) == null) {
                continue;
            }
            if (bestData == null || data.realm() > bestData.realm()
                    || (data.realm() == bestData.realm() && data.spiritEnergy() > bestData.spiritEnergy())) {
                bestData = data;
                bestSlot = i;
            }
        }
        return bestSlot;
    }

    private static void swapInventorySwordToMainHand(ServerPlayerEntity player, int sourceSlot) {
        PlayerInventory inv = player.getInventory();
        if (sourceSlot == inv.selectedSlot) {
            return;
        }
        ItemStack sword = inv.getStack(sourceSlot).copy();
        ItemStack oldMain = player.getMainHandStack().copy();
        player.setStackInHand(Hand.MAIN_HAND, sword);
        inv.setStack(sourceSlot, oldMain);
        inv.markDirty();
        SwordCombatHelper.updatePlayerAttributes(player, player.getMainHandStack());
    }

    private static class ActiveWipeRitual {
        final UUID swordId;
        final SwordArt element;
        final boolean patrolMode;
        int ticksElapsed = 0;
        boolean activated = false;

        ActiveWipeRitual(UUID swordId, SwordArt element, boolean patrolMode) {
            this.swordId = swordId;
            this.element = element;
            this.patrolMode = patrolMode;
        }
    }
}

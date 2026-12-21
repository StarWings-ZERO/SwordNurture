package com.starwings.swordnurture.registry;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.starwings.swordnurture.block.entity.SwordAltarBlockEntity;
import com.starwings.swordnurture.combat.CrossDimRescueManager;
import com.starwings.swordnurture.combat.SkyCleaveManager;
import com.starwings.swordnurture.combat.SwordCombatHelper;
import com.starwings.swordnurture.combat.SwordPatrolManager;
import com.starwings.swordnurture.combat.SwordWisdomLinesConfig;
import com.starwings.swordnurture.component.SwordArt;
import com.starwings.swordnurture.component.SwordNurtureData;
import com.starwings.swordnurture.component.SwordRealm;
import com.starwings.swordnurture.entity.DimensionalRiftEntity.RiftTheme;
import com.starwings.swordnurture.flight.SwordFlightManager;
import com.starwings.swordnurture.recall.SwordRecallManager;
import com.starwings.swordnurture.state.SwordAltarIndexState;
import com.starwings.swordnurture.state.SwordAltarIndexState.AltarEntry;
import com.starwings.swordnurture.state.SwordAltarIndexState.LastAltarLocation;
import com.starwings.swordnurture.state.SwordAltarIndexState.PendingFlight;
import com.starwings.swordnurture.state.SwordAltarIndexState.PendingReturn;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.command.CommandSource;
import net.minecraft.item.ItemStack;
import net.minecraft.item.SwordItem;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.MathHelper;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class ModCommands {
    private static final List<String> TEMPERAMENTS = List.of("孤傲", "灵动", "重锋", "嗜血", "通玄");
    private static final List<String> RIFT_THEMES = List.of("nether", "end", "starfield");

    public static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                dispatcher.register(CommandManager.literal("sn")
                        .requires(source -> source.hasPermissionLevel(2))
                        // /sn awaken ：白板剑直接一键启灵
                        .then(CommandManager.literal("awaken")
                                .executes(ModCommands::execAwaken))
                        // /sn bind [altars] ：将主手剑（或全服剑坛上的旧佩剑）重新认主绑定为当前玩家
                        .then(CommandManager.literal("bind")
                                .executes(ModCommands::execRebindMainHand)
                                .then(CommandManager.literal("altars")
                                        .executes(ModCommands::execRebindAllAltars)))
                        // /sn qi <数值> ：设置主手剑修为（并回满灵力）
                        .then(CommandManager.literal("qi")
                                .then(CommandManager.argument("amount", IntegerArgumentType.integer(0))
                                        .executes(ModCommands::execSetQi)))
                        // /sn energy <数值> ：设置主手剑当前灵力（方便测试灵力耗尽与补满）
                        .then(CommandManager.literal("energy")
                                .then(CommandManager.argument("amount", IntegerArgumentType.integer(0))
                                        .executes(ModCommands::execSetEnergy)))
                        // /sn realm <1~4> ：直接切换主手剑境界
                        .then(CommandManager.literal("realm")
                                .then(CommandManager.argument("level", IntegerArgumentType.integer(1, 4))
                                        .executes(ModCommands::execSetRealm)))
                        // /sn temper <剑格> ：切换主手剑剑格
                        .then(CommandManager.literal("temper")
                                .then(CommandManager.argument("name", StringArgumentType.word())
                                        .suggests((ctx, builder) -> CommandSource.suggestMatching(TEMPERAMENTS, builder))
                                        .executes(ModCommands::execSetTemper)))
                        // /sn art <add|remove|clear|list> ：调试神通列表
                        .then(CommandManager.literal("art")
                                .then(CommandManager.literal("add")
                                        .then(CommandManager.argument("id", StringArgumentType.word())
                                                .suggests((ctx, builder) -> CommandSource.suggestMatching(
                                                        Arrays.stream(SwordArt.values()).map(SwordArt::getId),
                                                        builder
                                                ))
                                                .executes(ModCommands::execAddArt)))
                                .then(CommandManager.literal("remove")
                                        .then(CommandManager.argument("id", StringArgumentType.word())
                                                .suggests((ctx, builder) -> {
                                                    ServerPlayerEntity p = ctx.getSource().getPlayer();
                                                    if (p != null) {
                                                        SwordNurtureData d = p.getMainHandStack().get(ModComponents.SWORD_DATA);
                                                        if (d != null) {
                                                            return CommandSource.suggestMatching(d.arts(), builder);
                                                        }
                                                    }
                                                    return CommandSource.suggestMatching(List.of(), builder);
                                                })
                                                .executes(ModCommands::execRemoveArt)))
                                .then(CommandManager.literal("clear")
                                        .executes(ModCommands::execClearArts))
                                .then(CommandManager.literal("list")
                                        .executes(ModCommands::execListArts)))
                        // /sn index ：查看全服已登记的自身剑坛佩剑索引与飞行中队列
                        .then(CommandManager.literal("index")
                                .executes(ModCommands::execInspectIndex))
                        // /sn recall ：直接触发一次「剑来 / 剑来·破界」
                        .then(CommandManager.literal("recall")
                                .executes(ctx -> {
                                    SwordRecallManager.requestRecall(ctx.getSource().getPlayerOrThrow());
                                    return 1;
                                }))
                        // /sn return ：直接触发一次主手剑归坛
                        .then(CommandManager.literal("return")
                                .executes(ctx -> {
                                    SwordRecallManager.requestReturn(ctx.getSource().getPlayerOrThrow());
                                    return 1;
                                }))
                        // /sn flight ：直接切换御剑飞行
                        .then(CommandManager.literal("flight")
                                .executes(ctx -> {
                                    SwordFlightManager.toggleFlight(ctx.getSource().getPlayerOrThrow());
                                    return 1;
                                }))
                        // /sn patrol ：切换剑巡开关
                        .then(CommandManager.literal("patrol")
                                .executes(ctx -> {
                                    SwordPatrolManager.togglePatrol(ctx.getSource().getPlayerOrThrow());
                                    return 1;
                                }))
                        // /sn wisdom reload ：手动重载灵智台词 JSON 配置
                        .then(CommandManager.literal("wisdom")
                                .then(CommandManager.literal("reload")
                                        .executes(ctx -> {
                                            SwordWisdomLinesConfig.loadOrCreate();
                                            ctx.getSource().sendFeedback(
                                                    () -> Text.literal("已重载灵智台词配置：" + SwordWisdomLinesConfig.getConfigPath()),
                                                    false
                                            );
                                            return 1;
                                        })))
                        // /sn rescue <reset|cd> ：重置或查询跨界护主冷却
                        .then(CommandManager.literal("rescue")
                                .then(CommandManager.literal("reset")
                                        .executes(ctx -> {
                                            ServerPlayerEntity player = ctx.getSource().getPlayerOrThrow();
                                            CrossDimRescueManager.resetCooldown(player);
                                            ctx.getSource().sendFeedback(() -> Text.literal("已重置「破界护主」冷却时间！"), false);
                                            return 1;
                                        }))
                                .then(CommandManager.literal("cd")
                                        .executes(ctx -> {
                                            ServerPlayerEntity player = ctx.getSource().getPlayerOrThrow();
                                            long remain = CrossDimRescueManager.getRemainingCooldownSeconds(player);
                                            ctx.getSource().sendFeedback(
                                                    () -> Text.literal(remain > 0
                                                            ? "「破界护主」剩余冷却：" + remain + " 秒"
                                                            : "「破界护主」已就绪（无冷却）"),
                                                    false
                                            );
                                            return 1;
                                        })))
                        // /sn cleave cd ：重置「裂穹一剑」冷却时间
                        .then(CommandManager.literal("cleave")
                                .then(CommandManager.literal("cd")
                                        .executes(ctx -> {
                                            ServerPlayerEntity player = ctx.getSource().getPlayerOrThrow();
                                            SkyCleaveManager.resetCooldown(player);
                                            ctx.getSource().sendFeedback(() -> Text.literal("已重置「裂穹一剑」冷却时间！"), false);
                                            return 1;
                                        })))
                        // /sn rift <nether|end|starfield> ：直接在右手侧生成对应风格的空间裂缝预览
                        .then(CommandManager.literal("rift")
                                .then(CommandManager.argument("theme", StringArgumentType.word())
                                        .suggests((ctx, builder) -> CommandSource.suggestMatching(RIFT_THEMES, builder))
                                        .executes(ModCommands::execSpawnRiftPreview)))
                )
        );
    }

    private static int execAwaken(CommandContext<ServerCommandSource> ctx) throws CommandSyntaxException {
        ServerPlayerEntity player = ctx.getSource().getPlayerOrThrow();
        ItemStack stack = player.getMainHandStack();
        if (stack.isEmpty() || (!stack.isIn(ItemTags.SWORDS) && !(stack.getItem() instanceof SwordItem))) {
            ctx.getSource().sendError(Text.literal("请先在主手拿一把剑！"));
            return 0;
        }
        SwordNurtureData data = SwordNurtureData.createBloodBound(player).awaken("灵动", 100);
        stack.set(ModComponents.SWORD_DATA, data);
        SwordCombatHelper.updatePlayerAttributes(player, stack);
        ctx.getSource().sendFeedback(() -> Text.literal("已一键启灵为【蕴芒】剑！"), false);
        return 1;
    }

    private static int execRebindMainHand(CommandContext<ServerCommandSource> ctx) throws CommandSyntaxException {
        ServerPlayerEntity player = ctx.getSource().getPlayerOrThrow();
        ItemStack stack = player.getMainHandStack();
        SwordNurtureData data = stack.isEmpty() ? null : stack.get(ModComponents.SWORD_DATA);
        if (data == null) {
            ctx.getSource().sendError(Text.literal("请先在主手拿一把已认主或已启灵的剑！"));
            return 0;
        }
        SwordNurtureData rebound = new SwordNurtureData(
                data.swordId(), player.getUuid(), player.getName().getString(),
                data.realm(), data.cultivation(), data.spiritEnergy(),
                data.temperament(), data.arts()
        );
        stack.set(ModComponents.SWORD_DATA, rebound);
        SwordCombatHelper.updatePlayerAttributes(player, stack);
        ctx.getSource().sendFeedback(() -> Text.literal("已将主手剑重新认主绑定为：" + player.getName().getString()), false);
        return 1;
    }

    private static int execRebindAllAltars(CommandContext<ServerCommandSource> ctx) throws CommandSyntaxException {
        ServerPlayerEntity player = ctx.getSource().getPlayerOrThrow();
        var server = ctx.getSource().getServer();
        SwordAltarIndexState state = SwordAltarIndexState.get(server);
        int count = 0;

        for (AltarEntry entry : state.getAllAltarEntries()) {
            ServerWorld world = server.getWorld(entry.dimensionKey);
            if (world == null || !(world.getBlockEntity(entry.altarPos) instanceof SwordAltarBlockEntity altar)) {
                state.removeAltarEntryBySwordId(entry.swordId);
                continue;
            }
            if (!altar.hasSword()) {
                state.removeAltarEntryBySwordId(entry.swordId);
                continue;
            }
            ItemStack stored = altar.getStoredSword().copy();
            SwordNurtureData data = stored.get(ModComponents.SWORD_DATA);
            if (data == null) {
                continue;
            }
            SwordNurtureData rebound = new SwordNurtureData(
                    data.swordId(), player.getUuid(), player.getName().getString(),
                    data.realm(), data.cultivation(), data.spiritEnergy(),
                    data.temperament(), data.arts()
            );
            stored.set(ModComponents.SWORD_DATA, rebound);
            altar.setStoredSword(stored);
            count++;
        }

        int finalCount = count;
        ctx.getSource().sendFeedback(
                () -> Text.literal("已将全服剑坛上共 " + finalCount + " 把佩剑重新绑定为：" + player.getName().getString()),
                false
        );
        return 1;
    }

    private static int execSetQi(CommandContext<ServerCommandSource> ctx) throws CommandSyntaxException {
        ServerPlayerEntity player = ctx.getSource().getPlayerOrThrow();
        SwordNurtureData data = getAwakenedDataOrError(ctx, player);
        if (data == null) return 0;

        int amount = IntegerArgumentType.getInteger(ctx, "amount");
        SwordRealm realm = SwordRealm.byLevel(data.realm());
        int clamped = Math.min(realm.getMaxCultivation(), amount);
        updateMainHandData(player, new SwordNurtureData(
                data.swordId(), data.ownerUuid(), data.ownerName(),
                data.realm(), clamped, data.getEffectiveMaxSpiritEnergy(),
                data.temperament(), data.arts()
        ));
        ctx.getSource().sendFeedback(() -> Text.literal("已设置修为为 " + clamped + "（灵力已回满）"), false);
        return 1;
    }

    private static int execSetEnergy(CommandContext<ServerCommandSource> ctx) throws CommandSyntaxException {
        ServerPlayerEntity player = ctx.getSource().getPlayerOrThrow();
        SwordNurtureData data = getAwakenedDataOrError(ctx, player);
        if (data == null) return 0;

        int amount = IntegerArgumentType.getInteger(ctx, "amount");
        int maxEnergy = data.getEffectiveMaxSpiritEnergy();
        int clamped = MathHelper.clamp(amount, 0, maxEnergy);
        updateMainHandData(player, new SwordNurtureData(
                data.swordId(), data.ownerUuid(), data.ownerName(),
                data.realm(), data.cultivation(), clamped,
                data.temperament(), data.arts()
        ));
        ctx.getSource().sendFeedback(() -> Text.literal("已设置灵力为 " + clamped + " / " + maxEnergy), false);
        return 1;
    }

    private static int execSetRealm(CommandContext<ServerCommandSource> ctx) throws CommandSyntaxException {
        ServerPlayerEntity player = ctx.getSource().getPlayerOrThrow();
        SwordNurtureData data = getAwakenedDataOrError(ctx, player);
        if (data == null) return 0;

        int level = MathHelper.clamp(IntegerArgumentType.getInteger(ctx, "level"), 1, 4);
        SwordRealm target = SwordRealm.byLevel(level);
        int prevCap = SwordRealm.byLevel(level - 1).getMaxCultivation();
        SwordNurtureData nextTemp = new SwordNurtureData(
                data.swordId(), data.ownerUuid(), data.ownerName(),
                level, prevCap, data.spiritEnergy(),
                data.temperament(), data.arts()
        );
        updateMainHandData(player, new SwordNurtureData(
                data.swordId(), data.ownerUuid(), data.ownerName(),
                level, prevCap, nextTemp.getEffectiveMaxSpiritEnergy(),
                data.temperament(), data.arts()
        ));
        ctx.getSource().sendFeedback(() -> Text.literal("已将主手剑调整为【" + target.getDisplayName() + "】"), false);
        return 1;
    }

    private static int execSetTemper(CommandContext<ServerCommandSource> ctx) throws CommandSyntaxException {
        ServerPlayerEntity player = ctx.getSource().getPlayerOrThrow();
        SwordNurtureData data = getAwakenedDataOrError(ctx, player);
        if (data == null) return 0;

        String name = StringArgumentType.getString(ctx, "name");
        if (!TEMPERAMENTS.contains(name)) {
            ctx.getSource().sendError(Text.literal("无效剑格，可选：" + String.join(" / ", TEMPERAMENTS)));
            return 0;
        }
        updateMainHandData(player, new SwordNurtureData(
                data.swordId(), data.ownerUuid(), data.ownerName(),
                data.realm(), data.cultivation(), data.spiritEnergy(),
                name, data.arts()
        ));
        ctx.getSource().sendFeedback(() -> Text.literal("已将主手剑剑格调整为【" + name + "】"), false);
        return 1;
    }

    private static int execAddArt(CommandContext<ServerCommandSource> ctx) throws CommandSyntaxException {
        ServerPlayerEntity player = ctx.getSource().getPlayerOrThrow();
        SwordNurtureData data = getAwakenedDataOrError(ctx, player);
        if (data == null) return 0;

        String id = StringArgumentType.getString(ctx, "id");
        SwordArt art = SwordArt.byId(id);
        if (art == null) {
            ctx.getSource().sendError(Text.literal("未找到神通 ID：" + id + "，可使用 /sn art list 查看。"));
            return 0;
        }

        List<String> updatedArts = new ArrayList<>(data.arts());
        if (!updatedArts.contains(id)) {
            updatedArts.add(id);
        }
        updateMainHandData(player, new SwordNurtureData(
                data.swordId(), data.ownerUuid(), data.ownerName(),
                data.realm(), data.cultivation(), data.spiritEnergy(),
                data.temperament(), List.copyOf(updatedArts)
        ));
        ctx.getSource().sendFeedback(() -> Text.literal("已为佩剑刻入神通【" + art.getDisplayName() + "】(" + id + ")"), false);
        return 1;
    }

    private static int execRemoveArt(CommandContext<ServerCommandSource> ctx) throws CommandSyntaxException {
        ServerPlayerEntity player = ctx.getSource().getPlayerOrThrow();
        SwordNurtureData data = getAwakenedDataOrError(ctx, player);
        if (data == null) return 0;

        String id = StringArgumentType.getString(ctx, "id");
        List<String> updatedArts = new ArrayList<>(data.arts());
        if (!updatedArts.remove(id)) {
            ctx.getSource().sendError(Text.literal("主手剑未刻入神通：" + id));
            return 0;
        }
        updateMainHandData(player, new SwordNurtureData(
                data.swordId(), data.ownerUuid(), data.ownerName(),
                data.realm(), data.cultivation(), data.spiritEnergy(),
                data.temperament(), List.copyOf(updatedArts)
        ));
        ctx.getSource().sendFeedback(() -> Text.literal("已移除神通：" + id), false);
        return 1;
    }

    private static int execClearArts(CommandContext<ServerCommandSource> ctx) throws CommandSyntaxException {
        ServerPlayerEntity player = ctx.getSource().getPlayerOrThrow();
        SwordNurtureData data = getAwakenedDataOrError(ctx, player);
        if (data == null) return 0;

        updateMainHandData(player, new SwordNurtureData(
                data.swordId(), data.ownerUuid(), data.ownerName(),
                data.realm(), data.cultivation(), data.spiritEnergy(),
                data.temperament(), List.of()
        ));
        ctx.getSource().sendFeedback(() -> Text.literal("已清空主手剑所有神通。"), false);
        return 1;
    }

    private static int execListArts(CommandContext<ServerCommandSource> ctx) {
        StringBuilder sb = new StringBuilder("神通列表：");
        for (SwordArt art : SwordArt.values()) {
            sb.append("\n- ").append(art.getId()).append(" (").append(art.getDisplayName()).append(")");
        }
        ctx.getSource().sendFeedback(() -> Text.literal(sb.toString()), false);
        return 1;
    }

    private static int execInspectIndex(CommandContext<ServerCommandSource> ctx) throws CommandSyntaxException {
        ServerPlayerEntity player = ctx.getSource().getPlayerOrThrow();
        SwordAltarIndexState state = SwordAltarIndexState.get(ctx.getSource().getServer());
        List<AltarEntry> entries = state.getEntriesForOwner(player.getUuid());
        List<PendingFlight> flights = state.getPendingFlightsForOwner(player.getUuid());
        List<PendingReturn> returns = state.getPendingReturnsForOwner(player.getUuid());

        SwordNurtureData mainData = player.getMainHandStack().get(ModComponents.SWORD_DATA);
        LastAltarLocation home = mainData != null ? state.getLastAltar(mainData.swordId()) : null;

        if (entries.isEmpty() && flights.isEmpty() && returns.isEmpty() && home == null) {
            ctx.getSource().sendFeedback(() -> Text.literal("当前没有任何剑坛登记记录或飞行中飞剑。").formatted(Formatting.GRAY), false);
            return 1;
        }

        StringBuilder sb = new StringBuilder();
        sb.append("剑坛佩剑索引（").append(entries.size()).append(" 条）：");
        for (AltarEntry e : entries) {
            sb.append(String.format("\n- %s | %s (%d, %d, %d) | 境界%d | 剑来:%s | 破界:%s | 灵智:%s",
                    e.swordName,
                    e.dimensionKey.getValue(),
                    e.altarPos.getX(), e.altarPos.getY(), e.altarPos.getZ(),
                    e.realm,
                    e.hasSwordCome ? "是" : "否",
                    e.hasWorldBreaker ? "是" : "否",
                    e.hasSwordWisdom ? "是" : "否"));
        }
        if (home != null) {
            sb.append(String.format("\n主手剑归属剑坛：%s (%d, %d, %d)",
                    home.dimensionKey().getValue(),
                    home.altarPos().getX(), home.altarPos().getY(), home.altarPos().getZ()));
        }
        if (!flights.isEmpty()) {
            sb.append("\n召剑托管队列（").append(flights.size()).append(" 条）：");
            for (PendingFlight f : flights) {
                sb.append(String.format("\n- %s | 剩余 %d/%d ticks | 已生成实体:%s",
                        f.swordStack.getName().getString(), f.remainingTicks, f.totalTicks, f.entitySpawned));
            }
        }
        if (!returns.isEmpty()) {
            sb.append("\n归坛托管队列（").append(returns.size()).append(" 条）：");
            for (PendingReturn r : returns) {
                sb.append(String.format("\n- %s -> %s (%d,%d,%d) | 剩余 %d/%d ticks",
                        r.swordStack.getName().getString(),
                        r.targetDimensionKey.getValue(),
                        r.targetAltarPos.getX(), r.targetAltarPos.getY(), r.targetAltarPos.getZ(),
                        r.remainingTicks, r.totalTicks));
            }
        }
        ctx.getSource().sendFeedback(() -> Text.literal(sb.toString()), false);
        return 1;
    }

    private static int execSpawnRiftPreview(CommandContext<ServerCommandSource> ctx) throws CommandSyntaxException {
        ServerPlayerEntity player = ctx.getSource().getPlayerOrThrow();
        String themeArg = StringArgumentType.getString(ctx, "theme").toLowerCase();
        RiftTheme theme;
        switch (themeArg) {
            case "nether" -> theme = RiftTheme.NETHER_PORTAL;
            case "end" -> theme = RiftTheme.END_PORTAL;
            case "starfield" -> theme = RiftTheme.STARFIELD;
            default -> {
                ctx.getSource().sendError(Text.literal("无效裂缝样式，可选：nether / end / starfield"));
                return 0;
            }
        }

        var rift = SwordRecallManager.spawnRiftAtPlayerRight(player, theme);
        player.getServerWorld().playSound(null, rift.getX(), rift.getY() + 1.4, rift.getZ(),
                SoundEvents.BLOCK_GLASS_BREAK, SoundCategory.PLAYERS, 0.55f, 0.55f);
        player.getServerWorld().playSound(null, rift.getX(), rift.getY() + 1.4, rift.getZ(),
                SoundEvents.BLOCK_BEACON_ACTIVATE, SoundCategory.PLAYERS, 0.85f, 1.35f);
        ctx.getSource().sendFeedback(() -> Text.literal("已在右手侧生成空间裂缝预览：" + themeArg), false);
        return 1;
    }

    private static SwordNurtureData getAwakenedDataOrError(
            CommandContext<ServerCommandSource> ctx,
            ServerPlayerEntity player
    ) {
        SwordNurtureData data = player.getMainHandStack().get(ModComponents.SWORD_DATA);
        if (data == null || !data.isAwakened()) {
            ctx.getSource().sendError(Text.literal("请先在主手拿一把已启灵的剑（或先执行 /sn awaken）！"));
            return null;
        }
        return data;
    }

    private static void updateMainHandData(ServerPlayerEntity player, SwordNurtureData updated) {
        ItemStack stack = player.getMainHandStack();
        stack.set(ModComponents.SWORD_DATA, updated);
        SwordCombatHelper.updatePlayerAttributes(player, stack);
    }
}

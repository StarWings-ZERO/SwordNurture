package com.starwings.swordnurture.combat;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.starwings.swordnurture.SwordNurture;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.util.math.random.Random;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 「灵智」外部可热重载 JSON 台词配置管理器：
 * <ul>
 *     <li>首次启动自动生成 {@code config/swordnurture_wisdom_lines.json}。</li>
 *     <li>玩家可在不重编译 Mod 的情况下随时编辑各场景、各剑格的台词数组，保存后自动热生效（亦可使用 {@code /sn wisdom reload} 立即重载）。</li>
 * </ul>
 */
public class SwordWisdomLinesConfig {
    private static final Gson GSON = new GsonBuilder()
            .setPrettyPrinting()
            .disableHtmlEscaping()
            .create();

    private static final String FILE_NAME = "swordnurture_wisdom_lines.json";
    private static final String README_TEXT =
            "可随时编辑本文件并在游戏中实时热生效（每个剑格可填写多句台词随机抽取）。占位符：{art}=神通名, {dir}=方位, {mob}=生物名, {steps}=距离步数";

    private static Map<String, Map<String, List<String>>> activeLines = createDefaults();
    private static long lastKnownModifiedMs = -1L;
    private static long lastCheckTimeMs = 0L;

    public static Path getConfigPath() {
        return FabricLoader.getInstance().getConfigDir().resolve(FILE_NAME);
    }

    public static void loadOrCreate() {
        Path path = getConfigPath();
        Map<String, Map<String, List<String>>> defaults = createDefaults();

        if (!Files.exists(path)) {
            activeLines = defaults;
            writeConfig(path, defaults);
            updateTimestamp(path);
            return;
        }

        try {
            String raw = Files.readString(path, StandardCharsets.UTF_8);
            JsonObject root = JsonParser.parseString(raw).getAsJsonObject();

            Map<String, Map<String, List<String>>> loaded = new LinkedHashMap<>();
            boolean modifiedMissing = false;

            for (Map.Entry<String, Map<String, List<String>>> catEntry : defaults.entrySet()) {
                String category = catEntry.getKey();
                Map<String, List<String>> defaultTempers = catEntry.getValue();
                Map<String, List<String>> resultTempers = new LinkedHashMap<>();

                JsonObject catObj = root.has(category) && root.get(category).isJsonObject()
                        ? root.getAsJsonObject(category)
                        : null;
                if (catObj == null) {
                    modifiedMissing = true;
                }

                for (Map.Entry<String, List<String>> temperEntry : defaultTempers.entrySet()) {
                    String temper = temperEntry.getKey();
                    List<String> parsed = readStringList(catObj, temper);
                    if (parsed == null) {
                        resultTempers.put(temper, new ArrayList<>(temperEntry.getValue()));
                        modifiedMissing = true;
                    } else {
                        resultTempers.put(temper, parsed);
                    }
                }

                // 保留用户额外补充的自定义键
                if (catObj != null) {
                    for (String extraKey : catObj.keySet()) {
                        if (!resultTempers.containsKey(extraKey)) {
                            List<String> extra = readStringList(catObj, extraKey);
                            if (extra != null && !extra.isEmpty()) {
                                resultTempers.put(extraKey, extra);
                            }
                        }
                    }
                }

                loaded.put(category, resultTempers);
            }

            activeLines = loaded;
            if (modifiedMissing || !root.has("_说明")) {
                writeConfig(path, loaded);
            }
            updateTimestamp(path);
        } catch (Exception e) {
            SwordNurture.LOGGER.warn("读取灵智台词配置文件失败（保留当前生效台词）：{}", e.getMessage());
            updateTimestamp(path);
        }
    }

    public static void checkAutoReload() {
        long nowMs = System.currentTimeMillis();
        if (nowMs - lastCheckTimeMs < 2500L) {
            return;
        }
        lastCheckTimeMs = nowMs;
        Path path = getConfigPath();
        try {
            if (!Files.exists(path)) {
                loadOrCreate();
                return;
            }
            long modifiedMs = Files.getLastModifiedTime(path).toMillis();
            if (modifiedMs != lastKnownModifiedMs) {
                loadOrCreate();
            }
        } catch (IOException ignored) {
        }
    }

    public static String pick(String category, String temperament, Random random, Map<String, String> placeholders) {
        checkAutoReload();
        Map<String, List<String>> byTemper = activeLines.get(category);
        if (byTemper == null || byTemper.isEmpty()) {
            return "";
        }
        List<String> list = byTemper.get(temperament);
        if (list == null || list.isEmpty()) {
            list = byTemper.get("default");
        }
        if (list == null || list.isEmpty()) {
            return "";
        }
        String template = list.get(random.nextInt(list.size()));
        if (placeholders != null) {
            for (Map.Entry<String, String> entry : placeholders.entrySet()) {
                template = template.replace("{" + entry.getKey() + "}", entry.getValue());
            }
        }
        return template;
    }

    private static List<String> readStringList(JsonObject parent, String key) {
        if (parent == null || !parent.has(key)) {
            return null;
        }
        JsonElement el = parent.get(key);
        if (el.isJsonArray()) {
            List<String> out = new ArrayList<>();
            for (JsonElement item : el.getAsJsonArray()) {
                if (item.isJsonPrimitive() && !item.getAsString().isBlank()) {
                    out.add(item.getAsString());
                }
            }
            return out.isEmpty() ? null : out;
        }
        if (el.isJsonPrimitive() && !el.getAsString().isBlank()) {
            return new ArrayList<>(List.of(el.getAsString()));
        }
        return null;
    }

    private static void writeConfig(Path path, Map<String, Map<String, List<String>>> data) {
        try {
            Files.createDirectories(path.getParent());
            JsonObject root = new JsonObject();
            root.addProperty("_说明", README_TEXT);
            for (Map.Entry<String, Map<String, List<String>>> cat : data.entrySet()) {
                root.add(cat.getKey(), GSON.toJsonTree(cat.getValue()));
            }
            Files.writeString(path, GSON.toJson(root), StandardCharsets.UTF_8);
        } catch (IOException e) {
            SwordNurture.LOGGER.warn("写入灵智台词配置文件失败：{}", e.getMessage());
        }
    }

    private static void updateTimestamp(Path path) {
        try {
            if (Files.exists(path)) {
                lastKnownModifiedMs = Files.getLastModifiedTime(path).toMillis();
            }
        } catch (IOException ignored) {
        }
    }

    private static Map<String, Map<String, List<String>>> createDefaults() {
        Map<String, Map<String, List<String>>> root = new LinkedHashMap<>();

        root.put("first_wisdom", group(
                "灵识初开~ 剑主，以后可不许嫌我话多呀！",
                "吾灵既醒，正欲饮尽世间妖邪之血！",
                "剑魂已成，此后风雨刀兵，吾与剑主共担。",
                "混沌初开，一缕灵智栖于锋芒，幸会剑主。",
                "既已通灵，切莫用凡俗之物污了吾身。",
                "灵智初开，愿随剑主斩破前路。"
        ));

        root.put("breakthrough", group(
                "哇，参悟了「{art}」！快拿去试试手感吧~",
                "「{art}」入体，刃口愈发饥渴了！",
                "「{art}」既成，吾锋更沉稳一分。",
                "大道流转，「{art}」已与剑脉相融。",
                "区区「{art}」，不过锦上添花罢了。",
                "境随心转，已铭刻神通「{art}」。"
        ));

        root.put("equip", group(
                "好久不见啦剑主，今天去斩哪方妖魔？",
                "终于出鞘了吗？快找个活物试剑！",
                "剑已在手，请剑主随时驱策。",
                "心剑合一，万物皆可为刃。",
                "握紧了，别挥偏了本剑的锋芒。",
                "剑身轻鸣，候主驱使。"
        ));

        root.put("recall_same", group(
                "呼——飞回来啦，接稳咯！",
                "正愁无聊，终于叫我回来了！",
                "归入剑主掌中，稳如磐石。",
                "念起剑至，如影随形。",
                "哼，算你还记得召回本剑。",
                "剑鸣归鞘，谨听吩咐。"
        ));

        root.put("recall_cross", group(
                "嘿咻！隔着世界也能一眼找回你身边~",
                "区区界壁，岂能拦住吾奔赴战场！",
                "万里破界而来，幸不辱命。",
                "一念通万界，剑主召唤，虽远必至。",
                "别随随便便把本剑丢在异界，蠢笨！",
                "破界归掌，随主迎敌。"
        ));

        root.put("out_of_view", group(
                "小心！{dir} {steps} 步外有「{mob}」摸过来啦！",
                "嘿嘿，{dir} {steps} 步藏着只「{mob}」，回头宰了它！",
                "戒备！{dir}约 {steps} 步有「{mob}」逼近。",
                "神识微警，{dir} {steps} 步外「{mob}」杀气浮动。",
                "喂，{dir}那只卑劣的「{mob}」离你只有 {steps} 步了！",
                "警觉！{dir} {steps} 步处发现「{mob}」。"
        ));

        root.put("guard_parry", group(
                "抓到偷袭的坏家伙了！本剑帮你挡下来咯~",
                "竟敢偷袭剑主？下一剑便取它性命！",
                "剑影护主，休想伤剑主分毫。",
                "灵觉先动，化险为夷。",
                "哼，连本剑的剑主也敢偷袭，不自量力。",
                "灵剑护主，卸去来袭一击。"
        ));

        root.put("patrol_on", group(
                "出鞘巡护啦！周围的宵小交给我吧~",
                "哈哈哈，终于放我自由猎杀了！",
                "剑出护法，方圆十二步由吾镇守。",
                "身外化身，自主巡弋斩妖。",
                "不必你动手，本剑亲自清理门户。",
                "佩剑离鞘，随行巡护。"
        ));

        root.put("patrol_off", group(
                "玩够啦，乖乖回背包歇会儿~",
                "啧，才刚活动开筋骨呢……",
                "收锋归鞘，静候再战。",
                "锋芒内敛，返璞归真。",
                "也罢，姑且回鞘养神。",
                "巡护暂歇，归返入包。"
        ));

        root.put("kill", group(
                "漂亮！那只「{mob}」撑不过一合~",
                "「{mob}」已伏诛，再多来些血气！",
                "「{mob}」已斩，剑主稳扎稳打。",
                "斩尽「{mob}」，尘埃落定。",
                "区区「{mob}」，不值一哂。",
                "已诛灭「{mob}」。"
        ));

        root.put("low_hp", group(
                "呜哇！剑主你伤得好重，快往后退呀！",
                "血味太浓了……剑主，撑住别倒下！",
                "剑主伤重！请暂避锋芒、服药回气！",
                "生机微弱，剑主当以保重元神为上。",
                "别死了！本剑可不想换个平庸的主人！",
                "剑主重伤，请速退避回血！"
        ));

        root.put("low_energy", group(
                "灵力快见底咯，记得准备灵石呀~",
                "灵气所剩无几，不够痛快砍杀！",
                "剑内灵息仅余一成半，请剑主留心续航。",
                "灵海渐浅，宜择机吐纳补灵。",
                "灵力快枯了，别指望空乏时还能尽展神威。",
                "剑身灵力不足，请适时补充。"
        ));

        root.put("empty_energy", group(
                "没灵力啦没灵力啦！快送我回剑坛充会儿灵吧~",
                "灵息枯竭……快喂我灵石！",
                "剑内灵力已涸，威能减半，请入坛温养。",
                "气海空竭，当归剑坛吐纳周天。",
                "灵力都要被你榨干了，快给本剑供奉灵石！",
                "灵力已尽，请归剑坛蓄灵。"
        ));

        root.put("cross_dim_rescue", group(
                "吓死剑了！还好及时撕开虚空赶到，剑主快退！",
                "好大的胆子！敢动吾主性命，这一笔本剑亲自讨回来！",
                "破界而来，定保剑主周全，退至吾锋之后！",
                "感应到剑主死劫，不惜裂界护驾，万幸无恙。",
                "区区死厄也敢留吾主？本剑未许，谁也夺不走你的命！",
                "破界护主，挡下绝命一击！"
        ));

        return root;
    }

    private static Map<String, List<String>> group(
            String agile,
            String blood,
            String heavy,
            String mystic,
            String proud,
            String fallback
    ) {
        Map<String, List<String>> map = new LinkedHashMap<>();
        map.put("灵动", new ArrayList<>(List.of(agile)));
        map.put("嗜血", new ArrayList<>(List.of(blood)));
        map.put("重锋", new ArrayList<>(List.of(heavy)));
        map.put("通玄", new ArrayList<>(List.of(mystic)));
        map.put("孤傲", new ArrayList<>(List.of(proud)));
        map.put("default", new ArrayList<>(List.of(fallback)));
        return map;
    }
}

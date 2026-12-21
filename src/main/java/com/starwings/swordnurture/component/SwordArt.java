package com.starwings.swordnurture.component;

import com.starwings.swordnurture.registry.ModBlocks;
import com.starwings.swordnurture.registry.ModItems;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.registry.tag.BiomeTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.World;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

public enum SwordArt {
    // 1. 空间系
    SWORD_COME("sword_come", "剑来", ArtCategory.SPACE, ArtRarity.SPIRIT, "同世界任意剑坛一键召回本命剑", 1, null),
    WORLD_BREAKER("world_breaker", "剑来·破界", ArtCategory.SPACE, ArtRarity.MYSTIC, "无视下界与末地壁垒跨界召回本命剑", 2, "sword_come"),
    FLASH_SLASH("flash_slash", "瞬身斩", ArtCategory.SPACE, ArtRarity.MYSTIC, "向前瞬身突进并斩出路径剑气", 2, null),
    VOID_SLASH("void_slash", "斩破虚空", ArtCategory.SPACE, ArtRarity.IMMORTAL, "挥剑斩开空间裂隙步入虚空行走，须在灵力耗尽前再斩裂隙而出", 3, null),
    SKY_CLEAVE("sky_cleave", "裂穹一剑", ArtCategory.SPACE, ArtRarity.IMMORTAL, "自轮盘催动凌空蓄势（右键切横/纵，微步移位，左键挥出），斩出毁天灭地的巨型剑气造成高额伤害与少量地形破坏掉落", 3, null),

    // 2. 身法系
    SWIFT_FOLLOW("swift_follow", "追风连斩", ArtCategory.AGILITY, ArtRarity.SPIRIT, "大幅提升挥剑攻速，攻击概率（暴击必触）瞬现两道虚影分剑交叉协同补斩", 1, null),
    SWORD_FLIGHT("sword_flight", "御剑", ArtCategory.AGILITY, ArtRarity.MYSTIC, "脚踏飞剑御空飞行，灵力耗尽自动缓降", 2, null),
    CLOUD_DANCE("cloud_dance", "剑舞流云", ArtCategory.AGILITY, ArtRarity.IMMORTAL, "可于 X 轮盘选定按 C 踏流云向准星突刺；支持 WASD 多段踏剑腾挪、高坠自动流云缓落、疾跑/高速/滞空连斩挑空与潜行云坠下劈", 2, null),

    // 3. 守护系
    SWORD_AEGIS("sword_aegis", "剑罡震锋", ArtCategory.GUARDIAN, ArtRarity.MORTAL, "持剑受击、格挡或触发「护主」挡伤时震出剑气罡环，震退周围敌人并反伤", 1, null),
    GUARD_MASTER("guard_master", "护主", ArtCategory.GUARDIAN, ArtRarity.SPIRIT, "置于背包即可生效：受敌方攻击时自动飞出灵剑格挡伤害", 1, null),
    ARMOR_BREAKER("armor_breaker", "破甲重剑", ArtCategory.GUARDIAN, ArtRarity.SPIRIT, "无视部分护甲并大幅削弱敌方盾牌防御", 2, null),
    SWORD_SANCTUARY("sword_sanctuary", "插剑成阵", ArtCategory.GUARDIAN, ArtRarity.MYSTIC, "于轮盘选定后按 C 插剑入地为阵眼，撑开剑气庇护界域阻敌挡矢、润养气血，并与五灵属性共鸣", 2, null),

    // 4. 血魔系
    BLOOD_AURA("blood_aura", "煞气凛然", ArtCategory.BLOOD, ArtRarity.MORTAL, "击杀敌人叠加最高 10 层煞气，提升伤害与移速并显化螺旋血煞丝带", 1, null),
    BLOODTHIRST_SLASH("bloodthirst_slash", "嗜血狂斩", ArtCategory.BLOOD, ArtRarity.SPIRIT, "近战命中按造成伤害比例吸血，残血梯度增伤并伴随猩红残月剑芒", 1, null),
    SYMBIOSIS("symbiosis", "共生", ArtCategory.BLOOD, ArtRarity.MYSTIC, "R 轮盘立人剑血契：献血化海量灵力、灵血互通、境界反哺气血攻抗，濒死燃灵替主承劫", 2, null),
    CRIMSON_TEMPEST("crimson_tempest", "血海修罗", ArtCategory.BLOOD, ArtRarity.IMMORTAL, "X 轮盘选定按 C 展开半径 28 格血海修罗界与血红迷雾，唤修罗法相协同巨斩，再按 C 引爆血海归元群吸", 3, null),

    // 5. 五灵系
    ELEMENT_METAL("element_metal", "金灵·锐金破甲", ArtCategory.METAL, ArtRarity.SPIRIT, "提升暴击率与暴伤，附带锐金破甲", 1, null),
    ELEMENT_WOOD("element_wood", "木灵·青藤汲生", ArtCategory.WOOD, ArtRarity.SPIRIT, "命中缠绕减速目标并吸取生命", 1, null),
    ELEMENT_WATER("element_water", "水灵·玄冰凝霜", ArtCategory.WATER, ArtRarity.SPIRIT, "附带冰缓效果并降低技能灵力消耗", 1, null),
    ELEMENT_FIRE("element_fire", "火灵·业火焚心", ArtCategory.FIRE, ArtRarity.SPIRIT, "点燃目标并在叠层后引爆范围爆燃", 1, null),
    ELEMENT_EARTH("element_earth", "土灵·厚土镇岳", ArtCategory.EARTH, ArtRarity.SPIRIT, "强力击退敌人并概率凝聚临时护盾", 1, null),
    FIVE_ELEMENTS_CYCLE("five_elements_cycle", "五行轮转", ArtCategory.FIVE_CYCLE, ArtRarity.IMMORTAL, "每次挥剑轮转附加不同五灵元素爆伤", 3, null),

    // 6. 灵魂系
    CLEAR_INTENT("clear_intent", "剑意通明", ArtCategory.SOUL, ArtRarity.MORTAL, "提升剑坛聚灵速度与剑内最大灵力上限", 1, null),
    SWORD_WISDOM("sword_wisdom", "灵智", ArtCategory.SOUL, ArtRarity.SPIRIT, "诞生自我意识，解锁字幕传情与高阶伴战前置", 2, null),
    SWORD_PATROL("sword_patrol", "剑巡", ArtCategory.SOUL, ArtRarity.MYSTIC, "诞生灵智后自主护卫巡弋：佩剑常浮剑主身侧，自动施展多重御剑招式诛灭交战之敌", 2, "sword_wisdom"),
    MYRIAD_SWORDS("myriad_swords", "万剑归宗", ArtCategory.SOUL, ArtRarity.IMMORTAL, "显化三十六柄灵剑成阵，可御剑成群追星逐月，亦可汇聚法相巨剑凌空挥斩", 3, null),
    SWORD_SPIRIT("sword_spirit", "剑灵现世", ArtCategory.SOUL, ArtRarity.IMMORTAL, "脱离剑身化为实体剑灵伙伴现世伴战", 4, "sword_wisdom"),

    // 7. 天地奇遇系（天地异象级终极神通）
    CLOUD_TILT_SWORD("cloud_tilt_sword", "云剑·天倾", ArtCategory.TRIBULATION_CLOUD, ArtRarity.IMMORTAL, "R 轮盘引九霄云海汇聚百丈蓬松巨剑从天际劈落，不毁地形，云浪席卷百余格对除剑主外一切众生造成毁灭性重创", 4, null);

    public enum ArtCategory {
        SPACE("空间系", Formatting.DARK_AQUA),
        AGILITY("身法系", Formatting.AQUA),
        GUARDIAN("守护系", Formatting.YELLOW),
        BLOOD("血魔系", Formatting.DARK_RED),
        METAL("五灵·金", Formatting.GOLD),
        WOOD("五灵·木", Formatting.GREEN),
        WATER("五灵·水", Formatting.BLUE),
        FIRE("五灵·火", Formatting.RED),
        EARTH("五灵·土", Formatting.GOLD),
        FIVE_CYCLE("五灵·轮转", Formatting.LIGHT_PURPLE),
        SOUL("灵魂系", Formatting.LIGHT_PURPLE),
        TRIBULATION_CLOUD("奇遇·云霄", Formatting.WHITE);

        private final String displayName;
        private final Formatting color;

        ArtCategory(String displayName, Formatting color) {
            this.displayName = displayName;
            this.color = color;
        }

        public String getDisplayName() {
            return displayName;
        }

        public Formatting getColor() {
            return color;
        }
    }

    public enum ArtRarity {
        MORTAL("凡", Formatting.WHITE, 20),
        SPIRIT("灵", Formatting.AQUA, 14),
        MYSTIC("玄", Formatting.LIGHT_PURPLE, 8),
        IMMORTAL("仙", Formatting.GOLD, 4);

        private final String label;
        private final Formatting color;
        private final int baseWeight;

        ArtRarity(String label, Formatting color, int baseWeight) {
            this.label = label;
            this.color = color;
            this.baseWeight = baseWeight;
        }

        public String getLabel() {
            return label;
        }

        public Formatting getColor() {
            return color;
        }

        public int getBaseWeight() {
            return baseWeight;
        }
    }

    private final String id;
    private final String displayName;
    private final ArtCategory category;
    private final ArtRarity rarity;
    private final String description;
    private final int minTargetRealm;
    private final String requiredArtId;

    SwordArt(String id, String displayName, ArtCategory category, ArtRarity rarity, String description,
             int minTargetRealm, String requiredArtId) {
        this.id = id;
        this.displayName = displayName;
        this.category = category;
        this.rarity = rarity;
        this.description = description;
        this.minTargetRealm = minTargetRealm;
        this.requiredArtId = requiredArtId;
    }

    public String getId() {
        return id;
    }

    public String getDisplayName() {
        return displayName;
    }

    public ArtCategory getCategory() {
        return category;
    }

    public ArtRarity getRarity() {
        return rarity;
    }

    public String getDescription() {
        return description;
    }

    public static SwordArt byId(String id) {
        for (SwordArt art : values()) {
            if (art.id.equals(id)) {
                return art;
            }
        }
        return null;
    }

    public static boolean isDaoSealItem(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        Item item = stack.getItem();
        return item == ModItems.SEAL_SPACE
                || item == ModItems.SEAL_AGILITY
                || item == ModItems.SEAL_GUARDIAN
                || item == ModItems.SEAL_BLOOD
                || item == ModItems.SEAL_ELEMENTS
                || item == ModItems.SEAL_SOUL;
    }

    public static List<String> rollThreeChoices(ServerWorld world, BlockPos altarPos,
                                                SwordNurtureData data, List<ItemStack> cornerItems) {
        return rollThreeChoicesForRealm(world, altarPos, data, cornerItems, data.realm() + 1);
    }

    /**
     * 按目标境界与四角供奉物/道印抽取 3 道候选神通：
     * <ul>
     *     <li><b>道印保底</b>：2 枚同系道印保底 ≥1 张该系；4 枚同系道印优先全出该系；</li>
     *     <li><b>品阶保底</b>：2 阶保底 ≥1 张灵/玄；3 阶保底 ≥1 张玄/仙；4 阶保底 ≥1 张仙品；</li>
     *     <li><b>高空奇遇保底</b>：4 阶且高空露天（Y≥120）保底 1 个符位出现「云剑·天倾」。</li>
     * </ul>
     */
    public static List<String> rollThreeChoicesForRealm(ServerWorld world, BlockPos altarPos,
                                                        SwordNurtureData data, List<ItemStack> cornerItems,
                                                        int targetRealm) {
        Map<ArtCategory, Integer> weights = computeCategoryWeights(world, altarPos, data, cornerItems);
        boolean isHighCloudSky = altarPos.getY() >= 120 && world.isSkyVisible(altarPos.up());

        int fiveElementCount = 0;
        for (String owned : data.arts()) {
            SwordArt a = byId(owned);
            if (a != null && isFiveElement(a.category)) {
                fiveElementCount++;
            }
        }

        // 统计四角/碑座道印数量以执行定向保底
        Map<String, Integer> sealCounts = new java.util.HashMap<>();
        if (cornerItems != null) {
            for (ItemStack s : cornerItems) {
                if (s == null || s.isEmpty()) continue;
                String group = getSealGroup(s.getItem());
                if (group != null) {
                    sealCounts.merge(group, 1, Integer::sum);
                }
            }
        }
        String dominantSealGroup = null;
        int dominantSealCount = 0;
        for (Map.Entry<String, Integer> e : sealCounts.entrySet()) {
            if (e.getValue() > dominantSealCount) {
                dominantSealCount = e.getValue();
                dominantSealGroup = e.getKey();
            }
        }

        List<SwordArt> candidates = new ArrayList<>();
        List<Integer> candidateWeights = new ArrayList<>();

        for (SwordArt art : values()) {
            if (data.arts().contains(art.id)) continue;
            if (art.minTargetRealm > targetRealm) continue;
            if (art.requiredArtId != null && !data.arts().contains(art.requiredArtId)) continue;
            // 五行轮转保留为后期特殊神兵特性，不从普通剑坛突破中抽取
            if (art == FIVE_ELEMENTS_CYCLE) continue;
            // 五灵属性（金/木/水/火/土）彻底互斥：每把剑最多只能拥有其中一种属性
            if (isFiveElement(art.category) && fiveElementCount >= 1) continue;
            if (art.category == ArtCategory.TRIBULATION_CLOUD && !isHighCloudSky) continue;

            int catWeight = weights.getOrDefault(art.category, 10);
            int totalWeight = Math.max(1, (art.rarity.baseWeight * catWeight) / 10);
            // 前置进阶神通顺滑加权
            if (art.requiredArtId != null && data.arts().contains(art.requiredArtId)) {
                totalWeight *= 2;
            }
            candidates.add(art);
            candidateWeights.add(totalWeight);
        }

        List<String> result = new ArrayList<>();
        Random random = world.getRandom();

        // 1. 4 阶太虚高空奇遇保底：保底 1 个符位出现「云剑·天倾」
        if (targetRealm >= 4 && isHighCloudSky && candidates.contains(CLOUD_TILT_SWORD)) {
            int idx = candidates.indexOf(CLOUD_TILT_SWORD);
            result.add(candidates.remove(idx).id);
            candidateWeights.remove(idx);
        }

        // 2. 道印定向保底（4 枚优先全出该系；2~3 枚保底至少 1 张该系）
        if (dominantSealGroup != null && dominantSealCount >= 2) {
            final String sealGroupFinal = dominantSealGroup;
            int guaranteedFromSeal = (dominantSealCount >= 4) ? (3 - result.size()) : 1;
            for (int g = 0; g < guaranteedFromSeal && result.size() < 3; g++) {
                String picked = pickMatchingWeighted(candidates, candidateWeights, random,
                        art -> matchesSealGroup(art.category, sealGroupFinal));
                if (picked != null) {
                    result.add(picked);
                } else {
                    break;
                }
            }
        }

        // 3. 境界品阶保底（避免高阶突破抽满屏凡品）
        if (result.size() < 3 && targetRealm >= 2) {
            boolean hasHighRarity = false;
            for (String id : result) {
                SwordArt a = byId(id);
                if (a != null && meetsRealmRarityFloor(a.rarity, targetRealm)) {
                    hasHighRarity = true;
                    break;
                }
            }
            if (!hasHighRarity) {
                String picked = pickMatchingWeighted(candidates, candidateWeights, random,
                        art -> meetsRealmRarityFloor(art.rarity, targetRealm));
                if (picked != null) {
                    result.add(picked);
                }
            }
        }

        // 4. 其余空位按权重抽取补满至 3 张
        while (result.size() < 3 && !candidates.isEmpty()) {
            String picked = pickMatchingWeighted(candidates, candidateWeights, random, art -> true);
            if (picked == null) break;
            result.add(picked);
        }
        return result;
    }

    private static boolean meetsRealmRarityFloor(ArtRarity rarity, int targetRealm) {
        if (targetRealm >= 4) return rarity == ArtRarity.IMMORTAL;
        if (targetRealm == 3) return rarity == ArtRarity.MYSTIC || rarity == ArtRarity.IMMORTAL;
        return rarity == ArtRarity.SPIRIT || rarity == ArtRarity.MYSTIC || rarity == ArtRarity.IMMORTAL;
    }

    private static String pickMatchingWeighted(
            List<SwordArt> candidates,
            List<Integer> weights,
            Random random,
            java.util.function.Predicate<SwordArt> filter
    ) {
        int sum = 0;
        for (int i = 0; i < candidates.size(); i++) {
            if (filter.test(candidates.get(i))) {
                sum += weights.get(i);
            }
        }
        if (sum <= 0) return null;
        int roll = random.nextInt(sum);
        int acc = 0;
        for (int i = 0; i < candidates.size(); i++) {
            if (!filter.test(candidates.get(i))) continue;
            acc += weights.get(i);
            if (roll < acc) {
                weights.remove(i);
                return candidates.remove(i).id;
            }
        }
        return null;
    }

    private static String getSealGroup(Item item) {
        if (item == ModItems.SEAL_SPACE) return "space";
        if (item == ModItems.SEAL_AGILITY) return "agility";
        if (item == ModItems.SEAL_GUARDIAN) return "guardian";
        if (item == ModItems.SEAL_BLOOD) return "blood";
        if (item == ModItems.SEAL_ELEMENTS) return "elements";
        if (item == ModItems.SEAL_SOUL) return "soul";
        return null;
    }

    private static boolean matchesSealGroup(ArtCategory cat, String group) {
        return switch (group) {
            case "space" -> cat == ArtCategory.SPACE;
            case "agility" -> cat == ArtCategory.AGILITY;
            case "guardian" -> cat == ArtCategory.GUARDIAN;
            case "blood" -> cat == ArtCategory.BLOOD;
            case "elements" -> isFiveElement(cat);
            case "soul" -> cat == ArtCategory.SOUL;
            default -> false;
        };
    }

    public static boolean isFiveElement(ArtCategory cat) {
        return cat == ArtCategory.METAL || cat == ArtCategory.WOOD || cat == ArtCategory.WATER
                || cat == ArtCategory.FIRE || cat == ArtCategory.EARTH;
    }

    public static SwordArt getSwordElement(SwordNurtureData data) {
        if (data == null) {
            return null;
        }
        for (String id : data.arts()) {
            SwordArt art = byId(id);
            if (art != null && isFiveElement(art.category)) {
                return art;
            }
        }
        return null;
    }

    private static Map<ArtCategory, Integer> computeCategoryWeights(ServerWorld world, BlockPos altarPos,
                                                                    SwordNurtureData data, List<ItemStack> cornerItems) {
        Map<ArtCategory, Integer> map = new EnumMap<>(ArtCategory.class);
        for (ArtCategory c : ArtCategory.values()) {
            map.put(c, 10);
        }

        // 1. 群系与维度权重关联
        RegistryEntry<Biome> biome = world.getBiome(altarPos);
        RegistryKey<World> dim = world.getRegistryKey();

        if (dim == World.END || biome.isIn(BiomeTags.IS_END) || altarPos.getY() >= 120) {
            addWeight(map, ArtCategory.SPACE, 35);
        }
        if (biome.isIn(BiomeTags.IS_MOUNTAIN) || biome.isIn(BiomeTags.IS_HILL) || biome.matchesKey(BiomeKeys.CHERRY_GROVE)) {
            addWeight(map, ArtCategory.AGILITY, 25);
        }
        if (altarPos.getY() <= 0 || biome.matchesKey(BiomeKeys.DEEP_DARK) || biome.isIn(BiomeTags.IS_TAIGA)) {
            addWeight(map, ArtCategory.GUARDIAN, 25);
        }
        if (dim == World.NETHER || biome.isIn(BiomeTags.IS_NETHER)) {
            addWeight(map, ArtCategory.BLOOD, 30);
            addWeight(map, ArtCategory.FIRE, 30);
        }
        if (biome.isIn(BiomeTags.IS_BADLANDS) || biome.isIn(BiomeTags.IS_MOUNTAIN)) {
            addWeight(map, ArtCategory.METAL, 20);
        }
        if (biome.isIn(BiomeTags.IS_FOREST) || biome.isIn(BiomeTags.IS_JUNGLE)) {
            addWeight(map, ArtCategory.WOOD, 25);
        }
        if (biome.isIn(BiomeTags.IS_OCEAN) || biome.isIn(BiomeTags.IS_RIVER)
                || biome.matchesKey(BiomeKeys.SNOWY_PLAINS) || biome.matchesKey(BiomeKeys.ICE_SPIKES)
                || biome.matchesKey(BiomeKeys.FROZEN_PEAKS) || biome.matchesKey(BiomeKeys.SNOWY_TAIGA)) {
            addWeight(map, ArtCategory.WATER, 25);
        }
        if (biome.matchesKey(BiomeKeys.DESERT) || biome.isIn(BiomeTags.IS_SAVANNA)) {
            addWeight(map, ArtCategory.FIRE, 20);
        }
        if (biome.isIn(BiomeTags.IS_OVERWORLD) && altarPos.getY() < 40) {
            addWeight(map, ArtCategory.EARTH, 20);
        }
        if (biome.matchesKey(BiomeKeys.CHERRY_GROVE) || biome.matchesKey(BiomeKeys.MUSHROOM_FIELDS)
                || biome.matchesKey(BiomeKeys.DEEP_DARK)) {
            addWeight(map, ArtCategory.SOUL, 25);
        }

        // 2. 天时奇遇加权
        if (world.isNight()) {
            addWeight(map, ArtCategory.BLOOD, 15);
        }
        if (altarPos.getY() >= 120 && world.isSkyVisible(altarPos.up())) {
            addWeight(map, ArtCategory.TRIBULATION_CLOUD, 45);
        }

        // 3. 四角流派道印与灵材定向引导（道印优先级最高）
        if (cornerItems != null) {
            for (ItemStack stack : cornerItems) {
                if (stack == null || stack.isEmpty()) continue;
                Item item = stack.getItem();
                if (item == ModItems.SEAL_SPACE) {
                    addWeight(map, ArtCategory.SPACE, 70);
                } else if (item == ModItems.SEAL_AGILITY) {
                    addWeight(map, ArtCategory.AGILITY, 70);
                } else if (item == ModItems.SEAL_GUARDIAN) {
                    addWeight(map, ArtCategory.GUARDIAN, 70);
                } else if (item == ModItems.SEAL_BLOOD) {
                    addWeight(map, ArtCategory.BLOOD, 70);
                } else if (item == ModItems.SEAL_ELEMENTS) {
                    addWeight(map, ArtCategory.METAL, 50);
                    addWeight(map, ArtCategory.WOOD, 50);
                    addWeight(map, ArtCategory.WATER, 50);
                    addWeight(map, ArtCategory.FIRE, 50);
                    addWeight(map, ArtCategory.EARTH, 50);
                } else if (item == ModItems.SEAL_SOUL) {
                    addWeight(map, ArtCategory.SOUL, 70);
                } else if (item == Items.ENDER_PEARL || item == Items.CHORUS_FRUIT || item == Items.ENDER_EYE) {
                    addWeight(map, ArtCategory.SPACE, 35);
                } else if (item == Items.PHANTOM_MEMBRANE || item == Items.FEATHER || item == Items.DRAGON_BREATH
                        || item == Items.WIND_CHARGE || item == Items.BREEZE_ROD) {
                    addWeight(map, ArtCategory.AGILITY, 35);
                    addWeight(map, ArtCategory.TRIBULATION_CLOUD, 35);
                } else if (item == Items.SHIELD || item == Items.TURTLE_SCUTE || item == Items.NETHERITE_INGOT) {
                    addWeight(map, ArtCategory.GUARDIAN, 35);
                } else if (item == Items.WITHER_SKELETON_SKULL || item == Items.GHAST_TEAR || item == Items.ROTTEN_FLESH) {
                    addWeight(map, ArtCategory.BLOOD, 35);
                } else if (item == Items.IRON_BLOCK || item == Items.GOLD_BLOCK || item == Items.RAW_GOLD || item == Items.RAW_IRON) {
                    addWeight(map, ArtCategory.METAL, 35);
                } else if (item == Items.OAK_LOG || item == Items.MOSS_BLOCK || item == Items.VINE || item == Items.OAK_SAPLING) {
                    addWeight(map, ArtCategory.WOOD, 35);
                } else if (item == Items.ICE || item == Items.BLUE_ICE || item == Items.PRISMARINE_SHARD || item == Items.WATER_BUCKET) {
                    addWeight(map, ArtCategory.WATER, 35);
                } else if (item == Items.BLAZE_POWDER || item == Items.MAGMA_CREAM || item == Items.MAGMA_BLOCK) {
                    addWeight(map, ArtCategory.FIRE, 35);
                } else if (item == Items.OBSIDIAN || item == Items.DEEPSLATE || item == Items.SANDSTONE) {
                    addWeight(map, ArtCategory.EARTH, 35);
                } else if (item == ModItems.DRAGON_BONE || item == Items.AMETHYST_SHARD || item == Items.NETHER_STAR
                        || item == ModBlocks.SPIRIT_STONE_BLOCK.asItem()) {
                    addWeight(map, ArtCategory.SOUL, 35);
                }
            }
        }

        // 4. 先天剑格倾向
        switch (data.temperament()) {
            case "灵动" -> { addWeight(map, ArtCategory.AGILITY, 18); addWeight(map, ArtCategory.SPACE, 15); }
            case "嗜血" -> addWeight(map, ArtCategory.BLOOD, 25);
            case "重锋" -> { addWeight(map, ArtCategory.GUARDIAN, 20); addWeight(map, ArtCategory.EARTH, 15); addWeight(map, ArtCategory.METAL, 15); }
            case "通玄" -> { addWeight(map, ArtCategory.SOUL, 18); addWeight(map, ArtCategory.FIVE_CYCLE, 15); }
            case "孤傲" -> { addWeight(map, ArtCategory.TRIBULATION_CLOUD, 18); addWeight(map, ArtCategory.SPACE, 12); }
        }

        return map;
    }

    private static void addWeight(Map<ArtCategory, Integer> map, ArtCategory cat, int delta) {
        map.put(cat, map.getOrDefault(cat, 10) + delta);
    }
}
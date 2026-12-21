package com.starwings.swordnurture.client.screen;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.systems.VertexSorter;
import com.starwings.swordnurture.block.entity.SwordAltarBlockEntity;
import com.starwings.swordnurture.client.ui.ClientUiConfig;
import com.starwings.swordnurture.client.ui.ModKeybinds;
import com.starwings.swordnurture.client.ui.ModUiWidgets;
import com.starwings.swordnurture.component.SwordArt;
import com.starwings.swordnurture.component.SwordNurtureData;
import com.starwings.swordnurture.component.SwordRealm;
import com.starwings.swordnurture.network.RecallWheelActionPayload;
import com.starwings.swordnurture.registry.ModBlocks;
import com.starwings.swordnurture.registry.ModComponents;
import com.starwings.swordnurture.registry.ModItems;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;

import java.util.List;

/**
 * 《养剑录》3D 实景双手捧书交互界面：
 * <ul>
 *     <li>背景全透明（无黑幕模糊），配合 {@code HeldItemRendererMixin} 第一人称双手实臂捧起书卷；</li>
 *     <li>第 1 篇「本命剑录」实时读取并展示当前本命剑修为、灵力、神通槽与已铭刻神通详情；</li>
 *     <li>其余 6 篇详述养剑、三阶剑阵布阵图（9×9 可视化阵图）、破境飞升阶梯、奇物铸炼、六大道印与操控秘诀；</li>
 *     <li>支持绕书脊 0°→180° 真实 3D 翻页动画与右侧 7 枚丝绸章节书签。</li>
 * </ul>
 */
public class SwordManualScreen extends Screen {
    private static final int BOOK_W = 356;
    private static final int BOOK_H = 232;
    private static final int HALF_W = BOOK_W / 2;

    private record DisplayItem(ItemStack stack, String label) {}

    private record Chapter(
            String tabLabel,
            int tabColor,
            String leftTitle,
            List<String> leftLines,
            List<DisplayItem> leftIcons,
            String rightTitle,
            List<String> rightLines,
            List<DisplayItem> rightIcons,
            int specialKind // 0=normal, 1=live bound sword, 2=9x9 formation map, 3=realm ladder
    ) {}

    private final List<Chapter> chapters;
    private int currentChapter = 0;

    private float openProgress = 0.0f;
    private boolean flipping = false;
    private int flipDirection = 1;
    private int targetChapter = 0;
    private float flipProgress = 0.0f;
    private long lastRenderNano = 0L;
    private float smoothTiltX = 8.0f;
    private float smoothTiltY = 0.0f;
    private List<OrderedText> pendingHoverTooltip = null;
    private BlockPos lookedAltarPos = null;
    private boolean altarBoundFeedback = false;

    public SwordManualScreen() {
        super(Text.literal("养剑录"));
        this.chapters = buildChapters();
        this.lookedAltarPos = detectLookedAltar();
    }

    private static BlockPos detectLookedAltar() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || mc.world == null) {
            return null;
        }
        HitResult hit = mc.player.raycast(6.0, 0.0f, false);
        if (hit instanceof BlockHitResult bhr && mc.world.getBlockEntity(bhr.getBlockPos()) instanceof SwordAltarBlockEntity) {
            return bhr.getBlockPos().toImmutable();
        }
        return null;
    }

    private static List<Chapter> buildChapters() {
        return List.of(
                new Chapter(
                        "本命", 0xFF3B474B,
                        "本命剑录",
                        List.of(),
                        List.of(),
                        "神通铭刻槽",
                        List.of(),
                        List.of(),
                        1
                ),
                new Chapter(
                        "养剑", 0xFF4B4539,
                        "一 · 本命血契",
                        List.of(
                                "一人一生，仅可温养一柄本命剑。",
                                "",
                                "【滴血立契】",
                                "主手持任意剑（副手留空），潜行",
                                "右键以 2 颗心精血入刃立契。",
                                "血契剑掉落后免疫火焰、岩浆与",
                                "爆炸，绝不轻易损毁。",
                                "",
                                "【斩断旧契】",
                                "若旧剑遗失或欲重养，持「忘尘露」",
                                "右键空剑坛即可斩断旧契重新立契。"
                        ),
                        List.of(
                                new DisplayItem(new ItemStack(Items.IRON_SWORD), "血契剑"),
                                new DisplayItem(new ItemStack(ModItems.CLEANSING_DEW), "忘尘露")
                        ),
                        "剑坛启灵",
                        List.of(
                                "【合成剑坛】",
                                "石剑+铁剑+金剑+钻石剑+4石+1灵石",
                                "（也可在野外寻找野生古剑坛借用）",
                                "",
                                "【四象启灵】",
                                "1. 将血契剑插入剑坛中央；",
                                "2. 剑坛四角各放 1 颗灵石（共4）；",
                                "3. 空手右键坛心引灵觉醒，并从",
                                "   三张浮空金纸中直选首招神通。",
                                "",
                                "【积攒修为与灵力】",
                                "杀敌、插坛挂机或于剑坛四角置灵石",
                                "（+100修为/灵力）均可温养增长。"
                        ),
                        List.of(
                                new DisplayItem(new ItemStack(ModBlocks.SWORD_ALTAR), "剑坛"),
                                new DisplayItem(new ItemStack(ModItems.SPIRIT_STONE), "灵石")
                        ),
                        0
                ),
                new Chapter(
                        "剑阵", 0xFF3D4D4A,
                        "二 · 聚灵剑阵",
                        List.of(
                                "以剑坛为中心铺设三阶同心剑阵，",
                                "插剑修炼速度成倍提升：",
                                "",
                                "· 无阵：1 灵气/秒",
                                "· 一阶 四象聚灵阵：3 灵气/秒",
                                "  距坛 (±2, ±2) 置 4 聚灵阵眼",
                                "· 二阶 八卦聚灵阵：6 灵气/秒",
                                "  距坛 (±3, 0)/(0, ±3) 置 4 灵玉阵眼",
                                "· 三阶 周天剑阵：12 灵气/秒",
                                "  距坛 (±4, ±4) 置 4 玄灵阵枢",
                                "",
                                "【阵图指引】",
                                "3纸+1灵石+1墨囊合成「阵图」，",
                                "右键切阶、右键剑坛投射地面虚影。"
                        ),
                        List.of(
                                new DisplayItem(new ItemStack(ModBlocks.SPIRIT_ARRAY_NODE), "聚灵阵眼"),
                                new DisplayItem(new ItemStack(ModBlocks.PROFOUND_ARRAY_NODE), "灵玉阵眼"),
                                new DisplayItem(new ItemStack(ModBlocks.SUPREME_ARRAY_NODE), "玄灵阵枢")
                        ),
                        "九宫剑阵俯视图",
                        List.of(),
                        List.of(
                                new DisplayItem(new ItemStack(ModItems.FORMATION_DIAGRAM), "阵图")
                        ),
                        2
                ),
                new Chapter(
                        "破境", 0xFF5B4B34,
                        "三 · 境界飞升",
                        List.of(
                                "修为圆满后，在剑坛任意一角放",
                                "1 枚对应突破媒介（余三角可放",
                                "道印定向），潜行空手右键坛心：",
                                "",
                                "【突破媒介配方】",
                                "· 凝罡灵晶：4灵石+4紫晶+1烈焰粉",
                                "· 幽冥剑心：4灵魂沙+2回响+2灵块+1钻",
                                "· 太虚龙髓：4末影眼+2灵块+2龙息+1龙骨",
                                "",
                                "【天地奇遇 · 云剑天倾】",
                                "海拔 Y≥120 露天高空突破四阶或",
                                "于高空悟道，必现仙品「云剑·天倾」。"
                        ),
                        List.of(
                                new DisplayItem(new ItemStack(ModItems.SPIRIT_CRYSTAL), "凝罡灵晶"),
                                new DisplayItem(new ItemStack(ModItems.SOUL_SWORD_CORE), "幽冥剑心"),
                                new DisplayItem(new ItemStack(ModItems.TAIXU_ESSENCE), "太虚龙髓")
                        ),
                        "四境升阶图谱",
                        List.of(),
                        List.of(
                                new DisplayItem(new ItemStack(ModItems.DRAGON_BONE), "真龙遗骨")
                        ),
                        3
                ),
                new Chapter(
                        "奇物", 0xFF424C42,
                        "四 · 野外奇观",
                        List.of(
                                "主世界云游可遇四大修仙奇观：",
                                "",
                                "· 灵石晶洞：深层地下，灵石母岩",
                                "  持续长出灵石晶簇（成熟掉4灵石，",
                                "  灵石块不可分解，勿挖毁母岩！）",
                                "· 野生古剑坛：含野生剑坛与残阵，",
                                "  前期未凑齐钻石剑亦可先启灵。",
                                "· 野外古剑冢：冢前宝箱藏灵石、",
                                "  随机流派道印、阵图与悟剑玉。",
                                "· 悟剑石台：天地奇物不可挖掘，",
                                "  野外右键「悟剑玉」可感应600格",
                                "  内最近悟剑碑方位（不消耗）。"
                        ),
                        List.of(
                                new DisplayItem(new ItemStack(ModBlocks.SPIRIT_CLUSTER), "灵石晶簇"),
                                new DisplayItem(new ItemStack(ModItems.SWORD_INSIGHT_JADE), "悟剑玉")
                        ),
                        "悟道与铸剑炉",
                        List.of(
                                "【悟剑碑】",
                                "供奉本命剑并可放 1~4 枚道印：",
                                "· 持悟剑玉右键：3秒觉醒展开三选一",
                                "  金纸，补满空神通槽（不升境界）",
                                "· 持忘尘露右键：洗去末位神通腾槽",
                                "",
                                "【铸剑炉 · 剑胎蜕变】",
                                "配方：4铁锭+3深板岩砖+1熔炉+1灵石",
                                "右键开炉，置入「本命剑 + 任意未",
                                "绑定新剑 + 2灵石」点击重铸剑胎，",
                                "100% 继承修为神通并合并附魔！",
                                "单放本命剑入炉还会自动修补耐久。"
                        ),
                        List.of(
                                new DisplayItem(new ItemStack(ModBlocks.SWORD_STELE), "悟剑碑"),
                                new DisplayItem(new ItemStack(ModBlocks.SWORD_FORGE), "铸剑炉")
                        ),
                        0
                ),
                new Chapter(
                        "神通", 0xFF4B424F,
                        "五 · 六大道印",
                        List.of(
                                "突破或悟道前，置入流派道印",
                                "即可引导天机显化对应神通：",
                                "· 2 枚同系道印：保底 ≥1 张该系",
                                "· 4 枚同系道印：优先全出该系",
                                "",
                                "【空间系 · 虚空道印】",
                                "剑来、破界、瞬身斩、斩破虚空",
                                "【身法系 · 流云道印】",
                                "御剑飞行、剑舞流云、追风连斩",
                                "【守护系 · 玄甲道印】",
                                "护主灵剑、剑巡、插剑成阵"
                        ),
                        List.of(
                                new DisplayItem(new ItemStack(ModItems.SEAL_SPACE), "虚空"),
                                new DisplayItem(new ItemStack(ModItems.SEAL_AGILITY), "流云"),
                                new DisplayItem(new ItemStack(ModItems.SEAL_GUARDIAN), "玄甲")
                        ),
                        "流派续录",
                        List.of(
                                "【血魔系 · 修罗血印】",
                                "煞气凛然、嗜血狂斩、共生、血海修罗",
                                "【五灵系 · 五行灵印】",
                                "金/木/水/火/土（单剑至多择一灵）",
                                "【灵魂系 · 剑魂道印】",
                                "剑意通灵、断空斩、万剑归宗",
                                "",
                                "【浮空金纸直选】",
                                "无论剑坛突破或悟剑碑悟道，展开",
                                "三张金纸后直接准星瞄准心仪金纸",
                                "并右键即可立刻铭刻，无需潜行！"
                        ),
                        List.of(
                                new DisplayItem(new ItemStack(ModItems.SEAL_BLOOD), "血煞"),
                                new DisplayItem(new ItemStack(ModItems.SEAL_ELEMENTS), "五灵"),
                                new DisplayItem(new ItemStack(ModItems.SEAL_SOUL), "剑魂")
                        ),
                        0
                ),
                new Chapter(
                        "秘诀", 0xFF5C3D36,
                        "六 · 灵盘秘诀",
                        List.of(
                                "主动神通统一收拢于动态灵盘：",
                                "",
                                "· [" + ModKeybinds.getWheelKeyLabel() + "] 动态神通轮盘（按住划选）：",
                                "  仅显现本命剑已领悟之主动神通。",
                                "  直放/开关技松手即施放或切换；",
                                "  战技类松手设为当前战技。",
                                "  万剑期间自动切为万剑指令盘。",
                                "",
                                "· [" + ModKeybinds.getCastKeyLabel() + "] 战技 / 控剑键：",
                                "  施展或蓄势当前所选战技，",
                                "  虚空斩出、血海归元、万剑控剑。"
                        ),
                        List.of(
                                new DisplayItem(new ItemStack(ModItems.SWORD_MANUAL), "养剑录"),
                                new DisplayItem(new ItemStack(Items.DIAMOND_SWORD), "本命剑")
                        ),
                        "剑来与御剑",
                        List.of(
                                "· [" + ModKeybinds.getSwordComeKeyLabel() + "] 剑来 · 召剑 / 归坛：",
                                "  剑不在手时轻点：一键「剑来」",
                                "  主手握剑时轻点：「剑归主坛」",
                                "· 定坛为归：",
                                "  准星望向剑坛后翻开《养剑录》，",
                                "  至末篇「设置」点击定坛即可。",
                                "",
                                "【御剑飞行】",
                                "空格升空、潜行键下降、疾跑疾驰，",
                                "俯冲蓄势再拉升可获额外动能加速。"
                        ),
                        List.of(
                                new DisplayItem(new ItemStack(ModBlocks.SWORD_ALTAR), "主剑坛"),
                                new DisplayItem(new ItemStack(Items.NETHERITE_SWORD), "仙剑")
                        ),
                        0
                ),
                new Chapter(
                        "设置", 0xFF3E4A43,
                        "七 · 界面设置",
                        List.of(),
                        List.of(),
                        "定坛为归",
                        List.of(),
                        List.of(),
                        4
                )
        );
    }

    private void startFlipTo(int nextIdx) {
        if (nextIdx < 0 || nextIdx >= chapters.size() || nextIdx == currentChapter || flipping) {
            return;
        }
        this.targetChapter = nextIdx;
        this.flipDirection = nextIdx > currentChapter ? 1 : -1;
        this.flipProgress = 0.0f;
        this.flipping = true;
        if (this.client != null && this.client.player != null) {
            this.client.player.playSound(SoundEvents.ITEM_BOOK_PAGE_TURN, 0.9f, flipDirection > 0 ? 1.05f : 0.92f);
        }
    }

    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
        // 保持背景完全透明：让真实 3D 游戏世界与第一人称双手捧书清晰可见！
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 1) {
            if (this.client != null && this.client.player != null) {
                this.client.player.playSound(SoundEvents.ITEM_BOOK_PAGE_TURN, 0.75f, 0.78f);
            }
            this.close();
            return true;
        }
        if (button != 0) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        int cx = this.width / 2;
        int cy = this.height / 2 + 2;
        int bx = cx - HALF_W;
        int by = cy - BOOK_H / 2;

        // 右侧 8 枚丝绸章节书签
        int tabX = bx + BOOK_W + 4;
        for (int i = 0; i < chapters.size(); i++) {
            int ty = by + 10 + i * 26;
            if (mouseX >= tabX - 4 && mouseX <= tabX + 36 && mouseY >= ty && mouseY <= ty + 21) {
                startFlipTo(i);
                return true;
            }
        }

        // 「设置」页交互按钮（优先于页角翻页判定，与 renderSettingsChapter 坐标严格对齐）
        if (!flipping && chapters.get(currentChapter).specialKind() == 4) {
            int leftX = bx + 14;
            int rightX = cx + 10;
            int contentY = by + 30;
            // 左页按钮 1：HUD 位置切换
            if (isInRect(mouseX, mouseY, leftX, contentY + 14, 144, 20)) {
                ClientUiConfig.setHudPosition(ClientUiConfig.getHudPosition().next());
                playClickSound();
                return true;
            }
            // 左页按钮 2：HUD 空闲淡出切换
            if (isInRect(mouseX, mouseY, leftX, contentY + 46, 144, 20)) {
                ClientUiConfig.setHudAutoFade(!ClientUiConfig.isHudAutoFade());
                playClickSound();
                return true;
            }
            // 右页按钮：望坛定归
            if (lookedAltarPos != null && isInRect(mouseX, mouseY, rightX, contentY + 62, 144, 22)) {
                ClientPlayNetworking.send(new RecallWheelActionPayload(RecallWheelActionPayload.ACTION_BIND_ALTAR));
                altarBoundFeedback = true;
                playClickSound();
                return true;
            }
        }

        // 左右页角翻页
        if (mouseY >= by && mouseY <= by + BOOK_H) {
            if (mouseX >= bx && mouseX <= bx + 52 && currentChapter > 0) {
                startFlipTo(currentChapter - 1);
                return true;
            }
            if (mouseX >= bx + BOOK_W - 52 && mouseX <= bx + BOOK_W && currentChapter < chapters.size() - 1) {
                startFlipTo(currentChapter + 1);
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        if (verticalAmount < 0 && currentChapter < chapters.size() - 1) {
            startFlipTo(currentChapter + 1);
            return true;
        } else if (verticalAmount > 0 && currentChapter > 0) {
            startFlipTo(currentChapter - 1);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_RIGHT || keyCode == GLFW.GLFW_KEY_D) {
            startFlipTo(currentChapter + 1);
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_LEFT || keyCode == GLFW.GLFW_KEY_A) {
            startFlipTo(currentChapter - 1);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        long now = System.nanoTime();
        float dt = lastRenderNano == 0L ? 0.016f : MathHelper.clamp((now - lastRenderNano) / 1_000_000_000.0f, 0.0f, 0.05f);
        lastRenderNano = now;

        openProgress = Math.min(1.0f, openProgress + dt * 4.8f);
        if (flipping) {
            flipProgress += dt * 3.8f;
            if (flipProgress >= 1.0f) {
                flipping = false;
                flipProgress = 0.0f;
                currentChapter = targetChapter;
            }
        }

        float openEase = 1.0f - (float) Math.pow(1.0f - openProgress, 3);
        int cx = this.width / 2;
        int cy = this.height / 2 + 2;

        float timeSec = now / 1_000_000_000.0f;
        float normX = MathHelper.clamp((mouseX - cx) / (float) Math.max(1, cx), -1f, 1f);
        float normY = MathHelper.clamp((mouseY - cy) / (float) Math.max(1, cy), -1f, 1f);
        float targetTiltY = normX * 2.0f;
        float targetTiltX = 8.0f - normY * 1.4f + (1.0f - openEase) * 14.0f;
        float lerpK = Math.min(1.0f, dt * 10.0f);
        smoothTiltX = Math.abs(targetTiltX - smoothTiltX) < 0.02f ? targetTiltX : MathHelper.lerp(lerpK, smoothTiltX, targetTiltX);
        smoothTiltY = Math.abs(targetTiltY - smoothTiltY) < 0.02f ? targetTiltY : MathHelper.lerp(lerpK, smoothTiltY, targetTiltY);

        context.draw();
        Matrix4f origProj = new Matrix4f(RenderSystem.getProjectionMatrix());
        VertexSorter origSorter = RenderSystem.getVertexSorting();
        // 温和透视分量（微前倾与立体翻页自然过渡，不夸张变形）
        Matrix4f perspProj = new Matrix4f().m23(10.0f).mul(origProj);
        RenderSystem.setProjectionMatrix(perspProj, VertexSorter.BY_Z);
        // 禁用深度测试与深度写入，严格按绘制顺序叠层，彻底根除 3D 倾斜下的斜纹 Z-fighting 闪烁
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);

        this.pendingHoverTooltip = null;
        int relMouseX = mouseX - cx;
        int relMouseY = mouseY - cy;

        MatrixStack matrices = context.getMatrices();
        matrices.push();
        try {
            // 展开到位后锁定整数像素坐标，彻底消除文字因亚像素上下浮动导致的闪烁；
            // 灵动感由四周飘浮灵尘、微弱灵韵呼吸、鼠标阻尼微倾、立体翻页与第一人称双手共同承载。
            float bookY = openProgress >= 0.999f ? (float) cy : (cy + (1.0f - openEase) * 34.0f);
            matrices.translate(cx, bookY, 0.0f);
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(smoothTiltX));
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(smoothTiltY));
            float bookScale = openProgress >= 0.999f ? 1.0f : (0.84f + 0.16f * openEase);
            matrices.scale(bookScale, bookScale, 1.0f);

            int bx = -HALF_W;
            int by = -BOOK_H / 2;

            drawSpiritMotes(context, bx, by, timeSec);
            drawBookCoverAndEdges(context, bx, by, timeSec);
            drawChapterTabs(context, bx, by, relMouseX, relMouseY, timeSec);

            Chapter leftChapter = (flipping && flipDirection < 0) ? chapters.get(targetChapter) : chapters.get(currentChapter);
            Chapter rightChapter = (flipping && flipDirection > 0) ? chapters.get(targetChapter) : chapters.get(currentChapter);

            drawPaperPage(context, bx + 6, by + 6, HALF_W - 8, BOOK_H - 12, true);
            drawPaperPage(context, 2, by + 6, HALF_W - 8, BOOK_H - 12, false);

            renderPageContent(context, leftChapter, true, bx + 14, by + 13, relMouseX, relMouseY);
            renderPageContent(context, rightChapter, false, 10, by + 13, relMouseX, relMouseY);

            drawXianxiaSpine(context, by, timeSec);

            context.draw();
            if (flipping) {
                render3DTurningPage(context, by);
                context.draw();
            }

            String footer = "第 " + (currentChapter + 1) + " / " + chapters.size() + " 篇 · 滚轮 / A·D / 书签翻阅 · 右键 / ESC 合书";
            context.drawText(this.textRenderer, footer, -this.textRenderer.getWidth(footer) / 2, by + BOOK_H + 9, 0xFFD8CAA6, true);
            context.draw();
        } finally {
            matrices.pop();
            RenderSystem.depthMask(true);
            RenderSystem.enableDepthTest();
            RenderSystem.setProjectionMatrix(origProj, origSorter);
        }

        if (this.pendingHoverTooltip != null && !this.pendingHoverTooltip.isEmpty()) {
            context.drawOrderedTooltip(this.textRenderer, this.pendingHoverTooltip, mouseX, mouseY);
        }
    }

    /** 书卷四周飘浮的素金与烟青灵尘（低饱和古墨仙韵） */
    private void drawSpiritMotes(DrawContext context, int bx, int by, float timeSec) {
        for (int i = 0; i < 14; i++) {
            float phase = i * 1.37f;
            float cycle = (timeSec * (0.18f + (i % 3) * 0.06f) + phase) % 1.0f;
            boolean leftSide = (i % 2 == 0);
            int mx = leftSide
                    ? (bx - 14 - (i % 4) * 5 + Math.round(MathHelper.sin(timeSec * 1.3f + phase) * 4.0f))
                    : (bx + BOOK_W + 44 + (i % 3) * 5 + Math.round(MathHelper.cos(timeSec * 1.2f + phase) * 4.0f));
            int my = by + BOOK_H - Math.round(cycle * (BOOK_H + 26)) + 10;
            float fade = MathHelper.sin(cycle * MathHelper.PI);
            int alpha = Math.max(0, Math.min(135, Math.round(fade * 125)));
            int rgb = (i % 3 == 0) ? 0xD4BC8B : 0x9BB5AE;
            int col = (alpha << 24) | rgb;
            int size = (i % 4 == 0) ? 2 : 1;
            context.fill(mx, my, mx + size, my + size, col);
            if (size == 2) {
                int halo = ((alpha / 3) << 24) | rgb;
                context.fill(mx - 1, my, mx + 3, my + 2, halo);
                context.fill(mx, my - 1, mx + 2, my + 3, halo);
            }
        }
    }

    /** 沉墨黛青线装封面 + 枯金回纹包角 + 极淡香篆玉韵 */
    private void drawBookCoverAndEdges(DrawContext context, int bx, int by, float timeSec) {
        float pulse = 0.5f + 0.5f * MathHelper.sin(timeSec * 1.8f);
        // 极淡温润古玉外晕与落影（摒弃刺眼霓虹色）
        int auraAlpha = Math.round(14 + 14 * pulse);
        int auraCol = (auraAlpha << 24) | 0xA8B8A6;
        context.fill(bx - 8, by - 7, bx + BOOK_W + 8, by + BOOK_H + 8, auraCol);
        context.fill(bx - 6, by + 6, bx + BOOK_W + 9, by + BOOK_H + 11, 0x62060708);

        // 沉墨黛青双层古丝绸书壳
        context.fill(bx - 6, by - 5, bx + BOOK_W + 6, by + BOOK_H + 6, 0xFF14181E);
        context.fill(bx - 4, by - 3, bx + BOOK_W + 4, by + BOOK_H + 4, 0xFF1E252D);
        // 枯金细丝内框
        int goldLine = 0x78A88E5A;
        context.fill(bx - 3, by - 2, bx + BOOK_W + 3, by - 1, goldLine);
        context.fill(bx - 3, by + BOOK_H + 2, bx + BOOK_W + 3, by + BOOK_H + 3, goldLine);
        context.fill(bx - 3, by - 2, bx - 2, by + BOOK_H + 3, goldLine);
        context.fill(bx + BOOK_W + 2, by - 2, bx + BOOK_W + 3, by + BOOK_H + 3, goldLine);

        // 四角古铜枯金回纹包角 + 温润青瓷点睛
        int gold = 0xFFA68B56;
        int jade = ((Math.round(110 + 55 * pulse)) << 24) | 0x7FA69E;
        drawGoldCorner(context, bx - 6, by - 5, 1, 1, gold, jade);
        drawGoldCorner(context, bx + BOOK_W + 5, by - 5, -1, 1, gold, jade);
        drawGoldCorner(context, bx - 6, by + BOOK_H + 5, 1, -1, gold, jade);
        drawGoldCorner(context, bx + BOOK_W + 5, by + BOOK_H + 5, -1, -1, gold, jade);

        // 左右多层毛边陈年宣纸叠厚质感
        context.fill(bx + 1, by + 3, bx + 6, by + BOOK_H - 3, 0xFFB8A682);
        context.fill(bx + 3, by + 4, bx + 6, by + BOOK_H - 4, 0xFFCEBE9C);
        context.fill(bx + 5, by + 5, bx + 6, by + BOOK_H - 5, 0xFFDFD2B4);
        context.fill(bx + BOOK_W - 6, by + 3, bx + BOOK_W - 1, by + BOOK_H - 3, 0xFFB8A682);
        context.fill(bx + BOOK_W - 6, by + 4, bx + BOOK_W - 3, by + BOOK_H - 4, 0xFFCEBE9C);
        context.fill(bx + BOOK_W - 6, by + 5, bx + BOOK_W - 5, by + BOOK_H - 5, 0xFFDFD2B4);
    }

    private static void drawGoldCorner(DrawContext context, int cx, int cy, int dx, int dy, int gold, int jade) {
        int x1 = dx > 0 ? cx : cx - 15;
        int x2 = dx > 0 ? cx + 16 : cx + 1;
        int y1 = dy > 0 ? cy : cy - 1;
        int y2 = dy > 0 ? cy + 2 : cy + 1;
        context.fill(x1, y1, x2, y2, gold);

        int vx1 = dx > 0 ? cx : cx - 1;
        int vx2 = dx > 0 ? cx + 2 : cx + 1;
        int vy1 = dy > 0 ? cy : cy - 15;
        int vy2 = dy > 0 ? cy + 16 : cy + 1;
        context.fill(vx1, vy1, vx2, vy2, gold);

        int jx = cx + dx * 4;
        int jy = cy + dy * 4;
        context.fill(Math.min(jx, jx + dx * 2), Math.min(jy, jy + dy * 2),
                Math.max(jx, jx + dx * 2) + 1, Math.max(jy, jy + dy * 2) + 1, jade);
    }

    /** 陈年熟宣纸页：双边木刻墨栏 + 陈朱鱼尾纹 + 淡墨古剑水印 */
    private void drawPaperPage(DrawContext context, int x, int y, int w, int h, boolean isLeft) {
        // 陈年泛黄熟宣底色与四周微旧晕染
        context.fill(x, y, x + w, y + h, 0xFFEAE0C8);
        context.fill(x, y, x + w, y + 3, 0x1A6B522A);
        context.fill(x, y + h - 3, x + w, y + h, 0x226B522A);
        if (isLeft) {
            context.fill(x + w - 12, y, x + w, y + h, 0x143D2C16);
            context.fill(x + w - 5, y, x + w, y + h, 0x262E1F0E);
        } else {
            context.fill(x, y, x + 12, y + h, 0x143D2C16);
            context.fill(x, y, x + 5, y + h, 0x262E1F0E);
        }

        // 淡墨古剑水印（低对比水墨底影）
        int midX = x + w / 2;
        int midY = y + h / 2;
        int wm = 0x0E3A362C;
        context.fill(midX - 1, midY - 46, midX + 1, midY + 34, wm);
        context.fill(midX - 10, midY + 18, midX + 10, midY + 21, wm);
        context.fill(midX - 2, midY + 34, midX + 2, midY + 40, wm);

        // 古籍双边墨赭栏框
        int outer = 0x6E5E4A30;
        int inner = 0x3C786242;
        context.fill(x + 4, y + 4, x + w - 4, y + 5, outer);
        context.fill(x + 4, y + h - 5, x + w - 4, y + h - 4, outer);
        context.fill(x + 4, y + 4, x + 5, y + h - 4, outer);
        context.fill(x + w - 5, y + 4, x + w - 4, y + h - 4, outer);

        context.fill(x + 6, y + 6, x + w - 6, y + 7, inner);
        context.fill(x + 6, y + h - 7, x + w - 6, y + h - 6, inner);
        context.fill(x + 6, y + 6, x + 7, y + h - 6, inner);
        context.fill(x + w - 7, y + 6, x + w - 6, y + h - 6, inner);

        // 上下边框中央陈朱鱼尾纹
        context.fill(midX - 6, y + 4, midX + 6, y + 7, 0x557E2E24);
        context.fill(midX - 4, y + h - 7, midX + 4, y + h - 4, 0x557E2E24);

        if (isLeft && currentChapter > 0) {
            context.drawText(this.textRenderer, "◀", x + 8, y + h - 16, 0xFF6B5334, false);
        } else if (!isLeft && currentChapter < chapters.size() - 1) {
            context.drawText(this.textRenderer, "▶", x + w - 16, y + h - 16, 0xFF6B5334, false);
        }
    }

    /** 古法四眼线装书脊 + 上下古铜玉扣 */
    private void drawXianxiaSpine(DrawContext context, int by, float timeSec) {
        context.fill(-5, by + 6, 0, by + BOOK_H - 6, 0x3A24180A);
        context.fill(0, by + 6, 5, by + BOOK_H - 6, 0x2624180A);
        context.fill(-2, by + 2, 2, by + BOOK_H - 2, 0xFF14181E);
        // 古法四道素麻装订丝线
        int[] stitchOffsets = {28, 78, BOOK_H - 78, BOOK_H - 28};
        for (int off : stitchOffsets) {
            int sy = by + off;
            context.fill(-4, sy, 4, sy + 1, 0xFFDCCEB0);
            context.fill(-2, sy + 1, 2, sy + 2, 0x777A6644);
        }
        float pulse = 0.5f + 0.5f * MathHelper.sin(timeSec * 2.0f);
        int jade = ((Math.round(140 + 55 * pulse)) << 24) | 0x7FA69E;
        context.fill(-2, by + 6, 2, by + 10, 0xFFA68B56);
        context.fill(-1, by + 7, 1, by + 9, jade);
        context.fill(-2, by + BOOK_H - 10, 2, by + BOOK_H - 6, 0xFFA68B56);
        context.fill(-1, by + BOOK_H - 9, 1, by + BOOK_H - 7, jade);
    }

    /** 素雅织锦古籍书签（低饱和宋瓷墨色系 + 枯金镶边 + 朱砂点标） */
    private void drawChapterTabs(DrawContext context, int bx, int by, int relMouseX, int relMouseY, float timeSec) {
        int tabX = bx + BOOK_W + 4;
        for (int i = 0; i < chapters.size(); i++) {
            Chapter ch = chapters.get(i);
            int ty = by + 10 + i * 26;
            boolean active = (i == currentChapter);
            boolean hovered = relMouseX >= tabX - 4 && relMouseX <= tabX + 36 && relMouseY >= ty && relMouseY <= ty + 21;
            int tabW = active ? 36 : (hovered ? 31 : 27);
            context.fill(tabX - 2, ty - 1, tabX + tabW + 1, ty + 20, 0xFF12151A);
            context.fill(tabX - 1, ty, tabX + tabW, ty + 19, ch.tabColor());
            context.fill(tabX - 1, ty, tabX + tabW, ty + 1, 0x66B89D68);
            context.fill(tabX - 1, ty + 18, tabX + tabW, ty + 19, 0x55080A0E);
            if (active) {
                context.fill(tabX - 1, ty, tabX + tabW, ty + 2, 0xFFC8A96A);
                context.fill(tabX + tabW - 2, ty + 2, tabX + tabW, ty + 17, 0xFF9C362A);
            }
            context.drawText(this.textRenderer, ch.tabLabel(), tabX + 3, ty + 5, active ? 0xFFF2E6CC : 0xFFD4C8B0, true);
        }
    }

    private void renderPageContent(DrawContext context, Chapter ch, boolean isLeft, int x, int y, int relMouseX, int relMouseY) {
        String title = isLeft ? ch.leftTitle() : ch.rightTitle();
        context.drawText(this.textRenderer, title, x, y, 0xFF75261D, false);

        // 页眉右上陈朱篆印
        String sealChar = switch (ch.tabLabel()) {
            case "本命" -> isLeft ? "剑" : "灵";
            case "养剑" -> isLeft ? "养" : "坛";
            case "剑阵" -> isLeft ? "阵" : "图";
            case "破境" -> isLeft ? "境" : "升";
            case "奇物" -> isLeft ? "奇" : "炉";
            case "神通" -> isLeft ? "道" : "诀";
            case "设置" -> isLeft ? "枢" : "归";
            default -> isLeft ? "盘" : "御";
        };
        int sealX = x + HALF_W - 39;
        int sealY = y - 2;
        context.fill(sealX, sealY, sealX + 12, sealY + 12, 0x8884261E);
        context.fill(sealX + 1, sealY + 1, sealX + 11, sealY + 11, 0x33EAE0C8);
        context.drawText(this.textRenderer, sealChar, sealX + 2, sealY + 2, 0xFF82241C, false);

        // 迷你古剑墨纹分割线（古铜柄 + 护手 + 淡黛剑锋）
        int divY = y + 11;
        context.fill(x, divY, x + 5, divY + 2, 0xFF967B48);
        context.fill(x + 5, divY - 1, x + 7, divY + 3, 0xFFA88E5A);
        context.fill(x + 7, divY, x + HALF_W - 32, divY + 1, 0x88485A5E);
        context.fill(x + 7, divY + 1, x + HALF_W - 38, divY + 2, 0x448C7448);

        if (ch.specialKind() == 1) {
            renderBoundSwordChapter(context, isLeft, x, y + 17, relMouseX, relMouseY);
            return;
        }
        if (ch.specialKind() == 2 && !isLeft) {
            renderFormationDiagramPage(context, x, y + 16);
            return;
        }
        if (ch.specialKind() == 3 && !isLeft) {
            renderRealmLadderPage(context, x, y + 16);
            return;
        }
        if (ch.specialKind() == 4) {
            renderSettingsChapter(context, isLeft, x, y + 17, relMouseX, relMouseY);
            return;
        }

        List<String> lines = isLeft ? ch.leftLines() : ch.rightLines();
        List<DisplayItem> icons = isLeft ? ch.leftIcons() : ch.rightIcons();

        int lineY = y + 16;
        for (String line : lines) {
            if (!line.isEmpty()) {
                boolean isHeader = line.startsWith("【");
                int color = isHeader ? 0xFF2D464E : 0xFF2B2219;
                context.drawText(this.textRenderer, line, x, lineY, color, false);
            }
            lineY += 10;
        }

        if (!icons.isEmpty()) {
            int iconY = y + BOOK_H - 56;
            int step = Math.min(48, (HALF_W - 26) / Math.max(1, icons.size()));
            for (int i = 0; i < icons.size(); i++) {
                DisplayItem di = icons.get(i);
                int ix = x + 6 + i * step;
                context.fill(ix - 2, iconY - 2, ix + 18, iconY + 18, 0x337A6238);
                drawFlatBookItem(context, di.stack(), ix, iconY);
                int lw = this.textRenderer.getWidth(di.label());
                context.drawText(this.textRenderer, di.label(), ix + 8 - lw / 2, iconY + 20, 0xFF5A4424, false);
            }
        }
    }

    /** 实时读取并绘制当前玩家的本命剑信息（左页：剑体/境界/修为/灵力；右页：神通槽与悬停完整神通详述） */
    private void renderBoundSwordChapter(DrawContext context, boolean isLeft, int x, int y, int relMouseX, int relMouseY) {
        ItemStack boundSword = findLocalBoundSword();
        if (boundSword.isEmpty()) {
            if (isLeft) {
                context.drawText(this.textRenderer, "【尚未感应到本命剑】", x, y + 8, 0xFF8C2418, false);
                context.drawText(this.textRenderer, "若本命剑在背包或手中，", x, y + 26, 0xFF3A2C1C, false);
                context.drawText(this.textRenderer, "此处将自动显化剑灵详情。", x, y + 38, 0xFF3A2C1C, false);
                context.drawText(this.textRenderer, "", x, y + 52, 0xFF3A2C1C, false);
                context.drawText(this.textRenderer, "· 尚未立契：持剑潜行右键", x, y + 60, 0xFF1D5C72, false);
                context.drawText(this.textRenderer, "· 剑在坛中：轻点 [" + ModKeybinds.getSwordComeKeyLabel() + "] 召回", x, y + 73, 0xFF1D5C72, false);
            } else {
                context.drawText(this.textRenderer, "翻至下篇《养剑》查看", x, y + 20, 0xFF5A4424, false);
                context.drawText(this.textRenderer, "滴血立契与剑坛启灵之法。", x, y + 34, 0xFF5A4424, false);
            }
            return;
        }

        SwordNurtureData data = boundSword.get(ModComponents.SWORD_DATA);
        if (data == null) return;
        SwordRealm realm = SwordRealm.byLevel(data.realm());

        if (isLeft) {
            // 剑图标与名号
            context.fill(x, y, x + 26, y + 26, 0x337A6238);
            drawFlatBookItem(context, boundSword, x + 5, y + 5);
            String swordName = boundSword.getName().getString();
            if (swordName.length() > 11) swordName = swordName.substring(0, 10) + "…";
            context.drawText(this.textRenderer, swordName, x + 32, y + 2, 0xFF2B1906, false);
            String status = data.isAwakened()
                    ? ("【" + realm.getDisplayName() + " · " + data.realm() + "阶】")
                    : "【血契已立 · 待启灵】";
            context.drawText(this.textRenderer, status, x + 32, y + 14, 0xFF1D5C72, false);

            int curY = y + 36;
            // 修为进度条（枯金）
            int maxCult = Math.max(1, realm.getMaxCultivation());
            float cultFrac = MathHelper.clamp(data.cultivation() / (float) maxCult, 0f, 1f);
            context.drawText(this.textRenderer, "修为：" + data.cultivation() + " / " + maxCult, x, curY, 0xFF2B2219, false);
            drawParchmentBar(context, x, curY + 11, HALF_W - 30, 7, cultFrac, 0xFFA68646);

            curY += 28;
            // 灵力进度条（青瓷淡碧）
            int maxSpirit = Math.max(1, data.getEffectiveMaxSpiritEnergy());
            float spiritFrac = MathHelper.clamp(data.spiritEnergy() / (float) maxSpirit, 0f, 1f);
            context.drawText(this.textRenderer, "灵力：" + data.spiritEnergy() + " / " + maxSpirit, x, curY, 0xFF2B2219, false);
            drawParchmentBar(context, x, curY + 11, HALF_W - 30, 7, spiritFrac, 0xFF547D80);

            curY += 30;
            String elemStr = "无五灵";
            SwordArt elem = SwordArt.getSwordElement(data);
            if (elem != null) {
                elemStr = elem.getDisplayName() + (data.elementActive() ? "（已激活）" : "（未激活）");
            }
            context.drawText(this.textRenderer, "五灵：" + elemStr, x, curY, 0xFF2B2219, false);
            String tempStr = (data.temperament() == null || data.temperament().isEmpty()) ? "未定" : data.temperament();
            context.drawText(this.textRenderer, "剑格：" + tempStr + " · 槽 " + data.arts().size() + "/" + realm.getMaxSlots(), x, curY + 13, 0xFF2D464E, false);

            if (data.isAwakened() && data.cultivation() >= realm.getMaxCultivation() && data.realm() < SwordRealm.SWORD_IMMORTAL.getLevel()) {
                context.drawText(this.textRenderer, "✦ 修为圆满，可赴剑坛破境！", x, curY + 30, 0xFF75261D, false);
            } else if (!data.isAwakened()) {
                context.drawText(this.textRenderer, "✦ 请赴剑坛置 4 灵石启灵", x, curY + 30, 0xFF75261D, false);
            }
        } else {
            int maxSlots = data.isAwakened() ? realm.getMaxSlots() : 0;
            List<String> arts = data.arts();
            context.drawText(this.textRenderer, "已铭刻 " + arts.size() + " / " + maxSlots + " 槽（悬停详阅）", x, y, 0xFF5A4424, false);

            int sy = y + 15;
            int boxRight = x + HALF_W - 26;
            int maxSubWidth = HALF_W - 32;
            for (int i = 0; i < Math.max(maxSlots, arts.size()) && i < 6; i++) {
                boolean hovered = !flipping && i < arts.size()
                        && relMouseX >= x - 1 && relMouseX <= boxRight
                        && relMouseY >= sy - 2 && relMouseY <= sy + 23;
                context.fill(x - 1, sy - 2, boxRight, sy + 23, hovered ? 0x388A7248 : 0x207A6238);
                if (hovered) {
                    context.fill(x - 1, sy - 2, x + 1, sy + 23, 0xFF8C2418);
                }
                if (i < arts.size()) {
                    SwordArt art = SwordArt.byId(arts.get(i));
                    if (art != null) {
                        int rarityCol = switch (art.getRarity()) {
                            case MORTAL -> 0xFF4F5554;
                            case SPIRIT -> 0xFF2F5A62;
                            case MYSTIC -> 0xFF593D66;
                            case IMMORTAL -> 0xFF8C5B20;
                        };
                        String header = "◆ " + art.getDisplayName() + " [" + art.getRarity().getLabel() + "]";
                        context.drawText(this.textRenderer, header, x + 2, sy, rarityCol, false);
                        String fullSub = art.getCategory().getDisplayName() + " · " + art.getDescription();
                        String fitted = this.textRenderer.getWidth(fullSub) > maxSubWidth
                                ? this.textRenderer.trimToWidth(fullSub, maxSubWidth - 6) + "…"
                                : fullSub;
                        context.drawText(this.textRenderer, fitted, x + 4, sy + 11, 0xFF4A3824, false);

                        if (hovered) {
                            List<OrderedText> tip = new java.util.ArrayList<>();
                            tip.add(Text.literal("◆ " + art.getDisplayName() + " [" + art.getRarity().getLabel() + "]")
                                    .formatted(art.getRarity().getColor()).asOrderedText());
                            tip.add(Text.literal("流派：" + art.getCategory().getDisplayName())
                                    .formatted(Formatting.GRAY).asOrderedText());
                            tip.addAll(this.textRenderer.wrapLines(Text.literal(art.getDescription()).formatted(Formatting.WHITE), 170));
                            this.pendingHoverTooltip = tip;
                        }
                    }
                } else {
                    context.drawText(this.textRenderer, "◇ 空神通槽（悟剑碑可悟道）", x + 2, sy + 5, 0xFF8C7858, false);
                }
                sy += 27;
            }
        }
    }

    /** 绘制 9×9 可视化剑阵俯视图 */
    private void renderFormationDiagramPage(DrawContext context, int x, int y) {
        int cell = 13;
        int gridW = cell * 9;
        int gx = x + (HALF_W - 26 - gridW) / 2;
        int gy = y + 4;

        for (int rz = -4; rz <= 4; rz++) {
            for (int rx = -4; rx <= 4; rx++) {
                int px = gx + (rx + 4) * cell;
                int py = gy + (rz + 4) * cell;
                int col = 0x205A4A32;
                String mark = null;
                if (rx == 0 && rz == 0) {
                    col = 0xFFC4A05A; mark = "坛";
                } else if (Math.abs(rx) == 2 && Math.abs(rz) == 2) {
                    col = 0xFF7D9E9E; mark = "聚";
                } else if ((Math.abs(rx) == 3 && rz == 0) || (rx == 0 && Math.abs(rz) == 3)) {
                    col = 0xFF6E947F; mark = "玉";
                } else if (Math.abs(rx) == 4 && Math.abs(rz) == 4) {
                    col = 0xFF847091; mark = "枢";
                }
                context.fill(px, py, px + cell - 1, py + cell - 1, col);
                if (mark != null) {
                    context.drawText(this.textRenderer, mark, px + 2, py + 2, 0xFF1C1814, false);
                }
            }
        }

        int ly = gy + gridW + 8;
        context.drawText(this.textRenderer, "坛=剑坛   聚=聚灵阵眼(1阶)", x, ly, 0xFF332618, false);
        context.drawText(this.textRenderer, "玉=灵玉阵眼(2阶) 枢=玄灵阵枢(3阶)", x, ly + 12, 0xFF332618, false);
        context.drawText(this.textRenderer, "高阶阵眼可向下兼容低阶阵位。", x, ly + 26, 0xFF1D5C72, false);
    }

    /** 绘制 4 阶境界升阶阶梯图谱 */
    private void renderRealmLadderPage(DrawContext context, int x, int y) {
        String[][] tiers = {
                {"一阶 · 灵动", "上限 1,000 · 2 槽", "四象灵石启灵", "0xFF4B6066"},
                {"二阶 · 凝罡", "上限 5,000 · 3 槽", "媒介：凝罡灵晶", "0xFF3E685C"},
                {"三阶 · 剑心", "上限 20,000 · 5 槽", "媒介：幽冥剑心", "0xFF5D446B"},
                {"四阶 · 太虚", "圆满之境 · 6 槽", "媒介：太虚龙髓", "0xFF8C6226"}
        };
        int cy = y + 4;
        for (int i = 0; i < tiers.length; i++) {
            int accent = Long.decode(tiers[i][3]).intValue();
            context.fill(x, cy, x + HALF_W - 28, cy + 34, 0x247A6238);
            context.fill(x, cy, x + 3, cy + 34, accent);
            context.drawText(this.textRenderer, tiers[i][0] + "  (" + tiers[i][1] + ")", x + 7, cy + 4, accent, false);
            context.drawText(this.textRenderer, tiers[i][2], x + 7, cy + 18, 0xFF3D2E1C, false);
            cy += 40;
        }
        context.drawText(this.textRenderer, "末影龙掉落 2~4 枚「龙骨」", x, cy + 2, 0xFF8C2418, false);
    }

    private static void drawParchmentBar(DrawContext context, int x, int y, int w, int h, float frac, int fillCol) {
        context.fill(x, y, x + w, y + h, 0xFF524432);
        context.fill(x + 1, y + 1, x + w - 1, y + h - 1, 0xFF2E261C);
        int fw = Math.round((w - 2) * MathHelper.clamp(frac, 0f, 1f));
        if (fw > 0) {
            context.fill(x + 1, y + 1, x + 1 + fw, y + h - 1, fillCol);
        }
    }

    private ItemStack findLocalBoundSword() {
        if (this.client == null || this.client.player == null) {
            return ItemStack.EMPTY;
        }
        ItemStack main = this.client.player.getMainHandStack();
        if (main.contains(ModComponents.SWORD_DATA)) return main;
        PlayerInventory inv = this.client.player.getInventory();
        for (int i = 0; i < inv.size(); i++) {
            ItemStack s = inv.getStack(i);
            if (!s.isEmpty() && s.contains(ModComponents.SWORD_DATA)) {
                return s;
            }
        }
        return ItemStack.EMPTY;
    }

    private static String trimText(String s, int maxChars) {
        if (s == null) return "";
        return s.length() > maxChars ? s.substring(0, maxChars - 1) + "…" : s;
    }

    /**
     * 在倾斜的 3D 书页表面精确绘制物品图标：
     * 抵消 {@link DrawContext#drawItem} 内部自带的 +150 Z 偏移，使图标紧贴书页 (z=0) 不再随鼠标晃动。
     */
    private void drawFlatBookItem(DrawContext context, ItemStack stack, int x, int y) {
        context.draw();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(true);
        MatrixStack m = context.getMatrices();
        m.push();
        m.translate(0.0f, 0.0f, -150.0f);
        context.drawItem(stack, x, y);
        context.draw();
        m.pop();
        RenderSystem.depthMask(false);
        RenderSystem.disableDepthTest();
    }

    private void render3DTurningPage(DrawContext context, int by) {
        float t = MathHelper.clamp(flipProgress, 0.0f, 1.0f);
        float ease = t < 0.5f ? 2f * t * t : 1f - (float) Math.pow(-2f * t + 2f, 2) / 2f;
        float angleDeg = flipDirection > 0 ? (-180.0f * ease) : (180.0f * ease);
        boolean pastMid = ease >= 0.5f;

        int shadowA = (int) (75 * MathHelper.sin(ease * MathHelper.PI));
        if (flipDirection > 0) {
            int sx = (int) MathHelper.lerp(ease, HALF_W - 10, -HALF_W + 10);
            context.fill(Math.min(0, sx), by + 6, Math.max(0, sx), by + BOOK_H - 6, (shadowA << 24) | 0x1A1208);
        }

        MatrixStack m = context.getMatrices();
        m.push();
        m.translate(0.0f, 0.0f, 4.0f);
        m.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(angleDeg));

        int pageW = HALF_W - 8;
        int pageH = BOOK_H - 12;
        if (flipDirection > 0) {
            if (!pastMid) {
                drawPaperPage(context, 2, by + 6, pageW, pageH, false);
                renderPageContent(context, chapters.get(currentChapter), false, 10, by + 13, -9999, -9999);
            } else {
                m.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(180.0f));
                drawPaperPage(context, -HALF_W + 6, by + 6, pageW, pageH, true);
                renderPageContent(context, chapters.get(targetChapter), true, -HALF_W + 14, by + 13, -9999, -9999);
            }
        } else {
            if (!pastMid) {
                drawPaperPage(context, -HALF_W + 6, by + 6, pageW, pageH, true);
                renderPageContent(context, chapters.get(currentChapter), true, -HALF_W + 14, by + 13, -9999, -9999);
            } else {
                m.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(180.0f));
                drawPaperPage(context, 2, by + 6, pageW, pageH, false);
                renderPageContent(context, chapters.get(targetChapter), false, 10, by + 13, -9999, -9999);
            }
        }
        m.pop();
    }

    /** 第八篇「设置」：左页 HUD 位置与淡出配置 + 动态按键总览；右页望坛定归按钮 */
    private void renderSettingsChapter(DrawContext context, boolean isLeft, int x, int y, int relMouseX, int relMouseY) {
        if (isLeft) {
            context.drawText(this.textRenderer, "战斗灵力与战技 HUD：", x, y, 0xFF3A2C1C, false);

            boolean hoverPos = isInRect(relMouseX, relMouseY, x, y + 14, 144, 20);
            String posLabel = "HUD 位置：" + ClientUiConfig.getHudPosition().getLabel();
            ModUiWidgets.drawGuFengButton(context, this.textRenderer, x, y + 14, 144, 20,
                    Text.literal(posLabel), true, hoverPos, false);

            boolean hoverFade = isInRect(relMouseX, relMouseY, x, y + 46, 144, 20);
            String fadeLabel = "空闲自动淡出：" + (ClientUiConfig.isHudAutoFade() ? "开启" : "关闭");
            ModUiWidgets.drawGuFengButton(context, this.textRenderer, x, y + 46, 144, 20,
                    Text.literal(fadeLabel), true, hoverFade, false);

            context.drawText(this.textRenderer, "【当前生效键位】", x, y + 80, 0xFF2D464E, false);
            context.drawText(this.textRenderer, "· 神通轮盘：[" + ModKeybinds.getWheelKeyLabel() + "]", x, y + 94, 0xFF2B2219, false);
            context.drawText(this.textRenderer, "· 战技控剑：[" + ModKeybinds.getCastKeyLabel() + "]", x, y + 106, 0xFF2B2219, false);
            context.drawText(this.textRenderer, "· 剑来归坛：[" + ModKeybinds.getSwordComeKeyLabel() + "]", x, y + 118, 0xFF2B2219, false);
            context.drawText(this.textRenderer, "（改键请至游戏按键设置，", x, y + 136, 0xFF6B5840, false);
            context.drawText(this.textRenderer, "  全界面提示将自动同步）", x, y + 148, 0xFF6B5840, false);
        } else {
            context.fill(x, y + 4, x + 26, y + 30, 0x337A6238);
            drawFlatBookItem(context, new ItemStack(ModBlocks.SWORD_ALTAR), x + 5, y + 9);

            if (lookedAltarPos != null) {
                context.drawText(this.textRenderer, "当前所望：剑坛", x + 32, y + 6, 0xFF2B1906, false);
                String posStr = "(" + lookedAltarPos.getX() + ", " + lookedAltarPos.getY() + ", " + lookedAltarPos.getZ() + ")";
                context.drawText(this.textRenderer, posStr, x + 32, y + 18, 0xFF1D5C72, false);
                context.drawText(this.textRenderer, "点击下方朱印将其定为主归坛：", x, y + 42, 0xFF3A2C1C, false);

                boolean hoverBind = isInRect(relMouseX, relMouseY, x, y + 62, 144, 22);
                ModUiWidgets.drawGuFengButton(context, this.textRenderer, x, y + 62, 144, 22,
                        Text.literal(altarBoundFeedback ? "已定为主归坛" : "定此坛为归"),
                        true, hoverBind, true);
            } else {
                context.drawText(this.textRenderer, "未望向剑坛", x + 32, y + 6, 0xFF8C2418, false);
                context.drawText(this.textRenderer, "（需 6 格内准星对准）", x + 32, y + 18, 0xFF6B5840, false);
                context.drawText(this.textRenderer, "将准星对准目标剑坛后", x, y + 42, 0xFF3A2C1C, false);
                context.drawText(this.textRenderer, "翻开《养剑录》即可定坛。", x, y + 54, 0xFF3A2C1C, false);

                ModUiWidgets.drawGuFengButton(context, this.textRenderer, x, y + 62, 144, 22,
                        Text.literal("请先望向剑坛"), false, false, false);
            }

            context.drawText(this.textRenderer, "【剑来单键切态】", x, y + 100, 0xFF2D464E, false);
            context.drawText(this.textRenderer, "剑不在手按 [" + ModKeybinds.getSwordComeKeyLabel() + "] 召回，", x, y + 114, 0xFF2B2219, false);
            context.drawText(this.textRenderer, "主手握剑按 [" + ModKeybinds.getSwordComeKeyLabel() + "] 归坛。", x, y + 126, 0xFF2B2219, false);
        }
    }

    private static boolean isInRect(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx <= x + w && my >= y && my <= y + h;
    }

    private void playClickSound() {
        if (this.client != null && this.client.player != null) {
            this.client.player.playSound(SoundEvents.UI_BUTTON_CLICK.value(), 0.55f, 1.15f);
        }
    }

    public static void open() {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client != null) {
            client.setScreen(new SwordManualScreen());
        }
    }
}

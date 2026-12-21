package com.starwings.swordnurture.client.render;

import com.starwings.swordnurture.component.SwordArt;
import com.starwings.swordnurture.component.SwordNurtureData;
import com.starwings.swordnurture.registry.ModComponents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.TexturedRenderLayers;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.render.model.BakedQuad;
import net.minecraft.client.render.model.json.ModelTransformationMode;
import net.minecraft.client.texture.SpriteAtlasTexture;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.World;

/**
 * 五灵属性激活状态共用的色彩、剑身流光与「剑面铭刻发光道纹」渲染工具。
 */
public class ElementVisualHelper {
    private static final Identifier WHITE_TEX = Identifier.ofVanilla("textures/misc/white.png");
    private static final int FULLBRIGHT = LightmapTextureManager.MAX_LIGHT_COORDINATE;
    // 剑身原版网格厚度为 Z=±0.03125，边缘光壳最厚约 ±0.034，将铭文置於 ±0.042 确保彻底避开深度冲突与遮挡
    private static final float BLADE_FACE_Z = 0.042f;
    private static float currentWipeReveal = 1.0f;

    public static float[] getElementRgb(String elementId) {
        if (elementId == null) {
            return null;
        }
        return switch (elementId) {
            case "element_metal" -> new float[]{1.00f, 0.86f, 0.24f}; // 锐金耀金
            case "element_wood" -> new float[]{0.26f, 0.96f, 0.46f};  // 青藤翠碧
            case "element_water" -> new float[]{0.32f, 0.88f, 1.00f}; // 玄冰霜蓝
            case "element_fire" -> new float[]{1.00f, 0.38f, 0.14f};  // 业火赤焰
            case "element_earth" -> new float[]{0.92f, 0.70f, 0.28f}; // 厚土玄黄
            default -> null;
        };
    }

    public static float[] getActiveElementRgb(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        SwordNurtureData data = stack.get(ModComponents.SWORD_DATA);
        if (data == null || !data.isAwakened() || !data.elementActive() || data.spiritEnergy() <= 0) {
            return null;
        }
        SwordArt element = SwordArt.getSwordElement(data);
        return element == null ? null : getElementRgb(element.getId());
    }

    /**
     * 在已有的剑身渲染位置上叠加克制边缘灵韵，并在剑身正反双面直接铭刻清晰流动的五行发光纹路。
     */
    public static void renderSwordElementAura(
            ItemStack stack,
            ModelTransformationMode mode,
            boolean leftHanded,
            MatrixStack matrices,
            VertexConsumerProvider vertexConsumers,
            World world,
            int seed
    ) {
        renderSwordElementAura(stack, mode, leftHanded, matrices, vertexConsumers, world, seed, -1.0f);
    }

    /**
     * {@code wipeReveal >= 0} 表示处于「左手抚过剑刃」点亮过程（0.0 -> 1.0 沿剑格至剑尖渐亮），
     * 小于 0 表示常规激活状态。
     */
    public static void renderSwordElementAura(
            ItemStack stack,
            ModelTransformationMode mode,
            boolean leftHanded,
            MatrixStack matrices,
            VertexConsumerProvider vertexConsumers,
            World world,
            int seed,
            float wipeReveal
    ) {
        if (stack == null || stack.isEmpty()) {
            return;
        }
        SwordNurtureData data = stack.get(ModComponents.SWORD_DATA);
        boolean wiping = wipeReveal >= 0.0f;
        if (data == null || !data.isAwakened() || data.spiritEnergy() <= 0) {
            return;
        }
        if (!wiping && !data.elementActive()) {
            return;
        }
        float reveal = wiping ? MathHelper.clamp(wipeReveal, 0.0f, 1.0f) : 1.0f;
        if (reveal <= 0.005f) {
            return;
        }
        SwordArt element = SwordArt.getSwordElement(data);
        if (element == null) {
            return;
        }
        float[] rgb = getElementRgb(element.getId());
        if (rgb == null) {
            return;
        }

        float timeSec = (float) ((System.nanoTime() / 1_000_000_000.0) % 3600.0);
        float pulse = 0.78f + 0.22f * MathHelper.sin(timeSec * 4.5f);

        MinecraftClient client = MinecraftClient.getInstance();
        BakedModel swordModel = client.getItemRenderer().getModel(stack, world, null, seed);

        boolean isFirstPerson = mode == ModelTransformationMode.FIRST_PERSON_RIGHT_HAND
                || mode == ModelTransformationMode.FIRST_PERSON_LEFT_HAND;

        // 非第一人称（第三人称/剑坛/飞剑等）：先 flush 剑身实体层确保深度已写入，避免无深度光晕遮挡剑体；
        // 第一人称：保留给原版与 Iris/BSL 的 HandRenderer (renderSolid -> renderTranslucent) 按原生顺序提交，
        // 避免强行在 gbuffers_hand 实心阶段刷出半透明剑纹导致被 BSL 光影丢弃！
        if (!isFirstPerson && vertexConsumers instanceof VertexConsumerProvider.Immediate immediate) {
            immediate.draw();
        }

        // 1. 轻薄贴模边缘气韵（厚度控制 <= 0.034，抚刃阶段随进度渐强，绝不压过剑面铭文）
        float auraStrength = pulse * 0.45f * reveal * reveal;
        renderColoredModelAura(swordModel, mode, leftHanded, matrices, vertexConsumers, rgb[0], rgb[1], rgb[2], auraStrength);
        if (!isFirstPerson && vertexConsumers instanceof VertexConsumerProvider.Immediate immediate) {
            immediate.draw();
        }

        // 2. 在剑身正反双面铭刻连续顺滑的对应属性发光线条（抚刃阶段随左手同步点亮）
        if (mode != ModelTransformationMode.GUI && swordModel != null && !swordModel.isBuiltin()) {
            renderBladeEngravedRunes(element, swordModel, mode, leftHanded, matrices, vertexConsumers, timeSec, reveal);
            if (!isFirstPerson && vertexConsumers instanceof VertexConsumerProvider.Immediate immediate) {
                immediate.draw();
            }
        }
    }

    public static void renderColoredModelAura(
            BakedModel model,
            ModelTransformationMode mode,
            boolean leftHanded,
            MatrixStack matrices,
            VertexConsumerProvider vertexConsumers,
            float r,
            float g,
            float b,
            float intensity
    ) {
        if (model == null || model.isBuiltin() || intensity <= 0.02f) {
            return;
        }
        RenderLayer noDepthAura = com.starwings.swordnurture.client.ModRenderLayers.translucentNoDepth(SpriteAtlasTexture.BLOCK_ATLAS_TEXTURE);
        renderLayerPass(
                model, mode, leftHanded, matrices, vertexConsumers,
                noDepthAura,
                r, g, b, intensity * 0.36f, OverlayTexture.getUv(0.85f, false),
                1.05f, 1.05f, 1.06f
        );
        float add = intensity * 0.48f;
        renderLayerPass(
                model, mode, leftHanded, matrices, vertexConsumers,
                noDepthAura,
                r, g, b, MathHelper.clamp(add * 0.44f, 0.0f, 0.56f), OverlayTexture.DEFAULT_UV,
                1.08f, 1.08f, 1.09f
        );
    }

    private static void renderBladeEngravedRunes(
            SwordArt element,
            BakedModel swordModel,
            ModelTransformationMode mode,
            boolean leftHanded,
            MatrixStack matrices,
            VertexConsumerProvider vertexConsumers,
            float timeSec,
            float wipeReveal
    ) {
        matrices.push();
        swordModel.getTransformation().getTransformation(mode).apply(leftHanded, matrices);
        // 旋转 +45° 后进入剑身局部坐标系：+X 为剑柄(-0.265)->剑刃(-0.13)->剑尖(+0.619)，1 像素 = 0.0625，剑宽约 ±0.06
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(45.0f));

        VertexConsumer vc = vertexConsumers.getBuffer(RenderLayer.getEntityTranslucent(WHITE_TEX, false));
        MatrixStack.Entry entry = matrices.peek();

        currentWipeReveal = wipeReveal;
        try {
            switch (element) {
                case ELEMENT_METAL -> drawMetalRunes(entry, vc, timeSec);
                case ELEMENT_WOOD -> drawWoodRunes(entry, vc, timeSec);
                case ELEMENT_WATER -> drawWaterRunes(entry, vc, timeSec);
                case ELEMENT_FIRE -> drawFireRunes(entry, vc, timeSec);
                case ELEMENT_EARTH -> drawEarthRunes(entry, vc, timeSec);
                default -> {
                }
            }
        } finally {
            currentWipeReveal = 1.0f;
        }

        matrices.pop();
    }

    /**
     * 金灵·锐金「庚金断脉连锋纹」：连续护手菱印 + 通贯剑脊主脉 + 双刃贴锋连线 + 一笔连续折锋纹
     */
    private static void drawMetalRunes(MatrixStack.Entry entry, VertexConsumer vc, float t) {
        drawClosedPolygonLine(entry, vc,
                new float[]{-0.295f, -0.240f, -0.185f, -0.240f},
                new float[]{0.0f, 0.044f, 0.0f, -0.044f},
                0.0030f, 255, 236, 128, 240);

        // 剑脊连贯主脉
        int spineN = 44;
        float[] sx = new float[spineN];
        float[] sy = new float[spineN];
        float[] sw = new float[spineN];
        int[] sr = new int[spineN];
        int[] sg = new int[spineN];
        int[] sb = new int[spineN];
        int[] sa = new int[spineN];
        for (int i = 0; i < spineN; i++) {
            float u = (float) i / (spineN - 1);
            float x = MathHelper.lerp(u, -0.185f, 0.595f);
            float wave = flowWave(t, x, 5.4f);
            sx[i] = x;
            sy[i] = 0.0f;
            sw[i] = 0.0034f * tipTaper(u, 0.06f, 0.14f);
            sr[i] = 255;
            sg[i] = (int) MathHelper.lerp(wave, 214f, 246f);
            sb[i] = (int) MathHelper.lerp(wave, 88f, 215f);
            sa[i] = (int) MathHelper.lerp(wave, 195f, 255f);
        }
        drawContinuousRibbon(entry, vc, sx, sy, sw, sr, sg, sb, sa, false);

        // 双刃连续贴边流金线（顺剑刃廓形收拢至剑尖）
        int edgeN = 48;
        for (int side = -1; side <= 1; side += 2) {
            float[] ex = new float[edgeN];
            float[] ey = new float[edgeN];
            float[] ew = new float[edgeN];
            int[] er = new int[edgeN];
            int[] eg = new int[edgeN];
            int[] eb = new int[edgeN];
            int[] ea = new int[edgeN];
            for (int i = 0; i < edgeN; i++) {
                float u = (float) i / (edgeN - 1);
                float x = MathHelper.lerp(u, -0.14f, 0.585f);
                float profile = 1.0f - (float) Math.pow(u, 2.3);
                float wave = flowWave(t, x, 5.4f);
                ex[i] = x;
                ey[i] = side * 0.048f * profile;
                ew[i] = 0.0025f * tipTaper(u, 0.08f, 0.10f);
                er[i] = 255;
                eg[i] = (int) MathHelper.lerp(wave, 206f, 240f);
                eb[i] = (int) MathHelper.lerp(wave, 72f, 175f);
                ea[i] = (int) MathHelper.lerp(wave, 175f, 248f);
            }
            drawContinuousRibbon(entry, vc, ex, ey, ew, er, eg, eb, ea, false);
        }

        // 一笔连续折锋连纹
        float[] zx = {-0.08f, -0.02f, 0.04f, 0.10f, 0.16f, 0.22f, 0.28f, 0.34f, 0.40f, 0.46f, 0.51f};
        float[] zy = {0.0f, 0.036f, 0.0f, -0.036f, 0.0f, 0.033f, 0.0f, -0.031f, 0.0f, 0.024f, 0.0f};
        drawAnimatedPolyline(entry, vc, zx, zy, 0.0025f, 5.4f, t,
                255, 255, 224, 248, 110, 210, 185, 255, false);
    }

    /**
     * 木灵·青藤「青藤缠刃连枝纹」：连续护手芽环 + 双股64段平滑螺旋青藤 + 弯叶卷须弧线
     */
    private static void drawWoodRunes(MatrixStack.Entry entry, VertexConsumer vc, float t) {
        drawEllipseLine(entry, vc, -0.24f, 0.0f, 0.044f, 0.038f, 28, 0.0028f, 96, 248, 142, 235);

        int n = 64;
        for (int s = 0; s < 2; s++) {
            float phase = s * MathHelper.PI;
            float[] xs = new float[n];
            float[] ys = new float[n];
            float[] ws = new float[n];
            int[] rs = new int[n];
            int[] gs = new int[n];
            int[] bs = new int[n];
            int[] as = new int[n];
            for (int i = 0; i < n; i++) {
                float u = (float) i / (n - 1);
                float x = MathHelper.lerp(u, -0.18f, 0.575f);
                float amp = 0.048f * (1.0f - u * 0.48f) * tipTaper(u, 0.06f, 0.12f);
                float wave = flowWave(t, x, 3.2f);
                xs[i] = x;
                ys[i] = MathHelper.sin(u * MathHelper.TAU * 2.4f + phase) * amp;
                ws[i] = 0.0030f * tipTaper(u, 0.06f, 0.12f);
                rs[i] = (int) MathHelper.lerp(wave, 48f, 145f);
                gs[i] = (int) MathHelper.lerp(wave, 228f, 255f);
                bs[i] = (int) MathHelper.lerp(wave, 105f, 165f);
                as[i] = (int) MathHelper.lerp(wave, 190f, 255f);
            }
            drawContinuousRibbon(entry, vc, xs, ys, ws, rs, gs, bs, as, false);
        }

        // 四段连续弯弧嫩叶卷须
        int leafN = 12;
        for (int k = 0; k < 4; k++) {
            float baseX = -0.06f + k * 0.14f;
            float side = (k % 2 == 0) ? 1.0f : -1.0f;
            float[] lx = new float[leafN];
            float[] ly = new float[leafN];
            float[] lw = new float[leafN];
            int[] lr = new int[leafN];
            int[] lg = new int[leafN];
            int[] lb = new int[leafN];
            int[] la = new int[leafN];
            float wave = flowWave(t, baseX, 3.2f);
            int alpha = (int) MathHelper.lerp(wave, 190f, 250f);
            for (int i = 0; i < leafN; i++) {
                float u = (float) i / (leafN - 1);
                lx[i] = baseX + u * 0.068f;
                ly[i] = side * (0.012f + MathHelper.sin(u * MathHelper.PI * 0.78f) * 0.044f);
                lw[i] = 0.0024f * (1.0f - u * 0.75f);
                lr[i] = 140;
                lg[i] = 255;
                lb[i] = 158;
                la[i] = alpha;
            }
            drawContinuousRibbon(entry, vc, lx, ly, lw, lr, lg, lb, la, false);
        }
    }

    /**
     * 水灵·玄冰「玄冰寒潮连纹」：连续护手霜环 + 寒脊主线 + 双股流畅流汐波 + 三枚闭合六角冰晶框
     */
    private static void drawWaterRunes(MatrixStack.Entry entry, VertexConsumer vc, float t) {
        drawEllipseLine(entry, vc, -0.24f, 0.0f, 0.043f, 0.038f, 28, 0.0028f, 130, 238, 255, 240);

        // 寒脊连续细脉
        int spineN = 44;
        float[] sx = new float[spineN];
        float[] sy = new float[spineN];
        float[] sw = new float[spineN];
        int[] sr = new int[spineN];
        int[] sg = new int[spineN];
        int[] sb = new int[spineN];
        int[] sa = new int[spineN];
        for (int i = 0; i < spineN; i++) {
            float u = (float) i / (spineN - 1);
            float x = MathHelper.lerp(u, -0.18f, 0.585f);
            float wave = flowWave(t, x, 3.8f);
            sx[i] = x;
            sy[i] = 0.0f;
            sw[i] = 0.0026f * tipTaper(u, 0.06f, 0.14f);
            sr[i] = (int) MathHelper.lerp(wave, 88f, 200f);
            sg[i] = (int) MathHelper.lerp(wave, 224f, 250f);
            sb[i] = 255;
            sa[i] = (int) MathHelper.lerp(wave, 185f, 255f);
        }
        drawContinuousRibbon(entry, vc, sx, sy, sw, sr, sg, sb, sa, false);

        // 双股连续寒潮波纹
        int waveN = 64;
        for (int s = 0; s < 2; s++) {
            float sign = (s == 0) ? 1.0f : -1.0f;
            float[] wx = new float[waveN];
            float[] wy = new float[waveN];
            float[] ww = new float[waveN];
            int[] wr = new int[waveN];
            int[] wg = new int[waveN];
            int[] wb = new int[waveN];
            int[] wa = new int[waveN];
            for (int i = 0; i < waveN; i++) {
                float u = (float) i / (waveN - 1);
                float x = MathHelper.lerp(u, -0.16f, 0.575f);
                float env = (1.0f - u * 0.45f) * tipTaper(u, 0.05f, 0.14f);
                float flow = flowWave(t, x, 3.8f);
                wx[i] = x;
                wy[i] = sign * (0.022f * env + 0.024f * env * MathHelper.sin(u * 10.5f - t * 3.8f + s * MathHelper.PI));
                ww[i] = 0.0027f * tipTaper(u, 0.06f, 0.12f);
                wr[i] = (int) MathHelper.lerp(flow, 110f, 215f);
                wg[i] = (int) MathHelper.lerp(flow, 232f, 252f);
                wb[i] = 255;
                wa[i] = (int) MathHelper.lerp(flow, 175f, 250f);
            }
            drawContinuousRibbon(entry, vc, wx, wy, ww, wr, wg, wb, wa, false);
        }

        // 三枚闭合六角玄冰晶纹
        float[] cxs = {0.01f, 0.20f, 0.39f};
        for (int i = 0; i < cxs.length; i++) {
            float rSize = 0.036f - i * 0.004f;
            float wave = flowWave(t, cxs[i], 3.8f);
            int a = (int) MathHelper.lerp(wave, 195f, 255f);
            drawEllipseLine(entry, vc, cxs[i], 0.0f, rSize, rSize, 6, 0.0023f, 190, 248, 255, a);
        }
    }

    /**
     * 火灵·业火「业火连焰龙纹」：连续护手烈焰菱环 + 双股64段奔涌炎流曲线 + 鎏金游龙中脊炎脉
     */
    private static void drawFireRunes(MatrixStack.Entry entry, VertexConsumer vc, float t) {
        drawClosedPolygonLine(entry, vc,
                new float[]{-0.295f, -0.240f, -0.185f, -0.240f},
                new float[]{0.0f, 0.045f, 0.0f, -0.045f},
                0.0031f, 255, 204, 78, 245);

        int n = 64;
        for (int s = 0; s < 2; s++) {
            float sign = (s == 0) ? 1.0f : -1.0f;
            float[] xs = new float[n];
            float[] ys = new float[n];
            float[] ws = new float[n];
            int[] rs = new int[n];
            int[] gs = new int[n];
            int[] bs = new int[n];
            int[] as = new int[n];
            for (int i = 0; i < n; i++) {
                float u = (float) i / (n - 1);
                float x = MathHelper.lerp(u, -0.165f, 0.585f);
                float env = (1.0f - u * 0.55f) * tipTaper(u, 0.05f, 0.14f);
                float wave = flowWave(t, x, 6.8f);
                xs[i] = x;
                ys[i] = sign * (0.015f * env + 0.036f * env * MathHelper.sin(u * 11.5f - t * 7.8f + s * 1.6f));
                ws[i] = 0.0030f * tipTaper(u, 0.06f, 0.12f);
                rs[i] = 255;
                gs[i] = (int) MathHelper.lerp(wave, 88f, 205f);
                bs[i] = (int) MathHelper.lerp(wave, 18f, 76f);
                as[i] = (int) MathHelper.lerp(wave, 200f, 255f);
            }
            drawContinuousRibbon(entry, vc, xs, ys, ws, rs, gs, bs, as, false);
        }

        // 中脊鎏金连续火芯脉（平滑摆动至剑尖）
        int coreN = 52;
        float[] cx = new float[coreN];
        float[] cy = new float[coreN];
        float[] cw = new float[coreN];
        int[] cr = new int[coreN];
        int[] cg = new int[coreN];
        int[] cb = new int[coreN];
        int[] ca = new int[coreN];
        for (int i = 0; i < coreN; i++) {
            float u = (float) i / (coreN - 1);
            float x = MathHelper.lerp(u, -0.185f, 0.590f);
            float env = (1.0f - u * 0.65f) * tipTaper(u, 0.05f, 0.12f);
            float wave = flowWave(t, x, 6.8f);
            cx[i] = x;
            cy[i] = 0.010f * env * MathHelper.sin(u * 15.0f - t * 9.5f);
            cw[i] = 0.0028f * tipTaper(u, 0.06f, 0.14f);
            cr[i] = 255;
            cg[i] = (int) MathHelper.lerp(wave, 195f, 240f);
            cb[i] = (int) MathHelper.lerp(wave, 65f, 145f);
            ca[i] = (int) MathHelper.lerp(wave, 205f, 255f);
        }
        drawContinuousRibbon(entry, vc, cx, cy, cw, cr, cg, cb, ca, false);
    }

    /**
     * 土灵·厚土「厚土云雷连篆纹」：闭合护手重岳方印 + 连贯中脊山脉线 + 双侧一笔连续云雷回纹
     */
    private static void drawEarthRunes(MatrixStack.Entry entry, VertexConsumer vc, float t) {
        drawClosedPolygonLine(entry, vc,
                new float[]{-0.285f, -0.195f, -0.195f, -0.285f},
                new float[]{-0.040f, -0.040f, 0.040f, 0.040f},
                0.0029f, 248, 200, 82, 240);

        // 连贯中脊主脉
        float[] sx = {-0.18f, -0.06f, 0.00f, 0.06f, 0.14f, 0.20f, 0.26f, 0.34f, 0.40f, 0.46f, 0.57f};
        float[] sy = {0.0f, 0.0f, 0.020f, 0.0f, 0.0f, -0.020f, 0.0f, 0.0f, 0.016f, 0.0f, 0.0f};
        drawAnimatedPolyline(entry, vc, sx, sy, 0.0028f, 2.8f, t,
                250, 255, 195, 226, 68, 120, 195, 255, false);

        // 上下双侧一笔连续云雷回纹（90°斜切无缝转角）
        float[] fx = {-0.13f, -0.04f, -0.04f, 0.02f, 0.02f, 0.13f, 0.13f, 0.19f, 0.19f, 0.30f, 0.30f, 0.36f, 0.36f, 0.48f};
        float[] fyBase = {0.044f, 0.044f, 0.022f, 0.022f, 0.044f, 0.044f, 0.022f, 0.022f, 0.042f, 0.042f, 0.020f, 0.020f, 0.036f, 0.024f};
        float[] fyBot = new float[fyBase.length];
        for (int i = 0; i < fyBase.length; i++) {
            fyBot[i] = -fyBase[i];
        }
        drawAnimatedPolyline(entry, vc, fx, fyBase, 0.0024f, 2.8f, t,
                238, 252, 178, 210, 52, 92, 185, 248, false);
        drawAnimatedPolyline(entry, vc, fx, fyBot, 0.0024f, 2.8f, t,
                238, 252, 178, 210, 52, 92, 185, 248, false);
    }

    private static float flowWave(float t, float xAlong, float speed) {
        return 0.5f + 0.5f * MathHelper.sin(t * speed - xAlong * 12.0f);
    }

    private static float tipTaper(float u, float startFade, float endFade) {
        float s = (startFade > 0f && u < startFade) ? MathHelper.lerp(u / startFade, 0.20f, 1.0f) : 1.0f;
        float e = (endFade > 0f && u > (1.0f - endFade)) ? MathHelper.lerp((1.0f - u) / endFade, 0.12f, 1.0f) : 1.0f;
        return Math.min(s, e);
    }

    private static void drawClosedPolygonLine(
            MatrixStack.Entry entry,
            VertexConsumer vc,
            float[] xs,
            float[] ys,
            float halfWidth,
            int r,
            int g,
            int b,
            int a
    ) {
        int n = xs.length;
        float[] ws = new float[n];
        int[] rs = new int[n];
        int[] gs = new int[n];
        int[] bs = new int[n];
        int[] as = new int[n];
        for (int i = 0; i < n; i++) {
            ws[i] = halfWidth;
            rs[i] = r;
            gs[i] = g;
            bs[i] = b;
            as[i] = a;
        }
        drawContinuousRibbon(entry, vc, xs, ys, ws, rs, gs, bs, as, true);
    }

    private static void drawEllipseLine(
            MatrixStack.Entry entry,
            VertexConsumer vc,
            float cx,
            float cy,
            float rx,
            float ry,
            int segments,
            float halfWidth,
            int r,
            int g,
            int b,
            int a
    ) {
        float[] xs = new float[segments];
        float[] ys = new float[segments];
        for (int i = 0; i < segments; i++) {
            float angle = MathHelper.TAU * i / segments;
            xs[i] = cx + MathHelper.cos(angle) * rx;
            ys[i] = cy + MathHelper.sin(angle) * ry;
        }
        drawClosedPolygonLine(entry, vc, xs, ys, halfWidth, r, g, b, a);
    }

    private static void drawAnimatedPolyline(
            MatrixStack.Entry entry,
            VertexConsumer vc,
            float[] xs,
            float[] ys,
            float halfWidth,
            float speed,
            float t,
            int r0,
            int r1,
            int g0,
            int g1,
            int b0,
            int b1,
            int a0,
            int a1,
            boolean closed
    ) {
        int n = xs.length;
        float[] ws = new float[n];
        int[] rs = new int[n];
        int[] gs = new int[n];
        int[] bs = new int[n];
        int[] as = new int[n];
        for (int i = 0; i < n; i++) {
            float u = n > 1 ? (float) i / (n - 1) : 0.5f;
            float wave = flowWave(t, xs[i], speed);
            ws[i] = closed ? halfWidth : halfWidth * tipTaper(u, 0.08f, 0.08f);
            rs[i] = (int) MathHelper.lerp(wave, r0, r1);
            gs[i] = (int) MathHelper.lerp(wave, g0, g1);
            bs[i] = (int) MathHelper.lerp(wave, b0, b1);
            as[i] = (int) MathHelper.lerp(wave, a0, a1);
        }
        drawContinuousRibbon(entry, vc, xs, ys, ws, rs, gs, bs, as, closed);
    }

    /**
     * 使用无缝斜切转角与外羽化抗锯齿边带，在剑身正反双面（Z = ±0.042f）绘制连续无断缝的发光线条。
     */
    private static void drawContinuousRibbon(
            MatrixStack.Entry entry,
            VertexConsumer vc,
            float[] xs,
            float[] ys,
            float[] halfWidths,
            int[] rs,
            int[] gs,
            int[] bs,
            int[] as,
            boolean closed
    ) {
        int n = xs.length;
        if (n < 2 || currentWipeReveal <= 0.005f) {
            return;
        }

        // 若处于左手抚刃渐亮过程，细分长直段并沿 X 轴计算手掌掠过时的逐点点亮与燃亮光锋
        if (currentWipeReveal < 0.999f) {
            int rawSegs = closed ? n : (n - 1);
            int totalPts = closed ? 0 : 1;
            for (int s = 0; s < rawSegs; s++) {
                int i0 = s;
                int i1 = (s + 1) % n;
                float dx = xs[i1] - xs[i0];
                float dy = ys[i1] - ys[i0];
                float dist = MathHelper.sqrt(dx * dx + dy * dy);
                totalPts += Math.max(1, MathHelper.ceil(dist / 0.016f));
            }
            float[] sxs = new float[totalPts];
            float[] sys = new float[totalPts];
            float[] sws = new float[totalPts];
            int[] srs = new int[totalPts];
            int[] sgs = new int[totalPts];
            int[] sbs = new int[totalPts];
            int[] sas = new int[totalPts];
            int idx = 0;
            for (int s = 0; s < rawSegs; s++) {
                int i0 = s;
                int i1 = (s + 1) % n;
                float dx = xs[i1] - xs[i0];
                float dy = ys[i1] - ys[i0];
                float dist = MathHelper.sqrt(dx * dx + dy * dy);
                int sub = Math.max(1, MathHelper.ceil(dist / 0.016f));
                for (int k = 0; k < sub; k++) {
                    float u = (float) k / sub;
                    sxs[idx] = MathHelper.lerp(u, xs[i0], xs[i1]);
                    sys[idx] = MathHelper.lerp(u, ys[i0], ys[i1]);
                    sws[idx] = MathHelper.lerp(u, halfWidths[i0], halfWidths[i1]);
                    srs[idx] = (int) MathHelper.lerp(u, rs[i0], rs[i1]);
                    sgs[idx] = (int) MathHelper.lerp(u, gs[i0], gs[i1]);
                    sbs[idx] = (int) MathHelper.lerp(u, bs[i0], bs[i1]);
                    sas[idx] = (int) MathHelper.lerp(u, as[i0], as[i1]);
                    idx++;
                }
            }
            if (!closed) {
                int last = n - 1;
                sxs[idx] = xs[last];
                sys[idx] = ys[last];
                sws[idx] = halfWidths[last];
                srs[idx] = rs[last];
                sgs[idx] = gs[last];
                sbs[idx] = bs[last];
                sas[idx] = as[last];
            }
            xs = sxs;
            ys = sys;
            halfWidths = sws;
            rs = srs;
            gs = sgs;
            bs = sbs;
            as = sas;
            n = totalPts;

            float wipeFrontX = MathHelper.lerp(currentWipeReveal, -0.30f, 0.72f);
            float softZone = 0.11f;
            for (int i = 0; i < n; i++) {
                float uReveal = MathHelper.clamp((wipeFrontX - xs[i]) / softZone, 0.0f, 1.0f);
                if (uReveal <= 0.0f) {
                    halfWidths[i] = 0.0f;
                    as[i] = 0;
                } else if (uReveal < 1.0f) {
                    float spark = MathHelper.sin(uReveal * MathHelper.PI);
                    halfWidths[i] *= (1.0f + spark * 0.65f);
                    rs[i] = MathHelper.clamp((int) MathHelper.lerp(spark * 0.65f, rs[i], 255f), 0, 255);
                    gs[i] = MathHelper.clamp((int) MathHelper.lerp(spark * 0.65f, gs[i], 255f), 0, 255);
                    bs[i] = MathHelper.clamp((int) MathHelper.lerp(spark * 0.65f, bs[i], 255f), 0, 255);
                    as[i] = MathHelper.clamp((int) (as[i] * MathHelper.clamp(uReveal * 1.15f, 0.0f, 1.0f) + spark * 45f), 0, 255);
                }
            }
        }

        float[] cx = new float[n];
        float[] cy = new float[n];
        float[] ox = new float[n];
        float[] oy = new float[n];

        for (int i = 0; i < n; i++) {
            boolean hasPrev = closed || i > 0;
            boolean hasNext = closed || i < n - 1;
            int prev = (i - 1 + n) % n;
            int next = (i + 1) % n;

            float nxPrev = 0f, nyPrev = 0f;
            if (hasPrev) {
                float dx = xs[i] - xs[prev];
                float dy = ys[i] - ys[prev];
                float len = MathHelper.sqrt(dx * dx + dy * dy);
                if (len > 1.0e-5f) {
                    nxPrev = -dy / len;
                    nyPrev = dx / len;
                } else {
                    hasPrev = false;
                }
            }

            float nxNext = 0f, nyNext = 0f;
            if (hasNext) {
                float dx = xs[next] - xs[i];
                float dy = ys[next] - ys[i];
                float len = MathHelper.sqrt(dx * dx + dy * dy);
                if (len > 1.0e-5f) {
                    nxNext = -dy / len;
                    nyNext = dx / len;
                } else {
                    hasNext = false;
                }
            }

            float mx, my;
            float miterScale = 1.0f;
            if (hasPrev && hasNext) {
                mx = nxPrev + nxNext;
                my = nyPrev + nyNext;
                float mLen = MathHelper.sqrt(mx * mx + my * my);
                if (mLen > 1.0e-4f) {
                    mx /= mLen;
                    my /= mLen;
                    float dot = mx * nxNext + my * nyNext;
                    miterScale = 1.0f / Math.max(dot, 0.38f);
                } else {
                    mx = nxNext;
                    my = nyNext;
                }
            } else if (hasNext) {
                mx = nxNext;
                my = nyNext;
            } else if (hasPrev) {
                mx = nxPrev;
                my = nyPrev;
            } else {
                mx = 0f;
                my = 1f;
            }

            float coreW = halfWidths[i] * miterScale;
            float outerW = coreW * 2.25f;
            cx[i] = mx * coreW;
            cy[i] = my * coreW;
            ox[i] = mx * outerW;
            oy[i] = my * outerW;
        }

        int segCount = closed ? n : (n - 1);
        for (int s = 0; s < segCount; s++) {
            int i0 = s;
            int i1 = (s + 1) % n;

            float x0 = xs[i0], y0 = ys[i0];
            float x1 = xs[i1], y1 = ys[i1];

            int r0 = rs[i0], g0 = gs[i0], b0 = bs[i0], a0 = as[i0];
            int r1 = rs[i1], g1 = gs[i1], b1 = bs[i1], a1 = as[i1];
            if (a0 <= 0 && a1 <= 0) {
                continue;
            }

            // 左羽化边带 (alpha: 0 -> a)
            emitBladeQuadBothFaces(entry, vc,
                    x0 - ox[i0], y0 - oy[i0], r0, g0, b0, 0,
                    x0 - cx[i0], y0 - cy[i0], r0, g0, b0, a0,
                    x1 - cx[i1], y1 - cy[i1], r1, g1, b1, a1,
                    x1 - ox[i1], y1 - oy[i1], r1, g1, b1, 0);

            // 中央高亮线条核心 (alpha: a -> a)
            emitBladeQuadBothFaces(entry, vc,
                    x0 - cx[i0], y0 - cy[i0], r0, g0, b0, a0,
                    x0 + cx[i0], y0 + cy[i0], r0, g0, b0, a0,
                    x1 + cx[i1], y1 + cy[i1], r1, g1, b1, a1,
                    x1 - cx[i1], y1 - cy[i1], r1, g1, b1, a1);

            // 右羽化边带 (alpha: a -> 0)
            emitBladeQuadBothFaces(entry, vc,
                    x0 + cx[i0], y0 + cy[i0], r0, g0, b0, a0,
                    x0 + ox[i0], y0 + oy[i0], r0, g0, b0, 0,
                    x1 + ox[i1], y1 + oy[i1], r1, g1, b1, 0,
                    x1 + cx[i1], y1 + cy[i1], r1, g1, b1, a1);
        }
    }

    private static void emitBladeQuadBothFaces(
            MatrixStack.Entry entry,
            VertexConsumer vc,
            float x0, float y0, int r0, int g0, int b0, int a0,
            float x1, float y1, int r1, int g1, int b1, int a1,
            float x2, float y2, int r2, int g2, int b2, int a2,
            float x3, float y3, int r3, int g3, int b3, int a3
    ) {
        // 正面剑面 (+Z)
        vc.vertex(entry, x0, y0, BLADE_FACE_Z).color(r0, g0, b0, a0).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, 1f);
        vc.vertex(entry, x1, y1, BLADE_FACE_Z).color(r1, g1, b1, a1).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, 1f);
        vc.vertex(entry, x2, y2, BLADE_FACE_Z).color(r2, g2, b2, a2).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, 1f);
        vc.vertex(entry, x3, y3, BLADE_FACE_Z).color(r3, g3, b3, a3).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, 1f);

        // 背面剑面 (-Z)
        vc.vertex(entry, x3, y3, -BLADE_FACE_Z).color(r3, g3, b3, a3).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, -1f);
        vc.vertex(entry, x2, y2, -BLADE_FACE_Z).color(r2, g2, b2, a2).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, -1f);
        vc.vertex(entry, x1, y1, -BLADE_FACE_Z).color(r1, g1, b1, a1).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, -1f);
        vc.vertex(entry, x0, y0, -BLADE_FACE_Z).color(r0, g0, b0, a0).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 0f, -1f);
    }

    private static void renderLayerPass(
            BakedModel model,
            ModelTransformationMode mode,
            boolean leftHanded,
            MatrixStack matrices,
            VertexConsumerProvider vertexConsumers,
            RenderLayer layer,
            float r,
            float g,
            float b,
            float alpha,
            int overlay,
            float sx,
            float sy,
            float sz
    ) {
        if (alpha <= 0.01f) {
            return;
        }
        matrices.push();
        model.getTransformation().getTransformation(mode).apply(leftHanded, matrices);
        matrices.scale(sx, sy, sz);
        matrices.translate(-0.5f, -0.5f, -0.5f);

        VertexConsumer vc = vertexConsumers.getBuffer(layer);
        MatrixStack.Entry entry = matrices.peek();
        Random random = Random.create();

        for (Direction dir : Direction.values()) {
            random.setSeed(42L);
            for (BakedQuad quad : model.getQuads(null, dir, random)) {
                vc.quad(entry, quad, r, g, b, alpha, FULLBRIGHT, overlay);
            }
        }
        random.setSeed(42L);
        for (BakedQuad quad : model.getQuads(null, null, random)) {
            vc.quad(entry, quad, r, g, b, alpha, FULLBRIGHT, overlay);
        }

        matrices.pop();
    }
}

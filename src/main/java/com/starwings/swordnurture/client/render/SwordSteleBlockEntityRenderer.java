package com.starwings.swordnurture.client.render;

import com.starwings.swordnurture.block.BreakthroughPaperLayout;
import com.starwings.swordnurture.block.SwordSteleBlock;
import com.starwings.swordnurture.block.entity.SwordSteleBlockEntity;
import com.starwings.swordnurture.client.BreakthroughClientHandler;
import com.starwings.swordnurture.client.ModRenderLayers;
import com.starwings.swordnurture.component.SwordArt;
import net.minecraft.block.BlockState;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.block.entity.BlockEntityRenderer;
import net.minecraft.client.render.block.entity.BlockEntityRendererFactory;
import net.minecraft.client.render.item.ItemRenderer;
import net.minecraft.client.render.model.json.ModelTransformationMode;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.collection.DefaultedList;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.world.World;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;

/**
 * 「悟剑碑」方块实体渲染器：
 * <ul>
 *     <li>碑前正中悬浮供奉的本命剑（悟道蓄力期缓缓升空高速自转）；</li>
 *     <li>1~4 枚流派引导道印环绕碑身公转，悟道蓄力期加速收拢融剑；</li>
 *     <li>悟道觉醒演出：青蓝剑意光柱冲霄 + 双层碑文共鸣光轮；</li>
 *     <li>三张古宣纸悟道金纸从剑心飞散展开，与剑坛突破一致支持准星悬停高亮与直接右键铭刻。</li>
 * </ul>
 */
public class SwordSteleBlockEntityRenderer implements BlockEntityRenderer<SwordSteleBlockEntity> {

    private static final Identifier WHITE_TEX = Identifier.ofVanilla("textures/misc/white.png");

    private final ItemRenderer itemRenderer;
    private final TextRenderer textRenderer;

    public SwordSteleBlockEntityRenderer(BlockEntityRendererFactory.Context context) {
        this.itemRenderer = context.getItemRenderer();
        this.textRenderer = context.getTextRenderer();
    }

    @Override
    public boolean rendersOutsideBoundingBox(SwordSteleBlockEntity entity) {
        return entity.hasSword() || entity.isPreparingInsight() || entity.hasPendingInsight() || hasAnySeal(entity);
    }

    private static boolean hasAnySeal(SwordSteleBlockEntity entity) {
        for (ItemStack s : entity.getSeals()) {
            if (!s.isEmpty()) return true;
        }
        return false;
    }

    @Override
    public void render(SwordSteleBlockEntity entity, float tickDelta, MatrixStack matrices,
                       VertexConsumerProvider vertexConsumers, int light, int overlay) {
        BlockState state = entity.getCachedState();
        Direction facing = state.contains(SwordSteleBlock.FACING)
                ? state.get(SwordSteleBlock.FACING)
                : Direction.NORTH;
        float facingYaw = BreakthroughPaperLayout.getFacingYaw(facing);

        World world = entity.getWorld();
        float time = world != null ? (world.getTime() + tickDelta) : 0f;
        int maxLight = LightmapTextureManager.MAX_LIGHT_COORDINATE;

        boolean preparing = entity.isPreparingInsight();
        float prepT = preparing ? entity.getInsightPrepProgress(tickDelta) : 0f;
        float prepEase = MathHelper.sin(prepT * MathHelper.HALF_PI);

        // 1. 碑前悬浮的本命剑
        if (entity.hasSword()) {
            boolean insightActive = entity.hasPendingInsight();
            float bob = 0.055f * MathHelper.sin(time * 0.09f);
            float swordY;
            float spinYaw;
            if (preparing) {
                swordY = MathHelper.lerp(prepEase, 0.86f, 1.58f) + bob * (1f - prepT * 0.5f);
                spinYaw = prepT * prepT * 720f;
            } else if (insightActive) {
                swordY = 1.15f + bob;
                spinYaw = (time * 2.4f) % 360f;
            } else {
                swordY = 0.86f + bob;
                spinYaw = 6.0f * MathHelper.sin(time * 0.045f);
            }

            matrices.push();
            matrices.translate(0.5, 0.0, 0.5);
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(facingYaw));
            matrices.translate(0.0, swordY, -0.56);
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(spinYaw));
            matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(-45f));
            matrices.scale(0.86f, 0.86f, 0.86f);

            this.itemRenderer.renderItem(
                    entity.getStoredSword(),
                    ModelTransformationMode.FIXED,
                    maxLight,
                    OverlayTexture.DEFAULT_UV,
                    matrices,
                    vertexConsumers,
                    world,
                    (int) entity.getPos().asLong()
            );
            matrices.pop();
        }

        // 2. 环绕碑身公转的流派引导道印（蓄力期加速旋拢融入本命剑）
        DefaultedList<ItemStack> seals = entity.getSeals();
        List<ItemStack> activeSeals = new ArrayList<>(SwordSteleBlockEntity.SEAL_SLOTS);
        for (ItemStack s : seals) {
            if (!s.isEmpty()) {
                activeSeals.add(s);
            }
        }
        if (!activeSeals.isEmpty()) {
            int count = activeSeals.size();
            float gather = preparing ? (1.0f - prepT * prepT) : 1.0f;
            float baseAngle = preparing ? (time * 0.045f + prepT * prepT * 12.5f) : (time * 0.045f);
            float sealScale = preparing ? MathHelper.lerp(prepT * prepT, 0.46f, 0.06f) : 0.46f;

            for (int i = 0; i < count; i++) {
                float angle = baseAngle + (float) (i * (Math.PI * 2.0 / count));
                float radius = 0.80f * gather;
                float ox = MathHelper.cos(angle) * radius;
                float oz = MathHelper.sin(angle) * radius;
                float oy = preparing
                        ? MathHelper.lerp(prepEase, 0.92f, 1.55f)
                        : (0.92f + 0.07f * MathHelper.sin(time * 0.11f + i * 1.5f));

                matrices.push();
                matrices.translate(0.5 + ox, oy, 0.5 + oz);
                matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees((float) Math.toDegrees(-angle) + 90f));
                matrices.scale(sealScale, sealScale, sealScale);

                this.itemRenderer.renderItem(
                        activeSeals.get(i),
                        ModelTransformationMode.FIXED,
                        maxLight,
                        OverlayTexture.DEFAULT_UV,
                        matrices,
                        vertexConsumers,
                        world,
                        (int) entity.getPos().asLong() + i * 31
                );
                matrices.pop();
            }
        }

        // 3. 悟道觉醒演出特效（青蓝剑意光柱 + 双层碑文共鸣光轮）
        if (preparing) {
            renderAwakeningEffects(facingYaw, prepT, time, matrices, vertexConsumers, maxLight);
        }

        // 4. 悟剑玉「三选一」浮空悟道金纸（与剑坛突破一致：悬停高亮 + 直接右键铭刻）
        if (entity.hasPendingInsight()) {
            renderInsightPapers(entity, tickDelta, facingYaw, time, matrices, vertexConsumers, maxLight);
        }
    }

    private void renderAwakeningEffects(float facingYaw, float prepT, float time,
                                        MatrixStack matrices, VertexConsumerProvider vertexConsumers, int maxLight) {
        VertexConsumer vc = vertexConsumers.getBuffer(ModRenderLayers.translucentNoDepth(WHITE_TEX));
        float ease = MathHelper.sin(prepT * MathHelper.HALF_PI);
        float pulse = 0.78f + 0.22f * MathHelper.sin(time * 0.45f);
        float climax = prepT > 0.78f ? (prepT - 0.78f) / 0.22f : 0f;

        matrices.push();
        matrices.translate(0.5, 0.0, 0.5);
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(facingYaw));

        // 3A. 直冲云霄的青白剑意光柱（立于碑前剑心处）
        float beamHeight = MathHelper.lerp(ease, 1.2f, 6.8f) + climax * 3.0f;
        float beamHalfW = MathHelper.lerp(ease, 0.06f, 0.22f) + climax * 0.16f;
        int beamA = (int) ((85 + 95 * ease) * pulse);
        matrices.push();
        matrices.translate(0.0, 0.25, -0.56);
        for (int p = 0; p < 2; p++) {
            matrices.push();
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(p * 90f + time * 4.5f));
            drawBeamQuad(matrices.peek(), vc, beamHalfW, beamHeight, 72, 224, 255, beamA, maxLight);
            drawBeamQuad(matrices.peek(), vc, beamHalfW * 0.45f, beamHeight, 218, 252, 255, Math.min(240, beamA + 50), maxLight);
            matrices.pop();
        }
        matrices.pop();

        // 3B. 贴合碑前竖直旋转的青蓝剑意共鸣光环（内外双环反向旋转）
        matrices.push();
        matrices.translate(0.0, 0.95 + ease * 0.45, -0.56);
        drawRing(matrices, vc, 0.55f + ease * 0.55f, 0.045f, time * 3.5f, 75, 222, 255, (int) (155 * ease * pulse), maxLight);
        drawRing(matrices, vc, 0.36f + ease * 0.32f, 0.035f, -time * 5.2f, 198, 248, 255, (int) (195 * ease * pulse), maxLight);
        matrices.pop();

        // 3C. 地面扩散青蓝道韵光圈
        matrices.push();
        matrices.translate(0.0, 0.04, 0.0);
        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(90f));
        drawRing(matrices, vc, 0.75f + ease * 0.85f, 0.055f, time * 2.2f, 64, 206, 248, (int) (135 * ease * pulse), maxLight);
        matrices.pop();

        matrices.pop();
    }

    private void renderInsightPapers(SwordSteleBlockEntity entity, float tickDelta, float facingYaw, float time,
                                     MatrixStack matrices, VertexConsumerProvider vertexConsumers, int maxLight) {
        BreakthroughClientHandler.trackAltar(entity.getPos());

        List<String> pending = entity.getPendingArts();
        float revealT = entity.getPaperRevealProgress(tickDelta);
        float revealEase = 1.0f - (1.0f - revealT) * (1.0f - revealT) * (1.0f - revealT);
        if (revealEase <= 0.02f) {
            return;
        }

        // 第一遍（写深度）：古宣纸道符牌主体与玉轴金框
        VertexConsumer paperVc = vertexConsumers.getBuffer(RenderLayer.getText(WHITE_TEX));
        for (int i = 0; i < pending.size() && i < 3; i++) {
            SwordArt art = SwordArt.byId(pending.get(i));
            if (art == null) continue;

            boolean hovered = BreakthroughClientHandler.isHovered(entity.getPos(), i);
            float scale = (hovered ? 1.16f : 1.0f) * MathHelper.lerp(revealEase, 0.15f, 1.0f);
            float bob = 0.04f * MathHelper.sin(time * 0.08f + i * 1.8f);
            float swayZ = 2.2f * MathHelper.sin(time * 0.05f + i * 2.1f);
            float swayX = 1.8f * MathHelper.cos(time * 0.04f + i * 1.3f);

            float px = MathHelper.lerp(revealEase, 0f, BreakthroughPaperLayout.STELE_OFFSETS[i][0]);
            float py = MathHelper.lerp(revealEase, 1.55f, BreakthroughPaperLayout.STELE_OFFSETS[i][1]) + bob;
            float pz = MathHelper.lerp(revealEase, -0.56f, BreakthroughPaperLayout.STELE_OFFSETS[i][2]);

            matrices.push();
            matrices.translate(0.5, 0.0, 0.5);
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(facingYaw));
            matrices.translate(px, py, pz);
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(BreakthroughPaperLayout.STELE_YAWS[i]));
            matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(swayZ));
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(swayX));
            matrices.scale(scale, scale, scale);

            float hw = 0.22f, hh = 0.28f;
            MatrixStack.Entry entry = matrices.peek();

            int paperR = hovered ? 255 : 244;
            int paperG = hovered ? 248 : 230;
            int paperB = hovered ? 206 : 184;
            int paperA = (int) ((hovered ? 240 : 198) * revealEase);
            drawDoubleSidedRect(entry, paperVc, hw, hh, 0.003f, 0f, 0f, paperR, paperG, paperB, paperA, maxLight);

            boolean highlightRod = hovered
                    || art.getRarity() == SwordArt.ArtRarity.MYSTIC
                    || art.getRarity() == SwordArt.ArtRarity.IMMORTAL;
            int rodR = highlightRod ? 208 : 210;
            int rodG = highlightRod ? 62 : 168;
            int rodB = highlightRod ? 44 : 76;
            int rodA = (int) (228 * revealEase);
            drawDoubleSidedRect(entry, paperVc, hw + 0.044f, 0.015f, 0.006f, 0f, hh + 0.006f, rodR, rodG, rodB, rodA, maxLight);
            drawDoubleSidedRect(entry, paperVc, hw + 0.025f, 0.009f, 0.006f, 0f, -hh - 0.004f, 222, 182, 92, rodA, maxLight);

            int borderR = hovered ? 76 : 212;
            int borderG = hovered ? 222 : 172;
            int borderB = hovered ? 248 : 86;
            int sideA = (int) (190 * revealEase);
            drawDoubleSidedRect(entry, paperVc, 0.006f, hh - 0.004f, 0.006f, -hw + 0.014f, 0f, borderR, borderG, borderB, sideA, maxLight);
            drawDoubleSidedRect(entry, paperVc, 0.006f, hh - 0.004f, 0.006f, hw - 0.014f, 0f, borderR, borderG, borderB, sideA, maxLight);

            matrices.pop();
        }

        // 第二遍（无深度写）：外层青金/品阶仙光晕
        VertexConsumer auraVc = vertexConsumers.getBuffer(ModRenderLayers.translucentNoDepth(WHITE_TEX));
        for (int i = 0; i < pending.size() && i < 3; i++) {
            SwordArt art = SwordArt.byId(pending.get(i));
            if (art == null) continue;

            boolean hovered = BreakthroughClientHandler.isHovered(entity.getPos(), i);
            float scale = (hovered ? 1.16f : 1.0f) * MathHelper.lerp(revealEase, 0.15f, 1.0f);
            float bob = 0.04f * MathHelper.sin(time * 0.08f + i * 1.8f);
            float swayZ = 2.2f * MathHelper.sin(time * 0.05f + i * 2.1f);
            float swayX = 1.8f * MathHelper.cos(time * 0.04f + i * 1.3f);
            float pulse = 0.72f + 0.28f * MathHelper.sin(time * 0.14f + i);

            int[] rgb = switch (art.getRarity()) {
                case MORTAL -> new int[]{165, 228, 245};
                case SPIRIT -> new int[]{72, 224, 255};
                case MYSTIC -> new int[]{210, 132, 255};
                case IMMORTAL -> new int[]{255, 210, 78};
            };
            int auraA = (int) ((hovered ? 120 : 48) * pulse * revealEase);

            float px = MathHelper.lerp(revealEase, 0f, BreakthroughPaperLayout.STELE_OFFSETS[i][0]);
            float py = MathHelper.lerp(revealEase, 1.55f, BreakthroughPaperLayout.STELE_OFFSETS[i][1]) + bob;
            float pz = MathHelper.lerp(revealEase, -0.56f, BreakthroughPaperLayout.STELE_OFFSETS[i][2]);

            matrices.push();
            matrices.translate(0.5, 0.0, 0.5);
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(facingYaw));
            matrices.translate(px, py, pz);
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(BreakthroughPaperLayout.STELE_YAWS[i]));
            matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(swayZ));
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(swayX));
            matrices.scale(scale, scale, scale);

            drawDoubleSidedRect(matrices.peek(), auraVc, 0.26f, 0.32f, 0.0f, 0f, 0f, rgb[0], rgb[1], rgb[2], auraA, maxLight);
            matrices.pop();
        }

        // 第三遍：双面神通铭文
        int textAlpha = (int) (255 * Math.min(1f, revealEase * 1.3f));
        if (textAlpha > 12) {
            for (int i = 0; i < pending.size() && i < 3; i++) {
                SwordArt art = SwordArt.byId(pending.get(i));
                if (art == null) continue;

                boolean hovered = BreakthroughClientHandler.isHovered(entity.getPos(), i);
                float scale = (hovered ? 1.16f : 1.0f) * MathHelper.lerp(revealEase, 0.15f, 1.0f);
                float bob = 0.04f * MathHelper.sin(time * 0.08f + i * 1.8f);
                float swayZ = 2.2f * MathHelper.sin(time * 0.05f + i * 2.1f);
                float swayX = 1.8f * MathHelper.cos(time * 0.04f + i * 1.3f);

                float px = MathHelper.lerp(revealEase, 0f, BreakthroughPaperLayout.STELE_OFFSETS[i][0]);
                float py = MathHelper.lerp(revealEase, 1.55f, BreakthroughPaperLayout.STELE_OFFSETS[i][1]) + bob;
                float pz = MathHelper.lerp(revealEase, -0.56f, BreakthroughPaperLayout.STELE_OFFSETS[i][2]);

                matrices.push();
                matrices.translate(0.5, 0.0, 0.5);
                matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(facingYaw));
                matrices.translate(px, py, pz);
                matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(BreakthroughPaperLayout.STELE_YAWS[i]));
                matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(swayZ));
                matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(swayX));
                matrices.scale(scale, scale, scale);

                String rarityLine = "【" + art.getRarity().getLabel() + "】";
                String nameLine = art.getDisplayName();
                String catLine = art.getCategory().getDisplayName();

                int rarityColor = (textAlpha << 24) | (hovered ? 0x8E2214 : 0x7A2416);
                int nameColor = (textAlpha << 24) | (hovered ? 0x7A1C10 : 0x2B1906);
                int catColor = (textAlpha << 24) | (hovered ? 0x12789A : 0x6A4816);

                drawPaperText(matrices, vertexConsumers, rarityLine, nameLine, catLine, rarityColor, nameColor, catColor, true, maxLight);
                drawPaperText(matrices, vertexConsumers, rarityLine, nameLine, catLine, rarityColor, nameColor, catColor, false, maxLight);
                matrices.pop();
            }
        }
    }

    private static void drawBeamQuad(MatrixStack.Entry entry, VertexConsumer vc, float hw, float h,
                                     int r, int g, int b, int a, int light) {
        Matrix4f m = entry.getPositionMatrix();
        vc.vertex(m, -hw, 0f, 0f).color(r, g, b, a).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, 0f, 0f, 1f);
        vc.vertex(m,  hw, 0f, 0f).color(r, g, b, a).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, 0f, 0f, 1f);
        vc.vertex(m,  hw,  h, 0f).color(r, g, b, 0).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, 0f, 0f, 1f);
        vc.vertex(m, -hw,  h, 0f).color(r, g, b, 0).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, 0f, 0f, 1f);

        vc.vertex(m, -hw,  h, 0f).color(r, g, b, 0).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, 0f, 0f, -1f);
        vc.vertex(m,  hw,  h, 0f).color(r, g, b, 0).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, 0f, 0f, -1f);
        vc.vertex(m,  hw, 0f, 0f).color(r, g, b, a).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, 0f, 0f, -1f);
        vc.vertex(m, -hw, 0f, 0f).color(r, g, b, a).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, 0f, 0f, -1f);
    }

    private static void drawRing(MatrixStack matrices, VertexConsumer vc, float radius, float thickness, float rotDeg,
                                 int r, int g, int b, int a, int light) {
        if (a <= 2) return;
        matrices.push();
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(rotDeg));
        MatrixStack.Entry entry = matrices.peek();
        Matrix4f m = entry.getPositionMatrix();
        int segs = 24;
        float rIn = Math.max(0.01f, radius - thickness);
        float rOut = radius + thickness;
        for (int i = 0; i < segs; i++) {
            float a0 = (float) (i * Math.PI * 2.0 / segs);
            float a1 = (float) ((i + 1) * Math.PI * 2.0 / segs);
            float c0 = MathHelper.cos(a0), s0 = MathHelper.sin(a0);
            float c1 = MathHelper.cos(a1), s1 = MathHelper.sin(a1);
            // Front
            vc.vertex(m, c0 * rIn,  s0 * rIn,  0f).color(r, g, b, a).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, 0f, 0f, 1f);
            vc.vertex(m, c0 * rOut, s0 * rOut, 0f).color(r, g, b, a).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, 0f, 0f, 1f);
            vc.vertex(m, c1 * rOut, s1 * rOut, 0f).color(r, g, b, a).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, 0f, 0f, 1f);
            vc.vertex(m, c1 * rIn,  s1 * rIn,  0f).color(r, g, b, a).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, 0f, 0f, 1f);
            // Back
            vc.vertex(m, c1 * rIn,  s1 * rIn,  0f).color(r, g, b, a).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, 0f, 0f, -1f);
            vc.vertex(m, c1 * rOut, s1 * rOut, 0f).color(r, g, b, a).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, 0f, 0f, -1f);
            vc.vertex(m, c0 * rOut, s0 * rOut, 0f).color(r, g, b, a).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, 0f, 0f, -1f);
            vc.vertex(m, c0 * rIn,  s0 * rIn,  0f).color(r, g, b, a).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, 0f, 0f, -1f);
        }
        matrices.pop();
    }

    private void drawPaperText(MatrixStack matrices, VertexConsumerProvider vertexConsumers,
                               String rarityLine, String nameLine, String catLine,
                               int rarityColor, int nameColor, int catColor,
                               boolean front, int light) {
        matrices.push();
        if (front) {
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(180f));
        }
        matrices.translate(0.0, 0.0, 0.012);
        matrices.scale(0.0072f, -0.0072f, 0.0072f);

        Matrix4f mat = matrices.peek().getPositionMatrix();
        this.textRenderer.draw(rarityLine, -this.textRenderer.getWidth(rarityLine) / 2.0f, -18f, rarityColor, false,
                mat, vertexConsumers, TextRenderer.TextLayerType.NORMAL, 0, light);
        this.textRenderer.draw(nameLine, -this.textRenderer.getWidth(nameLine) / 2.0f, -4f, nameColor, false,
                mat, vertexConsumers, TextRenderer.TextLayerType.NORMAL, 0, light);
        this.textRenderer.draw(catLine, -this.textRenderer.getWidth(catLine) / 2.0f, 12f, catColor, false,
                mat, vertexConsumers, TextRenderer.TextLayerType.NORMAL, 0, light);
        matrices.pop();
    }

    private static void drawDoubleSidedRect(MatrixStack.Entry entry, VertexConsumer vc,
                                            float hw, float hh, float zOffset, float cx, float cy,
                                            int r, int g, int b, int a, int light) {
        Matrix4f m = entry.getPositionMatrix();
        vc.vertex(m, cx - hw, cy - hh, zOffset).color(r, g, b, a).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, 0f, 0f, 1f);
        vc.vertex(m, cx + hw, cy - hh, zOffset).color(r, g, b, a).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, 0f, 0f, 1f);
        vc.vertex(m, cx + hw, cy + hh, zOffset).color(r, g, b, a).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, 0f, 0f, 1f);
        vc.vertex(m, cx - hw, cy + hh, zOffset).color(r, g, b, a).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, 0f, 0f, 1f);

        vc.vertex(m, cx - hw, cy + hh, -zOffset).color(r, g, b, a).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, 0f, 0f, -1f);
        vc.vertex(m, cx + hw, cy + hh, -zOffset).color(r, g, b, a).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, 0f, 0f, -1f);
        vc.vertex(m, cx + hw, cy - hh, -zOffset).color(r, g, b, a).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, 0f, 0f, -1f);
        vc.vertex(m, cx - hw, cy - hh, -zOffset).color(r, g, b, a).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, 0f, 0f, -1f);
    }
}

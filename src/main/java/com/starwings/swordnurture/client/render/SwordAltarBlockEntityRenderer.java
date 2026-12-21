package com.starwings.swordnurture.client.render;

import com.starwings.swordnurture.block.BreakthroughPaperLayout;
import com.starwings.swordnurture.block.FormationHelper;
import com.starwings.swordnurture.block.SwordAltarBlock;
import com.starwings.swordnurture.block.entity.SwordAltarBlockEntity;
import com.starwings.swordnurture.client.BreakthroughClientHandler;
import com.starwings.swordnurture.component.SwordArt;
import com.starwings.swordnurture.component.SwordNurtureData;
import com.starwings.swordnurture.registry.ModBlocks;
import net.minecraft.block.BlockState;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.render.*;
import net.minecraft.client.render.block.BlockRenderManager;
import net.minecraft.client.render.block.entity.BlockEntityRenderer;
import net.minecraft.client.render.block.entity.BlockEntityRendererFactory;
import net.minecraft.client.render.item.ItemRenderer;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.render.model.BakedQuad;
import net.minecraft.client.render.model.json.ModelTransformationMode;
import net.minecraft.client.texture.SpriteAtlasTexture;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.World;

import java.util.List;

public class SwordAltarBlockEntityRenderer implements BlockEntityRenderer<SwordAltarBlockEntity> {
    private static final float[][] CORNER_OFFSETS = {
            {-0.535f, -0.406f}, // slot 0: 前右
            { 0.535f, -0.406f}, // slot 1: 前左
            {-0.535f,  0.406f}, // slot 2: 后右
            { 0.535f,  0.406f}  // slot 3: 后左
    };

    private static final ItemStack[] TIER1_SWORDS = {
            new ItemStack(Items.WOODEN_SWORD),
            new ItemStack(Items.STONE_SWORD),
            new ItemStack(Items.IRON_SWORD)
    };
    private static final ItemStack[] TIER2_SWORDS = {
            new ItemStack(Items.STONE_SWORD),
            new ItemStack(Items.IRON_SWORD),
            new ItemStack(Items.GOLDEN_SWORD),
            new ItemStack(Items.DIAMOND_SWORD)
    };
    private static final ItemStack[] TIER3_SWORDS = {
            new ItemStack(Items.IRON_SWORD),
            new ItemStack(Items.GOLDEN_SWORD),
            new ItemStack(Items.DIAMOND_SWORD),
            new ItemStack(Items.NETHERITE_SWORD)
    };

    private final ItemRenderer itemRenderer;

    private final BlockRenderManager blockRenderManager;

    private static final Identifier FORMATION_WHITE_TEX = Identifier.ofVanilla("textures/misc/white.png");

    private final TextRenderer textRenderer;

    public SwordAltarBlockEntityRenderer(BlockEntityRendererFactory.Context context) {
        this.itemRenderer = context.getItemRenderer();
        this.blockRenderManager = context.getRenderManager();
        this.textRenderer = context.getTextRenderer();
    }

    @Override
    public boolean rendersOutsideBoundingBox(SwordAltarBlockEntity entity) {
        return entity.isAwakening() || entity.hasSword() || entity.hasVisibleFormation() || entity.isShowingGuide() || entity.hasPendingBreakthrough() || entity.isPreparingBreakthrough();
    }

    @Override
    public void render(SwordAltarBlockEntity entity, float tickDelta, MatrixStack matrices,
                       VertexConsumerProvider vertexConsumers, int light, int overlay) {
        BlockState state = entity.getCachedState();
        Direction facing = state.contains(SwordAltarBlock.FACING)
                ? state.get(SwordAltarBlock.FACING)
                : Direction.NORTH;

        float facingYaw = switch (facing) {
            case NORTH -> 0f;
            case EAST -> -90f;
            case SOUTH -> 180f;
            case WEST -> 90f;
            default -> 0f;
        };

        int baseSeed = (int) entity.getPos().asLong();
        boolean awakening = entity.isAwakening();
        float progress = awakening
                ? Math.min(1.0f, (entity.getAwakenTicks() + tickDelta) / SwordAltarBlockEntity.AWAKEN_DURATION)
                : 0f;

        float time = entity.getWorld() != null ? (entity.getWorld().getTime() + tickDelta) : 0f;
        boolean preparingBreakthrough = entity.isPreparingBreakthrough();
        boolean pendingBreakthrough = entity.hasPendingBreakthrough();
        SwordNurtureData swordData = entity.getSwordData();
        int targetBreakRealm = swordData != null ? swordData.realm() + 1 : 2;
        int prepDuration = entity.getBreakthroughPrepDuration();
        float prepT = preparingBreakthrough
                ? Math.min(1.0f, (entity.getBreakthroughPrepTicks() + tickDelta) / (float) prepDuration)
                : 0f;

        // 1. 渲染中央本命剑（达到突破修为时，剑身包裹脉动光晕）
        if (entity.hasSword()) {
            float liftY = 0f;
            float tiltZ = 112f;
            float spinYaw = 0f;

            if (awakening) {
                if (progress < 0.82f) {
                    float t = progress / 0.82f;
                    float easeOut = MathHelper.sin(t * MathHelper.HALF_PI);
                    liftY = easeOut * 0.55f;
                    tiltZ = MathHelper.lerp(easeOut, 112f, 135f);
                    spinYaw = t * t * 1080f;
                } else {
                    float t = (progress - 0.82f) / 0.18f;
                    float slam = t * t;
                    liftY = MathHelper.lerp(slam, 0.55f, 0f);
                    tiltZ = MathHelper.lerp(slam, 135f, 112f);
                    spinYaw = 1080f;
                }
            } else if (preparingBreakthrough) {
                float easeOut = MathHelper.sin(prepT * MathHelper.HALF_PI);
                float maxLift = switch (targetBreakRealm) {
                    case 2 -> 0.38f;
                    case 3 -> 0.54f;
                    default -> 0.72f;
                };
                float maxSpin = switch (targetBreakRealm) {
                    case 2 -> 360f;
                    case 3 -> 720f;
                    default -> 1080f;
                };
                liftY = easeOut * maxLift;
                tiltZ = MathHelper.lerp(easeOut, 112f, 135f);
                spinYaw = prepT * prepT * maxSpin;
            } else if (pendingBreakthrough) {
                liftY = 0.42f + 0.03f * MathHelper.sin(time * 0.08f);
                tiltZ = 135f;
                spinYaw = (time * 2.5f) % 360f;
            }

            matrices.push();
            matrices.translate(0.5, 0.25 + liftY, 0.5);
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(facingYaw + spinYaw));
            matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(tiltZ));
            matrices.scale(0.80f, 0.80f, 0.80f);
            matrices.translate(0.25, -0.25, 0.0);

            ItemStack sword = entity.getStoredSword();
            this.itemRenderer.renderItem(
                    sword,
                    ModelTransformationMode.FIXED,
                    light,
                    OverlayTexture.DEFAULT_UV,
                    matrices,
                    vertexConsumers,
                    entity.getWorld(),
                    baseSeed
            );

            // 剑修为圆满可突破时：蓄力期按目标境界切青翠/玄紫/鎏金光晕，其余时候呈纯金光衣
            if (!awakening && entity.canTriggerBreakthrough()) {
                if (vertexConsumers instanceof VertexConsumerProvider.Immediate immediate) {
                    immediate.draw(net.minecraft.client.render.TexturedRenderLayers.getEntitySolid());
                    immediate.draw(net.minecraft.client.render.TexturedRenderLayers.getEntityCutout());
                    immediate.draw(net.minecraft.client.render.TexturedRenderLayers.getEntityTranslucentCull());
                    immediate.draw(net.minecraft.client.render.TexturedRenderLayers.getItemEntityTranslucentCull());
                }
                BakedModel swordModel = this.itemRenderer.getModel(sword, entity.getWorld(), null, baseSeed);
                float pulse = 0.5f + 0.5f * MathHelper.sin(time * 0.12f);
                if (preparingBreakthrough) {
                    float intensity = 0.78f + pulse * 0.22f;
                    switch (targetBreakRealm) {
                        case 2 -> renderColoredAura(swordModel, matrices, vertexConsumers, 0.35f, 1.00f, 0.65f, intensity);
                        case 3 -> renderColoredAura(swordModel, matrices, vertexConsumers, 0.78f, 0.38f, 1.00f, intensity);
                        default -> renderGoldenAura(swordModel, matrices, vertexConsumers, intensity);
                    }
                } else {
                    float intensity = pendingBreakthrough ? (0.80f + pulse * 0.20f) : (0.68f + pulse * 0.28f);
                    renderGoldenAura(swordModel, matrices, vertexConsumers, intensity);
                }
            }

            matrices.pop();
        }

        // 2. 渲染四角灵材（启灵收拢期 / 突破蓄力飞融剑期 / 常规悬浮自转）
        boolean showCorners = !(awakening && progress >= 0.82f) && !pendingBreakthrough;
        if (showCorners) {

            for (int i = 0; i < SwordAltarBlockEntity.CORNER_SLOT_COUNT; i++) {
                ItemStack cornerStack = entity.getCornerItem(i);
                if (cornerStack.isEmpty()) {
                    continue;
                }

                matrices.push();
                matrices.translate(0.5, 0.0, 0.5);

                if (awakening) {
                    float t = progress / 0.82f;
                    float gather = 1.0f - t * t;
                    float orbit = t * t * 360f;

                    matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(orbit));
                    float y = MathHelper.lerp(t, 0.62f, 0.80f);
                    float scale = MathHelper.lerp(t * t, 0.38f, 0.06f);
                    float spin = (time * 12.0f + i * 90f) % 360f;

                    matrices.translate(CORNER_OFFSETS[i][0] * gather, y, CORNER_OFFSETS[i][1] * gather);
                    matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(spin));
                    matrices.scale(scale, scale, scale);

                    this.itemRenderer.renderItem(
                            cornerStack, ModelTransformationMode.FIXED, light, OverlayTexture.DEFAULT_UV,
                            matrices, vertexConsumers, entity.getWorld(), baseSeed + i + 1
                    );
                } else if (preparingBreakthrough) {
                    // 突破蓄力：四角材料裹一层金光，螺旋飞向浮空剑身并逐渐虚化消失
                    float gatherEase = prepT * prepT;
                    float remain = 1.0f - gatherEase;
                    float orbit = gatherEase * 210f;
                    float y = MathHelper.lerp(gatherEase, 0.62f, 0.78f);
                    float scale = MathHelper.lerp(gatherEase, 0.38f, 0.10f);
                    float spin = (time * 10.0f + i * 90f) % 360f;
                    float fadeAlpha = prepT < 0.20f ? 1.0f : MathHelper.clamp(1.0f - (prepT - 0.20f) / 0.80f, 0.0f, 1.0f);

                    if (fadeAlpha > 0.02f) {
                        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(facingYaw + orbit));
                        matrices.translate(CORNER_OFFSETS[i][0] * remain, y, CORNER_OFFSETS[i][1] * remain);
                        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(spin));
                        matrices.scale(scale, scale, scale);

                        BakedModel matModel = this.itemRenderer.getModel(cornerStack, entity.getWorld(), null, baseSeed + i + 1);
                        // 本体逐渐虚化
                        renderTintedModel(
                                matModel, matrices, vertexConsumers,
                                RenderLayer.getEntityTranslucent(SpriteAtlasTexture.BLOCK_ATLAS_TEXTURE),
                                1.0f, 1.0f, 1.0f, fadeAlpha, OverlayTexture.DEFAULT_UV,
                                1.0f, 1.0f, 1.0f
                        );
                        // 贴合轮廓的亮金光随材料同步淡出
                        renderGoldenAura(matModel, matrices, vertexConsumers, fadeAlpha * 0.90f);
                    }
                } else {
                    matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(facingYaw));
                    float bob = MathHelper.sin(time * 0.08f + i * 1.5f) * 0.025f;
                    float spin = (time * 3.0f + i * 90f) % 360f;

                    matrices.translate(CORNER_OFFSETS[i][0], 0.62 + bob, CORNER_OFFSETS[i][1]);
                    matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(spin));
                    matrices.scale(0.38f, 0.38f, 0.38f);

                    this.itemRenderer.renderItem(
                            cornerStack, ModelTransformationMode.FIXED, light, OverlayTexture.DEFAULT_UV,
                            matrices, vertexConsumers, entity.getWorld(), baseSeed + i + 1
                    );
                }

                matrices.pop();
            }
        }

        renderFormation(entity, tickDelta, matrices, vertexConsumers);
        renderMissingNodeGhosts(entity, tickDelta, matrices, vertexConsumers);
        renderBreakthroughPapers(entity, tickDelta, facingYaw, matrices, vertexConsumers);
        if (preparingBreakthrough && targetBreakRealm >= 3) {
            // 剑心(3阶): 玄紫六剑朝宗；太虚(4阶): 鎏金六剑护法 + 九霄巨剑降世
            boolean isSupreme = targetBreakRealm >= 4;
            float cr = isSupreme ? 1.00f : 0.78f;
            float cg = isSupreme ? 0.85f : 0.38f;
            float cb = isSupreme ? 0.22f : 1.00f;
            renderCirclingBreakthroughSwords(entity, prepT, time, cr, cg, cb, matrices, vertexConsumers);
            if (isSupreme) {
                renderSkyDescentSword(entity, prepT, facingYaw, matrices, vertexConsumers);
            }
        }
    }


    private void renderMissingNodeGhosts(SwordAltarBlockEntity entity, float tickDelta,
                                         MatrixStack matrices, VertexConsumerProvider vertexConsumers) {
        if (!entity.isShowingGuide()) {
            return;
        }
        World world = entity.getWorld();
        if (world == null) {
            return;
        }

        int guideTier = entity.getGuideTier();
        BlockPos altarPos = entity.getPos();
        float time = world.getTime() + tickDelta;
        float alpha = 0.38f + 0.16f * MathHelper.sin(time * 0.14f);

        // 1阶内圈：聚灵阵眼 (青色)
        BlockState innerState = ModBlocks.SPIRIT_ARRAY_NODE.getDefaultState();
        for (int[] offset : FormationHelper.INNER_OFFSETS) {
            BlockPos base = altarPos.add(offset[0], 0, offset[1]);
            if (FormationHelper.findInnerNodePos(world, base) == null) {
                renderGhostAtOffset(innerState, offset[0], offset[1], matrices, vertexConsumers, alpha, 0.45f, 0.95f, 1.0f);
            }
        }

        // 2阶中圈：灵玉阵眼 (亮青金)
        if (guideTier >= 2) {
            BlockState middleState = ModBlocks.PROFOUND_ARRAY_NODE.getDefaultState();
            for (int[] offset : FormationHelper.MIDDLE_OFFSETS) {
                BlockPos base = altarPos.add(offset[0], 0, offset[1]);
                if (FormationHelper.findMiddleNodePos(world, base) == null) {
                    renderGhostAtOffset(middleState, offset[0], offset[1], matrices, vertexConsumers, alpha, 0.55f, 0.95f, 0.85f);
                }
            }
        }

        // 3阶外圈：玄灵阵枢 (紫金色)
        if (guideTier >= 3) {
            BlockState outerState = ModBlocks.SUPREME_ARRAY_NODE.getDefaultState();
            for (int[] offset : FormationHelper.OUTER_OFFSETS) {
                BlockPos base = altarPos.add(offset[0], 0, offset[1]);
                if (FormationHelper.findOuterNodePos(world, base) == null) {
                    renderGhostAtOffset(outerState, offset[0], offset[1], matrices, vertexConsumers, alpha, 0.90f, 0.55f, 1.00f);
                }
            }
        }
    }

    private void renderGhostAtOffset(BlockState ghostState, int dx, int dz,
                                     MatrixStack matrices, VertexConsumerProvider vertexConsumers,
                                     float alpha, float r, float g, float b) {
        matrices.push();
        matrices.translate(dx + 0.05, 0.05, dz + 0.05);
        matrices.scale(0.90f, 0.90f, 0.90f);

        BakedModel model = this.blockRenderManager.getModel(ghostState);
        VertexConsumer vc = vertexConsumers.getBuffer(
                RenderLayer.getEntityTranslucent(SpriteAtlasTexture.BLOCK_ATLAS_TEXTURE, false)
        );
        Random random = Random.create();
        int light = LightmapTextureManager.MAX_LIGHT_COORDINATE;
        MatrixStack.Entry entry = matrices.peek();

        for (Direction dir : Direction.values()) {
            random.setSeed(42L);
            for (BakedQuad quad : model.getQuads(ghostState, dir, random)) {
                vc.quad(entry, quad, r, g, b, alpha, light, OverlayTexture.DEFAULT_UV);
            }
        }
        random.setSeed(42L);
        for (BakedQuad quad : model.getQuads(ghostState, null, random)) {
            vc.quad(entry, quad, r, g, b, alpha, light, OverlayTexture.DEFAULT_UV);
        }

        matrices.pop();
    }

    private void renderFormation(SwordAltarBlockEntity entity, float tickDelta,
                                 MatrixStack matrices, VertexConsumerProvider vertexConsumers) {
        float innerT = entity.getInnerAnim(tickDelta);
        float middleT = entity.getMiddleAnim(tickDelta);
        float outerT = entity.getOuterAnim(tickDelta);
        if (innerT <= 0.001f && middleT <= 0.001f && outerT <= 0.001f) {
            return;
        }

        World world = entity.getWorld();
        float time = world != null ? (world.getTime() + tickDelta) : 0f;
        // 提高法阵基准透明度与线宽，保证在 Iris 光影色调映射与强日照下依旧清晰通透
        float pulseAlpha = 210f + 35f * MathHelper.sin(time * 0.05f);
        VertexConsumer vc = vertexConsumers.getBuffer(RenderLayer.getEntityTranslucentEmissive(FORMATION_WHITE_TEX));

        // === 一阶：四象阵纹（1道亮环 + 4段断弧 + 4枚向心剑锋纹） ===
        if (innerT > 0.001f) {
            float ease = 1.0f - (1.0f - innerT) * (1.0f - innerT);
            float scale = 0.60f + 0.40f * ease;
            int alpha = MathHelper.clamp((int) (pulseAlpha * ease), 1, 255);

            matrices.push();
            matrices.translate(0.5, 0.018, 0.5);
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees((time * 0.30f + (1.0f - ease) * 35f) % 360f));
            matrices.scale(scale, 1.0f, scale);

            drawRing(matrices.peek(), vc, 2.50f, 2.60f, 56, 130, 240, 255, alpha);
            // 4 段留白断弧 + 4 枚指向剑心的剑锋符纹
            for (int i = 0; i < 4; i++) {
                float baseA = i * MathHelper.HALF_PI + MathHelper.PI / 4f;
                drawArc(matrices.peek(), vc, 1.83f, 1.92f, baseA - 0.38f, baseA + 0.38f, 10, 165, 248, 255, (int) (alpha * 0.92f));
                drawSwordGlyph(matrices.peek(), vc, 2.28f, baseA, 0.25f, 195, 252, 255, alpha);
            }
            matrices.pop();
        }

        // === 二阶：八卦阵纹（8组阴阳三爻卦象 + 断续外弧） ===
        if (middleT > 0.001f) {
            float ease = 1.0f - (1.0f - middleT) * (1.0f - middleT);
            float scale = 0.60f + 0.40f * ease;
            int alpha = MathHelper.clamp((int) (pulseAlpha * ease * 0.95f), 1, 255);

            matrices.push();
            matrices.translate(0.5, 0.024, 0.5);
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees((-time * 0.22f - (1.0f - ease) * 35f) % 360f));
            matrices.scale(scale, 1.0f, scale);

            drawRing(matrices.peek(), vc, 3.30f, 3.40f, 64, 165, 245, 255, (int) (alpha * 0.92f));
            // 八卦八方位阴阳爻符纹（每卦三道实/断短横）
            drawBaguaSymbols(matrices.peek(), vc, 2.86f, 200, 248, 255, alpha);
            matrices.pop();
        }

        // === 三阶：周天剑纹（12段周天断弧 + 8枚外围剑锋纹） ===
        if (outerT > 0.001f) {
            float ease = 1.0f - (1.0f - outerT) * (1.0f - outerT);
            float scale = 0.60f + 0.40f * ease;
            int alpha = MathHelper.clamp((int) (pulseAlpha * ease * 0.92f), 1, 255);

            matrices.push();
            matrices.translate(0.5, 0.030, 0.5);
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees((time * 0.16f + (1.0f - ease) * 35f) % 360f));
            matrices.scale(scale, 1.0f, scale);

            // 12 段留白周天断弧替代死板整圈
            for (int i = 0; i < 12; i++) {
                float a = i * (MathHelper.TAU / 12f);
                drawArc(matrices.peek(), vc, 5.28f, 5.39f, a - 0.17f, a + 0.17f, 6, 205, 235, 255, alpha);
            }
            for (int i = 0; i < 8; i++) {
                float a = i * (MathHelper.TAU / 8f);
                drawSwordGlyph(matrices.peek(), vc, 4.95f, a, 0.34f, 225, 248, 255, alpha);
            }
            matrices.pop();
        }

        float swordGate = entity.getSwordActiveAnim(entity.getWorld() != null ? 0f : 0f); // 建议直接把 tickDelta 传进来
        // === 阵中随机凝结的幽灵小剑（1/2/3阶 -> 2/4/6把，剑种随等级提升） ===
        renderPhantomSwords(entity, tickDelta, time, innerT, middleT, outerT, matrices, vertexConsumers);
    }

    private void renderPhantomSwords(SwordAltarBlockEntity entity, float tickDelta, float time,
                                     float innerT, float middleT, float outerT,
                                     MatrixStack matrices, VertexConsumerProvider vertexConsumers) {
        float swordGate = entity.getSwordActiveAnim(tickDelta);
        if (swordGate <= 0.01f) {
            return;
        }
        int tier = 0;
        int maxSwords = 0;
        float maxRadius = 2.3f;
        float tierFade = innerT;

        if (outerT > 0.01f) {
            tier = 3;
            maxSwords = 6;
            maxRadius = 4.8f;
            tierFade = Math.max(innerT, outerT);
        } else if (middleT > 0.01f) {
            tier = 2;
            maxSwords = 4;
            maxRadius = 3.1f;
            tierFade = Math.max(innerT, middleT);
        } else if (innerT > 0.01f) {
            tier = 1;
            maxSwords = 2;
            maxRadius = 2.3f;
        }
        if (tier == 0) {
            return;
        }

        VertexConsumer vc = vertexConsumers.getBuffer(
                RenderLayer.getEntityTranslucent(SpriteAtlasTexture.BLOCK_ATLAS_TEXTURE, false)
        );
        int baseSeed = (int) entity.getPos().asLong();
        float cycleLength = 100.0f; // 5秒一轮，留出22%空档期保持稀疏清幽
        Random random = Random.create();
        int light = LightmapTextureManager.MAX_LIGHT_COORDINATE;

        for (int i = 0; i < maxSwords; i++) {
            float slotGate = i < 2 ? innerT : (i < 4 ? middleT : outerT);
            if (slotGate <= 0.02f) {
                continue;
            }

            float shiftedTime = time + i * 29.0f;
            long cycle = (long) Math.floor(shiftedTime / cycleLength);
            float rawLife = (shiftedTime % cycleLength) / cycleLength;
            if (rawLife > 0.78f) {
                continue;
            }
            float life = rawLife / 0.78f;

            float alpha = MathHelper.sin(life * MathHelper.PI) * 0.58f * Math.min(1.0f, slotGate * tierFade) * swordGate;
            if (alpha <= 0.02f) {
                continue;
            }

            long h = baseSeed * 341873128712L + i * 132897987541L + cycle * 9123674321L;
            h ^= (h >>> 30);
            h *= 0xbf58476d1ce4e5b9L;
            h ^= (h >>> 27);
            h *= 0x94d049bb133111ebL;
            h ^= (h >>> 31);

            float uAngle = ((h) & 0xFFFF) / 65535.0f;
            float uDist = ((h >>> 16) & 0xFFFF) / 65535.0f;
            float uHeight = ((h >>> 32) & 0xFFFF) / 65535.0f;
            float uTilt = ((h >>> 48) & 0xFFFF) / 65535.0f;
            int swordPick = (int) ((h >>> 24) & 0xFF);

            ItemStack chosenStack = pickGhostSword(entity, tier, swordPick);
            BakedModel swordModel = this.itemRenderer.getModel(chosenStack, entity.getWorld(), null, 0);

            float angle = uAngle * MathHelper.TAU;
            float dist = MathHelper.lerp(uDist, 1.0f, maxRadius);
            float x = MathHelper.cos(angle) * dist;
            float z = MathHelper.sin(angle) * dist;
            float y = MathHelper.lerp(uHeight, 0.48f, 1.25f) + life * 0.28f;
            float tilt = MathHelper.lerp(uTilt, 6f, 18f);
            float ghostScale = 0.42f;

            matrices.push();
            matrices.translate(0.5 + x, y, 0.5 + z);
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-angle * MathHelper.DEGREES_PER_RADIAN + 90f));
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(tilt));
            matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(-135f));
            matrices.scale(ghostScale, ghostScale, ghostScale);
            matrices.translate(-0.5f, -0.5f, -0.5f);

            MatrixStack.Entry entry = matrices.peek();
            for (Direction dir : Direction.values()) {
                random.setSeed(42L);
                for (BakedQuad quad : swordModel.getQuads(null, dir, random)) {
                    vc.quad(entry, quad, 0.40f, 0.88f, 1.00f, alpha, light, OverlayTexture.DEFAULT_UV);
                }
            }
            random.setSeed(42L);
            for (BakedQuad quad : swordModel.getQuads(null, null, random)) {
                vc.quad(entry, quad, 0.40f, 0.88f, 1.00f, alpha, light, OverlayTexture.DEFAULT_UV);
            }

            matrices.pop();
        }
    }

    private static ItemStack pickGhostSword(SwordAltarBlockEntity entity, int tier, int pick) {
        // 25% 概率混入坛上本命剑本身，其余按阵法阶位从对应剑池抽取
        if (entity.hasSword() && pick % 4 == 0) {
            return entity.getStoredSword();
        }
        ItemStack[] pool = switch (tier) {
            case 1 -> TIER1_SWORDS;
            case 2 -> TIER2_SWORDS;
            default -> TIER3_SWORDS;
        };
        return pool[Math.floorMod(pick, pool.length)];
    }

    /**
     * 八卦三爻符号（0=阴爻两短横, 1=阳爻一长横）
     */
    private static void drawBaguaSymbols(MatrixStack.Entry entry, VertexConsumer vc,
                                         float baseRadius, int r, int g, int b, int a) {
        int[] trigrams = {0b111, 0b011, 0b101, 0b001, 0b110, 0b010, 0b100, 0b000};
        for (int i = 0; i < 8; i++) {
            float angle = i * (MathHelper.TAU / 8f);
            float cos = MathHelper.cos(angle), sin = MathHelper.sin(angle);
            // 切线方向
            float tx = -sin, tz = cos;

            int pattern = trigrams[i];
            for (int yao = 0; yao < 3; yao++) {
                float rad = baseRadius + yao * 0.11f;
                float cx = cos * rad, cz = sin * rad;
                boolean isYang = ((pattern >> yao) & 1) == 1;

                if (isYang) {
                    drawBar(entry, vc, cx - tx * 0.25f, cz - tz * 0.25f, cx + tx * 0.25f, cz + tz * 0.25f, 0.036f, r, g, b, a);
                } else {
                    drawBar(entry, vc, cx - tx * 0.25f, cz - tz * 0.25f, cx - tx * 0.05f, cz - tz * 0.05f, 0.036f, r, g, b, a);
                    drawBar(entry, vc, cx + tx * 0.05f, cz + tz * 0.05f, cx + tx * 0.25f, cz + tz * 0.25f, 0.036f, r, g, b, a);
                }
            }
        }
    }

    /**
     * 指向圆心的小型剑锋纹（长窄尖菱 + 剑格）
     */
    private static void drawSwordGlyph(MatrixStack.Entry entry, VertexConsumer vc,
                                       float radius, float angle, float length,
                                       int r, int g, int b, int a) {
        float cos = MathHelper.cos(angle), sin = MathHelper.sin(angle);
        float tx = -sin, tz = cos;

        // 剑身（朝向圆心）
        float outerR = radius;
        float innerR = radius - length;
        drawBar(entry, vc, cos * outerR, sin * outerR, cos * innerR, sin * innerR, 0.034f, r, g, b, a);
        // 剑格小横
        float guardR = radius - length * 0.30f;
        float gx = cos * guardR, gz = sin * guardR;
        drawBar(entry, vc, gx - tx * 0.11f, gz - tz * 0.11f, gx + tx * 0.11f, gz + tz * 0.11f, 0.026f, r, g, b, a);
    }

    private static void drawBar(MatrixStack.Entry entry, VertexConsumer vc,
                                float x0, float z0, float x1, float z1, float halfWidth,
                                int r, int g, int b, int a) {
        int light = LightmapTextureManager.MAX_LIGHT_COORDINATE;
        float dx = x1 - x0, dz = z1 - z0;
        float len = MathHelper.sqrt(dx * dx + dz * dz);
        if (len < 0.0001f) return;
        float nx = (-dz / len) * halfWidth;
        float nz = (dx / len) * halfWidth;

        vc.vertex(entry, x0 - nx, 0f, z0 - nz).color(r, g, b, a).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, 0f, 1f, 0f);
        vc.vertex(entry, x0 + nx, 0f, z0 + nz).color(r, g, b, a).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, 0f, 1f, 0f);
        vc.vertex(entry, x1 + nx, 0f, z1 + nz).color(r, g, b, a).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, 0f, 1f, 0f);
        vc.vertex(entry, x1 - nx, 0f, z1 - nz).color(r, g, b, a).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, 0f, 1f, 0f);
    }

    private static void drawArc(MatrixStack.Entry entry, VertexConsumer vc,
                                float innerR, float outerR, float startAngle, float endAngle, int segments,
                                int r, int g, int b, int a) {
        int light = LightmapTextureManager.MAX_LIGHT_COORDINATE;
        for (int i = 0; i < segments; i++) {
            float a0 = MathHelper.lerp((float) i / segments, startAngle, endAngle);
            float a1 = MathHelper.lerp((float) (i + 1) / segments, startAngle, endAngle);
            float c0 = MathHelper.cos(a0), s0 = MathHelper.sin(a0);
            float c1 = MathHelper.cos(a1), s1 = MathHelper.sin(a1);

            vc.vertex(entry, c0 * innerR, 0f, s0 * innerR).color(r, g, b, a).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, 0f, 1f, 0f);
            vc.vertex(entry, c0 * outerR, 0f, s0 * outerR).color(r, g, b, a).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, 0f, 1f, 0f);
            vc.vertex(entry, c1 * outerR, 0f, s1 * outerR).color(r, g, b, a).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, 0f, 1f, 0f);
            vc.vertex(entry, c1 * innerR, 0f, s1 * innerR).color(r, g, b, a).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, 0f, 1f, 0f);
        }
    }

    private static void drawRing(MatrixStack.Entry entry, VertexConsumer vc,
                                 float innerR, float outerR, int segments,
                                 int r, int g, int b, int a) {
        drawArc(entry, vc, innerR, outerR, 0f, MathHelper.TAU, segments, r, g, b, a);
    }

    private void renderBreakthroughPapers(SwordAltarBlockEntity entity, float tickDelta, float facingYaw,
                                          MatrixStack matrices, VertexConsumerProvider vertexConsumers) {
        if (!entity.hasPendingBreakthrough()) {
            return;
        }
        BreakthroughClientHandler.trackAltar(entity.getPos());

        List<String> pending = entity.getPendingArts();
        World world = entity.getWorld();
        float time = world != null ? (world.getTime() + tickDelta) : 0f;
        float revealT = entity.getPaperRevealProgress(tickDelta);
        float revealEase = 1.0f - (1.0f - revealT) * (1.0f - revealT) * (1.0f - revealT); // 柔和飞散展开
        if (revealEase <= 0.02f) {
            return;
        }

        int maxLight = LightmapTextureManager.MAX_LIGHT_COORDINATE;

        // 第一遍（写入深度）：古宣纸道符牌主体 + 玉轴金框朱砂印（使用 RenderLayer.getText 确保写入深度缓冲，防止后方水体/传送门反超遮挡）
        VertexConsumer paperVc = vertexConsumers.getBuffer(RenderLayer.getText(FORMATION_WHITE_TEX));
        for (int i = 0; i < pending.size() && i < 3; i++) {
            SwordArt art = SwordArt.byId(pending.get(i));
            if (art == null) continue;

            boolean hovered = BreakthroughClientHandler.isHovered(entity.getPos(), i);
            float scale = (hovered ? 1.16f : 1.0f) * MathHelper.lerp(revealEase, 0.15f, 1.0f);
            float bob = 0.04f * MathHelper.sin(time * 0.08f + i * 1.8f);
            float swayZ = 2.5f * MathHelper.sin(time * 0.05f + i * 2.1f);
            float swayX = 2.0f * MathHelper.cos(time * 0.04f + i * 1.3f);

            // 从剑心位置 (0, 0.85, 0) 飞向各自的悬空弧位
            float px = MathHelper.lerp(revealEase, 0f, BreakthroughPaperLayout.LOCAL_OFFSETS[i][0]);
            float py = MathHelper.lerp(revealEase, 0.85f, BreakthroughPaperLayout.LOCAL_OFFSETS[i][1]) + bob;
            float pz = MathHelper.lerp(revealEase, 0f, BreakthroughPaperLayout.LOCAL_OFFSETS[i][2]);

            matrices.push();
            matrices.translate(0.5, 0.0, 0.5);
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(facingYaw));
            matrices.translate(px, py, pz);
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(BreakthroughPaperLayout.LOCAL_YAWS[i]));
            matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(swayZ));
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(swayX));
            matrices.scale(scale, scale, scale);

            // 竖版古宣纸道符牌尺寸（宽 0.44, 高 0.56）
            float hw = 0.22f, hh = 0.28f;
            MatrixStack.Entry cardEntry = matrices.peek();

            // 1. 古宣纸牌身（暖金宣纸质感，悬停更加明亮温润）
            int paperR = hovered ? 255 : 244;
            int paperG = hovered ? 246 : 230;
            int paperB = hovered ? 202 : 182;
            int paperA = (int) ((hovered ? 236 : 196) * revealEase);
            drawDepthDoubleSidedRect(cardEntry, paperVc, hw, hh, 0.003f, 0f, 0f,
                    paperR, paperG, paperB, paperA);

            // 2. 顶部朱砂 / 玉轴横杆 + 底部装饰金线 + 左右古金边框
            boolean highlightRod = hovered
                    || art.getRarity() == SwordArt.ArtRarity.MYSTIC
                    || art.getRarity() == SwordArt.ArtRarity.IMMORTAL;
            int rodR = highlightRod ? 205 : 212;
            int rodG = highlightRod ? 64 : 168;
            int rodB = highlightRod ? 42 : 76;
            int rodA = (int) (225 * revealEase);

            // 顶部横玉轴及两端小金轴头
            drawDepthDoubleSidedRect(cardEntry, paperVc, hw + 0.045f, 0.015f, 0.006f, 0f, hh + 0.006f,
                    rodR, rodG, rodB, rodA);
            drawDepthDoubleSidedRect(cardEntry, paperVc, 0.011f, 0.019f, 0.007f, -hw - 0.048f, hh + 0.006f,
                    228, 188, 96, rodA);
            drawDepthDoubleSidedRect(cardEntry, paperVc, 0.011f, 0.019f, 0.007f, hw + 0.048f, hh + 0.006f,
                    228, 188, 96, rodA);

            // 底部金线轴
            drawDepthDoubleSidedRect(cardEntry, paperVc, hw + 0.026f, 0.009f, 0.006f, 0f, -hh - 0.004f,
                    222, 182, 92, rodA);

            // 左右古金框线
            int sideA = (int) (180 * revealEase);
            drawDepthDoubleSidedRect(cardEntry, paperVc, 0.006f, hh - 0.004f, 0.006f, -hw + 0.014f, 0f,
                    215, 174, 86, sideA);
            drawDepthDoubleSidedRect(cardEntry, paperVc, 0.006f, hh - 0.004f, 0.006f, hw - 0.014f, 0f,
                    215, 174, 86, sideA);

            // 上方居中朱砂小印框（点缀修仙箓印感）
            drawDepthDoubleSidedRect(cardEntry, paperVc, 0.056f, 0.004f, 0.006f, 0f, hh - 0.050f,
                    192, 58, 38, (int) (165 * revealEase));

            matrices.pop();
        }

        // 第二遍：外层虚幻暖金/品阶仙光晕（纯发光层紧随牌身之后绘制，仅环绕牌缘外侧透出）
        VertexConsumer auraVc = vertexConsumers.getBuffer(RenderLayer.getEntityTranslucent(FORMATION_WHITE_TEX, false));
        for (int i = 0; i < pending.size() && i < 3; i++) {
            SwordArt art = SwordArt.byId(pending.get(i));
            if (art == null) continue;

            boolean hovered = BreakthroughClientHandler.isHovered(entity.getPos(), i);
            float scale = (hovered ? 1.16f : 1.0f) * MathHelper.lerp(revealEase, 0.15f, 1.0f);
            float bob = 0.04f * MathHelper.sin(time * 0.08f + i * 1.8f);
            float swayZ = 2.5f * MathHelper.sin(time * 0.05f + i * 2.1f);
            float swayX = 2.0f * MathHelper.cos(time * 0.04f + i * 1.3f);

            float px = MathHelper.lerp(revealEase, 0f, BreakthroughPaperLayout.LOCAL_OFFSETS[i][0]);
            float py = MathHelper.lerp(revealEase, 0.85f, BreakthroughPaperLayout.LOCAL_OFFSETS[i][1]) + bob;
            float pz = MathHelper.lerp(revealEase, 0f, BreakthroughPaperLayout.LOCAL_OFFSETS[i][2]);

            matrices.push();
            matrices.translate(0.5, 0.0, 0.5);
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(facingYaw));
            matrices.translate(px, py, pz);
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(BreakthroughPaperLayout.LOCAL_YAWS[i]));
            matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(swayZ));
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(swayX));
            matrices.scale(scale, scale, scale);

            float hw = 0.22f, hh = 0.28f;
            int[] auraRgb = getRarityAuraRgb(art.getRarity());
            int auraAlpha = (int) ((hovered ? 105 : 46) * revealEase);
            int auraR = hovered ? 255 : auraRgb[0];
            int auraG = hovered ? 218 : auraRgb[1];
            int auraB = hovered ? 105 : auraRgb[2];
            drawDoubleSidedRect(matrices.peek(), auraVc, hw + 0.036f, hh + 0.036f, 0.001f, 0f, 0f,
                    auraR, auraG, auraB, auraAlpha);

            matrices.pop();
        }

        // 第三遍：绘制道符牌正反面 3 行墨褐 / 朱砂仙侠书法文字
        if (revealEase > 0.35f) {
            int textAlpha = MathHelper.clamp((int) (((revealEase - 0.35f) / 0.65f) * 255f), 8, 255);
            for (int i = 0; i < pending.size() && i < 3; i++) {
                SwordArt art = SwordArt.byId(pending.get(i));
                if (art == null) continue;

                boolean hovered = BreakthroughClientHandler.isHovered(entity.getPos(), i);
                float scale = (hovered ? 1.16f : 1.0f) * MathHelper.lerp(revealEase, 0.15f, 1.0f);
                float bob = 0.04f * MathHelper.sin(time * 0.08f + i * 1.8f);
                float swayZ = 2.5f * MathHelper.sin(time * 0.05f + i * 2.1f);
                float swayX = 2.0f * MathHelper.cos(time * 0.04f + i * 1.3f);

                float px = MathHelper.lerp(revealEase, 0f, BreakthroughPaperLayout.LOCAL_OFFSETS[i][0]);
                float py = MathHelper.lerp(revealEase, 0.85f, BreakthroughPaperLayout.LOCAL_OFFSETS[i][1]) + bob;
                float pz = MathHelper.lerp(revealEase, 0f, BreakthroughPaperLayout.LOCAL_OFFSETS[i][2]);

                matrices.push();
                matrices.translate(0.5, 0.0, 0.5);
                matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(facingYaw));
                matrices.translate(px, py, pz);
                matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(BreakthroughPaperLayout.LOCAL_YAWS[i]));
                matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(swayZ));
                matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(swayX));
                matrices.scale(scale, scale, scale);

                String rarityLine = "【" + art.getRarity().getLabel() + "】";
                String nameLine = art.getDisplayName();
                String catLine = art.getCategory().getDisplayName();

                int rarityColor = (textAlpha << 24) | (hovered ? 0x8E2214 : 0x7A2416);
                int nameColor = (textAlpha << 24) | (hovered ? 0x7A1C10 : 0x2B1906);
                int catColor = (textAlpha << 24) | (hovered ? 0x9C2B1A : 0x6A4816);

                drawTalismanText(matrices, vertexConsumers, rarityLine, nameLine, catLine, rarityColor, nameColor, catColor, true, maxLight);
                drawTalismanText(matrices, vertexConsumers, rarityLine, nameLine, catLine, rarityColor, nameColor, catColor, false, maxLight);
                matrices.pop();
            }
        }
    }

    private static int[] getRarityAuraRgb(SwordArt.ArtRarity rarity) {
        return switch (rarity) {
            case MORTAL -> new int[]{185, 225, 240};
            case SPIRIT -> new int[]{75, 225, 255};
            case MYSTIC -> new int[]{215, 130, 255};
            case IMMORTAL -> new int[]{255, 210, 75};
        };
    }

    private void drawTalismanText(MatrixStack matrices, VertexConsumerProvider vertexConsumers,
                                  String rarityLine, String nameLine, String catLine,
                                  int rarityColor, int nameColor, int catColor,
                                  boolean front, int light) {
        matrices.push();
        if (front) {
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(180f));
        }
        matrices.translate(0.0, 0.0, 0.012);
        matrices.scale(0.0072f, -0.0072f, 0.0072f);

        this.textRenderer.draw(rarityLine, -this.textRenderer.getWidth(rarityLine) / 2.0f, -18f, rarityColor, false,
                matrices.peek().getPositionMatrix(), vertexConsumers, TextRenderer.TextLayerType.NORMAL, 0, light);
        this.textRenderer.draw(nameLine, -this.textRenderer.getWidth(nameLine) / 2.0f, -4f, nameColor, false,
                matrices.peek().getPositionMatrix(), vertexConsumers, TextRenderer.TextLayerType.NORMAL, 0, light);
        this.textRenderer.draw(catLine, -this.textRenderer.getWidth(catLine) / 2.0f, 12f, catColor, false,
                matrices.peek().getPositionMatrix(), vertexConsumers, TextRenderer.TextLayerType.NORMAL, 0, light);
        matrices.pop();
    }

    private static void drawDepthDoubleSidedRect(MatrixStack.Entry entry, VertexConsumer vc,
                                                 float hw, float hh, float zOffset, float ox, float oy,
                                                 int r, int g, int b, int a) {
        int light = LightmapTextureManager.MAX_LIGHT_COORDINATE;
        // 背面 (+Z, 对应 RenderLayer.getText 的 POSITION_COLOR_TEXTURE_LIGHT 格式)
        vc.vertex(entry, ox - hw, oy - hh,  zOffset).color(r, g, b, a).texture(0f, 1f).light(light);
        vc.vertex(entry, ox + hw, oy - hh,  zOffset).color(r, g, b, a).texture(1f, 1f).light(light);
        vc.vertex(entry, ox + hw, oy + hh,  zOffset).color(r, g, b, a).texture(1f, 0f).light(light);
        vc.vertex(entry, ox - hw, oy + hh,  zOffset).color(r, g, b, a).texture(0f, 0f).light(light);
        // 正面 (-Z)
        vc.vertex(entry, ox - hw, oy + hh, -zOffset).color(r, g, b, a).texture(0f, 0f).light(light);
        vc.vertex(entry, ox + hw, oy + hh, -zOffset).color(r, g, b, a).texture(1f, 0f).light(light);
        vc.vertex(entry, ox + hw, oy - hh, -zOffset).color(r, g, b, a).texture(1f, 1f).light(light);
        vc.vertex(entry, ox - hw, oy - hh, -zOffset).color(r, g, b, a).texture(0f, 1f).light(light);
    }

    private static void drawDoubleSidedRect(MatrixStack.Entry entry, VertexConsumer vc,
                                            float hw, float hh, float zOffset, float ox, float oy,
                                            int r, int g, int b, int a) {
        int light = LightmapTextureManager.MAX_LIGHT_COORDINATE;
        // 背面 (+Z)
        vc.vertex(entry, ox - hw, oy - hh,  zOffset).color(r, g, b, a).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, 0f, 0f, 1f);
        vc.vertex(entry, ox + hw, oy - hh,  zOffset).color(r, g, b, a).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, 0f, 0f, 1f);
        vc.vertex(entry, ox + hw, oy + hh,  zOffset).color(r, g, b, a).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, 0f, 0f, 1f);
        vc.vertex(entry, ox - hw, oy + hh,  zOffset).color(r, g, b, a).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, 0f, 0f, 1f);
        // 正面 (-Z)
        vc.vertex(entry, ox - hw, oy + hh, -zOffset).color(r, g, b, a).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, 0f, 0f, -1f);
        vc.vertex(entry, ox + hw, oy + hh, -zOffset).color(r, g, b, a).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, 0f, 0f, -1f);
        vc.vertex(entry, ox + hw, oy - hh, -zOffset).color(r, g, b, a).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, 0f, 0f, -1f);
        vc.vertex(entry, ox - hw, oy - hh, -zOffset).color(r, g, b, a).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, 0f, 0f, -1f);
    }

    private static void drawDoubleSidedRect(MatrixStack.Entry entry, VertexConsumer vc,
                                            float hw, float hh, float zOffset,
                                            int r, int g, int b, int a) {
        int light = LightmapTextureManager.MAX_LIGHT_COORDINATE;
        // 背面 (+Z)
        vc.vertex(entry, -hw, -hh,  zOffset).color(r, g, b, a).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, 0f, 0f, 1f);
        vc.vertex(entry,  hw, -hh,  zOffset).color(r, g, b, a).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, 0f, 0f, 1f);
        vc.vertex(entry,  hw,  hh,  zOffset).color(r, g, b, a).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, 0f, 0f, 1f);
        vc.vertex(entry, -hw,  hh,  zOffset).color(r, g, b, a).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, 0f, 0f, 1f);
        // 正面 (-Z)
        vc.vertex(entry, -hw,  hh, -zOffset).color(r, g, b, a).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, 0f, 0f, -1f);
        vc.vertex(entry,  hw,  hh, -zOffset).color(r, g, b, a).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, 0f, 0f, -1f);
        vc.vertex(entry,  hw, -hh, -zOffset).color(r, g, b, a).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, 0f, 0f, -1f);
        vc.vertex(entry, -hw, -hh, -zOffset).color(r, g, b, a).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(entry, 0f, 0f, -1f);
    }

    private static void renderTintedModel(BakedModel model, MatrixStack matrices,
                                          VertexConsumerProvider vertexConsumers, RenderLayer layer,
                                          float r, float g, float b, float alpha, int overlay,
                                          float sx, float sy, float sz) {
        if (alpha <= 0.01f) {
            return;
        }
        matrices.push();
        model.getTransformation().getTransformation(ModelTransformationMode.FIXED).apply(false, matrices);
        matrices.scale(sx, sy, sz);
        matrices.translate(-0.5f, -0.5f, -0.5f);

        VertexConsumer vc = vertexConsumers.getBuffer(layer);
        MatrixStack.Entry entry = matrices.peek();
        Random random = Random.create();
        int light = LightmapTextureManager.MAX_LIGHT_COORDINATE;

        for (Direction dir : Direction.values()) {
            random.setSeed(42L);
            for (BakedQuad quad : model.getQuads(null, dir, random)) {
                vc.quad(entry, quad, r, g, b, alpha, light, overlay);
            }
        }
        random.setSeed(42L);
        for (BakedQuad quad : model.getQuads(null, null, random)) {
            vc.quad(entry, quad, r, g, b, alpha, light, overlay);
        }

        matrices.pop();
    }

    private static void renderGoldenAura(BakedModel model, MatrixStack matrices,
                                         VertexConsumerProvider vertexConsumers, float intensity) {
        renderColoredAura(model, matrices, vertexConsumers, 1.00f, 0.86f, 0.22f, intensity);
    }

    private static void renderColoredAura(BakedModel model, MatrixStack matrices,
                                          VertexConsumerProvider vertexConsumers,
                                          float r, float g, float b, float intensity) {
        if (intensity <= 0.02f) {
            return;
        }
        RenderLayer noDepthAura = com.starwings.swordnurture.client.ModRenderLayers.translucentNoDepth(SpriteAtlasTexture.BLOCK_ATLAS_TEXTURE);
        renderTintedModel(
                model, matrices, vertexConsumers,
                noDepthAura,
                r, g, b, MathHelper.clamp(intensity * 0.62f, 0.0f, 0.75f), OverlayTexture.getUv(0.85f, false),
                1.07f, 1.07f, 1.32f
        );
        renderTintedModel(
                model, matrices, vertexConsumers,
                noDepthAura,
                r, g, b, MathHelper.clamp(intensity * 0.45f, 0.0f, 0.58f), OverlayTexture.DEFAULT_UV,
                1.14f, 1.14f, 1.54f
        );
        if (vertexConsumers instanceof VertexConsumerProvider.Immediate immediate) {
            immediate.draw(noDepthAura);
        }
    }

    private void renderCirclingBreakthroughSwords(SwordAltarBlockEntity entity, float prepT, float time,
                                                  float r, float g, float b,
                                                  MatrixStack matrices, VertexConsumerProvider vertexConsumers) {
        ItemStack source = entity.hasSword() ? entity.getStoredSword() : TIER3_SWORDS[3];
        BakedModel swordModel = this.itemRenderer.getModel(source, entity.getWorld(), null, 0);
        float fade = MathHelper.sin(prepT * MathHelper.PI);
        if (fade <= 0.02f) {
            return;
        }

        float radius = MathHelper.lerp(prepT, 2.8f, 1.55f);
        float baseSpin = prepT * prepT * 240f;

        for (int i = 0; i < 6; i++) {
            float angle = (i * MathHelper.TAU / 6f) + baseSpin * MathHelper.RADIANS_PER_DEGREE;
            float x = MathHelper.cos(angle) * radius;
            float z = MathHelper.sin(angle) * radius;
            float y = 0.65f + prepT * 0.55f + 0.08f * MathHelper.sin(time * 0.15f + i);

            matrices.push();
            matrices.translate(0.5 + x, y, 0.5 + z);
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-angle * MathHelper.DEGREES_PER_RADIAN + 90f));
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(22f));
            matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(135f));
            matrices.scale(0.55f, 0.55f, 0.55f);

            renderColoredAura(swordModel, matrices, vertexConsumers, r, g, b, fade * 0.85f);
            matrices.pop();
        }
    }

    /**
     * 太虚(4阶)突破专属：高空凝结 3 倍大小虚幻本命巨剑，剑尖朝下破空从天而降斩落剑坛
     */
    private void renderSkyDescentSword(SwordAltarBlockEntity entity, float prepT, float facingYaw,
                                       MatrixStack matrices, VertexConsumerProvider vertexConsumers) {
        ItemStack source = entity.hasSword() ? entity.getStoredSword() : TIER3_SWORDS[3];
        BakedModel swordModel = this.itemRenderer.getModel(source, entity.getWorld(), null, 0);

        // 0.0~0.18 淡入凝形，0.90~1.00 落地化光消散
        float alpha;
        if (prepT < 0.18f) {
            alpha = prepT / 0.18f;
        } else if (prepT > 0.88f) {
            alpha = Math.max(0f, (1.0f - prepT) / 0.12f);
        } else {
            alpha = 1.0f;
        }
        if (alpha <= 0.02f) {
            return;
        }

        // 前72%从8.5格高空缓缓下压至5.2格；最后28%加速俯冲斩落剑坛(1.65格中心，剑尖刚好刺入剑坛)
        float centerY;
        if (prepT < 0.72f) {
            float t = prepT / 0.72f;
            centerY = MathHelper.lerp(t, 8.5f, 5.2f);
        } else {
            float dive = (prepT - 0.72f) / 0.28f;
            centerY = MathHelper.lerp(dive * dive, 5.2f, 1.65f);
        }

        float giantScale = 3.0f;
        float spin = prepT * 180f;

        matrices.push();
        matrices.translate(0.5, centerY, 0.5);
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(facingYaw + spin));
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(135f)); // 剑尖垂直朝下
        matrices.scale(giantScale, giantScale, giantScale);

        // 虚幻半透明金白剑身本体
        renderTintedModel(
                swordModel, matrices, vertexConsumers,
                RenderLayer.getEntityTranslucent(SpriteAtlasTexture.BLOCK_ATLAS_TEXTURE),
                1.00f, 0.94f, 0.72f, alpha * 0.45f, OverlayTexture.getUv(0.65f, false),
                1.0f, 1.0f, 1.0f
        );
        // 耀眼鎏金剑影外光
        renderColoredAura(swordModel, matrices, vertexConsumers, 1.00f, 0.88f, 0.25f, alpha * 0.90f);

        matrices.pop();
    }
}
package com.starwings.swordnurture.client;

import com.starwings.swordnurture.client.render.ElementVisualHelper;
import com.starwings.swordnurture.network.ElementBurstPayload;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.block.BambooBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.PointedDripstoneBlock;
import net.minecraft.block.enums.BambooLeaves;
import net.minecraft.block.enums.Thickness;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.TexturedRenderLayers;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.block.BlockRenderManager;
import net.minecraft.client.render.item.ItemRenderer;
import net.minecraft.client.render.model.json.ModelTransformationMode;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * 五灵属性叠满爆发专属 3D 原版模型特效渲染器（全程无平面圆环）：
 * <ul>
 *     <li>金灵（万刃破甲）：8 枚金色小剑实模从四周飞刺并钉入敌躯持续 5 秒。</li>
 *     <li>木灵（青藤缚生）：3 股螺旋倾斜生长的原版竹枝与竹叶紧密缠绕束缚敌身 3 秒。</li>
 *     <li>水灵（玄冰冻封）：原版冰块冰牢、八方蓝冰尖刺、顶冠碎晶与环游冰屑冻结敌身 3 秒。</li>
 *     <li>火灵（业火焚爆）：爆心与辐射奔涌的原版 3D 烈焰火舌 + 抛射火焰弹 + 螺旋升腾烈焰粉尘。</li>
 *     <li>土灵（厚土镇岳）：双环滴水石锥岩刺破土 + 飞溅碎岩块 + 剑主周身环绕镶金黑石盾阵 3 秒。</li>
 * </ul>
 */
public class ElementEffectClientRenderer {
    private static final int FULLBRIGHT = LightmapTextureManager.MAX_LIGHT_COORDINATE;

    private static final ItemStack GOLDEN_MINI_SWORD = new ItemStack(Items.GOLDEN_SWORD);
    private static final ItemStack FIRE_CHARGE_STACK = new ItemStack(Items.FIRE_CHARGE);
    private static final ItemStack BLAZE_ROD_STACK = new ItemStack(Items.BLAZE_ROD);
    private static final ItemStack BLAZE_POWDER_STACK = new ItemStack(Items.BLAZE_POWDER);

    private static final BlockState WOOD_BAMBOO_NONE = Blocks.BAMBOO.getDefaultState()
            .with(BambooBlock.AGE, 1)
            .with(BambooBlock.LEAVES, BambooLeaves.NONE);
    private static final BlockState WOOD_BAMBOO_SMALL = Blocks.BAMBOO.getDefaultState()
            .with(BambooBlock.AGE, 1)
            .with(BambooBlock.LEAVES, BambooLeaves.SMALL);
    private static final BlockState WOOD_BAMBOO_LARGE = Blocks.BAMBOO.getDefaultState()
            .with(BambooBlock.AGE, 1)
            .with(BambooBlock.LEAVES, BambooLeaves.LARGE);

    private static final BlockState WATER_ICE_CAGE = Blocks.ICE.getDefaultState();
    private static final BlockState WATER_BLUE_ICE = Blocks.BLUE_ICE.getDefaultState();
    private static final BlockState WATER_PACKED_ICE = Blocks.PACKED_ICE.getDefaultState();

    private static final BlockState EARTH_SPIKE_TIP = Blocks.POINTED_DRIPSTONE.getDefaultState()
            .with(PointedDripstoneBlock.VERTICAL_DIRECTION, Direction.UP)
            .with(PointedDripstoneBlock.THICKNESS, Thickness.TIP);
    private static final BlockState EARTH_SPIKE_FRUSTUM = Blocks.POINTED_DRIPSTONE.getDefaultState()
            .with(PointedDripstoneBlock.VERTICAL_DIRECTION, Direction.UP)
            .with(PointedDripstoneBlock.THICKNESS, Thickness.FRUSTUM);
    private static final BlockState EARTH_DEBRIS_ROCK = Blocks.COBBLED_DEEPSLATE.getDefaultState();
    private static final BlockState EARTH_SHIELD_BLOCK = Blocks.GILDED_BLACKSTONE.getDefaultState();
    private static final BlockState EARTH_SHIELD_BODY = Blocks.POLISHED_BLACKSTONE_BRICKS.getDefaultState();
    private static final BlockState EARTH_SHIELD_GOLD = Blocks.GOLD_BLOCK.getDefaultState();

    private static final List<BurstEffect> ACTIVE = new ArrayList<>();

    public static void register() {
        WorldRenderEvents.LAST.register(ElementEffectClientRenderer::onWorldRenderLast);
    }

    public static void spawnBurst(ElementBurstPayload payload) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.world == null) {
            return;
        }
        float duration = switch (payload.elementId()) {
            case "element_metal" -> 5.0f;
            case "element_wood" -> 3.0f;
            case "element_water" -> 3.0f;
            case "element_fire" -> 0.72f;
            case "element_earth" -> 3.0f;
            default -> 0.8f;
        };

        // 同目标同属性只保留最新一条避免叠影杂乱
        if ("element_metal".equals(payload.elementId())
                || "element_wood".equals(payload.elementId())
                || "element_water".equals(payload.elementId())) {
            ACTIVE.removeIf(b -> b.elementId.equals(payload.elementId()) && b.targetEntityId == payload.targetEntityId());
        }

        ACTIVE.add(new BurstEffect(
                payload.elementId(),
                payload.targetEntityId(),
                payload.x(),
                payload.y(),
                payload.z(),
                payload.attackerEntityId(),
                duration
        ));
    }

    private static void onWorldRenderLast(WorldRenderContext context) {
        if (ACTIVE.isEmpty()) {
            return;
        }
        float frameTicks = context.tickCounter().getLastFrameDuration();
        float deltaSec = MathHelper.clamp(frameTicks * 0.05f, 0.0f, 0.1f);

        MinecraftClient client = MinecraftClient.getInstance();
        if (client.world == null) {
            ACTIVE.clear();
            return;
        }

        Iterator<BurstEffect> it = ACTIVE.iterator();
        while (it.hasNext()) {
            BurstEffect b = it.next();
            b.ageSec += deltaSec;
            if (b.ageSec >= b.durationSec) {
                it.remove();
            }
        }
        if (ACTIVE.isEmpty()) {
            return;
        }

        MatrixStack matrices = context.matrixStack();
        VertexConsumerProvider consumers = context.consumers();
        if (matrices == null || consumers == null) {
            return;
        }

        Camera camera = context.camera();
        Vec3d camPos = camera.getPos();
        float tickDelta = context.tickCounter().getTickDelta(false);
        ItemRenderer itemRenderer = client.getItemRenderer();
        BlockRenderManager blockRenderer = client.getBlockRenderManager();

        for (BurstEffect effect : ACTIVE) {
            switch (effect.elementId) {
                case "element_metal" -> renderMetalImpaledSwords(client, itemRenderer, effect, tickDelta, camPos, matrices, consumers);
                case "element_wood" -> renderWoodBambooVines(client, blockRenderer, effect, tickDelta, camPos, matrices, consumers);
                case "element_water" -> renderWaterIceCrystal(client, blockRenderer, effect, tickDelta, camPos, matrices, consumers);
                case "element_fire" -> renderFireBurst(client, itemRenderer, effect, camPos, matrices, consumers);
                case "element_earth" -> renderEarthSpikesAndShield(client, blockRenderer, effect, tickDelta, camPos, matrices, consumers);
            }
        }

        if (consumers instanceof VertexConsumerProvider.Immediate immediate) {
            immediate.draw(TexturedRenderLayers.getEntityCutout());
            immediate.draw(TexturedRenderLayers.getEntityTranslucentCull());
            immediate.draw(TexturedRenderLayers.getItemEntityTranslucentCull());
            immediate.draw();
        }
    }

    /**
     * 金灵·「万刃破甲」：8 枚金色小剑从四面八方凌厉飞刺并斜插钉入敌躯。
     */
    private static void renderMetalImpaledSwords(
            MinecraftClient client,
            ItemRenderer itemRenderer,
            BurstEffect effect,
            float tickDelta,
            Vec3d camPos,
            MatrixStack matrices,
            VertexConsumerProvider consumers
    ) {
        Entity target = client.world.getEntityById(effect.targetEntityId);
        if (target == null || !target.isAlive()) {
            return;
        }

        Vec3d targetPos = getLerpedEntityPos(target, tickDelta);
        double relX = targetPos.x - camPos.x;
        double relY = targetPos.y - camPos.y;
        double relZ = targetPos.z - camPos.z;
        if (relX * relX + relY * relY + relZ * relZ > 64.0 * 64.0) {
            return;
        }

        float fade = effect.ageSec > effect.durationSec - 0.35f
                ? MathHelper.clamp((effect.durationSec - effect.ageSec) / 0.35f, 0.0f, 1.0f)
                : 1.0f;
        float stabProgress = MathHelper.clamp(effect.ageSec / 0.12f, 0.0f, 1.0f);
        float stabEase = 1.0f - (1.0f - stabProgress) * (1.0f - stabProgress);
        float impactShake = (effect.ageSec >= 0.10f && effect.ageSec < 0.28f)
                ? MathHelper.sin((effect.ageSec - 0.10f) * 78.0f) * (1.0f - (effect.ageSec - 0.10f) / 0.18f) * 8.5f
                : 0.0f;

        float bodyH = Math.max(0.9f, target.getHeight());
        float halfW = Math.max(0.32f, target.getWidth() * 0.45f);
        float swordScale = 0.54f * fade;

        float[] heightFracs = {0.28f, 0.48f, 0.68f, 0.80f, 0.36f, 0.56f, 0.74f, 0.42f};
        float[] tiltPitches = {-24.0f, 16.0f, -30.0f, -20.0f, 22.0f, -26.0f, -14.0f, 18.0f};
        for (int i = 0; i < 8; i++) {
            float angle = i * (MathHelper.TAU / 8.0f) + 0.25f + (i % 2) * 0.14f;
            float outDist = MathHelper.lerp(stabEase, halfW + 1.15f, halfW + 0.09f);
            double sx = MathHelper.cos(angle) * outDist;
            double sz = MathHelper.sin(angle) * outDist;
            double sy = bodyH * heightFracs[i];

            matrices.push();
            matrices.translate(relX + sx, relY + sy, relZ + sz);
            // ModelTransformationMode.FIXED 默认剑尖朝 (-X,+Y)=135°，绕 Y 转 -angle+180° 使局部 +X 对准敌身中心，再绕 Z 转 -135°+pitch
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-angle * MathHelper.DEGREES_PER_RADIAN + 180.0f));
            matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(tiltPitches[i] + impactShake - 135.0f));
            matrices.scale(swordScale, swordScale, swordScale);

            itemRenderer.renderItem(
                    GOLDEN_MINI_SWORD,
                    ModelTransformationMode.FIXED,
                    FULLBRIGHT,
                    OverlayTexture.DEFAULT_UV,
                    matrices,
                    consumers,
                    client.world,
                    effect.targetEntityId + i
            );
            ElementVisualHelper.renderColoredModelAura(
                    itemRenderer.getModel(GOLDEN_MINI_SWORD, client.world, null, i),
                    ModelTransformationMode.FIXED,
                    false,
                    matrices,
                    consumers,
                    1.00f, 0.86f, 0.22f,
                    0.80f * fade
            );
            matrices.pop();
        }
    }

    /**
     * 木灵·「青藤缚生」：使用原版竹子段逐段顺螺旋切线拼接，模拟青翠灵藤破土盘旋缠绕敌身。
     */
    private static void renderWoodBambooVines(
            MinecraftClient client,
            BlockRenderManager blockRenderer,
            BurstEffect effect,
            float tickDelta,
            Vec3d camPos,
            MatrixStack matrices,
            VertexConsumerProvider consumers
    ) {
        Entity target = client.world.getEntityById(effect.targetEntityId);
        if (target == null || !target.isAlive()) {
            return;
        }

        Vec3d targetPos = getLerpedEntityPos(target, tickDelta);
        double relX = targetPos.x - camPos.x;
        double relY = targetPos.y - camPos.y;
        double relZ = targetPos.z - camPos.z;
        if (relX * relX + relY * relY + relZ * relZ > 64.0 * 64.0) {
            return;
        }

        float grow = MathHelper.clamp(effect.ageSec / 0.30f, 0.0f, 1.0f);
        float fade = effect.ageSec > effect.durationSec - 0.35f
                ? MathHelper.clamp((effect.durationSec - effect.ageSec) / 0.35f, 0.0f, 1.0f)
                : 1.0f;
        if (fade <= 0.03f) {
            return;
        }

        float radius = Math.max(0.38f, target.getWidth() * 0.60f);
        float topH = Math.max(0.98f, target.getHeight() * 0.90f);
        float squeeze = 1.0f - 0.05f * MathHelper.sin(effect.ageSec * 4.2f);
        float thickness = 0.62f * fade;

        int strands = 3;
        int steps = 12;
        for (int s = 0; s < strands; s++) {
            float baseAngle = s * (MathHelper.TAU / strands);
            for (int i = 0; i < steps; i++) {
                float segReveal = MathHelper.clamp((grow * steps - i) / 1.4f, 0.0f, 1.0f);
                if (segReveal <= 0.04f) {
                    continue;
                }

                float u0 = (float) i / steps;
                float u1 = MathHelper.lerp(segReveal, u0, (float) (i + 1) / steps);
                float a0 = baseAngle + u0 * MathHelper.TAU * 1.55f;
                float a1 = baseAngle + u1 * MathHelper.TAU * 1.55f;

                float r0 = radius * squeeze * (1.0f - 0.12f * MathHelper.sin(u0 * MathHelper.PI));
                float r1 = radius * squeeze * (1.0f - 0.12f * MathHelper.sin(u1 * MathHelper.PI));

                double x0 = MathHelper.cos(a0) * r0;
                double z0 = MathHelper.sin(a0) * r0;
                double y0 = 0.04 + u0 * topH;

                double x1 = MathHelper.cos(a1) * r1;
                double z1 = MathHelper.sin(a1) * r1;
                double y1 = 0.04 + u1 * topH;

                double dx = x1 - x0;
                double dy = y1 - y0;
                double dz = z1 - z0;
                double segLen = Math.sqrt(dx * dx + dy * dy + dz * dz);
                if (segLen < 1.0e-4) {
                    continue;
                }
                double invLen = 1.0 / segLen;
                double nx = dx * invLen;
                double ny = dy * invLen;
                double nz = dz * invLen;
                double horiz = Math.sqrt(nx * nx + nz * nz);

                float yawRad = (float) Math.atan2(nx, nz);
                float pitchRad = (float) Math.atan2(horiz, ny);

                BlockState state;
                if ((i + s) % 4 == 2) {
                    state = WOOD_BAMBOO_LARGE;
                } else if ((i + s) % 2 == 1) {
                    state = WOOD_BAMBOO_SMALL;
                } else {
                    state = WOOD_BAMBOO_NONE;
                }

                matrices.push();
                matrices.translate(relX + x0, relY + y0, relZ + z0);
                matrices.multiply(RotationAxis.POSITIVE_Y.rotation(yawRad));
                matrices.multiply(RotationAxis.POSITIVE_X.rotation(pitchRad));
                matrices.scale(thickness, (float) segLen * 1.18f, thickness);
                matrices.translate(-0.5f, 0.0f, -0.5f);
                blockRenderer.renderBlockAsEntity(state, matrices, consumers, FULLBRIGHT, OverlayTexture.DEFAULT_UV);
                matrices.pop();
            }
        }
    }

    /**
     * 水灵·「玄冰冻封」：八方蓝冰尖刺 + 半透明原版冰块冰牢 + 晶棱顶冠 + 环游寒霜碎冰。
     */
    private static void renderWaterIceCrystal(
            MinecraftClient client,
            BlockRenderManager blockRenderer,
            BurstEffect effect,
            float tickDelta,
            Vec3d camPos,
            MatrixStack matrices,
            VertexConsumerProvider consumers
    ) {
        Entity target = client.world.getEntityById(effect.targetEntityId);
        if (target == null || !target.isAlive()) {
            return;
        }
        if (effect.ageSec > 0.30f && !target.isFrozen()) {
            effect.ageSec = effect.durationSec;
            return;
        }

        Vec3d targetPos = getLerpedEntityPos(target, tickDelta);
        double relX = targetPos.x - camPos.x;
        double relY = targetPos.y - camPos.y;
        double relZ = targetPos.z - camPos.z;
        if (relX * relX + relY * relY + relZ * relZ > 64.0 * 64.0) {
            return;
        }

        float enter = MathHelper.clamp(effect.ageSec / 0.16f, 0.0f, 1.0f);
        float enterEase = 1.0f - (1.0f - enter) * (1.0f - enter);
        float fade = effect.ageSec > effect.durationSec - 0.35f
                ? MathHelper.clamp((effect.durationSec - effect.ageSec) / 0.35f, 0.0f, 1.0f)
                : 1.0f;
        if (fade <= 0.03f || enterEase <= 0.03f) {
            return;
        }

        float w = Math.max(0.42f, target.getWidth() * 0.65f);
        float h = Math.max(0.95f, target.getHeight() * 1.04f) * enterEase;

        // 1. 四周斜插迸出的 8 根蓝冰/浮冰晶刺
        for (int i = 0; i < 8; i++) {
            float angle = i * (MathHelper.TAU / 8.0f) + 0.20f;
            float dist = w * (i % 2 == 0 ? 0.88f : 1.02f);
            double bx = MathHelper.cos(angle) * dist;
            double bz = MathHelper.sin(angle) * dist;
            float spikeW = (i % 2 == 0 ? 0.22f : 0.17f) * fade;
            float spikeH = (i % 2 == 0 ? 0.68f : 0.48f) * enterEase * fade;

            matrices.push();
            matrices.translate(relX + bx, relY - 0.04, relZ + bz);
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-angle * MathHelper.DEGREES_PER_RADIAN + 90.0f));
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(i % 2 == 0 ? -24.0f : -38.0f));
            matrices.scale(spikeW, spikeH, spikeW);
            matrices.translate(-0.5f, 0.0f, -0.5f);
            blockRenderer.renderBlockAsEntity(
                    i % 2 == 0 ? WATER_BLUE_ICE : WATER_PACKED_ICE,
                    matrices, consumers, FULLBRIGHT, OverlayTexture.DEFAULT_UV
            );
            matrices.pop();
        }

        // 2. 顶部 3 枚斜切菱形冰晶冠
        float crownScale = Math.max(0.10f, w * 0.62f * fade * enterEase);
        for (int i = 0; i < 3; i++) {
            matrices.push();
            matrices.translate(relX, relY + h * 0.94f, relZ);
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(i * 60.0f + 15.0f));
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(45.0f));
            matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(45.0f));
            matrices.scale(crownScale, crownScale * 1.35f, crownScale);
            matrices.translate(-0.5f, -0.5f, -0.5f);
            blockRenderer.renderBlockAsEntity(WATER_BLUE_ICE, matrices, consumers, FULLBRIGHT, OverlayTexture.DEFAULT_UV);
            matrices.pop();
        }

        // 3. 环绕冻结冰牢缓速飘旋的 4 枚碎冰棱屑
        float shardScale = 0.13f * fade * enterEase;
        for (int i = 0; i < 4; i++) {
            float angle = effect.ageSec * 1.45f + i * MathHelper.HALF_PI;
            float orbitR = w * 1.28f;
            double ox = MathHelper.cos(angle) * orbitR;
            double oz = MathHelper.sin(angle) * orbitR;
            double oy = h * (0.35f + 0.15f * i) + MathHelper.sin(effect.ageSec * 3.2f + i) * 0.08;

            matrices.push();
            matrices.translate(relX + ox, relY + oy, relZ + oz);
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(effect.ageSec * 110.0f + i * 45.0f));
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(35.0f));
            matrices.scale(shardScale, shardScale * 1.55f, shardScale);
            matrices.translate(-0.5f, -0.5f, -0.5f);
            blockRenderer.renderBlockAsEntity(WATER_PACKED_ICE, matrices, consumers, FULLBRIGHT, OverlayTexture.DEFAULT_UV);
            matrices.pop();
        }

        // 4. 包覆敌身的半透明原版冰块冰牢
        float iceScaleW = Math.max(0.10f, w * 1.72f * fade);
        float iceScaleH = Math.max(0.10f, h * fade);
        matrices.push();
        matrices.translate(relX, relY + 0.01f, relZ);
        matrices.scale(iceScaleW, iceScaleH, iceScaleW);
        matrices.translate(-0.5f, 0.0f, -0.5f);
        blockRenderer.renderBlockAsEntity(WATER_ICE_CAGE, matrices, consumers, FULLBRIGHT, OverlayTexture.DEFAULT_UV);
        matrices.pop();
    }

    /**
     * 火灵·「业火焚爆」：放射炸裂的原版烈焰棒焰枪 + 抛射火焰弹 + 螺旋升腾烈焰粉余烬（移除方正火焰方块模型）。
     */
    private static void renderFireBurst(
            MinecraftClient client,
            ItemRenderer itemRenderer,
            BurstEffect effect,
            Vec3d camPos,
            MatrixStack matrices,
            VertexConsumerProvider consumers
    ) {
        double relX = effect.x - camPos.x;
        double relY = effect.y - camPos.y;
        double relZ = effect.z - camPos.z;
        if (relX * relX + relY * relY + relZ * relZ > 64.0 * 64.0) {
            return;
        }

        float t = MathHelper.clamp(effect.ageSec / effect.durationSec, 0.0f, 1.0f);
        float ease = 1.0f - (1.0f - t) * (1.0f - t) * (1.0f - t);
        float fade = t < 0.12f ? MathHelper.lerp(t / 0.12f, 0.70f, 1.0f) : MathHelper.clamp((1.0f - t) / 0.88f, 0.0f, 1.0f);
        if (fade <= 0.03f) {
            return;
        }

        // 1. 8 根由爆心放射斜刺而出的原版烈焰棒（焰枪）
        float rodScale = (0.72f + 0.20f * (1.0f - t)) * fade;
        if (rodScale > 0.04f) {
            for (int i = 0; i < 8; i++) {
                float angle = i * (MathHelper.TAU / 8.0f) + t * 1.15f;
                float r = MathHelper.lerp(ease, 0.18f, 1.75f);
                double rx = MathHelper.cos(angle) * r;
                double rz = MathHelper.sin(angle) * r;
                double ry = 0.30 + ease * ((i % 2 == 0) ? 1.15 : 0.72);

                matrices.push();
                matrices.translate(relX + rx, relY + ry, relZ + rz);
                matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-angle * MathHelper.DEGREES_PER_RADIAN));
                matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees((i % 2 == 0 ? -28.0f : -46.0f) - t * 25.0f));
                matrices.scale(rodScale, rodScale, rodScale);
                itemRenderer.renderItem(
                        BLAZE_ROD_STACK,
                        ModelTransformationMode.FIXED,
                        FULLBRIGHT,
                        OverlayTexture.DEFAULT_UV,
                        matrices,
                        consumers,
                        client.world,
                        effect.targetEntityId + 50 + i
                );
                ElementVisualHelper.renderColoredModelAura(
                        itemRenderer.getModel(BLAZE_ROD_STACK, client.world, null, i),
                        ModelTransformationMode.FIXED,
                        false,
                        matrices,
                        consumers,
                        1.00f, 0.56f, 0.14f,
                        0.75f * fade
                );
                matrices.pop();
            }
        }

        // 2. 8 颗抛物线爆射的火焰弹实模
        float orbScale = 0.46f * fade;
        if (orbScale > 0.04f) {
            for (int i = 0; i < 8; i++) {
                float angle = i * (MathHelper.TAU / 8.0f) + 0.32f;
                float maxR = (i % 2 == 0) ? 3.15f : 2.35f;
                float r = MathHelper.lerp(ease, 0.20f, maxR);
                double ox = MathHelper.cos(angle) * r;
                double oz = MathHelper.sin(angle) * r;
                double arcH = (i % 2 == 0) ? 0.95 : 1.48;
                double oy = 0.24 + MathHelper.sin(t * MathHelper.PI) * arcH;

                matrices.push();
                matrices.translate(relX + ox, relY + oy, relZ + oz);
                matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(t * 420.0f + i * 45.0f));
                matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(t * 280.0f));
                matrices.scale(orbScale, orbScale, orbScale);
                itemRenderer.renderItem(
                        FIRE_CHARGE_STACK,
                        ModelTransformationMode.FIXED,
                        FULLBRIGHT,
                        OverlayTexture.DEFAULT_UV,
                        matrices,
                        consumers,
                        client.world,
                        effect.targetEntityId + i * 13
                );
                ElementVisualHelper.renderColoredModelAura(
                        itemRenderer.getModel(FIRE_CHARGE_STACK, client.world, null, i),
                        ModelTransformationMode.FIXED,
                        false,
                        matrices,
                        consumers,
                        1.00f, 0.42f, 0.12f,
                        0.70f * fade
                );
                matrices.pop();
            }
        }

        // 3. 10 簇螺旋飞旋升腾的烈焰粉火星
        float emberScale = 0.40f * fade;
        if (emberScale > 0.04f) {
            for (int i = 0; i < 10; i++) {
                float angle = i * (MathHelper.TAU / 10.0f) + t * 5.8f;
                float r = MathHelper.lerp(t, 0.35f, (i % 2 == 0) ? 2.45f : 1.45f);
                double ex = MathHelper.cos(angle) * r;
                double ez = MathHelper.sin(angle) * r;
                double ey = 0.20 + ease * (1.95 + (i % 3) * 0.35);

                matrices.push();
                matrices.translate(relX + ex, relY + ey, relZ + ez);
                matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-angle * MathHelper.DEGREES_PER_RADIAN));
                matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(t * 320.0f + i * 30.0f));
                matrices.scale(emberScale, emberScale, emberScale);
                itemRenderer.renderItem(
                        BLAZE_POWDER_STACK,
                        ModelTransformationMode.FIXED,
                        FULLBRIGHT,
                        OverlayTexture.DEFAULT_UV,
                        matrices,
                        consumers,
                        client.world,
                        effect.targetEntityId + 200 + i
                );
                matrices.pop();
            }
        }
    }

    /**
     * 土灵·「厚土镇岳」：双环滴水石锥岩刺破土 + 飞溅深板岩碎石 + 剑主周身旋转镶金黑石盾阵。
     */
    private static void renderEarthSpikesAndShield(
            MinecraftClient client,
            BlockRenderManager blockRenderer,
            BurstEffect effect,
            float tickDelta,
            Vec3d camPos,
            MatrixStack matrices,
            VertexConsumerProvider consumers
    ) {
        // 1. 地面破土岩刺与迸溅碎岩（前 1.15 秒）
        if (effect.ageSec < 1.15f) {
            double relX = effect.x - camPos.x;
            double relY = effect.y - camPos.y;
            double relZ = effect.z - camPos.z;
            if (relX * relX + relY * relY + relZ * relZ <= 64.0 * 64.0) {
                float st = effect.ageSec / 1.15f;
                float expand = MathHelper.clamp(st / 0.14f, 0.0f, 1.0f);
                float ease = 1.0f - (1.0f - expand) * (1.0f - expand);
                float sink = st > 0.72f ? MathHelper.clamp((1.0f - st) / 0.28f, 0.0f, 1.0f) : 1.0f;
                float spikeRise = ease * sink;

                if (spikeRise > 0.04f) {
                    // 内环 6 根尖锐岩刺 + 外环 8 根高耸石柱
                    for (int i = 0; i < 6; i++) {
                        float angle = i * (MathHelper.TAU / 6.0f) + 0.15f;
                        double sx = MathHelper.cos(angle) * 1.25;
                        double sz = MathHelper.sin(angle) * 1.25;

                        matrices.push();
                        matrices.translate(relX + sx, relY - (1.0f - spikeRise) * 0.40f, relZ + sz);
                        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-angle * MathHelper.DEGREES_PER_RADIAN + 90.0f));
                        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-16.0f));
                        matrices.scale(0.58f, 0.96f * spikeRise, 0.58f);
                        matrices.translate(-0.5f, 0.0f, -0.5f);
                        blockRenderer.renderBlockAsEntity(EARTH_SPIKE_TIP, matrices, consumers, FULLBRIGHT, OverlayTexture.DEFAULT_UV);
                        matrices.pop();
                    }

                    for (int i = 0; i < 8; i++) {
                        float angle = i * (MathHelper.TAU / 8.0f) + 0.35f;
                        double sx = MathHelper.cos(angle) * 2.40;
                        double sz = MathHelper.sin(angle) * 2.40;

                        matrices.push();
                        matrices.translate(relX + sx, relY - (1.0f - spikeRise) * 0.50f, relZ + sz);
                        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-angle * MathHelper.DEGREES_PER_RADIAN + 90.0f));
                        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-12.0f));
                        matrices.scale(0.76f, 1.42f * spikeRise, 0.76f);
                        matrices.translate(-0.5f, 0.0f, -0.5f);
                        blockRenderer.renderBlockAsEntity(EARTH_SPIKE_FRUSTUM, matrices, consumers, FULLBRIGHT, OverlayTexture.DEFAULT_UV);
                        matrices.pop();
                    }
                }

                // 6 块四溅抛飞的深板岩碎块（前 0.65 秒）
                if (effect.ageSec < 0.65f) {
                    float rt = effect.ageSec / 0.65f;
                    float rockFade = 1.0f - rt * rt;
                    float rockScale = 0.24f * rockFade;
                    if (rockScale > 0.03f) {
                        for (int i = 0; i < 6; i++) {
                            float angle = i * (MathHelper.TAU / 6.0f) + 0.52f;
                            float dist = MathHelper.lerp(rt, 0.35f, 2.85f);
                            double rx = MathHelper.cos(angle) * dist;
                            double rz = MathHelper.sin(angle) * dist;
                            double ry = Math.max(0.0, MathHelper.sin(rt * MathHelper.PI) * (0.85 + (i % 2) * 0.35));

                            matrices.push();
                            matrices.translate(relX + rx, relY + ry + 0.10, relZ + rz);
                            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(rt * 320.0f + i * 55.0f));
                            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(rt * 420.0f));
                            matrices.scale(rockScale, rockScale, rockScale);
                            matrices.translate(-0.5f, -0.5f, -0.5f);
                            blockRenderer.renderBlockAsEntity(EARTH_DEBRIS_ROCK, matrices, consumers, FULLBRIGHT, OverlayTexture.DEFAULT_UV);
                            matrices.pop();
                        }
                    }
                }
            }
        }

        // 2. 剑主周身 6 面由原版方块拼接而成的 3D 厚土盾牌护阵（3.0 秒）
        Entity owner = client.world.getEntityById(effect.attackerEntityId);
        if (owner != null && owner.isAlive()) {
            Vec3d ownerPos = getLerpedEntityPos(owner, tickDelta);
            double relX = ownerPos.x - camPos.x;
            double relY = ownerPos.y - camPos.y;
            double relZ = ownerPos.z - camPos.z;
            if (relX * relX + relY * relY + relZ * relZ <= 64.0 * 64.0) {
                float enter = MathHelper.clamp(effect.ageSec / 0.18f, 0.0f, 1.0f);
                float fade = effect.ageSec > effect.durationSec - 0.40f
                        ? MathHelper.clamp((effect.durationSec - effect.ageSec) / 0.40f, 0.0f, 1.0f)
                        : 1.0f;
                float orbitBase = effect.ageSec * 1.40f;
                float shieldScale = 0.88f * enter * fade;

                if (shieldScale > 0.05f) {
                    for (int i = 0; i < 6; i++) {
                        float angle = orbitBase + i * (MathHelper.TAU / 6.0f);
                        double ox = MathHelper.cos(angle) * 0.96;
                        double oz = MathHelper.sin(angle) * 0.96;
                        double oy = owner.getHeight() * 0.52 + MathHelper.sin(effect.ageSec * 3.2f + i * 1.05f) * 0.08;

                        matrices.push();
                        matrices.translate(relX + ox, relY + oy, relZ + oz);
                        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-angle * MathHelper.DEGREES_PER_RADIAN + 90.0f));
                        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(10.0f));
                        renderAssembledEarthShield(blockRenderer, matrices, consumers, shieldScale);
                        matrices.pop();
                    }
                }
            }
        }
    }

    /**
     * 使用原版黑石与金块多部件拼接出一面拥有上缘金冠、宽盾肩、中盾身、尖盾底与中央盾脐的立体盾牌。
     */
    private static void renderAssembledEarthShield(
            BlockRenderManager blockRenderer,
            MatrixStack matrices,
            VertexConsumerProvider consumers,
            float scale
    ) {
        matrices.push();
        matrices.scale(scale, scale, scale);

        // 1. 顶部鎏金盾冠沿
        renderShieldPart(blockRenderer, matrices, consumers, EARTH_SHIELD_GOLD, 0.0f, 0.195f, 0.0f, 0.0f, 0.36f, 0.042f, 0.082f);
        // 2. 上盾肩横翼（镶金黑石）
        renderShieldPart(blockRenderer, matrices, consumers, EARTH_SHIELD_BLOCK, 0.0f, 0.115f, 0.0f, 0.0f, 0.34f, 0.130f, 0.072f);
        // 3. 中盾身护板（磨制黑石砖）
        renderShieldPart(blockRenderer, matrices, consumers, EARTH_SHIELD_BODY, 0.0f, -0.005f, 0.0f, 0.0f, 0.27f, 0.135f, 0.078f);
        // 4. 下盾底尖锥（旋转 45° 收出 V 形盾尖）
        renderShieldPart(blockRenderer, matrices, consumers, EARTH_SHIELD_BLOCK, 0.0f, -0.065f, 0.0f, 45.0f, 0.190f, 0.190f, 0.068f);
        // 5. 正反盾心凸起金脐
        renderShieldPart(blockRenderer, matrices, consumers, EARTH_SHIELD_GOLD, 0.0f, 0.045f, 0.0f, 45.0f, 0.095f, 0.095f, 0.104f);

        matrices.pop();
    }

    private static void renderShieldPart(
            BlockRenderManager blockRenderer,
            MatrixStack matrices,
            VertexConsumerProvider consumers,
            BlockState state,
            float tx,
            float ty,
            float tz,
            float rotZDeg,
            float sx,
            float sy,
            float sz
    ) {
        matrices.push();
        matrices.translate(tx, ty, tz);
        if (Math.abs(rotZDeg) > 0.01f) {
            matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(rotZDeg));
        }
        matrices.scale(sx, sy, sz);
        matrices.translate(-0.5f, -0.5f, -0.5f);
        blockRenderer.renderBlockAsEntity(state, matrices, consumers, FULLBRIGHT, OverlayTexture.DEFAULT_UV);
        matrices.pop();
    }

    private static Vec3d getLerpedEntityPos(Entity entity, float tickDelta) {
        return new Vec3d(
                MathHelper.lerp(tickDelta, entity.prevX, entity.getX()),
                MathHelper.lerp(tickDelta, entity.prevY, entity.getY()),
                MathHelper.lerp(tickDelta, entity.prevZ, entity.getZ())
        );
    }

    private static class BurstEffect {
        final String elementId;
        final int targetEntityId;
        final double x;
        final double y;
        final double z;
        final int attackerEntityId;
        final float durationSec;
        float ageSec = 0.0f;

        BurstEffect(String elementId, int targetEntityId, double x, double y, double z, int attackerEntityId, float durationSec) {
            this.elementId = elementId;
            this.targetEntityId = targetEntityId;
            this.x = x;
            this.y = y;
            this.z = z;
            this.attackerEntityId = attackerEntityId;
            this.durationSec = durationSec;
        }
    }
}

package com.starwings.swordnurture.client;

import com.starwings.swordnurture.component.SwordNurtureData;
import com.starwings.swordnurture.entity.AutoAttackSwordEntity;
import com.starwings.swordnurture.entity.SwordMountEntity;
import com.starwings.swordnurture.network.BloodArtsVfxPayload;
import com.starwings.swordnurture.registry.ModComponents;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.render.model.json.ModelTransformationMode;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * 血魔系「极简高级 · 不死斩黑红剑意」3D 渲染器（Iris 光影兼容）：
 * <ul>
 *     <li><b>彻底去除所有围绕玩家旋转的廉价光环、丝带、脚下法阵与背后贴纸</b>；</li>
 *     <li><b>平时极度克制</b>：煞气与共生常驻期间仅在持剑侧极淡蒸腾几缕黑红残烟，不抢戏、不花哨；</li>
 *     <li><b>纯净血雾结界</b>：「血海修罗」28 格领域只保留纯净深邃的体积血红迷雾与环境雾，瞬间拉入修罗战场；</li>
 *     <li><b>出手即极致张力</b>：立契寒芒、嗜血狂斩、领域内凭空滞留的 9 格黑红不死斩巨型斩痕，
 *     以及「血海归元」收剑一瞬全阵同时炸开的利落黑红十字绝斩。</li>
 * </ul>
 */
public final class BloodArtsClientRenderer {
    private static final int FULLBRIGHT = LightmapTextureManager.MAX_LIGHT_COORDINATE;

    private static Identifier fogPuffTex = null;
    private static Identifier inkSlashTex = null;
    private static Identifier inkWispTex = null;

    private static final List<VfxEvent> ACTIVE_VFX = new ArrayList<>();

    private BloodArtsClientRenderer() {
    }

    public static void register() {
        WorldRenderEvents.LAST.register(BloodArtsClientRenderer::onWorldRenderLast);
    }

    private static void ensureProceduralTextures(MinecraftClient mc) {
        if (fogPuffTex == null) {
            fogPuffTex = createSoftCloudFogTexture(mc);
        }
        if (inkSlashTex == null) {
            inkSlashTex = createInkCrimsonSlashTexture(mc);
        }
        if (inkWispTex == null) {
            inkWispTex = createInkSmokeWispTexture(mc);
        }
    }

    /**
     * 程序化生成 64x128 细长袅袅升腾的「黑红残烟丝」贴图（非圆形雾团！呈 S 形蜿蜒收尖的香烟/不死斩黑红墨缕）。
     */
    private static Identifier createInkSmokeWispTexture(MinecraftClient mc) {
        int w = 64;
        int h = 128;
        NativeImage img = new NativeImage(w, h, false);
        for (int y = 0; y < h; y++) {
            float v = 1.0f - (y + 0.5f) / h; // 0 = 底部贴刃, 1 = 顶部细尖飘散
            // S 形蜿蜒中轴线
            float centerX = MathHelper.sin(v * MathHelper.PI * 1.65f) * 0.24f;
            // 底部较细、中下段略宽、向上收尖拉丝
            float halfW = MathHelper.sin(MathHelper.clamp(v, 0.0f, 1.0f) * MathHelper.PI) * (0.34f - v * 0.14f);
            float vFade = MathHelper.clamp(v * 4.5f, 0.0f, 1.0f) * (float) Math.pow(Math.max(0.0f, 1.0f - v), 0.75);

            for (int x = 0; x < w; x++) {
                float nx = (x + 0.5f) / w * 2.0f - 1.0f;
                float n1 = valueNoise(x * 0.16f, y * 0.09f, 521);
                float n2 = valueNoise(x * 0.30f, y * 0.18f, 613);
                float swirl = (n1 - 0.5f) * 0.20f;

                float dist = Math.abs(nx - (centerX + swirl));
                float effW = Math.max(0.02f, halfW * (0.72f + 0.55f * n1));
                if (dist >= effW) {
                    img.setColor(x, y, 0);
                    continue;
                }
                float lateral = 1.0f - (dist / effW);
                lateral = lateral * lateral * (3.0f - 2.0f * lateral);

                float alphaF = MathHelper.clamp(lateral * vFade * (0.65f + 0.45f * n2), 0.0f, 1.0f);
                int a = MathHelper.clamp((int) (alphaF * 240.0f), 0, 240);
                if (a < 8) {
                    img.setColor(x, y, 0);
                    continue;
                }
                // 外缘漆黑墨烟，内芯透出暗红余烬
                float core = MathHelper.clamp((lateral - 0.35f) / 0.65f, 0.0f, 1.0f) * (1.0f - v * 0.45f);
                int r = MathHelper.clamp((int) MathHelper.lerp(core, 16.0f, 220.0f), 0, 255);
                int g = MathHelper.clamp((int) MathHelper.lerp(core, 6.0f, 24.0f), 0, 255);
                int b = MathHelper.clamp((int) MathHelper.lerp(core, 10.0f, 32.0f), 0, 255);
                img.setColor(x, y, (a << 24) | (b << 16) | (g << 8) | r);
            }
        }
        NativeImageBackedTexture tex = new NativeImageBackedTexture(img);
        tex.setFilter(true, false);
        return mc.getTextureManager().registerDynamicTexture("swordnurture_ink_smoke_wisp", tex);
    }

    /**
     * 供 {@link com.starwings.swordnurture.mixin.HeldItemRendererMixin} 在手持剑局部空间直接调用：
     * 严格贴合剑身刃缘（第一/三人称均 100% 锁定剑身不漂移），升起细长袅袅的黑红残烟丝。
     */
    public static void renderHeldBladeInkSmoke(
            LivingEntity entity,
            ItemStack stack,
            ModelTransformationMode mode,
            boolean leftHanded,
            MatrixStack matrices,
            VertexConsumerProvider vertexConsumers
    ) {
        if (entity == null || stack == null || stack.isEmpty()) {
            return;
        }
        BloodArtsClientState.PlayerBloodState st = BloodArtsClientState.getState(entity.getId());
        if (st == null || (st.auraStacks <= 0 && !st.symbiosisActive)) {
            return;
        }
        SwordNurtureData data = stack.get(ModComponents.SWORD_DATA);
        if (data == null || !data.isAwakened() || !entity.getUuid().equals(data.ownerUuid())) {
            return;
        }
        MinecraftClient mc = MinecraftClient.getInstance();
        ensureProceduralTextures(mc);

        BakedModel swordModel = mc.getItemRenderer().getModel(stack, entity.getWorld(), entity, entity.getId());
        if (swordModel == null) {
            return;
        }

        float timeSec = (float) ((System.nanoTime() % 600_000_000_000L) / 1_000_000_000.0);
        float strength = Math.max(st.symbiosisActive ? 0.90f : 0.0f, MathHelper.clamp(st.auraStacks / 10.0f, 0.30f, 1.0f));
        int wispCount = st.symbiosisActive ? 6 : MathHelper.clamp(3 + st.auraStacks / 2, 3, 7);

        matrices.push();
        swordModel.getTransformation().getTransformation(mode).apply(leftHanded, matrices);
        // 与 ElementVisualHelper 保持一致的剑身局部坐标系：+X 沿剑柄(-0.265) -> 剑刃(-0.12) -> 剑尖(+0.61)
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(45.0f));

        VertexConsumer vc = vertexConsumers.getBuffer(ModRenderLayers.translucentNoDepth(inkWispTex));
        for (int i = 0; i < wispCount; i++) {
            float cycle = (timeSec * 0.85f + i / (float) wispCount) % 1.0f;
            float env = MathHelper.sin(cycle * MathHelper.PI);
            // 均匀分布在剑刃段 x = -0.08 .. +0.54
            float bladeX = MathHelper.lerp((i + 0.5f) / wispCount, -0.06f, 0.52f) + MathHelper.sin(timeSec * 2.1f + i * 1.7f) * 0.025f;
            float riseY = 0.02f + cycle * 0.24f;
            float wispH = (0.22f + 0.14f * strength) * (0.75f + 0.45f * cycle);
            float wispW = (0.065f + 0.035f * strength) * (0.8f + 0.3f * cycle);
            int alpha = MathHelper.clamp((int) ((150 + 85 * strength) * env), 0, 235);
            if (alpha <= 2) continue;

            matrices.push();
            matrices.translate(bladeX, riseY, 0.0f);
            // 略微随剑刃向后上方飘斜，增强流动感
            matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(-18.0f + MathHelper.sin(timeSec * 3.0f + i) * 10.0f));
            // 十字双面薄片：无论第一人称还是第三人称视角都呈纤细立体的黑红墨缕
            drawWispQuad(matrices.peek(), vc, wispW, wispH, alpha, false);
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(72.0f));
            drawWispQuad(matrices.peek(), vc, wispW, wispH, (int) (alpha * 0.85f), true);
            matrices.pop();
        }
        matrices.pop();
    }

    private static void drawWispQuad(MatrixStack.Entry e, VertexConsumer vc, float halfW, float height, int alpha, boolean flipU) {
        float u0 = flipU ? 1f : 0f;
        float u1 = flipU ? 0f : 1f;
        vc.vertex(e, -halfW, 0f, 0f).color(255, 255, 255, alpha).texture(u0, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, 0f, 0f, 1f);
        vc.vertex(e, halfW, 0f, 0f).color(255, 255, 255, alpha).texture(u1, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, 0f, 0f, 1f);
        vc.vertex(e, halfW, height, 0f).color(255, 255, 255, alpha).texture(u1, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, 0f, 0f, 1f);
        vc.vertex(e, -halfW, height, 0f).color(255, 255, 255, alpha).texture(u0, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, 0f, 0f, 1f);
    }

    /**
     * 程序化生成 128x128 柔边体积血雾贴图（完整保留好评血雾质感）。
     */
    private static Identifier createSoftCloudFogTexture(MinecraftClient mc) {
        int size = 128;
        NativeImage img = new NativeImage(size, size, false);
        for (int y = 0; y < size; y++) {
            float ny = (y + 0.5f) / size * 2.0f - 1.0f;
            for (int x = 0; x < size; x++) {
                float nx = (x + 0.5f) / size * 2.0f - 1.0f;
                float r = MathHelper.sqrt(nx * nx + ny * ny);
                if (r >= 0.96f) {
                    img.setColor(x, y, 0);
                    continue;
                }
                float radial = 1.0f - MathHelper.clamp(r / 0.96f, 0.0f, 1.0f);
                radial = radial * radial * (3.0f - 2.0f * radial);

                float n1 = valueNoise(x * 0.055f, y * 0.055f, 17);
                float n2 = valueNoise(x * 0.12f, y * 0.12f, 53);
                float n3 = valueNoise(x * 0.24f, y * 0.24f, 109);
                float cloud = n1 * 0.55f + n2 * 0.30f + n3 * 0.15f;

                float alphaF = MathHelper.clamp(radial * (0.45f + 0.85f * cloud), 0.0f, 1.0f);
                alphaF *= MathHelper.clamp((0.96f - r) * 3.0f, 0.0f, 1.0f);

                int a = MathHelper.clamp((int) (alphaF * 255.0f), 0, 255);
                if (a < 8) {
                    img.setColor(x, y, 0);
                } else {
                    img.setColor(x, y, (a << 24) | 0x00FFFFFF);
                }
            }
        }
        NativeImageBackedTexture tex = new NativeImageBackedTexture(img);
        tex.setFilter(true, false);
        return mc.getTextureManager().registerDynamicTexture("swordnurture_blood_fog_puff", tex);
    }

    /**
     * 程序化生成 128x64 「不死斩」黑红水墨剑弧贴图：
     * 漆黑枯笔飞白墨韵外缘 + 炽烈朱砂猩红剑锋内芯，凌厉干脆。
     */
    private static Identifier createInkCrimsonSlashTexture(MinecraftClient mc) {
        int w = 128;
        int h = 64;
        NativeImage img = new NativeImage(w, h, false);
        for (int y = 0; y < h; y++) {
            float v = (y + 0.5f) / h; // 0 = 内尾迹, 1 = 外刃锋
            for (int x = 0; x < w; x++) {
                float u = (x + 0.5f) / w;
                float arcFade = (float) Math.pow(Math.max(0.0f, MathHelper.sin(u * MathHelper.PI)), 0.65);

                float brush = valueNoise(x * 0.12f, y * 0.42f, 271);
                float dryInk = valueNoise(x * 0.25f, y * 0.28f, 349);
                float sv = v + (brush - 0.5f) * 0.18f;

                float inkEnv;
                if (sv > 0.85f) {
                    float d = (sv - 0.85f) / 0.15f;
                    inkEnv = Math.max(0.0f, 1.0f - d * d);
                } else if (sv > 0.12f) {
                    float d = (sv - 0.12f) / 0.73f;
                    inkEnv = (float) Math.pow(d, 1.40) * (0.45f + 0.75f * brush);
                } else {
                    inkEnv = dryInk > 0.76f ? (dryInk - 0.76f) * 2.1f : 0.0f;
                }

                float coreDist = Math.abs(sv - 0.75f) / 0.13f;
                float crimsonCore = Math.max(0.0f, 1.0f - coreDist * coreDist);
                crimsonCore *= (0.78f + 0.22f * dryInk);

                int r = MathHelper.clamp((int) MathHelper.lerp(crimsonCore, 16.0f, 248.0f), 0, 255);
                int g = MathHelper.clamp((int) MathHelper.lerp(crimsonCore, 7.0f, 36.0f), 0, 255);
                int b = MathHelper.clamp((int) MathHelper.lerp(crimsonCore, 11.0f, 44.0f), 0, 255);
                int a = MathHelper.clamp((int) (inkEnv * arcFade * 255.0f), 0, 255);

                img.setColor(x, y, (a << 24) | (b << 16) | (g << 8) | r);
            }
        }
        NativeImageBackedTexture tex = new NativeImageBackedTexture(img);
        tex.setFilter(true, false);
        return mc.getTextureManager().registerDynamicTexture("swordnurture_ink_crimson_slash", tex);
    }

    private static float valueNoise(float x, float y, int seed) {
        int xi = MathHelper.floor(x);
        int yi = MathHelper.floor(y);
        float fx = x - xi;
        float fy = y - yi;
        float ux = fx * fx * (3.0f - 2.0f * fx);
        float uy = fy * fy * (3.0f - 2.0f * fy);
        float v00 = hash2(xi, yi, seed);
        float v10 = hash2(xi + 1, yi, seed);
        float v01 = hash2(xi, yi + 1, seed);
        float v11 = hash2(xi + 1, yi + 1, seed);
        return MathHelper.lerp(uy, MathHelper.lerp(ux, v00, v10), MathHelper.lerp(ux, v01, v11));
    }

    private static float hash2(int x, int y, int seed) {
        int n = x * 374761393 + y * 668265263 + seed * 1442695041;
        n = (n ^ (n >> 13)) * 1274126177;
        return ((n ^ (n >> 16)) & 0x7FFFFFFF) / (float) 0x7FFFFFFF;
    }

    public static void spawnVfx(BloodArtsVfxPayload payload) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.world == null) {
            return;
        }
        if (payload.casterEntityId() >= 0) {
            Entity caster = mc.world.getEntityById(payload.casterEntityId());
            if (caster instanceof AbstractClientPlayerEntity player) {
                if (payload.kind() == BloodArtsVfxPayload.KIND_SYMBIOSIS_PACT) {
                    BloodArtsAnimator.playSymbiosisPact(player);
                } else if (payload.kind() == BloodArtsVfxPayload.KIND_CRIMSON_DOMAIN_OPEN) {
                    BloodArtsAnimator.playCrimsonDomainCast(player);
                } else if (payload.kind() == BloodArtsVfxPayload.KIND_CRIMSON_FINALE_EXEC) {
                    BloodArtsAnimator.playCrimsonFinale(player);
                }
            }
        }

        float duration = switch (payload.kind()) {
            case BloodArtsVfxPayload.KIND_BLOODTHIRST_SLASH -> 0.48f;
            case BloodArtsVfxPayload.KIND_SYMBIOSIS_PACT -> 0.50f;
            case BloodArtsVfxPayload.KIND_SYMBIOSIS_RESCUE -> 0.68f;
            case BloodArtsVfxPayload.KIND_CRIMSON_DOMAIN_OPEN -> 0.85f;
            case BloodArtsVfxPayload.KIND_CRIMSON_AVATAR_SLASH -> 0.58f;
            case BloodArtsVfxPayload.KIND_CRIMSON_FINALE_EXEC -> 0.56f;
            default -> 0.45f;
        };
        ACTIVE_VFX.add(new VfxEvent(
                payload.kind(),
                new Vec3d(payload.x(), payload.y(), payload.z()),
                new Vec3d(payload.tx(), payload.ty(), payload.tz()),
                payload.yawDeg(),
                payload.scale(),
                duration,
                System.nanoTime()
        ));
    }

    private static void onWorldRenderLast(WorldRenderContext context) {
        MinecraftClient mc = MinecraftClient.getInstance();
        MatrixStack matrices = context.matrixStack();
        VertexConsumerProvider consumers = context.consumers();
        if (mc.world == null || matrices == null || consumers == null) {
            ACTIVE_VFX.clear();
            return;
        }
        boolean hasStates = !BloodArtsClientState.getAllStates().isEmpty();
        if (!hasStates && ACTIVE_VFX.isEmpty()) {
            return;
        }

        ensureProceduralTextures(mc);

        Camera camera = context.camera();
        Vec3d camPos = camera.getPos();
        Vector3f camFwd = new Vector3f(camera.getHorizontalPlane());
        Vector3f camUp = new Vector3f(camera.getVerticalPlane());
        Vector3f camRight = new Vector3f(camFwd).cross(camUp).normalize();

        float tickDelta = context.tickCounter().getTickDelta(true);
        long now = System.nanoTime();
        float timeSec = (float) ((now % 600_000_000_000L) / 1_000_000_000.0);

        RenderLayer slashLayer = ModRenderLayers.translucentNoDepth(inkSlashTex);
        RenderLayer fogLayer = ModRenderLayers.translucentNoDepth(fogPuffTex);

        VertexConsumer slashVc = consumers.getBuffer(slashLayer);
        VertexConsumer fogVc = consumers.getBuffer(fogLayer);

        // 1. 持续状态：共生心血渡剑红线 + 28 格血海修罗血雾与地面黑红水墨剑痕阵纹
        for (BloodArtsClientState.PlayerBloodState st : BloodArtsClientState.getAllStates()) {
            if (st.symbiosisActive) {
                Entity entity = mc.world.getEntityById(st.playerEntityId);
                if (entity instanceof AbstractClientPlayerEntity player) {
                    Vec3d playerPos = new Vec3d(
                            MathHelper.lerp(tickDelta, player.prevX, player.getX()),
                            MathHelper.lerp(tickDelta, player.prevY, player.getY()),
                            MathHelper.lerp(tickDelta, player.prevZ, player.getZ())
                    );
                    if (playerPos.squaredDistanceTo(camPos) <= 96.0 * 96.0) {
                        Vec3d chest = playerPos.add(0.0, player.getStandingEyeHeight() * 0.72, 0.0);
                        Vec3d swordPos = findSymbiosisSwordWorldPos(mc, player, playerPos, tickDelta);
                        if (swordPos != null && swordPos.squaredDistanceTo(chest) > 0.08) {
                            float pulse = 0.72f + 0.28f * MathHelper.sin(timeSec * 4.2f);
                            drawSymbiosisRedTether(matrices.peek(), slashVc, camPos, chest, swordPos, timeSec, pulse);
                        }
                    }
                }
            }
            float domainAlpha = st.getDomainAlpha(now);
            if (domainAlpha > 0.005f) {
                Vec3d center = new Vec3d(st.domainX, st.domainY, st.domainZ);
                if (center.squaredDistanceTo(camPos) <= 132.0 * 132.0) {
                    renderCrimsonDomainGroundAndFog(matrices, slashVc, fogVc, camPos, camRight, camUp, camFwd, center, st.domainRadius, timeSec, domainAlpha);
                }
            }
        }

        // 2. 一次性不死斩黑红斩痕特效（出手瞬间爆发、滞留化烟）
        Iterator<VfxEvent> it = ACTIVE_VFX.iterator();
        while (it.hasNext()) {
            VfxEvent ev = it.next();
            float ageSec = (float) ((now - ev.startNano) / 1_000_000_000.0);
            if (ageSec >= ev.durationSec) {
                it.remove();
                continue;
            }
            if (ev.from.squaredDistanceTo(camPos) > 112.0 * 112.0 && ev.to.squaredDistanceTo(camPos) > 112.0 * 112.0) {
                continue;
            }
            float t = MathHelper.clamp(ageSec / ev.durationSec, 0.0f, 1.0f);
            switch (ev.kind) {
                case BloodArtsVfxPayload.KIND_BLOODTHIRST_SLASH ->
                        renderBloodthirstInkSlash(matrices, slashVc, fogVc, camPos, camRight, camUp, camFwd, ev, t);
                case BloodArtsVfxPayload.KIND_SYMBIOSIS_PACT ->
                        renderSymbiosisDrawFlash(matrices, slashVc, fogVc, camPos, camRight, camUp, camFwd, ev, t);
                case BloodArtsVfxPayload.KIND_SYMBIOSIS_RESCUE ->
                        renderSymbiosisRescueSlash(matrices, slashVc, fogVc, camPos, camRight, camUp, camFwd, ev, t);
                case BloodArtsVfxPayload.KIND_CRIMSON_DOMAIN_OPEN ->
                        renderDomainOpenFogSurge(matrices.peek(), fogVc, camPos, camRight, camUp, camFwd, ev, t);
                case BloodArtsVfxPayload.KIND_CRIMSON_AVATAR_SLASH ->
                        renderMortalBladeComboSlash(matrices, slashVc, fogVc, camPos, camRight, camUp, camFwd, ev, t);
                case BloodArtsVfxPayload.KIND_CRIMSON_FINALE_EXEC ->
                        renderCrimsonFinaleCrossCut(matrices, slashVc, fogVc, camPos, camRight, camUp, camFwd, ev, t);
            }
        }

        if (consumers instanceof VertexConsumerProvider.Immediate immediate) {
            immediate.draw(slashLayer);
            immediate.draw(fogLayer);
        }
    }

    /**
     * 查找「共生」红线连接的本命剑世界坐标（优先剑巡飞剑 → 御剑坐骑 → 第三人称手持剑）。
     */
    private static Vec3d findSymbiosisSwordWorldPos(
            MinecraftClient mc, AbstractClientPlayerEntity player, Vec3d playerPos, float tickDelta
    ) {
        if (mc.world != null) {
            List<AutoAttackSwordEntity> patrols = mc.world.getEntitiesByClass(
                    AutoAttackSwordEntity.class,
                    player.getBoundingBox().expand(28.0),
                    e -> e.getOwnerEntityId() == player.getId()
            );
            if (!patrols.isEmpty()) {
                AutoAttackSwordEntity p = patrols.get(0);
                return new Vec3d(
                        MathHelper.lerp(tickDelta, p.prevX, p.getX()),
                        MathHelper.lerp(tickDelta, p.prevY, p.getY()) + 0.25,
                        MathHelper.lerp(tickDelta, p.prevZ, p.getZ())
                );
            }
        }
        if (player.getVehicle() instanceof SwordMountEntity mount) {
            return new Vec3d(
                    MathHelper.lerp(tickDelta, mount.prevX, mount.getX()),
                    MathHelper.lerp(tickDelta, mount.prevY, mount.getY()) + 0.15,
                    MathHelper.lerp(tickDelta, mount.prevZ, mount.getZ())
            );
        }
        if (player == mc.player && mc.options.getPerspective().isFirstPerson()) {
            return null;
        }
        float bodyYawRad = MathHelper.lerpAngleDegrees(tickDelta, player.prevBodyYaw, player.bodyYaw) * MathHelper.RADIANS_PER_DEGREE;
        double fwdX = -MathHelper.sin(bodyYawRad);
        double fwdZ = MathHelper.cos(bodyYawRad);
        double rightX = -fwdZ;
        double rightZ = fwdX;
        return playerPos.add(rightX * 0.44 + fwdX * 0.54, player.getStandingEyeHeight() * 0.56, rightZ * 0.44 + fwdZ * 0.54);
    }

    /**
     * 「共生」剑主与本命剑相连的猩红水墨命线（双股交织脉动流光，优雅凌厉）。
     */
    private static void drawSymbiosisRedTether(
            MatrixStack.Entry e, VertexConsumer slashVc,
            Vec3d camPos, Vec3d fromWorld, Vec3d toWorld, float timeSec, float pulse
    ) {
        Vec3d p0 = fromWorld.subtract(camPos);
        Vec3d p1 = toWorld.subtract(camPos);
        Vec3d delta = p1.subtract(p0);
        double len = delta.length();
        if (len < 0.1) return;

        Vec3d dir = delta.multiply(1.0 / len);
        Vec3d ref = Math.abs(dir.y) < 0.9 ? new Vec3d(0, 1, 0) : new Vec3d(1, 0, 0);
        Vec3d sideA = dir.crossProduct(ref).normalize();
        Vec3d sideB = dir.crossProduct(sideA).normalize();

        int segs = MathHelper.clamp((int) (len * 5.5), 10, 28);
        int alpha = (int) (225 * pulse);
        for (int strand = 0; strand < 2; strand++) {
            float phase = strand * MathHelper.PI - timeSec * 5.8f;
            Vec3d prev = null;
            for (int i = 0; i <= segs; i++) {
                float u = (float) i / segs;
                float env = MathHelper.sin(u * MathHelper.PI);
                float ang = phase + u * MathHelper.TAU * 1.8f;
                Vec3d cur = p0.lerp(p1, u)
                        .add(sideA.multiply(MathHelper.cos(ang) * 0.055 * env))
                        .add(sideB.multiply(MathHelper.sin(ang) * 0.055 * env));
                if (prev != null) {
                    float w = 0.075f * (0.45f + 0.55f * env);
                    Vec3d off = (strand == 0 ? sideA : sideB).multiply(w);
                    slashVc.vertex(e, (float) (prev.x - off.x), (float) (prev.y - off.y), (float) (prev.z - off.z)).color(255, 255, 255, alpha).texture(u, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, 0f, 1f, 0f);
                    slashVc.vertex(e, (float) (prev.x + off.x), (float) (prev.y + off.y), (float) (prev.z + off.z)).color(255, 255, 255, alpha).texture(u, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, 0f, 1f, 0f);
                    slashVc.vertex(e, (float) (cur.x + off.x), (float) (cur.y + off.y), (float) (cur.z + off.z)).color(255, 255, 255, alpha).texture(u + 0.08f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, 0f, 1f, 0f);
                    slashVc.vertex(e, (float) (cur.x - off.x), (float) (cur.y - off.y), (float) (cur.z - off.z)).color(255, 255, 255, alpha).texture(u + 0.08f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, 0f, 1f, 0f);
                }
                prev = cur;
            }
        }
    }

    /**
     * 「血海修罗」28 格血雾结界 + 地面黑红水墨剑阵地纹（枯笔外圆相 + 8 道放射剑意裂痕 + 12 道散落地表剑痕 + 缓扩血墨波纹）。
     */
    private static void renderCrimsonDomainGroundAndFog(
            MatrixStack matrices, VertexConsumer slashVc, VertexConsumer fogVc,
            Vec3d camPos, Vector3f camRight, Vector3f camUp, Vector3f camFwd,
            Vec3d center, float radius, float timeSec, float alphaScale
    ) {
        if (alphaScale <= 0.01f) {
            return;
        }

        // A. 地面黑红水墨剑痕（无阵法圆环，纯以遍布战场的凌厉剑痕与放射劈裂痕呈现修罗古战场氛围）
        matrices.push();
        matrices.translate(center.x - camPos.x, center.y - camPos.y, center.z - camPos.z);
        MatrixStack.Entry ge = matrices.peek();

        // 1. 8 道自中心劈出的精致放射状剑意裂痕（收束至中内圈，不显冗长）
        int fissureCount = 8;
        for (int f = 0; f < fissureCount; f++) {
            float ang = f * (MathHelper.TAU / fissureCount) + MathHelper.sin(f * 2.7f) * 0.14f;
            float c = MathHelper.cos(ang), s = MathHelper.sin(ang);
            float px = -s, pz = c;
            float rStart = 1.6f + (f % 2) * 1.1f;
            float rEnd = 9.5f + (f % 3) * 2.2f;
            float halfW = 0.42f + (f % 2) * 0.16f;
            int a = (int) (165 * alphaScale);
            float y = 0.07f;

            slashVc.vertex(ge, c * rStart - px * halfW, y, s * rStart - pz * halfW).color(255, 255, 255, a).texture(0.05f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(ge, 0f, 1f, 0f);
            slashVc.vertex(ge, c * rStart + px * halfW, y, s * rStart + pz * halfW).color(255, 255, 255, a).texture(0.05f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(ge, 0f, 1f, 0f);
            slashVc.vertex(ge, c * rEnd + px * (halfW * 0.35f), y, s * rEnd + pz * (halfW * 0.35f)).color(255, 255, 255, (int) (a * 0.65f)).texture(0.95f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(ge, 0f, 1f, 0f);
            slashVc.vertex(ge, c * rEnd - px * (halfW * 0.35f), y, s * rEnd - pz * (halfW * 0.35f)).color(255, 255, 255, (int) (a * 0.65f)).texture(0.95f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(ge, 0f, 1f, 0f);
        }

        // 2. 遍布 28 格血雾地表的 28 道长短错落黑红水墨剑痕（部分呈凌厉十字交叉斩痕）
        int scarCount = 28;
        for (int k = 0; k < scarCount; k++) {
            float frac = (k + 0.5f) / scarCount;
            float dist = MathHelper.sqrt(frac) * (radius - 2.5f);
            float ang = k * 2.3999632f + 0.4f;
            float sx = MathHelper.cos(ang) * dist;
            float sz = MathHelper.sin(ang) * dist;
            float scarYaw = k * 1.37f;
            float len = 3.8f + (k % 4) * 2.1f;
            float hw = 0.55f + (k % 3) * 0.24f;
            int a = (int) ((145 + (k % 3) * 18) * alphaScale);
            float y = 0.08f + (k % 3) * 0.004f;

            drawGroundSwordScar(ge, slashVc, sx, y, sz, scarYaw, len, hw, a);
            if (k % 4 == 0) {
                drawGroundSwordScar(ge, slashVc, sx, y + 0.006f, sz, scarYaw + 1.15f, len * 0.78f, hw * 0.85f, (int) (a * 0.85f));
            }
        }
        matrices.pop();

        // B. 28 格多层柔边体积血红色雾气
        MatrixStack.Entry worldEntry = matrices.peek();

        // 1. 贴地翻滚血雾海（44 团柔边深红云雾）
        int groundFogCount = 44;
        for (int i = 0; i < groundFogCount; i++) {
            float frac = (i + 0.5f) / groundFogCount;
            float dist = MathHelper.sqrt(frac) * (radius - 1.8f);
            float baseAng = i * 2.3999632f + timeSec * (0.045f + (i % 4) * 0.012f) * ((i % 2 == 0) ? 1f : -1f);
            float wobble = MathHelper.sin(timeSec * 0.55f + i * 1.3f) * 1.2f;
            double wx = center.x + MathHelper.cos(baseAng) * (dist + wobble);
            double wz = center.z + MathHelper.sin(baseAng) * (dist + wobble);
            double wy = center.y + 1.15 + (i % 5) * 0.55 + MathHelper.sin(timeSec * 0.7f + i) * 0.35;

            float puffSize = 5.2f + (i % 4) * 1.35f;
            float spin = timeSec * (0.14f + (i % 3) * 0.05f) * ((i % 2 == 0) ? 1f : -1f) + i * 0.9f;
            int rCol = 135 + (i % 3) * 18;
            int gCol = 10 + (i % 2) * 6;
            int bCol = 18 + (i % 3) * 5;
            int baseA = (int) ((44 + (i % 3) * 10) * alphaScale);

            drawSoftFogBillboard(worldEntry, fogVc, camPos, camRight, camUp, camFwd,
                    new Vec3d(wx, wy, wz), puffSize, spin, rCol, gCol, bCol, baseA, 4.2f);
        }

        // 2. 中高空飘荡血霭（20 团缓慢上升循环）
        int airFogCount = 20;
        for (int i = 0; i < airFogCount; i++) {
            float cycle = (timeSec * 0.11f + i * 0.173f) % 1.0f;
            float dist = 3.5f + ((i * 7) % airFogCount) / (float) airFogCount * (radius - 4.5f);
            float ang = i * 1.91f - timeSec * 0.07f;
            double wx = center.x + MathHelper.cos(ang) * dist;
            double wz = center.z + MathHelper.sin(ang) * dist;
            double wy = center.y + 2.8 + cycle * 6.5;
            float env = MathHelper.sin(cycle * MathHelper.PI);
            int a = (int) (46 * env * alphaScale);
            if (a <= 2) continue;

            drawSoftFogBillboard(worldEntry, fogVc, camPos, camRight, camUp, camFwd,
                    new Vec3d(wx, wy, wz), 4.8f + (i % 3) * 1.1f, -timeSec * 0.18f + i,
                    155, 14, 24, a, 3.8f);
        }

        // 3. 28 格边界血雾墙（20 团柔和边界雾团）
        int rimCount = 20;
        for (int i = 0; i < rimCount; i++) {
            float ang = i * (MathHelper.TAU / rimCount) + timeSec * 0.03f;
            double wx = center.x + MathHelper.cos(ang) * (radius - 0.8f);
            double wz = center.z + MathHelper.sin(ang) * (radius - 0.8f);
            double wy = center.y + 2.4 + MathHelper.sin(timeSec * 0.9f + i) * 0.65;
            drawSoftFogBillboard(worldEntry, fogVc, camPos, camRight, camUp, camFwd,
                    new Vec3d(wx, wy, wz), 7.2f, timeSec * 0.12f + i * 0.7f,
                    125, 10, 18, (int) (56 * alphaScale), 4.5f);
        }
    }

    // ==================== 一次性不死斩黑红剑气斩痕（凌厉爆发 + 滞留化烟） ====================

    /**
     * 「嗜血狂斩」：目标身前一道极速撕裂、随后化烟消散的 3D 不死斩黑红斜斩痕。
     */
    private static void renderBloodthirstInkSlash(
            MatrixStack matrices, VertexConsumer slashVc, VertexConsumer fogVc,
            Vec3d camPos, Vector3f camRight, Vector3f camUp, Vector3f camFwd, VfxEvent ev, float t
    ) {
        // 前 25% 极速撕开，后 75% 滞留空气中缓缓化烟
        float snap = MathHelper.clamp(t / 0.25f, 0.0f, 1.0f);
        float ease = 1.0f - (1.0f - snap) * (1.0f - snap) * (1.0f - snap);
        float fade = t < 0.15f ? (t / 0.15f) : MathHelper.clamp((1.0f - t) / 0.85f, 0.0f, 1.0f);

        matrices.push();
        matrices.translate(ev.to.x - camPos.x, ev.to.y - camPos.y, ev.to.z - camPos.z);
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-ev.yawDeg));
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(-32.0f));

        float slashR = (1.0f + 0.85f * ease) * ev.scale;
        draw3DInkSlashArc(matrices.peek(), slashVc, slashR, 0.58f * (1.0f - t * 0.28f), 0.13f, (int) (245 * fade));
        matrices.pop();

        drawSoftFogBillboard(matrices.peek(), fogVc, camPos, camRight, camUp, camFwd,
                ev.to, (0.95f + 0.85f * t) * ev.scale, t * 1.1f, 95, 8, 14, (int) (58 * fade), 1.0f);
    }

    /**
     * 「共生」立契瞬间：一道干脆利落的横掠黑红寒芒（0.5s 瞬闪即逝，不留廉价光环）。
     */
    private static void renderSymbiosisDrawFlash(
            MatrixStack matrices, VertexConsumer slashVc, VertexConsumer fogVc,
            Vec3d camPos, Vector3f camRight, Vector3f camUp, Vector3f camFwd, VfxEvent ev, float t
    ) {
        float snap = MathHelper.clamp(t / 0.28f, 0.0f, 1.0f);
        float ease = 1.0f - (1.0f - snap) * (1.0f - snap);
        float fade = t < 0.14f ? (t / 0.14f) : MathHelper.clamp((1.0f - t) / 0.86f, 0.0f, 1.0f);

        matrices.push();
        matrices.translate(ev.from.x - camPos.x, ev.from.y + 1.05 - camPos.y, ev.from.z - camPos.z);
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-ev.yawDeg));
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(-8.0f));
        draw3DInkSlashArc(matrices.peek(), slashVc, 1.4f + 1.35f * ease, 0.44f * (1.0f - t * 0.3f), 0.10f, (int) (240 * fade));
        matrices.pop();

        drawSoftFogBillboard(matrices.peek(), fogVc, camPos, camRight, camUp, camFwd,
                ev.from.add(0.0, 1.0, 0.0), 1.2f + 1.4f * t, t * 0.9f, 110, 8, 16, (int) (56 * fade), 1.4f);
    }

    /**
     * 「共生·剑魂替死」：濒死瞬间 360° 爆发一道凌厉的黑红不死斩护主剑气弧。
     */
    private static void renderSymbiosisRescueSlash(
            MatrixStack matrices, VertexConsumer slashVc, VertexConsumer fogVc,
            Vec3d camPos, Vector3f camRight, Vector3f camUp, Vector3f camFwd, VfxEvent ev, float t
    ) {
        float ease = 1.0f - (1.0f - t) * (1.0f - t) * (1.0f - t);
        float fade = t < 0.10f ? (t / 0.10f) : MathHelper.clamp((1.0f - t) / 0.90f, 0.0f, 1.0f);
        float maxR = Math.max(4.5f, ev.scale);

        matrices.push();
        matrices.translate(ev.from.x - camPos.x, ev.from.y + 1.0 - camPos.y, ev.from.z - camPos.z);
        // 左右对开两道半圆黑红不死斩弧合围震开强敌
        for (int s = 0; s < 2; s++) {
            matrices.push();
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(ev.yawDeg + s * 180.0f + t * 35.0f));
            matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(s == 0 ? -10.0f : 10.0f));
            draw3DInkSlashArc(matrices.peek(), slashVc, MathHelper.lerp(ease, 1.2f, maxR), 0.95f * (1.0f - t * 0.35f), 0.22f, (int) (245 * fade));
            matrices.pop();
        }
        matrices.pop();

        drawSoftFogBillboard(matrices.peek(), fogVc, camPos, camRight, camUp, camFwd,
                ev.from.add(0.0, 1.1, 0.0), 2.2f + maxR * 0.65f * ease, t * 0.8f, 130, 10, 18, (int) (85 * fade), 2.0f);
    }

    /**
     * 「血海修罗」开阵瞬间：只向四周滚涌铺开一圈贴地血雾浪（无廉价几何圆环）。
     */
    private static void renderDomainOpenFogSurge(
            MatrixStack.Entry we, VertexConsumer fogVc,
            Vec3d camPos, Vector3f camRight, Vector3f camUp, Vector3f camFwd, VfxEvent ev, float t
    ) {
        float ease = 1.0f - (1.0f - t) * (1.0f - t) * (1.0f - t);
        float fade = t < 0.12f ? (t / 0.12f) : MathHelper.clamp((1.0f - t) / 0.88f, 0.0f, 1.0f);
        float r = MathHelper.lerp(ease, 1.8f, ev.scale);

        for (int i = 0; i < 16; i++) {
            float ang = i * (MathHelper.TAU / 16.0f) + t * 0.25f;
            Vec3d pos = ev.from.add(MathHelper.cos(ang) * r, 1.8, MathHelper.sin(ang) * r);
            drawSoftFogBillboard(we, fogVc, camPos, camRight, camUp, camFwd,
                    pos, 5.8f + 2.8f * ease, t * 1.1f + i, 138, 12, 20, (int) (80 * fade), 3.0f);
        }
    }

    /**
     * 领域内协同挥斩：前方空气中凭空斩开 9 格「不死斩」黑红交叉巨型斩痕，滞留血雾中缓缓化烟！
     */
    private static void renderMortalBladeComboSlash(
            MatrixStack matrices, VertexConsumer slashVc, VertexConsumer fogVc,
            Vec3d camPos, Vector3f camRight, Vector3f camUp, Vector3f camFwd, VfxEvent ev, float t
    ) {
        float snap = MathHelper.clamp(t / 0.22f, 0.0f, 1.0f);
        float ease = 1.0f - (1.0f - snap) * (1.0f - snap) * (1.0f - snap);
        float fade = t < 0.10f ? (t / 0.10f) : MathHelper.clamp((1.0f - t) / 0.90f, 0.0f, 1.0f);
        float r = MathHelper.lerp(ease, 2.8f, Math.max(5.5f, ev.scale * 0.80f));

        matrices.push();
        matrices.translate(ev.from.x - camPos.x, ev.from.y - camPos.y, ev.from.z - camPos.z);
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-ev.yawDeg));
        matrices.translate(0.0, 0.0, 1.6 + ease * 2.5);

        matrices.push();
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(-24.0f));
        draw3DInkSlashArc(matrices.peek(), slashVc, r, 1.15f * (1.0f - t * 0.25f), 0.24f, (int) (248 * fade));
        matrices.pop();

        matrices.push();
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(24.0f));
        draw3DInkSlashArc(matrices.peek(), slashVc, r * 0.92f, 0.92f * (1.0f - t * 0.25f), 0.20f, (int) (225 * fade));
        matrices.pop();
        matrices.pop();

        // 斩痕消散后的极淡黑红残烟
        drawSoftFogBillboard(matrices.peek(), fogVc, camPos, camRight, camUp, camFwd,
                ev.to, 2.6f + 2.0f * t, t * 1.1f, 90, 8, 14, (int) (58 * fade), 1.8f);
    }

    /**
     * 「血海归元」终结：收剑纳鞘一瞬，全阵目标身周同时炸开极其利落的黑红十字绝斩（无花哨拉线）。
     */
    private static void renderCrimsonFinaleCrossCut(
            MatrixStack matrices, VertexConsumer slashVc, VertexConsumer fogVc,
            Vec3d camPos, Vector3f camRight, Vector3f camUp, Vector3f camFwd, VfxEvent ev, float t
    ) {
        float snap = MathHelper.clamp(t / 0.20f, 0.0f, 1.0f);
        float ease = 1.0f - (1.0f - snap) * (1.0f - snap) * (1.0f - snap);
        float fade = t < 0.08f ? (t / 0.08f) : MathHelper.clamp((1.0f - t) / 0.92f, 0.0f, 1.0f);
        float slashR = (1.45f + 1.35f * ease) * ev.scale;

        matrices.push();
        matrices.translate(ev.to.x - camPos.x, ev.to.y - camPos.y, ev.to.z - camPos.z);
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-ev.yawDeg));

        matrices.push();
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(-38.0f));
        draw3DInkSlashArc(matrices.peek(), slashVc, slashR, 0.72f * (1.0f - t * 0.25f), 0.18f, (int) (248 * fade));
        matrices.pop();

        matrices.push();
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(38.0f));
        draw3DInkSlashArc(matrices.peek(), slashVc, slashR * 0.94f, 0.62f * (1.0f - t * 0.25f), 0.16f, (int) (235 * fade));
        matrices.pop();
        matrices.pop();

        drawSoftFogBillboard(matrices.peek(), fogVc, camPos, camRight, camUp, camFwd,
                ev.to, (1.4f + 1.5f * t) * ev.scale, t * 1.2f, 115, 10, 16, (int) (72 * fade), 1.2f);
    }

    // ==================== 底层绘制原语 ====================

    private static void drawGroundSwordScar(
            MatrixStack.Entry e, VertexConsumer slashVc,
            float sx, float y, float sz, float yawRad, float length, float halfWidth, int alpha
    ) {
        if (alpha <= 1) return;
        float dx = MathHelper.cos(yawRad) * length * 0.5f;
        float dz = MathHelper.sin(yawRad) * length * 0.5f;
        float nx = -MathHelper.sin(yawRad) * halfWidth;
        float nz = MathHelper.cos(yawRad) * halfWidth;

        slashVc.vertex(e, sx - dx - nx, y, sz - dz - nz).color(255, 255, 255, alpha).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, 0f, 1f, 0f);
        slashVc.vertex(e, sx - dx + nx, y, sz - dz + nz).color(255, 255, 255, alpha).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, 0f, 1f, 0f);
        slashVc.vertex(e, sx + dx + nx, y, sz + dz + nz).color(255, 255, 255, alpha).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, 0f, 1f, 0f);
        slashVc.vertex(e, sx + dx - nx, y, sz + dz - nz).color(255, 255, 255, alpha).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, 0f, 1f, 0f);
    }

    private static void draw3DInkSlashArc(
            MatrixStack.Entry e, VertexConsumer slashVc,
            float radius, float width, float verticalRidge, int alpha
    ) {
        if (alpha <= 1) return;
        int segs = 22;
        float startAng = -MathHelper.PI * 0.48f;
        float endAng = MathHelper.PI * 0.48f;
        for (int i = 0; i < segs; i++) {
            float u0 = (float) i / segs;
            float u1 = (float) (i + 1) / segs;
            float a0 = MathHelper.lerp(u0, startAng, endAng);
            float a1 = MathHelper.lerp(u1, startAng, endAng);
            float w0 = width * MathHelper.sin(u0 * MathHelper.PI);
            float w1 = width * MathHelper.sin(u1 * MathHelper.PI);
            float h0 = verticalRidge * MathHelper.sin(u0 * MathHelper.PI);
            float h1 = verticalRidge * MathHelper.sin(u1 * MathHelper.PI);

            float s0 = MathHelper.sin(a0), c0 = MathHelper.cos(a0);
            float s1 = MathHelper.sin(a1), c1 = MathHelper.cos(a1);
            float rIn0 = radius - w0, rOut0 = radius + w0 * 0.25f;
            float rIn1 = radius - w1, rOut1 = radius + w1 * 0.25f;

            slashVc.vertex(e, s0 * rIn0, h0, c0 * rIn0).color(255, 255, 255, alpha).texture(u0, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, 0f, 1f, 0f);
            slashVc.vertex(e, s0 * rOut0, 0f, c0 * rOut0).color(255, 255, 255, alpha).texture(u0, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, 0f, 1f, 0f);
            slashVc.vertex(e, s1 * rOut1, 0f, c1 * rOut1).color(255, 255, 255, alpha).texture(u1, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, 0f, 1f, 0f);
            slashVc.vertex(e, s1 * rIn1, h1, c1 * rIn1).color(255, 255, 255, alpha).texture(u1, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, 0f, 1f, 0f);

            slashVc.vertex(e, s0 * rOut0, 0f, c0 * rOut0).color(255, 255, 255, alpha).texture(u0, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, 0f, -1f, 0f);
            slashVc.vertex(e, s0 * rIn0, -h0, c0 * rIn0).color(255, 255, 255, alpha).texture(u0, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, 0f, -1f, 0f);
            slashVc.vertex(e, s1 * rIn1, -h1, c1 * rIn1).color(255, 255, 255, alpha).texture(u1, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, 0f, -1f, 0f);
            slashVc.vertex(e, s1 * rOut1, 0f, c1 * rOut1).color(255, 255, 255, alpha).texture(u1, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, 0f, -1f, 0f);
        }
    }

    private static void drawSoftFogBillboard(
            MatrixStack.Entry e, VertexConsumer vc,
            Vec3d camPos, Vector3f camRight, Vector3f camUp, Vector3f camFwd,
            Vec3d worldPos, float radius, float spinRad,
            int r, int g, int b, int alpha, float nearFadeDist
    ) {
        if (alpha <= 1) return;
        double dx = worldPos.x - camPos.x;
        double dy = worldPos.y - camPos.y;
        double dz = worldPos.z - camPos.z;
        double distSq = dx * dx + dy * dy + dz * dz;
        if (distSq < 0.25) return;
        float nearFade = 1.0f;
        if (nearFadeDist > 0.5f && distSq < nearFadeDist * nearFadeDist) {
            float dist = (float) Math.sqrt(distSq);
            nearFade = MathHelper.clamp((dist - 0.5f) / (nearFadeDist - 0.5f), 0.0f, 1.0f);
        }
        int finalA = (int) (alpha * nearFade);
        if (finalA <= 1) return;

        float cs = MathHelper.cos(spinRad);
        float sn = MathHelper.sin(spinRad);
        float rx = (camRight.x * cs + camUp.x * sn) * radius;
        float ry = (camRight.y * cs + camUp.y * sn) * radius;
        float rz = (camRight.z * cs + camUp.z * sn) * radius;

        float ux = (-camRight.x * sn + camUp.x * cs) * radius;
        float uy = (-camRight.y * sn + camUp.y * cs) * radius;
        float uz = (-camRight.z * sn + camUp.z * cs) * radius;

        float cx = (float) dx, cy = (float) dy, cz = (float) dz;
        float nx = -camFwd.x, ny = -camFwd.y, nz = -camFwd.z;

        vc.vertex(e, cx - rx - ux, cy - ry - uy, cz - rz - uz).color(r, g, b, finalA).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, nx, ny, nz);
        vc.vertex(e, cx + rx - ux, cy + ry - uy, cz + rz - uz).color(r, g, b, finalA).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, nx, ny, nz);
        vc.vertex(e, cx + rx + ux, cy + ry + uy, cz + rz + uz).color(r, g, b, finalA).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, nx, ny, nz);
        vc.vertex(e, cx - rx + ux, cy - ry + uy, cz - rz + uz).color(r, g, b, finalA).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, nx, ny, nz);
    }

    private record VfxEvent(
            int kind,
            Vec3d from,
            Vec3d to,
            float yawDeg,
            float scale,
            float durationSec,
            long startNano
    ) {}
}

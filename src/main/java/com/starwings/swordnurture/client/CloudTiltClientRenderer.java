package com.starwings.swordnurture.client;

import com.starwings.swordnurture.network.CloudTiltSwordPayload;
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
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * 「云剑·天倾」380 格修长低空立体云剑 + 135° 贯地竖劈 + 185 格细腻云浪 3D 渲染器（Iris 光影兼容）：
 * <ul>
 *     <li><b>380 格超巨型修长比例</b>：剑长 380 格（1.8x 放大）、修长剑身（宽 32→20 格，长宽比 ~13.5:1）、
 *     65 格尖锐剑锋与 84 格剑格，以 <b>620 块精细分层小云块 + 程序化微粒云纹贴图</b> 雕塑成型，细腻无粗糙多边形感；</li>
 *     <li><b>低空压迫感</b>：剑柄轴心降至 {@code Y + 88}，聚剑期横悬低空（{@code 0°} 水平），抬头即被遮天巨剑笼罩；</li>
 *     <li><b>135° 贯地竖劈全流程</b>：以剑柄为轴从 {@code 0°}（水平）轰然向下竖劈，在 {@code 3.3s} 贯入大地激起百格云浪，
 *     剑身不停继续劈穿大地经 {@code -90°} 一直收势至 {@code -135°}（斜指后下方），在天地间斩出 135° 巨型纯白云弧。</li>
 * </ul>
 */
public final class CloudTiltClientRenderer {
    private static final int FULLBRIGHT = LightmapTextureManager.MAX_LIGHT_COORDINATE;

    private static final float GATHER_SEC = 2.60f;
    private static final float CLEAVE_SEC = 1.60f;
    private static final float CLEAVE_END_SEC = GATHER_SEC + CLEAVE_SEC; // 4.20s 完成 135° 完整劈砍
    private static final float IMPACT_SEC = 3.30f;                       // 3.30s 剑锋贯入大地爆发云浪
    private static final float WAVE_SEC = 4.00f;
    private static final float TOTAL_SEC = IMPACT_SEC + WAVE_SEC;        // 7.30s 总演出

    // 380 格修长巨剑 + 低空 0° -> -135° 贯地竖劈参数
    private static final float SWORD_LENGTH = 380.0f;
    private static final float PIVOT_HEIGHT_OFFSET = 88.0f;
    private static final float START_PITCH_RAD = 0.0f;                                   // 0° 水平悬于低空
    private static final float END_PITCH_RAD = -135.0f * MathHelper.RADIANS_PER_DEGREE;  // -135° 劈穿大地斜收后下

    private static Identifier cloudVoxelTex = null;
    private static Identifier windArcTex = null;
    private static Identifier softWhiteMistTex = null;

    private static final List<CloudVoxel> SWORD_VOXELS = buildFineBlockyCloudSword();
    private static final List<ActiveCloudCleave> ACTIVE = new ArrayList<>();

    private CloudTiltClientRenderer() {
    }

    public static void register() {
        WorldRenderEvents.LAST.register(CloudTiltClientRenderer::onWorldRenderLast);
    }

    public static void onPayload(CloudTiltSwordPayload payload) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.world == null) {
            return;
        }
        Entity caster = mc.world.getEntityById(payload.casterEntityId());
        if (caster instanceof AbstractClientPlayerEntity player) {
            CloudTiltAnimator.playRitual(player);
        }
        ACTIVE.add(new ActiveCloudCleave(
                new Vec3d(payload.originX(), payload.originY(), payload.originZ()),
                new Vec3d(payload.impactX(), payload.impactY(), payload.impactZ()),
                payload.yawDeg(),
                payload.visualWaveRadius(),
                System.nanoTime()
        ));
    }

    private static void ensureTextures(MinecraftClient mc) {
        if (cloudVoxelTex == null) {
            cloudVoxelTex = createCloudVoxelGrainTexture(mc);
        }
        if (windArcTex == null) {
            windArcTex = createCloudSweepArcTexture(mc);
        }
        if (softWhiteMistTex == null) {
            softWhiteMistTex = createSoftWhiteCloudMistTexture(mc);
        }
    }

    /**
     * 程序化生成 128x128 纯白柔边体积云雾贴图（边缘平滑归零无方框，顶面纯白、底面微带淡天青阴影）。
     */
    private static Identifier createSoftWhiteCloudMistTexture(MinecraftClient mc) {
        int size = 128;
        NativeImage img = new NativeImage(size, size, false);
        for (int y = 0; y < size; y++) {
            float ny = (y + 0.5f) / size * 2.0f - 1.0f;
            for (int x = 0; x < size; x++) {
                float nx = (x + 0.5f) / size * 2.0f - 1.0f;
                float r = MathHelper.sqrt(nx * nx + ny * ny);
                if (r >= 0.95f) {
                    img.setColor(x, y, 0);
                    continue;
                }
                float radial = 1.0f - MathHelper.clamp(r / 0.95f, 0.0f, 1.0f);
                radial = radial * radial * (3.0f - 2.0f * radial);
                float edgeSoft = MathHelper.clamp((0.95f - r) * 3.2f, 0.0f, 1.0f);

                float n1 = valueNoise(x * 0.058f, y * 0.058f, 43);
                float n2 = valueNoise(x * 0.13f, y * 0.13f, 97);
                float n3 = valueNoise(x * 0.25f, y * 0.25f, 163);
                float billow = n1 * 0.55f + n2 * 0.30f + n3 * 0.15f;

                float alphaF = MathHelper.clamp(radial * (0.52f + 0.78f * billow) * edgeSoft, 0.0f, 1.0f);
                // 偏白积云光照：顶面纯雪白，底面仅轻微淡蓝灰增强立体层次
                float light = MathHelper.clamp(0.90f - ny * 0.08f + billow * 0.08f, 0.80f, 1.0f);
                int cr = MathHelper.clamp((int) (light * 255.0f), 205, 255);
                int cg = MathHelper.clamp((int) (light * 254.0f + 1.0f), 210, 255);
                int cb = MathHelper.clamp((int) (light * 250.0f + 5.0f), 222, 255);
                int a = MathHelper.clamp((int) (alphaF * 255.0f), 0, 255);
                if (a < 8) {
                    img.setColor(x, y, 0);
                } else {
                    img.setColor(x, y, (a << 24) | (cb << 16) | (cg << 8) | cr);
                }
            }
        }
        NativeImageBackedTexture tex = new NativeImageBackedTexture(img);
        tex.setFilter(true, false);
        return mc.getTextureManager().registerDynamicTexture("swordnurture_soft_white_cloud_mist", tex);
    }

    /**
     * 程序化生成 64x64 细腻偏白云块肌理贴图：
     * 柔化立方体边缘的生硬塑料多边形感，赋予每个云块细腻的积云明暗颗粒与微微柔化的边界。
     */
    private static Identifier createCloudVoxelGrainTexture(MinecraftClient mc) {
        int size = 64;
        NativeImage img = new NativeImage(size, size, false);
        for (int y = 0; y < size; y++) {
            float ny = Math.abs((y + 0.5f) / size * 2.0f - 1.0f);
            for (int x = 0; x < size; x++) {
                float nx = Math.abs((x + 0.5f) / size * 2.0f - 1.0f);
                float n1 = valueNoise(x * 0.14f, y * 0.14f, 67);
                float n2 = valueNoise(x * 0.30f, y * 0.30f, 131);
                float grain = 0.88f + 0.12f * (n1 * 0.65f + n2 * 0.35f);
                // 边缘略微柔和过渡，保留 MC 方块形态但消除尖锐锯齿感
                float edge = Math.max(nx, ny);
                float edgeAlpha = edge > 0.84f ? MathHelper.lerp((edge - 0.84f) / 0.16f, 1.0f, 0.74f) : 1.0f;

                int c = MathHelper.clamp((int) (grain * 255.0f), 218, 255);
                int a = MathHelper.clamp((int) (edgeAlpha * 255.0f), 170, 255);
                img.setColor(x, y, (a << 24) | (c << 16) | (c << 8) | c);
            }
        }
        NativeImageBackedTexture tex = new NativeImageBackedTexture(img);
        tex.setFilter(true, false);
        return mc.getTextureManager().registerDynamicTexture("swordnurture_cloud_voxel_grain", tex);
    }

    /**
     * 程序化生成 128x64 纯白云弧/气流拖尾贴图。
     */
    private static Identifier createCloudSweepArcTexture(MinecraftClient mc) {
        int w = 128;
        int h = 64;
        NativeImage img = new NativeImage(w, h, false);
        for (int y = 0; y < h; y++) {
            float v = (y + 0.5f) / h;
            float vProfile = v > 0.74f
                    ? Math.max(0.0f, 1.0f - ((v - 0.74f) / 0.26f) * ((v - 0.74f) / 0.26f))
                    : (v / 0.74f) * (v / 0.74f);
            for (int x = 0; x < w; x++) {
                float u = (x + 0.5f) / w;
                float uFade = (float) Math.pow(Math.max(0.0f, MathHelper.sin(u * MathHelper.PI)), 0.65);
                float streak = 0.62f + 0.38f * valueNoise(x * 0.16f, y * 0.30f, 307);
                int a = MathHelper.clamp((int) (uFade * vProfile * streak * 255.0f), 0, 255);
                img.setColor(x, y, (a << 24) | 0x00FFFFFF);
            }
        }
        NativeImageBackedTexture tex = new NativeImageBackedTexture(img);
        tex.setFilter(true, false);
        return mc.getTextureManager().registerDynamicTexture("swordnurture_cloud_sweep_arc", tex);
    }

    /**
     * 预构建 620 块精细分层 3D 云块组成的 380 格修长云剑骨架：
     * <ul>
     *     <li>长宽比 ~13.5:1（总长 380，剑宽 32 → 20，剑厚 16 → 10，剑格 84 格）；</li>
     *     <li>更小、更密、阶梯过渡更细腻的云块排布 + 刃缘细碎蓬松微云簇，彻底告别粗糙大块多边形感。</li>
     * </ul>
     */
    private static List<CloudVoxel> buildFineBlockyCloudSword() {
        List<CloudVoxel> list = new ArrayList<>(640);
        int idx = 0;

        // 1. 剑首与修长剑柄（ls = 0 ~ 56，62 块）
        for (int i = 0; i < 62; i++) {
            float u = i / 61.0f;
            float ls = u * 56.0f;
            boolean pommel = u < 0.18f;
            float spread = pommel ? 7.0f : 3.6f;
            float ang = i * 2.39996f;
            float lx = MathHelper.cos(ang) * spread * (0.35f + 0.65f * hash1(idx++));
            float lt = MathHelper.sin(ang) * spread * (0.35f + 0.65f * hash1(idx++));
            float sBase = pommel ? 5.2f : 3.4f + hash1(idx++) * 1.4f;
            list.add(new CloudVoxel(ls, lt, lx, sBase, sBase * 1.15f, sBase, hash1(idx++), 0.05f + u * 0.12f, false));
        }

        // 2. 细腻阶梯云剑格（ls = 54 ~ 68，lt = -42 ~ +42，92 块）
        for (int i = 0; i < 92; i++) {
            float s = (i / 91.0f) * 2.0f - 1.0f;
            float absS = Math.abs(s);
            float lt = s * 42.0f;
            float ls = 61.0f + absS * absS * 7.0f + (hash1(idx++) - 0.5f) * 4.5f;
            float lx = (hash1(idx++) - 0.5f) * 11.5f * (1.0f - absS * 0.45f);
            float hx = MathHelper.lerp(absS, 5.2f, 2.8f) + hash1(idx++) * 1.4f;
            float hy = MathHelper.lerp(absS, 4.8f, 2.6f) + hash1(idx++) * 1.3f;
            float hz = MathHelper.lerp(absS, 5.6f, 3.0f) + hash1(idx++) * 1.4f;
            list.add(new CloudVoxel(ls, lt, lx, hx, hy, hz, hash1(idx++), 0.16f + absS * 0.16f, absS > 0.60f));
        }

        // 3. 修长剑身主体（ls = 68 ~ 316，384 块：7 层细分通道，精细雕琢剑脊与蓬松云刃）
        for (int i = 0; i < 384; i++) {
            float u = i / 383.0f; // 0 = 剑格端，1 = 剑尖端
            float ls = MathHelper.lerp(u, 68.0f, 316.0f);
            float halfBladeW = MathHelper.lerp(u, 16.0f, 10.5f); // 剑宽 32 -> 21 格，非常修长挺拔
            float halfThick = MathHelper.lerp(u, 8.2f, 5.0f);    // 剑厚 16.4 -> 10 格
            int lane = i % 7; // 0:中脊, 1/2:内厚肉, 3/4:外斜刃, 5/6:刃缘细腻微云簇
            float lt, lx, hx, hy, hz;
            boolean edge;
            if (lane == 0) {
                lt = (hash1(idx++) - 0.5f) * 3.0f;
                lx = (hash1(idx++) - 0.5f) * halfThick * 1.25f;
                hx = 4.6f + hash1(idx++) * 1.8f;
                hy = 6.4f + hash1(idx++) * 2.6f;
                hz = 4.8f + hash1(idx++) * 1.9f;
                edge = false;
            } else if (lane == 1 || lane == 2) {
                float sign = (lane == 1) ? 1.0f : -1.0f;
                lt = sign * halfBladeW * (0.34f + 0.18f * hash1(idx++));
                lx = (hash1(idx++) - 0.5f) * halfThick * 1.05f;
                hx = 3.8f + hash1(idx++) * 1.6f;
                hy = 5.6f + hash1(idx++) * 2.4f;
                hz = 4.2f + hash1(idx++) * 1.7f;
                edge = false;
            } else if (lane == 3 || lane == 4) {
                float sign = (lane == 3) ? 1.0f : -1.0f;
                lt = sign * halfBladeW * (0.68f + 0.16f * hash1(idx++));
                lx = (hash1(idx++) - 0.5f) * halfThick * 0.65f;
                hx = 2.8f + hash1(idx++) * 1.3f;
                hy = 4.8f + hash1(idx++) * 2.0f;
                hz = 3.4f + hash1(idx++) * 1.5f;
                edge = true;
            } else {
                // 最外侧细碎蓬松微云簇（打破笔直硬边，营造细腻的云雾边界感）
                float sign = (lane == 5) ? 1.0f : -1.0f;
                lt = sign * halfBladeW * (0.94f + 0.18f * hash1(idx++));
                lx = (hash1(idx++) - 0.5f) * halfThick * 0.45f;
                hx = 1.9f + hash1(idx++) * 1.1f;
                hy = 3.6f + hash1(idx++) * 1.6f;
                hz = 2.4f + hash1(idx++) * 1.2f;
                edge = true;
            }
            float gatherOrder = 0.20f + u * 0.58f + (edge ? 0.10f : 0.0f);
            list.add(new CloudVoxel(ls, lt, lx, hx, hy, hz, hash1(idx++), MathHelper.clamp(gatherOrder, 0.05f, 0.96f), edge));
        }

        // 4. 64 格修长锐利云剑尖（ls = 316 ~ 380，82 块）
        for (int i = 0; i < 82; i++) {
            float u = i / 81.0f;
            float ls = MathHelper.lerp(u, 316.0f, SWORD_LENGTH);
            float remain = 1.0f - u;
            float sign = (i % 2 == 0) ? 1.0f : -1.0f;
            float lt = (i % 3 == 0) ? 0.0f : sign * (remain * 10.5f) * (0.40f + 0.52f * hash1(idx++));
            float lx = (hash1(idx++) - 0.5f) * (remain * 5.0f);
            float sBase = MathHelper.lerp(u, 4.4f, 1.5f);
            list.add(new CloudVoxel(ls, lt, lx, sBase * 0.85f, sBase * 1.25f, sBase, hash1(idx++), 0.72f + u * 0.24f, true));
        }

        return list;
    }

    private static float hash1(int n) {
        int x = (n ^ 61) ^ (n >>> 16);
        x = x + (x << 3);
        x = x ^ (x >>> 4);
        x = x * 0x27d4eb2d;
        x = x ^ (x >>> 15);
        return (x & 0x7FFFFFFF) / (float) 0x7FFFFFFF;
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

    private static void onWorldRenderLast(WorldRenderContext context) {
        if (ACTIVE.isEmpty()) {
            return;
        }
        MinecraftClient mc = MinecraftClient.getInstance();
        MatrixStack matrices = context.matrixStack();
        VertexConsumerProvider consumers = context.consumers();
        if (mc.world == null || matrices == null || consumers == null) {
            ACTIVE.clear();
            return;
        }

        ensureTextures(mc);

        Camera camera = context.camera();
        Vec3d camPos = camera.getPos();
        Vector3f camFwd = new Vector3f(camera.getHorizontalPlane());
        Vector3f camUp = new Vector3f(camera.getVerticalPlane());
        Vector3f camRight = new Vector3f(camFwd).cross(camUp).normalize();
        long now = System.nanoTime();

        RenderLayer boxLayer = RenderLayer.getEntityTranslucent(cloudVoxelTex, false);
        RenderLayer arcLayer = ModRenderLayers.translucentNoDepth(windArcTex);
        RenderLayer mistLayer = ModRenderLayers.translucentNoDepth(softWhiteMistTex);
        VertexConsumer boxVc = consumers.getBuffer(boxLayer);
        VertexConsumer arcVc = consumers.getBuffer(arcLayer);
        VertexConsumer mistVc = consumers.getBuffer(mistLayer);
        MatrixStack.Entry worldEntry = matrices.peek();

        Iterator<ActiveCloudCleave> it = ACTIVE.iterator();
        while (it.hasNext()) {
            ActiveCloudCleave ev = it.next();
            float ageSec = (float) ((now - ev.startNano) / 1_000_000_000.0);
            if (ageSec >= TOTAL_SEC) {
                it.remove();
                continue;
            }
            if (ev.impact.squaredDistanceTo(camPos) > 560.0 * 560.0) {
                continue;
            }
            renderCloudTiltEvent(worldEntry, boxVc, arcVc, mistVc, camPos, camRight, camUp, camFwd, ev, ageSec);
        }

        if (consumers instanceof VertexConsumerProvider.Immediate immediate) {
            immediate.draw(boxLayer);
            immediate.draw(arcLayer);
            immediate.draw(mistLayer);
        }
    }

    private static void renderCloudTiltEvent(
            MatrixStack.Entry e,
            VertexConsumer boxVc,
            VertexConsumer arcVc,
            VertexConsumer mistVc,
            Vec3d camPos,
            Vector3f camRight,
            Vector3f camUp,
            Vector3f camFwd,
            ActiveCloudCleave ev,
            float ageSec
    ) {
        float yawRad = ev.yawDeg * MathHelper.RADIANS_PER_DEGREE;
        Vec3d fwd = new Vec3d(-MathHelper.sin(yawRad), 0.0, MathHelper.cos(yawRad)).normalize();
        Vec3d right = new Vec3d(-fwd.z, 0.0, fwd.x).normalize();
        Vec3d up = new Vec3d(0.0, 1.0, 0.0);

        float gatherT = MathHelper.clamp(ageSec / GATHER_SEC, 0.0f, 1.0f);
        float cleaveT = MathHelper.clamp((ageSec - GATHER_SEC) / CLEAVE_SEC, 0.0f, 1.0f);
        float waveT = MathHelper.clamp((ageSec - IMPACT_SEC) / WAVE_SEC, 0.0f, 1.0f);

        // 降低高度增强压迫感：剑柄轴心位于施法者前方 26 格、仅高出 88 格的低空！
        // 聚剑时 380 格巨剑水平（0°）压顶横亘低空；随后沿 0° -> -90°(劈穿大地) -> -135°(收势后下方) 完整挥斩！
        Vec3d hiltPivot = ev.origin.add(fwd.multiply(26.0)).add(0.0, PIVOT_HEIGHT_OFFSET, 0.0);

        // 重力加速入地 + 顺势扫穿大地的平滑收势曲线
        float cleaveEase;
        float cleaveVel;
        if (cleaveT < 0.5f) {
            float u = cleaveT * 2.0f;
            cleaveEase = 0.5f * u * u * u;
            cleaveVel = 3.0f * u * u;
        } else {
            float u = (cleaveT - 0.5f) * 2.0f;
            float inv = 1.0f - u;
            cleaveEase = 1.0f - 0.5f * inv * inv * inv;
            cleaveVel = 3.0f * inv * inv;
        }
        float curPitch = MathHelper.lerp(cleaveEase, START_PITCH_RAD, END_PITCH_RAD);

        // 聚剑尾声低空蓄势微颤
        float tremor = (ageSec > 1.85f && ageSec < GATHER_SEC + 0.15f)
                ? MathHelper.sin(ageSec * 44.0f) * 0.9f * MathHelper.clamp((ageSec - 1.85f) / 0.75f, 0.0f, 1.0f)
                : 0.0f;
        Vec3d activePivot = hiltPivot.add(right.multiply(tremor));

        // 剑局部右手正交基：
        // axisS: 沿剑柄指向剑尖
        // axisT: 在竖劈平面内垂直于剑身（指向下劈前锋方向）
        // axisX: 横向剑厚方向 (= axisS × axisT)
        Vec3d axisS = fwd.multiply(MathHelper.cos(curPitch)).add(up.multiply(MathHelper.sin(curPitch))).normalize();
        Vec3d axisT = fwd.multiply(MathHelper.sin(curPitch)).add(up.multiply(-MathHelper.cos(curPitch))).normalize();
        Vec3d axisX = axisS.crossProduct(axisT).normalize();

        // ==================== 阶段 1：低空云海聚剑流带与方块云漩涡 ====================
        if (ageSec < IMPACT_SEC + 0.4f) {
            float skyFade = ageSec < GATHER_SEC
                    ? MathHelper.clamp(ageSec / 0.45f, 0.0f, 1.0f)
                    : MathHelper.clamp(1.0f - (ageSec - GATHER_SEC) / 1.1f, 0.0f, 1.0f);
            Vec3d skyMid = activePivot.add(axisS.multiply(SWORD_LENGTH * 0.38));
            renderSkyGatheringBlockyVortex(e, boxVc, arcVc, camPos, skyMid, ageSec, gatherT, skyFade);
        }

        // ==================== 阶段 1 & 2 & 收势溃散：620 块细腻 380 格云剑本体 ====================
        // 直到 135° 劈砍完全结束（4.2s）后才开始自剑尖向剑首溃散（4.2s ~ 6.2s）
        if (ageSec < CLEAVE_END_SEC + 2.0f) {
            float dissolveT = MathHelper.clamp((ageSec - CLEAVE_END_SEC) / 2.0f, 0.0f, 1.0f);
            renderFineCloudSword(
                    e, boxVc, camPos,
                    activePivot, axisS, axisT, axisX,
                    ageSec, gatherT, cleaveVel, dissolveT
            );
        }

        // ==================== 阶段 2 & 3初：135° 横贯天地巨型弯月白云竖劈斩弧 ====================
        if (cleaveT > 0.05f && ageSec < CLEAVE_END_SEC + 1.6f) {
            float arcFade = ageSec < CLEAVE_END_SEC
                    ? MathHelper.clamp((cleaveT - 0.05f) / 0.20f, 0.0f, 1.0f)
                    : MathHelper.clamp(1.0f - (ageSec - CLEAVE_END_SEC) / 1.6f, 0.0f, 1.0f);
            renderGiant135CleaveCloudArc(e, arcVc, boxVc, camPos, activePivot, fwd, up, right, curPitch, arcFade, ageSec);
        }

        // ==================== 阶段 3：纯体积流体云爆（零方块：3D 弧形风墙 + 柔边纯白体积云涛 + 放射气流 + 冲天白雾柱） ====================
        if (ageSec >= IMPACT_SEC) {
            renderVolumetricFluidCloudWave(
                    e, arcVc, mistVc, camPos, camRight, camUp, camFwd,
                    ev.impact, fwd, right, ev.visualWaveRadius, waveT, ageSec
            );
        }
    }

    /**
     * 重点 1：云霄聚剑 —— 18 条百格螺旋白云流带 + 48 块细腻高空云方阵。
     */
    private static void renderSkyGatheringBlockyVortex(
            MatrixStack.Entry e, VertexConsumer boxVc, VertexConsumer arcVc,
            Vec3d camPos, Vec3d skyCenter, float ageSec, float gatherT, float fade
    ) {
        if (fade <= 0.01f) return;

        int streamCount = 18;
        for (int s = 0; s < streamCount; s++) {
            float baseAng = s * (MathHelper.TAU / streamCount) + ageSec * 0.55f;
            float yOff = ((s % 5) - 2) * 16.0f;
            int segs = 12;
            Vec3d prev = null;
            for (int i = 0; i <= segs; i++) {
                float u = (float) i / segs;
                float r = MathHelper.lerp(u, 220.0f * (1.0f - gatherT * 0.35f), 16.0f);
                float ang = baseAng + u * 2.2f;
                float py = yOff * (1.0f - u * 0.6f) + MathHelper.sin(u * MathHelper.PI) * 12.0f;
                Vec3d cur = skyCenter.add(MathHelper.cos(ang) * r, py, MathHelper.sin(ang) * r);
                if (prev != null) {
                    float w = MathHelper.lerp(u, 11.5f, 3.2f) * MathHelper.sin(u * MathHelper.PI);
                    int a = (int) (155 * fade * MathHelper.sin(u * MathHelper.PI));
                    drawWhiteRibbonSegment(e, arcVc, camPos, prev, cur, w, a, (float) i / segs);
                }
                prev = cur;
            }
        }

        int ringBlocks = 48;
        for (int i = 0; i < ringBlocks; i++) {
            float ang = i * (MathHelper.TAU / ringBlocks) + ageSec * (0.24f + (i % 3) * 0.04f);
            float r = (95.0f + (i % 5) * 16.0f) * (1.18f - gatherT * 0.22f);
            float py = MathHelper.sin(ageSec * 1.5f + i) * 8.0f + ((i % 3) - 1) * 9.0f;
            Vec3d p = skyCenter.add(MathHelper.cos(ang) * r, py, MathHelper.sin(ang) * r);
            float hx = 10.5f + (i % 4) * 3.2f;
            float hy = 4.2f + (i % 3) * 1.6f;
            float hz = 9.5f + ((i + 2) % 4) * 3.0f;
            drawAxisAlignedCloudBox(e, boxVc, camPos, p, hx, hy, hz, (int) (180 * fade), 1.0f);
        }
    }

    /**
     * 重点 2：620 块细腻偏白云块构成 380 格修长云剑 + 活态沸腾 + 135° 贯地竖劈剥离云块尾流。
     */
    private static void renderFineCloudSword(
            MatrixStack.Entry e, VertexConsumer boxVc, Vec3d camPos,
            Vec3d pivot, Vec3d axisS, Vec3d axisT, Vec3d axisX,
            float ageSec, float gatherT, float cleaveVel, float dissolveT
    ) {
        for (int i = 0; i < SWORD_VOXELS.size(); i++) {
            CloudVoxel v = SWORD_VOXELS.get(i);

            float localGather = MathHelper.clamp((gatherT - v.gatherOrder * 0.45f) / 0.55f, 0.0f, 1.0f);
            if (localGather <= 0.01f) {
                continue;
            }
            float gEase = 1.0f - (1.0f - localGather) * (1.0f - localGather) * (1.0f - localGather);

            float tipRatio = 1.0f - MathHelper.clamp(v.ls / SWORD_LENGTH, 0.0f, 1.0f);
            float localDissolve = MathHelper.clamp(dissolveT * 1.55f - tipRatio * 0.55f, 0.0f, 1.0f);
            if (localDissolve >= 0.99f) {
                continue;
            }

            // 细腻沸腾呼吸与微漂
            float boil = ageSec * (2.6f + v.seed * 1.8f) + i * 0.59f;
            float breath = 1.0f + MathHelper.sin(boil) * 0.13f;
            float driftS = MathHelper.sin(boil * 0.8f) * 1.6f;
            float driftT = MathHelper.cos(boil * 0.65f) * 0.95f;

            Vec3d targetPos = pivot
                    .add(axisS.multiply(v.ls + driftS))
                    .add(axisT.multiply(v.lt + driftT))
                    .add(axisX.multiply(v.lx));

            Vec3d worldPos = targetPos;
            if (gEase < 0.999f) {
                float flyDist = (1.0f - gEase) * (140.0f + v.seed * 95.0f);
                float spiralAng = v.seed * MathHelper.TAU + (1.0f - gEase) * 2.8f;
                worldPos = targetPos.add(
                        MathHelper.cos(spiralAng) * flyDist,
                        (1.0f - gEase) * 26.0f,
                        MathHelper.sin(spiralAng) * flyDist
                );
            }

            if (localDissolve > 0.001f) {
                float dEase = 1.0f - (1.0f - localDissolve) * (1.0f - localDissolve);
                float burstAng = v.seed * MathHelper.TAU;
                float burstR = dEase * (36.0f + v.seed * 38.0f);
                worldPos = worldPos.add(
                        MathHelper.cos(burstAng) * burstR,
                        dEase * (14.0f + v.seed * 20.0f),
                        MathHelper.sin(burstAng) * burstR
                );
            }

            float scale = breath * MathHelper.lerp(gEase, 0.45f, 1.0f) * (1.0f + localDissolve * 0.55f);
            float alphaF = gEase * (1.0f - localDissolve);
            int alpha = MathHelper.clamp((int) ((v.edge ? 195 : 238) * alphaF), 0, 245);

            drawOrientedCloudBox(e, boxVc, camPos, worldPos, axisS, axisT, axisX,
                    v.hy * scale, v.hz * scale, v.hx * scale, alpha, v.edge ? 1.0f : 0.985f);

            // 高速竖劈期间的「蓬松云块剥离尾流」（每第 4 块向 -axisT 扯出 2 块翻飞细碎云块）
            if (cleaveVel > 0.14f && localDissolve < 0.15f && (i % 4 == 0)) {
                float radialSpeed = cleaveVel * MathHelper.clamp(v.ls / SWORD_LENGTH, 0.25f, 1.0f);
                for (int trail = 1; trail <= 2; trail++) {
                    float lag = trail * (10.0f + 26.0f * radialSpeed);
                    Vec3d trailPos = worldPos
                            .add(axisT.multiply(-lag))
                            .add(axisS.multiply((v.seed - 0.5f) * 5.0f * trail))
                            .add(axisX.multiply((v.seed - 0.5f) * 7.0f * trail));
                    float ts = scale * (0.76f - trail * 0.22f);
                    int ta = MathHelper.clamp((int) (alpha * (0.55f / trail) * Math.min(1.0f, cleaveVel)), 0, 168);
                    drawAxisAlignedCloudBox(e, boxVc, camPos, trailPos,
                            v.hx * ts, v.hy * ts * 0.85f, v.hz * ts, ta, 1.0f);
                }
            }
        }
    }

    /**
     * 135° 贯地竖劈「横贯天地巨型弯月白云斩弧」+ 细腻碎云块 + 天光云电。
     */
    private static void renderGiant135CleaveCloudArc(
            MatrixStack.Entry e, VertexConsumer arcVc, VertexConsumer boxVc, Vec3d camPos,
            Vec3d pivot, Vec3d fwd, Vec3d up, Vec3d right,
            float curPitchRad, float fade, float ageSec
    ) {
        if (fade <= 0.01f) return;

        int segs = 36;
        float arcStart = START_PITCH_RAD;
        float arcEnd = curPitchRad;
        if (arcStart > arcEnd + 0.04f) {
            float rInner = SWORD_LENGTH * 0.52f;
            float rOuter = SWORD_LENGTH * 1.03f;
            int alpha = (int) (210 * fade);

            for (int i = 0; i < segs; i++) {
                float u0 = (float) i / segs;
                float u1 = (float) (i + 1) / segs;
                float a0 = MathHelper.lerp(u0, arcStart, arcEnd);
                float a1 = MathHelper.lerp(u1, arcStart, arcEnd);
                Vec3d d0 = fwd.multiply(MathHelper.cos(a0)).add(up.multiply(MathHelper.sin(a0)));
                Vec3d d1 = fwd.multiply(MathHelper.cos(a1)).add(up.multiply(MathHelper.sin(a1)));

                for (int side = -1; side <= 1; side += 2) {
                    Vec3d sideOff = right.multiply(side * 5.0);
                    Vec3d pIn0 = pivot.add(d0.multiply(rInner)).add(sideOff).subtract(camPos);
                    Vec3d pOut0 = pivot.add(d0.multiply(rOuter)).add(sideOff).subtract(camPos);
                    Vec3d pOut1 = pivot.add(d1.multiply(rOuter)).add(sideOff).subtract(camPos);
                    Vec3d pIn1 = pivot.add(d1.multiply(rInner)).add(sideOff).subtract(camPos);

                    int segA = (int) (alpha * MathHelper.sin(u0 * MathHelper.PI * 0.85f + 0.15f));
                    if (side > 0) {
                        arcVc.vertex(e, (float) pIn0.x, (float) pIn0.y, (float) pIn0.z).color(246, 250, 255, segA).texture(u0, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, 0f, 1f, 0f);
                        arcVc.vertex(e, (float) pOut0.x, (float) pOut0.y, (float) pOut0.z).color(255, 255, 255, segA).texture(u0, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, 0f, 1f, 0f);
                        arcVc.vertex(e, (float) pOut1.x, (float) pOut1.y, (float) pOut1.z).color(255, 255, 255, segA).texture(u1, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, 0f, 1f, 0f);
                        arcVc.vertex(e, (float) pIn1.x, (float) pIn1.y, (float) pIn1.z).color(246, 250, 255, segA).texture(u1, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, 0f, 1f, 0f);
                    } else {
                        arcVc.vertex(e, (float) pOut0.x, (float) pOut0.y, (float) pOut0.z).color(255, 255, 255, segA).texture(u0, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, 0f, 1f, 0f);
                        arcVc.vertex(e, (float) pIn0.x, (float) pIn0.y, (float) pIn0.z).color(246, 250, 255, segA).texture(u0, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, 0f, 1f, 0f);
                        arcVc.vertex(e, (float) pIn1.x, (float) pIn1.y, (float) pIn1.z).color(246, 250, 255, segA).texture(u1, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, 0f, 1f, 0f);
                        arcVc.vertex(e, (float) pOut1.x, (float) pOut1.y, (float) pOut1.z).color(255, 255, 255, segA).texture(u1, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, 0f, 1f, 0f);
                    }
                }
            }

            // 沿 135° 斩弧崩飞的 42 块细腻大小交错纯白云块
            for (int k = 0; k < 42; k++) {
                float u = (k + 0.5f) / 42.0f;
                float a = MathHelper.lerp(u, arcStart, arcEnd);
                Vec3d d = fwd.multiply(MathHelper.cos(a)).add(up.multiply(MathHelper.sin(a)));
                float r = MathHelper.lerp((k % 4) / 3.0f, SWORD_LENGTH * 0.72f, SWORD_LENGTH * 1.05f);
                float sideSpread = ((k % 2 == 0) ? 1f : -1f) * (6.0f + (k % 5) * 4.2f);
                Vec3d pos = pivot.add(d.multiply(r)).add(right.multiply(sideSpread));
                float sz = 5.5f + (k % 4) * 2.4f;
                drawAxisAlignedCloudBox(e, boxVc, camPos, pos, sz, sz * 0.75f, sz, (int) (185 * fade * (0.4f + 0.6f * u)), 1.0f);
            }

            // 细碎淡白金天际折线云电
            int bolts = 4;
            int boltSeed = MathHelper.floor(ageSec * 14.0f);
            for (int b = 0; b < bolts; b++) {
                float uStart = 0.12f + b * 0.20f;
                float uEnd = Math.min(0.98f, uStart + 0.30f);
                Vec3d prev = null;
                for (int j = 0; j <= 6; j++) {
                    float f = j / 6.0f;
                    float a = MathHelper.lerp(MathHelper.lerp(f, uStart, uEnd), arcStart, arcEnd);
                    Vec3d d = fwd.multiply(MathHelper.cos(a)).add(up.multiply(MathHelper.sin(a)));
                    float r = SWORD_LENGTH * (0.65f + 0.32f * hash1(boltSeed * 31 + b * 17 + j));
                    float lat = (hash1(boltSeed * 19 + b * 13 + j) - 0.5f) * 28.0f;
                    Vec3d cur = pivot.add(d.multiply(r)).add(right.multiply(lat));
                    if (prev != null) {
                        drawWhiteRibbonSegment(e, arcVc, camPos, prev, cur, 1.5f, (int) (195 * fade), f);
                    }
                    prev = cur;
                }
            }
        }
    }

    /**
     * 纯体积流体云爆（云浪彻底零方块）：
     * <ul>
     *     <li>2 道连续 3D 前倾弧形疾风波浪墙（紧贴地面急速推展至 185 格）；</li>
     *     <li>116 团高密度柔边偏白体积云涛（贴地前锋滚云 + 高达 32 格的翻卷浪冠），紧密重叠连成真实大气云爆墙；</li>
     *     <li>24 条贴地放射状高速白风气流丝带 + 劈入瞬间沿剑切面掀起的双翼白雾幕；</li>
     *     <li>32 团柔边白云升腾至 95 格高空的巨型纯白蘑菇/铁砧云雾柱。</li>
     * </ul>
     */
    private static void renderVolumetricFluidCloudWave(
            MatrixStack.Entry e, VertexConsumer arcVc, VertexConsumer mistVc,
            Vec3d camPos, Vector3f camRight, Vector3f camUp, Vector3f camFwd,
            Vec3d impact, Vec3d fwd, Vec3d right, float maxRadius, float waveT, float ageSec
    ) {
        if (waveT >= 1.0f) return;

        float ease = 1.0f - (1.0f - waveT) * (1.0f - waveT);
        float frontR = MathHelper.lerp(ease, 6.0f, maxRadius);
        float fade = waveT < 0.08f
                ? (waveT / 0.08f)
                : MathHelper.clamp((1.0f - waveT) / 0.76f, 0.0f, 1.0f);

        // 1. 双层连续 3D 前倾弧形疾风波浪墙（横截面呈向前拍击的弧形曲面，零方块硬边）
        if (waveT < 0.88f) {
            float wallFade = fade * MathHelper.clamp((0.88f - waveT) / 0.35f, 0.0f, 1.0f);
            drawCurvedWindWaveWall(e, arcVc, camPos, impact, frontR + 5.0f, MathHelper.lerp(waveT, 16.0f, 9.5f), 72, ageSec * 0.32f, (int) (185 * wallFade));
            drawCurvedWindWaveWall(e, arcVc, camPos, impact, Math.max(4.0f, frontR * 0.74f), MathHelper.lerp(waveT, 11.5f, 6.5f), 60, -ageSec * 0.28f, (int) (135 * wallFade));
            drawGroundGustRing(e, arcVc, camPos, impact, Math.max(2.0f, frontR - 14.0f), frontR + 10.0f, 1.1f, 80, ageSec * 0.35f, (int) (170 * wallFade));
        }

        // 2. 24 条贴地放射状高速白风气流丝带（从落点向外狂飙，强化“气浪”速度感）
        if (waveT < 0.78f) {
            float streakFade = fade * MathHelper.clamp((0.78f - waveT) / 0.30f, 0.0f, 1.0f);
            int streakCount = 24;
            for (int i = 0; i < streakCount; i++) {
                float ang = i * (MathHelper.TAU / streakCount) + MathHelper.sin(i * 2.1f) * 0.06f;
                float rHead = frontR + 6.0f + (i % 3) * 4.5f;
                float rTail = Math.max(2.0f, rHead - (26.0f + (i % 4) * 8.0f));
                double y = impact.y + 1.8 + (i % 3) * 1.4;
                Vec3d pTail = new Vec3d(impact.x + MathHelper.cos(ang) * rTail, y, impact.z + MathHelper.sin(ang) * rTail);
                Vec3d pHead = new Vec3d(impact.x + MathHelper.cos(ang) * rHead, y + 1.2, impact.z + MathHelper.sin(ang) * rHead);
                drawWhiteRibbonSegment(e, arcVc, camPos, pTail, pHead, 3.2f + (i % 3) * 1.1f, (int) (145 * streakFade), 0.25f);
            }
        }

        // 3. 第一层：贴地高速滚涌的 64 团纯白柔边体积云涛前锋（紧密交叠连成滔天云墙）
        int frontCount = 64;
        for (int i = 0; i < frontCount; i++) {
            float ang = i * (MathHelper.TAU / frontCount) + MathHelper.sin(i * 1.7f) * 0.025f;
            float rJitter = MathHelper.sin(i * 3.1f + ageSec * 2.2f) * 4.2f;
            double r = Math.max(3.5, frontR + rJitter);
            double wx = impact.x + MathHelper.cos(ang) * r;
            double wz = impact.z + MathHelper.sin(ang) * r;
            double wy = impact.y + MathHelper.lerp(waveT, 4.5, 11.5) + MathHelper.sin(i * 2.3f + ageSec * 2.6f) * 2.6;

            float puffR = MathHelper.lerp(waveT, 13.5f, 25.0f) + (i % 4) * 2.8f;
            float spin = ageSec * (1.1f + (i % 3) * 0.28f) * ((i % 2 == 0) ? 1f : -1f) + i * 0.9f;
            int a = (int) (145 * fade);
            drawSoftWhiteMistBillboard(e, mistVc, camPos, camRight, camUp, camFwd,
                    new Vec3d(wx, wy, wz), puffR, spin, 255, 255, 255, a, 5.5f);
        }

        // 4. 第二层：后上方高耸翻卷的 52 团浪冠柔边白云（浪高达 33 格，形成立体卷浪云爆！）
        int crestCount = 52;
        double crestR = Math.max(3.0, frontR - MathHelper.lerp(waveT, 5.0, 18.0));
        for (int i = 0; i < crestCount; i++) {
            float ang = (i + 0.5f) * (MathHelper.TAU / crestCount);
            double wx = impact.x + MathHelper.cos(ang) * crestR;
            double wz = impact.z + MathHelper.sin(ang) * crestR;
            double wy = impact.y + MathHelper.lerp(ease, 14.0, 32.0) + MathHelper.cos(i * 1.9f + ageSec * 1.9f) * 3.8;

            float puffR = MathHelper.lerp(waveT, 16.5f, 29.0f) + (i % 3) * 3.4f;
            float spin = -ageSec * (0.85f + (i % 4) * 0.20f) + i * 0.75f;
            int a = (int) (120 * fade);
            drawSoftWhiteMistBillboard(e, mistVc, camPos, camRight, camUp, camFwd,
                    new Vec3d(wx, wy, wz), puffR, spin, 244, 248, 255, a, 6.0f);
        }

        // 5. 劈入初期（前 1.6s）沿剑身劈砍切面向左右翻卷掀起的双翼白雾云瀑
        if (waveT < 0.45f) {
            float splashT = waveT / 0.45f;
            float splashEase = 1.0f - (1.0f - splashT) * (1.0f - splashT);
            float splashFade = MathHelper.sin(splashT * MathHelper.PI);
            for (int side = -1; side <= 1; side += 2) {
                for (int k = 0; k < 10; k++) {
                    float along = (k / 9.0f - 0.35f) * 95.0f;
                    double lat = side * (6.0 + splashEase * (28.0 + (k % 3) * 9.0));
                    double wy = impact.y + 4.0 + splashEase * (24.0 + (k % 4) * 6.5);
                    Vec3d pos = impact.add(fwd.multiply(along)).add(right.multiply(lat)).add(0.0, wy - impact.y, 0.0);
                    drawSoftWhiteMistBillboard(e, mistVc, camPos, camRight, camUp, camFwd,
                            pos, 15.0f + splashEase * 12.0f, side * ageSec * 1.1f + k,
                            255, 255, 255, (int) (135 * splashFade), 5.0f);
                }
            }
        }

        // 6. 中心升腾的 32 团纯白柔边蘑菇/铁砧云雾柱（彻底零方块，翻涌直冲 95 格高空）
        int plumeCount = 32;
        for (int i = 0; i < plumeCount; i++) {
            float u = i / (float) (plumeCount - 1);
            float ang = i * 2.39996f + ageSec * 0.28f;
            double r = (u > 0.58f) ? (16.0 + 44.0 * ease) * (u - 0.46f) : (5.0 + 11.0 * ease);
            double wy = impact.y + 5.0 + u * MathHelper.lerp(ease, 24.0, 96.0);
            double wx = impact.x + MathHelper.cos(ang) * r;
            double wz = impact.z + MathHelper.sin(ang) * r;

            float puffR = MathHelper.lerp(u, 13.5f, 26.0f) * (0.85f + 0.52f * ease);
            int a = (int) (118 * fade * (1.0f - u * 0.22f));
            drawSoftWhiteMistBillboard(e, mistVc, camPos, camRight, camUp, camFwd,
                    new Vec3d(wx, wy, wz), puffR, ageSec * 0.38f + i, 250, 252, 255, a, 6.0f);
        }
    }

    /**
     * 3D 连续前倾弧形疾风波浪墙（横截面分 3 段弯曲前倾，呈现高速推进的大气冲击波面）。
     */
    private static void drawCurvedWindWaveWall(
            MatrixStack.Entry e, VertexConsumer vc, Vec3d camPos,
            Vec3d center, float radius, float height, int segs, float rot, int alpha
    ) {
        if (alpha <= 2 || radius <= 1.0f) return;
        float cx = (float) (center.x - camPos.x);
        float cy = (float) (center.y - camPos.y);
        float cz = (float) (center.z - camPos.z);

        // 3 段前倾弧形截面：(半径偏移, 高度比例, 不透明度比例)
        float[] rOffs = {0.0f, 3.8f, 1.5f, -3.5f};
        float[] hFrac = {0.04f, 0.38f, 0.74f, 1.0f};
        float[] aFrac = {0.15f, 1.0f, 0.58f, 0.0f};

        for (int band = 0; band < 3; band++) {
            float r0 = Math.max(1.0f, radius + rOffs[band]);
            float r1 = Math.max(1.0f, radius + rOffs[band + 1]);
            float y0 = cy + height * hFrac[band];
            float y1 = cy + height * hFrac[band + 1];
            int a0 = (int) (alpha * aFrac[band]);
            int a1 = (int) (alpha * aFrac[band + 1]);
            float v0 = band / 3.0f;
            float v1 = (band + 1) / 3.0f;

            for (int i = 0; i < segs; i++) {
                float ang0 = rot + i * MathHelper.TAU / segs;
                float ang1 = rot + (i + 1) * MathHelper.TAU / segs;
                float c0 = MathHelper.cos(ang0), s0 = MathHelper.sin(ang0);
                float c1 = MathHelper.cos(ang1), s1 = MathHelper.sin(ang1);
                float u0 = (float) i / segs;
                float u1 = (float) (i + 1) / segs;

                // 外侧面
                vc.vertex(e, cx + c0 * r0, y0, cz + s0 * r0).color(255, 255, 255, a0).texture(u0, v0).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, c0, 0.3f, s0);
                vc.vertex(e, cx + c1 * r0, y0, cz + s1 * r0).color(255, 255, 255, a0).texture(u1, v0).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, c1, 0.3f, s1);
                vc.vertex(e, cx + c1 * r1, y1, cz + s1 * r1).color(246, 250, 255, a1).texture(u1, v1).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, c1, 0.5f, s1);
                vc.vertex(e, cx + c0 * r1, y1, cz + s0 * r1).color(246, 250, 255, a1).texture(u0, v1).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, c0, 0.5f, s0);

                // 内侧面（微小半径差 0.18 杜绝 Z-fighting，从浪内向外看同样震撼）
                float ir0 = Math.max(0.8f, r0 - 0.18f);
                float ir1 = Math.max(0.8f, r1 - 0.18f);
                vc.vertex(e, cx + c1 * ir0, y0, cz + s1 * ir0).color(248, 251, 255, a0).texture(u1, v0).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, -c1, 0.3f, -s1);
                vc.vertex(e, cx + c0 * ir0, y0, cz + s0 * ir0).color(248, 251, 255, a0).texture(u0, v0).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, -c0, 0.3f, -s0);
                vc.vertex(e, cx + c0 * ir1, y1, cz + s0 * ir1).color(242, 247, 255, a1).texture(u0, v1).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, -c0, 0.5f, -s0);
                vc.vertex(e, cx + c1 * ir1, y1, cz + s1 * ir1).color(242, 247, 255, a1).texture(u1, v1).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, -c1, 0.5f, -s1);
            }
        }
    }

    private static void drawSoftWhiteMistBillboard(
            MatrixStack.Entry e, VertexConsumer vc,
            Vec3d camPos, Vector3f camRight, Vector3f camUp, Vector3f camFwd,
            Vec3d worldPos, float radius, float spinRad,
            int r, int g, int b, int alpha, float nearFadeDist
    ) {
        if (alpha <= 1 || radius <= 0.1f) return;
        double dx = worldPos.x - camPos.x;
        double dy = worldPos.y - camPos.y;
        double dz = worldPos.z - camPos.z;
        double distSq = dx * dx + dy * dy + dz * dz;
        if (distSq < 1.0) return;

        float nearFade = 1.0f;
        if (nearFadeDist > 1.0f && distSq < nearFadeDist * nearFadeDist) {
            float dist = (float) Math.sqrt(distSq);
            nearFade = MathHelper.clamp((dist - 1.0f) / (nearFadeDist - 1.0f), 0.0f, 1.0f);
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

        vc.vertex(e, cx - rx - ux, cy - ry - uy, cz - rz - uz).color(r, g, b, finalA).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, nx, ny, nz);
        vc.vertex(e, cx + rx - ux, cy + ry - uy, cz + rz - uz).color(r, g, b, finalA).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, nx, ny, nz);
        vc.vertex(e, cx + rx + ux, cy + ry + uy, cz + rz + uz).color(r, g, b, finalA).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, nx, ny, nz);
        vc.vertex(e, cx - rx + ux, cy - ry + uy, cz - rz + uz).color(r, g, b, finalA).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, nx, ny, nz);
    }

    // ==================== 3D Minecraft 细腻偏白云立方体绘制原语 ====================

    private static void drawAxisAlignedCloudBox(
            MatrixStack.Entry e, VertexConsumer vc, Vec3d camPos,
            Vec3d centerWorld, float hx, float hy, float hz, int alpha, float brightness
    ) {
        if (alpha <= 2) return;
        Vec3d c = centerWorld.subtract(camPos);
        if (c.lengthSquared() < 9.0) return;
        float x0 = (float) (c.x - hx), x1 = (float) (c.x + hx);
        float y0 = (float) (c.y - hy), y1 = (float) (c.y + hy);
        float z0 = (float) (c.z - hz), z1 = (float) (c.z + hz);

        int topR = clampC(255 * brightness), topG = clampC(255 * brightness), topB = clampC(255 * brightness);
        int sideAR = clampC(246 * brightness), sideAG = clampC(249 * brightness), sideAB = clampC(255 * brightness);
        int sideBR = clampC(238 * brightness), sideBG = clampC(243 * brightness), sideBB = clampC(252 * brightness);
        int botR = clampC(220 * brightness), botG = clampC(229 * brightness), botB = clampC(242 * brightness);

        putQuad(e, vc, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0, topR, topG, topB, alpha, 0f, 1f, 0f);
        putQuad(e, vc, x0, y0, z1, x0, y0, z0, x1, y0, z0, x1, y0, z1, botR, botG, botB, alpha, 0f, -1f, 0f);
        putQuad(e, vc, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, sideAR, sideAG, sideAB, alpha, 0f, 0f, 1f);
        putQuad(e, vc, x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0, sideAR, sideAG, sideAB, alpha, 0f, 0f, -1f);
        putQuad(e, vc, x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1, sideBR, sideBG, sideBB, alpha, 1f, 0f, 0f);
        putQuad(e, vc, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, sideBR, sideBG, sideBB, alpha, -1f, 0f, 0f);
    }

    private static void drawOrientedCloudBox(
            MatrixStack.Entry e, VertexConsumer vc, Vec3d camPos,
            Vec3d centerWorld, Vec3d axisS, Vec3d axisT, Vec3d axisX,
            float hs, float ht, float hx, int alpha, float brightness
    ) {
        if (alpha <= 2) return;
        Vec3d c = centerWorld.subtract(camPos);
        if (c.lengthSquared() < 9.0) return;

        Vec3d vs = axisS.multiply(hs);
        Vec3d vt = axisT.multiply(ht);
        Vec3d vx = axisX.multiply(hx);

        Vec3d p000 = c.subtract(vs).subtract(vt).subtract(vx);
        Vec3d p100 = c.add(vs).subtract(vt).subtract(vx);
        Vec3d p110 = c.add(vs).add(vt).subtract(vx);
        Vec3d p010 = c.subtract(vs).add(vt).subtract(vx);
        Vec3d p001 = c.subtract(vs).subtract(vt).add(vx);
        Vec3d p101 = c.add(vs).subtract(vt).add(vx);
        Vec3d p111 = c.add(vs).add(vt).add(vx);
        Vec3d p011 = c.subtract(vs).add(vt).add(vx);

        int topR = clampC(255 * brightness), topG = clampC(255 * brightness), topB = clampC(255 * brightness);
        int sideAR = clampC(246 * brightness), sideAG = clampC(249 * brightness), sideAB = clampC(255 * brightness);
        int sideBR = clampC(238 * brightness), sideBG = clampC(243 * brightness), sideBB = clampC(252 * brightness);
        int botR = clampC(222 * brightness), botG = clampC(230 * brightness), botB = clampC(243 * brightness);

        putQuadVec(e, vc, p001, p101, p111, p011, sideAR, sideAG, sideAB, alpha);
        putQuadVec(e, vc, p100, p000, p010, p110, sideAR, sideAG, sideAB, alpha);
        putQuadVec(e, vc, p010, p011, p111, p110, topR, topG, topB, alpha);
        putQuadVec(e, vc, p100, p101, p001, p000, botR, botG, botB, alpha);
        putQuadVec(e, vc, p100, p110, p111, p101, sideBR, sideBG, sideBB, alpha);
        putQuadVec(e, vc, p001, p011, p010, p000, topR, topG, topB, alpha);
    }

    private static void drawWhiteRibbonSegment(
            MatrixStack.Entry e, VertexConsumer vc, Vec3d camPos,
            Vec3d fromWorld, Vec3d toWorld, float halfWidth, int a, float uCoord
    ) {
        if (a <= 1 || halfWidth <= 0.05f) return;
        Vec3d p0 = fromWorld.subtract(camPos);
        Vec3d p1 = toWorld.subtract(camPos);
        Vec3d dir = p1.subtract(p0);
        if (dir.lengthSquared() < 0.01) return;
        Vec3d side = dir.normalize().crossProduct(new Vec3d(0, 1, 0));
        side = side.lengthSquared() < 0.01 ? new Vec3d(1, 0, 0) : side.normalize();
        Vec3d off = side.multiply(halfWidth);

        vc.vertex(e, (float) (p0.x - off.x), (float) (p0.y - off.y), (float) (p0.z - off.z)).color(250, 252, 255, a).texture(uCoord, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, 0f, 1f, 0f);
        vc.vertex(e, (float) (p0.x + off.x), (float) (p0.y + off.y), (float) (p0.z + off.z)).color(255, 255, 255, a).texture(uCoord, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, 0f, 1f, 0f);
        vc.vertex(e, (float) (p1.x + off.x), (float) (p1.y + off.y), (float) (p1.z + off.z)).color(255, 255, 255, a).texture(uCoord + 0.1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, 0f, 1f, 0f);
        vc.vertex(e, (float) (p1.x - off.x), (float) (p1.y - off.y), (float) (p1.z - off.z)).color(250, 252, 255, a).texture(uCoord + 0.1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, 0f, 1f, 0f);
    }

    private static void drawGroundGustRing(
            MatrixStack.Entry e, VertexConsumer vc, Vec3d camPos,
            Vec3d center, float rIn, float rOut, float yOff, int segs, float rot, int alpha
    ) {
        if (alpha <= 1) return;
        float cx = (float) (center.x - camPos.x);
        float cy = (float) (center.y + yOff - camPos.y);
        float cz = (float) (center.z - camPos.z);
        for (int i = 0; i < segs; i++) {
            float a0 = rot + i * MathHelper.TAU / segs;
            float a1 = rot + (i + 1) * MathHelper.TAU / segs;
            float c0 = MathHelper.cos(a0), s0 = MathHelper.sin(a0);
            float c1 = MathHelper.cos(a1), s1 = MathHelper.sin(a1);
            float u0 = (float) i / segs;
            float u1 = (float) (i + 1) / segs;

            vc.vertex(e, cx + c0 * rIn, cy, cz + s0 * rIn).color(246, 250, 255, 0).texture(u0, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, 0f, 1f, 0f);
            vc.vertex(e, cx + c0 * rOut, cy, cz + s0 * rOut).color(255, 255, 255, alpha).texture(u0, 0.7f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, 0f, 1f, 0f);
            vc.vertex(e, cx + c1 * rOut, cy, cz + s1 * rOut).color(255, 255, 255, alpha).texture(u1, 0.7f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, 0f, 1f, 0f);
            vc.vertex(e, cx + c1 * rIn, cy, cz + s1 * rIn).color(246, 250, 255, 0).texture(u1, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, 0f, 1f, 0f);
        }
    }

    private static void putQuad(
            MatrixStack.Entry e, VertexConsumer vc,
            float x0, float y0, float z0,
            float x1, float y1, float z1,
            float x2, float y2, float z2,
            float x3, float y3, float z3,
            int r, int g, int b, int a,
            float nx, float ny, float nz
    ) {
        vc.vertex(e, x0, y0, z0).color(r, g, b, a).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, nx, ny, nz);
        vc.vertex(e, x1, y1, z1).color(r, g, b, a).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, nx, ny, nz);
        vc.vertex(e, x2, y2, z2).color(r, g, b, a).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, nx, ny, nz);
        vc.vertex(e, x3, y3, z3).color(r, g, b, a).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(e, nx, ny, nz);
    }

    private static void putQuadVec(
            MatrixStack.Entry e, VertexConsumer vc,
            Vec3d p0, Vec3d p1, Vec3d p2, Vec3d p3,
            int r, int g, int b, int a
    ) {
        putQuad(e, vc,
                (float) p0.x, (float) p0.y, (float) p0.z,
                (float) p1.x, (float) p1.y, (float) p1.z,
                (float) p2.x, (float) p2.y, (float) p2.z,
                (float) p3.x, (float) p3.y, (float) p3.z,
                r, g, b, a, 0f, 1f, 0f);
    }

    private static int clampC(float v) {
        return MathHelper.clamp((int) v, 0, 255);
    }

    private record CloudVoxel(
            float ls,
            float lt,
            float lx,
            float hx,
            float hy,
            float hz,
            float seed,
            float gatherOrder,
            boolean edge
    ) {}

    private record ActiveCloudCleave(
            Vec3d origin,
            Vec3d impact,
            float yawDeg,
            float visualWaveRadius,
            long startNano
    ) {}
}

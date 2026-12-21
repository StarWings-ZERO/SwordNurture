package com.starwings.swordnurture.client;

import com.starwings.swordnurture.combat.MyriadSwordsManager;
import com.starwings.swordnurture.entity.SwordMountEntity;
import com.starwings.swordnurture.network.SyncMyriadBladesPayload;
import com.starwings.swordnurture.network.SyncMyriadSwordsPayload;
import com.starwings.swordnurture.registry.ModSounds;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.item.ItemRenderer;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.render.model.BakedQuad;
import net.minecraft.client.texture.SpriteAtlasTexture;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.random.Random;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * 「万剑归宗」64 剑高性能 3D 渲染器：
 * <ul>
 *     <li>地面剑阵：4 圈共 64 把灵剑随涟漪依次显化、剑尖垂直朝下直插真实地表；每只闯阵敌怪最多飞起 3 把插地剑穿刺攻击并归位。</li>
 *     <li>飞剑群（鸟群式 Boids 剑河）：由领头剑路径驱动，64 把飞剑按流线编队紧随领头轨迹同向压弯、凝聚与分离，随准星甩动呈波浪形灵动掠空。</li>
 *     <li>合体巨剑（无人机阵列式拼合）：全部 64 把飞剑精确排布为巨剑的剑脊、双刃、护手剑格与剑柄外形，外层罩以极淡通透的剑形虚影轮廓。</li>
 * </ul>
 */
public final class MyriadSwordsClientRenderer {
    private static final Identifier WHITE_TEX = Identifier.ofVanilla("textures/misc/white.png");
    private static final int FULLBRIGHT = LightmapTextureManager.MAX_LIGHT_COORDINATE;
    private static final int BLADE_COUNT = MyriadSwordsManager.BLADE_COUNT; // 64
    private static final int TRAIL_LEN = 14;
    private static final int LEADER_PATH_LEN = 48;
    private static final int GIANT_TRAIL_LEN = 10;

    private static final Map<Integer, RenderState> RENDER_STATES = new HashMap<>();
    private static final List<DissolvingEffect> DISSOLVING_EFFECTS = new ArrayList<>();

    private MyriadSwordsClientRenderer() {
    }

    public static void register() {
        WorldRenderEvents.LAST.register(MyriadSwordsClientRenderer::onWorldRenderLast);
    }

    public static void clear() {
        RENDER_STATES.clear();
        DISSOLVING_EFFECTS.clear();
    }

    public static void removeSession(int ownerEntityId) {
        RENDER_STATES.remove(ownerEntityId);
    }

    /**
     * 万剑归宗结束时：接管当前 64 剑渲染态，播放「1..63 虚影缓慢升腾消散 + 0 号主剑化光飞回剑主手中」收阵演出。
     */
    public static void beginDissolve(MyriadSwordsClientState.ClientSession endingSession) {
        if (endingSession == null) {
            return;
        }
        RenderState rs = RENDER_STATES.remove(endingSession.ownerEntityId);
        if (rs == null) {
            return;
        }
        DISSOLVING_EFFECTS.removeIf(e -> e.ownerEntityId == endingSession.ownerEntityId);
        DISSOLVING_EFFECTS.add(new DissolvingEffect(
                endingSession.ownerEntityId,
                endingSession.swordItemRawId,
                endingSession.r, endingSession.g, endingSession.b,
                rs,
                System.nanoTime()
        ));
    }

    public static void onBladeSnapshot(SyncMyriadBladesPayload payload) {
        RenderState rs = RENDER_STATES.computeIfAbsent(payload.ownerEntityId(), k -> new RenderState());
        rs.hasServerSnapshot = true;
        double ox = payload.originX();
        double oy = payload.originY();
        double oz = payload.originZ();
        int n = Math.min(BLADE_COUNT, payload.flags().length);
        for (int i = 0; i < n; i++) {
            VirtualBlade b = rs.blades[i];
            int f = payload.flags()[i] & 0xFF;
            boolean vis = (f & SyncMyriadBladesPayload.FLAG_VISIBLE) != 0;
            boolean air = (f & SyncMyriadBladesPayload.FLAG_AIRBORNE) != 0;
            Vec3d netPos = new Vec3d(
                    ox + payload.relX()[i] / 64.0,
                    oy + payload.relY()[i] / 64.0,
                    oz + payload.relZ()[i] / 64.0
            );
            Vec3d netDir = new Vec3d(
                    payload.dirX()[i] / 127.0,
                    payload.dirY()[i] / 127.0,
                    payload.dirZ()[i] / 127.0
            );
            if (!b.hasNetPos || (!b.visible && vis)) {
                b.pos = netPos;
                b.hasNetPos = true;
            }
            b.netPos = netPos;
            b.netDir = netDir.lengthSquared() > 1.0e-4 ? netDir.normalize() : b.dir;
            b.netVisible = vis;
            b.netAirborne = air;
        }
    }

    public static void onModeChanged(MyriadSwordsClientState.ClientSession session, int prevMode) {
        MinecraftClient client = MinecraftClient.getInstance();
        RenderState rs = RENDER_STATES.computeIfAbsent(session.ownerEntityId, k -> new RenderState());
        if (session.mode == SyncMyriadSwordsPayload.MODE_ARRAY && client.world != null) {
            rs.initArraySlots(client.world, session.arrayCenter, prevMode == SyncMyriadSwordsPayload.MODE_INACTIVE);
        }
        if (session.mode == SyncMyriadSwordsPayload.MODE_SWARM) {
            rs.leaderPathCount = 0;
        }
        if (session.mode == SyncMyriadSwordsPayload.MODE_GIANT_SWORD) {
            rs.giantTrailCount = 0;
            rs.giantCenterVel = Vec3d.ZERO;
            rs.giantAxisVel = Vec3d.ZERO;
            rs.giantSlashStartNano = 0L;
        }
    }

    public static void onGiantSlash(int ownerEntityId, Vec3d slashDir) {
        RenderState rs = RENDER_STATES.get(ownerEntityId);
        if (rs == null) {
            return;
        }
        rs.giantSlashStartNano = System.nanoTime();
        rs.giantSlashDir = slashDir.normalize();
    }

    private static void onWorldRenderLast(WorldRenderContext context) {
        Map<Integer, MyriadSwordsClientState.ClientSession> sessions = MyriadSwordsClientState.getAllSessions();
        if (sessions.isEmpty() && DISSOLVING_EFFECTS.isEmpty()) {
            return;
        }
        MinecraftClient client = MinecraftClient.getInstance();
        MatrixStack matrices = context.matrixStack();
        VertexConsumerProvider consumers = context.consumers();
        if (client.world == null || matrices == null || consumers == null) {
            return;
        }

        Camera camera = context.camera();
        Vec3d camPos = camera.getPos();
        float tickDelta = context.tickCounter().getTickDelta(false);
        float deltaSec = MathHelper.clamp(context.tickCounter().getLastFrameDuration() * 0.05f, 0.001f, 0.06f);
        long nowNano = System.nanoTime();

        // 0. 推进收阵消散与主剑归手演出，清理已完成的收阵特效
        updateDissolvingEffects(client, tickDelta, deltaSec, nowNano);

        // 1. 更新物理并批量绘制 WHITE_TEX 阵纹、剑河拖尾与锁定剑印（含收阵主剑归手尾流）
        VertexConsumer auraVc = consumers.getBuffer(RenderLayer.getEntityTranslucent(WHITE_TEX, false));
        for (MyriadSwordsClientState.ClientSession session : sessions.values()) {
            Entity owner = client.world.getEntityById(session.ownerEntityId);
            if (owner == null || !owner.isAlive()) {
                continue;
            }
            RenderState rs = RENDER_STATES.computeIfAbsent(session.ownerEntityId, k -> {
                RenderState created = new RenderState();
                created.initArraySlots(client.world, session.arrayCenter, true);
                return created;
            });

            updateBlades(client, owner, session, rs, tickDelta, deltaSec, nowNano);
            renderAuraAndTrails(client, owner, session, rs, camPos, tickDelta, nowNano, matrices, auraVc);
        }
        for (DissolvingEffect effect : DISSOLVING_EFFECTS) {
            renderDissolvingTrails(effect, camPos, nowNano, matrices, auraVc);
        }
        if (consumers instanceof VertexConsumerProvider.Immediate immediate) {
            immediate.draw(RenderLayer.getEntityTranslucent(WHITE_TEX, false));
        }

        // 2a. 先正常实体渲染 0 号「主剑」（真实剑身，不透明、原色饱满，含收阵飞回的主剑）
        VertexConsumer mainSwordVc = consumers.getBuffer(
                RenderLayer.getEntityCutoutNoCull(SpriteAtlasTexture.BLOCK_ATLAS_TEXTURE)
        );
        ItemRenderer itemRenderer = client.getItemRenderer();
        for (MyriadSwordsClientState.ClientSession session : sessions.values()) {
            Entity owner = client.world.getEntityById(session.ownerEntityId);
            if (owner == null || !owner.isAlive()) {
                continue;
            }
            RenderState rs = RENDER_STATES.get(session.ownerEntityId);
            if (rs == null) {
                continue;
            }
            renderBladeModels(client, itemRenderer, owner, session, rs, camPos, nowNano, matrices, mainSwordVc, true);
        }
        for (DissolvingEffect effect : DISSOLVING_EFFECTS) {
            renderDissolvingBladeModels(client, itemRenderer, effect, camPos, nowNano, matrices, mainSwordVc, true);
        }
        if (consumers instanceof VertexConsumerProvider.Immediate immediate) {
            immediate.draw(RenderLayer.getEntityCutoutNoCull(SpriteAtlasTexture.BLOCK_ATLAS_TEXTURE));
        }

        // 2b. 再批量绘制 1..63 号「虚影分剑」（半透明灵光虚影，含收阵缓慢消散的分剑）
        VertexConsumer phantomVc = consumers.getBuffer(
                RenderLayer.getEntityTranslucent(SpriteAtlasTexture.BLOCK_ATLAS_TEXTURE, false)
        );
        for (MyriadSwordsClientState.ClientSession session : sessions.values()) {
            Entity owner = client.world.getEntityById(session.ownerEntityId);
            if (owner == null || !owner.isAlive()) {
                continue;
            }
            RenderState rs = RENDER_STATES.get(session.ownerEntityId);
            if (rs == null) {
                continue;
            }
            renderBladeModels(client, itemRenderer, owner, session, rs, camPos, nowNano, matrices, phantomVc, false);
        }
        for (DissolvingEffect effect : DISSOLVING_EFFECTS) {
            renderDissolvingBladeModels(client, itemRenderer, effect, camPos, nowNano, matrices, phantomVc, false);
        }
        if (consumers instanceof VertexConsumerProvider.Immediate immediate) {
            immediate.draw(RenderLayer.getEntityTranslucent(SpriteAtlasTexture.BLOCK_ATLAS_TEXTURE, false));
        }
    }

    private static void updateDissolvingEffects(MinecraftClient client, float tickDelta, float deltaSec, long nowNano) {
        if (DISSOLVING_EFFECTS.isEmpty()) {
            return;
        }
        Iterator<DissolvingEffect> it = DISSOLVING_EFFECTS.iterator();
        while (it.hasNext()) {
            DissolvingEffect effect = it.next();
            float age = (float) ((nowNano - effect.startNano) / 1_000_000_000.0);
            if (age >= DissolvingEffect.DURATION_SEC) {
                it.remove();
                continue;
            }

            Entity owner = client.world != null ? client.world.getEntityById(effect.ownerEntityId) : null;
            boolean ownerValid = owner != null && owner.isAlive();
            boolean ownerRidingSword = ownerValid && (owner.getVehicle() instanceof SwordMountEntity);

            // 1. 0 号主剑：若未踩在脚下御剑，则从当前位置化光飞回剑主手中（约 0.42s 归位）
            VirtualBlade mainBlade = effect.state.blades[0];
            if (ownerRidingSword || !ownerValid) {
                effect.mainReturned = true;
                mainBlade.visible = false;
                mainBlade.trailCount = 0;
            } else if (!effect.mainReturned && mainBlade.visible) {
                Vec3d handTarget = new Vec3d(
                        MathHelper.lerp(tickDelta, owner.prevX, owner.getX()),
                        MathHelper.lerp(tickDelta, owner.prevY, owner.getY()) + owner.getStandingEyeHeight() * 0.68,
                        MathHelper.lerp(tickDelta, owner.prevZ, owner.getZ())
                );
                mainBlade.airborne = true;
                Vec3d toOwner = handTarget.subtract(mainBlade.pos);
                double dist = toOwner.length();
                if (dist < 0.75 || age >= 0.48f) {
                    effect.mainReturned = true;
                    mainBlade.visible = false;
                    mainBlade.trailCount = 0;
                    if (client.player != null && owner == client.player && client.world != null) {
                        client.world.playSound(handTarget.x, handTarget.y, handTarget.z,
                                ModSounds.SWORD_DRAW, SoundCategory.PLAYERS, 0.55f, 1.32f, false);
                    }
                } else {
                    float pullRate = MathHelper.clamp(deltaSec * (8.5f + age * 26.0f), 0.14f, 0.88f);
                    Vec3d prev = mainBlade.pos;
                    // 归剑弧线带轻微向上扬弧，更显灵动
                    Vec3d arcTarget = handTarget.add(0.0, MathHelper.sin(MathHelper.clamp(age / 0.45f, 0.0f, 1.0f) * MathHelper.PI) * 0.65, 0.0);
                    mainBlade.pos = mainBlade.pos.lerp(arcTarget, pullRate);
                    Vec3d step = mainBlade.pos.subtract(prev);
                    if (step.lengthSquared() > 1.0e-5) {
                        mainBlade.dir = mainBlade.dir.lerp(step.normalize(), MathHelper.clamp(deltaSec * 22.0f, 0.25f, 0.90f)).normalize();
                    } else {
                        mainBlade.dir = toOwner.normalize();
                    }
                    Vec3d tailPos = mainBlade.pos.subtract(mainBlade.dir.multiply(0.42));
                    mainBlade.pushTrailSample(tailPos, nowNano, true);
                }
            }

            // 2. 1..63 号虚影分剑：缓缓上浮散逸，速度渐衰并排空尾流
            float drag = (float) Math.pow(0.18, deltaSec);
            for (int i = 1; i < BLADE_COUNT; i++) {
                VirtualBlade b = effect.state.blades[i];
                if (!b.visible) {
                    continue;
                }
                if (b.vel.lengthSquared() > 1.0e-4) {
                    b.vel = b.vel.multiply(drag);
                    b.pos = b.pos.add(b.vel.multiply(deltaSec * 0.45));
                }
                // 轻柔升腾消散（似灵气化烟散入虚空）
                b.pos = b.pos.add(0.0, (0.75 + (i % 5) * 0.14) * deltaSec, 0.0);
                b.pushTrailSample(b.pos.subtract(b.dir.multiply(0.42)), nowNano, false);
            }
        }
    }

    private static void renderDissolvingTrails(
            DissolvingEffect effect,
            Vec3d camPos,
            long nowNano,
            MatrixStack matrices,
            VertexConsumer vc
    ) {
        float age = (float) ((nowNano - effect.startNano) / 1_000_000_000.0);
        float fade = MathHelper.clamp(1.0f - age / DissolvingEffect.DURATION_SEC, 0.0f, 1.0f);
        int r = MathHelper.clamp((int) (effect.r * 255), 0, 255);
        int g = MathHelper.clamp((int) (effect.g * 255), 0, 255);
        int b = MathHelper.clamp((int) (effect.b * 255), 0, 255);
        int coreR = MathHelper.clamp((int) MathHelper.lerp(0.68f, r, 255), 0, 255);
        int coreG = MathHelper.clamp((int) MathHelper.lerp(0.68f, g, 255), 0, 255);
        int coreB = MathHelper.clamp((int) MathHelper.lerp(0.68f, b, 255), 0, 255);
        MatrixStack.Entry worldEntry = matrices.peek();

        for (int i = 0; i < BLADE_COUNT; i++) {
            VirtualBlade blade = effect.state.blades[i];
            if (!blade.visible || blade.trailCount < 2) {
                continue;
            }
            float bladeFade = (i == 0) ? 1.0f : (fade * fade);
            int totalPts = blade.trailCount + 1;
            for (int k = 0; k < totalPts - 1; k++) {
                Vec3d wP0 = blade.getTrailPoint(k);
                Vec3d wP1 = (k + 1 < blade.trailCount) ? blade.getTrailPoint(k + 1) : blade.liveTailPos;
                Vec3d p0 = wP0.subtract(camPos);
                Vec3d p1 = wP1.subtract(camPos);
                Vec3d seg = p1.subtract(p0);
                if (seg.lengthSquared() < 1.0e-5) {
                    continue;
                }
                float u0 = k / (float) (totalPts - 1);
                float u1 = (k + 1) / (float) (totalPts - 1);
                Vec3d side = seg.crossProduct(camPos.subtract(wP0));
                if (side.lengthSquared() < 1.0e-5) {
                    side = new Vec3d(0.0, 1.0, 0.0);
                } else {
                    side = side.normalize();
                }

                float wScale = (i == 0) ? 1.15f : 0.85f;
                float outerW0 = 0.092f * u0 * wScale;
                float outerW1 = 0.092f * u1 * wScale;
                int outerA0 = MathHelper.clamp((int) (175 * u0 * u0 * bladeFade), 0, 210);
                int outerA1 = MathHelper.clamp((int) (205 * u1 * u1 * bladeFade), 0, 230);
                emitQuad(worldEntry, vc,
                        p0.subtract(side.multiply(outerW0)), p0.add(side.multiply(outerW0)),
                        p1.add(side.multiply(outerW1)), p1.subtract(side.multiply(outerW1)),
                        r, g, b, outerA0, outerA1);

                if (i == 0) {
                    float innerW0 = 0.036f * u0;
                    float innerW1 = 0.036f * u1;
                    int innerA0 = MathHelper.clamp((int) (220 * u0 * u0), 0, 240);
                    int innerA1 = MathHelper.clamp((int) (245 * u1 * u1), 0, 255);
                    emitQuad(worldEntry, vc,
                            p0.subtract(side.multiply(innerW0)), p0.add(side.multiply(innerW0)),
                            p1.add(side.multiply(innerW1)), p1.subtract(side.multiply(innerW1)),
                            coreR, coreG, coreB, innerA0, innerA1);
                }
            }
        }
    }

    private static void renderDissolvingBladeModels(
            MinecraftClient client,
            ItemRenderer itemRenderer,
            DissolvingEffect effect,
            Vec3d camPos,
            long nowNano,
            MatrixStack matrices,
            VertexConsumer itemVc,
            boolean mainSwordPass
    ) {
        float age = (float) ((nowNano - effect.startNano) / 1_000_000_000.0);
        float t = MathHelper.clamp(age / DissolvingEffect.DURATION_SEC, 0.0f, 1.0f);
        float phantomFade = (1.0f - t) * (1.0f - t); // 平滑二次消散曲线
        if (!mainSwordPass && phantomFade <= 0.01f) {
            return;
        }
        if (mainSwordPass && effect.mainReturned) {
            return;
        }

        Item item = Registries.ITEM.get(effect.swordItemRawId);
        ItemStack stack = item != Items.AIR ? new ItemStack(item) : new ItemStack(Items.DIAMOND_SWORD);
        BakedModel model = itemRenderer.getModel(stack, client.world, null, effect.ownerEntityId);
        Random random = Random.create(42L);

        float cr = mainSwordPass ? 1.0f : MathHelper.lerp(0.68f, 1.0f, effect.r);
        float cg = mainSwordPass ? 1.0f : MathHelper.lerp(0.68f, 1.0f, effect.g);
        float cb = mainSwordPass ? 1.0f : MathHelper.lerp(0.68f, 1.0f, effect.b);
        float alpha = mainSwordPass ? 1.0f : (0.26f * phantomFade);

        int startIdx = mainSwordPass ? 0 : 1;
        int endIdx = mainSwordPass ? 1 : BLADE_COUNT;
        float dissolveScale = mainSwordPass ? 1.20f : MathHelper.lerp(t, 1.05f, 0.72f);

        for (int i = startIdx; i < endIdx; i++) {
            VirtualBlade b = effect.state.blades[i];
            if (!b.visible) {
                continue;
            }
            if (b.pos.squaredDistanceTo(camPos) > 104.0 * 104.0) {
                continue;
            }

            matrices.push();
            matrices.translate(b.pos.x - camPos.x, b.pos.y - camPos.y, b.pos.z - camPos.z);

            if (!b.airborne) {
                matrices.translate(0.0, 0.44, 0.0);
                matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(b.homeYaw));
                matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(b.tiltX));
                matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(-135.0f + b.tiltZ));
                matrices.scale(dissolveScale, dissolveScale, dissolveScale);
            } else {
                Vec3d dir = b.dir.lengthSquared() > 0.01 ? b.dir : new Vec3d(0.0, 1.0, 0.0);
                float yawDeg = (float) (Math.atan2(-dir.x, dir.z) * MathHelper.DEGREES_PER_RADIAN);
                float horiz = MathHelper.sqrt((float) (dir.x * dir.x + dir.z * dir.z));
                float pitchDeg = (float) (Math.atan2(dir.y, horiz) * MathHelper.DEGREES_PER_RADIAN);

                matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-yawDeg - 90.0f));
                matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(pitchDeg));
                matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(90.0f));
                matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(-45.0f));
                matrices.scale(dissolveScale, dissolveScale, dissolveScale);
            }

            matrices.translate(-0.5f, -0.5f, -0.5f);
            renderTintedModel(matrices.peek(), itemVc, model, random, cr, cg, cb, alpha);
            matrices.pop();
        }
    }

    private static void updateBlades(
            MinecraftClient client,
            Entity owner,
            MyriadSwordsClientState.ClientSession session,
            RenderState rs,
            float tickDelta,
            float deltaSec,
            long nowNano
    ) {
        Vec3d ownerPos = new Vec3d(
                MathHelper.lerp(tickDelta, owner.prevX, owner.getX()),
                MathHelper.lerp(tickDelta, owner.prevY, owner.getY()),
                MathHelper.lerp(tickDelta, owner.prevZ, owner.getZ())
        );
        Vec3d eyePos = ownerPos.add(0.0, owner.getStandingEyeHeight(), 0.0);
        Vec3d look = owner.getRotationVec(tickDelta).normalize();
        Vec3d right = look.crossProduct(new Vec3d(0.0, 1.0, 0.0));
        if (right.lengthSquared() < 1.0e-4) {
            float rad = owner.getYaw() * MathHelper.RADIANS_PER_DEGREE;
            right = new Vec3d(-MathHelper.cos(rad), 0.0, -MathHelper.sin(rad));
        } else {
            right = right.normalize();
        }
        Vec3d up = right.crossProduct(look).normalize();

        float modeAge = (float) ((nowNano - session.modeStartNano) / 1_000_000_000.0);
        boolean isLocal = client.player != null && owner == client.player;
        float dist = isLocal ? MyriadSwordsClientState.getLocalControlDist() : session.controlDist;
        Vec3d flick = isLocal ? MyriadSwordsClientState.getLocalFlickVec() : Vec3d.ZERO;

        // 巨剑姿态：二阶弹簧-阻尼惯性物理 + 快速拖动视角触发定向大挥斩动画（蓄势回拉 -> 135° 暴烈劈斩 -> 惯性回位）
        Vec3d giantCenterTarget = eyePos.add(look.multiply(dist));
        Vec3d giantAxisTarget = look.multiply(0.74).add(up.multiply(0.67)).add(flick.multiply(0.28)).normalize();

        float slashAge = rs.giantSlashStartNano > 0L ? (float) ((nowNano - rs.giantSlashStartNano) / 1_000_000_000.0) : 99.0f;
        boolean slashing = slashAge >= 0.0f && slashAge < 0.44f && rs.giantSlashDir != null;
        if (slashing) {
            Vec3d sDir = rs.giantSlashDir;
            // 三段式斩击曲线：0..0.14 回拉蓄势(-52°), 0.14..0.58 极速劈斩(+82°), 0.58..1.00 惯性回位
            float t = slashAge / 0.44f;
            float swingAngle;
            float surge;
            if (t < 0.14f) {
                float u = t / 0.14f;
                swingAngle = MathHelper.lerp(u, 0.0f, -0.92f);
                surge = -1.6f * u;
            } else if (t < 0.58f) {
                float u = (t - 0.14f) / 0.44f;
                float ease = 1.0f - (1.0f - u) * (1.0f - u) * (1.0f - u);
                swingAngle = MathHelper.lerp(ease, -0.92f, 1.42f);
                surge = MathHelper.sin(u * MathHelper.PI) * 3.2f;
            } else {
                float u = (t - 0.58f) / 0.42f;
                float ease = u * u * (3.0f - 2.0f * u);
                swingAngle = MathHelper.lerp(ease, 1.42f, 0.0f);
                surge = 0.0f;
            }
            // 将巨剑剑轴沿斩击方向大幅挥扫，同时剑心沿斩击弧线前冲
            Vec3d baseAxis = look.multiply(0.88).add(up.multiply(0.47)).normalize();
            Vec3d orthoSlash = sDir.subtract(baseAxis.multiply(sDir.dotProduct(baseAxis)));
            if (orthoSlash.lengthSquared() > 1.0e-4) {
                orthoSlash = orthoSlash.normalize();
                giantAxisTarget = baseAxis.multiply(MathHelper.cos(swingAngle))
                        .add(orthoSlash.multiply(MathHelper.sin(swingAngle)))
                        .normalize();
            }
            giantCenterTarget = giantCenterTarget
                    .add(sDir.multiply(MathHelper.sin(swingAngle) * 3.8))
                    .add(look.multiply(surge));
        }

        if (rs.giantCenter == null || rs.giantAxis == null) {
            rs.giantCenter = giantCenterTarget;
            rs.giantAxis = giantAxisTarget;
            rs.giantCenterVel = Vec3d.ZERO;
            rs.giantAxisVel = Vec3d.ZERO;
        } else {
            // 挥斩瞬间提高弹簧响应，平时保留厚重惯性阻尼感
            double posK = slashing ? 155.0 : 68.0;
            double posD = slashing ? 15.5 : 10.5;
            Vec3d posAccel = giantCenterTarget.subtract(rs.giantCenter).multiply(posK)
                    .subtract(rs.giantCenterVel.multiply(posD));
            rs.giantCenterVel = rs.giantCenterVel.add(posAccel.multiply(deltaSec));
            if (rs.giantCenterVel.lengthSquared() > 75.0 * 75.0) {
                rs.giantCenterVel = rs.giantCenterVel.normalize().multiply(75.0);
            }
            rs.giantCenter = rs.giantCenter.add(rs.giantCenterVel.multiply(deltaSec));

            double axisK = slashing ? 145.0 : 60.0;
            double axisD = slashing ? 14.5 : 10.2;
            Vec3d axisAccel = giantAxisTarget.subtract(rs.giantAxis).multiply(axisK)
                    .subtract(rs.giantAxisVel.multiply(axisD));
            rs.giantAxisVel = rs.giantAxisVel.add(axisAccel.multiply(deltaSec));
            Vec3d nextAxis = rs.giantAxis.add(rs.giantAxisVel.multiply(deltaSec));
            rs.giantAxis = nextAxis.lengthSquared() > 1.0e-5 ? nextAxis.normalize() : giantAxisTarget;
        }

        // 与 BakedModel 旋转严格对齐的基准正交基 (refRight, refUp)
        Vec3d refRight = rs.giantAxis.crossProduct(new Vec3d(0.0, 1.0, 0.0));
        if (refRight.lengthSquared() < 1.0e-4) {
            refRight = right;
        } else {
            refRight = refRight.normalize();
        }
        Vec3d refUp = refRight.crossProduct(rs.giantAxis).normalize();

        // 挥斩期间剑刃直接锁定对准斩击方向；平时随实际挥动速度自动转向迎刃
        Vec3d edgeSource = slashing ? rs.giantSlashDir.multiply(12.0) : rs.giantCenterVel.add(rs.giantAxisVel.multiply(6.5));
        Vec3d perpSwing = edgeSource.subtract(rs.giantAxis.multiply(edgeSource.dotProduct(rs.giantAxis)));
        if (perpSwing.lengthSquared() > 2.0) {
            Vec3d edgeDir = perpSwing.normalize();
            double c = edgeDir.dotProduct(refRight);
            double s = -edgeDir.dotProduct(refUp);
            float targetRoll = (float) Math.atan2(s, c);
            // 双刃剑对称性：取 ±PI/2 内最近刃面，避免无谓 180° 翻转
            float diff = MathHelper.wrapDegrees((targetRoll - rs.giantRollRad) * MathHelper.DEGREES_PER_RADIAN) * MathHelper.RADIANS_PER_DEGREE;
            if (diff > MathHelper.HALF_PI) {
                diff -= MathHelper.PI;
            } else if (diff < -MathHelper.HALF_PI) {
                diff += MathHelper.PI;
            }
            float rollSpeed = slashing ? 26.0f : 14.0f;
            rs.giantRollRad += diff * MathHelper.clamp(deltaSec * rollSpeed, 0.10f, 0.88f);
        }

        float cosR = MathHelper.cos(rs.giantRollRad);
        float sinR = MathHelper.sin(rs.giantRollRad);
        Vec3d giantRight = refRight.multiply(cosR).subtract(refUp.multiply(sinR)).normalize();
        Vec3d giantNormal = refUp.multiply(cosR).add(refRight.multiply(sinR)).normalize();
        rs.giantRight = giantRight;
        rs.giantNormal = giantNormal;

        if (session.mode == SyncMyriadSwordsPayload.MODE_GIANT_SWORD) {
            Vec3d hilt = rs.giantCenter.subtract(rs.giantAxis.multiply(8.6));
            Vec3d tip = rs.giantCenter.add(rs.giantAxis.multiply(11.8));
            rs.pushGiantTrail(hilt, tip);
        }

        // ==================== 模式 1 / 2 / 4：同步并高帧率插值服务端真实 64 剑物理（避障/撞墙反弹/护身剑环/特殊剑诀） ====================
        if (session.mode == SyncMyriadSwordsPayload.MODE_ARRAY
                || session.mode == SyncMyriadSwordsPayload.MODE_SWARM
                || session.mode == SyncMyriadSwordsPayload.MODE_ORBIT) {
            if (rs.hasServerSnapshot) {
                float posBlend = MathHelper.clamp(deltaSec * 16.0f, 0.16f, 0.85f);
                float dirBlend = MathHelper.clamp(deltaSec * 18.0f, 0.18f, 0.88f);
                for (int i = 0; i < BLADE_COUNT; i++) {
                    VirtualBlade b = rs.blades[i];
                    boolean wasVisible = b.visible;
                    b.visible = b.netVisible;
                    b.airborne = b.netAirborne;
                    if (!b.visible) {
                        b.trailCount = 0;
                        continue;
                    }
                    if (!wasVisible && session.mode == SyncMyriadSwordsPayload.MODE_ARRAY
                            && isLocal && i % 6 == 0 && client.world != null) {
                        client.world.playSound(b.netPos.x, b.netPos.y, b.netPos.z,
                                ModSounds.MYRIAD_IMPACT_STAB, SoundCategory.PLAYERS, 0.32f, 1.02f + (i % 6) * 0.08f, false);
                    }
                    Vec3d prevRenderPos = b.pos;
                    b.pos = b.pos.lerp(b.netPos, posBlend);
                    if (b.netDir.lengthSquared() > 1.0e-4) {
                        b.dir = b.dir.lerp(b.netDir, dirBlend).normalize();
                    }
                    double moveSpeed = b.pos.distanceTo(prevRenderPos) / Math.max(0.004, deltaSec);
                    Vec3d tailPos = b.pos.subtract(b.dir.multiply(0.42));
                    b.liveTailPos = tailPos;
                    if (b.airborne) {
                        b.pushTrailSample(tailPos, nowNano, moveSpeed > 1.15);
                    } else {
                        b.trailCount = 0;
                    }
                }
                return;
            }
        }

        // ==================== 回退：等待首帧快照到达前的本地预测 ====================
        if (session.mode == SyncMyriadSwordsPayload.MODE_ARRAY) {
            int[] targets = session.arrayTargetIds;
            for (int i = 0; i < BLADE_COUNT; i++) {
                VirtualBlade b = rs.blades[i];
                if (modeAge < b.revealDelaySec) {
                    b.visible = false;
                    continue;
                }
                if (!b.visible) {
                    b.visible = true;
                    b.pos = b.homePos.add(0.0, 1.45, 0.0);
                    b.vel = new Vec3d(0.0, -5.0, 0.0);
                    if (isLocal && i % 6 == 0 && client.world != null) {
                        client.world.playSound(b.homePos.x, b.homePos.y, b.homePos.z,
                                ModSounds.MYRIAD_IMPACT_STAB, SoundCategory.PLAYERS, 0.32f, 1.02f + (i % 6) * 0.08f, false);
                    }
                }

                int assignedTargetIdx = i / 3;
                Entity target = (assignedTargetIdx < targets.length && client.world != null)
                        ? client.world.getEntityById(targets[assignedTargetIdx])
                        : null;

                if (target instanceof LivingEntity living && living.isAlive()) {
                    b.airborne = true;
                    float phase = modeAge * 5.6f + (i % 3) * (MathHelper.TAU / 3.0f) + b.phase * 0.25f;
                    Vec3d tCenter = living.getPos().add(0.0, living.getHeight() * 0.55, 0.0);
                    double orbitR = 0.80 + 0.50 * MathHelper.sin(phase * 1.4f);
                    Vec3d goal = tCenter.add(
                            MathHelper.cos(phase) * orbitR,
                            MathHelper.sin(phase * 1.8f) * 0.65,
                            MathHelper.sin(phase) * orbitR
                    );
                    Vec3d accel = goal.subtract(b.pos).multiply(20.0);
                    b.vel = b.vel.add(accel.multiply(deltaSec)).multiply(Math.pow(0.05, deltaSec));
                    b.pos = b.pos.add(b.vel.multiply(deltaSec));
                    b.dir = b.vel.lengthSquared() > 0.05 ? b.vel.normalize() : b.dir;
                    b.liveTailPos = b.pos.subtract(b.dir.multiply(0.42));
                    b.pushTrailSample(b.liveTailPos, nowNano, true);
                } else {
                    Vec3d toHome = b.homePos.subtract(b.pos);
                    if (toHome.lengthSquared() < 0.015) {
                        b.pos = b.homePos;
                        b.vel = Vec3d.ZERO;
                        b.airborne = false;
                        b.trailCount = 0;
                    } else {
                        b.airborne = true;
                        b.vel = b.vel.add(toHome.multiply(18.0 * deltaSec)).multiply(Math.pow(0.04, deltaSec));
                        b.pos = b.pos.add(b.vel.multiply(deltaSec));
                        b.dir = b.vel.lengthSquared() > 0.05 ? b.vel.normalize() : new Vec3d(0.0, -1.0, 0.0);
                        b.liveTailPos = b.pos.subtract(b.dir.multiply(0.42));
                        b.pushTrailSample(b.liveTailPos, nowNano, true);
                    }
                }
            }
            return;
        }

        // ==================== 模式 2：鸟群式灵动飞剑群（领头剑轨 + 同向压弯 + 邻剑分离） ====================
        if (session.mode == SyncMyriadSwordsPayload.MODE_SWARM) {
            Entity lockedEntity = (session.lockedTargetId >= 0 && client.world != null)
                    ? client.world.getEntityById(session.lockedTargetId)
                    : null;
            Vec3d swarmAnchor = eyePos.add(look.multiply(dist));
            boolean hasTarget = lockedEntity instanceof LivingEntity living && living.isAlive();

            // 1. 驱动领头剑（Flock Leader）：划出流畅的 8 字俯冲掠袭弧线或盘旋剑河，并受玩家准星甩动直接牵引
            Vec3d leaderGoal;
            if (hasTarget) {
                Vec3d tc = lockedEntity.getPos().add(0.0, lockedEntity.getHeight() * 0.55, 0.0);
                // 优雅的 3D 利萨如俯冲穿刺轨迹：周期性高速掠过目标中心再舒展拉起回旋
                float lt = modeAge * 2.55f;
                Vec3d swoop = right.multiply(MathHelper.sin(lt) * 3.4)
                        .add(up.multiply(MathHelper.sin(lt * 2.0f) * 1.45 + 0.55))
                        .add(look.multiply(MathHelper.cos(lt) * 2.8));
                leaderGoal = tc.lerp(swarmAnchor, 0.14).add(swoop).add(flick.multiply(5.2));
            } else {
                // 无目标时在准星前方优雅盘旋成流动鸟群，随鼠标甩动划出宽阔长弧
                float lt = modeAge * 1.85f;
                Vec3d glide = right.multiply(MathHelper.cos(lt) * 3.2)
                        .add(up.multiply(MathHelper.sin(lt * 1.5f) * 1.35))
                        .add(look.multiply(MathHelper.sin(lt) * 2.1));
                leaderGoal = swarmAnchor.add(glide).add(flick.multiply(6.0));
            }

            if (rs.leaderPos == null) {
                rs.leaderPos = swarmAnchor;
                rs.leaderVel = look.multiply(8.0);
            }
            Vec3d leaderAccel = leaderGoal.subtract(rs.leaderPos).multiply(hasTarget ? 15.0 : 11.0);
            rs.leaderVel = rs.leaderVel.add(leaderAccel.multiply(deltaSec)).multiply(Math.pow(0.14, deltaSec));
            double maxLeaderSpd = hasTarget ? 26.0 : 20.0;
            if (rs.leaderVel.lengthSquared() > maxLeaderSpd * maxLeaderSpd) {
                rs.leaderVel = rs.leaderVel.normalize().multiply(maxLeaderSpd);
            }
            rs.leaderPos = rs.leaderPos.add(rs.leaderVel.multiply(deltaSec));
            rs.pushLeaderPath(rs.leaderPos, rs.leaderVel);

            // 2. 64 把飞剑紧随领头剑轨迹形成流线鸟群（带队列滞后 + 局部侧翼编队 + 邻剑对齐与分离）
            for (int i = 0; i < BLADE_COUNT; i++) {
                VirtualBlade b = rs.blades[i];
                b.visible = true;
                b.airborne = true;

                // 队列深度：0 为头剑，63 为尾剑，沿领头轨迹呈自然纺锤流线分布
                float streamFrac = i / (float) (BLADE_COUNT - 1);
                Vec3d slotCenter = rs.sampleLeaderPos(streamFrac);
                Vec3d slotVel = rs.sampleLeaderVel(streamFrac);
                Vec3d fwd = slotVel.lengthSquared() > 0.04 ? slotVel.normalize() : look;
                Vec3d sRight = fwd.crossProduct(new Vec3d(0.0, 1.0, 0.0));
                if (sRight.lengthSquared() < 1.0e-4) {
                    sRight = right;
                } else {
                    sRight = sRight.normalize();
                }
                Vec3d sUp = sRight.crossProduct(fwd).normalize();

                // 纺锤形横截面：中段稍宽、首尾收尖，像飞鸟编队一样优雅舒展
                float spindle = MathHelper.sin(MathHelper.clamp(streamFrac, 0.05f, 0.95f) * MathHelper.PI);
                float lateralAngle = b.flockAngle + modeAge * 0.75f;
                double lateralR = (0.35 + 1.35 * spindle) * b.flockRadiusFactor;
                Vec3d formOffset = sRight.multiply(MathHelper.cos(lateralAngle) * lateralR)
                        .add(sUp.multiply(MathHelper.sin(lateralAngle) * lateralR * 0.65));

                // 邻剑微弱分离力（O(1) 采样相邻 4 把剑，避免重影堆叠）
                Vec3d sep = Vec3d.ZERO;
                for (int off = -2; off <= 2; off++) {
                    if (off == 0) continue;
                    int ni = (i + off + BLADE_COUNT) % BLADE_COUNT;
                    Vec3d diff = b.pos.subtract(rs.blades[ni].pos);
                    double d2 = diff.lengthSquared();
                    if (d2 > 1.0e-5 && d2 < 0.42 * 0.42) {
                        sep = sep.add(diff.multiply(0.55 / Math.sqrt(d2)));
                    }
                }

                // 准星甩动波浪沿队列向后传播，产生极强“耍飞剑”灵动感
                Vec3d flickWave = flick.multiply(1.4 + (1.0f - streamFrac) * 2.2);
                Vec3d goal = slotCenter.add(formOffset).add(flickWave);

                // 鸟群三力合成：归位牵引 + 同向速度对齐 + 邻剑分离
                Vec3d steer = goal.subtract(b.pos).multiply(14.5)
                        .add(slotVel.subtract(b.vel).multiply(3.8))
                        .add(sep.multiply(4.2));
                b.vel = b.vel.add(steer.multiply(deltaSec)).multiply(Math.pow(0.10, deltaSec));
                double maxSpd = 30.0;
                if (b.vel.lengthSquared() > maxSpd * maxSpd) {
                    b.vel = b.vel.normalize().multiply(maxSpd);
                }
                b.pos = b.pos.add(b.vel.multiply(deltaSec));
                if (b.vel.lengthSquared() > 0.05) {
                    Vec3d targetDir = b.vel.normalize();
                    b.dir = b.dir.lerp(targetDir, MathHelper.clamp(deltaSec * 18.0f, 0.15f, 0.85f)).normalize();
                }
                b.liveTailPos = b.pos.subtract(b.dir.multiply(0.42));
                b.pushTrailSample(b.liveTailPos, nowNano, true);
            }
            return;
        }

        // ==================== 模式 3：无人机阵列式巨剑（汇聚完成后 64 剑与巨剑虚影刚性锁合，零相对延迟） ====================
        float mergeT = MathHelper.clamp(modeAge / 0.36f, 0.0f, 1.0f);
        boolean lockedRigid = mergeT >= 0.99f;
        float lerpRate = MathHelper.clamp(deltaSec * (14.0f + 22.0f * mergeT), 0.18f, 0.95f);

        for (int i = 0; i < BLADE_COUNT; i++) {
            VirtualBlade b = rs.blades[i];
            b.visible = true; // 全部 64 把剑始终清晰可见，均匀排布于巨剑内部
            b.airborne = true;

            Vec3d slotWorld = rs.giantCenter
                    .add(rs.giantAxis.multiply(b.giantAlong))
                    .add(giantRight.multiply(b.giantWidth))
                    .add(giantNormal.multiply(b.giantThick));

            if (!lockedRigid) {
                // 汇聚过渡期带轻微螺旋收束，随后严格锁定到槽位
                float spiralAng = modeAge * 9.0f + b.phase;
                float spiralR = (1.0f - mergeT) * 2.4f;
                Vec3d approachingSlot = slotWorld
                        .add(giantRight.multiply(MathHelper.cos(spiralAng) * spiralR))
                        .add(giantNormal.multiply(MathHelper.sin(spiralAng) * spiralR));
                Vec3d prevPos = b.pos;
                b.pos = b.pos.lerp(approachingSlot, lerpRate);
                b.vel = b.pos.subtract(prevPos).multiply(1.0 / Math.max(0.005, deltaSec));
                b.dir = b.dir.lerp(rs.giantAxis, MathHelper.clamp(deltaSec * 20.0f, 0.22f, 0.95f)).normalize();
            } else {
                // 汇聚完成后直接刚性绑定巨剑坐标系，与放大原剑虚影零延迟同步挥舞、全部朝向严格一致！
                b.pos = slotWorld;
                b.vel = rs.giantCenterVel;
                b.dir = rs.giantAxis;
            }

            if (mergeT < 0.72f) {
                b.liveTailPos = b.pos.subtract(b.dir.multiply(0.42));
                b.pushTrailSample(b.liveTailPos, nowNano, true);
            } else {
                b.trailCount = 0; // 拼合完成后由巨剑整体宽幅剑气拖尾接管，避免 64 条小拖尾杂乱
            }
        }
    }

    private static void renderAuraAndTrails(
            MinecraftClient client,
            Entity owner,
            MyriadSwordsClientState.ClientSession session,
            RenderState rs,
            Vec3d camPos,
            float tickDelta,
            long nowNano,
            MatrixStack matrices,
            VertexConsumer vc
    ) {
        int r = MathHelper.clamp((int) (session.r * 255), 0, 255);
        int g = MathHelper.clamp((int) (session.g * 255), 0, 255);
        int b = MathHelper.clamp((int) (session.b * 255), 0, 255);
        float modeAge = (float) ((nowNano - session.modeStartNano) / 1_000_000_000.0);

        // 1. 地面剑阵道纹（MODE_ARRAY，单面朝上分层防 Z-fighting）
        if (session.mode == SyncMyriadSwordsPayload.MODE_ARRAY) {
            float expand = MathHelper.clamp(modeAge / 1.25f, 0.0f, 1.0f);
            float ease = 1.0f - (1.0f - expand) * (1.0f - expand);
            float maxR = (float) MyriadSwordsManager.ARRAY_RADIUS * ease;
            matrices.push();
            matrices.translate(session.arrayCenter.x - camPos.x, session.arrayCenter.y - camPos.y, session.arrayCenter.z - camPos.z);
            drawGroundRing(matrices.peek(), vc, Math.max(0.1f, maxR - 0.18f), maxR, 0.055f, 64, modeAge * 0.22f, r, g, b, (int) (145 * ease));
            drawGroundRing(matrices.peek(), vc, Math.max(0.1f, maxR * 0.62f - 0.10f), maxR * 0.62f, 0.065f, 48, -modeAge * 0.32f, 255, 236, 160, (int) (125 * ease));
            drawGroundRing(matrices.peek(), vc, Math.max(0.1f, maxR * 0.28f - 0.07f), maxR * 0.28f, 0.072f, 32, modeAge * 0.45f, r, g, b, (int) (135 * ease));
            matrices.pop();
        }

        // 2. 飞剑拖尾光带（帧率无关的距离采样 + 外层灵光晕 + 内层炽白剑丝，剑尾自然拉丝）
        MatrixStack.Entry worldEntry = matrices.peek();
        int coreR = MathHelper.clamp((int) MathHelper.lerp(0.68f, r, 255), 0, 255);
        int coreG = MathHelper.clamp((int) MathHelper.lerp(0.68f, g, 255), 0, 255);
        int coreB = MathHelper.clamp((int) MathHelper.lerp(0.68f, b, 255), 0, 255);
        for (int i = 0; i < BLADE_COUNT; i++) {
            VirtualBlade blade = rs.blades[i];
            if (!blade.visible || !blade.airborne || blade.trailCount < 2) {
                continue;
            }
            int totalPts = blade.trailCount + 1; // 末段直连实时剑尾，彻底消除断节
            for (int k = 0; k < totalPts - 1; k++) {
                Vec3d wP0 = blade.getTrailPoint(k);
                Vec3d wP1 = (k + 1 < blade.trailCount) ? blade.getTrailPoint(k + 1) : blade.liveTailPos;
                Vec3d p0 = wP0.subtract(camPos);
                Vec3d p1 = wP1.subtract(camPos);
                Vec3d seg = p1.subtract(p0);
                if (seg.lengthSquared() < 1.0e-5) {
                    continue;
                }
                float u0 = k / (float) (totalPts - 1);
                float u1 = (k + 1) / (float) (totalPts - 1);
                Vec3d side = seg.crossProduct(camPos.subtract(wP0));
                if (side.lengthSquared() < 1.0e-5) {
                    side = new Vec3d(0.0, 1.0, 0.0);
                } else {
                    side = side.normalize();
                }

                // 2a. 外层柔和灵气尾流
                float outerW0 = 0.092f * u0;
                float outerW1 = 0.092f * u1;
                int outerA0 = MathHelper.clamp((int) (175 * u0 * u0), 0, 210);
                int outerA1 = MathHelper.clamp((int) (205 * u1 * u1), 0, 230);
                emitQuad(worldEntry, vc,
                        p0.subtract(side.multiply(outerW0)), p0.add(side.multiply(outerW0)),
                        p1.add(side.multiply(outerW1)), p1.subtract(side.multiply(outerW1)),
                        r, g, b, outerA0, outerA1);

                // 2b. 内层锋锐剑光丝
                float innerW0 = 0.032f * u0;
                float innerW1 = 0.032f * u1;
                int innerA0 = MathHelper.clamp((int) (220 * u0 * u0), 0, 240);
                int innerA1 = MathHelper.clamp((int) (245 * u1 * u1), 0, 255);
                emitQuad(worldEntry, vc,
                        p0.subtract(side.multiply(innerW0)), p0.add(side.multiply(innerW0)),
                        p1.add(side.multiply(innerW1)), p1.subtract(side.multiply(innerW1)),
                        coreR, coreG, coreB, innerA0, innerA1);
            }
        }

        // 3. 飞剑群锁敌剑印
        if (session.mode == SyncMyriadSwordsPayload.MODE_SWARM && session.lockedTargetId >= 0 && client.world != null) {
            Entity target = client.world.getEntityById(session.lockedTargetId);
            if (target != null && target.isAlive()) {
                Vec3d tp = new Vec3d(
                        MathHelper.lerp(tickDelta, target.prevX, target.getX()),
                        MathHelper.lerp(tickDelta, target.prevY, target.getY()),
                        MathHelper.lerp(tickDelta, target.prevZ, target.getZ())
                );
                int lr = 255;
                int lg = session.forceLocked ? 105 : 228;
                int lb = session.forceLocked ? 68 : 120;
                float lockR = Math.max(0.75f, target.getWidth() * 0.95f);

                matrices.push();
                matrices.translate(tp.x - camPos.x, tp.y - camPos.y, tp.z - camPos.z);
                drawGroundRing(matrices.peek(), vc, lockR - 0.11f, lockR, 0.07f, 28, modeAge * (session.forceLocked ? 2.4f : 1.1f), lr, lg, lb, 225);
                if (session.forceLocked) {
                    drawGroundRing(matrices.peek(), vc, lockR + 0.12f, lockR + 0.20f, 0.08f, 28, -modeAge * 1.8f, 255, 220, 110, 195);
                }
                matrices.pop();
            }
        }

        // 4. 巨剑模式：宽幅挥斩剑气拖尾（定向斩击时爆发炽亮巨型光弧）
        if (session.mode == SyncMyriadSwordsPayload.MODE_GIANT_SWORD && rs.giantCenter != null && rs.giantAxis != null) {
            float slashAge = rs.giantSlashStartNano > 0L ? (float) ((nowNano - rs.giantSlashStartNano) / 1_000_000_000.0) : 99.0f;
            boolean activeSlash = slashAge >= 0.04f && slashAge < 0.36f;
            boolean fastSwing = activeSlash || (client.player != null && owner == client.player
                    && MyriadSwordsClientState.getSmoothedAngSpeedDeg() >= 3.0f);

            // 挥舞拖尾光带
            if (rs.giantTrailCount >= 2) {
                float intensity = activeSlash ? 1.25f : (fastSwing ? 0.90f : 0.36f);
                for (int k = 0; k < rs.giantTrailCount - 1; k++) {
                    float u0 = k / (float) (rs.giantTrailCount - 1);
                    float u1 = (k + 1) / (float) (rs.giantTrailCount - 1);
                    Vec3d h0 = rs.getGiantHilt(k).subtract(camPos);
                    Vec3d t0 = rs.getGiantTip(k).subtract(camPos);
                    Vec3d h1 = rs.getGiantHilt(k + 1).subtract(camPos);
                    Vec3d t1 = rs.getGiantTip(k + 1).subtract(camPos);
                    int a0 = MathHelper.clamp((int) (175 * u0 * u0 * intensity), 0, 215);
                    int a1 = MathHelper.clamp((int) (175 * u1 * u1 * intensity), 0, 215);
                    emitQuad(worldEntry, vc, h0, t0, t1, h1, r, g, b, a0, a1);
                }
            }
        }
    }

    private static void renderBladeModels(
            MinecraftClient client,
            ItemRenderer itemRenderer,
            Entity owner,
            MyriadSwordsClientState.ClientSession session,
            RenderState rs,
            Vec3d camPos,
            long nowNano,
            MatrixStack matrices,
            VertexConsumer itemVc,
            boolean mainSwordPass
    ) {
        Item item = Registries.ITEM.get(session.swordItemRawId);
        ItemStack stack = item != Items.AIR ? new ItemStack(item) : new ItemStack(Items.DIAMOND_SWORD);
        BakedModel model = itemRenderer.getModel(stack, client.world, null, session.ownerEntityId);
        Random random = Random.create(42L);

        // 主剑（0 号）保持本剑原色饱满实体渲染；其余 63 把分剑渲染为更通透的半透明灵气虚影
        float cr = mainSwordPass ? 1.0f : MathHelper.lerp(0.68f, 1.0f, session.r);
        float cg = mainSwordPass ? 1.0f : MathHelper.lerp(0.68f, 1.0f, session.g);
        float cb = mainSwordPass ? 1.0f : MathHelper.lerp(0.68f, 1.0f, session.b);
        float alpha = mainSwordPass ? 1.0f : 0.26f;

        boolean giantMode = session.mode == SyncMyriadSwordsPayload.MODE_GIANT_SWORD;
        float bladeScale = mainSwordPass
                ? (giantMode ? 1.32f : 1.22f)
                : (giantMode ? 1.18f : 1.05f);

        int startIdx = mainSwordPass ? 0 : 1;
        int endIdx = mainSwordPass ? 1 : BLADE_COUNT;

        for (int i = startIdx; i < endIdx; i++) {
            VirtualBlade b = rs.blades[i];
            if (!b.visible) {
                continue;
            }
            if (b.pos.squaredDistanceTo(camPos) > 104.0 * 104.0) {
                continue;
            }

            matrices.push();
            matrices.translate(b.pos.x - camPos.x, b.pos.y - camPos.y, b.pos.z - camPos.z);

            if (!b.airborne) {
                // 修复：原始 BakedModel 剑尖在 +45°（右上），绕 Z 旋 -135° 使剑尖严格垂直朝下（-90°）直插大地！
                float plantedScale = mainSwordPass ? 1.38f : 1.12f;
                matrices.translate(0.0, mainSwordPass ? 0.56 : 0.44, 0.0);
                matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(b.homeYaw));
                matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(b.tiltX));
                matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(-135.0f + b.tiltZ));
                matrices.scale(plantedScale, plantedScale, plantedScale);
            } else {
                // 飞行剑 / 巨剑阵列剑：原始 BakedModel 剑尖在 +45°，绕 Z 旋 -45° 对齐 +X 后再按朝向 dir 旋转，剑尖严格指向前进方向
                Vec3d dir = b.dir.lengthSquared() > 0.01 ? b.dir : new Vec3d(0.0, 1.0, 0.0);
                float yawDeg = (float) (Math.atan2(-dir.x, dir.z) * MathHelper.DEGREES_PER_RADIAN);
                float horiz = MathHelper.sqrt((float) (dir.x * dir.x + dir.z * dir.z));
                float pitchDeg = (float) (Math.atan2(dir.y, horiz) * MathHelper.DEGREES_PER_RADIAN);

                matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-yawDeg - 90.0f));
                matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(pitchDeg));
                if (giantMode) {
                    matrices.multiply(RotationAxis.POSITIVE_X.rotation(rs.giantRollRad));
                }
                matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(90.0f));
                matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(-45.0f));
                matrices.scale(bladeScale, bladeScale, bladeScale);
            }

            matrices.translate(-0.5f, -0.5f, -0.5f);
            renderTintedModel(matrices.peek(), itemVc, model, random, cr, cg, cb, alpha);
            matrices.pop();
        }

        // 巨剑模式外层法相虚影：放大本命剑自身 BakedModel（16.0x，全长约 22.6 格擎天巨剑），与内部 64 剑同轴同滚转零延迟同步
        if (!mainSwordPass && giantMode && rs.giantCenter != null && rs.giantAxis != null) {
            float modeAge = (float) ((nowNano - session.modeStartNano) / 1_000_000_000.0);
            float merge = MathHelper.clamp((modeAge - 0.14f) / 0.24f, 0.0f, 1.0f);
            if (merge > 0.04f) {
                float slashAge = rs.giantSlashStartNano > 0L ? (float) ((nowNano - rs.giantSlashStartNano) / 1_000_000_000.0) : 99.0f;
                boolean activeSlash = slashAge >= 0.0f && slashAge < 0.40f;
                boolean fastSwing = activeSlash || (client.player != null && owner == client.player
                        && MyriadSwordsClientState.getSmoothedAngSpeedDeg() >= 3.0f);
                float shellAlpha = (activeSlash ? 0.38f : (fastSwing ? 0.30f : 0.22f)) * merge;
                Vec3d dir = rs.giantAxis.lengthSquared() > 0.01 ? rs.giantAxis : new Vec3d(0.0, 1.0, 0.0);
                float yawDeg = (float) (Math.atan2(-dir.x, dir.z) * MathHelper.DEGREES_PER_RADIAN);
                float horiz = MathHelper.sqrt((float) (dir.x * dir.x + dir.z * dir.z));
                float pitchDeg = (float) (Math.atan2(dir.y, horiz) * MathHelper.DEGREES_PER_RADIAN);

                // 64 剑阵型纵向覆盖 -8.6 ~ +11.8（中点 +1.6），放大原剑模型 16.0 倍完美包覆
                Vec3d shellCenter = rs.giantCenter.add(dir.multiply(1.60));
                matrices.push();
                matrices.translate(shellCenter.x - camPos.x, shellCenter.y - camPos.y, shellCenter.z - camPos.z);
                matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-yawDeg - 90.0f));
                matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(pitchDeg));
                matrices.multiply(RotationAxis.POSITIVE_X.rotation(rs.giantRollRad));
                matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(90.0f));
                matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(-45.0f));
                matrices.scale(16.0f, 16.0f, 8.5f);
                matrices.translate(-0.5f, -0.5f, -0.5f);
                renderTintedModel(matrices.peek(), itemVc, model, random, cr, cg, cb, shellAlpha);
                matrices.pop();
            }
        }
    }

    private static void renderTintedModel(
            MatrixStack.Entry entry,
            VertexConsumer vc,
            BakedModel model,
            Random random,
            float r, float g, float b, float alpha
    ) {
        for (Direction dir : Direction.values()) {
            random.setSeed(42L);
            for (BakedQuad quad : model.getQuads(null, dir, random)) {
                vc.quad(entry, quad, r, g, b, alpha, FULLBRIGHT, OverlayTexture.DEFAULT_UV);
            }
        }
        random.setSeed(42L);
        for (BakedQuad quad : model.getQuads(null, null, random)) {
            vc.quad(entry, quad, r, g, b, alpha, FULLBRIGHT, OverlayTexture.DEFAULT_UV);
        }
    }

    private static void drawGroundRing(
            MatrixStack.Entry entry,
            VertexConsumer vc,
            float innerR, float outerR, float y,
            int segs, float rot,
            int r, int g, int b, int a
    ) {
        if (outerR <= innerR || a <= 2) return;
        for (int i = 0; i < segs; i++) {
            float a0 = rot + (i / (float) segs) * MathHelper.TAU;
            float a1 = rot + ((i + 1) / (float) segs) * MathHelper.TAU;
            float c0 = MathHelper.cos(a0), s0 = MathHelper.sin(a0);
            float c1 = MathHelper.cos(a1), s1 = MathHelper.sin(a1);
            vc.vertex(entry, c0 * innerR, y, s0 * innerR).color(r, g, b, a).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
            vc.vertex(entry, c1 * innerR, y, s1 * innerR).color(r, g, b, a).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
            vc.vertex(entry, c1 * outerR, y, s1 * outerR).color(r, g, b, a).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
            vc.vertex(entry, c0 * outerR, y, s0 * outerR).color(r, g, b, a).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
        }
    }

    private static void emitQuad(
            MatrixStack.Entry entry,
            VertexConsumer vc,
            Vec3d p0, Vec3d p1, Vec3d p2, Vec3d p3,
            int r, int g, int b, int a0, int a1
    ) {
        vc.vertex(entry, (float) p0.x, (float) p0.y, (float) p0.z).color(r, g, b, a0).texture(0f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
        vc.vertex(entry, (float) p1.x, (float) p1.y, (float) p1.z).color(r, g, b, a0).texture(0f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
        vc.vertex(entry, (float) p2.x, (float) p2.y, (float) p2.z).color(255, 255, 255, a1).texture(1f, 1f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
        vc.vertex(entry, (float) p3.x, (float) p3.y, (float) p3.z).color(255, 255, 255, a1).texture(1f, 0f).overlay(OverlayTexture.DEFAULT_UV).light(FULLBRIGHT).normal(entry, 0f, 1f, 0f);
    }

    private static double sampleGroundY(World world, double x, double refY, double z) {
        int bx = MathHelper.floor(x);
        int bz = MathHelper.floor(z);
        int startY = MathHelper.floor(refY + 4.0);
        BlockPos.Mutable mut = new BlockPos.Mutable();
        for (int y = startY; y >= startY - 10; y--) {
            mut.set(bx, y, bz);
            BlockState st = world.getBlockState(mut);
            VoxelShape shape = st.getCollisionShape(world, mut);
            if (!shape.isEmpty()) {
                return y + shape.getMax(Direction.Axis.Y);
            }
        }
        return refY;
    }

    private static final class DissolvingEffect {
        static final float DURATION_SEC = 0.85f;
        final int ownerEntityId;
        final int swordItemRawId;
        final float r, g, b;
        final RenderState state;
        final long startNano;
        boolean mainReturned = false;

        DissolvingEffect(int ownerEntityId, int swordItemRawId, float r, float g, float b, RenderState state, long startNano) {
            this.ownerEntityId = ownerEntityId;
            this.swordItemRawId = swordItemRawId;
            this.r = r;
            this.g = g;
            this.b = b;
            this.state = state;
            this.startNano = startNano;
        }
    }

    private static final class RenderState {
        final VirtualBlade[] blades = new VirtualBlade[BLADE_COUNT];
        boolean hasServerSnapshot = false;
        Vec3d leaderPos = null;
        Vec3d leaderVel = Vec3d.ZERO;
        final Vec3d[] leaderPathPos = new Vec3d[LEADER_PATH_LEN];
        final Vec3d[] leaderPathVel = new Vec3d[LEADER_PATH_LEN];
        int leaderPathCount = 0;

        Vec3d giantCenter = null;
        Vec3d giantCenterVel = Vec3d.ZERO;
        Vec3d giantAxis = null;
        Vec3d giantAxisVel = Vec3d.ZERO;
        float giantRollRad = 0.0f;
        long giantSlashStartNano = 0L;
        Vec3d giantSlashDir = null;
        Vec3d giantRight = null;
        Vec3d giantNormal = null;
        final Vec3d[] giantHilts = new Vec3d[GIANT_TRAIL_LEN];
        final Vec3d[] giantTips = new Vec3d[GIANT_TRAIL_LEN];
        int giantTrailCount = 0;

        RenderState() {
            for (int i = 0; i < BLADE_COUNT; i++) {
                blades[i] = new VirtualBlade(i);
            }
            assignGiantFormationSlots();
        }

        /**
         * 无人机阵列式擎天巨剑蓝图：精确贴合 16.0x 原剑模型轮廓（护手中心在 along=-2.64、宽 ±4.24；剑身 -1.2~+11.5、宽 ±1.41；剑柄 -3.5~-8.3），
         * 全部 64 把飞剑严格与巨剑同向，在保持整体统一巨剑廓形的前提下加入自然错落的随机微偏移，零穿模。
         */
        private void assignGiantFormationSlots() {
            int idx = 0;
            // 0 号主剑：坐镇擎天巨剑中轴正心
            blades[0].giantAlong = 2.40f;
            blades[0].giantWidth = 0.0f;
            blades[0].giantThick = 0.0f;
            blades[0].giantDirAlong = 1.0f;
            blades[0].giantDirWidth = 0.0f;
            idx = 1;

            // 1. 剑身主体（45 把，沿 -1.15 ~ +10.35 分布于剑刃内部，宽 ±1.05 内并带自然有机错落感）
            int rows = 15;
            for (int row = 0; row < rows && idx < BLADE_COUNT; row++) {
                float u = row / (float) (rows - 1);
                float baseAlong = MathHelper.lerp(u, -1.15f, 10.35f);
                float taper = u > 0.74f ? (1.0f - (u - 0.74f) / 0.26f) : 1.0f;
                float halfW = 0.96f * taper;
                for (int col = -1; col <= 1 && idx < BLADE_COUNT; col++, idx++) {
                    VirtualBlade b = blades[idx];
                    // 确定性伪随机扰动：打破死板网格感，同时严格约束在剑刃轮廓内部
                    float jAlong = MathHelper.sin(idx * 12.9898f + 1.3f) * 0.34f;
                    float jWidth = MathHelper.cos(idx * 7.233f + 0.7f) * 0.18f * taper;
                    float jThick = MathHelper.sin(idx * 19.17f + 2.1f) * 0.26f;

                    b.giantAlong = MathHelper.clamp(baseAlong + jAlong, -1.25f, 10.65f);
                    b.giantWidth = MathHelper.clamp(col * halfW + jWidth, -1.12f * taper, 1.12f * taper);
                    b.giantThick = jThick;
                    b.giantDirAlong = 1.0f;
                    b.giantDirWidth = 0.0f;
                }
            }

            // 2. 护手剑格（10 把，精确对齐原剑模型护手位置 along ≈ -2.64，宽 ±0.65 ~ ±3.45 绝不穿出护手两端）
            for (int k = 0; k < 10 && idx < BLADE_COUNT; k++, idx++) {
                boolean left = k < 5;
                int rank = left ? k : (k - 5);
                float sideSign = left ? -1.0f : 1.0f;
                float jAlong = MathHelper.sin(idx * 9.41f + 0.5f) * 0.24f;
                float jWidth = MathHelper.cos(idx * 13.7f + 1.1f) * 0.14f;
                float jThick = MathHelper.sin(idx * 17.3f) * 0.22f;

                VirtualBlade b = blades[idx];
                b.giantAlong = -2.64f + jAlong;
                b.giantWidth = sideSign * MathHelper.clamp(0.70f + rank * 0.67f + jWidth, 0.55f, 3.55f);
                b.giantThick = jThick;
                b.giantDirAlong = 1.0f;
                b.giantDirWidth = 0.0f;
            }

            // 3. 剑柄与剑首（8 把，精确贴合原剑柄 -3.70 ~ -7.85，宽 ±0.28 内带轻微错落感）
            for (int k = 0; k < 8 && idx < BLADE_COUNT; k++, idx++) {
                float u = k / 7.0f;
                float jAlong = MathHelper.sin(idx * 11.3f) * 0.22f;
                float jWidth = MathHelper.cos(idx * 15.9f) * 0.24f;
                float jThick = MathHelper.sin(idx * 21.7f) * 0.18f;

                VirtualBlade b = blades[idx];
                b.giantAlong = MathHelper.lerp(u, -3.70f, -7.85f) + jAlong;
                b.giantWidth = jWidth;
                b.giantThick = jThick;
                b.giantDirAlong = 1.0f;
                b.giantDirWidth = 0.0f;
            }
        }

        void initArraySlots(World world, Vec3d center, boolean freshReveal) {
            // 0 号主剑：坐镇剑阵正中央作为「阵眼」
            double eyeGroundY = sampleGroundY(world, center.x, center.y, center.z);
            VirtualBlade mainEye = blades[0];
            mainEye.homePos = new Vec3d(center.x, eyeGroundY, center.z);
            mainEye.homeYaw = 0.0f;
            mainEye.tiltX = 0.0f;
            mainEye.tiltZ = 0.0f;
            mainEye.revealDelaySec = 0.0f;
            if (freshReveal) {
                mainEye.visible = false;
                mainEye.pos = mainEye.homePos.add(0.0, 1.65, 0.0);
                mainEye.vel = Vec3d.ZERO;
                mainEye.dir = new Vec3d(0.0, -1.0, 0.0);
                mainEye.airborne = false;
                mainEye.trailCount = 0;
            }

            // 1..63 号虚影分剑：4 圈共 63 把（9 + 14 + 18 + 22）
            int[] ringCounts = {9, 14, 18, 22};
            double[] ringRadii = {2.4, 4.7, 7.1, 9.5};
            int idx = 1;
            for (int ring = 0; ring < ringCounts.length; ring++) {
                int cnt = ringCounts[ring];
                double baseR = ringRadii[ring];
                for (int k = 0; k < cnt && idx < BLADE_COUNT; k++, idx++) {
                    double jitterA = MathHelper.sin(idx * 3.7f) * 0.11;
                    double jitterR = MathHelper.cos(idx * 2.3f) * 0.38;
                    double ang = (k / (double) cnt) * MathHelper.TAU + ring * 0.30 + jitterA;
                    double r = baseR + jitterR;
                    double gx = center.x + Math.cos(ang) * r;
                    double gz = center.z + Math.sin(ang) * r;
                    double gy = sampleGroundY(world, gx, center.y, gz);

                    VirtualBlade b = blades[idx];
                    b.homePos = new Vec3d(gx, gy, gz);
                    b.homeYaw = (float) (-ang * MathHelper.DEGREES_PER_RADIAN + 90.0);
                    b.tiltX = MathHelper.sin(idx * 4.1f) * 10.0f;
                    b.tiltZ = MathHelper.cos(idx * 5.3f) * 9.0f;
                    b.revealDelaySec = freshReveal ? (0.10f + ring * 0.26f + (k / (float) cnt) * 0.32f) : 0.0f;
                    if (freshReveal) {
                        b.visible = false;
                        b.pos = b.homePos.add(0.0, 1.45, 0.0);
                        b.vel = Vec3d.ZERO;
                        b.dir = new Vec3d(0.0, -1.0, 0.0);
                        b.airborne = false;
                        b.trailCount = 0;
                    }
                }
            }
        }

        void pushLeaderPath(Vec3d pos, Vec3d vel) {
            if (leaderPathCount < LEADER_PATH_LEN) {
                leaderPathPos[leaderPathCount] = pos;
                leaderPathVel[leaderPathCount] = vel;
                leaderPathCount++;
            } else {
                System.arraycopy(leaderPathPos, 1, leaderPathPos, 0, LEADER_PATH_LEN - 1);
                System.arraycopy(leaderPathVel, 1, leaderPathVel, 0, LEADER_PATH_LEN - 1);
                leaderPathPos[LEADER_PATH_LEN - 1] = pos;
                leaderPathVel[LEADER_PATH_LEN - 1] = vel;
            }
        }

        Vec3d sampleLeaderPos(float delayFrac) {
            if (leaderPathCount == 0) return leaderPos != null ? leaderPos : Vec3d.ZERO;
            int idx = MathHelper.clamp(Math.round((1.0f - delayFrac * 0.85f) * (leaderPathCount - 1)), 0, leaderPathCount - 1);
            return leaderPathPos[idx];
        }

        Vec3d sampleLeaderVel(float delayFrac) {
            if (leaderPathCount == 0) return leaderVel;
            int idx = MathHelper.clamp(Math.round((1.0f - delayFrac * 0.85f) * (leaderPathCount - 1)), 0, leaderPathCount - 1);
            return leaderPathVel[idx];
        }

        void pushGiantTrail(Vec3d hilt, Vec3d tip) {
            if (giantTrailCount < GIANT_TRAIL_LEN) {
                giantHilts[giantTrailCount] = hilt;
                giantTips[giantTrailCount] = tip;
                giantTrailCount++;
            } else {
                System.arraycopy(giantHilts, 1, giantHilts, 0, GIANT_TRAIL_LEN - 1);
                System.arraycopy(giantTips, 1, giantTips, 0, GIANT_TRAIL_LEN - 1);
                giantHilts[GIANT_TRAIL_LEN - 1] = hilt;
                giantTips[GIANT_TRAIL_LEN - 1] = tip;
            }
        }

        Vec3d getGiantHilt(int i) { return giantHilts[i]; }
        Vec3d getGiantTip(int i) { return giantTips[i]; }
    }

    private static final class VirtualBlade {
        final float phase;
        final float flockAngle;
        final float flockRadiusFactor;

        Vec3d homePos = Vec3d.ZERO;
        float homeYaw = 0.0f;
        float tiltX = 0.0f;
        float tiltZ = 0.0f;
        float revealDelaySec = 0.0f;
        boolean visible = false;
        boolean airborne = false;
        Vec3d pos = Vec3d.ZERO;
        Vec3d vel = Vec3d.ZERO;
        Vec3d dir = new Vec3d(0.0, 1.0, 0.0);

        // 服务端权威快照目标
        boolean hasNetPos = false;
        boolean netVisible = false;
        boolean netAirborne = false;
        Vec3d netPos = Vec3d.ZERO;
        Vec3d netDir = new Vec3d(0.0, -1.0, 0.0);

        // 巨剑无人机阵列槽位参数
        float giantAlong = 0.0f;
        float giantWidth = 0.0f;
        float giantThick = 0.0f;
        float giantDirAlong = 1.0f;
        float giantDirWidth = 0.0f;

        final Vec3d[] trail = new Vec3d[TRAIL_LEN];
        int trailCount = 0;
        long lastTrailNano = 0L;
        Vec3d liveTailPos = Vec3d.ZERO;

        VirtualBlade(int index) {
            this.phase = index * 1.17f;
            this.flockAngle = index * 2.39996f; // 黄金角均匀分布
            this.flockRadiusFactor = 0.55f + 0.55f * Math.abs(MathHelper.sin(index * 1.73f));
        }

        void pushTrailSample(Vec3d tailPos, long nowNano, boolean moving) {
            this.liveTailPos = tailPos;
            if (!moving) {
                if (trailCount > 0 && nowNano - lastTrailNano >= 28_000_000L) {
                    System.arraycopy(trail, 1, trail, 0, trailCount - 1);
                    trailCount--;
                    lastTrailNano = nowNano;
                }
                return;
            }
            if (trailCount == 0) {
                trail[trailCount++] = tailPos;
                lastTrailNano = nowNano;
                return;
            }
            Vec3d last = trail[trailCount - 1];
            double distSq = tailPos.squaredDistanceTo(last);
            if (distSq >= 0.22 * 0.22 || nowNano - lastTrailNano >= 28_000_000L) {
                if (trailCount < TRAIL_LEN) {
                    trail[trailCount++] = tailPos;
                } else {
                    System.arraycopy(trail, 1, trail, 0, TRAIL_LEN - 1);
                    trail[TRAIL_LEN - 1] = tailPos;
                }
                lastTrailNano = nowNano;
            }
        }

        Vec3d getTrailPoint(int i) {
            return trail[i];
        }
    }
}

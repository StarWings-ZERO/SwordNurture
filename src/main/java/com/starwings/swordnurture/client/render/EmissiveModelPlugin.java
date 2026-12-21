package com.starwings.swordnurture.client.render;

import com.starwings.swordnurture.SwordNurture;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.fabricmc.fabric.api.renderer.v1.Renderer;
import net.fabricmc.fabric.api.renderer.v1.RendererAccess;
import net.fabricmc.fabric.api.renderer.v1.material.BlendMode;
import net.fabricmc.fabric.api.renderer.v1.material.RenderMaterial;
import net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter;
import net.fabricmc.fabric.api.renderer.v1.model.ForwardingBakedModel;
import net.fabricmc.fabric.api.renderer.v1.render.RenderContext;
import net.fabricmc.fabric.api.util.TriState;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.render.model.BakedQuad;
import net.minecraft.client.texture.Sprite;
import net.minecraft.client.texture.SpriteAtlasTexture;
import net.minecraft.client.util.ModelIdentifier;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.BlockRenderView;

import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

/**
 * 为具有局部自发光部位的方块与物品自动叠加全亮（emissive）贴图层，
 * 原生兼容原版渲染、Sodium 与 Iris 光影，且通过微法向偏移杜绝 Z-fighting。
 */
public class EmissiveModelPlugin implements ModelLoadingPlugin {

    private static final Set<String> EMISSIVE_BLOCKS = Set.of(
            "sword_stele",
            "sword_altar",
            "sword_forge",
            "spirit_array_node",
            "profound_array_node",
            "supreme_array_node",
            "budding_spirit_stone",
            "spirit_stone_block",
            "small_spirit_bud",
            "medium_spirit_bud",
            "large_spirit_bud",
            "spirit_cluster"
    );

    private static final Set<String> EMISSIVE_ITEMS = Set.of(
            "sword_manual",
            "spirit_stone",
            "formation_diagram",
            "spirit_crystal",
            "soul_sword_core",
            "taixu_essence",
            "sword_insight_jade",
            "seal_space",
            "seal_agility",
            "seal_guardian",
            "seal_blood",
            "seal_elements",
            "seal_soul"
    );

    @Override
    public void onInitializeModelLoader(Context pluginContext) {
        pluginContext.modifyModelAfterBake().register((original, context) -> {
            if (original == null) {
                return null;
            }
            ModelIdentifier topId = context.topLevelId();
            if (topId == null) {
                return original;
            }
            Identifier id = topId.id();
            if (!SwordNurture.MOD_ID.equals(id.getNamespace())) {
                return original;
            }
            String path = id.getPath();
            if (EMISSIVE_BLOCKS.contains(path)) {
                Identifier baseSprite = Identifier.of(SwordNurture.MOD_ID, "block/" + path);
                Identifier emissiveSprite = Identifier.of(SwordNurture.MOD_ID, "block/" + path + "_emissive");
                return new EmissiveForwardingModel(original, baseSprite, emissiveSprite);
            }
            if ("inventory".equals(topId.variant()) && EMISSIVE_ITEMS.contains(path)) {
                Identifier baseSprite = Identifier.of(SwordNurture.MOD_ID, "item/" + path);
                Identifier emissiveSprite = Identifier.of(SwordNurture.MOD_ID, "item/" + path + "_emissive");
                return new EmissiveForwardingModel(original, baseSprite, emissiveSprite);
            }
            return original;
        });
    }

    private static final class EmissiveForwardingModel extends ForwardingBakedModel {
        private static final Direction[] ALL_FACES = {
                Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST, Direction.UP, Direction.DOWN, null
        };
        private static final float NORMAL_OFFSET = 0.0018f;

        private final Identifier baseSpriteId;
        private final Identifier emissiveSpriteId;
        private Sprite cachedEmissiveSprite;
        private RenderMaterial cachedMaterial;

        private EmissiveForwardingModel(BakedModel wrapped, Identifier baseSpriteId, Identifier emissiveSpriteId) {
            this.wrapped = wrapped;
            this.baseSpriteId = baseSpriteId;
            this.emissiveSpriteId = emissiveSpriteId;
        }

        @Override
        public boolean isVanillaAdapter() {
            return false;
        }

        @Override
        public void emitBlockQuads(BlockRenderView blockView, BlockState state, BlockPos pos,
                                   Supplier<Random> randomSupplier, RenderContext context) {
            super.emitBlockQuads(blockView, state, pos, randomSupplier, context);
            emitEmissiveOverlay(state, randomSupplier, context);
        }

        @Override
        public void emitItemQuads(ItemStack stack, Supplier<Random> randomSupplier, RenderContext context) {
            super.emitItemQuads(stack, randomSupplier, context);
            emitEmissiveOverlay(null, randomSupplier, context);
        }

        private void emitEmissiveOverlay(BlockState state, Supplier<Random> randomSupplier, RenderContext context) {
            RenderMaterial mat = getEmissiveMaterial();
            Sprite emissiveSprite = getEmissiveSprite();
            if (mat == null || emissiveSprite == null) {
                return;
            }
            QuadEmitter emitter = context.getEmitter();
            float dstU0 = emissiveSprite.getMinU();
            float dstU1 = emissiveSprite.getMaxU();
            float dstV0 = emissiveSprite.getMinV();
            float dstV1 = emissiveSprite.getMaxV();

            for (Direction cullFace : ALL_FACES) {
                List<BakedQuad> quads = this.wrapped.getQuads(state, cullFace, randomSupplier.get());
                if (quads.isEmpty()) {
                    continue;
                }
                for (BakedQuad quad : quads) {
                    Sprite src = quad.getSprite();
                    if (src == null || !this.baseSpriteId.equals(src.getContents().getId())) {
                        continue;
                    }
                    float srcU0 = src.getMinU();
                    float srcU1 = src.getMaxU();
                    float srcV0 = src.getMinV();
                    float srcV1 = src.getMaxV();
                    float du = srcU1 - srcU0;
                    float dv = srcV1 - srcV0;
                    if (Math.abs(du) < 1e-6f || Math.abs(dv) < 1e-6f) {
                        continue;
                    }

                    emitter.fromVanilla(quad, mat, cullFace);
                    Direction face = quad.getFace();
                    float ox = face.getOffsetX() * NORMAL_OFFSET;
                    float oy = face.getOffsetY() * NORMAL_OFFSET;
                    float oz = face.getOffsetZ() * NORMAL_OFFSET;

                    for (int v = 0; v < 4; v++) {
                        emitter.pos(v, emitter.x(v) + ox, emitter.y(v) + oy, emitter.z(v) + oz);
                        float nu = dstU0 + ((emitter.u(v) - srcU0) / du) * (dstU1 - dstU0);
                        float nv = dstV0 + ((emitter.v(v) - srcV0) / dv) * (dstV1 - dstV0);
                        emitter.uv(v, nu, nv);
                        emitter.color(v, 0xFFFFFFFF);
                    }
                    emitter.emit();
                }
            }
        }

        private Sprite getEmissiveSprite() {
            if (this.cachedEmissiveSprite == null) {
                MinecraftClient client = MinecraftClient.getInstance();
                if (client != null) {
                    this.cachedEmissiveSprite = client.getSpriteAtlas(SpriteAtlasTexture.BLOCK_ATLAS_TEXTURE)
                            .apply(this.emissiveSpriteId);
                }
            }
            return this.cachedEmissiveSprite;
        }

        private RenderMaterial getEmissiveMaterial() {
            if (this.cachedMaterial == null) {
                Renderer renderer = RendererAccess.INSTANCE.getRenderer();
                if (renderer != null) {
                    this.cachedMaterial = renderer.materialFinder()
                            .blendMode(BlendMode.CUTOUT_MIPPED)
                            .emissive(true)
                            .disableDiffuse(true)
                            .ambientOcclusion(TriState.FALSE)
                            .find();
                }
            }
            return this.cachedMaterial;
        }
    }
}

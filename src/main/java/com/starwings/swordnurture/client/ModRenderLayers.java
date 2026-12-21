package com.starwings.swordnurture.client;

import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.RenderPhase;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.util.Identifier;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 自定义半透明渲染层工厂（Iris 光影兼容）：
 * 提供关闭深度写入（{@code COLOR_MASK}）的体积雾与斩痕渲染层，
 * 彻底修复大面积半透明雾团写入深度缓冲导致后方水体被剔除变透明的问题。
 */
public final class ModRenderLayers extends RenderPhase {
    private static final Map<Identifier, RenderLayer> NO_DEPTH_TRANSLUCENT_CACHE = new ConcurrentHashMap<>();

    private ModRenderLayers(String name, Runnable beginAction, Runnable endAction) {
        super(name, beginAction, endAction);
    }

    /**
     * 与 {@code getEntityTranslucent(..., false)} 相同的 Iris 安全着色器（不触发 HDR 爆白），
     * 但关闭深度写入（{@code COLOR_MASK}），确保透过雾气/云浪/斩痕依然能清晰看见后方水体与半透明方块。
     */
    public static RenderLayer translucentNoDepth(Identifier texture) {
        return NO_DEPTH_TRANSLUCENT_CACHE.computeIfAbsent(texture, tex -> {
            RenderLayer.MultiPhaseParameters params = RenderLayer.MultiPhaseParameters.builder()
                    .program(ENTITY_TRANSLUCENT_PROGRAM)
                    .texture(new Texture(tex, false, false))
                    .transparency(TRANSLUCENT_TRANSPARENCY)
                    .cull(DISABLE_CULLING)
                    .lightmap(ENABLE_LIGHTMAP)
                    .overlay(ENABLE_OVERLAY_COLOR)
                    .writeMaskState(COLOR_MASK)
                    .build(false);
            return RenderLayer.of(
                    "swordnurture_translucent_no_depth",
                    VertexFormats.POSITION_COLOR_TEXTURE_OVERLAY_LIGHT_NORMAL,
                    VertexFormat.DrawMode.QUADS,
                    1536,
                    false,
                    true,
                    params
            );
        });
    }
}

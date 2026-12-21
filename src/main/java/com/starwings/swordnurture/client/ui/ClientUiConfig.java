package com.starwings.swordnurture.client.ui;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 客户端 UI 轻量化配置（持久化至 config/swordnurture-client.json，可在《养剑录》设置页实时修改）。
 */
public final class ClientUiConfig {
    public enum HudPosition {
        BOTTOM_RIGHT("右下角"),
        BOTTOM_LEFT("左下角"),
        HIDDEN("隐藏");

        private final String label;

        HudPosition(String label) {
            this.label = label;
        }

        public String getLabel() {
            return label;
        }

        public HudPosition next() {
            HudPosition[] vals = values();
            return vals[(ordinal() + 1) % vals.length];
        }
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path CONFIG_PATH = FabricLoader.getInstance()
            .getConfigDir()
            .resolve("swordnurture-client.json");

    private static Data data = new Data();
    private static boolean loaded = false;

    private static final class Data {
        String hudPosition = HudPosition.BOTTOM_RIGHT.name();
        boolean hudAutoFade = true;
    }

    private ClientUiConfig() {
    }

    public static void load() {
        if (loaded) {
            return;
        }
        loaded = true;
        if (!Files.exists(CONFIG_PATH)) {
            return;
        }
        try {
            String raw = Files.readString(CONFIG_PATH, StandardCharsets.UTF_8);
            Data parsed = GSON.fromJson(raw, Data.class);
            if (parsed != null) {
                data = parsed;
            }
        } catch (Exception ignored) {
            data = new Data();
        }
    }

    public static void save() {
        try {
            Files.createDirectories(CONFIG_PATH.getParent());
            Files.writeString(CONFIG_PATH, GSON.toJson(data), StandardCharsets.UTF_8);
        } catch (IOException ignored) {
        }
    }

    public static HudPosition getHudPosition() {
        load();
        if (data.hudPosition == null) {
            return HudPosition.BOTTOM_RIGHT;
        }
        try {
            return HudPosition.valueOf(data.hudPosition);
        } catch (IllegalArgumentException e) {
            return HudPosition.BOTTOM_RIGHT;
        }
    }

    public static void setHudPosition(HudPosition pos) {
        load();
        data.hudPosition = pos.name();
        save();
    }

    public static boolean isHudAutoFade() {
        load();
        return data.hudAutoFade;
    }

    public static void setHudAutoFade(boolean autoFade) {
        load();
        data.hudAutoFade = autoFade;
        save();
    }
}

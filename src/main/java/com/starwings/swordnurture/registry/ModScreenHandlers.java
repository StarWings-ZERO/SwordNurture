package com.starwings.swordnurture.registry;

import com.starwings.swordnurture.SwordNurture;
import com.starwings.swordnurture.screen.SwordForgeScreenHandler;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.resource.featuretoggle.FeatureFlags;
import net.minecraft.screen.ScreenHandlerType;
import net.minecraft.util.Identifier;

public class ModScreenHandlers {
    public static final ScreenHandlerType<SwordForgeScreenHandler> SWORD_FORGE = Registry.register(
            Registries.SCREEN_HANDLER,
            Identifier.of(SwordNurture.MOD_ID, "sword_forge"),
            new ScreenHandlerType<>(SwordForgeScreenHandler::new, FeatureFlags.VANILLA_FEATURES)
    );

    public static void register() {}
}

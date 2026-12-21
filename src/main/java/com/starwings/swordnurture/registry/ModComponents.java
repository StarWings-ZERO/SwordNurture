package com.starwings.swordnurture.registry;

import com.mojang.serialization.Codec;
import com.starwings.swordnurture.SwordNurture;
import com.starwings.swordnurture.component.SwordNurtureData;
import net.minecraft.component.ComponentType;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.Identifier;

public class ModComponents {
    public static final ComponentType<SwordNurtureData> SWORD_DATA = Registry.register(
            Registries.DATA_COMPONENT_TYPE,
            Identifier.of(SwordNurture.MOD_ID, "sword_data"),
            ComponentType.<SwordNurtureData>builder()
                    .codec(SwordNurtureData.CODEC)
                    .packetCodec(SwordNurtureData.PACKET_CODEC)
                    .build()
    );

    public static final ComponentType<Integer> DIAGRAM_TIER = Registry.register(
            Registries.DATA_COMPONENT_TYPE,
            Identifier.of(SwordNurture.MOD_ID, "diagram_tier"),
            ComponentType.<Integer>builder()
                    .codec(Codec.INT)
                    .packetCodec(PacketCodecs.VAR_INT)
                    .build()
    );

    public static void register() {}
}
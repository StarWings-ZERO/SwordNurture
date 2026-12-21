package com.starwings.swordnurture.registry;

import com.starwings.swordnurture.SwordNurture;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.Identifier;

public class ModSounds {
    public static final SoundEvent SWORD_INSERT = register("sword_insert");
    public static final SoundEvent SWORD_DRAW = register("sword_draw");
    public static final SoundEvent SWORD_CALL = register("sword_call");
    public static final SoundEvent MYRIAD_SUMMON_RING = register("myriad_summon_ring");
    public static final SoundEvent MYRIAD_WHOOSH_LIGHT = register("myriad_whoosh_light");
    public static final SoundEvent MYRIAD_BLADE_FLICK = register("myriad_blade_flick");
    public static final SoundEvent MYRIAD_SLASH_HIT = register("myriad_slash_hit");
    public static final SoundEvent MYRIAD_IMPACT_STAB = register("myriad_impact_stab");
    public static final SoundEvent MYRIAD_GIANT_SWEEP = register("myriad_giant_sweep");

    private static SoundEvent register(String name) {
        Identifier id = Identifier.of(SwordNurture.MOD_ID, name);
        return Registry.register(Registries.SOUND_EVENT, id, SoundEvent.of(id));
    }

    public static void register() {}
}
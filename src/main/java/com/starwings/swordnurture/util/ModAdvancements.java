package com.starwings.swordnurture.util;

import com.starwings.swordnurture.SwordNurture;
import net.minecraft.advancement.AdvancementEntry;
import net.minecraft.advancement.AdvancementProgress;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Identifier;

/**
 * 修仙进度（成就）统一发放工具。
 */
public final class ModAdvancements {
    public static final String BLOOD_PACT = "story/blood_pact";
    public static final String SWORD_AWAKENING = "story/sword_awakening";
    public static final String REALM_NINGGANG = "story/realm_ninggang";
    public static final String REALM_JIANXIN = "story/realm_jianxin";
    public static final String REALM_TAIXU = "story/realm_taixu";
    public static final String CLOUD_TILT = "story/cloud_tilt";
    public static final String SWORD_FLIGHT = "story/sword_flight";
    public static final String FORMATION_MASTER = "story/formation_master";
    public static final String REFORGE_SWORD = "story/reforge_sword";
    public static final String SWORD_STELE_INSIGHT = "story/sword_stele_insight";

    private ModAdvancements() {
    }

    public static void grant(ServerPlayerEntity player, String path) {
        if (player == null) {
            return;
        }
        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }
        AdvancementEntry entry = server.getAdvancementLoader().get(Identifier.of(SwordNurture.MOD_ID, path));
        if (entry == null) {
            return;
        }
        AdvancementProgress progress = player.getAdvancementTracker().getProgress(entry);
        if (!progress.isDone()) {
            for (String criterion : progress.getUnobtainedCriteria()) {
                player.getAdvancementTracker().grantCriterion(entry, criterion);
            }
        }
    }
}

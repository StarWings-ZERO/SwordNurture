package com.starwings.swordnurture.component;

import net.minecraft.util.Formatting;

public enum SwordRealm {
    MORTAL(0, "凡刃", 0, 0, 0, 0.0, 0.0, Formatting.GRAY),
    AWAKENED(1, "蕴芒", 1000, 200, 2, 2.0, 0.0, Formatting.AQUA),
    SPIRITUAL(2, "凝罡", 5000, 800, 3, 4.5, 0.15, Formatting.GREEN),
    SOUL_FORGED(3, "剑心", 20000, 2500, 5, 8.0, 0.25, Formatting.LIGHT_PURPLE),
    SWORD_IMMORTAL(4, "太虚", Integer.MAX_VALUE, 8000, 6, 13.0, 0.40, Formatting.GOLD);

    private final int level;
    private final String displayName;
    private final int maxCultivation;
    private final int maxSpiritEnergy;
    private final int maxSlots;
    private final double attackDamageBonus;
    private final double attackSpeedBonus;
    private final Formatting color;

    SwordRealm(int level, String displayName, int maxCultivation, int maxSpiritEnergy, int maxSlots,
               double attackDamageBonus, double attackSpeedBonus, Formatting color) {
        this.level = level;
        this.displayName = displayName;
        this.maxCultivation = maxCultivation;
        this.maxSpiritEnergy = maxSpiritEnergy;
        this.maxSlots = maxSlots;
        this.attackDamageBonus = attackDamageBonus;
        this.attackSpeedBonus = attackSpeedBonus;
        this.color = color;
    }

    public int getLevel() {
        return level;
    }

    public String getDisplayName() {
        return displayName;
    }

    public int getMaxCultivation() {
        return maxCultivation;
    }

    public int getMaxSpiritEnergy() {
        return maxSpiritEnergy;
    }

    public int getMaxSlots() {
        return maxSlots;
    }

    public double getAttackDamageBonus() {
        return attackDamageBonus;
    }

    public double getAttackSpeedBonus() {
        return attackSpeedBonus;
    }

    public Formatting getColor() {
        return color;
    }

    public static SwordRealm byLevel(int level) {
        for (SwordRealm realm : values()) {
            if (realm.level == level) {
                return realm;
            }
        }
        return MORTAL;
    }
}
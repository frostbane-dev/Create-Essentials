package com.stackultra.essentials.content.magnet;

import java.util.Locale;

public enum MagnetTier {
    TIER_1("rotational_magnet", 1_800, 5.0D),
    TIER_2("precision_magnet", 4_500, 10.0D),
    BACKPACK("magnetic_backpack", 9_000, 10.0D);

    public static final int MAX_CAPACITY_LEVEL = 3;

    private final String id;
    private final int baseCharges;
    private final double pullRadius;

    MagnetTier(String id, int baseCharges, double pullRadius) {
        this.id = id;
        this.baseCharges = baseCharges;
        this.pullRadius = pullRadius;
    }

    public String id() {
        return id;
    }

    public int baseCharges() {
        return baseCharges;
    }

    public int maxCharge(int capacityLevel) {
        int level = Math.clamp(capacityLevel, 0, MAX_CAPACITY_LEVEL);
        return baseCharges + (baseCharges * level) / MAX_CAPACITY_LEVEL;
    }

    public double pullRadius() {
        return pullRadius;
    }

    public boolean hasFilterSlots() {
        return this == TIER_2 || this == BACKPACK;
    }

    public static String formatCharge(int charge) {
        return String.format(Locale.ROOT, "%,d", Math.max(0, charge));
    }
}

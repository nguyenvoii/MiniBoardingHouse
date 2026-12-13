package com.group7.minihouse.shared.util;

import java.util.Locale;

public final class PlateNormalizer {

    private PlateNormalizer() {}

    public static String normalize(String raw) {
        if (raw == null) {
            return null;
        }
        String normalized = raw.replaceAll("[^A-Za-z0-9]", "").toUpperCase(Locale.ROOT);
        return normalized.isEmpty() ? null : normalized;
    }
}

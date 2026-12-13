package com.group7.minihouse.shared.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PlateNormalizerTest {

    @ParameterizedTest
    @ValueSource(strings = {"59A1-123.45", "59a1 12345", " 59A1.12345 "})
    void normalizesDifferentPlateFormats(String plate) {
        assertEquals("59A112345", PlateNormalizer.normalize(plate));
    }

    @Test
    void returnsNullForMissingOrEmptyPlate() {
        assertNull(PlateNormalizer.normalize(null));
        assertNull(PlateNormalizer.normalize("  "));
        assertNull(PlateNormalizer.normalize("- ."));
    }

    @Test
    void keepsOnlyAsciiLettersAndDigits() {
        assertEquals("A9", PlateNormalizer.normalize("aĐéß９9"));
    }
}

package com.group7.minihouse.chi.service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class TenantServiceCccdTest {
    @ParameterizedTest
    @ValueSource(strings = {"012345678901", "079123456789", "123456789", " 012345678901 ", "01234567890"})
    void soCccdHopLe(String value) {
        assertTrue(TenantService.isValidIdentity(value));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "GUEST-15", "12345678", "1234567890123", "01234567890a", "0123 4567 8901", "12.345.678.901"})
    void soCccdKhongHopLe(String value) {
        assertFalse(TenantService.isValidIdentity(value));
    }
}

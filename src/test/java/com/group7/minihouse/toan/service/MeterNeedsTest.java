package com.group7.minihouse.toan.service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.group7.minihouse.shared.entity.RentalContract;
import org.junit.jupiter.api.Test;

/** Phòng chỉ cần ghi chỉ số khi hợp đồng dùng công tơ cho ít nhất một loại (điện hoặc nước). */
class MeterNeedsTest {

    private static RentalContract contract(String electric, String water) {
        var c = new RentalContract();
        c.setElectricMode(electric);
        c.setWaterMode(water);
        return c;
    }

    @Test
    void contractByMeterNeedsReadings() {
        assertTrue(MeterReadingService.needsMeters(contract("BY_METER", "BY_METER")));
    }

    @Test
    void oneMeteredUtilityIsEnough() {
        assertTrue(MeterReadingService.needsMeters(contract("BY_METER", "FIXED_ROOM")));
        assertTrue(MeterReadingService.needsMeters(contract("SHARED", "BY_METER")));
    }

    @Test
    void noMeteredUtilityNeedsNoReadings() {
        assertFalse(MeterReadingService.needsMeters(contract("SHARED", "PER_PERSON")));
        assertFalse(MeterReadingService.needsMeters(contract("SHARED", "SHARED")));
    }
}

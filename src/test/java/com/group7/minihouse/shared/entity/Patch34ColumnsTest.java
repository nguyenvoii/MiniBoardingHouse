package com.group7.minihouse.shared.entity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class Patch34ColumnsTest {

    @Test
    void contractDefaultsToByMeter() {
        var contract = new RentalContract();
        assertEquals("BY_METER", contract.getElectricMode());
        assertEquals("BY_METER", contract.getWaterMode());
        assertEquals("PER_RESIDENT", new Property().getSharedAllocation());
        assertNull(new Room().getWaterMode());
    }
}

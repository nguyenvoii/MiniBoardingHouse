package com.group7.minihouse.shared.util;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.group7.minihouse.shared.entity.Property;
import com.group7.minihouse.shared.entity.Room;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class UtilityModesTest {

    @Test
    void roomInheritsPropertyModes() {
        Room room = roomWithPropertyModes();

        assertEquals(new UtilityModes.Modes("SHARED", "PER_PERSON", new BigDecimal("45000")),
                UtilityModes.resolve(room));
    }

    @Test
    void roomOverridesPropertyModes() {
        Room room = roomWithPropertyModes();
        room.setElectricMode("BY_METER");
        room.setWaterMode("FIXED_ROOM");
        room.setWaterFixedPrice(new BigDecimal("80000"));

        assertEquals(new UtilityModes.Modes("BY_METER", "FIXED_ROOM", new BigDecimal("80000")),
                UtilityModes.resolve(room));
    }

    @Test
    void roomPriceAppliesOnlyWithRoomWaterMode() {
        Room room = roomWithPropertyModes();
        room.setWaterFixedPrice(new BigDecimal("80000"));
        assertEquals(new UtilityModes.Modes("SHARED", "PER_PERSON", new BigDecimal("45000")),
                UtilityModes.resolve(room));

        room.setWaterMode("FIXED_ROOM");
        room.setWaterFixedPrice(null);
        assertEquals(new UtilityModes.Modes("SHARED", "FIXED_ROOM", null), UtilityModes.resolve(room));
    }

    @Test
    void missingModesDefaultToMetered() {
        Room room = new Room();
        var defaults = new UtilityModes.Modes("BY_METER", "BY_METER", null);
        assertEquals(defaults, UtilityModes.resolve(room));

        Property property = new Property();
        property.setElectricMode(null);
        property.setWaterMode(null);
        room.setProperty(property);
        assertEquals(defaults, UtilityModes.resolve(room));
    }

    private static Room roomWithPropertyModes() {
        Property property = new Property();
        property.setElectricMode("SHARED");
        property.setWaterMode("PER_PERSON");
        property.setWaterFixedPrice(new BigDecimal("45000"));
        Room room = new Room();
        room.setProperty(property);
        return room;
    }
}

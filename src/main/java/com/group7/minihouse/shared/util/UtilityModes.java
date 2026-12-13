package com.group7.minihouse.shared.util;

import com.group7.minihouse.shared.entity.Property;
import com.group7.minihouse.shared.entity.Room;
import java.math.BigDecimal;

public final class UtilityModes {

    public static final String BY_METER = "BY_METER";
    public static final String SHARED = "SHARED";
    public static final String FIXED_ROOM = "FIXED_ROOM";
    public static final String PER_PERSON = "PER_PERSON";
    public static final String PER_RESIDENT = "PER_RESIDENT";
    public static final String PER_ROOM = "PER_ROOM";

    private UtilityModes() {}

    public record Modes(String electric, String water, BigDecimal waterFixedPrice) {}

    public static Modes resolve(Room room) {
        Property property = room.getProperty();
        String electric = room.getElectricMode();
        if (electric == null && property != null) {
            electric = property.getElectricMode();
        }

        String water = room.getWaterMode();
        BigDecimal waterFixedPrice = null;
        if (water != null) {
            waterFixedPrice = room.getWaterFixedPrice();
        } else if (property != null) {
            water = property.getWaterMode();
            waterFixedPrice = property.getWaterFixedPrice();
        }

        return new Modes(electric == null ? BY_METER : electric,
                water == null ? BY_METER : water, waterFixedPrice);
    }
}

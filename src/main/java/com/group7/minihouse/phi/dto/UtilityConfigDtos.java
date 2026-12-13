package com.group7.minihouse.phi.dto;

import java.math.BigDecimal;

public final class UtilityConfigDtos {

    private UtilityConfigDtos() {}

    public record PropertyConfig(String electricMode, String waterMode, BigDecimal waterFixedPrice,
                                 String sharedAllocation) {}

    public record RoomConfigRequest(String electricMode, String waterMode, BigDecimal waterFixedPrice) {}

    public record EffectiveConfig(String electricMode, String waterMode, BigDecimal waterFixedPrice) {}

    public record RoomConfigResponse(String electricMode, String waterMode, BigDecimal waterFixedPrice,
                                     EffectiveConfig effective) {}
}

package com.group7.minihouse.phi.dto;

import java.time.LocalDate;
import java.util.List;

public final class PeopleDtos {

    private PeopleDtos() {}

    public record PersonRow(String kind, String fullName, String roomCode, Integer roomId, LocalDate since,
                            String phone, String idNumber, String tempResidenceStatus, boolean livingNoBilling,
                            List<String> plates, Integer contractId /* chỉ có với người đứng tên */,
                            Integer tenantId, String holderName, Integer residentId) {}

    public record VehicleHit(String plate, String vehicleType, String ownerName, String roomCode, String ownerKind,
                             Integer tenantId, String holderName) {}
}

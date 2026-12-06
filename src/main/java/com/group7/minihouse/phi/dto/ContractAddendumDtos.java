package com.group7.minihouse.phi.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

public final class ContractAddendumDtos {

    private ContractAddendumDtos() {}

    public record CreateAddendumRequest(String type, LocalDate newEndDate, BigDecimal newMonthlyRent,
                                        LocalDate effectiveFrom, String note) {}

    public record AddendumResponse(Integer addendumId, Integer contractId, Integer addendumNo, String type,
                                   LocalDate newEndDate, BigDecimal newMonthlyRent, LocalDate effectiveFrom, String note,
                                   String status, LocalDateTime createdAt, LocalDateTime signedAt,
                                   boolean tenantSigned, LocalDateTime tenantSignedAt,
                                   boolean landlordSigned, LocalDateTime landlordSignedAt) {}
}

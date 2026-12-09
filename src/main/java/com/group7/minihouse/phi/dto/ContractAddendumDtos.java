package com.group7.minihouse.phi.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

public final class ContractAddendumDtos {

    private ContractAddendumDtos() {}

    /** newElectricPrice/newWaterPrice (tùy chọn, chỉ cho phụ lục đổi giá): để trống là giữ giá điện/nước đang áp dụng. */
    public record CreateAddendumRequest(String type, LocalDate newEndDate, BigDecimal newMonthlyRent,
                                        LocalDate effectiveFrom, String note,
                                        BigDecimal newElectricPrice, BigDecimal newWaterPrice) {
        public CreateAddendumRequest(String type, LocalDate newEndDate, BigDecimal newMonthlyRent,
                                     LocalDate effectiveFrom, String note) {
            this(type, newEndDate, newMonthlyRent, effectiveFrom, note, null, null);
        }
    }

    public record AddendumResponse(Integer addendumId, Integer contractId, Integer addendumNo, String type,
                                   LocalDate newEndDate, BigDecimal newMonthlyRent, LocalDate effectiveFrom, String note,
                                   String status, LocalDateTime createdAt, LocalDateTime signedAt,
                                   boolean tenantSigned, LocalDateTime tenantSignedAt,
                                   boolean landlordSigned, LocalDateTime landlordSignedAt,
                                   BigDecimal newElectricPrice, BigDecimal newWaterPrice) {}
}

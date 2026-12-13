package com.group7.minihouse.phi.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.group7.minihouse.phi.dto.ContractDtos.ContractResponse;
import com.group7.minihouse.shared.entity.ContractSignature;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public final class ContractWorkflowDtos {

    private ContractWorkflowDtos() {}

    public record SubmitResponse(ContractResponse contract, String temporaryPassword) {}

    public record ChangeRequest(String clauseText, String reason) {}

    public record CancelRequest(String reason) {}

    public record DraftDatesRequest(LocalDate startDate, LocalDate endDate, Boolean acknowledgeUnbilledDays) {}

    /** Các trường bỏ trống giữ giá trị đang soạn. */
    public record ReviseRequest(BigDecimal monthlyRentPrice, BigDecimal depositAmount,
                                Integer paymentCycleMonths, Integer paymentDueDay, BigDecimal lateFeePerDay,
                                String electricTerms, String waterTerms, String serviceTerms,
                                String depositRefundConditions, LocalDate startDate, LocalDate endDate,
                                String paymentMethod, String reason,
                                BigDecimal electricUnitPrice, BigDecimal waterUnitPrice,
                                Integer rentIncreaseNoticeDays, Integer handoverElectricMeter,
                                Integer handoverWaterMeter, Boolean acknowledgeUnbilledDays) {
        public ReviseRequest(BigDecimal monthlyRentPrice, BigDecimal depositAmount, Integer paymentCycleMonths,
                             Integer paymentDueDay, BigDecimal lateFeePerDay, String electricTerms, String waterTerms,
                             String serviceTerms, String depositRefundConditions, LocalDate startDate, LocalDate endDate,
                             String paymentMethod, String reason, BigDecimal electricUnitPrice, BigDecimal waterUnitPrice,
                             Integer rentIncreaseNoticeDays, Integer handoverElectricMeter, Integer handoverWaterMeter) {
            this(monthlyRentPrice, depositAmount, paymentCycleMonths, paymentDueDay, lateFeePerDay, electricTerms,
                    waterTerms, serviceTerms, depositRefundConditions, startDate, endDate, paymentMethod, reason,
                    electricUnitPrice, waterUnitPrice, rentIncreaseNoticeDays, handoverElectricMeter, handoverWaterMeter,
                    null);
        }

        public ReviseRequest(BigDecimal monthlyRentPrice, BigDecimal depositAmount, Integer paymentCycleMonths,
                             Integer paymentDueDay, BigDecimal lateFeePerDay, String electricTerms, String waterTerms,
                             String serviceTerms, String depositRefundConditions, LocalDate startDate,
                             LocalDate endDate, String paymentMethod, String reason) {
            this(monthlyRentPrice, depositAmount, paymentCycleMonths, paymentDueDay, lateFeePerDay, electricTerms,
                    waterTerms, serviceTerms, depositRefundConditions, startDate, endDate, paymentMethod, reason,
                    null, null, null, null, null, null);
        }
    }

    public record SignatureResponse(String party, LocalDateTime signedAt, String method,
                                    @JsonInclude(JsonInclude.Include.NON_NULL) Boolean hasPaperScan) {
        public SignatureResponse(String party, LocalDateTime signedAt, String method) {
            this(party, signedAt, method, null);
        }

        public static SignatureResponse from(ContractSignature signature) {
            return new SignatureResponse(signature.getParty(), signature.getSignedAt(), signature.getMethod(),
                    "PAPER".equals(signature.getMethod()) ? signature.getSignatureUrl() != null : null);
        }
    }

    public record VersionResponse(Integer versionNo, LocalDateTime createdAt, String reason, String contentSnapshot,
                                  List<SignatureResponse> signatures) {}

    public record ChangeRequestResponse(Integer requestId, Integer versionNo, String clauseText, String reason,
                                        LocalDateTime createdAt) {}
}

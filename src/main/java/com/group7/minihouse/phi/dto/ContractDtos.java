package com.group7.minihouse.phi.dto;

import com.group7.minihouse.phi.dto.ContractWorkflowDtos.ChangeRequestResponse;
import com.group7.minihouse.phi.dto.ContractWorkflowDtos.SignatureResponse;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** DTO hop dong thue (UC41-51). */
public final class ContractDtos {

    public record ContractSearch(Integer propertyId, String keyword, String status, Integer endingWithinDays,
                                 String startFrom, String startTo, String endFrom, String endTo,
                                 BigDecimal rentMin, BigDecimal rentMax, String paymentMethod,
                                 String sort, String dir, int page, int size) {}

    private ContractDtos() {}

    /** UC41. Gia thue/tien coc/chu ky/ngay han de trong thi lay mac dinh tu phong (gia, coc) va 1 thang, ngay 5. */
    public record CreateContractRequest(Integer roomId, Integer tenantId, Integer templateId,
                                        LocalDate startDate, LocalDate endDate,
                                        BigDecimal monthlyRentPrice, BigDecimal depositAmount,
                                        Integer paymentCycleMonths, Integer paymentDueDay,
                                        BigDecimal lateFeePerDay, Integer bookingId, String paymentMethod,
                                        BigDecimal electricUnitPrice, BigDecimal waterUnitPrice,
                                        Integer rentIncreaseNoticeDays, Integer handoverElectricMeter,
                                        Integer handoverWaterMeter) {
        public CreateContractRequest(Integer roomId, Integer tenantId, Integer templateId, LocalDate startDate,
                                     LocalDate endDate, BigDecimal monthlyRentPrice, BigDecimal depositAmount,
                                     Integer paymentCycleMonths, Integer paymentDueDay, BigDecimal lateFeePerDay,
                                     Integer bookingId, String paymentMethod) {
            this(roomId, tenantId, templateId, startDate, endDate, monthlyRentPrice, depositAmount,
                    paymentCycleMonths, paymentDueDay, lateFeePerDay, bookingId, paymentMethod, null, null, null, null, null);
        }

        /** bookingId (tuỳ chọn): yêu cầu giữ chỗ đã duyệt (APPROVED) của đúng khách và phòng; tiền giữ chỗ thành tiền cọc. */
        public CreateContractRequest(Integer roomId, Integer tenantId, Integer templateId, LocalDate startDate,
                                     LocalDate endDate, BigDecimal monthlyRentPrice, BigDecimal depositAmount,
                                     Integer paymentCycleMonths, Integer paymentDueDay, BigDecimal lateFeePerDay,
                                     Integer bookingId) {
            this(roomId, tenantId, templateId, startDate, endDate, monthlyRentPrice, depositAmount,
                    paymentCycleMonths, paymentDueDay, lateFeePerDay, bookingId, null, null, null, null, null, null);
        }

        public CreateContractRequest(Integer roomId, Integer tenantId, Integer templateId, LocalDate startDate,
                                     LocalDate endDate, BigDecimal monthlyRentPrice, BigDecimal depositAmount,
                                     Integer paymentCycleMonths, Integer paymentDueDay, BigDecimal lateFeePerDay) {
            this(roomId, tenantId, templateId, startDate, endDate, monthlyRentPrice, depositAmount,
                    paymentCycleMonths, paymentDueDay, lateFeePerDay, null, null, null, null, null, null, null);
        }
    }

    /** UC42. */
    public record PricingRequest(BigDecimal monthlyRentPrice, BigDecimal depositAmount,
                                 Integer paymentCycleMonths, Integer paymentDueDay) {}

    /** UC43. */
    public record PaymentTermsRequest(BigDecimal lateFeePerDay, String depositRefundConditions, String paymentMethod,
                                      Integer templateId) {}

    /** UC44. */
    public record UtilityTermsRequest(String electricTerms, String waterTerms, String serviceTerms,
                                      BigDecimal electricUnitPrice, BigDecimal waterUnitPrice,
                                      Integer rentIncreaseNoticeDays, Integer handoverElectricMeter,
                                      Integer handoverWaterMeter) {
        public UtilityTermsRequest(String electricTerms, String waterTerms, String serviceTerms) {
            this(electricTerms, waterTerms, serviceTerms, null, null, null, null, null);
        }
    }

    /** UC48. */
    public record ExtendRequest(LocalDate newEndDate) {}

    /** UC49: gui truong nao thi doi truong do (tenantId = doi nguoi dung ten hop dong). */
    public record AdjustRequest(BigDecimal monthlyRentPrice, Integer tenantId) {}

    /** UC50: chi so chot cua phong cu la tuy chon (can ca 3 truong periodId, closingElectric, closingWater). */
    public record TransferRequest(Integer newRoomId, Integer periodId, Integer closingElectric,
                                  Integer closingWater) {}

    /** UC51. forfeitDeposit: bắt buộc true nếu hợp đồng đã thu cọc (tịch thu cọc); muốn hoàn cọc thì dùng Trả phòng. */
    /** confirmRoomCode: người dùng gõ lại mã phòng để xác nhận, tránh bấm nhầm. */
    /** finalElectricMeter/finalWaterMeter (tuỳ chọn, phải đi cùng nhau): chỉ số cuối, được kiểm và ghi như khi trả phòng. */
    public record TerminateRequest(String reason, String confirmRoomCode, Integer finalElectricMeter,
                                   Integer finalWaterMeter, Boolean forfeitDeposit) {
        public TerminateRequest(String reason, String confirmRoomCode) {
            this(reason, confirmRoomCode, null, null, null);
        }

        public TerminateRequest(String reason, String confirmRoomCode, Integer finalElectricMeter,
                                Integer finalWaterMeter) {
            this(reason, confirmRoomCode, finalElectricMeter, finalWaterMeter, null);
        }
    }

    public record ContractResponse(Integer contractId, String contractCode, Integer roomId, String roomCode,
                                   Integer tenantId, String tenantName, Integer templateId,
                                   LocalDate startDate, LocalDate endDate, BigDecimal monthlyRentPrice,
                                   BigDecimal depositAmount, Integer paymentCycleMonths, Integer paymentDueDay, String paymentMethod,
                                   BigDecimal lateFeePerDay, String electricTerms, String waterTerms, String serviceTerms,
                                   String depositRefundConditions, String digitalSignatureUrl,
                                   String pdfContractUrl, String status, LocalDateTime createdAt,
                                   Integer version, List<SignatureResponse> signatures,
                                   ChangeRequestResponse openChangeRequest,
                                   BigDecimal electricUnitPrice, BigDecimal waterUnitPrice,
                                   Integer rentIncreaseNoticeDays, Integer handoverElectricMeter,
                                   Integer handoverWaterMeter, String electricMode, String waterMode,
                                   BigDecimal waterFixedPrice, LocalDate movedInOn) {}

    public record AdjustmentResponse(Integer adjustmentId, String adjustmentType, String oldValue,
                                     String newValue, Integer adjustedBy, LocalDateTime adjustedAt) {}

    /** UC47: hop dong + lich su thay doi. */
    public record ContractDetail(ContractResponse contract, List<AdjustmentResponse> adjustments) {}
}

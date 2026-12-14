package com.group7.minihouse.toan.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** DTO cho phan he chi so dien nuoc (UC 53-60). */
public final class MeterDtos {

    private MeterDtos() {}

    public record PeriodRequest(Integer propertyId, String periodName, LocalDate startDate, LocalDate endDate) {}

    public record PeriodResponse(Integer periodId, Integer propertyId, String periodName,
                                 LocalDate startDate, LocalDate endDate, boolean closed) {}

    /**
     * Để trống chỉ số cũ để lấy mốc kỳ trước, mốc chốt chuyển phòng, mốc lắp công tơ hoặc chỉ số ban đầu của phòng.
     */
    public record ReadingRequest(Integer periodId, Integer roomId, Integer oldElectric, Integer newElectric,
                                 Integer oldWater, Integer newWater, Integer recordedByUserId,
                                 String electricPhotoUrl, String waterPhotoUrl) {}

    public record ReadingResponse(Integer readingId, Integer periodId, Integer roomId, String roomCode,
                                  int oldElectric, int newElectric, int usedElectric,
                                  int oldWater, int newWater, int usedWater,
                                  LocalDateTime readingDate, Integer recordedByUserId, boolean verified,
                                  Integer closingContractId) {
        public ReadingResponse(Integer readingId, Integer periodId, Integer roomId, String roomCode,
                               int oldElectric, int newElectric, int usedElectric,
                               int oldWater, int newWater, int usedWater,
                               LocalDateTime readingDate, Integer recordedByUserId, boolean verified) {
            this(readingId, periodId, roomId, roomCode, oldElectric, newElectric, usedElectric,
                    oldWater, newWater, usedWater, readingDate, recordedByUserId, verified, null);
        }
    }

    public record PhotoRequest(String meterType, String photoUrl) {}

    public record PhotoResponse(Integer photoId, Integer readingId, String meterType, String photoUrl) {}

    /** adjustedField: NEW_ELECTRIC hoac NEW_WATER. reason bat buoc (UC 56). */
    public record AdjustRequest(String adjustedField, Integer newValue, String reason, Integer adjustedByUserId) {}

    public record AdjustmentLogResponse(Integer adjId, Integer readingId, String adjustedField,
                                        int oldVal, int newVal, String reason,
                                        Integer adjustedByUserId, LocalDateTime adjustedAt) {}

    public record AlertResponse(Integer alertId, Integer readingId, Integer roomId, String roomCode,
                                String utilityType, BigDecimal increasePercentage,
                                String alertMessage, boolean resolved) {}

    public record BulkRequest(List<BulkRow> rows) {}

    public record BulkRow(Integer roomId, Integer newElectric, Integer newWater) {}

    public enum SaveStatus { SAVED, UPDATED, UNCHANGED, ERROR }

    public record BulkResult(Integer roomId, SaveStatus status, String message, Integer readingId,
                             Integer oldElectric, Integer newElectric, Integer usedElectric,
                             Integer oldWater, Integer newWater, Integer usedWater, boolean verified,
                             Integer recordedByUserId, List<AlertResponse> alerts) {
        @JsonProperty("hasAnomaly")
        public boolean hasAnomaly() {
            return !alerts.isEmpty();
        }
    }

    public record GridResponse(Integer periodId, String periodName, boolean closed,
                               BigDecimal electricUnitPrice, BigDecimal waterUnitPrice,
                               BigDecimal anomalyThresholdPercent, int confirmableCount, int flaggedCount,
                               List<GridRow> rows) {}

    public record GridRow(Integer roomId, String roomCode, Integer floorNumber, Integer contractId, Integer tenantId,
                          String tenantName, String contractStatus, Integer readingId,
                          int oldElectric, Integer newElectric, Integer usedElectric,
                          int oldWater, Integer newWater, Integer usedWater,
                          Integer previousUsedElectric, Integer previousUsedWater, boolean verified,
                          Integer recordedByUserId, LocalDateTime readingDate, List<AlertResponse> alerts,
                          boolean needsElectric, boolean needsWater) {}

    public record ConfirmSkipped(Integer readingId, Integer roomId, String roomCode, String reason) {}

    public record ConfirmAllResult(int confirmedCount, List<ConfirmSkipped> skipped) {}

    /** Mot diem du lieu cua bieu do so sanh tieu thu giua cac thang (UC 59). */
    public record ConsumptionPoint(Integer periodId, String periodName, LocalDate startDate,
                                   long usedElectric, long usedWater) {}

    public record ConsumptionHistory(Integer roomId, String roomCode, List<ConsumptionPoint> points) {}

    /** Chi so luc bat dau thue (UC 60). */
    public record MoveInRequest(Integer roomId, Integer electric, Integer water) {}

    public record MoveInResponse(Integer roomId, String roomCode, int initialElectric, int initialWater) {}

    /** Chi so luc tra phong (UC 60): ghi thanh mot ban ghi chi so trong ky chi dinh. */
    /** Phong can ghi chi so trong ky: hop dong chong len ky (ke ca da cham dut giua ky), chua co chi so. */
    public record MissingRoom(Integer roomId, String roomCode, Integer floorNumber, Integer contractId,
                              String tenantName, String contractStatus) {}

    public record MoveOutRequest(Integer roomId, Integer periodId, Integer electric, Integer water,
                                 Integer recordedByUserId, String electricPhotoUrl, String waterPhotoUrl) {}
}

package com.group7.minihouse.phi.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.LocalDate;

/** DTO xe cua khach thue va nguoi o cung trong phong: nguon so luong that cho dich vu tinh theo xe / dau nguoi. */
public final class OccupancyDtos {

    private OccupancyDtos() {}

    /** vehicleType: MOTORBIKE, BICYCLE, ELECTRIC_BIKE, CAR, OTHER. */
    /**
     * residentId: xe của người ở cùng (để trống khi sửa = giữ chủ xe hiện tại). holderOwned = true khi sửa: chuyển xe
     * về người đứng tên hợp đồng. Không gửi cả hai cùng lúc.
     */
    public record VehicleRequest(String licensePlate, String vehicleType, String brand, String color,
                                 Integer residentId, Boolean holderOwned) {
        public VehicleRequest(String licensePlate, String vehicleType, String brand, String color, Integer residentId) {
            this(licensePlate, vehicleType, brand, color, residentId, null);
        }
    }

    public record VehicleResponse(Integer vehicleId, Integer tenantId, String licensePlate, String vehicleType,
                                  String brand, String color, Integer residentId, String ownerName) {}

    public record ResidentRequest(String fullName, String phoneNumber, String identityNumber, String relationship,
                                  LocalDate startDate, LocalDate dateOfBirth, String permanentAddress,
                                  LocalDate tempResidenceRegisteredOn, LocalDate endDate) {
        public ResidentRequest(String fullName, String phoneNumber, String identityNumber, String relationship,
                               LocalDate startDate, LocalDate dateOfBirth, String permanentAddress,
                               LocalDate tempResidenceRegisteredOn) {
            this(fullName, phoneNumber, identityNumber, relationship, startDate, dateOfBirth, permanentAddress,
                    tempResidenceRegisteredOn, null);
        }

        public ResidentRequest(String fullName, String phoneNumber, String identityNumber, String relationship,
                               LocalDate startDate) {
            this(fullName, phoneNumber, identityNumber, relationship, startDate, null, null, null, null);
        }
    }

    public record TempResidenceRequest(String status, LocalDate registeredOn, String note) {}

    public record TempResidence(String status, LocalDate dueDate, Long daysLeft,
                                LocalDate registeredOn, String note) {
        public boolean pending() { return "PENDING".equals(status); }
        @JsonProperty("dueSoon")
        public boolean dueSoon() { return pending() && daysLeft != null && daysLeft <= 7; }
        @JsonProperty("overdue")
        public boolean overdue() { return pending() && daysLeft != null && daysLeft < 0; }
    }

    public record TempResidencePerson(String role, Integer tenantId, Integer residentId, Integer contractId,
                                      Integer roomId, String roomCode, String fullName, TempResidence residence) {
        @JsonProperty("dueDate") public LocalDate dueDate() { return residence.dueDate(); }
        @JsonProperty("overdue") public boolean overdue() { return residence.overdue(); }
    }

    /** Nguoi o cung (khong tinh nguoi dung ten hop dong: nguoi do luon duoc tinh la 1 nguoi). */
    public record ResidentResponse(Integer residentId, Integer roomId, String fullName, String phoneNumber,
                                   String identityNumber, String relationship, LocalDate startDate,
                                   LocalDate dateOfBirth, String permanentAddress, LocalDate tempResidenceRegisteredOn,
                                   String idFrontImageUrl, String idBackImageUrl, LocalDate tempResidenceDueDate,
                                   TempResidence tempResidence) {}
}

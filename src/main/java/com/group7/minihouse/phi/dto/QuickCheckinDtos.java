package com.group7.minihouse.phi.dto;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.group7.minihouse.phi.dto.OccupancyDtos.ResidentRequest;
import com.group7.minihouse.phi.dto.OccupancyDtos.VehicleRequest;
import java.time.LocalDate;
import java.util.List;

public final class QuickCheckinDtos {

    private QuickCheckinDtos() {}

    public record QuickCheckinRequest(Integer roomId, String fullName, String phone, String idNumber,
                                      LocalDate movedInOn, Integer termMonths, boolean confirmSameName,
                                      List<ResidentRequest> residents, List<QuickVehicle> vehicles) {}

    /** Chỉ số người ở cùng tính từ 0, theo thứ tự trong danh sách của lần nhập này. */
    public record QuickVehicle(VehicleRequest vehicle, Integer residentIndex) {
        @JsonCreator(mode = JsonCreator.Mode.PROPERTIES)
        public static QuickVehicle fromJson(@JsonProperty("vehicle") VehicleRequest vehicle,
                                            @JsonProperty("residentIndex") Integer residentIndex,
                                            @JsonProperty("licensePlate") String licensePlate,
                                            @JsonProperty("vehicleType") String vehicleType,
                                            @JsonProperty("brand") String brand,
                                            @JsonProperty("color") String color,
                                            @JsonProperty("residentId") Integer residentId) {
            if (vehicle == null) {
                return new QuickVehicle(new VehicleRequest(licensePlate, vehicleType, brand, color, residentId),
                        residentIndex);
            }
            if (licensePlate != null || vehicleType != null || brand != null || color != null || residentId != null) {
                throw new IllegalArgumentException("Chỉ gửi thông tin xe ở một cấp trong yêu cầu nhập nhanh");
            }
            return new QuickVehicle(vehicle, residentIndex);
        }
    }

    public record ExistingTenant(Integer tenantId, String fullName, String phone, String idMasked) {}

    public record QuickCheckinResult(String status, Integer contractId, Integer tenantId, LocalDate movedInOn,
                                     LocalDate endDate, ExistingTenant existing) {}
}

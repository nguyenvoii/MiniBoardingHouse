package com.group7.minihouse.phi.service;

import com.group7.minihouse.shared.entity.RentalContract;
import java.util.ArrayList;
import java.util.List;

/** Các nội dung cần có trước khi gửi hợp đồng cho khách thuê. */
public final class ContractCompleteness {

    private ContractCompleteness() {}

    public static List<String> missing(RentalContract c) {
        var room = c.getRoom();
        var property = room == null ? null : room.getProperty();
        var tenant = c.getTenant();
        var template = c.getTemplate();
        var missing = new ArrayList<String>();

        if (property == null || blank(property.getLandlordName())) missing.add("Họ tên bên cho thuê");
        if (property == null || blank(property.getLandlordAddress())) missing.add("Địa chỉ bên cho thuê");
        if (property == null || blank(property.getLandlordIdentityNumber())) missing.add("CCCD bên cho thuê");
        if (tenant == null || blank(tenant.getFullName())) missing.add("Họ tên bên thuê");
        if (tenant == null || !com.group7.minihouse.chi.service.TenantService.isValidIdentity(tenant.getIdentityNumber())) {
            missing.add("CCCD bên thuê"); // khách tạo từ yêu cầu thuê công khai có thể mới chỉ có mã tạm GUEST-...
        }
        if (property == null || blank(property.getAddress())) missing.add("Địa chỉ nhà");
        if (room == null || blank(room.getRoomCode())) missing.add("Số phòng");
        if (room == null || room.getAreaSqm() == null || room.getAreaSqm().signum() <= 0) {
            missing.add("Diện tích phòng");
        }
        if (room == null || room.getFurnishings().isEmpty()) missing.add("Thiết bị đi kèm (cần ít nhất một)");
        if (c.getMonthlyRentPrice() == null || c.getMonthlyRentPrice().signum() <= 0) missing.add("Giá thuê");
        Integer dueDay = c.getPaymentDueDay();
        if (dueDay == null || dueDay < 1 || dueDay > 28) missing.add("Ngày đóng tiền hằng tháng");
        if (blank(c.getPaymentMethod())) missing.add("Phương thức thanh toán");
        if (c.getStartDate() == null || c.getEndDate() == null || !c.getEndDate().isAfter(c.getStartDate())) {
            missing.add("Thời hạn thuê");
        }
        if (c.getDepositAmount() == null || c.getDepositAmount().signum() < 0) missing.add("Tiền cọc");
        if (blank(c.getElectricTerms())) missing.add("Điều khoản điện");
        if (blank(c.getWaterTerms())) missing.add("Điều khoản nước");
        if (room == null || room.getMaxOccupants() == null || room.getMaxOccupants() < 1) {
            missing.add("Số người ở tối đa");
        }
        if (property == null || blank(property.getHouseRules())) missing.add("Nội quy");
        if (template == null || blank(template.getTermsContent())) {
            missing.add("Quyền, nghĩa vụ và cam kết của các bên (mẫu hợp đồng)");
        }
        return missing;
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}

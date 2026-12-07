package com.group7.minihouse.shared.util;

import com.group7.minihouse.shared.exception.BusinessException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;

/** Khoảng báo cáo tính cả hai đầu. */
public record ReportDateRange(LocalDate from, LocalDate to) {

    public ReportDateRange {
        if (from == null || to == null) {
            throw new BusinessException("Vui lòng nhập đủ Từ ngày và Đến ngày");
        }
        if (from.isBefore(LocalDate.of(5, 1, 1)) || !to.isBefore(LocalDate.of(9999, 12, 31))) {
            throw new BusinessException("Ngày nằm ngoài giới hạn báo cáo");
        }
        if (from.isAfter(to)) {
            throw new BusinessException("Từ ngày phải trước hoặc bằng Đến ngày");
        }
        if (to.isAfter(from.plusYears(3))) {
            throw new BusinessException("Khoảng thời gian báo cáo tối đa 3 năm");
        }
    }

    public static ReportDateRange parse(String from, String to) {
        if (from == null || to == null || from.isBlank() || to.isBlank()) {
            throw new BusinessException("Vui lòng nhập đủ Từ ngày và Đến ngày");
        }
        try {
            if (from.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}") && to.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) {
                return new ReportDateRange(LocalDate.parse(from), LocalDate.parse(to));
            }
        } catch (DateTimeParseException e) {
            throw new BusinessException("Ngày không hợp lệ, định dạng đúng là yyyy-MM-dd");
        }
        throw new BusinessException("Ngày không hợp lệ, định dạng đúng là yyyy-MM-dd");
    }

    public long days() {
        return ChronoUnit.DAYS.between(from, to) + 1;
    }
}

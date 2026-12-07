package com.group7.minihouse.phi.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Định dạng nội dung hợp đồng dùng chung cho PDF và phiên bản lưu. */
final class ContractText {

    private static final Locale VIETNAMESE = Locale.forLanguageTag("vi-VN");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private ContractText() {}

    static String date(LocalDate value) {
        return value.format(DATE);
    }

    static String money(BigDecimal value, int maxFractionDigits) {
        if (value == null) {
            return "0";
        }
        var format = NumberFormat.getNumberInstance(VIETNAMESE);
        format.setMaximumFractionDigits(maxFractionDigits);
        format.setRoundingMode(RoundingMode.HALF_UP);
        return format.format(value);
    }

    static String paymentMethod(String method, String fallback) {
        return switch (method == null ? "" : method) {
            case "CASH" -> "Tiền mặt";
            case "TRANSFER" -> "Chuyển khoản";
            case "BOTH" -> "Tiền mặt hoặc chuyển khoản";
            default -> fallback;
        };
    }
}

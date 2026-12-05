package com.group7.minihouse.chi.service;

import com.group7.minihouse.shared.exception.BusinessException;
import java.math.BigDecimal;

public final class RoomPricing {
    private static final BigDecimal MIN_PAID_RENT = new BigDecimal("100000");
    private static final BigDecimal MAX_AMOUNT = new BigDecimal("9999999999999999.99");

    private RoomPricing() {}

    public static void validateRent(BigDecimal amount) {
        validateAmount(amount, "Giá thuê");
        if (amount.signum() > 0 && amount.compareTo(MIN_PAID_RENT) < 0) {
            throw new BusinessException("Giá thuê phải bằng 0 hoặc từ 100.000 ₫/tháng");
        }
    }

    public static void validateDeposit(BigDecimal amount) {
        validateAmount(amount, "Tiền cọc");
    }

    private static void validateAmount(BigDecimal amount, String label) {
        if (amount == null || amount.signum() < 0) {
            throw new BusinessException(label + " phải từ 0 ₫ trở lên");
        }
        if (amount.compareTo(MAX_AMOUNT) > 0 || amount.stripTrailingZeros().scale() > 2) {
            throw new BusinessException(label + " tối đa 16 chữ số phần nguyên và 2 chữ số thập phân");
        }
    }
}

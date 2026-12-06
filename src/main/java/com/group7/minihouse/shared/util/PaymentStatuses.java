package com.group7.minihouse.shared.util;

import java.util.Set;

/** Trạng thái giao dịch thanh toán hóa đơn. */
public final class PaymentStatuses {
    public static final String SUCCESS = "SUCCESS";
    public static final String PENDING = "PENDING";
    public static final String FAILED = "FAILED";
    public static final String REVERSED = "REVERSED";
    public static final String CANCELLED = "CANCELLED";

    public static final Set<String> PENDING_METHODS = Set.of("QR_CODE", "GATEWAY", "BANK_TRANSFER");

    private PaymentStatuses() {}
}

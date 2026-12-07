package com.group7.minihouse.shared.entity;

import java.time.YearMonth;

public enum RentBillingMode {
    ARREARS,
    ADVANCE;

    public YearMonth utilityMonth(YearMonth billingMonth) {
        return this == ADVANCE ? billingMonth.minusMonths(1) : billingMonth;
    }
}

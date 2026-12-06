package com.group7.minihouse.shared.util;

import com.group7.minihouse.shared.entity.ReceiptVoucher;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;

/**
 * Tiền cọc đã thu của một hợp đồng là tổng các phiếu thu loại DEPOSIT gắn với hợp đồng đó.
 */
public final class DepositLedger {

    private DepositLedger() {
    }

    public static String note(String contractCode, String roomCode) {
        return "Thu cọc hợp đồng " + contractCode + " phòng " + roomCode;
    }

    public static BigDecimal collected(EntityManager em, Integer contractId) {
        Object sum = em.createQuery("select coalesce(sum(v.amount), 0) from " + ReceiptVoucher.class.getSimpleName()
                        + " v where v.voucherType = 'DEPOSIT' and v.contract.contractId = :contractId")
                .setParameter("contractId", contractId).getSingleResult();
        return sum instanceof BigDecimal b ? b : BigDecimal.ZERO;
    }
}

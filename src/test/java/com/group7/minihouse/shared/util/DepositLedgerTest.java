package com.group7.minihouse.shared.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.group7.minihouse.shared.entity.ReceiptVoucher;
import com.group7.minihouse.shared.entity.RentalContract;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import java.math.BigDecimal;
import java.util.Objects;
import org.junit.jupiter.api.Test;

class DepositLedgerTest {

    @Test
    void collected_tinhTheoContractId_khongTheoGhiChu() {
        RentalContract contract = contract(1, "HD-1");
        EntityManager em = ledger(
                voucher(contract, "DEPOSIT", "1000000", "Ghi chú đã sửa"),
                voucher(contract, "EXTRA_SERVICE", "500000", "Tiền dịch vụ"));

        assertEquals(new BigDecimal("1000000"), DepositLedger.collected(em, contract.getContractId()));
    }

    @Test
    void collected_haiHopDongMaGiongTienTo_khongLanSang() {
        RentalContract first = contract(1, "HD-1");
        RentalContract second = contract(10, "HD-10");
        EntityManager em = ledger(
                voucher(first, "DEPOSIT", "1000000", DepositLedger.note(first.getContractCode(), "P101")),
                voucher(second, "DEPOSIT", "2000000", DepositLedger.note(second.getContractCode(), "P102")));

        assertEquals(new BigDecimal("1000000"), DepositLedger.collected(em, first.getContractId()));
        assertEquals(new BigDecimal("2000000"), DepositLedger.collected(em, second.getContractId()));
    }

    @Test
    void collected_phieuKhongGanHopDong_khongTinh() {
        RentalContract contract = contract(1, "HD-1");
        EntityManager em = ledger(
                voucher(null, "DEPOSIT", "1000000", DepositLedger.note(contract.getContractCode(), "P101")));

        assertEquals(BigDecimal.ZERO, DepositLedger.collected(em, contract.getContractId()));
    }

    private static EntityManager ledger(ReceiptVoucher... vouchers) {
        EntityManager em = mock(EntityManager.class);
        Query query = mock(Query.class);
        // Ràng buộc truy vấn thật và tính kết quả từ phiếu trong bộ dữ liệu theo ID được truyền.
        when(em.createQuery("select coalesce(sum(v.amount), 0) from ReceiptVoucher"
                + " v where v.voucherType = 'DEPOSIT' and v.contract.contractId = :contractId")).thenReturn(query);
        when(query.setParameter(eq("contractId"), anyInt())).thenAnswer(call -> {
            Integer contractId = call.getArgument(1);
            BigDecimal total = BigDecimal.ZERO;
            for (ReceiptVoucher voucher : vouchers) {
                RentalContract contract = voucher.getContract();
                if ("DEPOSIT".equals(voucher.getVoucherType()) && contract != null
                        && Objects.equals(contract.getContractId(), contractId)) {
                    total = total.add(voucher.getAmount());
                }
            }
            Query boundQuery = mock(Query.class);
            when(boundQuery.getSingleResult()).thenReturn(total);
            return boundQuery;
        });
        return em;
    }

    private static RentalContract contract(int id, String code) {
        RentalContract contract = new RentalContract();
        contract.setContractId(id);
        contract.setContractCode(code);
        return contract;
    }

    private static ReceiptVoucher voucher(RentalContract contract, String type, String amount, String note) {
        ReceiptVoucher voucher = new ReceiptVoucher();
        voucher.setContract(contract);
        voucher.setVoucherType(type);
        voucher.setAmount(new BigDecimal(amount));
        voucher.setNote(note);
        return voucher;
    }
}

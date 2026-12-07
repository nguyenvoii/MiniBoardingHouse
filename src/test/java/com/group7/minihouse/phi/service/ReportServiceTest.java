package com.group7.minihouse.phi.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.group7.minihouse.phi.dto.ReportDtos.RevenueReport;
import com.group7.minihouse.shared.entity.CalculatedMonthlyFee;
import com.group7.minihouse.shared.entity.FeeItemDetail;
import com.group7.minihouse.shared.entity.Invoice;
import com.group7.minihouse.shared.entity.MaintenanceLog;
import com.group7.minihouse.shared.entity.PaymentTransaction;
import com.group7.minihouse.shared.export.TableData;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** UC116/118: cong thuc dashboard va bao cao (khong can DB). */
class ReportServiceTest {

    @Test
    void occupancyIsRoundedToOneDecimalAndSafeWithNoRooms() {
        assertEquals(new BigDecimal("66.7"), ReportService.occupancy(2, 3));
        assertEquals(new BigDecimal("100.0"), ReportService.occupancy(5, 5));
        assertEquals(BigDecimal.ZERO, ReportService.occupancy(0, 0));
    }

    @Test
    void reportAlwaysHasTwelveMonthsWithZeroForMissingOnesAndCorrectTotals() {
        RevenueReport r = ReportService.buildReport(1, 2026,
                Map.of(1, new BigDecimal("10000000"), 3, new BigDecimal("5000000")),
                Map.of(1, new BigDecimal("2000000"), 2, new BigDecimal("1500000")));
        assertEquals(12, r.months().size());
        assertEquals(new BigDecimal("8000000"), r.months().get(0).profit());
        assertEquals(new BigDecimal("-1500000"), r.months().get(1).profit()); // thang 2 chi khong thu
        assertEquals(BigDecimal.ZERO, r.months().get(11).revenue());
        assertEquals(new BigDecimal("15000000"), r.totalRevenue());
        assertEquals(new BigDecimal("3500000"), r.totalExpense());
        assertEquals(new BigDecimal("11500000"), r.totalProfit());
    }

    @Test
    void exportTableHasTwelveMonthRowsPlusTotalRow() {
        RevenueReport r = ReportService.buildReport(null, 2026, Map.of(), Map.of());
        TableData t = ReportService.toTable(r);
        assertEquals(4, t.headers().size());
        assertEquals(13, t.rows().size());
        assertEquals("Cả năm", t.rows().get(12).get(0));
    }

    @Test
    void khoanSuaChuaKhachChiu_dongHoaDonDaThu_tinhVaoDoanhThu() {
        var repair = new FeeItemDetail();
        repair.setSourceRequestId(3);
        repair.setItemName(BillingService.ITEM_REPAIR + "Thay vòi nước");
        repair.setSubtotal(new BigDecimal("150000"));
        var rent = new FeeItemDetail();
        rent.setItemName(BillingService.ITEM_RENT);
        rent.setSubtotal(new BigDecimal("3000000"));
        var fee = new CalculatedMonthlyFee();
        BillingService.recompute(fee, List.of(rent, repair));
        var invoice = new Invoice();
        invoice.setCalculatedFee(fee);
        invoice.setTotalAmount(fee.getTotalCalculatedAmount());
        invoice.setPaidAmount(invoice.getTotalAmount());
        invoice.setPaymentStatus("PAID");
        var payment = new PaymentTransaction();
        payment.setInvoice(invoice);
        payment.setAmountPaid(invoice.getPaidAmount());
        payment.setStatus("SUCCESS");
        payment.setPaymentDate(LocalDateTime.of(2026, 12, 7, 10, 0));
        var log = new MaintenanceLog();
        log.setRepairCost(repair.getSubtotal());
        log.setCompletedAt(LocalDateTime.of(2026, 11, 28, 10, 0));

        EntityManager em = mock(EntityManager.class);
        var empty = monthRows();
        var payments = monthRows(new Object[]{payment.getPaymentDate().getMonthValue(), payment.getAmountPaid()});
        var expenses = monthRows(new Object[]{log.getCompletedAt().getMonthValue(), log.getRepairCost()});
        when(em.createQuery(anyString(), eq(Object[].class))).thenReturn(empty);
        when(em.createQuery(contains("sum(t.amountPaid) from PaymentTransaction t where t.status = 'SUCCESS'"),
                eq(Object[].class))).thenReturn(payments);
        when(em.createQuery(contains("sum(l.repairCost) from MaintenanceLog l"), eq(Object[].class)))
                .thenReturn(expenses);

        RevenueReport report = new ReportService(em, Clock.systemUTC()).revenueReport(1, 2026);

        assertEquals(new BigDecimal("150000"), fee.getSurchargeAmount());
        assertEquals(new BigDecimal("3150000"), report.months().get(11).revenue());
        assertEquals(BigDecimal.ZERO, report.months().get(10).revenue());
        assertEquals(new BigDecimal("150000"), report.months().get(10).expense());
        assertEquals(new BigDecimal("3000000"), report.totalProfit());
    }

    @SuppressWarnings("unchecked")
    private static TypedQuery<Object[]> monthRows(Object[]... rows) {
        TypedQuery<Object[]> query = mock(TypedQuery.class);
        when(query.setParameter(anyString(), any())).thenReturn(query);
        when(query.getResultList()).thenReturn(List.of(rows));
        return query;
    }
}

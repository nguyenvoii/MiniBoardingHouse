package com.group7.minihouse.phi.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.group7.minihouse.phi.dto.ReportDtos.BorneBy;
import com.group7.minihouse.phi.dto.ReportDtos.GroupBy;
import com.group7.minihouse.phi.dto.ReportDtos.RevenueReport;
import com.group7.minihouse.shared.entity.CalculatedMonthlyFee;
import com.group7.minihouse.shared.entity.FeeItemDetail;
import com.group7.minihouse.shared.entity.Invoice;
import com.group7.minihouse.shared.entity.MaintenanceLog;
import com.group7.minihouse.shared.entity.PaymentTransaction;
import com.group7.minihouse.shared.exception.BusinessException;
import com.group7.minihouse.shared.export.TableData;
import com.group7.minihouse.shared.util.ReportDateRange;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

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
        EntityManager em = entityManager();
        var flows = rows(
                flow("2026-01-01", "2026-01-01", 0, 10000000),
                flow("2026-03-01", "2026-03-01", 0, 5000000));
        var expenses = rows(
                operating("2026-01-01", "2026-01-01", "Vệ sinh", 2000000),
                operating("2026-02-01", "2026-02-01", "Thuế", 1500000));
        when(em.createNativeQuery(contains("with invoices_by_property"))).thenReturn(flows);
        when(em.createNativeQuery(contains("from operating_expenses e"))).thenReturn(expenses);
        RevenueReport r = new ReportService(em, Clock.systemUTC()).revenueReport(1, 2026);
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
        RevenueReport r = new ReportService(entityManager(), Clock.systemUTC()).revenueReport(null, 2026);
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

        EntityManager em = entityManager();
        LocalDate paidMonth = payment.getPaymentDate().toLocalDate().withDayOfMonth(1);
        LocalDate repairMonth = log.getCompletedAt().toLocalDate().withDayOfMonth(1);
        var payments = rows(new Object[]{paidMonth, paidMonth, 0, payment.getAmountPaid(), null, null, null});
        var expenses = rows(new Object[]{repairMonth, repairMonth, 0, 1, log.getRepairCost(), 1L,
                repair.getSubtotal(), BigDecimal.ZERO});
        when(em.createNativeQuery(contains("with invoices_by_property"))).thenReturn(payments);
        when(em.createNativeQuery(contains("with repair_lines"))).thenReturn(expenses);

        RevenueReport report = new ReportService(em, Clock.systemUTC()).revenueReport(1, 2026);

        assertEquals(new BigDecimal("150000"), fee.getSurchargeAmount());
        assertEquals(new BigDecimal("3150000"), report.months().get(11).revenue());
        assertEquals(BigDecimal.ZERO, report.months().get(10).revenue());
        assertEquals(new BigDecimal("150000"), report.months().get(10).expense());
        assertEquals(new BigDecimal("3000000"), report.totalProfit());
    }

    @Test
    void exactMonthMatchesAnnualAndMidMonthComparesSameNumberOfDays() {
        EntityManager em = entityManager();
        var annual = rows(flow("2026-11-01", "2026-11-01", 0, 1100000));
        var exact = rows(flow("2026-11-01", "2026-11-01", 0, 1100000));
        var mid = rows(flow("2026-11-21", "2026-11-01", 0, 600000),
                flow("2026-11-09", "2026-11-01", 1, 500000));
        when(em.createNativeQuery(contains("with invoices_by_property"))).thenReturn(annual, exact, mid);
        var tax = rows(operating("2026-11-01", "2026-11-01", "Thuế", 100000));
        var empty = rows();
        when(em.createNativeQuery(contains("from operating_expenses e"))).thenReturn(tax, tax, empty);
        var service = new ReportService(em, Clock.systemUTC());
        var november = service.revenueReport(1, 2026).months().get(10);
        var exactMonth = service.revenueReport(1, "2026-11-01", "2026-11-30", "MONTH");
        assertEquals(november.revenue(), exactMonth.totalRevenue());
        assertEquals(november.expense(), exactMonth.totalExpense());
        assertEquals(november.profit(), exactMonth.totalProfit());
        assertEquals(1, exactMonth.periods().size());

        var partial = service.revenueReport(1, "2026-11-16", "2026-11-30", null);
        assertEquals(GroupBy.DAY, partial.groupBy());
        assertEquals(15, partial.periods().size());
        assertEquals(bd(600000), partial.totalRevenue());
        assertEquals(bd(500000), partial.comparison().totals().revenue());
        assertEquals(new BigDecimal("20.0"), partial.comparison().revenueChangePercent());
        assertNull(partial.comparison().expenseChangePercent());
        assertEquals(LocalDate.parse("2026-11-01"), partial.comparison().from());
        verify(mid).setParameter("startDate", LocalDate.parse("2026-11-01"));
        verify(mid).setParameter("endDate", LocalDate.parse("2026-12-01"));
    }

    @Test
    void isoWeeksCrossYearAndClipFirstAndLastBucket() {
        EntityManager em = entityManager();
        var flows = rows(
                flow("2026-12-28", "2026-12-01", 0, 500000),
                flow("2026-12-28", "2027-01-01", 0, 600000),
                flow("2027-01-04", "2027-01-01", 0, 200000));
        when(em.createNativeQuery(contains("with invoices_by_property"))).thenReturn(flows);
        var report = new ReportService(em, Clock.systemUTC()).revenueReport(1, "2026-12-30", "2027-01-05", "WEEK");
        assertEquals(2, report.periods().size());
        var first = report.periods().get(0);
        assertEquals(LocalDate.parse("2026-12-30"), first.from());
        assertEquals(LocalDate.parse("2027-01-03"), first.to());
        assertEquals(bd(1100000), first.revenue());
        var last = report.periods().get(1);
        assertEquals(LocalDate.parse("2027-01-04"), last.from());
        assertEquals(LocalDate.parse("2027-01-05"), last.to());
        assertEquals(bd(200000), last.revenue());
        assertEquals(bd(500000), report.months().get(11).revenue());
        assertEquals(bd(1300000), report.totalRevenue());
    }

    @Test
    void invalidDatesAndGroupAreBadRequests() {
        var service = new ReportService(entityManager(), Clock.systemUTC());
        for (String[] values : List.of(
                new String[]{"2026-12-01", "2026-11-01", null},
                new String[]{"2024-02-29", "2027-03-01", null},
                new String[]{"2026-02-30", "2026-03-01", null},
                new String[]{"2026-02-20", null, null},
                new String[]{"2026-02-20", "2026-03-01", "YEAR"})) {
            BusinessException error = assertThrows(BusinessException.class,
                    () -> service.revenueReport(1, values[0], values[1], values[2]));
            assertEquals(HttpStatus.BAD_REQUEST, error.getStatus());
        }
    }

    @Test
    void recognizesRecoveredPendingAndUnbilledWithoutCountingAdvancesAsLandlordCosts() {
        EntityManager em = entityManager();
        LocalDate nov = LocalDate.parse("2026-11-01");
        var paid = rows(new Object[]{nov, nov, 0, 1, bd(200000), 1L, bd(200000), BigDecimal.ZERO});
        var pending = rows(new Object[]{nov, nov, 0, 1, bd(200000), 1L, BigDecimal.ZERO, BigDecimal.ZERO});
        var all = rows(new Object[]{nov, nov, 0, 1, bd(450000), 3L, bd(200000), bd(50000)},
                new Object[]{nov, nov, 0, 0, bd(150000), 1L, BigDecimal.ZERO, bd(150000)});
        when(em.createNativeQuery(contains("with repair_lines"))).thenReturn(paid, pending, all);
        var service = new ReportService(em, Clock.systemUTC());
        var recovered = service.revenueReport(1, "2026-11-01", "2026-11-30", "MONTH");
        assertEquals(bd(200000), recovered.repairAdvance().advanced());
        assertEquals(bd(200000), recovered.repairAdvance().recovered());
        assertEquals(BigDecimal.ZERO, recovered.repairAdvance().pending());
        assertEquals(BigDecimal.ZERO, recovered.totals().landlordExpense());
        assertEquals(BigDecimal.ZERO, recovered.totals().advanceNotRecovered());
        var waiting = service.revenueReport(1, "2026-11-01", "2026-11-30", "MONTH");
        assertEquals(bd(200000), waiting.repairAdvance().pending());
        assertEquals(bd(200000), waiting.totals().advanceNotRecovered());
        var report = service.revenueReport(1, "2026-11-01", "2026-11-30", "MONTH");
        assertEquals(bd(150000), report.totals().landlordExpense());
        assertEquals(bd(450000), report.repairAdvance().advanced());
        assertEquals(bd(50000), report.repairAdvance().unbilled());
        assertEquals(bd(600000), report.totalExpense());
        assertEquals(bd(600000), report.expenseBreakdown().stream()
                .map(g -> g.amount()).reduce(BigDecimal.ZERO, BigDecimal::add));
    }

    @Test
    void masterMeterExpensesAreReportedAsSharedCostsOnce() {
        var nov = LocalDate.of(2026, 11, 1);
        var totals = new RevenueReportTotals(new ReportDateRange(nov, nov.plusDays(29)), GroupBy.MONTH);
        totals.operating(List.of(
                operating("2026-11-01", "2026-11-01", "Điện nước chung", 20000),
                operating("2026-11-01", "2026-11-01", "Điện công tơ tổng", 100000),
                operating("2026-11-01", "2026-11-01", "Nước công tơ tổng", 60000)));

        var report = totals.report(1);
        assertEquals(bd(180000), report.totalExpense());
        assertEquals(1, report.expenseBreakdown().size());
        var shared = report.expenseBreakdown().get(0);
        assertEquals("shared-utilities", shared.key());
        assertEquals("Điện nước chung", shared.label());
        assertEquals(BorneBy.SHARED, shared.borneBy());
        assertEquals(bd(180000), shared.amount());
        assertEquals(3, shared.count());
    }

    private static EntityManager entityManager() {
        EntityManager em = mock(EntityManager.class);
        var empty = rows();
        when(em.createNativeQuery(anyString())).thenReturn(empty);
        return em;
    }

    private static Query rows(Object[]... rows) {
        Query query = mock(Query.class);
        when(query.setParameter(anyString(), any())).thenReturn(query);
        when(query.getResultList()).thenReturn(List.of(rows));
        return query;
    }

    private static Object[] flow(String bucket, String month, int previous, long revenue) {
        return new Object[]{LocalDate.parse(bucket), LocalDate.parse(month), previous, bd(revenue), null, null, null};
    }

    private static Object[] operating(String bucket, String month, String category, long amount) {
        return new Object[]{LocalDate.parse(bucket), LocalDate.parse(month), 0, category, bd(amount), 1L};
    }

    private static BigDecimal bd(long amount) { return BigDecimal.valueOf(amount); }
}

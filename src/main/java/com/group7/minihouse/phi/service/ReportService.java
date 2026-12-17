package com.group7.minihouse.phi.service;

import com.group7.minihouse.phi.dto.ReportDtos.Dashboard;
import com.group7.minihouse.phi.dto.ReportDtos.GroupBy;
import com.group7.minihouse.phi.dto.ReportDtos.MonthRow;
import com.group7.minihouse.phi.dto.ReportDtos.RevenueReport;
import com.group7.minihouse.shared.exception.BusinessException;
import com.group7.minihouse.shared.export.TableData;
import com.group7.minihouse.shared.util.ReportDateRange;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.transaction.annotation.Transactional;

/** UC116 và UC118. propertyId null = gộp tất cả khu trọ. */
@Service
public class ReportService {

    private static final String PAYABLE = "('UNPAID', 'PARTIALLY_PAID', 'OVERDUE')";

    private final EntityManager em;
    private final Clock clock;

    public ReportService(EntityManager em, Clock clock) {
        this.em = em;
        this.clock = clock;
    }

    @Cacheable(cacheNames = "dashboard", key = "#propertyId ?: 0")
    @Transactional(readOnly = true)
    public Dashboard dashboard(Integer propertyId) {
        int p = propertyId == null ? 0 : propertyId;
        LocalDate today = LocalDate.now(clock);
        YearMonth ym = YearMonth.from(today);

        long rented = 0;
        long vacant = 0;
        long other = 0;
        for (Object[] row : em.createQuery("select r.status, count(r) from Room r "
                + "where (:p = 0 or r.property.propertyId = :p) group by r.status", Object[].class)
                .setParameter("p", p).getResultList()) {
            long n = ((Number) row[1]).longValue();
            switch ((String) row[0]) {
                case "RENTED" -> rented += n;
                case "VACANT" -> vacant += n;
                default -> other += n;
            }
        }
        long total = rented + vacant + other;

        BigDecimal revenue = money("select sum(t.amountPaid) from PaymentTransaction t where t.status = 'SUCCESS' "
                + "and t.paymentDate >= :from and t.paymentDate < :to "
                + "and (:p = 0 or t.invoice.calculatedFee.billingPeriod.property.propertyId = :p)", p,
                ym.atDay(1).atStartOfDay(), ym.plusMonths(1).atDay(1).atStartOfDay())
                .add(money("select sum(l.amount) from PartialPaymentLog l where l.invoice.paymentStatus <> 'CANCELLED' "
                + "and l.paidDate >= :from and l.paidDate < :to "
                + "and (:p = 0 or l.invoice.calculatedFee.billingPeriod.property.propertyId = :p)", p,
                ym.atDay(1).atStartOfDay(), ym.plusMonths(1).atDay(1).atStartOfDay()))
                // Hóa đơn được gạch bằng cọc (lúc hoàn cọc) hoặc tiền trả trước cũng là tiền đã thu về cho hóa đơn đó.
                .add(money("select sum(v.deductedDebtAmount) from DepositRefundVoucher v where v.status = 'REFUNDED' "
                + "and v.refundDate >= :from and v.refundDate < :to "
                + "and (:p = 0 or v.checkout.contract.room.property.propertyId = :p)", p,
                ym.atDay(1).atStartOfDay(), ym.plusMonths(1).atDay(1).atStartOfDay()))
                // Tất toán tháng cuối ngay lúc trả phòng (thu sau, không có hóa đơn): phần đã trừ vào cọc là tiền đã thu.
                .add(money("select sum(case when (0 - v.unusedRentCredit + coalesce(v.finalElectricAmount, 0) "
                + "+ coalesce(v.finalWaterAmount, 0)) < coalesce(v.deductedDamageAmount, 0) then (0 - v.unusedRentCredit "
                + "+ coalesce(v.finalElectricAmount, 0) + coalesce(v.finalWaterAmount, 0)) "
                + "else coalesce(v.deductedDamageAmount, 0) end) from DepositRefundVoucher v where v.status = 'REFUNDED' "
                + "and v.unusedRentCredit < 0 and v.utilityToDate is not null "
                + "and v.refundDate >= :from and v.refundDate < :to "
                + "and (:p = 0 or v.checkout.contract.room.property.propertyId = :p)", p,
                ym.atDay(1).atStartOfDay(), ym.plusMonths(1).atDay(1).atStartOfDay()))
                .add(money("select sum(d.deductedAmount) from PrepaymentDeduction d where d.targetInvoice.paymentStatus <> 'CANCELLED' "
                + "and d.deductedAt >= :from and d.deductedAt < :to "
                + "and (:p = 0 or d.targetInvoice.calculatedFee.billingPeriod.property.propertyId = :p)", p,
                ym.atDay(1).atStartOfDay(), ym.plusMonths(1).atDay(1).atStartOfDay()));
        BigDecimal billed = money("select sum(i.totalAmount) from Invoice i where i.paymentStatus <> 'CANCELLED' "
                + "and i.issueDate between :from and :to "
                + "and (:p = 0 or i.calculatedFee.billingPeriod.property.propertyId = :p)", p,
                ym.atDay(1), ym.atEndOfMonth());
        BigDecimal expense = money("select sum(e.amount) from OperatingExpense e "
                + "where e.expenseDate between :from and :to and (:p = 0 or e.property.propertyId = :p)", p,
                ym.atDay(1), ym.atEndOfMonth());
        // M8: chi phi sua chua ghi o Su co (maintenance_logs.repair_cost) cung la chi phi cua thang hoan tat
        expense = expense.add(money("select sum(l.repairCost) from MaintenanceLog l where l.repairCost > 0 "
                + "and l.completedAt >= :from and l.completedAt < :to "
                + "and (:p = 0 or l.request.room.property.propertyId = :p)", p,
                ym.atDay(1).atStartOfDay(), ym.plusMonths(1).atDay(1).atStartOfDay()));

        Object[] debt = em.createQuery("select sum(i.totalAmount - i.paidAmount), count(i) from Invoice i "
                + "where i.paymentStatus in " + PAYABLE
                + " and (:p = 0 or i.calculatedFee.billingPeriod.property.propertyId = :p)", Object[].class)
                .setParameter("p", p).getSingleResult();
        BigDecimal outstanding = debt[0] == null ? BigDecimal.ZERO : (BigDecimal) debt[0];
        long unpaid = ((Number) debt[1]).longValue();
        long overdue = em.createQuery("select count(i) from Invoice i where i.paymentStatus in " + PAYABLE
                + " and i.dueDate < :today and (:p = 0 or i.calculatedFee.billingPeriod.property.propertyId = :p)",
                Long.class).setParameter("today", today).setParameter("p", p).getSingleResult();

        long expiring = em.createQuery("select count(c) from RentalContract c where c.status = 'EXPIRING_SOON' "
                + "and (:p = 0 or c.room.property.propertyId = :p)", Long.class)
                .setParameter("p", p).getSingleResult();
        long ending = em.createQuery("select count(c) from RentalContract c "
                + "where c.status in ('ACTIVE', 'EXPIRING_SOON') and c.endDate between :from and :to "
                + "and (:p = 0 or c.room.property.propertyId = :p)", Long.class)
                .setParameter("from", today).setParameter("to", today.plusDays(30))
                .setParameter("p", p).getSingleResult();

        return new Dashboard(propertyId, today, total, rented, vacant, other, occupancy(rented, total), revenue,
                billed, expense, outstanding, unpaid, overdue, expiring, ending);
    }

    @Cacheable(cacheNames = "revenue")
    @Transactional(readOnly = true)
    public RevenueReport revenueReport(Integer propertyId, Integer year) {
        int y = year == null ? LocalDate.now(clock).getYear() : year;
        if (y < 2000 || y > 2100) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "N?m kh?ng h?p l?");
        }
        return revenueReport(propertyId, new ReportDateRange(LocalDate.of(y, 1, 1), LocalDate.of(y, 12, 31)),
                GroupBy.MONTH);
    }

    @Cacheable(cacheNames = "revenue")
    @Transactional(readOnly = true)
    public RevenueReport revenueReport(Integer propertyId, String from, String to, String groupBy) {
        ReportDateRange range = ReportDateRange.parse(from, to);
        GroupBy group;
        if (groupBy == null) {
            group = range.days() <= 31 ? GroupBy.DAY : range.days() <= 180 ? GroupBy.WEEK : GroupBy.MONTH;
        } else {
            try {
                group = GroupBy.valueOf(groupBy.toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw new BusinessException("Nhóm theo chỉ nhận Ngày (DAY), Tuần (WEEK) hoặc Tháng (MONTH)");
            }
        }
        return revenueReport(propertyId, range, group);
    }

    private RevenueReport revenueReport(Integer propertyId, ReportDateRange range, GroupBy groupBy) {
        var query = new RevenueReportQuery(em, propertyId == null ? 0 : propertyId, range, groupBy);
        var totals = new RevenueReportTotals(range, groupBy);
        totals.flows(query.flows());
        totals.operating(query.operating());
        totals.repairs(query.repairs());
        return totals.report(propertyId);
    }

    /** Bang de xuat Excel/PDF (UC118): 12 thang + dong tong. */
    public static TableData toTable(RevenueReport r) {
        List<List<Object>> rows = new ArrayList<>();
        for (MonthRow m : r.months()) {
            rows.add(List.of("Tháng " + m.month(), m.revenue(), m.expense(), m.profit()));
        }
        rows.add(List.of("Cả năm", r.totalRevenue(), r.totalExpense(), r.totalProfit()));
        return new TableData("Báo cáo doanh thu - chi phí năm " + r.year(),
                List.of("Tháng", "Doanh thu", "Chi phí", "Lợi nhuận"), rows);
    }

    public static TableData toRangeTable(RevenueReport r) {
        List<List<Object>> rows = new ArrayList<>();
        for (var p : r.periods()) {
            rows.add(List.of(p.label(), p.from(), p.to(), p.revenue(), p.landlordExpense(), p.repairAdvanced(),
                    p.expense(), p.profit()));
        }
        var t = r.totals();
        var a = r.repairAdvance();
        rows.add(List.of("Tổng", r.from(), r.to(), t.revenue(), t.landlordExpense(), a.advanced(), t.expense(), t.profit()));
        var c = r.comparison();
        var prev = c.totals();
        rows.add(List.of("Kỳ trước", c.from(), c.to(), prev.revenue(), prev.landlordExpense(),
                prev.expense().subtract(prev.landlordExpense()), prev.expense(), prev.profit()));
        rows.add(List.of("Thay đổi so với kỳ trước", "", "", percent(c.revenueChangePercent()),
                percent(c.landlordExpenseChangePercent()), "", percent(c.expenseChangePercent()),
                percent(c.profitChangePercent())));
        rows.add(exportAmount("Đã thu hồi ứng trước", a.recovered()));
        rows.add(exportAmount("Còn chờ thu trên hóa đơn", a.pending()));
        rows.add(exportAmount("Chưa có hóa đơn hiệu lực", a.unbilled()));
        rows.add(exportAmount("Tiền đã hoàn theo phiếu", r.customerAdjustments().refunded()));
        rows.add(exportAmount("Tiền phòng chưa ở, ghi trong quyết toán", r.customerAdjustments().unusedRentCredit()));
        rows.add(exportAmount("Giảm trừ trên hóa đơn", r.customerAdjustments().discounts()));
        for (var g : r.expenseBreakdown()) {
            String bearer = switch (g.borneBy()) {
                case LANDLORD -> "Nhà trọ chịu";
                case SHARED -> "Nhà trọ chi, phân bổ cho phòng";
                case TENANT_ADVANCE -> "Khách chịu, nhà trọ ứng trước";
            };
            rows.add(List.of(g.label(), bearer, g.count() + " khoản", "", "", "", g.amount(), ""));
        }
        return new TableData("Doanh thu và chi phí " + r.from() + " đến " + r.to(),
                List.of("Kỳ", "Từ ngày", "Đến ngày", "Doanh thu", "Chi nhà trọ", "Chi ứng sửa chữa",
                        "Tổng chi", "Lợi nhuận"), rows);
    }

    private static List<Object> exportAmount(String label, BigDecimal amount) {
        return List.of(label, "", "", "", "", "", amount, "");
    }

    private static String percent(BigDecimal value) { return value == null ? "" : value.toPlainString() + "%"; }

    static BigDecimal occupancy(long rented, long total) {
        if (total == 0) {
            return BigDecimal.ZERO;
        }
        return BigDecimal.valueOf(rented * 100L).divide(BigDecimal.valueOf(total), 1, RoundingMode.HALF_UP);
    }

    // ------------------------------------------------------------------ noi bo

    private BigDecimal money(String jpql, int p, Object from, Object to) {
        BigDecimal v = em.createQuery(jpql, BigDecimal.class).setParameter("p", p)
                .setParameter("from", from).setParameter("to", to).getSingleResult();
        return v == null ? BigDecimal.ZERO : v;
    }

}

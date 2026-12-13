package com.group7.minihouse.phi.service;

import static com.group7.minihouse.shared.entity.OperatingExpense.CATEGORY_ELECTRIC_POOL;
import static com.group7.minihouse.shared.entity.OperatingExpense.CATEGORY_WATER_POOL;
import static java.math.BigDecimal.ZERO;

import com.group7.minihouse.phi.dto.ReportDtos.BorneBy;
import com.group7.minihouse.phi.dto.ReportDtos.Comparison;
import com.group7.minihouse.phi.dto.ReportDtos.CustomerAdjustments;
import com.group7.minihouse.phi.dto.ReportDtos.ExpenseGroup;
import com.group7.minihouse.phi.dto.ReportDtos.GroupBy;
import com.group7.minihouse.phi.dto.ReportDtos.MonthRow;
import com.group7.minihouse.phi.dto.ReportDtos.PeriodRow;
import com.group7.minihouse.phi.dto.ReportDtos.RepairAdvance;
import com.group7.minihouse.phi.dto.ReportDtos.RevenueReport;
import com.group7.minihouse.phi.dto.ReportDtos.Totals;
import com.group7.minihouse.shared.util.ReportDateRange;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Ghép tổng theo kỳ, theo tháng dương lịch và theo nhóm chi từ các dòng đã gộp. */
final class RevenueReportTotals {
    private static final DateTimeFormatter DAY_LABEL = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter MONTH_LABEL = DateTimeFormatter.ofPattern("MM/yyyy");
    private static final String REPAIR_GROUP = "maintenance";
    private static final String ADVANCE_GROUP = "repair-advance";

    private final Sum total = new Sum();
    private final Sum previous = new Sum();
    private final Map<LocalDate, Sum> periods = new HashMap<>();
    private final Map<LocalDate, Sum> months = new HashMap<>();
    private final Map<String, ExpenseGroup> groups = new LinkedHashMap<>();
    private final ReportDateRange range;
    private final GroupBy groupBy;

    RevenueReportTotals(ReportDateRange range, GroupBy groupBy) {
        this.range = range;
        this.groupBy = groupBy;
    }

    void flows(List<Object[]> rows) {
        for (Object[] row : rows) {
            add(row, new Sum(amount(row[3]), ZERO, ZERO, ZERO, ZERO, amount(row[4]), amount(row[5]), amount(row[6])));
        }
    }

    void operating(List<Object[]> rows) {
        for (Object[] row : rows) {
            BigDecimal amount = amount(row[4]);
            add(row, Sum.landlord(amount));
            if (!isPrevious(row)) {
                String category = ((String) row[3]).strip();
                long count = ((Number) row[5]).longValue();
                ExpenseGroup group = switch (category) {
                    case "Điện nước chung", CATEGORY_ELECTRIC_POOL, CATEGORY_WATER_POOL ->
                        shared("shared-utilities", "Điện nước chung", amount, count);
                    case "Dịch vụ chung" -> shared("shared-services", category, amount, count);
                    case "Bảo trì" -> maintenance(amount, count);
                    case "Vệ sinh" -> landlord("cleaning", category, "Chi dọn dẹp khu trọ.", amount, count);
                    case "Thuế" -> landlord("tax", category, "Thuế và phí do nhà trọ nộp.", amount, count);
                    case "Khác" -> landlord("other", category, "Các khoản vận hành khác.", amount, count);
                    default -> landlord("custom:" + category, category, "Khoản vận hành theo nhóm do chủ trọ đặt.", amount, count);
                };
                addGroup(group);
            }
        }
    }

    void repairs(List<Object[]> rows) {
        for (Object[] row : rows) {
            boolean advance = ((Number) row[3]).intValue() == 1;
            BigDecimal amount = amount(row[4]);
            long count = ((Number) row[5]).longValue();
            add(row, advance ? new Sum(ZERO, ZERO, amount, amount(row[6]), amount(row[7]), ZERO, ZERO, ZERO)
                    : Sum.landlord(amount));
            if (!isPrevious(row)) {
                addGroup(advance ? new ExpenseGroup(ADVANCE_GROUP, "Chi sửa chữa ứng trước, thu lại từ khách",
                        "Khách chịu khoản đã xác nhận. Nhà trọ ứng tiền và thu lại qua hóa đơn.", BorneBy.TENANT_ADVANCE,
                        amount, count) : maintenance(amount, count));
            }
        }
    }

    RevenueReport report(Integer propertyId) {
        List<PeriodRow> rows = new ArrayList<>();
        for (LocalDate start = startOfPeriod(range.from()); !start.isAfter(range.to()); start = nextPeriod(start)) {
            LocalDate from = start.isBefore(range.from()) ? range.from() : start;
            LocalDate end = nextPeriod(start).minusDays(1);
            LocalDate to = end.isAfter(range.to()) ? range.to() : end;
            Sum m = periods.getOrDefault(start, new Sum());
            String label = switch (groupBy) {
                case DAY -> DAY_LABEL.format(from);
                case WEEK -> DAY_LABEL.format(from) + " – " + DAY_LABEL.format(to);
                case MONTH -> "Tháng " + MONTH_LABEL.format(from);
            };
            rows.add(new PeriodRow(label, from, to, m.revenue, m.expense(), m.profit(), m.landlord, m.advanced));
        }
        int year = range.from().getYear();
        List<MonthRow> monthly = new ArrayList<>();
        for (int i = 1; i <= 12; i++) {
            Sum m = months.getOrDefault(LocalDate.of(year, i, 1), new Sum());
            monthly.add(new MonthRow(i, m.revenue, m.expense(), m.profit()));
        }
        Totals totals = total.totals();
        Comparison comparison = new Comparison(range.from().minusDays(range.days()), range.from().minusDays(1),
                previous.totals(), change(total.revenue, previous.revenue), change(total.expense(), previous.expense()),
                change(total.profit(), previous.profit()), change(total.landlord, previous.landlord));
        var advance = new RepairAdvance(total.advanced, total.recovered,
                total.advanced.subtract(total.recovered).subtract(total.unbilled), total.unbilled);
        var adjustments = new CustomerAdjustments(total.refunded, total.unusedRent, total.discounts);
        var breakdown = groups.values().stream().sorted(Comparator.comparing(ExpenseGroup::key)).toList();
        return new RevenueReport(propertyId, year, monthly, totals.revenue(), totals.expense(), totals.profit(),
                range.from(), range.to(), groupBy, rows, totals, comparison, breakdown, advance, adjustments);
    }

    private LocalDate startOfPeriod(LocalDate day) {
        return switch (groupBy) {
            case DAY -> day;
            case WEEK -> day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            case MONTH -> day.withDayOfMonth(1);
        };
    }

    private LocalDate nextPeriod(LocalDate day) {
        return switch (groupBy) {
            case DAY -> day.plusDays(1);
            case WEEK -> day.plusWeeks(1);
            case MONTH -> day.plusMonths(1);
        };
    }

    private void add(Object[] row, Sum value) {
        if (isPrevious(row)) {
            previous.add(value);
        } else {
            total.add(value);
            periods.computeIfAbsent(RevenueReportQuery.date(row[0]), key -> new Sum()).add(value);
            months.computeIfAbsent(RevenueReportQuery.date(row[1]), key -> new Sum()).add(value);
        }
    }

    private void addGroup(ExpenseGroup group) {
        groups.merge(group.key(), group, (a, b) -> new ExpenseGroup(a.key(), a.label(), a.description(), a.borneBy(),
                a.amount().add(b.amount()), a.count() + b.count()));
    }

    private static boolean isPrevious(Object[] row) { return ((Number) row[2]).intValue() == 1; }

    private static BigDecimal amount(Object value) { return value == null ? ZERO : (BigDecimal) value; }

    private static BigDecimal change(BigDecimal now, BigDecimal before) {
        return before.signum() <= 0 ? null
                : now.subtract(before).multiply(BigDecimal.valueOf(100)).divide(before, 1, RoundingMode.HALF_UP);
    }

    private static ExpenseGroup landlord(String key, String label, String note, BigDecimal amount, long count) {
        return new ExpenseGroup(key, label, "Chủ trọ chịu. " + note, BorneBy.LANDLORD, amount, count);
    }

    private static ExpenseGroup maintenance(BigDecimal amount, long count) {
        return landlord(REPAIR_GROUP, "Bảo trì và sửa chữa", "Gồm khoản ghi tay và sửa chữa chưa xác nhận thu từ khách.",
                amount, count);
    }

    private static ExpenseGroup shared(String key, String label, BigDecimal amount, long count) {
        return new ExpenseGroup(key, label, "Nhà trọ thanh toán và phân bổ vào hóa đơn theo phòng hoặc số người ở.",
                BorneBy.SHARED, amount, count);
    }

    private static final class Sum {
        private BigDecimal revenue, landlord, advanced, recovered, unbilled, refunded, unusedRent, discounts;

        Sum() { this(ZERO, ZERO, ZERO, ZERO, ZERO, ZERO, ZERO, ZERO); }

        Sum(BigDecimal revenue, BigDecimal landlord, BigDecimal advanced, BigDecimal recovered, BigDecimal unbilled,
            BigDecimal refunded, BigDecimal unusedRent, BigDecimal discounts) {
            this.revenue = revenue;
            this.landlord = landlord;
            this.advanced = advanced;
            this.recovered = recovered;
            this.unbilled = unbilled;
            this.refunded = refunded;
            this.unusedRent = unusedRent;
            this.discounts = discounts;
        }

        static Sum landlord(BigDecimal amount) { return new Sum(ZERO, amount, ZERO, ZERO, ZERO, ZERO, ZERO, ZERO); }

        void add(Sum other) {
            revenue = revenue.add(other.revenue);
            landlord = landlord.add(other.landlord);
            advanced = advanced.add(other.advanced);
            recovered = recovered.add(other.recovered);
            unbilled = unbilled.add(other.unbilled);
            refunded = refunded.add(other.refunded);
            unusedRent = unusedRent.add(other.unusedRent);
            discounts = discounts.add(other.discounts);
        }

        BigDecimal expense() { return landlord.add(advanced); }
        BigDecimal profit() { return revenue.subtract(expense()); }
        Totals totals() { return new Totals(revenue, expense(), profit(), landlord, advanced.subtract(recovered)); }
    }
}

package com.group7.minihouse.phi.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** DTO dashboard (UC116) va bao cao doanh thu - chi phi (UC118). */
public final class ReportDtos {

    private ReportDtos() {}

    /** UC116. propertyId null = tat ca khu tro. occupancyPercent lam tron 1 chu so thap phan. */
    public record Dashboard(Integer propertyId, LocalDate asOf, long totalRooms, long rentedRooms, long vacantRooms,
                            long otherRooms, BigDecimal occupancyPercent, BigDecimal revenueThisMonth,
                            BigDecimal billedThisMonth, BigDecimal expenseThisMonth, BigDecimal outstandingDebt,
                            long unpaidInvoices, long overdueInvoices, long expiringSoonContracts,
                            long contractsEndingIn30Days) {}

    public record MonthRow(int month, BigDecimal revenue, BigDecimal expense, BigDecimal profit) {}

    public enum GroupBy { DAY, WEEK, MONTH }

    public enum BorneBy { LANDLORD, TENANT_ADVANCE, SHARED }

    public record PeriodRow(String label, LocalDate from, LocalDate to, BigDecimal revenue, BigDecimal expense,
                            BigDecimal profit, BigDecimal landlordExpense, BigDecimal repairAdvanced) {}

    public record Totals(BigDecimal revenue, BigDecimal expense, BigDecimal profit, BigDecimal landlordExpense,
                         BigDecimal advanceNotRecovered) {}

    public record Comparison(LocalDate from, LocalDate to, Totals totals, BigDecimal revenueChangePercent,
                             BigDecimal expenseChangePercent, BigDecimal profitChangePercent,
                             BigDecimal landlordExpenseChangePercent) {}

    public record ExpenseGroup(String key, String label, String description, BorneBy borneBy,
                               BigDecimal amount, long count) {}

    public record RepairAdvance(BigDecimal advanced, BigDecimal recovered, BigDecimal pending, BigDecimal unbilled) {}

    public record CustomerAdjustments(BigDecimal refunded, BigDecimal unusedRentCredit, BigDecimal discounts) {}

    public record RevenueReport(Integer propertyId, int year, List<MonthRow> months, BigDecimal totalRevenue,
                                BigDecimal totalExpense, BigDecimal totalProfit, LocalDate from, LocalDate to,
                                GroupBy groupBy, List<PeriodRow> periods, Totals totals, Comparison comparison,
                                List<ExpenseGroup> expenseBreakdown, RepairAdvance repairAdvance,
                                CustomerAdjustments customerAdjustments) {}
}

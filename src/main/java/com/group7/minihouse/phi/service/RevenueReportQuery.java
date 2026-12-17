package com.group7.minihouse.phi.service;

import com.group7.minihouse.phi.dto.ReportDtos.GroupBy;
import com.group7.minihouse.shared.util.ReportDateRange;
import jakarta.persistence.EntityManager;
import java.time.LocalDate;
import java.util.List;

/** Tổng hợp trên SQL Server cho cả kỳ chọn và kỳ liền trước trong cùng lượt đọc mỗi nguồn. */
final class RevenueReportQuery {

    private static final String FLOWS = """
            with invoices_by_property as (
                select i.invoice_id, i.payment_status, i.issue_date, f.discount_amount
                from invoices i
                join calculated_monthly_fees f on f.calculated_fee_id = i.calculated_fee_id
                join monthly_billing_periods p on p.billing_period_id = f.billing_period_id
                where (:p = 0 or p.property_id = :p)
            ), flows as (
                select t.payment_date as event_date, t.amount_paid as revenue,
                       0 as refunded, 0 as unused_rent, 0 as discounts
                from payment_transactions t join invoices_by_property i on i.invoice_id = t.invoice_id
                where t.status = 'SUCCESS' and t.payment_date >= :startDate and t.payment_date < :endDate
                union all
                select l.paid_date, l.amount, 0, 0, 0
                from partial_payment_logs l join invoices_by_property i on i.invoice_id = l.invoice_id
                where i.payment_status <> 'CANCELLED' and l.paid_date >= :startDate and l.paid_date < :endDate
                union all
                select d.deducted_at, d.deducted_amount, 0, 0, 0
                from prepayment_deductions d join invoices_by_property i on i.invoice_id = d.target_invoice_id
                where i.payment_status <> 'CANCELLED' and d.deducted_at >= :startDate and d.deducted_at < :endDate
                union all
                -- tất toán tháng cuối ngay lúc trả phòng (thu sau): phần trừ vào cọc cũng là tiền đã thu
                select v.refund_date, v.deducted_debt_amount + case when v.unused_rent_credit < 0 and v.utility_to_date is not null then (case when (-v.unused_rent_credit + coalesce(v.final_electric_amount, 0) + coalesce(v.final_water_amount, 0)) < coalesce(v.deducted_damage_amount, 0) then (-v.unused_rent_credit + coalesce(v.final_electric_amount, 0) + coalesce(v.final_water_amount, 0)) else coalesce(v.deducted_damage_amount, 0) end) else 0 end,
                       v.actual_refund_amount, case when v.unused_rent_credit > 0 then v.unused_rent_credit else 0 end, 0
                from deposit_refund_vouchers v
                join checkout_requests c on c.checkout_id = v.checkout_id
                join rental_contracts rc on rc.contract_id = c.contract_id
                join rooms r on r.room_id = rc.room_id
                where v.status = 'REFUNDED' and v.refund_date >= :startDate and v.refund_date < :endDate
                  and (:p = 0 or r.property_id = :p)
                union all
                select i.issue_date, 0, 0, 0, abs(i.discount_amount)
                from invoices_by_property i
                where i.payment_status <> 'CANCELLED' and i.discount_amount <> 0
                  and i.issue_date >= :startDate and i.issue_date < :endDate
            )
            select k.bucket, k.calendar_month, k.previous_period, sum(revenue), sum(refunded), sum(unused_rent), sum(discounts)
            from flows
            %s
            group by k.bucket, k.calendar_month, k.previous_period
            """;

    private static final String OPERATING = """
            select k.bucket, k.calendar_month, k.previous_period, e.expense_category, sum(e.amount), count_big(*)
            from operating_expenses e
            cross apply (select e.expense_date as event_date) d
            %s
            where e.expense_date >= :startDate and e.expense_date < :endDate and (:p = 0 or e.property_id = :p)
            group by k.bucket, k.calendar_month, k.previous_period, e.expense_category
            """;

    // Các dòng trên hóa đơn không có sổ thu riêng. Ưu tiên số phải thu ngoài sửa chữa,
    // rồi phân bổ phần còn lại theo tỷ trọng các dòng sửa chữa cùng hóa đơn.
    private static final String REPAIRS = """
            with repair_lines as (
                select calculated_fee_id, cast(sum(subtotal) as decimal(27,2)) as repair_total
                from fee_item_details
                where source_request_id is not null and subtotal > 0
                group by calculated_fee_id
            ), costs as (
                select l.completed_at as event_date, l.repair_cost,
                       case when m.charge_to = 'TENANT' and m.charge_confirmed_at is not null
                            then 1 else 0 end as tenant_advance,
                       i.invoice_id,
                       case when gross.repair_total > 0 and balance.available > 0 then
                            case when balance.available >= gross.repair_total then d.subtotal
                                 else round(d.subtotal * cast(balance.available / gross.repair_total as decimal(19,12)), 2, 1)
                            end
                            else 0 end as allocated
                from maintenance_logs l
                join maintenance_requests m on m.request_id = l.request_id
                join rooms r on r.room_id = m.room_id
                left join fee_item_details d on d.source_request_id = m.request_id
                left join invoices i on i.calculated_fee_id = d.calculated_fee_id and i.payment_status <> 'CANCELLED'
                left join repair_lines gross on gross.calculated_fee_id = i.calculated_fee_id
                cross apply (
                    select cast(coalesce(i.paid_amount, 0) -
                        case when i.total_amount > gross.repair_total then i.total_amount - gross.repair_total else 0 end
                        as decimal(27,2)) as available
                ) balance
                where l.repair_cost > 0 and l.completed_at >= :startDate and l.completed_at < :endDate
                  and (:p = 0 or r.property_id = :p)
            )
            select k.bucket, k.calendar_month, k.previous_period, tenant_advance, sum(repair_cost), count_big(*),
                   sum(case when allocated > repair_cost then repair_cost when allocated > 0 then allocated else 0 end),
                   sum(case when invoice_id is null then repair_cost else 0 end)
            from costs
            %s
            group by k.bucket, k.calendar_month, k.previous_period, tenant_advance
            """;

    private final EntityManager em;
    private final int property;
    private final ReportDateRange range;
    private final String keys;

    RevenueReportQuery(EntityManager em, int property, ReportDateRange range, GroupBy groupBy) {
        this.em = em;
        this.property = property;
        this.range = range;
        String day = "cast(event_date as date)";
        String bucket = switch (groupBy) {
            case DAY -> day;
            // 01/01/0001 là thứ Hai. Không phụ thuộc SET DATEFIRST.
            case WEEK -> "dateadd(day, -(datediff(day, convert(date, '00010101', 112), " + day + ") % 7), " + day + ")";
            case MONTH -> "datefromparts(year(event_date), month(event_date), 1)";
        };
        // Giữ cả tháng dương lịch để trả trường months cũ, kể cả khi một tuần vắt qua hai tháng.
        keys = "cross apply (select " + bucket + " as bucket, "
                + "datefromparts(year(event_date), month(event_date), 1) as calendar_month, "
                + "case when event_date < :fromDate then 1 else 0 end as previous_period) k";
    }

    List<Object[]> flows() { return rows(FLOWS); }
    List<Object[]> operating() { return rows(OPERATING); }
    List<Object[]> repairs() { return rows(REPAIRS); }

    @SuppressWarnings("unchecked")
    private List<Object[]> rows(String template) {
        return em.createNativeQuery(template.formatted(keys))
                .setParameter("p", property)
                .setParameter("startDate", range.from().minusDays(range.days()))
                .setParameter("fromDate", range.from())
                .setParameter("endDate", range.to().plusDays(1))
                .getResultList();
    }

    static LocalDate date(Object value) {
        return value instanceof java.sql.Date sqlDate ? sqlDate.toLocalDate() : (LocalDate) value;
    }
}

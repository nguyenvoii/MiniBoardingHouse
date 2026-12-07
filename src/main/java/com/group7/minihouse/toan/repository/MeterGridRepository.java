package com.group7.minihouse.toan.repository;

import com.group7.minihouse.toan.dto.MeterDtos.*;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class MeterGridRepository {

    // Cùng quy tắc chọn hợp đồng với missingRooms, mốc với resolveOldValues và giá tháng với BillingService.
    private static final String GRID = """
            WITH period AS (
                SELECT p.*, pr.rent_billing_mode, DATEFROMPARTS(YEAR(p.start_date), MONTH(p.start_date), 1) AS month_start,
                       CASE WHEN ? < p.end_date THEN CAST(? AS date) ELSE p.end_date END AS through_date
                FROM dbo.utility_reading_periods p
                JOIN dbo.properties pr ON pr.property_id = p.property_id WHERE p.period_id = ?
            ), occupants AS (
                SELECT r.room_id, r.room_code, f.floor_number, t.full_name, c.contract_id, c.status,
                       r.initial_electric_meter, r.initial_water_meter,
                       ROW_NUMBER() OVER (PARTITION BY r.room_id ORDER BY c.start_date DESC, c.contract_id DESC) AS position
                FROM period p
                JOIN dbo.rooms r ON r.property_id = p.property_id
                JOIN dbo.rental_contracts c ON c.room_id = r.room_id
                JOIN dbo.property_floors f ON f.floor_id = r.floor_id
                JOIN dbo.tenants t ON t.tenant_id = c.tenant_id
                WHERE c.start_date <= p.end_date AND c.end_date >= p.start_date
                  AND c.status IN ('ACTIVE', 'EXPIRING_SOON', 'EXPIRED', 'TERMINATED')
                  AND (c.status <> 'TERMINATED' OR NOT EXISTS (
                    SELECT 1 FROM dbo.contract_adjustments a
                    WHERE a.contract_id = c.contract_id AND a.adjustment_type = 'TERMINATED'
                      AND a.adjusted_at < p.start_date
                  ))
            ), outstanding_alerts AS (
                SELECT DISTINCT a.reading_id FROM period p
                JOIN dbo.meter_readings m ON m.period_id = p.period_id
                JOIN dbo.meter_anomaly_alerts a ON a.reading_id = m.reading_id AND a.is_resolved = 0
            ), totals AS (
                SELECT COUNT(*) - COUNT(a.reading_id) AS confirmable_count, COUNT(a.reading_id) AS flagged_count
                FROM period p JOIN dbo.meter_readings m ON m.period_id = p.period_id
                LEFT JOIN outstanding_alerts a ON a.reading_id = m.reading_id
                WHERE m.is_verified = 0 OR m.is_verified IS NULL
            )
            SELECT p.period_id, p.period_name, p.is_closed, rate_plan.electric_unit_price, rate_plan.water_unit_price,
                   totals.confirmable_count, totals.flagged_count,
                   o.room_id, o.room_code, o.floor_number, o.full_name, o.contract_id, o.status,
                   m.reading_id, m.new_electric, m.used_electric, m.new_water, m.used_water,
                   m.is_verified, m.recorded_by_user_id, m.reading_date,
                   COALESCE(m.old_electric, e.installed_reading, handover.electric, last_close.new_electric,
                            prev.new_electric, o.initial_electric_meter, 0) AS old_electric,
                   COALESCE(m.old_water, w.installed_reading, handover.water, last_close.new_water,
                            prev.new_water, o.initial_water_meter, 0) AS old_water,
                   prev.used_electric AS previous_electric, prev.used_water AS previous_water,
                   a.alert_id, a.utility_type, a.increase_percentage, a.alert_message
            FROM period p
            CROSS JOIN totals
            LEFT JOIN occupants o ON o.position = 1
            LEFT JOIN dbo.meter_readings m
              ON m.period_id = p.period_id AND m.room_id = o.room_id AND m.closing_contract_id IS NULL
            OUTER APPLY (
                SELECT TOP (1) b.new_electric, b.new_water, b.used_electric, b.used_water, bp.end_date,
                       COALESCE(CAST(b.reading_date AS date), bp.end_date) AS reference_date
                FROM dbo.meter_readings b
                JOIN dbo.utility_reading_periods bp ON bp.period_id = b.period_id
                WHERE b.room_id = o.room_id AND bp.end_date < p.start_date
                ORDER BY bp.end_date DESC, b.reading_id DESC
            ) prev
            OUTER APPLY (
                SELECT TOP (1) b.reading_id, b.new_electric, b.new_water,
                       COALESCE(CAST(b.reading_date AS date), p.end_date) AS reference_date
                FROM dbo.meter_readings b
                WHERE b.room_id = o.room_id AND b.period_id = p.period_id AND b.closing_contract_id IS NOT NULL
                ORDER BY b.reading_id DESC
            ) last_close
            OUTER APPLY (
                SELECT TOP (1) ev.electric, ev.water, ev.event_day FROM (
                    SELECT k.initial_electric_meter AS electric, k.initial_water_meter AS water,
                           k.checkin_date AS event_day, k.inspection_id AS event_id, 0 AS priority
                    FROM dbo.checkin_inspections k
                    JOIN dbo.rental_contracts c ON c.contract_id = k.contract_id
                    WHERE k.room_id = o.room_id AND p.rent_billing_mode = 'ADVANCE'
                      AND c.status IN ('ACTIVE', 'EXPIRING_SOON', 'EXPIRED', 'TERMINATED')
                    UNION ALL
                    SELECT i.final_electric_meter, i.final_water_meter, v.utility_to_date, i.inspection_id, 1
                    FROM dbo.deposit_refund_vouchers v
                    JOIN dbo.checkout_requests q ON q.checkout_id = v.checkout_id
                    JOIN dbo.checkout_inspections i ON i.checkout_id = q.checkout_id
                    JOIN dbo.rental_contracts c ON c.contract_id = q.contract_id
                    WHERE c.room_id = o.room_id AND v.status = 'REFUNDED' AND v.utility_to_date IS NOT NULL
                ) ev
                WHERE ev.event_day > COALESCE(last_close.reference_date, prev.end_date, CONVERT(date, '19000101'))
                  AND ev.event_day <= p.through_date
                ORDER BY ev.event_day DESC, ev.priority, ev.event_id DESC
            ) handover
            OUTER APPLY (
                SELECT TOP (1) x.installed_reading FROM dbo.room_meter_changes x
                WHERE m.reading_id IS NULL AND x.room_id = o.room_id AND x.meter_kind = 'ELECTRIC'
                  AND x.installed_on BETWEEN COALESCE(handover.event_day, last_close.reference_date, prev.reference_date, CONVERT(date, '19000101'))
                                         AND p.through_date
                ORDER BY x.installed_on DESC, x.change_id DESC
            ) e
            OUTER APPLY (
                SELECT TOP (1) x.installed_reading FROM dbo.room_meter_changes x
                WHERE m.reading_id IS NULL AND x.room_id = o.room_id AND x.meter_kind = 'WATER'
                  AND x.installed_on BETWEEN COALESCE(handover.event_day, last_close.reference_date, prev.reference_date, CONVERT(date, '19000101'))
                                         AND p.through_date
                ORDER BY x.installed_on DESC, x.change_id DESC
            ) w
            OUTER APPLY (
                SELECT TOP (1) s.electric_unit_price, s.water_unit_price FROM dbo.service_rate_plans s
                WHERE s.effective_start_date <= EOMONTH(p.month_start)
                  AND (s.effective_end_date IS NULL OR s.effective_end_date >= p.month_start)
                ORDER BY s.effective_start_date DESC, s.plan_id DESC
            ) rate_plan
            LEFT JOIN dbo.meter_anomaly_alerts a ON a.reading_id = m.reading_id AND a.is_resolved = 0
            ORDER BY o.floor_number, o.room_code, o.room_id, a.alert_id
            """;

    private static final String UNVERIFIED = "m.period_id = ? AND (m.is_verified = 0 OR m.is_verified IS NULL)";
    private static final String HAS_ALERT = """
            EXISTS (SELECT 1 FROM dbo.meter_anomaly_alerts a
                    WHERE a.reading_id = m.reading_id AND a.is_resolved = 0)
            """;

    private final JdbcTemplate jdbc;

    public MeterGridRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<GridResponse> find(int periodId, LocalDate day, BigDecimal threshold) {
        return jdbc.query(GRID, rs -> {
            if (!rs.next()) {
                return Optional.empty();
            }
            var rows = new LinkedHashMap<Integer, GridRow>();
            var response = new GridResponse(periodId, rs.getString("period_name"), rs.getBoolean("is_closed"),
                    rs.getBigDecimal("electric_unit_price"), rs.getBigDecimal("water_unit_price"),
                    threshold, rs.getInt("confirmable_count"), rs.getInt("flagged_count"), new ArrayList<>());
            do {
                Integer roomId = integer(rs, "room_id");
                if (roomId == null) {
                    continue;
                }
                GridRow row = rows.get(roomId);
                if (row == null) {
                    var date = rs.getTimestamp("reading_date");
                    row = new GridRow(roomId, rs.getString("room_code"), integer(rs, "floor_number"),
                            integer(rs, "contract_id"), rs.getString("full_name"), rs.getString("status"),
                            integer(rs, "reading_id"), rs.getInt("old_electric"), integer(rs, "new_electric"),
                            integer(rs, "used_electric"), rs.getInt("old_water"), integer(rs, "new_water"),
                            integer(rs, "used_water"), integer(rs, "previous_electric"), integer(rs, "previous_water"),
                            rs.getBoolean("is_verified"), integer(rs, "recorded_by_user_id"),
                            date == null ? null : date.toLocalDateTime(), new ArrayList<>());
                    rows.put(roomId, row);
                }
                Integer alertId = integer(rs, "alert_id");
                if (alertId != null) {
                    row.alerts().add(new AlertResponse(alertId, row.readingId(), roomId, row.roomCode(),
                            rs.getString("utility_type"), rs.getBigDecimal("increase_percentage"),
                            rs.getString("alert_message"), false));
                }
            } while (rs.next());
            response.rows().addAll(rows.values());
            return Optional.of(response);
        }, java.sql.Date.valueOf(day), java.sql.Date.valueOf(day), periodId);
    }

    public ConfirmAllResult confirmAll(int periodId) {
        int count = jdbc.update("UPDATE m SET is_verified = 1 FROM dbo.meter_readings m WHERE "
                + UNVERIFIED + " AND NOT " + HAS_ALERT, periodId);
        var skipped = jdbc.query("""
                SELECT m.reading_id, m.room_id, r.room_code FROM dbo.meter_readings m
                JOIN dbo.rooms r ON r.room_id = m.room_id WHERE
                """ + UNVERIFIED + " AND " + HAS_ALERT + " ORDER BY r.room_code, m.reading_id",
                (rs, n) -> new ConfirmSkipped(rs.getInt("reading_id"), rs.getInt("room_id"),
                        rs.getString("room_code"), "Còn cảnh báo bất thường chưa xử lý"), periodId);
        return new ConfirmAllResult(count, skipped);
    }

    private static Integer integer(ResultSet rs, String column) throws SQLException {
        int value = rs.getInt(column);
        return rs.wasNull() ? null : value;
    }
}

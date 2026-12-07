package com.group7.minihouse.chi.service;

import com.group7.minihouse.shared.entity.Room;
import java.time.LocalDate;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class RoomMeterReferenceService {
    public record Meter(int value, LocalDate recordedOn, String source) {}
    public record RoomMeters(Meter electric, Meter water) {}
    public enum Kind { ELECTRIC, WATER }

    private final JdbcTemplate jdbc;

    public RoomMeterReferenceService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Map<Kind, Integer> replacements(int roomId, LocalDate from, LocalDate through) {
        if (from.isAfter(through)) {
            return Map.of();
        }
        return jdbc.query("""
                SELECT meter_kind, installed_reading FROM (
                    SELECT meter_kind, installed_reading,
                           ROW_NUMBER() OVER (PARTITION BY meter_kind ORDER BY installed_on DESC, change_id DESC) AS position
                    FROM dbo.room_meter_changes
                    WHERE room_id = ? AND installed_on BETWEEN ? AND ?
                ) changes WHERE position = 1
                """, rs -> {
            var readings = new EnumMap<Kind, Integer>(Kind.class);
            while (rs.next()) {
                readings.put(Kind.valueOf(rs.getString("meter_kind")), rs.getInt("installed_reading"));
            }
            return readings;
        }, roomId, java.sql.Date.valueOf(from), java.sql.Date.valueOf(through));
    }

    public RoomMeters forRoom(Room room, LocalDate day) {
        int roomId = room.getRoomId();
        // Ngày thay công tơ không có giờ, nên ưu tiên số lắp trong ngày đó.
        var references = jdbc.query("""
                WITH room_events AS (
                    SELECT reading_date AS recorded_at, reading_id AS event_id, 'READING' AS source,
                           new_electric AS electric, new_water AS water
                    FROM dbo.meter_readings WHERE room_id = ?
                    UNION ALL
                    SELECT COALESCE(CAST(v.utility_to_date AS datetime2), i.inspected_at),
                           i.inspection_id, 'CHECKOUT', i.final_electric_meter, i.final_water_meter
                    FROM dbo.checkout_inspections i
                    JOIN dbo.checkout_requests q ON q.checkout_id = i.checkout_id
                    JOIN dbo.rental_contracts c ON c.contract_id = q.contract_id
                    LEFT JOIN dbo.deposit_refund_vouchers v ON v.checkout_id = q.checkout_id
                        AND v.status = 'REFUNDED' AND v.utility_to_date IS NOT NULL
                    WHERE c.room_id = ? AND (q.status = 'FINALIZED' OR v.refund_id IS NOT NULL)
                    UNION ALL
                    SELECT CASE WHEN CAST(created_at AS date) = checkin_date THEN created_at ELSE checkin_date END,
                           inspection_id, 'CHECKIN', initial_electric_meter, initial_water_meter
                    FROM dbo.checkin_inspections WHERE room_id = ?
                ), meter_events AS (
                    SELECT k.kind, k.value, e.recorded_at, e.event_id, e.source
                    FROM room_events e CROSS APPLY (VALUES ('ELECTRIC', e.electric), ('WATER', e.water)) k(kind, value)
                    UNION ALL
                    SELECT meter_kind, installed_reading, installed_on, change_id, 'REPLACEMENT'
                    FROM dbo.room_meter_changes WHERE room_id = ?
                ), ranked AS (
                    SELECT kind, value, CAST(recorded_at AS date) AS recorded_on, source,
                           ROW_NUMBER() OVER (PARTITION BY kind ORDER BY CAST(recorded_at AS date) DESC,
                               CASE WHEN source = 'REPLACEMENT' THEN 1 ELSE 0 END DESC,
                               recorded_at DESC, CASE source WHEN 'CHECKOUT' THEN 2 WHEN 'READING' THEN 1 ELSE 0 END DESC,
                               event_id DESC) AS position
                    FROM meter_events WHERE recorded_at < ?
                )
                SELECT kind, value, recorded_on, source FROM ranked WHERE position = 1
                """, rs -> {
            var meters = new java.util.HashMap<String, Meter>();
            while (rs.next()) {
                meters.put(rs.getString("kind"), new Meter(rs.getInt("value"),
                        rs.getDate("recorded_on").toLocalDate(), rs.getString("source")));
            }
            return meters;
        }, roomId, roomId, roomId, roomId, java.sql.Date.valueOf(day.plusDays(1)));
        return new RoomMeters(
                references.getOrDefault("ELECTRIC", initial(room.getInitialElectricMeter())),
                references.getOrDefault("WATER", initial(room.getInitialWaterMeter())));
    }

    /** Mốc đã bàn giao sau kỳ chỉ số trước. Chỉ hồ sơ nhận phòng trả trước và tất toán đã chi được chọn. */
    public RoomMeters billingHandover(Room room, LocalDate after, LocalDate through) {
        if (!after.isBefore(through)) return null;
        return jdbc.query("""
                SELECT TOP (1) electric, water, event_day, source FROM (
                    SELECT k.initial_electric_meter electric, k.initial_water_meter water,
                           k.checkin_date event_day, 'CHECKIN' source, k.inspection_id event_id
                    FROM dbo.checkin_inspections k
                    JOIN dbo.rooms r ON r.room_id = k.room_id
                    JOIN dbo.properties p ON p.property_id = r.property_id
                    JOIN dbo.rental_contracts c ON c.contract_id = k.contract_id
                    WHERE k.room_id = ? AND p.rent_billing_mode = 'ADVANCE'
                      AND c.status IN ('ACTIVE', 'EXPIRING_SOON', 'EXPIRED', 'TERMINATED')
                    UNION ALL
                    SELECT i.final_electric_meter, i.final_water_meter, v.utility_to_date, 'CHECKOUT', i.inspection_id
                    FROM dbo.deposit_refund_vouchers v
                    JOIN dbo.checkout_requests q ON q.checkout_id = v.checkout_id
                    JOIN dbo.checkout_inspections i ON i.checkout_id = q.checkout_id
                    JOIN dbo.rental_contracts c ON c.contract_id = q.contract_id
                    WHERE c.room_id = ? AND v.status = 'REFUNDED' AND v.utility_to_date IS NOT NULL
                ) handovers WHERE event_day > ? AND event_day <= ?
                ORDER BY event_day DESC, CASE source WHEN 'CHECKIN' THEN 0 ELSE 1 END, event_id DESC
                """, rs -> {
            if (!rs.next()) return null;
            LocalDate date = rs.getDate("event_day").toLocalDate();
            String source = rs.getString("source");
            return new RoomMeters(new Meter(rs.getInt("electric"), date, source),
                    new Meter(rs.getInt("water"), date, source));
        }, room.getRoomId(), room.getRoomId(), java.sql.Date.valueOf(after), java.sql.Date.valueOf(through));
    }

    private static Meter initial(Integer value) {
        return new Meter(Objects.requireNonNullElse(value, 0), null, "INITIAL");
    }
}

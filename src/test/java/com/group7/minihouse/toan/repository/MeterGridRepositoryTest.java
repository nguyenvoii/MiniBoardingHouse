package com.group7.minihouse.toan.repository;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.group7.minihouse.toan.dto.MeterDtos.GridResponse;
import java.math.BigDecimal;
import java.sql.Date;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.jdbc.core.RowMapper;

class MeterGridRepositoryTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final MeterGridRepository repository = new MeterGridRepository(jdbc);

    @Test
    void mapsAnUnenteredRoomWithItsBaselinesFromOneQuery() throws Exception {
        var result = mock(ResultSet.class);
        when(result.next()).thenReturn(true, false);
        when(result.getInt("room_id")).thenReturn(11);
        when(result.getInt("floor_number")).thenReturn(1);
        when(result.getString("room_code")).thenReturn("P101");
        when(result.getString("full_name")).thenReturn("Nguyễn Thị An");
        when(result.getInt("old_electric")).thenReturn(125);
        when(result.getInt("old_water")).thenReturn(8);
        when(result.wasNull()).thenReturn(false, false, false, true, true, true, true, true, true, true, true, true);
        var day = LocalDate.of(2026, 12, 7);
        Date sqlDate = Date.valueOf(day);
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<ResultSetExtractor<Optional<GridResponse>>>any(),
                eq(sqlDate), eq(sqlDate), eq(5))).thenAnswer(call ->
                        call.<ResultSetExtractor<Optional<GridResponse>>>getArgument(1).extractData(result));

        var row = repository.find(5, day, BigDecimal.valueOf(50)).orElseThrow().rows().get(0);
        assertEquals("Nguyễn Thị An", row.tenantName());
        assertNull(row.readingId());
        assertEquals(125, row.oldElectric());
        assertEquals(8, row.oldWater());
        assertNull(row.newElectric());
        assertNull(row.usedWater());
        assertTrue(row.alerts().isEmpty());
        verify(jdbc).query(argThat(sql -> sql.contains("last_close.new_electric") && sql.contains("installed_on BETWEEN")
                        && sql.contains("m.closing_contract_id IS NULL")),
                org.mockito.ArgumentMatchers.<ResultSetExtractor<Optional<GridResponse>>>any(), eq(sqlDate), eq(sqlDate), eq(5));
        verifyNoMoreInteractions(jdbc);
    }

    @Test
    void confirmationAlsoConfirmsRowsWithAlertsBecauseAlertsOnlyWarn() {
        when(jdbc.update(anyString(), eq(5))).thenReturn(3);

        var confirmation = repository.confirmAll(5);
        assertEquals(3, confirmation.confirmedCount());
        assertEquals(List.of(), confirmation.skipped());
        verify(jdbc).update(argThat(sql -> sql.contains("m.is_verified = 0") && !sql.contains("meter_anomaly_alerts")), eq(5));
    }
}

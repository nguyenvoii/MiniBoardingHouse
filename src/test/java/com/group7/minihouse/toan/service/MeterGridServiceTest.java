package com.group7.minihouse.toan.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.group7.minihouse.chi.service.RoomMeterReferenceService;
import com.group7.minihouse.shared.entity.*;
import com.group7.minihouse.shared.exception.BusinessException;
import com.group7.minihouse.shared.export.TableExporter;
import com.group7.minihouse.shared.security.AuthUser;
import com.group7.minihouse.toan.dto.MeterDtos.*;
import com.group7.minihouse.toan.repository.*;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;

class MeterGridServiceTest {
    private static final AuthUser READER = new AuthUser(7, "reader@example.test", "Người ghi số",
            List.of("METER_READER"), null);
    private final EntityManager em = mock(EntityManager.class);
    private final MeterReadingRepository readings = mock(MeterReadingRepository.class);
    private final MeterAdjustmentLogRepository adjustments = mock(MeterAdjustmentLogRepository.class);
    private final MeterGridRepository grid = mock(MeterGridRepository.class);
    private final PlatformTransactionManager tm = mock(PlatformTransactionManager.class);
    private final UtilityReadingPeriod period = new UtilityReadingPeriod();
    private final MeterReadingService meterService = new MeterReadingService(mock(UtilityReadingPeriodRepository.class),
            readings, mock(MeterPhotoRepository.class), adjustments,
            mock(MeterAnomalyAlertRepository.class), mock(RoomMeterReferenceService.class));
    private final MeterGridService service = new MeterGridService(meterService, grid, tm);

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(meterService, "em", em);
        Property property = new Property();
        property.setPropertyId(1);
        period.setPeriodId(5);
        period.setProperty(property);
        period.setStartDate(LocalDate.of(2026, 12, 1));
        period.setEndDate(LocalDate.of(2026, 12, 31));
        period.setIsClosed(false);
        when(em.find(UtilityReadingPeriod.class, 5, LockModeType.PESSIMISTIC_WRITE)).thenReturn(period);
        for (int id : List.of(11, 12)) {
            Room room = new Room();
            room.setRoomId(id);
            room.setRoomCode("P" + id);
            room.setProperty(property);
            room.setInitialElectricMeter(100);
            room.setInitialWaterMeter(10);
            when(em.find(Room.class, id)).thenReturn(room);
        }
        User actor = new User();
        actor.setUserId(READER.userId());
        when(em.getReference(User.class, READER.userId())).thenReturn(actor);
        when(tm.getTransaction(any())).thenAnswer(invocation -> new SimpleTransactionStatus());
        when(readings.save(any())).thenAnswer(invocation -> {
            MeterReading reading = invocation.getArgument(0);
            reading.setReadingId(50);
            return reading;
        });
    }

    @Test
    void rejectsLowIndexAndCommitsOtherRowInItsOwnTransaction() {
        var result = service.save(5, new BulkRequest(List.of(new BulkRow(11, 99, 12), new BulkRow(12, 115, 12))), READER);

        assertEquals(SaveStatus.ERROR, result.get(0).status());
        assertEquals("Chỉ số điện mới (99) nhỏ hơn chỉ số cũ (100)", result.get(0).message());
        assertEquals(SaveStatus.SAVED, result.get(1).status());
        assertEquals(12, result.get(1).roomId());
        assertEquals(15, result.get(1).usedElectric());
        assertEquals(READER.userId(), result.get(1).recordedByUserId());
        verify(tm, times(2)).getTransaction(argThat(tx ->
                tx.getPropagationBehavior() == TransactionDefinition.PROPAGATION_REQUIRES_NEW));
        verify(tm).rollback(any());
        verify(tm).commit(any());
        verify(readings).save(argThat(r -> r.getRoom().getRoomId() == 12));
    }

    @Test
    void closedPeriodAndMissingReadingAreRejectedWithoutSaving() {
        period.setIsClosed(true);
        var result = service.save(5, new BulkRequest(List.of(new BulkRow(11, 100, 12), new BulkRow(12, 110, null))), READER);
        assertEquals("Kỳ ghi số đã đóng", result.get(0).message());
        assertEquals("Cần periodId, roomId, newElectric, newWater, recordedByUserId", result.get(1).message());
        verify(readings, never()).save(any());
        assertEquals(HttpStatus.CONFLICT, assertThrows(BusinessException.class, () -> service.confirmAll(5)).getStatus());
        verifyNoInteractions(grid);
    }

    @Test
    void rejectsOverLimitBeforeStartingTransactions() {
        var tooMany = new BulkRequest(Collections.nCopies(201, new BulkRow(11, 100, 10)));
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(BusinessException.class, () -> service.save(5, tooMany, READER)).getStatus());
        verifyNoInteractions(tm, readings);
    }

    @Test
    void retryIsUnchangedAndPendingCorrectionIsAudited() {
        var first = service.save(5, new BulkRequest(List.of(new BulkRow(11, 110, 12))), READER).get(0);
        assertEquals(SaveStatus.SAVED, first.status());
        var captured = org.mockito.ArgumentCaptor.forClass(MeterReading.class);
        verify(readings).save(captured.capture());
        MeterReading stored = captured.getValue();
        when(readings.findByPeriodPeriodIdAndRoomRoomId(5, 11)).thenReturn(Optional.of(stored));

        assertEquals(SaveStatus.UNCHANGED, service.save(5,
                new BulkRequest(List.of(new BulkRow(11, 110, 12))), READER).get(0).status());
        var changed = service.save(5, new BulkRequest(List.of(new BulkRow(11, 114, 12))), READER).get(0);
        assertEquals(SaveStatus.UPDATED, changed.status());
        assertFalse(changed.verified());
        verify(adjustments).save(argThat(a -> a.getOldVal() == 110 && a.getNewVal() == 114
                && a.getAdjustedBy().getUserId().equals(READER.userId())));
        stored.setIsVerified(true);
        assertEquals(SaveStatus.ERROR, service.save(5,
                new BulkRequest(List.of(new BulkRow(11, 115, 12))), READER).get(0).status());
    }

    @Test
    void excelKeepsNumberCellsAndBlankMetersForUnenteredRooms() throws Exception {
        var date = LocalDateTime.of(2026, 12, 20, 10, 15);
        var entered = new GridRow(11, "P11", 1, 31, 41, "Nguyễn Thị An", "ACTIVE", 50, 100, 115, 15,
                10, 12, 2, null, null, true, 7, date, List.of(), true, true);
        var empty = new GridRow(12, "P12", 1, 32, 42, "Lê Bình", "ACTIVE", null, 90, null, null,
                5, null, null, null, null, false, null, null, List.of(), true, true);
        var response = new GridResponse(5, "Tháng 12/2026", false, new BigDecimal("3500"),
                new BigDecimal("15000"), new BigDecimal("50"), 0, 0, List.of(entered, empty));
        byte[] bytes = new TableExporter("").toExcel(MeterGridService.exportTable(response));
        try (var book = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            var sheet = book.getSheetAt(0);
            assertEquals("Điện tiêu thụ (kWh)", sheet.getRow(0).getCell(5).getStringCellValue());
            var row = sheet.getRow(1);
            assertEquals("Nguyễn Thị An", row.getCell(2).getStringCellValue());
            double[] numbers = {100, 115, 15, 3500, 52500, 10, 12, 2, 15000, 30000};
            for (int i = 0; i < numbers.length; i++) {
                assertEquals(CellType.NUMERIC, row.getCell(3 + i).getCellType());
                assertEquals(numbers[i], row.getCell(3 + i).getNumericCellValue());
            }
            assertEquals("Đã xác nhận", row.getCell(13).getStringCellValue());
            assertEquals("20/12/2026 10:15", row.getCell(14).getStringCellValue());
            assertEquals("P12", sheet.getRow(2).getCell(0).getStringCellValue());
            for (int col = 3; col <= 12; col++) assertEquals(CellType.BLANK, sheet.getRow(2).getCell(col).getCellType());
            assertEquals("Chưa nhập", sheet.getRow(2).getCell(13).getStringCellValue());
        }
    }
}

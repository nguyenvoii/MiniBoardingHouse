package com.group7.minihouse.phi.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.group7.minihouse.shared.entity.ContractAdjustment;
import com.group7.minihouse.shared.entity.RentalContract;
import com.group7.minihouse.shared.entity.ResidentStayHistory;
import com.group7.minihouse.shared.entity.Room;
import com.group7.minihouse.shared.entity.Tenant;
import com.group7.minihouse.shared.entity.User;
import com.group7.minihouse.shared.event.ContractEndedEvent;
import com.group7.minihouse.shared.exception.BusinessException;
import com.group7.minihouse.shared.util.DepositLedger;
import com.group7.minihouse.toan.dto.MeterDtos.MoveOutRequest;
import com.group7.minihouse.toan.dto.PaymentDtos.ReceiptRequest;
import com.group7.minihouse.toan.service.MeterReadingService;
import com.group7.minihouse.toan.service.ReceiptService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;

/** Thanh lý qua Trả phòng phải để lại dấu vết như chấm dứt sớm; thu cọc không được vượt số cọc của hợp đồng. */
class ContractEndAndDepositTest {

    private EntityManager em;
    private Query query;
    private RentalContract contract;

    @BeforeEach
    void setUp() {
        em = mock(EntityManager.class);
        query = mock(Query.class);
        when(em.createQuery(any(String.class))).thenReturn(query);
        when(query.setParameter(any(String.class), any())).thenReturn(query);
        Room room = new Room();
        room.setRoomId(7);
        room.setRoomCode("P101");
        contract = new RentalContract();
        contract.setContractId(1);
        contract.setContractCode("HD1");
        contract.setRoom(room);
        contract.setTenant(new Tenant());
        contract.setStartDate(LocalDate.of(2026, 1, 1));
        contract.setStatus("ACTIVE");
        contract.setDepositAmount(new BigDecimal("3000000"));
        when(em.find(eq(RentalContract.class), anyInt())).thenReturn(contract);
        when(em.getReference(eq(User.class), anyInt())).thenReturn(new User());
    }

    private ContractEndedEvent event(Integer electric, Integer water) {
        LocalDate end = LocalDate.of(2026, 11, 18);
        contract.setActualEndDate(end);
        return new ContractEndedEvent(1, 7, 1, end, electric, water, "Tra phong", 5);
    }

    @Test
    void traPhongThucTe_ghiActualEndDate() {
        LocalDate checkout = LocalDate.of(2026, 11, 18);
        contract.setHandoverDate(checkout.minusDays(30));

        new ContractEndService(mock(ApplicationEventPublisher.class), em)
                .end(contract, checkout, "Trả phòng", 5, null, null);

        assertEquals(checkout, contract.getActualEndDate());
    }

    @Test
    void traPhong_dongNguoiOCungVoiEndDateBangActualEnd() {
        LocalDate checkout = LocalDate.of(2026, 11, 18);
        LocalDate handover = checkout.plusDays(1);
        contract.setHandoverDate(handover);
        ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
        MeterReadingService meters = mock(MeterReadingService.class);
        var event = ArgumentCaptor.forClass(ContractEndedEvent.class);

        new ContractEndService(publisher, em).end(contract, checkout, "Trả phòng", 5, 2000, 900);
        verify(publisher).publishEvent(event.capture());
        new ContractEndListener(em, meters).onContractEnded(event.getValue());

        assertEquals(handover, contract.getActualEndDate());
        verify(query).setParameter("d", contract.getActualEndDate());
        verify(query).setParameter("room", 7);
        verify(query).executeUpdate();
        var history = ArgumentCaptor.forClass(ResidentStayHistory.class);
        verify(em).persist(history.capture());
        assertEquals(handover, history.getValue().getEndDate());
        verify(meters).recordFinalReading(7, checkout, 2000, 900, 5);
    }

    @Test
    void endingByCheckoutWritesTerminatedHistoryAndFreesResidents() {
        MeterReadingService meters = mock(MeterReadingService.class);
        when(query.getResultList()).thenReturn(List.of());
        new ContractEndListener(em, meters).onContractEnded(event(2000, 900));
        verify(em).persist(any(ContractAdjustment.class));
        verify(em).persist(any(ResidentStayHistory.class));
        verify(query).executeUpdate();
    }

    @Test
    void endingByCheckoutClosesMetersThroughTheMeterService() {
        MeterReadingService meters = mock(MeterReadingService.class);
        new ContractEndListener(em, meters).onContractEnded(event(2000, 900));
        verify(meters).recordFinalReading(7, LocalDate.of(2026, 11, 18), 2000, 900, 5);
    }

    /** F1: so cuoi khong hop le khong duoc lam hong giao dich thanh ly: dich vu tra false, listener khong nem loi. */
    @Test
    void invalidFinalMeterDoesNotBreakTheEndTransaction() {
        MeterReadingService meters = mock(MeterReadingService.class);
        when(meters.recordFinalReading(7, LocalDate.of(2026, 11, 18), 2000, 900, 5)).thenReturn(false);
        new ContractEndListener(em, meters).onContractEnded(event(2000, 900));
        verify(em).persist(any(ContractAdjustment.class)); // lich su van duoc ghi, khong ngoai le
    }

    @Test
    void skipsMetersWhenNoFinalNumbersWereRecorded() {
        MeterReadingService meters = mock(MeterReadingService.class);
        new ContractEndListener(em, meters).onContractEnded(event(null, null));
        verify(meters, never()).recordFinalReading(anyInt(), any(), anyInt(), anyInt(), anyInt());
    }

    @Test
    void depositCannotExceedContractDeposit() {
        ReceiptService receipts = mock(ReceiptService.class);
        DepositService service = new DepositService(em, receipts, mock(ActivityLogService.class));
        when(query.getSingleResult()).thenReturn(new BigDecimal("2000000"));
        assertThrows(BusinessException.class, () -> service.collect(1, new BigDecimal("1500000"), 5, "ip"));
        verify(receipts, never()).create(any());
    }

    @Test
    void depositCollectionWritesVoucherTiedToTheContract() {
        ReceiptService receipts = mock(ReceiptService.class);
        DepositService service = new DepositService(em, receipts, mock(ActivityLogService.class));
        when(query.getSingleResult()).thenReturn(new BigDecimal("2000000"));
        service.collect(1, new BigDecimal("1000000"), 5, "ip");
        verify(receipts).create(new ReceiptRequest(null, "DEPOSIT", new BigDecimal("1000000"),
                DepositLedger.note("HD1", "P101"), 1));
    }

    @Test
    void depositRejectedOnceContractIsNoLongerLive() {
        contract.setStatus("TERMINATED");
        DepositService service = new DepositService(em, mock(ReceiptService.class), mock(ActivityLogService.class));
        assertThrows(BusinessException.class, () -> service.collect(1, new BigDecimal("1000"), 5, "ip"));
    }
}

package com.group7.minihouse.chi.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.group7.minihouse.chi.dto.CheckinInspectionDTO;
import com.group7.minihouse.chi.entity.CheckinInspection;
import com.group7.minihouse.chi.repository.CheckinInspectionRepository;
import com.group7.minihouse.chi.repository.RoomRepository;
import com.group7.minihouse.shared.entity.RentalContract;
import com.group7.minihouse.shared.entity.Room;
import com.group7.minihouse.shared.entity.Tenant;
import com.group7.minihouse.shared.exception.BusinessException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import java.time.LocalDate;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class CheckinInspectionServiceTest {

    private final CheckinInspectionRepository repo = mock(CheckinInspectionRepository.class);
    private final RoomRepository rooms = mock(RoomRepository.class);
    private final EntityManager em = mock(EntityManager.class);
    private final RoomMeterReferenceService meters = mock(RoomMeterReferenceService.class);
    private final CheckinInspectionService service = new CheckinInspectionService(repo, rooms, em, meters);
    private final RentalContract contract = new RentalContract();
    private final Room room = new Room();
    private final LocalDate start = LocalDate.of(2026, 12, 10);

    @BeforeEach
    void setUp() {
        room.setRoomId(1);
        Tenant tenant = new Tenant();
        tenant.setTenantId(2);
        contract.setContractId(3);
        contract.setRoom(room);
        contract.setTenant(tenant);
        contract.setStatus("ACTIVE");
        contract.setStartDate(start);
        when(rooms.findById(1)).thenReturn(Optional.of(room));
        when(em.find(Tenant.class, 2)).thenReturn(tenant);
        when(em.find(RentalContract.class, 3)).thenReturn(contract);
    }

    @Test
    void nhanPhongTruocNgayBatDau_ném400() {
        LocalDate previous = start.plusDays(2);
        contract.setHandoverDate(previous);
        stubSave(start.minusDays(1));

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.create(request(start.minusDays(1))));

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatus());
        assertEquals("Ngày nhận phòng không được trước ngày bắt đầu hợp đồng", error.getMessage());
        assertEquals(previous, contract.getHandoverDate());
        verify(repo, never()).save(any());
    }

    @Test
    void nhanPhongHopLe_ghiNgayTrenBienBan() {
        LocalDate day = start.plusDays(1);
        stubSave(day);

        assertEquals(day, service.create(request(day)).getCheckinDate());
        assertEquals(day, contract.getHandoverDate());
    }

    @Test
    void xoaBienBanCuoi_xoaNgayBanGiaoVaLuuLaiLayNgayMoi() {
        var inspection = inspectionToDelete(start.plusDays(2));
        when(repo.findLatestCheckinDateExcluding(3, 4)).thenReturn(Optional.empty());
        stubSave(start);

        service.delete(4);
        verify(repo).delete(inspection);
        assertNull(contract.getHandoverDate());

        service.create(request(start));

        assertEquals(start, contract.getHandoverDate());
    }

    @Test
    void xoaBienBan_layNgayBanGiaoTuBienBanMoiNhatConLai() {
        var inspection = inspectionToDelete(start.plusDays(3));
        LocalDate latestRemaining = start.plusDays(1);
        when(repo.findLatestCheckinDateExcluding(3, 4)).thenReturn(Optional.of(latestRemaining));

        service.delete(4);

        verify(repo).delete(inspection);
        assertEquals(latestRemaining, contract.getHandoverDate());
    }

    private CheckinInspection inspectionToDelete(LocalDate day) {
        var inspection = new CheckinInspection();
        inspection.setInspectionId(4);
        inspection.setContract(contract);
        inspection.setCheckinDate(day);
        contract.setHandoverDate(day);
        when(repo.findById(4)).thenReturn(Optional.of(inspection));
        return inspection;
    }

    @SuppressWarnings("unchecked")
    private void stubSave(LocalDate day) {
        var initial = new RoomMeterReferenceService.Meter(0, null, "INITIAL");
        when(meters.forRoom(room, day)).thenReturn(new RoomMeterReferenceService.RoomMeters(initial, initial));
        TypedQuery<Long> count = mock(TypedQuery.class);
        when(em.createQuery(anyString(), eq(Long.class))).thenReturn(count);
        when(count.setParameter("r", 1)).thenReturn(count);
        when(count.getSingleResult()).thenReturn(1L);
        when(repo.save(any())).thenAnswer(call -> call.getArgument(0));
    }

    private static CheckinInspectionDTO.CreateRequest request(LocalDate day) {
        var request = new CheckinInspectionDTO.CreateRequest();
        request.setRoomId(1);
        request.setTenantId(2);
        request.setContractId(3);
        request.setCheckinDate(day);
        request.setInitialElectricMeter(120);
        request.setInitialWaterMeter(15);
        request.setFurnishingsCondition("Đã kiểm tra phòng và đồ đạc");
        return request;
    }
}

package com.group7.minihouse.phi.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.group7.minihouse.phi.service.ShortStayService.CreateRequest;
import com.group7.minihouse.shared.entity.RentalContract;
import com.group7.minihouse.shared.entity.Room;
import com.group7.minihouse.shared.entity.ShortStayGuest;
import com.group7.minihouse.shared.entity.Tenant;
import com.group7.minihouse.shared.exception.BusinessException;
import com.group7.minihouse.shared.security.AuthUser;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ShortStayServiceTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-07T05:00:00Z"), ZoneOffset.UTC);
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 7);
    private static final AuthUser MANAGER = new AuthUser(5, "m@example.test", "Quản lý", List.of("MANAGER"), null);
    private static final AuthUser METER = new AuthUser(6, "r@example.test", "Ghi số", List.of("METER_READER"), null);
    private static final AuthUser TENANT = new AuthUser(9, "t@example.test", "Khách", List.of("TENANT"), 10);

    @Mock EntityManager em;
    @Mock ActivityLogService audit;
    ShortStayService service;
    RentalContract contract;

    @BeforeEach
    void setUp() {
        service = new ShortStayService(em, audit, CLOCK);
        Room room = new Room();
        room.setRoomCode("P101");
        ReflectionTestUtils.setField(room, "roomId", 1);
        Tenant tenant = new Tenant();
        tenant.setFullName("Khách thuê");
        tenant.setPhoneNumber("0900000001");
        ReflectionTestUtils.setField(tenant, "tenantId", 10);
        contract = new RentalContract();
        ReflectionTestUtils.setField(contract, "contractId", 100);
        contract.setContractCode("HD100");
        contract.setRoom(room);
        contract.setTenant(tenant);
        contract.setStatus("ACTIVE");
        when(em.find(RentalContract.class, 100)).thenReturn(contract);
    }

    private static CreateRequest request(String cccd, LocalDate arrival, LocalDate departure) {
        return new CreateRequest(100, "Bạn của khách", cccd, "0911222333", arrival, departure);
    }

    @Test
    void nhanVienGhiKhachGheHopLe_luuVaGhiNhatKy() {
        var result = service.createByStaff(request("012345678901", TODAY, TODAY.plusDays(3)), MANAGER, "127.0.0.1");

        assertEquals("STAYING", result.status());
        assertEquals(3, result.nights());
        assertTrue(result.needsNotice(), "mới ghi thì chưa thông báo lưu trú");
        verify(em).persist(any(ShortStayGuest.class));
        verify(audit).log(any(), org.mockito.ArgumentMatchers.eq("CREATE_SHORT_STAY"), any(), any());
    }

    @Test
    void khachOTu30NgayTroLen_bi_chan_vaHuongSangNguoiOCung() {
        var ex = assertThrows(BusinessException.class,
                () -> service.createByStaff(request("012345678901", TODAY, TODAY.plusDays(30)), MANAGER, "ip"));
        assertTrue(ex.getMessage().contains("Người ở cùng"));
        verify(em, never()).persist(any());
    }

    @Test
    void ba_muoi_ngay_dung_la_hai_muoi_chin_dem_van_duoc() {
        assertNotNull(service.createByStaff(request("012345678901", TODAY, TODAY.plusDays(29)), MANAGER, "ip"));
    }

    @Test
    void thieuHoacSaiCccd_biTuChoi() {
        for (String bad : new String[] {null, "", "GUEST-1", "12345678", "1234567890123", "0123456789ab"}) {
            assertThrows(BusinessException.class,
                    () -> service.createByStaff(request(bad, TODAY, TODAY.plusDays(2)), MANAGER, "ip"), String.valueOf(bad));
        }
        verify(em, never()).persist(any());
    }

    @Test
    void ngayDiTruocNgayDen_biTuChoi() {
        assertThrows(BusinessException.class,
                () -> service.createByStaff(request("012345678901", TODAY, TODAY.minusDays(1)), MANAGER, "ip"));
    }

    @Test
    void nhanVienKhongPhaiThuNganQuanLy_bi403() {
        var ex = assertThrows(BusinessException.class,
                () -> service.createByStaff(request("012345678901", TODAY, TODAY.plusDays(1)), METER, "ip"));
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatus());
    }

    @Test
    void hopDongDaKetThuc_khongGhiKhachGhe() {
        contract.setStatus("TERMINATED");
        var ex = assertThrows(BusinessException.class,
                () -> service.createByStaff(request("012345678901", TODAY, TODAY.plusDays(1)), MANAGER, "ip"));
        assertEquals(HttpStatus.CONFLICT, ex.getStatus());
    }

    @Test
    void nguoiThueKhongBaoChoHopDongCuaNguoiKhac() {
        Tenant other = new Tenant();
        ReflectionTestUtils.setField(other, "tenantId", 99);
        contract.setTenant(other);
        assertThrows(BusinessException.class,
                () -> service.createByTenant(request("012345678901", TODAY, TODAY.plusDays(2)), TENANT, "ip"));
        verify(em, never()).persist(any());
    }

    @Test
    void nguoiThueKhongBaoNgayQuaKhu() {
        assertThrows(BusinessException.class,
                () -> service.createByTenant(request("012345678901", TODAY.minusDays(1), TODAY.plusDays(2)), TENANT, "ip"));
    }

    @Test
    void nguoiThueBaoBanGheChoi_luuVoiNguonTenant() {
        var result = service.createByTenant(request("012345678901", TODAY.plusDays(2), TODAY.plusDays(4)), TENANT, "ip");
        assertEquals("TENANT", result.source());
        assertEquals("UPCOMING", result.status());
    }

    @Test
    void nhacTamTruTrong3Ngay_biChan() {
        contract.setResidenceRemindedOn(TODAY.minusDays(2));
        var ex = assertThrows(BusinessException.class, () -> service.remind(100, MANAGER, "ip"));
        assertEquals(HttpStatus.CONFLICT, ex.getStatus());
    }
}

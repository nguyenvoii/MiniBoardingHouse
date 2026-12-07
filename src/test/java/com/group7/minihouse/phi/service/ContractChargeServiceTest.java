package com.group7.minihouse.phi.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.group7.minihouse.phi.repository.ContractChargeRepository;
import com.group7.minihouse.phi.service.ContractChargeService.CancelRequest;
import com.group7.minihouse.phi.service.ContractChargeService.CreateRequest;
import com.group7.minihouse.shared.entity.ContractAdjustment;
import com.group7.minihouse.shared.entity.ContractCharge;
import com.group7.minihouse.shared.entity.Property;
import com.group7.minihouse.shared.entity.RentalContract;
import com.group7.minihouse.shared.exception.BusinessException;
import com.group7.minihouse.shared.security.AuthUser;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.TypedQuery;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ContractChargeServiceTest {
    private static final int CONTRACT = 100;
    private static final int CHARGE = 90;
    private static final AuthUser MANAGER = new AuthUser(5, "staff@example.test", "Quản lý", List.of("MANAGER"), null);
    private static final AuthUser LANDLORD = new AuthUser(1, "owner@example.test", "Chủ trọ", List.of("LANDLORD"), null);
    private static final AuthUser TENANT = new AuthUser(9, "tenant@example.test", "Khách thuê", List.of("TENANT"), 10);
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-07T00:00:00Z"), ZoneOffset.UTC);

    @Mock ContractChargeRepository repo;
    @Mock EntityManager em;
    @Mock BillingService billing;
    @Mock ActivityLogService audit;
    @Mock TypedQuery<Long> checkoutQuery;
    @Mock TypedQuery<String> markersQuery;
    ContractChargeService service;
    RentalContract contract;

    @BeforeEach
    void setUp() {
        contract = ContractFixtures.completeContract();
        contract.setContractId(CONTRACT);
        contract.setStatus("ACTIVE");
        contract.getRoom().setProperty(new Property());
        when(em.find(RentalContract.class, CONTRACT)).thenReturn(contract);
        when(em.createQuery(contains("from CheckoutRequest"), eq(Long.class))).thenReturn(checkoutQuery);
        when(checkoutQuery.setParameter("contract", contract)).thenReturn(checkoutQuery);
        when(checkoutQuery.getSingleResult()).thenReturn(0L);
        service = new ContractChargeService(repo, em, billing, audit, CLOCK);
    }

    @Test
    void chuTroVaQuanLyGhiDuocKhoanTrongGioiHan() {
        when(repo.save(any(ContractCharge.class))).thenAnswer(inv -> {
            ContractCharge charge = inv.getArgument(0);
            ReflectionTestUtils.setField(charge, "chargeId", CHARGE);
            return charge;
        });
        var managerCharge = service.create(CONTRACT, request("100000000"), MANAGER, "127.0.0.1");
        var landlordCharge = service.create(CONTRACT, request("0.01"), LANDLORD, null);

        assertEquals(CHARGE, managerCharge.chargeId());
        assertEquals(ContractCharge.PENDING, managerCharge.status());
        assertEquals("Thay tay nắm cửa", managerCharge.description());
        assertEquals(new BigDecimal("100000000"), managerCharge.amount());
        assertEquals(MANAGER.userId(), managerCharge.createdBy());
        assertEquals(LocalDateTime.now(CLOCK), managerCharge.createdAt());
        assertEquals(LANDLORD.userId(), landlordCharge.createdBy());
        assertEquals(new BigDecimal("0.01"), landlordCharge.amount());
        verify(billing).addContractCharge(any(ContractCharge.class), eq(5), eq("127.0.0.1"));
        verify(audit).log(eq(5), eq("CREATE_CONTRACT_CHARGE"),
                contains("(DAMAGE): Thay tay nắm cửa — 100000000 đồng"), eq("127.0.0.1"));
    }

    @Test
    void tuChoiKhachVaSoTienNgoaiGioiHan() {
        assertEquals(HttpStatus.FORBIDDEN,
                assertThrows(BusinessException.class, () -> service.create(CONTRACT, request("100"), TENANT, null)).getStatus());
        for (String invalid : List.of("0", "-1", "100000000.01", "0.001")) {
            assertEquals(HttpStatus.BAD_REQUEST, assertThrows(BusinessException.class,
                    () -> service.create(CONTRACT, request(invalid), MANAGER, null)).getStatus());
        }
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(BusinessException.class,
                () -> service.create(CONTRACT, new CreateRequest("DAMAGE", "ab", BigDecimal.ONE, null), MANAGER, null))
                .getStatus());
        verify(repo, never()).save(any());
    }

    @Test
    void tuChoiHopDongChuaChiemPhongHoacDaQuyetToan() {
        contract.setStatus("DRAFT");
        assertEquals(HttpStatus.CONFLICT, assertThrows(BusinessException.class,
                () -> service.create(CONTRACT, request("100"), MANAGER, null)).getStatus());
        contract.setStatus("ACTIVE");
        when(checkoutQuery.getSingleResult()).thenReturn(1L);
        assertEquals(HttpStatus.CONFLICT, assertThrows(BusinessException.class,
                () -> service.create(CONTRACT, request("100"), MANAGER, null)).getStatus());
        verify(repo, never()).save(any());
    }

    @Test
    void tuChoiHopDongDaChamDutDuChuaHoanCoc() {
        contract.setStatus("TERMINATED");

        var error = assertThrows(BusinessException.class,
                () -> service.create(CONTRACT, request("100"), MANAGER, null));

        assertEquals(HttpStatus.CONFLICT, error.getStatus());
        assertEquals("Hợp đồng đã chấm dứt: ghi bồi thường trong quyết toán trả phòng", error.getMessage());
        verify(repo, never()).save(any());
    }

    @Test
    void huyKhoanChoVaLuuNguoiHuy() {
        var charge = pendingCharge();
        when(repo.findByChargeIdAndContractContractId(CHARGE, CONTRACT)).thenReturn(Optional.of(charge));
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(BusinessException.class,
                () -> service.cancel(CONTRACT, CHARGE, new CancelRequest("ngắn"), MANAGER, null)).getStatus());
        var reason = new CancelRequest("Hai bên đã thống nhất bỏ khoản này");
        var cancelled = service.cancel(CONTRACT, CHARGE, reason, MANAGER, null);

        assertEquals(ContractCharge.CANCELLED, cancelled.status());
        assertEquals(MANAGER.userId(), cancelled.cancelledBy());
        assertEquals(reason.reason(), cancelled.cancelReason());
        assertEquals(LocalDateTime.now(CLOCK), cancelled.cancelledAt());
        assertEquals(HttpStatus.CONFLICT, assertThrows(BusinessException.class,
                () -> service.cancel(CONTRACT, CHARGE, reason, MANAGER, null)).getStatus());
        verify(em, org.mockito.Mockito.times(2)).lock(contract.getRoom().getProperty(), LockModeType.PESSIMISTIC_WRITE);
        verify(billing, never()).removeContractCharge(any());
    }

    @Test
    void huyKhoanDaVaoKy_goDongVaGhiLyDoSauKhiKhoaKhuTro() {
        var charge = pendingCharge();
        charge.setStatus(ContractCharge.BILLED);
        when(repo.findByChargeIdAndContractContractId(CHARGE, CONTRACT)).thenReturn(Optional.of(charge));
        var reason = new CancelRequest("Đã thống nhất với khách sau khi kiểm tra");

        var cancelled = service.cancel(CONTRACT, CHARGE, reason, MANAGER, "127.0.0.1");

        assertEquals(ContractCharge.CANCELLED, cancelled.status());
        assertEquals(MANAGER.userId(), cancelled.cancelledBy());
        assertEquals(reason.reason(), cancelled.cancelReason());
        assertEquals(LocalDateTime.now(CLOCK), cancelled.cancelledAt());
        var order = inOrder(em, billing, audit);
        order.verify(em).lock(contract.getRoom().getProperty(), LockModeType.PESSIMISTIC_WRITE);
        order.verify(billing).removeContractCharge(charge);
        order.verify(audit).log(eq(5), eq("CANCEL_CONTRACT_CHARGE"), contains(reason.reason()), eq("127.0.0.1"));
    }

    @Test
    void quyetToanGhiDauMotLanVaLoaiKhoanKhoiSoCho() {
        var charge = pendingCharge();
        var marker = ArgumentCaptor.forClass(ContractAdjustment.class);
        when(repo.findByContractContractIdInAndStatusOrderByChargeId(List.of(CONTRACT), ContractCharge.PENDING))
                .thenAnswer(inv -> ContractCharge.PENDING.equals(charge.getStatus()) ? List.of(charge) : List.of());
        when(em.createQuery(contains("select a.newValue"), eq(String.class))).thenReturn(markersQuery);
        when(markersQuery.setParameter("contract", CONTRACT)).thenReturn(markersQuery);
        when(markersQuery.setParameter("type", "CHARGE_SETTLED")).thenReturn(markersQuery);

        assertEquals(charge.getAmount(), service.unbilledTotal(CONTRACT));
        service.settleUnbilledCharges(CONTRACT);
        service.settleUnbilledCharges(CONTRACT);

        verify(em).persist(marker.capture());
        assertEquals(ContractCharge.BILLED, charge.getStatus());
        assertEquals("CHARGE_SETTLED", marker.getValue().getAdjustmentType());
        assertEquals(Integer.toString(CHARGE), marker.getValue().getOldValue());
        assertEquals(contract, marker.getValue().getContract());
        assertEquals(BigDecimal.ZERO, service.unbilledTotal(CONTRACT));
        when(markersQuery.getResultList()).thenReturn(List.of(marker.getValue().getNewValue()));
        assertEquals(charge.getAmount(), service.settledTotal(CONTRACT));
    }

    private ContractCharge pendingCharge() {
        var charge = new ContractCharge();
        ReflectionTestUtils.setField(charge, "chargeId", CHARGE);
        charge.setContract(contract);
        charge.setAmount(new BigDecimal("125000"));
        charge.setType("DAMAGE");
        return charge;
    }

    private static CreateRequest request(String amount) {
        return new CreateRequest("DAMAGE", "  Thay tay nắm cửa  ", new BigDecimal(amount), "Khách đã xác nhận");
    }
}

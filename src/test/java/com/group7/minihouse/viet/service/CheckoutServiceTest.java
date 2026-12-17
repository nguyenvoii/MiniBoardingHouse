package com.group7.minihouse.viet.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.group7.minihouse.phi.service.BillingService;
import com.group7.minihouse.phi.service.ContractChargeService;
import com.group7.minihouse.phi.service.ContractEndService;
import com.group7.minihouse.phi.service.ContractPricing;
import com.group7.minihouse.phi.repository.ContractAddendumRepository;
import com.group7.minihouse.chi.entity.CheckinInspection;
import com.group7.minihouse.shared.entity.CheckoutInspection;
import com.group7.minihouse.shared.entity.CheckoutRequest;
import com.group7.minihouse.shared.entity.ContractAdjustment;
import com.group7.minihouse.shared.entity.DepositRefundVoucher;
import com.group7.minihouse.shared.entity.Invoice;
import com.group7.minihouse.shared.entity.MeterReading;
import com.group7.minihouse.shared.entity.Property;
import com.group7.minihouse.shared.entity.RentalContract;
import com.group7.minihouse.shared.entity.RentBillingMode;
import com.group7.minihouse.shared.entity.Room;
import com.group7.minihouse.shared.entity.Tenant;
import com.group7.minihouse.shared.entity.ServiceRatePlan;
import com.group7.minihouse.shared.entity.User;
import com.group7.minihouse.shared.entity.UtilityReadingPeriod;
import com.group7.minihouse.shared.event.ContractEndedEvent;
import com.group7.minihouse.shared.exception.BusinessException;
import com.group7.minihouse.toan.service.MeterReadingService;
import com.group7.minihouse.viet.dto.CheckoutDtos.CreateCheckoutRequest;
import com.group7.minihouse.viet.dto.CheckoutDtos.InspectionRequest;
import com.group7.minihouse.viet.dto.CheckoutDtos.DamageItem;
import com.group7.minihouse.viet.dto.CheckoutDtos.InspectionResponse;
import com.group7.minihouse.viet.dto.CheckoutDtos.RefundVoucherResponse;
import com.group7.minihouse.viet.repository.CheckoutInspectionRepository;
import com.group7.minihouse.viet.repository.CheckoutRequestRepository;
import com.group7.minihouse.viet.repository.DepositRefundVoucherRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.Query;
import jakarta.persistence.TypedQuery;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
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
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

/** Tra phong: F1 (so cuoi < ky truoc), F2 (EXPIRED), F6 (ghi so cuoi), F8, M3, duong ket thuc dung chung (Mockito). */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CheckoutServiceTest {

    @Mock CheckoutRequestRepository checkoutRepo;
    @Mock CheckoutInspectionRepository inspectionRepo;
    @Mock DepositRefundVoucherRepository voucherRepo;
    @Mock TenantRoomResolver resolver;
    @Mock ActorResolver actorResolver;
    @Mock DebtService debtService;
    @Mock BillingService billingService;
    @Mock ContractChargeService chargeService;
    @Mock MeterReadingService meterService;
    @Mock ApplicationEventPublisher publisher;
    @Mock EntityManager em;
    @Mock Query query;
    @Mock Query ledger;
    @Mock TypedQuery<Invoice> invoiceQuery;
    @Mock TypedQuery<RentBillingMode> modeQuery;
    @Mock TypedQuery<BigDecimal> rentQuery;
    @Mock TypedQuery<CheckinInspection> checkinQuery;
    @Mock ContractAddendumRepository addenda;

    CheckoutService service;
    RentalContract contract;
    Room room;
    CheckoutRequest request;
    User actor;

    @BeforeEach
    void setUp() {
        service = new CheckoutService(checkoutRepo, inspectionRepo, voucherRepo, resolver, actorResolver, debtService,
                new ContractEndService(publisher, em), meterService, billingService, chargeService,
                new ContractPricing(addenda));
        ReflectionTestUtils.setField(service, "em", em);
        room = new Room();
        room.setRoomId(7);
        room.setRoomCode("P101");
        room.setStatus("RENTED");
        room.setProperty(new Property());
        contract = new RentalContract();
        contract.setContractId(1);
        contract.setContractCode("HD1");
        contract.setRoom(room);
        Tenant t = new Tenant();
        t.setTenantId(3);
        t.setFullName("An");
        contract.setTenant(t);
        contract.setDepositAmount(new BigDecimal("3000000"));
        contract.setStatus("ACTIVE");
        contract.setStartDate(LocalDate.now().minusMonths(6));
        request = new CheckoutRequest();
        request.setCheckoutId(50);
        request.setContract(contract);
        request.setStatus("INSPECTING");
        request.setExpectedCheckoutDate(LocalDate.now());
        actor = new User();
        actor.setUserId(5);
        when(em.find(RentalContract.class, 1)).thenReturn(contract);
        when(checkoutRepo.findById(50)).thenReturn(Optional.of(request));
        when(checkoutRepo.save(any(CheckoutRequest.class))).thenAnswer(i -> i.getArgument(0));
        when(inspectionRepo.save(any(CheckoutInspection.class))).thenAnswer(i -> i.getArgument(0));
        when(actorResolver.require(5)).thenReturn(actor);
        when(voucherRepo.findByCheckout_CheckoutId(50)).thenReturn(Optional.empty());
        when(inspectionRepo.findByCheckout_CheckoutId(50)).thenReturn(Optional.empty());
        when(em.createQuery(anyString())).thenReturn(query);
        when(query.setParameter(anyString(), any())).thenReturn(query);
        when(query.getSingleResult()).thenReturn(0L);
        when(query.getResultList()).thenReturn(List.of());
        when(em.createQuery(anyString(), eq(Invoice.class))).thenReturn(invoiceQuery);
        when(invoiceQuery.setParameter(anyString(), any())).thenReturn(invoiceQuery);
        when(invoiceQuery.setLockMode(LockModeType.PESSIMISTIC_WRITE)).thenReturn(invoiceQuery);
        when(invoiceQuery.getResultList()).thenReturn(List.of());
        when(em.createQuery(anyString(), eq(RentBillingMode.class))).thenReturn(modeQuery);
        when(modeQuery.setParameter(anyString(), any())).thenReturn(modeQuery);
        when(modeQuery.setMaxResults(1)).thenReturn(modeQuery);
        when(modeQuery.getResultList()).thenReturn(List.of());
        when(billingService.unbilledRepairTotal(1)).thenReturn(BigDecimal.ZERO);
        when(billingService.settledRepairTotal(1)).thenReturn(BigDecimal.ZERO);
        when(chargeService.unbilledTotal(1)).thenReturn(BigDecimal.ZERO);
        when(chargeService.settledTotal(1)).thenReturn(BigDecimal.ZERO);
    }

    @Test
    void advanceRefunds4450161AndUsesOnlyMetersSinceNovemberClose() {
        advanceExample(14);
        var result = service.settlement(50);
        money("1645161", result.unusedRentCredit());
        money("105000", result.finalElectricAmount());
        money("90000", result.finalWaterAmount());
        money("4450161", result.refundable());
        money("0", result.tenantMustPay());
        assertEquals(List.of("Hoàn tiền phòng 17 ngày chưa ở", "Điện (từ 30/11 đến 14/12)",
                "Nước (từ 30/11 đến 14/12)"), result.items().stream().map(i -> i.label()).toList());
    }

    @Test
    void advanceCanDisableRentCredit() {
        advanceExample(14);
        room.getProperty().setRefundUnusedRent(false);
        var result = service.settlement(50);
        money("0", result.unusedRentCredit());
        money("2805000", result.refundable());
    }

    @Test
    void advanceLastDayHasNoRentCredit() {
        advanceExample(31);
        var result = service.settlement(50);
        money("0", result.unusedRentCredit());
        money("2805000", result.refundable());
    }

    @Test
    void advanceCheckoutInFirstMonthUsesCheckinAndAlreadyProratedRent() {
        advanceExample(14);
        contract.setStartDate(LocalDate.of(2026, 12, 10));
        when(rentQuery.getSingleResult()).thenReturn(new BigDecimal("2129032"));
        var checkin = new CheckinInspection();
        checkin.setInitialElectricMeter(160);
        checkin.setInitialWaterMeter(14);
        checkin.setCheckinDate(contract.getStartDate());
        when(em.createQuery(anyString(), eq(CheckinInspection.class))).thenReturn(checkinQuery);
        when(checkinQuery.setParameter("c", 1)).thenReturn(checkinQuery);
        when(checkinQuery.setMaxResults(1)).thenReturn(checkinQuery);
        when(checkinQuery.getResultList()).thenReturn(List.of(checkin));
        var result = service.settlement(50);
        money("1645161", result.unusedRentCredit());
        money("4450161", result.refundable());
        assertEquals(LocalDate.of(2026, 12, 10), result.utilityFromDate());
        verify(billingService, never()).billedRoomMeter(any(), any());
    }

    @Test
    void advanceInspectionNeverWritesFinalMetersIntoTheMonthlyReading() {
        advanceExample(14);
        var inspection = service.recordInspection(50, new InspectionRequest(190, 20, List.of(), null), 5);
        assertEquals(false, inspection.meterRecorded());
        verify(meterService, never()).recordFinalReading(anyInt(), any(), anyInt(), anyInt(), anyInt());
    }

    @Test
    void advanceRentCreditOffsetsUnpaidDecemberInvoiceOnce() {
        advanceExample(14);
        var invoice = new Invoice();
        invoice.setInvoiceId(20);
        invoice.setInvoiceCode("DEC");
        ReflectionTestUtils.setField(invoice, "remainingAmount", new BigDecimal("3270000"));
        when(invoiceQuery.getResultList()).thenReturn(List.of(invoice));
        var result = service.settlement(50);
        money("3270000", result.deductedDebt());
        money("1180161", result.refundable());
        money("0", result.tenantMustPay());
    }

    @Test
    void advanceRejectsMissingFinalIndexAndMissingBilledBaseline() {
        var inspection = advanceExample(14);
        inspection.setFinalWaterMeter(null);
        assertTrue(assertThrows(BusinessException.class, () -> service.settlement(50)).getMessage()
                .contains("Thiếu chỉ số điện/nước cuối"));
        inspection.setFinalWaterMeter(20);
        when(billingService.billedRoomMeter(contract, YearMonth.of(2026, 11))).thenReturn(null);
        assertTrue(assertThrows(BusinessException.class, () -> service.settlement(50)).getMessage()
                .contains("Thiếu mốc chỉ số điện/nước tháng 2026-11"));
    }

    @Test
    void advanceStoresAmountsAtPayoutAndDoesNotRecordFinalMetersForBillingAgain() {
        advanceExample(14);
        var voucher = new DepositRefundVoucher();
        voucher.setRefundId(9);
        voucher.setCheckout(request);
        voucher.setStatus("PENDING");
        when(voucherRepo.findById(9)).thenReturn(Optional.of(voucher));
        when(voucherRepo.findByCheckout_CheckoutId(50)).thenReturn(Optional.of(voucher));
        when(voucherRepo.save(voucher)).thenReturn(voucher);
        money("4450161", service.payRefund(9).actualRefundAmount());
        room.getProperty().setRefundUnusedRent(false);
        room.getProperty().setRentBillingMode(RentBillingMode.ARREARS);
        money("4450161", service.settlement(50).refundable());
        money("1645161", service.settlement(50).unusedRentCredit());
        service.finalizeCheckout(50, 5);
        ArgumentCaptor<ContractEndedEvent> ev = ArgumentCaptor.forClass(ContractEndedEvent.class);
        verify(publisher).publishEvent(ev.capture());
        assertEquals(null, ev.getValue().finalElectric());
        assertEquals(LocalDate.of(2026, 12, 14), request.getActualCheckoutDate());
        assertThrows(BusinessException.class, () -> service.payRefund(9));
    }

    private CheckoutInspection advanceExample(int day) {
        room.getProperty().setRentBillingMode(RentBillingMode.ADVANCE);
        contract.setStartDate(LocalDate.of(2026, 11, 10));
        contract.setMonthlyRentPrice(new BigDecimal("3000000"));
        request.setExpectedCheckoutDate(LocalDate.of(2026, 12, day));
        request.setActualCheckoutDate(request.getExpectedCheckoutDate());
        when(modeQuery.getResultList()).thenReturn(List.of(RentBillingMode.ADVANCE));
        when(query.getSingleResult()).thenReturn(1L);
        when(em.createQuery(org.mockito.ArgumentMatchers.startsWith("select coalesce(sum(v.amount)"))).thenReturn(ledger);
        when(ledger.setParameter(anyString(), any())).thenReturn(ledger);
        when(ledger.getSingleResult()).thenReturn(new BigDecimal("3000000"));
        when(em.createQuery(anyString(), eq(BigDecimal.class))).thenReturn(rentQuery);
        when(rentQuery.setParameter(anyString(), any())).thenReturn(rentQuery);
        when(rentQuery.getSingleResult()).thenReturn(new BigDecimal("3000000"));
        var pricing = new BillingService(null, null, null, null, null, null, new ContractPricing(addenda), null);
        when(billingService.rentThrough(eq(contract), any(), any())).thenAnswer(call ->
                pricing.rentThrough(contract, call.getArgument(1), call.getArgument(2)));
        var meter = new MeterReading();
        var meterPeriod = new UtilityReadingPeriod();
        meterPeriod.setEndDate(LocalDate.of(2026, 11, 30));
        meter.setPeriod(meterPeriod);
        meter.setNewElectric(160);
        meter.setNewWater(14);
        when(billingService.billedRoomMeter(contract, YearMonth.of(2026, 11))).thenReturn(meter);
        var plan = new ServiceRatePlan();
        plan.setElectricUnitPrice(new BigDecimal("3500"));
        plan.setWaterUnitPrice(new BigDecimal("15000"));
        when(billingService.ratePlan(YearMonth.of(2026, 12))).thenReturn(plan);
        var inspection = new CheckoutInspection();
        inspection.setCheckout(request);
        inspection.setFinalElectricMeter(190);
        inspection.setFinalWaterMeter(20);
        inspection.setInspectedBy(actor);
        when(inspectionRepo.findByCheckout_CheckoutId(50)).thenReturn(Optional.of(inspection));
        return inspection;
    }

    private static void money(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual));
    }

    // ---- F2: hop dong EXPIRED van tra phong duoc

    @Test
    void expiredContractCanRequestCheckout() {
        contract.setStatus("EXPIRED");
        var r = service.create(new CreateCheckoutRequest(1, LocalDate.now()), null);
        assertEquals("PENDING", r.status());
        assertEquals("EXPIRED", contract.getStatus());
    }

    @Test
    void terminatedContractCannotRequestCheckout() {
        contract.setStatus("TERMINATED");
        assertThrows(BusinessException.class, () -> service.create(new CreateCheckoutRequest(1, LocalDate.now()), null));
    }

    // ---- F1: so cuoi < so ky truoc bi chan ngay luc lap bien ban, truoc khi co phieu hoan coc

    @Test
    void finalMeterBelowPreviousPeriodIsRejectedAtInspection() {
        doThrow(new BusinessException("Chỉ số điện cuối (90) nhỏ hơn chỉ số kỳ trước (100)"))
                .when(meterService).validateFinalReading(eq(7), any(LocalDate.class), eq(90), eq(20));
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.recordInspection(50, new InspectionRequest(90, 20, List.of(), null), 5));
        assertTrue(ex.getMessage().contains("nhỏ hơn"));
        verify(inspectionRepo, never()).save(any());
        verify(meterService, never()).recordFinalReading(anyInt(), any(), anyInt(), anyInt(), anyInt());
    }

    // ---- F6: so cuoi duoc ghi thanh so doc ngay khi lap bien ban

    @Test
    void rejectsDamageAmountThatWouldBeRoundedWhenStored() {
        var damages = List.of(new DamageItem("Ổ khóa", new BigDecimal("100.001")));
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.recordInspection(50, new InspectionRequest(120, 30, damages, null), 5));
        assertTrue(ex.getMessage().contains("2 chữ số thập phân"));
        verify(inspectionRepo, never()).save(any());
    }

    @Test
    void inspectionRecordsFinalMetersAsReadingRightAway() {
        when(meterService.recordFinalReading(eq(7), any(LocalDate.class), eq(120), eq(30), eq(5))).thenReturn(true);
        InspectionResponse r = service.recordInspection(50, new InspectionRequest(120, 30, List.of(), null), 5);
        assertTrue(r.meterRecorded());
        verify(meterService).validateFinalReading(eq(7), any(LocalDate.class), eq(120), eq(30));
    }

    @Test
    void inspectionStillSavesWhenNoReadingPeriodIsOpen() {
        when(meterService.recordFinalReading(anyInt(), any(), anyInt(), anyInt(), anyInt())).thenReturn(false);
        InspectionResponse r = service.recordInspection(50, new InspectionRequest(120, 30, List.of(), null), 5);
        assertEquals(false, r.meterRecorded());
        verify(inspectionRepo).save(any(CheckoutInspection.class));
    }

    @Test
    void checkoutNeedsOnlyMeteredUtilityReadings() {
        contract.setWaterMode("FIXED_ROOM");
        when(meterService.finalReadingBase(eq(7), any(LocalDate.class))).thenReturn(new int[] {100, 40});
        InspectionResponse r = service.recordInspection(50, new InspectionRequest(120, null, List.of(), null), 5);
        assertEquals(40, r.finalWaterMeter()); // phòng không dùng công tơ nước: lấy mốc gần nhất, không đòi nhập
        verify(meterService).validateFinalReading(eq(7), any(LocalDate.class), eq(120), eq(40));
    }

    @Test
    void meteredUtilityStillRequiresItsFinalReading() {
        contract.setWaterMode("FIXED_ROOM");
        assertTrue(assertThrows(BusinessException.class,
                () -> service.recordInspection(50, new InspectionRequest(null, null, List.of(), null), 5))
                .getMessage().contains("Thiếu chỉ số điện/nước cuối"));
        contract.setWaterMode("BY_METER");
        assertTrue(assertThrows(BusinessException.class,
                () -> service.recordInspection(50, new InspectionRequest(120, null, List.of(), null), 5))
                .getMessage().contains("Thiếu chỉ số điện/nước cuối"));
    }

    @Test
    void advanceSettlementSkipsUtilityForNonMeteredModes() {
        var inspection = advanceExample(14);
        contract.setElectricMode("SHARED");
        contract.setWaterMode("PER_PERSON");
        inspection.setFinalElectricMeter(0);
        inspection.setFinalWaterMeter(0);
        when(billingService.billedRoomMeter(contract, YearMonth.of(2026, 11))).thenReturn(null); // không cần mốc chỉ số
        var result = service.settlement(50);
        money("0", result.finalElectricAmount());
        money("0", result.finalWaterAmount());
        verify(billingService, never()).ratePlan(any());
    }

    @Test
    void advanceSettlementOnlyChargesTheMeteredUtility() {
        advanceExample(14);
        contract.setWaterMode("FIXED_ROOM"); // điện vẫn theo công tơ: 30 số x 3.500
        var result = service.settlement(50);
        money("105000", result.finalElectricAmount());
        money("0", result.finalWaterAmount());
    }

    // ---- duong ket thuc dung chung + F8

    private DepositRefundVoucher refundedVoucher() {
        DepositRefundVoucher v = new DepositRefundVoucher();
        v.setRefundId(9);
        v.setCheckout(request);
        v.setOriginalDepositAmount(new BigDecimal("1000000"));
        v.setDeductedDebtAmount(BigDecimal.ZERO);
        v.setDeductedDamageAmount(new BigDecimal("1000000"));
        v.setActualRefundAmount(BigDecimal.ZERO);
        v.setStatus("REFUNDED");
        when(voucherRepo.findByCheckout_CheckoutId(50)).thenReturn(Optional.of(v));
        return v;
    }

    @Test
    void finalizeEndsContractThroughTheSharedEndPath() {
        refundedVoucher();
        CheckoutInspection ins = new CheckoutInspection();
        ins.setCheckout(request);
        ins.setFinalElectricMeter(120);
        ins.setFinalWaterMeter(30);
        ins.setDamageCompensationAmount(new BigDecimal("1000000"));
        ins.setInspectedBy(actor);
        when(inspectionRepo.findByCheckout_CheckoutId(50)).thenReturn(Optional.of(ins));
        service.finalizeCheckout(50, 5);
        assertEquals("TERMINATED", contract.getStatus());
        assertEquals("VACANT", room.getStatus());
        assertEquals("FINALIZED", request.getStatus());
        assertEquals(request.getExpectedCheckoutDate(), contract.getActualEndDate());
        ArgumentCaptor<ContractEndedEvent> ev = ArgumentCaptor.forClass(ContractEndedEvent.class);
        verify(publisher).publishEvent(ev.capture());
        assertEquals(120, ev.getValue().finalElectric());
        assertEquals(7, ev.getValue().roomId());
        assertEquals("ACTIVE", ev.getValue().previousStatus());
    }

    @Test
    void finalizeOfExpiredContractKeepsTheExpiredAsPreviousStatus() {
        contract.setStatus("EXPIRED");
        refundedVoucher();
        service.finalizeCheckout(50, 5);
        ArgumentCaptor<ContractEndedEvent> ev = ArgumentCaptor.forClass(ContractEndedEvent.class);
        verify(publisher).publishEvent(ev.capture());
        assertEquals("EXPIRED", ev.getValue().previousStatus());
        assertEquals("TERMINATED", contract.getStatus());
    }

    /** F8: boi thuong vuot coc khong con bien mat, duoc ghi vao lich su hop dong. */
    @Test
    void finalizeRecordsShortfallWhenDamageExceedsDeposit() {
        refundedVoucher();
        CheckoutInspection ins = new CheckoutInspection();
        ins.setCheckout(request);
        ins.setDamageCompensationAmount(new BigDecimal("2500000")); // coc chi 1.000.000 -> thieu 1.500.000
        ins.setInspectedBy(actor);
        when(inspectionRepo.findByCheckout_CheckoutId(50)).thenReturn(Optional.of(ins));
        service.finalizeCheckout(50, 5);
        ArgumentCaptor<Object> persisted = ArgumentCaptor.forClass(Object.class);
        verify(em).persist(persisted.capture());
        ContractAdjustment a = (ContractAdjustment) persisted.getValue();
        assertEquals("DEPOSIT_SHORTFALL", a.getAdjustmentType());
        assertTrue(a.getNewValue().contains("1500000"), a.getNewValue());
    }

    @Test
    void finalizeWritesNoShortfallRecordWhenDepositCoversEverything() {
        DepositRefundVoucher v = refundedVoucher();
        v.setDeductedDamageAmount(BigDecimal.ZERO);
        service.finalizeCheckout(50, 5);
        verify(em, never()).persist(any());
    }

    @Test
    void finalizeNeedsRefundedVoucher() {
        DepositRefundVoucher v = refundedVoucher();
        v.setStatus("PENDING");
        assertThrows(BusinessException.class, () -> service.finalizeCheckout(50, 5));
        verify(publisher, never()).publishEvent(any());
    }

    // ---- M3: phieu duoc tinh lai theo so lieu hien tai luc hoan tien

    @Test
    void quyetToan_giamTruMotLanChuaLenHoaDon_khongBaoGioLamTienHoanVuotCoc() {
        // Khoản DISCOUNT 500.000 đang chờ, không có đền bù nào: tiền hoàn tối đa bằng cọc đã thu
        when(billingService.unbilledRepairTotal(1)).thenReturn(BigDecimal.ZERO);
        when(chargeService.unbilledTotal(1)).thenReturn(new BigDecimal("-500000"));
        when(em.createQuery(org.mockito.ArgumentMatchers.startsWith("select coalesce(sum(v.amount)"))).thenReturn(ledger);
        when(ledger.setParameter(anyString(), any())).thenReturn(ledger);
        when(ledger.getSingleResult()).thenReturn(new BigDecimal("1000000"));
        when(invoiceQuery.getResultList()).thenReturn(List.of());

        var result = service.settlement(50);

        assertEquals(0, BigDecimal.ZERO.compareTo(result.deductedDamage()), "không có khoản trừ cọc âm");
        assertEquals(0, new BigDecimal("1000000").compareTo(result.refundable()), "hoàn tối đa bằng cọc đã thu");
        assertEquals(0, BigDecimal.ZERO.compareTo(result.tenantMustPay()));
    }

    @Test
    void quyetToan_giamTruBuVaoCongNo_khongThanhTienMat() {
        // Cọc 1.000.000, hóa đơn chưa trả 500.000, giảm trừ chờ 500.000: khách được hoàn đủ 1.000.000 (giảm trừ bù nợ)
        when(billingService.unbilledRepairTotal(1)).thenReturn(BigDecimal.ZERO);
        when(chargeService.unbilledTotal(1)).thenReturn(new BigDecimal("-500000"));
        when(em.createQuery(org.mockito.ArgumentMatchers.startsWith("select coalesce(sum(v.amount)"))).thenReturn(ledger);
        when(ledger.setParameter(anyString(), any())).thenReturn(ledger);
        when(ledger.getSingleResult()).thenReturn(new BigDecimal("1000000"));
        var invoice = new Invoice();
        invoice.setInvoiceId(20);
        invoice.setInvoiceCode("HD20");
        ReflectionTestUtils.setField(invoice, "remainingAmount", new BigDecimal("500000"));
        when(invoiceQuery.getResultList()).thenReturn(List.of(invoice));

        var result = service.settlement(50);

        assertEquals(0, new BigDecimal("500000").compareTo(result.deductedDebt()));
        assertEquals(0, new BigDecimal("-500000").compareTo(result.deductedDamage()));
        assertEquals(0, new BigDecimal("1000000").compareTo(result.refundable()));
        assertEquals(0, BigDecimal.ZERO.compareTo(result.tenantMustPay()));
    }

    @Test
    void quyetToan_giamTruLonHonCongNoVaCocKhongDu_chiBuDuocPhanNo() {
        // Cọc 600.000, nợ 800.000, giảm trừ 500.000: nợ còn 300.000, cọc trả hết nợ, hoàn 300.000
        when(billingService.unbilledRepairTotal(1)).thenReturn(BigDecimal.ZERO);
        when(chargeService.unbilledTotal(1)).thenReturn(new BigDecimal("-500000"));
        when(em.createQuery(org.mockito.ArgumentMatchers.startsWith("select coalesce(sum(v.amount)"))).thenReturn(ledger);
        when(ledger.setParameter(anyString(), any())).thenReturn(ledger);
        when(ledger.getSingleResult()).thenReturn(new BigDecimal("600000"));
        var invoice = new Invoice();
        invoice.setInvoiceId(20);
        invoice.setInvoiceCode("HD20");
        ReflectionTestUtils.setField(invoice, "remainingAmount", new BigDecimal("800000"));
        when(invoiceQuery.getResultList()).thenReturn(List.of(invoice));

        var result = service.settlement(50);

        assertEquals(0, new BigDecimal("300000").compareTo(result.refundable()));
        assertEquals(0, BigDecimal.ZERO.compareTo(result.tenantMustPay()));
        assertTrue(result.refundable().compareTo(new BigDecimal("600000")) <= 0, "không bao giờ hoàn vượt cọc đã thu");
    }

    @Test
    void quyetToan_gomKhoanSuaChuaChuaLenHoaDon_vaoDamage() {
        var repair = new BigDecimal("400000");
        var inspection = new CheckoutInspection();
        inspection.setDamageCompensationAmount(new BigDecimal("300000"));
        when(inspectionRepo.findByCheckout_CheckoutId(50)).thenReturn(Optional.of(inspection));
        when(billingService.unbilledRepairTotal(1)).thenReturn(repair);
        when(query.getSingleResult()).thenReturn(1L); // tháng cuối đã có hóa đơn
        when(em.createQuery(org.mockito.ArgumentMatchers.startsWith("select coalesce(sum(v.amount)"))).thenReturn(ledger);
        when(ledger.setParameter(anyString(), any())).thenReturn(ledger);
        when(ledger.getSingleResult()).thenReturn(new BigDecimal("1000000"));
        var invoice = new Invoice();
        invoice.setInvoiceId(20);
        invoice.setInvoiceCode("HD20");
        ReflectionTestUtils.setField(invoice, "remainingAmount", new BigDecimal("500000"));
        when(invoiceQuery.getResultList()).thenReturn(List.of(invoice));

        var result = service.settlement(50);

        assertEquals(new BigDecimal("700000"), result.damageTotal());
        assertEquals(new BigDecimal("500000"), result.deductedDebt());
        assertEquals(new BigDecimal("500000"), result.deductedDamage());
        assertEquals(new BigDecimal("200000"), result.tenantMustPay());
        assertEquals(1, result.unpaidInvoices().size());
        assertEquals("Sửa chữa chưa lên hóa đơn", result.items().get(1).label());
        assertEquals(repair, result.items().get(1).amount());
        verify(billingService, never()).settleUnbilledRepairs(any());
    }

    @Test
    void hoanCoc_danhDauKhoanSuaChuaVaGiuSoLieuQuyetToan() {
        var repair = new BigDecimal("150000");
        var charge = new BigDecimal("50000");
        when(billingService.unbilledRepairTotal(1)).thenReturn(repair);
        when(chargeService.unbilledTotal(1)).thenReturn(charge);
        when(em.createQuery(org.mockito.ArgumentMatchers.startsWith("select coalesce(sum(v.amount)"))).thenReturn(ledger);
        when(ledger.setParameter(anyString(), any())).thenReturn(ledger);
        when(ledger.getSingleResult()).thenReturn(new BigDecimal("1000000"));
        when(query.getSingleResult()).thenReturn(1L);
        var voucher = new DepositRefundVoucher();
        voucher.setRefundId(9);
        voucher.setCheckout(request);
        voucher.setStatus("PENDING");
        when(voucherRepo.findById(9)).thenReturn(Optional.of(voucher));
        when(voucherRepo.findByCheckout_CheckoutId(50)).thenReturn(Optional.of(voucher));
        when(voucherRepo.save(any(DepositRefundVoucher.class))).thenAnswer(i -> i.getArgument(0));

        var refunded = service.payRefund(9);

        assertEquals("REFUNDED", refunded.status());
        assertEquals(repair.add(charge), refunded.deductedDamageAmount());
        assertEquals(new BigDecimal("800000"), refunded.actualRefundAmount());
        verify(billingService).settleUnbilledRepairs(1);
        verify(chargeService).settleUnbilledCharges(1);
        when(billingService.unbilledRepairTotal(1)).thenReturn(BigDecimal.ZERO);
        when(billingService.settledRepairTotal(1)).thenReturn(repair);
        when(chargeService.settledTotal(1)).thenReturn(charge);
        var historical = service.settlement(50);
        assertEquals(repair.add(charge), historical.damageTotal());
        assertEquals(repair, historical.items().get(0).amount());
        assertEquals(charge, historical.items().get(1).amount());
        assertEquals(BigDecimal.ZERO, historical.tenantMustPay());
        assertThrows(BusinessException.class, () -> service.payRefund(9));
        verify(billingService).settleUnbilledRepairs(1);
        verify(chargeService).settleUnbilledCharges(1);
    }

    @Test
    void payRefundRecomputesTheVoucherFromCurrentNumbers() {
        // phieu cu: tru no 800.000, hoan 2.200.000; luc hoan no da duoc khach tra het (khong con hoa don no)
        DepositRefundVoucher v = new DepositRefundVoucher();
        v.setRefundId(9);
        v.setCheckout(request);
        v.setOriginalDepositAmount(new BigDecimal("3000000"));
        v.setDeductedDebtAmount(new BigDecimal("800000"));
        v.setDeductedDamageAmount(BigDecimal.ZERO);
        v.setActualRefundAmount(new BigDecimal("2200000"));
        v.setStatus("PENDING");
        when(voucherRepo.findById(9)).thenReturn(Optional.of(v));
        when(query.getSingleResult()).thenReturn(1L); // đã có hóa đơn tháng cuối
        when(voucherRepo.save(any(DepositRefundVoucher.class))).thenAnswer(i -> i.getArgument(0));
        when(em.createQuery(org.mockito.ArgumentMatchers.startsWith("select coalesce(sum(v.amount)"))).thenReturn(ledger);
        when(ledger.setParameter(anyString(), any())).thenReturn(ledger);
        when(ledger.getSingleResult()).thenReturn(new BigDecimal("3000000")); // da thu coc 3.000.000
        RefundVoucherResponse r = service.payRefund(9);
        assertEquals("REFUNDED", r.status());
        assertEquals(0, new BigDecimal("3000000").compareTo(r.actualRefundAmount()));
        assertEquals(0, BigDecimal.ZERO.compareTo(r.deductedDebtAmount()));
        verify(billingService).settleUnbilledRepairs(1);
    }

    // ---- thu sau, tháng cuối chưa có hóa đơn: tất toán ngay trong quyết toán (không chờ kỳ tính tiền của cả khu)

    private CheckoutInspection arrearsInPlaceExample() {
        room.getProperty().setRentBillingMode(RentBillingMode.ARREARS);
        contract.setStartDate(LocalDate.of(2026, 11, 10));
        contract.setMonthlyRentPrice(new BigDecimal("3000000"));
        request.setExpectedCheckoutDate(LocalDate.of(2026, 12, 14));
        request.setActualCheckoutDate(request.getExpectedCheckoutDate());
        when(query.getSingleResult()).thenReturn(0L); // tháng 12 chưa có hóa đơn
        when(em.createQuery(org.mockito.ArgumentMatchers.startsWith("select coalesce(sum(v.amount)"))).thenReturn(ledger);
        when(ledger.setParameter(anyString(), any())).thenReturn(ledger);
        when(ledger.getSingleResult()).thenReturn(new BigDecimal("3000000"));
        when(billingService.finalMonthFixedCharges(eq(contract), eq(YearMonth.of(2026, 12)), eq(LocalDate.of(2026, 12, 14))))
                .thenReturn(List.of(new BillingService.FinalMonthLine("Tiền phòng 14 ngày", new BigDecimal("1354839")),
                        new BillingService.FinalMonthLine("Dịch vụ", new BigDecimal("190000"))));
        var meter = new MeterReading();
        var meterPeriod = new UtilityReadingPeriod();
        meterPeriod.setEndDate(LocalDate.of(2026, 11, 30));
        meter.setPeriod(meterPeriod);
        meter.setNewElectric(160);
        meter.setNewWater(14);
        when(billingService.billedRoomMeter(contract, YearMonth.of(2026, 11))).thenReturn(meter);
        var plan = new ServiceRatePlan();
        plan.setElectricUnitPrice(new BigDecimal("3500"));
        plan.setWaterUnitPrice(new BigDecimal("15000"));
        when(billingService.ratePlan(YearMonth.of(2026, 12))).thenReturn(plan);
        var inspection = new CheckoutInspection();
        inspection.setCheckout(request);
        inspection.setFinalElectricMeter(190);
        inspection.setFinalWaterMeter(20);
        inspection.setDamageCompensationAmount(BigDecimal.ZERO);
        inspection.setInspectedBy(actor);
        when(inspectionRepo.findByCheckout_CheckoutId(50)).thenReturn(Optional.of(inspection));
        return inspection;
    }

    @Test
    void thuSau_thangCuoiChuaCoHoaDon_tinhNgayTrongQuyetToan() {
        arrearsInPlaceExample();
        var s = service.settlement(50);
        assertTrue(s.finalMonthInPlace());
        assertEquals(RentBillingMode.ARREARS, s.rentBillingMode());
        money("105000", s.finalElectricAmount());
        money("90000", s.finalWaterAmount());
        money("-1544839", s.unusedRentCredit());
        // 3.000.000 - (1.354.839 + 190.000 + 105.000 + 90.000) = 1.260.161
        money("1260161", s.refundable());
        money("0", s.tenantMustPay());
        assertEquals(List.of("Tiền phòng, dịch vụ tháng cuối (14 ngày ở)", "Điện (từ 30/11 đến 14/12)",
                "Nước (từ 30/11 đến 14/12)"), s.items().stream().map(i -> i.label()).toList());
    }

    @Test
    void thuSau_lapPhieuHoanCocKhongCanHoaDonThangCuoi() {
        arrearsInPlaceExample();
        when(voucherRepo.save(any(DepositRefundVoucher.class))).thenAnswer(i -> i.getArgument(0));
        RefundVoucherResponse r = service.createRefundVoucher(50);
        money("1260161", r.actualRefundAmount());
        assertEquals("PENDING", r.status());
    }

    @Test
    void thuSau_hoanCocTaiCho_chotChiSoVaGiuSoLieuSauKhiChi() {
        arrearsInPlaceExample();
        var voucher = new DepositRefundVoucher();
        voucher.setRefundId(9);
        voucher.setCheckout(request);
        voucher.setStatus("PENDING");
        when(voucherRepo.findById(9)).thenReturn(Optional.of(voucher));
        when(voucherRepo.save(voucher)).thenReturn(voucher);
        money("1260161", service.payRefund(9).actualRefundAmount());
        verify(meterService).recordClosingReading(7, LocalDate.of(2026, 12, 14), 190, 20, 5, contract);
        money("-1544839", voucher.getUnusedRentCredit());
        assertEquals(LocalDate.of(2026, 12, 14), voucher.getUtilityToDate());
        // đọc lại sau khi đã chi: vẫn là tất toán tại chỗ, số liệu giữ nguyên
        when(voucherRepo.findByCheckout_CheckoutId(50)).thenReturn(Optional.of(voucher));
        var after = service.settlement(50);
        assertTrue(after.finalMonthInPlace());
        money("1260161", after.refundable());
        service.finalizeCheckout(50, 5);
        assertEquals(LocalDate.of(2026, 12, 14), request.getActualCheckoutDate());
    }

    @Test
    void traTruoc_vanCanHoaDonThangTraPhong() {
        advanceExample(14);
        when(query.getSingleResult()).thenReturn(0L);
        BusinessException e = assertThrows(BusinessException.class, () -> service.createRefundVoucher(50));
        assertTrue(e.getMessage().contains("hóa đơn tháng trả phòng"));
    }

    // ---- ghi lùi ngày trả: nhân viên được, người thuê tự báo thì không

    @Test
    void staffCanBackdateCheckoutButTenantCannot() {
        LocalDate left = LocalDate.now().minusDays(15);
        var r = service.create(new CreateCheckoutRequest(1, left), null);
        assertEquals(left, r.expectedCheckoutDate());
        assertThrows(BusinessException.class, () -> service.create(new CreateCheckoutRequest(1, left), 3));
        assertThrows(BusinessException.class, () -> service.create(
                new CreateCheckoutRequest(1, contract.getStartDate().minusDays(1)), null));
    }

    @Test
    void finalizeChargesOnlyUntilTheAgreedDateWhenItIsInThePast() {
        LocalDate left = LocalDate.now().minusDays(10);
        request.setExpectedCheckoutDate(left);
        refundedVoucher();
        service.finalizeCheckout(50, 5);
        assertEquals(left, request.getActualCheckoutDate());
    }

    @Test
    void pendingVoucherCanBeCancelledButRefundedOneCannot() {
        DepositRefundVoucher v = refundedVoucher();
        assertThrows(BusinessException.class, () -> service.cancelRefundVoucher(50));
        v.setStatus("PENDING");
        service.cancelRefundVoucher(50);
        verify(voucherRepo).delete(v);
    }
}

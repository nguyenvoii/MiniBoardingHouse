package com.group7.minihouse.phi.service;

import static com.group7.minihouse.shared.util.UtilityModes.BY_METER;
import static com.group7.minihouse.shared.util.UtilityModes.FIXED_ROOM;
import static com.group7.minihouse.shared.util.UtilityModes.PER_PERSON;
import static com.group7.minihouse.shared.util.UtilityModes.SHARED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.group7.minihouse.phi.dto.BillingDtos.CreatePeriodRequest;
import com.group7.minihouse.phi.dto.BillingDtos.SharedAllocation;
import com.group7.minihouse.phi.dto.BillingDtos.UpdateItemRequest;
import com.group7.minihouse.phi.repository.BillingPeriodRepository;
import com.group7.minihouse.phi.repository.CalculatedFeeRepository;
import com.group7.minihouse.phi.repository.ContractAddendumRepository;
import com.group7.minihouse.phi.repository.ContractChargeRepository;
import com.group7.minihouse.phi.repository.FeeItemRepository;
import com.group7.minihouse.shared.entity.CalculatedMonthlyFee;
import com.group7.minihouse.shared.entity.ContractAddendum;
import com.group7.minihouse.shared.entity.ContractAdjustment;
import com.group7.minihouse.shared.entity.ContractCharge;
import com.group7.minihouse.shared.entity.FeeItemDetail;
import com.group7.minihouse.shared.entity.MaintenanceLog;
import com.group7.minihouse.shared.entity.MaintenanceRequest;
import com.group7.minihouse.shared.entity.MeterReading;
import com.group7.minihouse.shared.entity.MonthlyBillingPeriod;
import com.group7.minihouse.shared.entity.Property;
import com.group7.minihouse.shared.entity.PropertyServiceRate;
import com.group7.minihouse.shared.entity.RentalContract;
import com.group7.minihouse.shared.entity.RentBillingMode;
import com.group7.minihouse.shared.entity.ServiceRatePlan;
import com.group7.minihouse.shared.entity.UtilityReadingPeriod;
import com.group7.minihouse.shared.exception.BusinessException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.TypedQuery;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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

/** UC66-75 tinh tien thang: cong thuc va quy tac trang thai (Mockito, khong can DB). */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class BillingServiceTest {

    @Mock BillingPeriodRepository periodRepo;
    @Mock CalculatedFeeRepository feeRepo;
    @Mock FeeItemRepository itemRepo;
    @Mock ContractChargeRepository chargeRepo;
    @Mock EntityManager em;
    @Mock ActivityLogService activityLogService;
    @Mock ContractAddendumRepository addenda;
    @Mock TypedQuery<Object> emptyQuery;
    @Mock TypedQuery<Long> countQuery;
    @Mock TypedQuery<Long> residentQuery;
    @Mock TypedQuery<RentalContract> contractQuery;
    @Mock TypedQuery<Object[]> repairQuery;
    @Mock TypedQuery<CalculatedMonthlyFee> repairFeeQuery;
    @Mock TypedQuery<FeeItemDetail> retainedRepairQuery;
    @Mock TypedQuery<ServiceRatePlan> planQuery;
    @Mock TypedQuery<UtilityReadingPeriod> meterPeriodQuery;
    @Mock TypedQuery<MeterReading> meterQuery;
    @Mock TypedQuery<MeterReading> closingMeterQuery;
    @Mock TypedQuery<BigDecimal> expenseQuery;
    @Mock TypedQuery<String> reservedPoolQuery;
    @Mock TypedQuery<PropertyServiceRate> serviceRateQuery;

    BillingService service;
    Property property;

    private static final String WATER_FIXED = "Nước (cố định)";
    private static final String ELECTRIC_POOL = "Điện (chia công tơ tổng)";
    private static final String WATER_POOL = "Nước (chia công tơ tổng)";
    private static final String ELECTRIC_POOL_CATEGORY = "Điện công tơ tổng";
    private static final String WATER_POOL_CATEGORY = "Nước công tơ tổng";

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(Instant.parse("2026-11-16T03:00:00Z"), ZoneId.of("Asia/Ho_Chi_Minh"));
        service = new BillingService(periodRepo, feeRepo, itemRepo, em, activityLogService, clock,
                new ContractPricing(addenda), chargeRepo);
        property = new Property();
        property.setPropertyId(1);
        when(em.createQuery(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.<Class<Object>>any())).thenReturn(emptyQuery);
        when(emptyQuery.setParameter(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.any())).thenReturn(emptyQuery);
        when(emptyQuery.setMaxResults(org.mockito.ArgumentMatchers.anyInt())).thenReturn(emptyQuery);
        when(emptyQuery.getResultList()).thenReturn(List.of());
        when(periodRepo.save(any(MonthlyBillingPeriod.class))).thenAnswer(i -> {
            MonthlyBillingPeriod p = i.getArgument(0);
            p.setBillingPeriodId(10);
            return p;
        });
    }

    private static FeeItemDetail item(String name, String qty, String price) {
        FeeItemDetail i = new FeeItemDetail();
        i.setItemName(name);
        i.setQuantity(new BigDecimal(qty));
        i.setUnitPrice(new BigDecimal(price));
        i.setSubtotal(BillingService.subtotal(i.getQuantity(), i.getUnitPrice()));
        return i;
    }

    private MonthlyBillingPeriod period(String status) {
        MonthlyBillingPeriod p = new MonthlyBillingPeriod();
        p.setBillingPeriodId(10);
        p.setProperty(property);
        p.setMonthYear("2026-11");
        p.setStatus(status);
        when(periodRepo.findById(10)).thenReturn(Optional.of(p));
        return p;
    }

    @Test
    void fullMonthKeepsRentUnchanged() {
        assertEquals(new BigDecimal("3000000"), BillingService.prorateRent(new BigDecimal("3000000"), 30, 30));
    }

    @Test
    void partialMonthIsProratedByActualDaysAndRounded() {
        // vao o ngay 21/11: 10 ngay tren 30 -> 1.000.000
        assertEquals(new BigDecimal("1000000"), BillingService.prorateRent(new BigDecimal("3000000"), 10, 30));
        // 10/31 cua 3.000.000 = 967741.93... lam tron len 967742
        assertEquals(new BigDecimal("967742"), BillingService.prorateRent(new BigDecimal("3000000"), 10, 31));
    }

    @Test
    void advanceFirstMonthCharges2100000AndCanApproveWithoutOctoberMeters() {
        MonthlyBillingPeriod p = prepareExample("2026-11", RentBillingMode.ADVANCE);
        assertTrue(service.validate(10).isEmpty());
        assertTrue(service.calculate(10, null, null).warnings().isEmpty());
        var saved = ArgumentCaptor.forClass(CalculatedMonthlyFee.class);
        verify(feeRepo).save(saved.capture());
        assertMoney("2100000", saved.getValue().getRentAmount());
        assertMoney("0", saved.getValue().getElectricAmount());
        assertMoney("0", saved.getValue().getWaterAmount());
        when(feeRepo.findByPeriod(10)).thenReturn(List.of(saved.getValue()));
        assertEquals("APPROVED", service.approve(10, null, null).status());
        assertEquals("2026-10", p.getRentBillingMode().utilityMonth(java.time.YearMonth.of(2026, 11)).toString());
    }

    @Test
    void advanceDecemberBillsNovemberMetersFor3270000() {
        prepareExample("2026-12", RentBillingMode.ADVANCE);
        stubExampleMeter(11, 60, 4);
        assertTrue(service.validate(10).isEmpty());
        var result = service.calculate(10, null, null);
        assertTrue(result.warnings().isEmpty());
        var saved = ArgumentCaptor.forClass(CalculatedMonthlyFee.class);
        verify(feeRepo).save(saved.capture());
        var fee = saved.getValue();
        assertMoney("3000000", fee.getRentAmount());
        assertMoney("210000", fee.getElectricAmount());
        assertMoney("60000", fee.getWaterAmount());
        assertMoney("3270000", fee.getTotalCalculatedAmount());
        assertEquals("Tiền phòng tháng 12/2026 (trả trước)", result.period().rentPeriod());
        assertEquals("Điện nước tháng 11/2026", result.period().utilityPeriod());
        assertEquals("11/2026", BillingService.itemPeriod(fee.getBillingPeriod(), BillingService.ITEM_WATER));
        assertEquals("12/2026", BillingService.itemPeriod(fee.getBillingPeriod(), "Internet"));
        verify(meterPeriodQuery, org.mockito.Mockito.atLeastOnce()).setParameter("last", LocalDate.of(2026, 11, 30));
    }

    @Test
    void giaGhiTrongHopDongUuTienHonBangGiaKhu() {
        prepareExample("2026-12", RentBillingMode.ADVANCE);
        exampleContract.setElectricUnitPrice(new BigDecimal("4000"));
        exampleContract.setWaterUnitPrice(new BigDecimal("20000"));
        stubExampleMeter(11, 60, 4);
        service.calculate(10, null, null);
        var saved = ArgumentCaptor.forClass(CalculatedMonthlyFee.class);
        verify(feeRepo).save(saved.capture());
        assertMoney("240000", saved.getValue().getElectricAmount()); // 60 kWh x 4.000, không dùng giá khu 3.500
        assertMoney("80000", saved.getValue().getWaterAmount()); // 4 m3 x 20.000
    }

    @Test
    void advanceDecemberWarnsAboutMissingNovemberPeriodAndMissingRoomReading() {
        prepareExample("2026-12", RentBillingMode.ADVANCE);
        assertTrue(service.validate(10).stream().anyMatch(i -> i.message().contains("Chưa có kỳ ghi chỉ số")
                && i.message().contains("2026-11")));
        stubExampleMeter(11, 60, 4);
        when(meterQuery.getResultList()).thenReturn(List.of());
        assertTrue(service.validate(10).stream().anyMatch(i -> i.message().equals("Thiếu chỉ số điện nước tháng 2026-11")));
        assertTrue(service.calculate(10, null, null).warnings().stream()
                .anyMatch(i -> i.message().contains("Thiếu chỉ số điện nước tháng 2026-11")));
    }

    @Test
    void arrearsDecemberStillUsesDecemberMeters() {
        prepareExample("2026-12", RentBillingMode.ARREARS);
        stubExampleMeter(12, 30, 6);
        var result = service.calculate(10, null, null);
        var saved = ArgumentCaptor.forClass(CalculatedMonthlyFee.class);
        verify(feeRepo).save(saved.capture());
        assertMoney("105000", saved.getValue().getElectricAmount());
        assertMoney("90000", saved.getValue().getWaterAmount());
        assertMoney("3195000", saved.getValue().getTotalCalculatedAmount());
        assertEquals("Điện nước tháng 12/2026", result.period().utilityPeriod());
        verify(meterPeriodQuery).setParameter("last", LocalDate.of(2026, 12, 31));
    }

    @Test
    void byMeterContractUnchangedAmounts() {
        prepareExample("2026-12", RentBillingMode.ARREARS);
        exampleContract.setElectricMode(BY_METER);
        exampleContract.setWaterMode(BY_METER);
        property.setElectricMode(SHARED);
        property.setWaterMode(FIXED_ROOM);
        property.setWaterFixedPrice(new BigDecimal("50000"));
        stubExampleMeter(12, 30, 6);

        assertTrue(service.calculate(10, null, null).warnings().isEmpty());
        var fee = savedFees().get(0);
        assertMoney("105000", fee.getElectricAmount());
        assertMoney("90000", fee.getWaterAmount());
        assertMoney("3195000", fee.getTotalCalculatedAmount());
        assertEquals(List.of("Tiền phòng", "Điện", "Nước"), savedItems().stream().map(FeeItemDetail::getItemName).toList());
    }

    @Test
    void fixedRoomWaterNoMeterLineNoMissingReadingWarning() {
        prepareExample("2026-11", RentBillingMode.ARREARS);
        setFixedWater(exampleContract, FIXED_ROOM);
        exampleContract.setElectricMode(SHARED);

        assertTrue(service.validate(10).isEmpty());
        assertTrue(service.calculate(10, null, null).warnings().isEmpty());
        var fee = savedFees().get(0);
        assertMoney("50000", fee.getWaterAmount());
        assertMoney("0", fee.getServiceAmount());
        assertEquals(List.of("Tiền phòng", WATER_FIXED), savedItems().stream().map(FeeItemDetail::getItemName).toList());
        when(feeRepo.findByPeriod(10)).thenReturn(List.of(fee));
        assertEquals("APPROVED", service.approve(10, null, null).status());
    }

    @Test
    void perPersonWaterMultipliesResidents() {
        prepareExample("2026-12", RentBillingMode.ADVANCE);
        setFixedWater(exampleContract, PER_PERSON);
        exampleContract.setElectricMode(SHARED);
        stubResidents(Map.of(exampleContract.getRoom().getRoomId(), 2L));

        assertTrue(service.validate(10).isEmpty());
        assertTrue(service.calculate(10, null, null).warnings().isEmpty());
        var fee = savedFees().get(0);
        var water = savedItems().stream().filter(i -> WATER_FIXED.equals(i.getItemName())).findFirst().orElseThrow();
        assertMoney("3", water.getQuantity());
        assertMoney("50000", water.getUnitPrice());
        assertMoney("150000", fee.getWaterAmount());
        assertEquals("12/2026", BillingService.itemPeriod(fee.getBillingPeriod(), water.getItemName()));
        assertNull(water.getMeterReadingId());
    }

    @Test
    void fixedWaterNeverDoubleWithMeter() {
        prepareExample("2026-12", RentBillingMode.ARREARS);
        setFixedWater(exampleContract, FIXED_ROOM);
        stubExampleMeter(12, 30, 6);

        service.calculate(10, null, null);
        var fee = savedFees().get(0);
        assertMoney("105000", fee.getElectricAmount());
        assertMoney("50000", fee.getWaterAmount());
        assertFalse(savedItems().stream().anyMatch(i -> "Nước".equals(i.getItemName())));
    }

    @Test
    void closingMeterUsesContractModes() {
        prepareExample("2026-12", RentBillingMode.ARREARS);
        setFixedWater(exampleContract, FIXED_ROOM);
        stubExampleMeter(12, 30, 6);
        var closing = meterQuery.getResultList().get(0);
        closing.setReadingId(35);
        closing.setClosingContract(exampleContract);
        closing.setRoom(exampleContract.getRoom());
        when(meterQuery.getResultList()).thenReturn(List.of());
        when(em.createQuery(contains("m.closingContract.contractId in :contracts"), eq(MeterReading.class)))
                .thenReturn(closingMeterQuery);
        when(closingMeterQuery.setParameter(anyString(), any())).thenReturn(closingMeterQuery);
        when(closingMeterQuery.getResultList()).thenReturn(List.of(closing));

        service.calculate(10, null, null);
        assertMoney("105000", savedFees().get(0).getElectricAmount());
        assertMoney("50000", savedFees().get(0).getWaterAmount());
        assertEquals(List.of("Điện"), savedItems().stream().filter(i -> Integer.valueOf(35).equals(i.getMeterReadingId()))
                .map(FeeItemDetail::getItemName).toList());
        assertFalse(savedItems().stream().anyMatch(i -> "Nước".equals(i.getItemName())));
    }

    @Test
    void fixedWaterProratedWhenRoomChangesTenantMidMonth() {
        prepareExample("2026-11", RentBillingMode.ARREARS);
        var next = additionalContract(101, 8, "P102", FIXED_ROOM);
        next.setRoom(exampleContract.getRoom());
        next.setStartDate(LocalDate.of(2026, 11, 19));
        exampleContract.setStartDate(LocalDate.of(2026, 11, 1));
        exampleContract.setStatus("TERMINATED");
        exampleContract.setEndDate(LocalDate.of(2026, 11, 18));
        exampleContract.setElectricMode(SHARED);
        setFixedWater(exampleContract, FIXED_ROOM);
        next.setElectricMode(SHARED);
        setFixedWater(next, FIXED_ROOM);
        property.setWaterFixedPrice(new BigDecimal("90000"));
        when(contractQuery.getResultList()).thenReturn(List.of(exampleContract, next));

        service.calculate(10, null, null);
        var fees = savedFees();
        assertEquals(2, fees.size());
        assertMoney("30000", fees.get(0).getWaterAmount());
        assertMoney("20000", fees.get(1).getWaterAmount());
    }

    @Test
    void sharedWaterAllocatesOnlyToSharedRooms() {
        prepareExample("2026-11", RentBillingMode.ARREARS);
        exampleContract.setWaterMode(SHARED);
        exampleContract.setElectricMode(SHARED);
        var shared = additionalContract(101, 8, "P102", SHARED);
        var metered = additionalContract(102, 9, "P103", BY_METER);
        when(contractQuery.getResultList()).thenReturn(List.of(exampleContract, shared, metered));
        stubExampleMeter(11, 30, 6);
        stubCosts(Map.of(WATER_POOL_CATEGORY, new BigDecimal("100001"), ELECTRIC_POOL_CATEGORY, new BigDecimal("80000"),
                "Điện nước chung", new BigDecimal("30000")));

        service.calculate(10, null, null);
        var fees = savedFees();
        assertMoney("50001", fees.get(0).getWaterAmount());
        assertMoney("50000", fees.get(1).getWaterAmount());
        assertMoney("90000", fees.get(2).getWaterAmount());
        assertMoney("80000", fees.get(0).getElectricAmount());
        assertMoney("105000", fees.get(1).getElectricAmount());
        assertMoney("10000", fees.get(2).getServiceAmount());
        var lines = savedItems();
        assertMoney("100001", lines.stream().filter(i -> WATER_POOL.equals(i.getItemName()))
                .map(FeeItemDetail::getSubtotal).reduce(BigDecimal.ZERO, BigDecimal::add));
        assertEquals(1, lines.stream().filter(i -> ELECTRIC_POOL.equals(i.getItemName())).count());
        verify(expenseQuery, org.mockito.Mockito.atLeastOnce()).setParameter("from", LocalDate.of(2026, 11, 1));
    }

    @Test
    void sharedPerRoomIgnoresResidents() {
        prepareSharedWaterRooms();
        property.setSharedAllocation("PER_ROOM");

        service.calculate(10, null, null);
        var fees = savedFees();
        assertMoney("50000", fees.get(0).getWaterAmount());
        assertMoney("50000", fees.get(1).getWaterAmount());
    }

    @Test
    void sharedPerResidentWeightsByResidents() {
        prepareSharedWaterRooms();
        property.setSharedAllocation("PER_ROOM");

        service.calculate(10, null, null, SharedAllocation.PER_RESIDENT);
        var fees = savedFees();
        assertMoney("25000", fees.get(0).getWaterAmount());
        assertMoney("75000", fees.get(1).getWaterAmount());
    }

    @Test
    void masterMeterPoolKeepsTheFullAmountWithFractionalExpenses() {
        prepareSharedWaterRooms();
        property.setSharedAllocation("PER_ROOM");
        stubCosts(Map.of(WATER_POOL_CATEGORY, new BigDecimal("100000.51")));

        service.calculate(10, null, null);
        var fees = savedFees();
        assertMoney("50000.26", fees.get(0).getWaterAmount());
        assertMoney("50000.25", fees.get(1).getWaterAmount());
    }

    @Test
    void sharedZeroDenominatorWarnsAndAllocatesNothing() {
        prepareExample("2026-11", RentBillingMode.ARREARS);
        stubExampleMeter(11, 30, 6);
        stubCosts(Map.of(WATER_POOL_CATEGORY, new BigDecimal("70000"), ELECTRIC_POOL_CATEGORY, new BigDecimal("30000")));

        var warnings = service.calculate(10, null, null).warnings();
        assertTrue(warnings.stream().anyMatch(i -> i.message().contains("công tơ tổng nước chưa phân bổ cho phòng nào")
                && i.message().contains("70000")));
        assertTrue(warnings.stream().anyMatch(i -> i.message().contains("công tơ tổng điện chưa phân bổ cho phòng nào")
                && i.message().contains("30000")));
        assertFalse(savedItems().stream().anyMatch(i -> WATER_POOL.equals(i.getItemName()) || ELECTRIC_POOL.equals(i.getItemName())));
    }

    @Test
    void legacySharedCostWarnsWhenThereAreNoEligibleRooms() {
        prepareExample("2026-11", RentBillingMode.ARREARS);
        when(contractQuery.getResultList()).thenReturn(List.of());
        stubCosts(Map.of("Dịch vụ chung", new BigDecimal("40000")));

        assertTrue(service.calculate(10, null, null).warnings().stream().anyMatch(i ->
                i.message().contains("chung chưa phân bổ cho phòng nào") && i.message().contains("40000")));
        verify(itemRepo, never()).save(any(FeeItemDetail.class));
    }

    @Test
    void missingReadingMessageSaysNotCalculated() {
        prepareExample("2026-11", RentBillingMode.ARREARS);
        var warnings = service.calculate(10, null, null).warnings();
        assertTrue(warnings.stream().anyMatch(i -> i.message().equals(
                "Thiếu chỉ số điện nước, chưa tính tiền điện nước theo chỉ số của phòng này")));
        assertEquals(List.of("Tiền phòng"), savedItems().stream().map(FeeItemDetail::getItemName).toList());
    }

    @Test
    void legacyServiceNamedNuocStillBilledUnchanged() {
        prepareExample("2026-12", RentBillingMode.ARREARS);
        stubExampleMeter(12, 30, 6);
        var water = new PropertyServiceRate();
        water.setServiceName("Nước");
        water.setChargeType(FIXED_ROOM);
        water.setUnitPrice(new BigDecimal("50000"));
        when(em.createQuery(contains("from PropertyServiceRate"), eq(PropertyServiceRate.class))).thenReturn(serviceRateQuery);
        when(serviceRateQuery.setParameter(anyString(), any())).thenReturn(serviceRateQuery);
        when(serviceRateQuery.getResultList()).thenReturn(List.of(water));

        service.calculate(10, null, null);
        var fee = savedFees().get(0);
        assertMoney("140000", fee.getWaterAmount());
        assertMoney("0", fee.getServiceAmount());
        assertEquals(2, savedItems().stream().filter(i -> "Nước".equals(i.getItemName())).count());
    }

    @Test
    void sharedPoolNotReallocatedWhenReservedInArrears() {
        prepareExample("2026-12", RentBillingMode.ADVANCE);
        exampleContract.setWaterMode(SHARED);
        exampleContract.setElectricMode(SHARED);
        stubCosts(Map.of(WATER_POOL_CATEGORY, new BigDecimal("60000"), ELECTRIC_POOL_CATEGORY, new BigDecimal("40000"),
                "Điện nước chung", new BigDecimal("20000")));
        stubReservedPools(WATER_POOL);

        assertTrue(service.calculate(10, null, null).warnings().isEmpty());
        var fee = savedFees().get(0);
        assertMoney("0", fee.getWaterAmount());
        assertMoney("40000", fee.getElectricAmount());
        assertMoney("20000", fee.getServiceAmount());
        assertEquals("11/2026", BillingService.itemPeriod(fee.getBillingPeriod(), ELECTRIC_POOL));
        verify(reservedPoolQuery).setParameter("month", "2026-11");
        verify(reservedPoolQuery).setParameter("mode", RentBillingMode.ARREARS);
        verify(reservedPoolQuery).setParameter("items", List.of(BillingService.ITEM_SHARED, ELECTRIC_POOL, WATER_POOL));
    }

    @Test
    void approvalBlocksOverlappingPoolButAllowsFixedWater() {
        prepareExample("2026-11", RentBillingMode.ARREARS);
        exampleContract.setElectricMode(SHARED);
        setFixedWater(exampleContract, FIXED_ROOM);
        stubReservedPools(WATER_POOL);
        var fee = new CalculatedMonthlyFee();
        fee.setCalculatedFeeId(32);
        fee.setContract(exampleContract);
        fee.setRoom(exampleContract.getRoom());
        fee.setTotalCalculatedAmount(new BigDecimal("50000"));
        when(feeRepo.findByPeriod(10)).thenReturn(List.of(fee));
        when(itemRepo.findByCalculatedFeeCalculatedFeeIdOrderByDetailId(32))
                .thenReturn(List.of(item(WATER_POOL, "1", "50000")), List.of(item(WATER_FIXED, "1", "50000")));

        assertEquals(HttpStatus.CONFLICT, assertThrows(BusinessException.class,
                () -> service.approve(10, null, null, true)).getStatus());
        assertEquals("APPROVED", service.approve(10, null, null).status());
    }

    @Test
    void advanceFixedWaterDoesNotCloseTheMeterReadingPeriod() {
        prepareExample("2026-11", RentBillingMode.ADVANCE);
        exampleContract.setStartDate(LocalDate.of(2026, 10, 1));
        exampleContract.setElectricMode(SHARED);
        setFixedWater(exampleContract, FIXED_ROOM);
        stubExampleMeter(10, 30, 6);
        var readingPeriod = meterPeriodQuery.getResultList().get(0);
        readingPeriod.setIsClosed(false);
        service.calculate(10, null, null);
        var fee = savedFees().get(0);
        var items = savedItems();
        when(feeRepo.findByPeriod(10)).thenReturn(List.of(fee));
        when(itemRepo.findByCalculatedFeeCalculatedFeeIdOrderByDetailId(fee.getCalculatedFeeId())).thenReturn(items);

        assertEquals("APPROVED", service.approve(10, null, null).status());
        assertFalse(readingPeriod.getIsClosed());
    }

    private static void setFixedWater(RentalContract contract, String mode) {
        contract.setWaterMode(mode);
        contract.setWaterFixedPrice(new BigDecimal("50000"));
    }

    private RentalContract additionalContract(int id, int roomId, String roomCode, String waterMode) {
        var contract = ContractFixtures.completeContract();
        contract.setContractId(id);
        contract.setStatus("ACTIVE");
        contract.setStartDate(LocalDate.of(2026, 10, 1));
        contract.setEndDate(LocalDate.of(2027, 10, 1));
        contract.setDepositAmount(BigDecimal.ZERO);
        contract.getRoom().setRoomId(roomId);
        contract.getRoom().setRoomCode(roomCode);
        contract.getRoom().setProperty(property);
        contract.setElectricUnitPrice(null);
        contract.setWaterUnitPrice(null);
        contract.setWaterMode(waterMode);
        return contract;
    }

    private void prepareSharedWaterRooms() {
        prepareExample("2026-11", RentBillingMode.ARREARS);
        exampleContract.setWaterMode(SHARED);
        exampleContract.setElectricMode(SHARED);
        var other = additionalContract(101, 8, "P102", SHARED);
        other.setElectricMode(SHARED);
        when(contractQuery.getResultList()).thenReturn(List.of(exampleContract, other));
        stubResidents(Map.of(8, 2L));
        stubCosts(Map.of(WATER_POOL_CATEGORY, new BigDecimal("100000")));
    }

    private void stubResidents(Map<Integer, Long> othersByRoom) {
        when(em.createQuery(contains("from RoomResident"), eq(Long.class))).thenReturn(residentQuery);
        when(residentQuery.setParameter(eq("tenant"), any())).thenReturn(residentQuery);
        when(residentQuery.setParameter(eq("room"), any())).thenAnswer(inv -> {
            Integer roomId = inv.getArgument(1);
            when(residentQuery.getSingleResult()).thenReturn(othersByRoom.getOrDefault(roomId, 0L));
            return residentQuery;
        });
    }

    private void stubCosts(Map<String, BigDecimal> costsByCategory) {
        when(em.createQuery(contains("from OperatingExpense"), eq(BigDecimal.class))).thenReturn(expenseQuery);
        when(expenseQuery.setParameter(anyString(), any())).thenReturn(expenseQuery);
        when(expenseQuery.setParameter(eq("categories"), any())).thenAnswer(inv -> {
            List<String> categories = inv.getArgument(1);
            var total = categories.stream().map(c -> costsByCategory.getOrDefault(c, BigDecimal.ZERO))
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            when(expenseQuery.getSingleResult()).thenReturn(total);
            return expenseQuery;
        });
    }

    private void stubReservedPools(String... pools) {
        when(em.createQuery(contains("select distinct d.itemName"), eq(String.class))).thenReturn(reservedPoolQuery);
        when(reservedPoolQuery.setParameter(anyString(), any())).thenReturn(reservedPoolQuery);
        when(reservedPoolQuery.getResultList()).thenReturn(List.of(pools));
    }

    private List<CalculatedMonthlyFee> savedFees() {
        var saved = ArgumentCaptor.forClass(CalculatedMonthlyFee.class);
        verify(feeRepo, org.mockito.Mockito.atLeastOnce()).save(saved.capture());
        return saved.getAllValues();
    }

    private List<FeeItemDetail> savedItems() {
        var saved = ArgumentCaptor.forClass(FeeItemDetail.class);
        verify(itemRepo, org.mockito.Mockito.atLeastOnce()).save(saved.capture());
        return saved.getAllValues();
    }

    @Test
    void draftModeChangeRequiresRecalculationButApprovedModeIsStable() {
        MonthlyBillingPeriod p = prepareExample("2026-12", RentBillingMode.ARREARS);
        property.setRentBillingMode(RentBillingMode.ADVANCE);
        assertTrue(service.get(10).period().needsRecalculation());
        assertThrows(BusinessException.class, () -> service.approve(10, null, null, true));
        p.setStatus("APPROVED");
        var result = service.get(10).period();
        assertFalse(result.needsRecalculation());
        assertEquals("Điện nước tháng 12/2026", result.utilityPeriod());
    }

    private RentalContract exampleContract;

    private MonthlyBillingPeriod prepareExample(String month, RentBillingMode mode) {
        MonthlyBillingPeriod p = period("DRAFT");
        p.setMonthYear(month);
        p.setRentBillingMode(mode);
        property.setRentBillingMode(mode);
        RentalContract contract = stubContractForCalculation(p);
        contract.setStartDate(LocalDate.of(2026, 11, 10));
        contract.setMonthlyRentPrice(new BigDecimal("3000000"));
        contract.setElectricUnitPrice(null); // hợp đồng mẫu không ghi giá: tính theo bảng giá khu
        contract.setWaterUnitPrice(null);
        exampleContract = contract;
        var plan = new ServiceRatePlan();
        plan.setElectricUnitPrice(new BigDecimal("3500"));
        plan.setWaterUnitPrice(new BigDecimal("15000"));
        when(em.createQuery(anyString(), eq(ServiceRatePlan.class))).thenReturn(planQuery);
        when(planQuery.setParameter(anyString(), any())).thenReturn(planQuery);
        when(planQuery.setMaxResults(1)).thenReturn(planQuery);
        when(planQuery.getResultList()).thenReturn(List.of(plan));
        return p;
    }

    private void stubExampleMeter(int month, int electric, int water) {
        var mp = new UtilityReadingPeriod();
        mp.setPeriodId(4);
        mp.setStartDate(LocalDate.of(2026, month, 1));
        mp.setEndDate(mp.getStartDate().withDayOfMonth(mp.getStartDate().lengthOfMonth()));
        when(em.createQuery(anyString(), eq(UtilityReadingPeriod.class))).thenReturn(meterPeriodQuery);
        when(meterPeriodQuery.setParameter(anyString(), any())).thenReturn(meterPeriodQuery);
        when(meterPeriodQuery.setMaxResults(1)).thenReturn(meterPeriodQuery);
        when(meterPeriodQuery.getResultList()).thenReturn(List.of(mp));
        var meter = new MeterReading();
        meter.setReadingId(34);
        meter.setPeriod(mp);
        meter.setIsVerified(true);
        ReflectionTestUtils.setField(meter, "usedElectric", electric);
        ReflectionTestUtils.setField(meter, "usedWater", water);
        when(em.createQuery(contains("m.period.periodId"), eq(MeterReading.class))).thenReturn(meterQuery);
        when(meterQuery.setParameter(anyString(), any())).thenReturn(meterQuery);
        when(meterQuery.getResultList()).thenReturn(List.of(meter));
    }

    private static void assertMoney(String expected, BigDecimal value) {
        assertEquals(0, new BigDecimal(expected).compareTo(value));
    }

    @Test
    void kyDRAFT_tinhGiaTheoNgayHieuLuc_khongKeoNguocKyCu() {
        MonthlyBillingPeriod november = period("DRAFT");
        var october = new MonthlyBillingPeriod();
        october.setBillingPeriodId(9);
        october.setProperty(property);
        october.setMonthYear("2026-10");
        october.setStatus("DRAFT");
        when(periodRepo.findById(9)).thenReturn(Optional.of(october));
        when(em.getReference(MonthlyBillingPeriod.class, 9)).thenReturn(october);
        when(em.getReference(MonthlyBillingPeriod.class, 10)).thenReturn(november);
        var c = ContractFixtures.completeContract();
        c.setContractId(100);
        c.setStatus("ACTIVE");
        c.setStartDate(LocalDate.of(2026, 10, 1));
        c.setDepositAmount(BigDecimal.ZERO);
        c.getRoom().setProperty(property);
        when(em.createQuery(anyString(), eq(RentalContract.class))).thenReturn(contractQuery);
        when(contractQuery.setParameter(anyString(), any())).thenReturn(contractQuery);
        when(contractQuery.getResultList()).thenReturn(List.of(c));
        when(em.createQuery(anyString(), eq(Long.class))).thenReturn(countQuery);
        when(countQuery.setParameter(anyString(), any())).thenReturn(countQuery);
        when(countQuery.getSingleResult()).thenReturn(0L);
        when(feeRepo.save(any(CalculatedMonthlyFee.class))).thenAnswer(inv -> inv.getArgument(0));
        when(itemRepo.save(any(FeeItemDetail.class))).thenAnswer(inv -> inv.getArgument(0));

        service.calculate(9, null, "ip");

        var price = new ContractAddendum();
        price.setType("PRICE");
        price.setStatus("SIGNED");
        price.setEffectiveFrom(LocalDate.of(2026, 11, 1));
        price.setNewMonthlyRent(new BigDecimal("3500000"));
        when(addenda.findFirstByContractContractIdAndTypeAndStatusAndEffectiveFromLessThanEqualOrderByEffectiveFromDescAddendumNoDesc(
                100, "PRICE", "SIGNED", price.getEffectiveFrom())).thenReturn(Optional.of(price));
        service.calculate(10, null, "ip");
        service.calculate(9, null, "ip");

        var fees = ArgumentCaptor.forClass(CalculatedMonthlyFee.class);
        verify(feeRepo, times(3)).save(fees.capture());
        assertEquals(List.of(9, 10, 9), fees.getAllValues().stream()
                .map(f -> f.getBillingPeriod().getBillingPeriodId()).toList());
        assertEquals(List.of("3000000", "3500000", "3000000"), fees.getAllValues().stream()
                .map(f -> f.getRentAmount().stripTrailingZeros().toPlainString()).toList());
    }

    @Test
    void recomputeSplitsItemsIntoComponentsAndTotal() {
        CalculatedMonthlyFee f = new CalculatedMonthlyFee();
        List<FeeItemDetail> items = List.of(
                item(BillingService.ITEM_RENT, "1", "3000000"),
                item(BillingService.ITEM_ELECTRIC, "100", "3500"),
                item(BillingService.ITEM_WATER, "5", "15000"),
                item("Internet", "1", "100000"),
                item(BillingService.ITEM_SHARED, "1", "20000"),
                item(BillingService.ITEM_SURCHARGE + ": May lanh", "1", "50000"),
                item(BillingService.ITEM_DISCOUNT + ": Khuyen mai", "1", "-30000"),
                item(BillingService.ITEM_PENALTY, "2", "10000"));
        BillingService.recompute(f, items);
        assertEquals(0, new BigDecimal("3000000").compareTo(f.getRentAmount()));
        assertEquals(0, new BigDecimal("350000").compareTo(f.getElectricAmount()));
        assertEquals(0, new BigDecimal("75000").compareTo(f.getWaterAmount()));
        assertEquals(0, new BigDecimal("120000").compareTo(f.getServiceAmount())); // internet + dien nuoc chung
        assertEquals(0, new BigDecimal("50000").compareTo(f.getSurchargeAmount()));
        assertEquals(0, new BigDecimal("30000").compareTo(f.getDiscountAmount()));
        assertEquals(0, new BigDecimal("20000").compareTo(f.getLatePenaltyAmount()));
        // 3.000.000 + 350.000 + 75.000 + 120.000 + 50.000 - 30.000 + 20.000
        assertEquals(0, new BigDecimal("3585000").compareTo(f.getTotalCalculatedAmount()));
    }

    @Test
    void anomalyNeedsHistoryAndMoreThan150Percent() {
        assertFalse(BillingService.isAnomaly(new BigDecimal("9000000"), null));
        assertFalse(BillingService.isAnomaly(new BigDecimal("4500000"), new BigDecimal("3000000"))); // bang 150%
        assertTrue(BillingService.isAnomaly(new BigDecimal("4500001"), new BigDecimal("3000000")));
    }

    @Test
    void createPeriodValidatesMonthFormat() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.createPeriod(new CreatePeriodRequest(1, "11/2026"), 5, "ip"));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatus());
    }

    @Test
    void createPeriodRejectsUnknownPropertyAndDuplicateMonth() {
        assertThrows(BusinessException.class,
                () -> service.createPeriod(new CreatePeriodRequest(1, "2026-11"), 5, "ip"));
        when(em.find(Property.class, 1)).thenReturn(property);
        when(periodRepo.existsByPropertyPropertyIdAndMonthYear(1, "2026-11")).thenReturn(true);
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.createPeriod(new CreatePeriodRequest(1, "2026-11"), 5, "ip"));
        assertEquals(HttpStatus.CONFLICT, ex.getStatus());
    }

    @Test
    void khongLapKyThangChuaToiNhungThuTruocChoPhepThangKeTiep() {
        // đồng hồ cố định ở 16/11/2026 (tháng 2026-11)
        when(em.find(Property.class, 1)).thenReturn(property);
        property.setRentBillingMode(RentBillingMode.ARREARS);
        BusinessException early = assertThrows(BusinessException.class,
                () -> service.createPeriod(new CreatePeriodRequest(1, "2026-12"), 5, "ip"));
        assertEquals(HttpStatus.CONFLICT, early.getStatus());
        assertTrue(early.getMessage().contains("Chưa tới tháng 12/2026"), early.getMessage());
        assertTrue(early.getMessage().contains("Hãy chọn đúng tháng"), early.getMessage()); // có hướng dẫn sửa

        property.setRentBillingMode(RentBillingMode.ADVANCE);
        when(periodRepo.existsByPropertyPropertyIdAndMonthYear(1, "2026-12")).thenReturn(true); // dừng sau bước kiểm tháng
        assertEquals(HttpStatus.CONFLICT, assertThrows(BusinessException.class,
                () -> service.createPeriod(new CreatePeriodRequest(1, "2026-12"), 5, "ip")).getStatus());
        // thu trước: tháng 12 qua được bước kiểm tháng (lỗi còn lại là "đã có kỳ"), tháng 01/2027 vẫn bị chặn
        BusinessException tooFar = assertThrows(BusinessException.class,
                () -> service.createPeriod(new CreatePeriodRequest(1, "2027-01"), 5, "ip"));
        assertTrue(tooFar.getMessage().contains("Chưa tới tháng 1/2027"), tooFar.getMessage());
    }

    @Test
    void hoaDonDienLucChiNhapKhiKyConNhapVaKhongAm() {
        period("DRAFT");
        var saved = service.setUtilityProviderBill(10, new BigDecimal("12500000"), 5, "ip");
        assertEquals(0, new BigDecimal("12500000").compareTo(saved.utilityProviderBill()));
        assertEquals(null, service.setUtilityProviderBill(10, null, 5, "ip").utilityProviderBill()); // xóa số đã nhập
        BusinessException negative = assertThrows(BusinessException.class,
                () -> service.setUtilityProviderBill(10, new BigDecimal("-1"), 5, "ip"));
        assertEquals(HttpStatus.BAD_REQUEST, negative.getStatus());
        assertTrue(negative.getMessage().contains("nhập lại"), negative.getMessage()); // có hướng dẫn sửa
        period("APPROVED");
        assertEquals(HttpStatus.CONFLICT, assertThrows(BusinessException.class,
                () -> service.setUtilityProviderBill(10, BigDecimal.TEN, 5, "ip")).getStatus());
    }

    @Test
    void approvedPeriodCannotBeRecalculatedOrApprovedAgain() {
        period("APPROVED");
        assertEquals(HttpStatus.CONFLICT,
                assertThrows(BusinessException.class, () -> service.calculate(10, 5, "ip")).getStatus());
        assertEquals(HttpStatus.CONFLICT,
                assertThrows(BusinessException.class, () -> service.approve(10, 5, "ip")).getStatus());
    }

    @Test
    void approveAlsoClosesTheMeterReadingPeriodOfThatMonth() {
        period("DRAFT");
        CalculatedMonthlyFee f = new CalculatedMonthlyFee();
        f.setTotalCalculatedAmount(new BigDecimal("100"));
        when(feeRepo.findByPeriod(10)).thenReturn(List.of(f));
        var reading = new com.group7.minihouse.shared.entity.UtilityReadingPeriod();
        reading.setIsClosed(false);
        when(emptyQuery.getResultList()).thenReturn(List.of(reading));
        @SuppressWarnings("unchecked")
        jakarta.persistence.TypedQuery<String> settled = org.mockito.Mockito.mock(jakarta.persistence.TypedQuery.class);
        when(settled.setParameter(anyString(), any())).thenReturn(settled);
        when(settled.getResultList()).thenReturn(List.of());
        when(em.createQuery(contains("select distinct f.room.roomCode"), eq(String.class))).thenReturn(settled);
        service.approve(10, 5, "ip");
        assertEquals(true, reading.getIsClosed());
    }

    @Test
    void cannotApproveEmptyPeriod() {
        period("DRAFT");
        when(feeRepo.findByPeriod(10)).thenReturn(List.of());
        assertThrows(BusinessException.class, () -> service.approve(10, 5, "ip"));
    }

    @Test
    void approveMovesDraftToApproved() {
        MonthlyBillingPeriod p = period("DRAFT");
        CalculatedMonthlyFee f = new CalculatedMonthlyFee();
        f.setTotalCalculatedAmount(new BigDecimal("100"));
        when(feeRepo.findByPeriod(10)).thenReturn(List.of(f));
        assertEquals("APPROVED", service.approve(10, 5, "ip").status());
        assertEquals("APPROVED", p.getStatus());
    }

    @Test
    void updateItemRecomputesFeeTotals() {
        MonthlyBillingPeriod p = period("DRAFT");
        CalculatedMonthlyFee f = new CalculatedMonthlyFee();
        f.setCalculatedFeeId(20);
        f.setBillingPeriod(p);
        FeeItemDetail rent = item(BillingService.ITEM_RENT, "1", "3000000");
        rent.setDetailId(30);
        rent.setCalculatedFee(f);
        when(itemRepo.findById(30)).thenReturn(Optional.of(rent));
        when(itemRepo.findByCalculatedFeeCalculatedFeeIdOrderByDetailId(20)).thenReturn(List.of(rent));
        try {
            service.updateItem(30, new UpdateItemRequest(null, new BigDecimal("2800000")), 5, "ip");
        } catch (NullPointerException expectedFromUnmockedResponseBuild) {
            // toResponse can chuoi room/contract cua phong; phan tinh lai da chay truoc do
        }
        assertEquals(0, new BigDecimal("2800000").compareTo(f.getTotalCalculatedAmount()));
        assertEquals(0, new BigDecimal("2800000").compareTo(f.getRentAmount()));
    }

    @Test
    void updateItemRejectsApprovedPeriodAndBadSigns() {
        MonthlyBillingPeriod p = period("APPROVED");
        CalculatedMonthlyFee f = new CalculatedMonthlyFee();
        f.setCalculatedFeeId(20);
        f.setBillingPeriod(p);
        FeeItemDetail rent = item(BillingService.ITEM_RENT, "1", "3000000");
        rent.setCalculatedFee(f);
        when(itemRepo.findById(30)).thenReturn(Optional.of(rent));
        assertEquals(HttpStatus.CONFLICT, assertThrows(BusinessException.class,
                () -> service.updateItem(30, new UpdateItemRequest(BigDecimal.ONE, null), 5, "ip")).getStatus());

        p.setStatus("DRAFT");
        assertThrows(BusinessException.class,
                () -> service.updateItem(30, new UpdateItemRequest(null, new BigDecimal("-1")), 5, "ip"));
        FeeItemDetail discount = item(BillingService.ITEM_DISCOUNT + ": km", "1", "-1000");
        discount.setCalculatedFee(f);
        when(itemRepo.findById(31)).thenReturn(Optional.of(discount));
        assertThrows(BusinessException.class,
                () -> service.updateItem(31, new UpdateItemRequest(null, new BigDecimal("500")), 5, "ip"));
        assertThrows(BusinessException.class, () -> service.updateItem(30, new UpdateItemRequest(null, null), 5, "ip"));
    }

    /** M1: dong nhap tay (tien to "✎ ") sua duoc so luong va don gia am (giam tru), khong bi bao "don gia khong duoc am". */
    @Test
    void manualNegativeLineCanBeEditedButNotZeroed() {
        MonthlyBillingPeriod p = period("DRAFT");
        CalculatedMonthlyFee f = new CalculatedMonthlyFee();
        f.setCalculatedFeeId(20);
        f.setBillingPeriod(p);
        FeeItemDetail manual = item(BillingService.MANUAL + "Khuyen mai", "1", "-50000");
        manual.setDetailId(32);
        manual.setCalculatedFee(f);
        when(itemRepo.findById(32)).thenReturn(Optional.of(manual));
        when(itemRepo.findByCalculatedFeeCalculatedFeeIdOrderByDetailId(20)).thenReturn(List.of(manual));
        try {
            service.updateItem(32, new UpdateItemRequest(new BigDecimal("2"), null), 5, "ip");
        } catch (NullPointerException expectedFromUnmockedResponseBuild) {
            // phan tinh lai da chay truoc khi dung response
        }
        assertEquals(0, new BigDecimal("100000").compareTo(f.getDiscountAmount()));
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(BusinessException.class,
                () -> service.updateItem(32, new UpdateItemRequest(null, BigDecimal.ZERO), 5, "ip")).getStatus());
    }

    /** M2: phong thieu chi so thi chan duyet (dien nuoc se bang 0 roi khoa ky); force=true moi duyet duoc. */
    @Test
    void approveBlocksWhenRoomsMissingMeterReadingUnlessForced() {
        MonthlyBillingPeriod p = period("DRAFT");
        com.group7.minihouse.shared.entity.Room room = new com.group7.minihouse.shared.entity.Room();
        room.setRoomId(8);
        room.setRoomCode("P101");
        CalculatedMonthlyFee f = new CalculatedMonthlyFee();
        f.setRoom(room);
        f.setTotalCalculatedAmount(new BigDecimal("100"));
        when(feeRepo.findByPeriod(10)).thenReturn(List.of(f));
        BusinessException ex = assertThrows(BusinessException.class, () -> service.approve(10, 5, "ip"));
        assertEquals(HttpStatus.CONFLICT, ex.getStatus());
        assertTrue(ex.getMessage().contains("P101"));
        assertEquals("DRAFT", p.getStatus());

        assertEquals("APPROVED", service.approve(10, 5, "ip", true).status());
    }

    /** T4: mo lai ky da duyet chi khi khong con hoa don dang hieu luc; tinh lai toan ky bi chan khi da co hoa don. */
    @Test
    void reopenOnlyWithoutActiveInvoicesAndRecalcBlockedOnceInvoiced() {
        MonthlyBillingPeriod p = period("APPROVED");
        when(emptyQuery.getSingleResult()).thenReturn(2L);
        assertEquals(HttpStatus.CONFLICT,
                assertThrows(BusinessException.class, () -> service.reopen(10, 5, "ip")).getStatus());
        assertEquals("APPROVED", p.getStatus());

        when(emptyQuery.getSingleResult()).thenReturn(0L);
        assertEquals("DRAFT", service.reopen(10, 5, "ip").status());

        when(emptyQuery.getSingleResult()).thenReturn(1L); // con hoa don da huy: sua tung khoan, khong tinh lai
        assertEquals(HttpStatus.CONFLICT,
                assertThrows(BusinessException.class, () -> service.calculate(10, 5, "ip")).getStatus());

        p.setStatus("DRAFT");
        assertEquals(HttpStatus.CONFLICT,
                assertThrows(BusinessException.class, () -> service.reopen(10, 5, "ip")).getStatus());
    }

    // ------------------------------------------------------------------ khoan nhap tay

    private CalculatedMonthlyFee draftFee() {
        MonthlyBillingPeriod p = period("DRAFT");
        CalculatedMonthlyFee f = new CalculatedMonthlyFee();
        f.setCalculatedFeeId(20);
        f.setBillingPeriod(p);
        when(feeRepo.findById(20)).thenReturn(Optional.of(f));
        return f;
    }

    @Test
    void manualLinesAreClassifiedBySignAndSurvive() {
        CalculatedMonthlyFee f = new CalculatedMonthlyFee();
        BillingService.recompute(f, List.of(
                item(BillingService.ITEM_RENT, "1", "3000000"),
                item(BillingService.MANUAL + "Sua may lanh", "1", "200000"),
                item(BillingService.MANUAL + "Khuyen mai", "1", "-50000")));
        assertEquals(0, new BigDecimal("200000").compareTo(f.getSurchargeAmount()));
        assertEquals(0, new BigDecimal("50000").compareTo(f.getDiscountAmount()));
        assertEquals(0, new BigDecimal("3150000").compareTo(f.getTotalCalculatedAmount()));
    }

    @Test
    void addItemStoresWithManualPrefixAndRecomputes() {
        CalculatedMonthlyFee f = draftFee();
        when(itemRepo.findByCalculatedFeeCalculatedFeeIdOrderByDetailId(20)).thenAnswer(i -> List.of(
                item(BillingService.ITEM_RENT, "1", "3000000"), item(BillingService.MANUAL + "Sua khoa", "2", "100000")));
        try {
            service.addItem(20, new com.group7.minihouse.phi.dto.BillingDtos.AddItemRequest("  Sua khoa ", new BigDecimal("2"), new BigDecimal("100000")), 5, "ip");
        } catch (NullPointerException expectedFromUnmockedResponseBuild) {
            // dung toResponse can room/contract; phan luu va tinh lai da chay truoc do
        }
        org.mockito.ArgumentCaptor<FeeItemDetail> cap = org.mockito.ArgumentCaptor.forClass(FeeItemDetail.class);
        org.mockito.Mockito.verify(itemRepo).saveAndFlush(cap.capture());
        assertEquals(BillingService.MANUAL + "Sua khoa", cap.getValue().getItemName());
        assertEquals(0, new BigDecimal("200000").compareTo(cap.getValue().getSubtotal()));
        assertEquals(0, new BigDecimal("3200000").compareTo(f.getTotalCalculatedAmount()));
    }

    @Test
    void addItemValidatesInputAndOnlyWorksInDraft() {
        draftFee();
        var ok = new BigDecimal("1");
        assertThrows(BusinessException.class, () -> service.addItem(20, new com.group7.minihouse.phi.dto.BillingDtos.AddItemRequest(" ", ok, ok), 5, "ip"));
        assertThrows(BusinessException.class, () -> service.addItem(20, new com.group7.minihouse.phi.dto.BillingDtos.AddItemRequest("x", BigDecimal.ZERO, ok), 5, "ip"));
        assertThrows(BusinessException.class, () -> service.addItem(20, new com.group7.minihouse.phi.dto.BillingDtos.AddItemRequest("x", ok, BigDecimal.ZERO), 5, "ip"));
        assertThrows(BusinessException.class, () -> service.addItem(20, new com.group7.minihouse.phi.dto.BillingDtos.AddItemRequest("x".repeat(91), ok, ok), 5, "ip"));
        MonthlyBillingPeriod approved = period("APPROVED");
        CalculatedMonthlyFee locked = new CalculatedMonthlyFee();
        locked.setBillingPeriod(approved);
        when(feeRepo.findById(21)).thenReturn(Optional.of(locked));
        assertEquals(HttpStatus.CONFLICT, assertThrows(BusinessException.class,
                () -> service.addItem(21, new com.group7.minihouse.phi.dto.BillingDtos.AddItemRequest("x", ok, ok), 5, "ip")).getStatus());
    }

    @Test
    void deleteItemRemovesLineAndRecomputes() {
        CalculatedMonthlyFee f = draftFee();
        FeeItemDetail internet = item("Internet", "1", "100000");
        internet.setDetailId(40);
        internet.setCalculatedFee(f);
        when(itemRepo.findById(40)).thenReturn(Optional.of(internet));
        when(itemRepo.findByCalculatedFeeCalculatedFeeIdOrderByDetailId(20)).thenReturn(List.of(item(BillingService.ITEM_RENT, "1", "3000000")));
        try {
            service.deleteItem(40, 5, "ip");
        } catch (NullPointerException expectedFromUnmockedResponseBuild) {
            // toResponse can room/contract
        }
        org.mockito.Mockito.verify(itemRepo).delete(internet);
        assertEquals(0, new BigDecimal("3000000").compareTo(f.getTotalCalculatedAmount()));
    }

    @Test
    void servicePreviewRejectsBadInput() {
        assertThrows(BusinessException.class, () -> service.servicePreview(null, BigDecimal.TEN));
        assertThrows(BusinessException.class, () -> service.servicePreview("FIXED_ROOM", new BigDecimal("-1")));
    }

    @Test
    void xacNhanHaiLan_motDong() {
        MaintenanceLog log = repairLog(new BigDecimal("150000.25"));
        var fee = draftFee();
        stubRepairFees(List.of(fee));
        List<FeeItemDetail> stored = new ArrayList<>();
        when(itemRepo.saveAndFlush(any(FeeItemDetail.class))).thenAnswer(inv -> {
            FeeItemDetail detail = inv.getArgument(0);
            detail.setDetailId(41);
            stored.add(detail);
            return detail;
        });
        when(itemRepo.existsBySourceRequestId(3)).thenAnswer(inv -> !stored.isEmpty());
        when(itemRepo.findByCalculatedFeeCalculatedFeeIdOrderByDetailId(20)).thenReturn(stored);

        assertEquals(Optional.of(41), service.addRepairCharge(3, 5));
        assertTrue(service.addRepairCharge(3, 5).isEmpty());
        assertEquals(1, stored.size());
        assertEquals(3, stored.get(0).getSourceRequestId());
        assertEquals(BigDecimal.ONE, stored.get(0).getQuantity());
        assertEquals(log.getRepairCost(), fee.getSurchargeAmount());
        assertEquals(log.getRepairCost(), fee.getTotalCalculatedAmount());
    }

    @Test
    void chiLANDLORDChiu_khongTaoDong() {
        var log = repairLog(BigDecimal.TEN);
        log.getRequest().setChargeTo("LANDLORD");

        assertTrue(service.addRepairCharge(3, 5).isEmpty());
        verify(repairQuery, never()).setParameter("request", 3);
        verify(itemRepo, never()).saveAndFlush(any());
    }

    @Test
    void kyDaPhatHanh_vaoKyKeTiep() {
        repairLog(BigDecimal.TEN);
        var issued = draftFee();
        issued.getBillingPeriod().setStatus("APPROVED");
        var next = new CalculatedMonthlyFee();
        next.setCalculatedFeeId(21);
        var december = new MonthlyBillingPeriod();
        december.setBillingPeriodId(11);
        december.setStatus("DRAFT");
        december.setMonthYear("2026-12");
        next.setBillingPeriod(december);
        // Kỳ tháng 11 vừa duyệt trong lúc chờ khóa kỳ, kỳ tháng 12 còn nháp.
        stubRepairFees(List.of(issued, next));
        List<FeeItemDetail> stored = new ArrayList<>();
        when(itemRepo.saveAndFlush(any(FeeItemDetail.class))).thenAnswer(inv -> {
            FeeItemDetail line = inv.getArgument(0);
            line.setDetailId(42);
            stored.add(line);
            return line;
        });
        when(itemRepo.findByCalculatedFeeCalculatedFeeIdOrderByDetailId(21)).thenReturn(stored);

        assertEquals(Optional.of(42), service.addRepairCharge(3, 5));
        verify(repairFeeQuery).setParameter("month", "2026-11");
        verify(repairFeeQuery).setParameter("contract", 100);
        assertEquals(next, stored.get(0).getCalculatedFee());
        assertNull(issued.getTotalCalculatedAmount());
        assertEquals(0, BigDecimal.TEN.compareTo(next.getTotalCalculatedAmount()));
    }

    @Test
    void tinhLaiKy_giuDongSuaChua() {
        var fee = draftFee();
        var contract = stubContractForCalculation(fee.getBillingPeriod());
        fee.setContract(contract);
        fee.setRoom(contract.getRoom());
        var repair = item(BillingService.ITEM_REPAIR + "Sửa vòi nước", "1", "150000");
        repair.setCalculatedFee(fee);
        repair.setDetailId(41);
        repair.setSourceRequestId(3);
        when(em.createQuery(contains("i.sourceRequestId is not null"), eq(FeeItemDetail.class)))
                .thenReturn(retainedRepairQuery);
        when(retainedRepairQuery.setParameter("p", 10)).thenReturn(retainedRepairQuery);
        when(retainedRepairQuery.getResultList()).thenReturn(List.of(repair));

        service.calculate(10, null, null);
        service.calculate(10, null, null);

        verify(feeRepo, never()).save(any());
        verify(itemRepo, never()).save(org.mockito.ArgumentMatchers.argThat(i -> i.getSourceRequestId() != null));
        assertEquals(41, repair.getDetailId());
        assertEquals(3, repair.getSourceRequestId());
        assertEquals(new BigDecimal("150000.00"), fee.getSurchargeAmount());
        assertEquals(fee.getRentAmount().add(new BigDecimal("150000.00")), fee.getTotalCalculatedAmount());
    }

    @Test
    void tinhKy_themGiamTruMotLanVaGiuDongKhiTinhLai() {
        var period = period("DRAFT");
        var contract = stubContractForCalculation(period);
        var charge = contractCharge(contract, "DISCOUNT", "150000");
        var kept = new ArrayList<FeeItemDetail>();
        when(chargeRepo.findByContractContractIdInAndStatusOrderByChargeId(any(), eq(ContractCharge.PENDING)))
                .thenAnswer(inv -> ContractCharge.PENDING.equals(charge.getStatus()) ? List.of(charge) : List.of());
        when(itemRepo.save(any(FeeItemDetail.class))).thenAnswer(inv -> {
            FeeItemDetail line = inv.getArgument(0);
            if (line.getSourceChargeId() != null) {
                line.setDetailId(77);
                kept.add(line);
            }
            return line;
        });
        when(em.createQuery(contains("i.sourceChargeId is not null"), eq(FeeItemDetail.class)))
                .thenReturn(retainedRepairQuery);
        when(retainedRepairQuery.setParameter("p", 10)).thenReturn(retainedRepairQuery);
        when(retainedRepairQuery.getResultList()).thenReturn(kept);

        service.calculate(10, null, null);
        assertEquals(ContractCharge.BILLED, charge.getStatus());
        assertEquals(1, kept.size());
        var line = kept.get(0);
        var fee = line.getCalculatedFee();
        assertEquals(90, line.getSourceChargeId());
        assertEquals("Khoản phát sinh: Điều chỉnh khi nhận phòng", line.getItemName());
        assertEquals(new BigDecimal("-150000.00"), line.getSubtotal());
        assertEquals(new BigDecimal("150000.00"), fee.getDiscountAmount());
        assertEquals(fee.getRentAmount().subtract(fee.getDiscountAmount()), fee.getTotalCalculatedAmount());

        service.calculate(10, null, null);
        assertEquals(List.of(line), kept);
        assertEquals(77, line.getDetailId());
        assertEquals(new BigDecimal("150000.00"), fee.getDiscountAmount());
        verify(feeRepo).save(any(CalculatedMonthlyFee.class));
    }

    @Test
    void themKhoanPhatSinhVaoKyNhap_chiTaoMotDong() {
        var fee = draftFee();
        var contract = ContractFixtures.completeContract();
        contract.getRoom().setProperty(property);
        fee.setContract(contract);
        fee.setRoom(contract.getRoom());
        var charge = contractCharge(contract, "DAMAGE", "120000");
        stubRepairFees(List.of(fee));
        var lines = new ArrayList<FeeItemDetail>();
        when(itemRepo.save(any(FeeItemDetail.class))).thenAnswer(inv -> {
            FeeItemDetail line = inv.getArgument(0);
            lines.add(line);
            return line;
        });
        when(itemRepo.findByCalculatedFeeCalculatedFeeIdOrderByDetailId(fee.getCalculatedFeeId())).thenReturn(lines);

        service.addContractCharge(charge, 5, null);
        service.addContractCharge(charge, 5, null);

        assertEquals(1, lines.size());
        assertEquals(90, lines.get(0).getSourceChargeId());
        assertEquals(new BigDecimal("120000.00"), fee.getSurchargeAmount());
        assertEquals(ContractCharge.BILLED, charge.getStatus());
        verify(itemRepo).save(any(FeeItemDetail.class));
    }

    @Test
    void themKhoanGiamTruVuotTong_tra409VaGiuKhoanCho() {
        var fee = draftFee();
        var contract = ContractFixtures.completeContract();
        contract.getRoom().setProperty(property);
        var charge = contractCharge(contract, "DISCOUNT", "3000000.01");
        var rent = item(BillingService.ITEM_RENT, "1", "3000000");
        BillingService.recompute(fee, List.of(rent));
        stubRepairFees(List.of(fee));
        when(itemRepo.findByCalculatedFeeCalculatedFeeIdOrderByDetailId(20)).thenReturn(List.of(rent));

        var error = assertThrows(BusinessException.class, () -> service.addContractCharge(charge, 5, null));

        assertEquals(HttpStatus.CONFLICT, error.getStatus());
        assertTrue(error.getMessage().startsWith("Giảm trừ vượt tổng tiền của phòng trong kỳ 2026-11"));
        assertEquals(ContractCharge.PENDING, charge.getStatus());
        assertMoney("3000000", fee.getTotalCalculatedAmount());
        verify(itemRepo, never()).save(any());
    }

    @Test
    void tinhKy_giuKhoanGiamTruVuotTongVaBaoPhongSoTien() {
        var contract = stubContractForCalculation(period("DRAFT"));
        var discount = contractCharge(contract, "DISCOUNT", "100000000");
        when(chargeRepo.findByContractContractIdInAndStatusOrderByChargeId(any(), eq(ContractCharge.PENDING)))
                .thenReturn(List.of(discount));

        var result = service.calculate(10, null, null);

        assertEquals(ContractCharge.PENDING, discount.getStatus());
        assertTrue(result.warnings().stream().anyMatch(w -> contract.getRoom().getRoomCode().equals(w.roomCode())
                && w.message().contains("100000000 đồng")));
        var saved = ArgumentCaptor.forClass(CalculatedMonthlyFee.class);
        verify(feeRepo).save(saved.capture());
        var fee = saved.getValue();
        assertEquals(fee.getRentAmount(), fee.getTotalCalculatedAmount());
        assertTrue(fee.getTotalCalculatedAmount().signum() > 0);
        verify(itemRepo, never()).save(org.mockito.ArgumentMatchers.argThat(i -> i.getSourceChargeId() != null));
    }

    @Test
    void ghiKhoanMoi_khongChonKyNhapTruocThangTaoKhoan() {
        var contract = ContractFixtures.completeContract();
        contract.getRoom().setProperty(property);
        var charge = contractCharge(contract, "DAMAGE", "120000");
        charge.setCreatedAt(LocalDateTime.of(2026, 12, 1, 0, 0));
        var oldFee = draftFee();
        stubRepairFees(List.of(oldFee));

        service.addContractCharge(charge, 5, null);

        assertEquals(ContractCharge.PENDING, charge.getStatus());
        verify(itemRepo, never()).save(any());
        verify(repairFeeQuery).setParameter("month", "2026-12");
        verify(em).createQuery(contains("p.monthYear >= :month"), eq(CalculatedMonthlyFee.class));
    }

    @Test
    void tinhKy_boQuaKhoanMoiTaoDungDauThangSau() {
        var contract = stubContractForCalculation(period("DRAFT"));
        var charge = contractCharge(contract, "DAMAGE", "120000");
        charge.setCreatedAt(LocalDateTime.of(2026, 12, 1, 0, 0));
        when(chargeRepo.findByContractContractIdInAndStatusOrderByChargeId(any(), eq(ContractCharge.PENDING)))
                .thenReturn(List.of(charge));

        service.calculate(10, null, null);

        assertEquals(ContractCharge.PENDING, charge.getStatus());
        verify(itemRepo, never()).save(org.mockito.ArgumentMatchers.argThat(i -> i.getSourceChargeId() != null));
    }

    @Test
    void huyKhoanTrongKyNhap_xoaDongVaTinhLaiTong() {
        var fee = draftFee();
        var charge = contractCharge(ContractFixtures.completeContract(), "DAMAGE", "120000");
        var rent = item(BillingService.ITEM_RENT, "1", "3000000");
        var line = item("Khoản phát sinh: Đền bộ khóa", "1", "120000");
        line.setSourceChargeId(90);
        line.setCalculatedFee(fee);
        BillingService.recompute(fee, List.of(rent, line));
        stubRepairFees(List.of());
        when(itemRepo.findBySourceChargeId(90)).thenReturn(Optional.of(line));
        when(itemRepo.findByCalculatedFeeCalculatedFeeIdOrderByDetailId(20)).thenReturn(List.of(rent, line));

        service.removeContractCharge(charge);

        var order = inOrder(em, itemRepo);
        order.verify(em).lock(property, LockModeType.PESSIMISTIC_WRITE);
        order.verify(em).refresh(fee.getBillingPeriod(), LockModeType.PESSIMISTIC_WRITE);
        order.verify(itemRepo).findByCalculatedFeeCalculatedFeeIdOrderByDetailId(20);
        order.verify(itemRepo).delete(line);
        order.verify(itemRepo).flush();
        assertMoney("3000000", fee.getTotalCalculatedAmount());
        assertMoney("0", fee.getSurchargeAmount());
    }

    @Test
    void huyKhoan_chanKyDaDuyetHoacDaCoHoaDonKeCaHoaDonDaHuy() {
        var fee = draftFee();
        var charge = contractCharge(ContractFixtures.completeContract(), "DAMAGE", "120000");
        var line = item("Khoản phát sinh: Đền bộ khóa", "1", "120000");
        line.setSourceChargeId(90);
        line.setCalculatedFee(fee);
        stubRepairFees(List.of());
        when(itemRepo.findBySourceChargeId(90)).thenReturn(Optional.of(line));
        fee.getBillingPeriod().setStatus("APPROVED");
        var approved = assertThrows(BusinessException.class, () -> service.removeContractCharge(charge));

        fee.getBillingPeriod().setStatus("DRAFT");
        when(countQuery.getSingleResult()).thenReturn(1L);
        var reopened = assertThrows(BusinessException.class, () -> service.removeContractCharge(charge));

        assertEquals(HttpStatus.CONFLICT, approved.getStatus());
        assertEquals(HttpStatus.CONFLICT, reopened.getStatus());
        assertEquals("Khoản đã nằm trong kỳ đã duyệt/đã phát hành, hãy dùng Điều chỉnh tổng tiền của hóa đơn", approved.getMessage());
        assertEquals(approved.getMessage(), reopened.getMessage());
        verify(em).createQuery("select count(i) from Invoice i where i.calculatedFee.billingPeriod.billingPeriodId = :p", Long.class);
        verify(itemRepo, never()).delete(any());
    }

    @Test
    void huyKhoanThu_chanNeuTongConLaiBiAm() {
        var fee = draftFee();
        var charge = contractCharge(ContractFixtures.completeContract(), "DAMAGE", "120000");
        var line = item("Khoản phát sinh: Đền bộ khóa", "1", "120000");
        line.setSourceChargeId(90);
        line.setCalculatedFee(fee);
        var discount = item("Khoản phát sinh: Giảm trừ", "1", "-100000");
        discount.setSourceChargeId(91);
        BillingService.recompute(fee, List.of(line, discount));
        stubRepairFees(List.of());
        when(itemRepo.findBySourceChargeId(90)).thenReturn(Optional.of(line));
        when(itemRepo.findByCalculatedFeeCalculatedFeeIdOrderByDetailId(20)).thenReturn(List.of(line, discount));

        var error = assertThrows(BusinessException.class, () -> service.removeContractCharge(charge));

        assertEquals(HttpStatus.CONFLICT, error.getStatus());
        assertMoney("20000", fee.getTotalCalculatedAmount());
        verify(itemRepo, never()).delete(any());
    }

    @Test
    void khoanPhatSinhDaVaoKyNhap_chanSuaVaXoaDong() {
        var fee = draftFee();
        var line = item("Khoản phát sinh: Đền bộ khóa", "1", "120000");
        line.setSourceChargeId(90);
        line.setCalculatedFee(fee);
        when(itemRepo.findById(77)).thenReturn(Optional.of(line));

        assertEquals(HttpStatus.CONFLICT, assertThrows(BusinessException.class,
                () -> service.updateItem(77, new UpdateItemRequest(BigDecimal.TEN, null), 5, null)).getStatus());
        assertEquals(HttpStatus.CONFLICT, assertThrows(BusinessException.class,
                () -> service.deleteItem(77, 5, null)).getStatus());
        assertEquals(new BigDecimal("120000.00"), line.getSubtotal());
        verify(itemRepo, never()).delete(any());
    }

    private static ContractCharge contractCharge(RentalContract contract, String type, String amount) {
        var charge = new ContractCharge();
        ReflectionTestUtils.setField(charge, "chargeId", 90);
        charge.setContract(contract);
        charge.setType(type);
        charge.setDescription("Điều chỉnh khi nhận phòng");
        charge.setAmount(new BigDecimal(amount));
        charge.setCreatedAt(LocalDateTime.of(2026, 11, 16, 10, 0));
        return charge;
    }

    @Test
    void chuaCoKy_roiKhiTinhKyThiThem() {
        var log = repairLog(new BigDecimal("150000"));
        stubRepairFees(List.of());
        assertTrue(service.addRepairCharge(3, 5).isEmpty());
        assertEquals(log.getRepairCost(), service.unbilledRepairTotal(100));

        stubContractForCalculation(period("DRAFT"));
        service.calculate(10, null, null);

        var items = ArgumentCaptor.forClass(FeeItemDetail.class);
        verify(itemRepo, org.mockito.Mockito.atLeastOnce()).save(items.capture());
        var repairs = items.getAllValues().stream().filter(i -> i.getSourceRequestId() != null).toList();
        assertEquals(1, repairs.size());
        var repair = repairs.get(0);
        assertEquals(3, repair.getSourceRequestId());
        assertEquals("Sửa chữa: Thay vòi nước", repair.getItemName());
        assertEquals(100, repair.getCalculatedFee().getContract().getContractId());
        assertEquals(new BigDecimal("150000.00"), repair.getCalculatedFee().getSurchargeAmount());
        verify(repairQuery).setParameter("before", LocalDateTime.of(2026, 12, 1, 0, 0));
    }

    @Test
    void chiPhi0_khongTaoDong() {
        repairLog(BigDecimal.ZERO);

        assertTrue(service.addRepairCharge(3, 5).isEmpty());
        assertEquals(BigDecimal.ZERO, service.unbilledRepairTotal(100));
        verify(itemRepo, never()).saveAndFlush(any());
    }

    @Test
    void quyetToan_ghiDauTheoYeuCauSuaChua() {
        var cost = new BigDecimal("150000.25");
        repairLog(cost);
        var contract = new RentalContract();
        contract.setContractId(100);
        when(em.getReference(RentalContract.class, 100)).thenReturn(contract);
        var persisted = ArgumentCaptor.forClass(ContractAdjustment.class);

        service.settleUnbilledRepairs(100);

        verify(em).persist(persisted.capture());
        var marker = persisted.getValue();
        assertEquals(contract, marker.getContract());
        assertEquals("REPAIR_SETTLED", marker.getAdjustmentType());
        assertEquals("3", marker.getOldValue());
        assertEquals(cost.toPlainString(), marker.getNewValue());
    }

    private MaintenanceLog repairLog(BigDecimal cost) {
        var contract = ContractFixtures.completeContract();
        contract.getRoom().setProperty(property);
        var request = new MaintenanceRequest();
        request.setRequestId(3);
        request.setRoom(contract.getRoom());
        request.setTenant(contract.getTenant());
        request.setDescription("Thay vòi nước");
        request.setChargeTo("TENANT");
        request.setStatus("RESOLVED");
        request.setChargeConfirmedAt(LocalDateTime.of(2026, 11, 16, 10, 0));
        var log = new MaintenanceLog();
        log.setRequest(request);
        log.setRepairCost(cost);
        when(em.find(MaintenanceRequest.class, 3)).thenReturn(request);
        when(em.createQuery(contains("l.repairCost > 0"), eq(Object[].class))).thenReturn(repairQuery);
        when(repairQuery.setParameter(anyString(), any())).thenReturn(repairQuery);
        when(repairQuery.getResultList()).thenReturn(cost.signum() > 0
                ? List.<Object[]>of(new Object[]{log, 100}) : List.of());
        return log;
    }

    private void stubRepairFees(List<CalculatedMonthlyFee> fees) {
        when(em.createQuery(contains("p.status = 'DRAFT'"), eq(CalculatedMonthlyFee.class))).thenReturn(repairFeeQuery);
        when(repairFeeQuery.setParameter(anyString(), any())).thenReturn(repairFeeQuery);
        when(repairFeeQuery.getResultList()).thenReturn(fees);
        when(em.createQuery(contains("select count(i) from Invoice i"), eq(Long.class))).thenReturn(countQuery);
        when(countQuery.setParameter(anyString(), any())).thenReturn(countQuery);
        when(countQuery.getSingleResult()).thenReturn(0L);
    }

    private RentalContract stubContractForCalculation(MonthlyBillingPeriod period) {
        var contract = ContractFixtures.completeContract();
        contract.setContractId(100);
        contract.setStatus("ACTIVE");
        contract.setStartDate(LocalDate.of(2026, 10, 1));
        contract.setEndDate(LocalDate.of(2027, 10, 1));
        contract.setDepositAmount(BigDecimal.ZERO);
        contract.getRoom().setProperty(property);
        when(em.getReference(MonthlyBillingPeriod.class, 10)).thenReturn(period);
        when(em.createQuery(anyString(), eq(RentalContract.class))).thenReturn(contractQuery);
        when(contractQuery.setParameter(anyString(), any())).thenReturn(contractQuery);
        when(contractQuery.getResultList()).thenReturn(List.of(contract));
        when(em.createQuery(anyString(), eq(Long.class))).thenReturn(countQuery);
        when(countQuery.setParameter(anyString(), any())).thenReturn(countQuery);
        when(countQuery.getSingleResult()).thenReturn(0L);
        when(feeRepo.save(any(CalculatedMonthlyFee.class))).thenAnswer(inv -> inv.getArgument(0));
        when(itemRepo.save(any(FeeItemDetail.class))).thenAnswer(inv -> inv.getArgument(0));
        return contract;
    }
}

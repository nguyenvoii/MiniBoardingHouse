package com.group7.minihouse.toan.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.group7.minihouse.phi.repository.BankAccountRepository;
import com.group7.minihouse.shared.entity.*;
import com.group7.minihouse.shared.exception.BusinessException;
import com.group7.minihouse.shared.security.AuthUser;
import com.group7.minihouse.toan.controller.TenantInvoiceStatementController;
import com.group7.minihouse.toan.dto.InvoiceStatement;
import com.group7.minihouse.toan.dto.InvoiceStatement.Line;
import com.group7.minihouse.toan.repository.InvoiceRepository;
import com.group7.minihouse.toan.repository.InvoiceScanRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;

class InvoiceStatementTest {
    private final EntityManager em = mock(EntityManager.class);
    private final InvoiceRepository invoices = mock(InvoiceRepository.class);
    private final InvoiceScanRepository scans = mock(InvoiceScanRepository.class);
    private final BankAccountRepository bankAccounts = mock(BankAccountRepository.class);
    private final InvoiceService service = new InvoiceService(invoices, null, new InvoiceBalanceCalculator(),
            null, null, null, null, null, null, null, null, bankAccounts, scans);
    private final Invoice invoice = new Invoice();
    private final Property property = new Property();
    private final RentalContract contract = new RentalContract();
    private final Room room = new Room();
    private final CalculatedMonthlyFee fee = new CalculatedMonthlyFee();

    @BeforeEach
    void setup() {
        ReflectionTestUtils.setField(service, "em", em);
        property.setPropertyId(1);
        property.setPropertyName("Khu trọ Nguyễn Trãi");
        room.setRoomId(11);
        room.setRoomCode("P11");
        contract.setContractId(21);
        contract.setContractCode("HĐ-21");
        var period = new MonthlyBillingPeriod();
        period.setMonthYear("2026-11");
        period.setProperty(property);
        fee.setCalculatedFeeId(31);
        fee.setBillingPeriod(period);
        fee.setRoom(room);
        fee.setContract(contract);
        var tenant = new Tenant();
        tenant.setTenantId(41);
        tenant.setFullName("Lê Văn Khách");
        tenant.setPhoneNumber("0901123456");
        invoice.setTenant(tenant);
        invoice.setInvoiceId(51);
        invoice.setInvoiceCode("INV-51");
        invoice.setCalculatedFee(fee);
        invoice.setIssueDate(LocalDate.of(2026, 12, 1));
        invoice.setDueDate(LocalDate.of(2026, 12, 5));
        invoice.setTotalAmount(amount(2590000));
        invoice.setPaidAmount(amount(100000));
        invoice.setPaymentStatus("PARTIALLY_PAID");
        when(invoices.findById(51)).thenReturn(Optional.of(invoice));
        when(bankAccounts.findActiveByProperty(1)).thenReturn(List.of());
    }

    @Test
    void showsSavedMeterSegmentsAndLinePricesAlongsideAllOtherCharges() {
        property.setLandlordName("Nguyễn Văn Chủ");
        var bank = new BankAccount();
        bank.setBankName("Ngân hàng Mẫu");
        bank.setAccountNumber("123456");
        bank.setAccountHolder("Nguyễn Văn Chủ");
        bank.setIsDefault(true);
        when(bankAccounts.findActiveByProperty(1)).thenReturn(List.of(new BankAccount(), bank));
        var normal = reading(100, 120, 10, 12);
        var previousRoom = new Room();
        previousRoom.setRoomCode("P09");
        var closing = reading(950, 980, 65, 68);
        closing.setClosingContract(contract);
        closing.setRoom(previousRoom);
        var regularQuery = query(MeterReading.class, "select max(p.startDate)", List.of(normal));
        var closingQuery = query(MeterReading.class, "m.closingContract.contractId", List.of(closing));
        var repair = item("Sửa chữa: Thay vòi", 1, 200000);
        repair.setSourceRequestId(81);
        fee.setDiscountAmount(amount(75000));
        query(FeeItemDetail.class, "from FeeItemDetail", List.of(
                item("Tiền phòng", 1, 2000000), item("Điện", 20, 3500), item("Nước", 2, 15000),
                item("Điện", 30, 3500), item("Nước", 3, 15000), item("Wi-Fi", 1, 100000),
                item("Phụ thu: Gửi xe", 1, 50000), item("✎ Thay chìa khóa", 1, 65000), repair,
                item("Giảm trừ: Ưu đãi", 1, -75000)));

        InvoiceStatement statement = service.statement(51);

        assertEquals("Tiền phòng tháng 11/2026", statement.rentPeriod());
        assertEquals("Điện nước tháng 11/2026", statement.utilityPeriod());
        assertEquals("Nguyễn Văn Chủ", statement.landlord().name());
        assertNull(statement.landlord().address());
        assertEquals("HĐ-21", statement.contractCode());
        assertEquals("0901123456", statement.tenantPhone());
        assertEquals("123456", statement.receivingAccount().accountNumber());
        assertMeter(statement.lines().get(1), 100, 120, 20, 3500, "kWh", null);
        assertMeter(statement.lines().get(2), 10, 12, 2, 15000, "m³", null);
        assertMeter(statement.lines().get(3), 950, 980, 30, 3500, "kWh", "P09");
        assertMeter(statement.lines().get(4), 65, 68, 3, 15000, "m³", "P09");
        assertEquals(List.of("Tiền phòng", "Điện", "Nước", "Điện", "Nước", "Wi-Fi", "Phụ thu: Gửi xe",
                "Khoản một lần: Thay chìa khóa", "Sửa chữa: Thay vòi", "Giảm trừ: Ưu đãi"),
                statement.lines().stream().map(Line::itemName).toList());
        assertEquals(amount(2665000), statement.subtotal());
        assertEquals(amount(75000), statement.discountAmount());
        assertEquals(amount(2590000), statement.totalAmount());
        assertEquals("Hai triệu năm trăm chín mươi nghìn đồng", statement.totalInWords());
        assertEquals(amount(2490000), statement.remainingAmount());
        verify(regularQuery).setParameter("room", 11);
        verify(regularQuery).setParameter("property", 1);
        verify(regularQuery).setParameter("first", LocalDate.of(2026, 11, 1));
        verify(regularQuery).setParameter("last", LocalDate.of(2026, 11, 30));
        verify(closingQuery).setParameter("contract", 21);
        verify(bankAccounts).findActiveByProperty(1);
    }

    @Test
    void advanceStatementKeepsDecemberRentAndNovemberMeterLinesAfterPropertyModeChanges() {
        fee.getBillingPeriod().setMonthYear("2026-12");
        fee.getBillingPeriod().setRentBillingMode(RentBillingMode.ADVANCE);
        property.setRentBillingMode(RentBillingMode.ARREARS);
        invoice.setTotalAmount(amount(3270000));
        var electric = item("Điện", 60, 3500);
        var water = item("Nước", 4, 15000);
        electric.setMeterReadingId(81);
        water.setMeterReadingId(81);
        when(em.find(MeterReading.class, 81)).thenReturn(reading(100, 160, 10, 14));
        query(FeeItemDetail.class, "from FeeItemDetail", List.of(item("Tiền phòng", 1, 3000000), electric, water));

        var statement = service.statement(51);

        assertEquals("Tiền phòng tháng 12/2026 (trả trước)", statement.rentPeriod());
        assertEquals("Điện nước tháng 11/2026", statement.utilityPeriod());
        assertEquals(List.of("12/2026", "11/2026", "11/2026"), statement.lines().stream().map(Line::period).toList());
        assertMeter(statement.lines().get(1), 100, 160, 60, 3500, "kWh", null);
        assertMeter(statement.lines().get(2), 10, 14, 4, 15000, "m³", null);
        assertEquals(amount(3270000), statement.totalAmount());
    }

    @Test
    void mismatchedReadingLeavesIndicesBlankAndKeepsAmountBilled() {
        query(FeeItemDetail.class, "from FeeItemDetail", List.of(item("Điện", 50, 3500), item("Nước", 5, 15000)));
        query(MeterReading.class, "select max(p.startDate)", List.of(reading(100, 151, 10, 15)));
        query(MeterReading.class, "m.closingContract.contractId", List.of());

        var statement = service.statement(51);
        assertNull(statement.lines().get(0).oldReading());
        assertNull(statement.lines().get(0).newReading());
        assertEquals(amount(50), statement.lines().get(0).quantity());
        assertEquals(amount(175000), statement.lines().get(0).subtotal());
        assertEquals("Chênh lệch so với tổng hóa đơn", statement.lines().get(2).itemName());
        assertEquals(amount(2590000), statement.totalAmount());
    }

    @Test
    void legacyInvoiceUsesSavedAmountWithoutInferringMeterData() {
        fee.setRentAmount(amount(2415000));
        fee.setElectricAmount(amount(175000));
        query(FeeItemDetail.class, "from FeeItemDetail", List.of());

        var statement = service.statement(51);

        assertEquals(List.of("Tiền phòng", "Điện"), statement.lines().stream().map(Line::itemName).toList());
        Line electric = statement.lines().get(1);
        assertEquals(amount(175000), electric.subtotal());
        assertNull(electric.oldReading());
        assertNull(electric.newReading());
        assertNull(electric.quantity());
        assertNull(electric.unitPrice());
        verify(em, never()).createQuery(anyString(), eq(MeterReading.class));
    }

    @Test
    void printsEscapedContentAndOmitsBlankLandlordDetails() {
        property.setLandlordName("   ");
        property.setLandlordAddress("");
        invoice.getTenant().setFullName("<script>alert(1)</script>");
        query(FeeItemDetail.class, "from FeeItemDetail", List.of(item("Wi-Fi & thẻ <thử>", 1, 2590000)));

        assertNull(service.statement(51).landlord());
        String html = service.printableHtml(51);
        assertTrue(html.contains("PHIẾU THU TIỀN PHÒNG"));
        assertTrue(html.contains("&lt;script&gt;alert(1)&lt;/script&gt;"));
        assertTrue(html.contains("Wi-Fi &amp; thẻ &lt;thử&gt;"));
        assertTrue(html.contains("ký, ghi rõ họ tên"));
        assertFalse(html.contains("<script>"));
        assertFalse(html.contains("aria-label=\"Bên cho thuê\""));
        assertFalse(html.contains("Tài khoản nhận tiền"));
    }

    @Test
    void staffGetsScanCountAndTenantGetsOnlyFlag() {
        query(FeeItemDetail.class, "from FeeItemDetail", List.of());
        when(scans.countByInvoiceInvoiceId(51)).thenReturn(2);

        assertEquals(2, service.statement(51).signedScanCount());
        var tenantStatement = service.statementForTenant(51, 41);
        assertTrue(tenantStatement.hasSignedScan());
        assertNull(tenantStatement.signedScanCount());
        assertTrue(service.printableHtmlForTenant(51, 41).contains("Đã có bản ký tay"));
    }

    @Test
    void deniesStatementAndPrintForAnotherTenantBeforeLoadingFeeData() {
        var controller = new TenantInvoiceStatementController(service);
        var other = new AuthUser(42, "e2e@example.test", "Người khác", List.of("TENANT"), 42);

        assertEquals(HttpStatus.NOT_FOUND, assertThrows(BusinessException.class,
                () -> controller.statement(51, other)).getStatus());
        assertEquals(HttpStatus.NOT_FOUND, assertThrows(BusinessException.class,
                () -> controller.print(51, other)).getStatus());
        verifyNoInteractions(em);
    }

    @Test
    void sharedStatementOmitsTenantAndLandlordContactDetails() {
        property.setLandlordPhone("0901222333");
        when(invoices.findByShareLink(InvoiceService.SHARE_PREFIX + "token")).thenReturn(Optional.of(invoice));
        query(FeeItemDetail.class, "from FeeItemDetail", List.of());

        var shared = service.detailByShareToken("token");

        assertEquals("2026-11", shared.monthYear());
        assertEquals(shared.totalAmount(), shared.statement().totalAmount());
        assertNull(shared.statement().landlord());
        assertNull(shared.statement().tenantPhone());
        assertNull(shared.statement().tenantName());
        assertNull(shared.statement().contractCode());
        assertNull(shared.statement().roomCode());
    }

    private static void assertMeter(Line line, int oldValue, int newValue, int quantity, int price, String unit,
                                    String roomCode) {
        assertEquals(oldValue, line.oldReading());
        assertEquals(newValue, line.newReading());
        assertEquals(amount(quantity), line.quantity());
        assertEquals(amount(price), line.unitPrice());
        assertEquals(unit, line.unit());
        assertEquals(roomCode, line.meterRoomCode());
    }

    private static FeeItemDetail item(String name, long quantity, long price) {
        var item = new FeeItemDetail();
        item.setItemName(name);
        item.setQuantity(amount(quantity));
        item.setUnitPrice(amount(price));
        item.setSubtotal(amount(quantity * price));
        return item;
    }

    private static MeterReading reading(int oldElectric, int newElectric, int oldWater, int newWater) {
        var meter = new MeterReading();
        meter.setOldElectric(oldElectric);
        meter.setNewElectric(newElectric);
        meter.setOldWater(oldWater);
        meter.setNewWater(newWater);
        ReflectionTestUtils.setField(meter, "usedElectric", newElectric - oldElectric);
        ReflectionTestUtils.setField(meter, "usedWater", newWater - oldWater);
        return meter;
    }

    private static BigDecimal amount(long value) {
        return BigDecimal.valueOf(value);
    }

    @SuppressWarnings("unchecked")
    private <T> TypedQuery<T> query(Class<T> type, String jpql, List<T> results) {
        TypedQuery<T> query = mock(TypedQuery.class, RETURNS_SELF);
        when(em.createQuery(contains(jpql), eq(type))).thenReturn(query);
        when(query.getResultList()).thenReturn(results);
        return query;
    }
}

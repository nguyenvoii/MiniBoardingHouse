package com.group7.minihouse.viet.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.group7.minihouse.shared.entity.*;
import com.group7.minihouse.shared.exception.BusinessException;
import com.group7.minihouse.viet.repository.*;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class DebtDetailTest {
    private final EntityManager em = mock(EntityManager.class);
    private final TenantDebtRepository debts = mock(TenantDebtRepository.class);
    private final DebtService service = new DebtService(debts,
            mock(DebtPenaltyLogRepository.class), mock(DebtReminderRepository.class),
            mock(DebtProcessingLogRepository.class), mock(ActorResolver.class), mock(NotificationSender.class));

    DebtDetailTest() {
        ReflectionTestUtils.setField(service, "em", em);
    }

    @Test
    void detailUsesCurrentInvoiceBalancesEvenWhenStoredDebtIsStale() {
        var debt = mock(TenantDebt.class, RETURNS_DEEP_STUBS);
        when(debt.getTenant().getTenantId()).thenReturn(2);
        when(debt.getRoom().getRoomId()).thenReturn(3);
        when(debt.getTotalOutstandingDebt()).thenReturn(amount(999));
        when(debts.findById(1)).thenReturn(Optional.of(debt));

        var old = invoice(10, 20, 123, 50);
        var recent = invoice(11, 21, 250, 25);
        recent.getCalculatedFee().setRentAmount(amount(250));
        var open = query(Invoice.class, List.of(old, recent));
        query(FeeItemDetail.class, List.of(line(old, "Tiền phòng", 1, 100),
                line(old, "Điện", 4, 5), line(old, "Internet", 1, 10),
                line(old, "Phạt trễ hạn", 1, 8), line(old, "Giảm trừ", 1, -15)));

        var result = service.detail(1);

        assertEquals(amount(298), result.debt().totalOutstandingDebt());
        assertEquals(amount(73), result.debt().openingDebtBalance());
        assertEquals(amount(225), result.debt().currentPeriodDebt());
        assertEquals(11, result.debt().invoiceId());
        assertEquals(List.of(10, 11), result.invoices().stream().map(i -> i.invoiceId()).toList());
        assertEquals(20, result.invoices().get(0).overdueDays());
        assertEquals(amount(20), result.invoices().get(0).items().get(1).subtotal());
        assertEquals(amount(8), result.invoices().get(0).items().get(3).subtotal());
        assertEquals(amount(-15), result.invoices().get(0).items().get(4).subtotal());
        assertEquals("Tiền phòng", result.invoices().get(1).items().get(0).itemName());
        BigDecimal sum = BigDecimal.ZERO;
        for (var invoice : result.invoices()) {
            var charges = invoice.items().stream().map(line -> line.subtotal()).reduce(BigDecimal.ZERO, BigDecimal::add);
            assertEquals(invoice.totalAmount(), charges);
            assertEquals(invoice.remainingAmount(), charges.subtract(invoice.paidAmount()));
            sum = sum.add(invoice.remainingAmount());
        }
        assertEquals(result.debt().totalOutstandingDebt(), sum);
        verify(open).setParameter("tenant", 2);
        verify(open).setParameter("room", 3);
    }

    @Test
    void tenantDetailChecksOwnershipBeforeLoadingFeeLines() {
        var owned = query(Invoice.class, List.of());

        assertThrows(BusinessException.class, () -> service.myInvoiceDetail(2, 10));

        verify(em).createQuery(contains("i.tenant.tenantId = :tenant"), eq(Invoice.class));
        verify(owned).setParameter("invoice", 10);
        verify(owned).setParameter("tenant", 2);
        verifyNoMoreInteractions(em);
    }

    @Test
    void legacyInvoiceWithIncompleteLinesShowsTheDifference() {
        var invoice = invoice(10, 20, 123, 50);
        query(Invoice.class, List.of(invoice));
        query(FeeItemDetail.class, List.of(line(invoice, "Tiền phòng", 1, 100)));

        var result = service.myInvoiceDetail(2, 10);

        assertEquals(amount(23), result.items().get(1).subtotal());
        assertEquals(amount(73), result.remainingAmount());
    }

    private static Invoice invoice(int id, int feeId, int total, int paid) {
        var fee = new CalculatedMonthlyFee();
        fee.setCalculatedFeeId(feeId);
        fee.setBillingPeriod(new MonthlyBillingPeriod());
        fee.getBillingPeriod().setMonthYear("2026-01");
        var invoice = new Invoice();
        invoice.setInvoiceId(id);
        invoice.setCalculatedFee(fee);
        invoice.setDueDate(LocalDate.now().minusDays(30 - id));
        invoice.setTotalAmount(amount(total));
        invoice.setPaidAmount(amount(paid));
        invoice.setPaymentStatus("OVERDUE");
        return invoice;
    }

    private static FeeItemDetail line(Invoice invoice, String name, int quantity, int price) {
        var line = new FeeItemDetail();
        line.setCalculatedFee(invoice.getCalculatedFee());
        line.setItemName(name);
        line.setQuantity(amount(quantity));
        line.setUnitPrice(amount(price));
        line.setSubtotal(amount(quantity * price));
        return line;
    }

    private static BigDecimal amount(int value) {
        return BigDecimal.valueOf(value);
    }

    @SuppressWarnings("unchecked")
    private <T> TypedQuery<T> query(Class<T> type, List<T> results) {
        TypedQuery<T> query = mock(TypedQuery.class, RETURNS_SELF);
        when(em.createQuery(anyString(), eq(type))).thenReturn(query);
        when(query.getResultList()).thenReturn(results);
        return query;
    }
}

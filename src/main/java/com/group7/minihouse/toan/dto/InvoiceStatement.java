package com.group7.minihouse.toan.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record InvoiceStatement(
        @JsonInclude(JsonInclude.Include.NON_NULL) Landlord landlord,
        String propertyName, String tenantName, String tenantPhone, String roomCode, String contractCode,
        String invoiceCode, LocalDate issueDate, LocalDate dueDate, String rentPeriod, String utilityPeriod,
        List<Line> lines, BigDecimal subtotal, BigDecimal discountAmount, BigDecimal totalAmount,
        String totalInWords, BigDecimal paidAmount, BigDecimal remainingAmount, String paymentStatus,
        ReceivingAccount receivingAccount, boolean hasSignedScan,
        @JsonInclude(JsonInclude.Include.NON_NULL) Integer signedScanCount) {

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Landlord(String name, String address, String phone) {}

    public record ReceivingAccount(String bankName, String accountNumber, String accountHolder, String qrImageUrl) {}

    public record Line(String itemName, String period, String meterRoomCode, Integer oldReading, Integer newReading,
                       BigDecimal quantity, String unit, BigDecimal unitPrice, BigDecimal subtotal) {}
}

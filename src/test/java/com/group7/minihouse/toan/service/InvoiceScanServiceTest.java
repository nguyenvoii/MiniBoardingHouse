package com.group7.minihouse.toan.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.group7.minihouse.phi.service.ActivityLogService;
import com.group7.minihouse.shared.entity.Invoice;
import com.group7.minihouse.shared.entity.InvoiceScan;
import com.group7.minihouse.shared.entity.User;
import com.group7.minihouse.shared.exception.BusinessException;
import com.group7.minihouse.shared.storage.FileStorage;
import com.group7.minihouse.toan.repository.InvoiceRepository;
import com.group7.minihouse.toan.repository.InvoiceScanRepository;
import com.group7.minihouse.toan.repository.ToanUserRepository;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class InvoiceScanServiceTest {
    private static final byte[] PNG = {(byte) 0x89, 80, 78, 71, 13, 10, 26, 10};
    private static final String IP = "127.0.0.1";
    private final InvoiceRepository invoices = mock(InvoiceRepository.class);
    private final InvoiceScanRepository scans = mock(InvoiceScanRepository.class);
    private final ToanUserRepository users = mock(ToanUserRepository.class);
    private final ActivityLogService activity = mock(ActivityLogService.class);
    private final Invoice invoice = new Invoice();
    private final User user = new User();
    @TempDir Path directory;
    private InvoiceScanService service;
    private FileStorage storage;

    @BeforeEach
    void setup() {
        storage = new FileStorage(directory.toString());
        service = new InvoiceScanService(invoices, scans, users, storage, activity);
        invoice.setInvoiceId(7);
        invoice.setInvoiceCode("INV-7");
        invoice.setPaymentStatus("UNPAID");
        user.setUserId(12);
        user.setFullName("Nhân viên Thu");
        when(invoices.findByIdForUpdate(7)).thenReturn(Optional.of(invoice));
        when(invoices.existsById(7)).thenReturn(true);
        when(users.findById(12)).thenReturn(Optional.of(user));
        TransactionSynchronizationManager.initSynchronization();
    }

    @AfterEach
    void cleanup() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            complete(TransactionSynchronization.STATUS_ROLLED_BACK);
        }
    }

    @Test
    void savesContentAndUploadMetadataAndRemovesTheFileOnRollback() throws Exception {
        when(scans.save(any(InvoiceScan.class))).thenAnswer(call -> {
            InvoiceScan saved = call.getArgument(0);
            ReflectionTestUtils.setField(saved, "scanId", 4);
            return saved;
        });
        var scan = service.upload(7, PNG, "C:\\fakepath\\Bản ký.jpg", 12, IP);
        var persisted = ArgumentCaptor.forClass(InvoiceScan.class);
        verify(scans).save(persisted.capture());
        when(scans.findByInvoiceInvoiceIdAndScanId(7, 4)).thenReturn(Optional.of(persisted.getValue()));
        when(scans.findByInvoiceInvoiceIdOrderByUploadedAtDescScanIdDesc(7)).thenReturn(List.of(persisted.getValue()));
        assertEquals(4, scan.scanId());
        assertEquals("Bản ký.jpg", scan.originalName());
        assertEquals("Nhân viên Thu", scan.uploadedByName());
        assertEquals(12, scan.uploadedBy());
        assertNotNull(scan.uploadedAt());
        assertEquals("/api/invoices/7/scans/4/file", scan.fileUrl());
        var file = service.file(7, 4);
        assertTrue(file.getFileName().toString().matches("[0-9a-f-]{36}\\.png"));
        assertArrayEquals(PNG, Files.readAllBytes(file));
        assertEquals(List.of(scan), service.list(7));
        verify(activity).log(12, "UPLOAD_INVOICE_SCAN", "Tải ảnh bản ký #4 cho hóa đơn INV-7", IP);

        complete(TransactionSynchronization.STATUS_ROLLED_BACK);
        assertFalse(Files.exists(file));
    }

    @Test
    void rejectsInvalidMagicAndCancelledUploads() {
        byte[] invalid = {(byte) 0x89, 80, 78, 71, 0, 0, 0, 0};
        assertEquals("Chỉ nhận ảnh PNG hoặc JPEG",
                assertThrows(BusinessException.class, () -> service.upload(7, invalid, "gia.png", 12, IP)).getMessage());
        when(scans.countByInvoiceInvoiceId(7)).thenReturn(2);
        assertEquals(HttpStatus.CONFLICT,
                assertThrows(BusinessException.class, () -> service.upload(7, PNG, "ban-ky.png", 12, IP)).getStatus());
        invoice.setPaymentStatus("CANCELLED");
        assertEquals("Hóa đơn đã hủy, không thể tải thêm ảnh bản ký",
                assertThrows(BusinessException.class, () -> service.upload(7, PNG, "ban-ky.png", 12, IP)).getMessage());
        verify(scans, never()).save(any());
        verifyNoInteractions(activity);
    }

    @Test
    void cancelledInvoiceCanReadAndDeleteItsOwnScanAfterCommit() {
        invoice.setPaymentStatus("CANCELLED");
        var saved = new InvoiceScan(invoice, storage.saveSignedScan("invoice-scans", PNG),
                "ban-ky.png", user, LocalDateTime.now());
        ReflectionTestUtils.setField(saved, "scanId", 4);
        when(scans.findByInvoiceInvoiceIdAndScanId(7, 4)).thenReturn(Optional.of(saved));
        when(scans.findByInvoiceInvoiceIdOrderByUploadedAtDescScanIdDesc(7)).thenReturn(List.of(saved));
        when(invoices.findByIdForUpdate(8)).thenReturn(Optional.of(new Invoice()));
        assertEquals(4, service.list(7).get(0).scanId());
        assertEquals(HttpStatus.NOT_FOUND, assertThrows(BusinessException.class, () -> service.file(8, 4)).getStatus());
        assertEquals(HttpStatus.NOT_FOUND, assertThrows(BusinessException.class, () -> service.delete(8, 4, 12, IP)).getStatus());
        var file = service.file(7, 4);
        service.delete(7, 4, 12, IP);
        verify(scans).delete(saved);
        verify(activity).log(12, "DELETE_INVOICE_SCAN", "Xóa ảnh bản ký #4 của hóa đơn INV-7", IP);
        assertTrue(Files.exists(file));
        complete(TransactionSynchronization.STATUS_COMMITTED);
        assertFalse(Files.exists(file));
    }

    private void complete(int status) {
        var callbacks = TransactionSynchronizationManager.getSynchronizations();
        TransactionSynchronizationManager.clearSynchronization();
        callbacks.forEach(callback -> callback.afterCompletion(status));
    }
}

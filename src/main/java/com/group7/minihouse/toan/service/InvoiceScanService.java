package com.group7.minihouse.toan.service;

import com.group7.minihouse.phi.service.ActivityLogService;
import com.group7.minihouse.shared.entity.Invoice;
import com.group7.minihouse.shared.entity.InvoiceScan;
import com.group7.minihouse.shared.exception.BusinessException;
import com.group7.minihouse.shared.storage.FileStorage;
import com.group7.minihouse.toan.repository.InvoiceRepository;
import com.group7.minihouse.toan.repository.InvoiceScanRepository;
import com.group7.minihouse.toan.repository.ToanUserRepository;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.StringUtils;

@Service
public class InvoiceScanService {
    private static final String FOLDER = "invoice-scans";
    private static final int MAX_SCANS = 2;

    public record ScanResponse(Integer scanId, String originalName, LocalDateTime uploadedAt,
                               Integer uploadedBy, String uploadedByName, String fileUrl) {}

    private final InvoiceRepository invoices;
    private final InvoiceScanRepository scans;
    private final ToanUserRepository users;
    private final FileStorage storage;
    private final ActivityLogService activity;

    public InvoiceScanService(InvoiceRepository invoices, InvoiceScanRepository scans, ToanUserRepository users,
                              FileStorage storage, ActivityLogService activity) {
        this.invoices = invoices;
        this.scans = scans;
        this.users = users;
        this.storage = storage;
        this.activity = activity;
    }

    @Transactional
    public ScanResponse upload(Integer invoiceId, byte[] data, String originalName, Integer userId, String ip) {
        Invoice invoice = lockInvoice(invoiceId);
        if ("CANCELLED".equals(invoice.getPaymentStatus())) {
            throw new BusinessException(HttpStatus.CONFLICT, "Hóa đơn đã hủy, không thể tải thêm ảnh bản ký");
        }
        if (scans.countByInvoiceInvoiceId(invoiceId) >= MAX_SCANS) {
            throw new BusinessException(HttpStatus.CONFLICT, "Mỗi hóa đơn lưu tối đa 2 ảnh bản ký tay");
        }
        var user = users.findById(userId).orElseThrow(() -> BusinessException.notFound("Tài khoản người thao tác"));
        String file = storage.saveSignedScan(FOLDER, data);
        deleteFileAfterCompletion(file, TransactionSynchronization.STATUS_ROLLED_BACK);
        var scan = scans.save(new InvoiceScan(invoice, file, baseName(originalName), user, LocalDateTime.now()));
        activity.log(userId, "UPLOAD_INVOICE_SCAN", "Tải ảnh bản ký #" + scan.getScanId()
                + " cho hóa đơn " + invoice.getInvoiceCode(), ip);
        return response(invoiceId, scan);
    }

    @Transactional(readOnly = true)
    public List<ScanResponse> list(Integer invoiceId) {
        if (!invoices.existsById(invoiceId)) {
            throw BusinessException.notFound("Hóa đơn " + invoiceId);
        }
        return scans.findByInvoiceInvoiceIdOrderByUploadedAtDescScanIdDesc(invoiceId).stream()
                .map(scan -> response(invoiceId, scan)).toList();
    }

    @Transactional(readOnly = true)
    public Path file(Integer invoiceId, Integer scanId) {
        return storage.find(FOLDER, findScan(invoiceId, scanId).getFileUrl())
                .orElseThrow(() -> BusinessException.notFound("Ảnh bản ký tay"));
    }

    @Transactional
    public void delete(Integer invoiceId, Integer scanId, Integer userId, String ip) {
        Invoice invoice = lockInvoice(invoiceId);
        InvoiceScan scan = findScan(invoiceId, scanId);
        scans.delete(scan);
        activity.log(userId, "DELETE_INVOICE_SCAN", "Xóa ảnh bản ký #" + scanId
                + " của hóa đơn " + invoice.getInvoiceCode(), ip);
        deleteFileAfterCompletion(scan.getFileUrl(), TransactionSynchronization.STATUS_COMMITTED);
    }

    private Invoice lockInvoice(Integer invoiceId) {
        return invoices.findByIdForUpdate(invoiceId).orElseThrow(() -> BusinessException.notFound("Hóa đơn " + invoiceId));
    }

    private InvoiceScan findScan(Integer invoiceId, Integer scanId) {
        return scans.findByInvoiceInvoiceIdAndScanId(invoiceId, scanId)
                .orElseThrow(() -> BusinessException.notFound("Ảnh bản ký tay"));
    }

    private void deleteFileAfterCompletion(String file, int when) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == when) {
                    storage.delete(FOLDER, file);
                }
            }
        });
    }

    private static ScanResponse response(Integer invoiceId, InvoiceScan scan) {
        return new ScanResponse(scan.getScanId(), scan.getOriginalName(), scan.getUploadedAt(),
                scan.getUploadedBy().getUserId(), scan.getUploadedBy().getFullName(),
                "/api/invoices/" + invoiceId + "/scans/" + scan.getScanId() + "/file");
    }

    private static String baseName(String originalName) {
        String name = originalName == null ? "" : StringUtils.getFilename(originalName.replace('\\', '/')).strip();
        if (name.isEmpty()) {
            return null;
        }
        int end = Math.min(name.length(), 120);
        if (end < name.length() && Character.isHighSurrogate(name.charAt(end - 1))) {
            end--;
        }
        return name.substring(0, end);
    }
}

package com.group7.minihouse.toan.repository;

import com.group7.minihouse.shared.entity.InvoiceScan;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface InvoiceScanRepository extends JpaRepository<InvoiceScan, Integer> {
    int countByInvoiceInvoiceId(Integer invoiceId);

    @EntityGraph(attributePaths = "uploadedBy")
    List<InvoiceScan> findByInvoiceInvoiceIdOrderByUploadedAtDescScanIdDesc(Integer invoiceId);

    Optional<InvoiceScan> findByInvoiceInvoiceIdAndScanId(Integer invoiceId, Integer scanId);
}

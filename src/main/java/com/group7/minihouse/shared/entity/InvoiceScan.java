package com.group7.minihouse.shared.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import org.hibernate.annotations.Nationalized;

@Entity
@Table(name = "invoice_scans")
public class InvoiceScan {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "scan_id")
    private Integer scanId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "invoice_id", nullable = false)
    private Invoice invoice;

    @Nationalized
    @Column(name = "file_url", length = 255, nullable = false)
    private String fileUrl;

    @Nationalized
    @Column(name = "original_name", length = 120)
    private String originalName;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "uploaded_by", nullable = false)
    private User uploadedBy;

    @Column(name = "uploaded_at", nullable = false)
    private LocalDateTime uploadedAt;

    @Nationalized
    @Column(name = "note", length = 255)
    private String note;

    protected InvoiceScan() {}

    public InvoiceScan(Invoice invoice, String fileUrl, String originalName, User uploadedBy, LocalDateTime uploadedAt) {
        this.invoice = invoice;
        this.fileUrl = fileUrl;
        this.originalName = originalName;
        this.uploadedBy = uploadedBy;
        this.uploadedAt = uploadedAt;
    }

    public Integer getScanId() { return scanId; }
    public String getFileUrl() { return fileUrl; }
    public String getOriginalName() { return originalName; }
    public User getUploadedBy() { return uploadedBy; }
    public LocalDateTime getUploadedAt() { return uploadedAt; }
}

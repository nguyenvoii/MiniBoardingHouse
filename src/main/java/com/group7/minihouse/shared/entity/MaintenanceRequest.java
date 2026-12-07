package com.group7.minihouse.shared.entity;

import java.time.LocalDateTime;
import jakarta.persistence.*;
import org.hibernate.annotations.DynamicInsert;

/** Bang `maintenance_requests`. */
@DynamicInsert
@Entity
@Table(name = "maintenance_requests")
public class MaintenanceRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "request_id")
    private Integer requestId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "room_id", nullable = false)
    private Room room;

    @ManyToOne(fetch = FetchType.LAZY, optional = true)
    @JoinColumn(name = "tenant_id")
    private Tenant tenant;

    @Column(name = "category", nullable = false, length = 50)
    private String category;

    @Column(name = "description", nullable = false, columnDefinition = "NVARCHAR(MAX)")
    private String description;

    @Column(name = "issue_photo_url", length = 500)
    private String issuePhotoUrl;

    @Column(name = "priority", nullable = false, length = 20)
    private String priority;

    @Column(name = "status", nullable = false, length = 30)
    private String status;

    @Column(name = "charge_to", nullable = false, length = 10)
    private String chargeTo = "UNDECIDED";

    @Column(name = "charge_reason", columnDefinition = "NVARCHAR(255)")
    private String chargeReason;

    @ManyToOne(fetch = FetchType.LAZY, optional = true)
    @JoinColumn(name = "charge_confirmed_by")
    private User chargeConfirmedBy;

    @Column(name = "charge_confirmed_at")
    private LocalDateTime chargeConfirmedAt;

    @Column(name = "reject_reason", columnDefinition = "NVARCHAR(255)")
    private String rejectReason;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "priced_items", columnDefinition = "NVARCHAR(MAX)")
    private String pricedItems;

    public MaintenanceRequest() {}

    public String getPricedItems() { return pricedItems; }
    public void setPricedItems(String pricedItems) { this.pricedItems = pricedItems; }

    public Integer getRequestId() { return requestId; }
    public void setRequestId(Integer requestId) { this.requestId = requestId; }

    public Room getRoom() { return room; }
    public void setRoom(Room room) { this.room = room; }

    public Tenant getTenant() { return tenant; }
    public void setTenant(Tenant tenant) { this.tenant = tenant; }

    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public String getIssuePhotoUrl() { return issuePhotoUrl; }
    public void setIssuePhotoUrl(String issuePhotoUrl) { this.issuePhotoUrl = issuePhotoUrl; }

    public String getPriority() { return priority; }
    public void setPriority(String priority) { this.priority = priority; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public String getChargeTo() { return chargeTo; }
    public void setChargeTo(String chargeTo) { this.chargeTo = chargeTo; }

    public String getChargeReason() { return chargeReason; }
    public void setChargeReason(String chargeReason) { this.chargeReason = chargeReason; }

    public User getChargeConfirmedBy() { return chargeConfirmedBy; }
    public void setChargeConfirmedBy(User chargeConfirmedBy) { this.chargeConfirmedBy = chargeConfirmedBy; }

    public LocalDateTime getChargeConfirmedAt() { return chargeConfirmedAt; }
    public void setChargeConfirmedAt(LocalDateTime chargeConfirmedAt) { this.chargeConfirmedAt = chargeConfirmedAt; }

    public String getRejectReason() { return rejectReason; }
    public void setRejectReason(String rejectReason) { this.rejectReason = rejectReason; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

}

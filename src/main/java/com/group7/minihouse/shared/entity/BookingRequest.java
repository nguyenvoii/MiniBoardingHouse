package com.group7.minihouse.shared.entity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import jakarta.persistence.*;
import org.hibernate.annotations.DynamicInsert;

/** Bang `booking_requests`. */
@DynamicInsert
@Entity
@Table(name = "booking_requests")
public class BookingRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "booking_id")
    private Integer bookingId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "room_id", nullable = false)
    private Room room;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id")
    private Tenant tenant;

    @Column(name = "expected_start_date", nullable = false)
    private LocalDate expectedStartDate;

    @Column(name = "occupants_count")
    private Integer occupantsCount;

    @Column(name = "deposit_paid", precision = 18, scale = 2)
    private BigDecimal depositPaid;

    @Column(name = "status", nullable = false, length = 20)
    private String status;

    @Column(name = "rejection_reason", length = 255)
    private String rejectionReason;

    /** Kết cục tiền cọc khi hủy/từ chối: REFUNDED, FORFEITED, REFUNDED_WITH_PENALTY (null = chưa xử lý). */
    @Column(name = "deposit_outcome", length = 25)
    private String depositOutcome;

    @Column(name = "deposit_outcome_note", length = 255)
    private String depositOutcomeNote;

    @Column(name = "deposit_outcome_at")
    private java.time.LocalDateTime depositOutcomeAt;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "guest_name", length = 100)
    private String guestName;
    @Column(name = "guest_phone", length = 20)
    private String guestPhone;
    @Column(name = "hold_until")
    private LocalDateTime holdUntil;

    public String getGuestName() { return guestName; }
    public void setGuestName(String guestName) { this.guestName = guestName; }
    public String getGuestPhone() { return guestPhone; }
    public void setGuestPhone(String guestPhone) { this.guestPhone = guestPhone; }
    public LocalDateTime getHoldUntil() { return holdUntil; }
    public void setHoldUntil(LocalDateTime holdUntil) { this.holdUntil = holdUntil; }

    public BookingRequest() {}

    public Integer getBookingId() { return bookingId; }
    public void setBookingId(Integer bookingId) { this.bookingId = bookingId; }

    public Room getRoom() { return room; }
    public void setRoom(Room room) { this.room = room; }

    public Tenant getTenant() { return tenant; }
    public void setTenant(Tenant tenant) { this.tenant = tenant; }

    public LocalDate getExpectedStartDate() { return expectedStartDate; }
    public void setExpectedStartDate(LocalDate expectedStartDate) { this.expectedStartDate = expectedStartDate; }

    public Integer getOccupantsCount() { return occupantsCount; }
    public void setOccupantsCount(Integer occupantsCount) { this.occupantsCount = occupantsCount; }

    public BigDecimal getDepositPaid() { return depositPaid; }
    public void setDepositPaid(BigDecimal depositPaid) { this.depositPaid = depositPaid; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public String getRejectionReason() { return rejectionReason; }
    public void setRejectionReason(String rejectionReason) { this.rejectionReason = rejectionReason; }

    public String getDepositOutcome() { return depositOutcome; }
    public void setDepositOutcome(String depositOutcome) { this.depositOutcome = depositOutcome; }
    public String getDepositOutcomeNote() { return depositOutcomeNote; }
    public void setDepositOutcomeNote(String depositOutcomeNote) { this.depositOutcomeNote = depositOutcomeNote; }
    public java.time.LocalDateTime getDepositOutcomeAt() { return depositOutcomeAt; }
    public void setDepositOutcomeAt(java.time.LocalDateTime depositOutcomeAt) { this.depositOutcomeAt = depositOutcomeAt; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

}

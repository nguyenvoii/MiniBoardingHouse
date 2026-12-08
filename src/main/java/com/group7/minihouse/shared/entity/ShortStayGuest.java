package com.group7.minihouse.shared.entity;

import jakarta.persistence.*;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** Khách lưu trú ngắn hạn (dưới 30 ngày, ví dụ bạn bè qua ở): không tính vào số người ở của phòng. */
@Entity
@Table(name = "short_stay_guests")
public class ShortStayGuest {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "guest_id")
    private Integer guestId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "room_id", nullable = false)
    private Room room;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "contract_id", nullable = false)
    private RentalContract contract;

    @Column(name = "full_name", nullable = false, length = 100)
    private String fullName;

    @Column(name = "identity_number", nullable = false, length = 12)
    private String identityNumber;

    @Column(name = "phone_number", length = 20)
    private String phoneNumber;

    @Column(name = "arrival_date", nullable = false)
    private LocalDate arrivalDate;

    @Column(name = "departure_date", nullable = false)
    private LocalDate departureDate;

    /** STAFF hoặc TENANT. */
    @Column(name = "source", nullable = false, length = 10)
    private String source;

    @Column(name = "created_by_user")
    private Integer createdByUser;

    @Column(name = "created_by_tenant")
    private Integer createdByTenant;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "notified_on")
    private LocalDate notifiedOn;

    @Column(name = "notified_note", length = 255)
    private String notifiedNote;

    @Column(name = "notified_by")
    private Integer notifiedBy;

    @Column(name = "cancelled_at")
    private LocalDateTime cancelledAt;

    @Column(name = "cancel_reason", length = 255)
    private String cancelReason;

    public Integer getGuestId() { return guestId; }
    public Room getRoom() { return room; }
    public void setRoom(Room room) { this.room = room; }
    public RentalContract getContract() { return contract; }
    public void setContract(RentalContract contract) { this.contract = contract; }
    public String getFullName() { return fullName; }
    public void setFullName(String fullName) { this.fullName = fullName; }
    public String getIdentityNumber() { return identityNumber; }
    public void setIdentityNumber(String identityNumber) { this.identityNumber = identityNumber; }
    public String getPhoneNumber() { return phoneNumber; }
    public void setPhoneNumber(String phoneNumber) { this.phoneNumber = phoneNumber; }
    public LocalDate getArrivalDate() { return arrivalDate; }
    public void setArrivalDate(LocalDate arrivalDate) { this.arrivalDate = arrivalDate; }
    public LocalDate getDepartureDate() { return departureDate; }
    public void setDepartureDate(LocalDate departureDate) { this.departureDate = departureDate; }
    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }
    public Integer getCreatedByUser() { return createdByUser; }
    public void setCreatedByUser(Integer createdByUser) { this.createdByUser = createdByUser; }
    public Integer getCreatedByTenant() { return createdByTenant; }
    public void setCreatedByTenant(Integer createdByTenant) { this.createdByTenant = createdByTenant; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDate getNotifiedOn() { return notifiedOn; }
    public void setNotifiedOn(LocalDate notifiedOn) { this.notifiedOn = notifiedOn; }
    public String getNotifiedNote() { return notifiedNote; }
    public void setNotifiedNote(String notifiedNote) { this.notifiedNote = notifiedNote; }
    public Integer getNotifiedBy() { return notifiedBy; }
    public void setNotifiedBy(Integer notifiedBy) { this.notifiedBy = notifiedBy; }
    public LocalDateTime getCancelledAt() { return cancelledAt; }
    public void setCancelledAt(LocalDateTime cancelledAt) { this.cancelledAt = cancelledAt; }
    public String getCancelReason() { return cancelReason; }
    public void setCancelReason(String cancelReason) { this.cancelReason = cancelReason; }
}

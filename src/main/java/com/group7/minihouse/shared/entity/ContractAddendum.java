package com.group7.minihouse.shared.entity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import jakarta.persistence.*;
import org.hibernate.annotations.Nationalized;

/** Phụ lục của một hợp đồng thuê phòng. */
@Entity
@Table(name = "contract_addenda", uniqueConstraints = @UniqueConstraint(
        name = "UQ_contract_addenda_contract_no", columnNames = {"contract_id", "addendum_no"}))
public class ContractAddendum {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "addendum_id")
    private Integer addendumId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "contract_id", nullable = false)
    private RentalContract contract;

    @Column(name = "addendum_no", nullable = false)
    private Integer addendumNo;

    @Column(name = "type", nullable = false, length = 10)
    private String type;

    @Column(name = "new_end_date")
    private LocalDate newEndDate;

    @Column(name = "new_monthly_rent", precision = 18, scale = 2)
    private BigDecimal newMonthlyRent;

    @Column(name = "new_electric_price", precision = 18, scale = 2)
    private BigDecimal newElectricPrice;

    @Column(name = "new_water_price", precision = 18, scale = 2)
    private BigDecimal newWaterPrice;

    @Column(name = "effective_from")
    private LocalDate effectiveFrom;

    @Nationalized
    @Column(name = "note", length = 500)
    private String note;

    @Column(name = "status", nullable = false, length = 25)
    private String status;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "created_by")
    private User createdBy;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "signed_at")
    private LocalDateTime signedAt;

    public Integer getAddendumId() { return addendumId; }
    public void setAddendumId(Integer addendumId) { this.addendumId = addendumId; }
    public RentalContract getContract() { return contract; }
    public void setContract(RentalContract contract) { this.contract = contract; }
    public Integer getAddendumNo() { return addendumNo; }
    public void setAddendumNo(Integer addendumNo) { this.addendumNo = addendumNo; }
    public String getType() { return type; }
    public void setType(String type) { this.type = type; }
    public LocalDate getNewEndDate() { return newEndDate; }
    public void setNewEndDate(LocalDate newEndDate) { this.newEndDate = newEndDate; }
    public BigDecimal getNewMonthlyRent() { return newMonthlyRent; }
    public void setNewMonthlyRent(BigDecimal newMonthlyRent) { this.newMonthlyRent = newMonthlyRent; }

    public BigDecimal getNewElectricPrice() { return newElectricPrice; }
    public void setNewElectricPrice(BigDecimal newElectricPrice) { this.newElectricPrice = newElectricPrice; }

    public BigDecimal getNewWaterPrice() { return newWaterPrice; }
    public void setNewWaterPrice(BigDecimal newWaterPrice) { this.newWaterPrice = newWaterPrice; }
    public LocalDate getEffectiveFrom() { return effectiveFrom; }
    public void setEffectiveFrom(LocalDate effectiveFrom) { this.effectiveFrom = effectiveFrom; }
    public String getNote() { return note; }
    public void setNote(String note) { this.note = note; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public User getCreatedBy() { return createdBy; }
    public void setCreatedBy(User createdBy) { this.createdBy = createdBy; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getSignedAt() { return signedAt; }
    public void setSignedAt(LocalDateTime signedAt) { this.signedAt = signedAt; }
}

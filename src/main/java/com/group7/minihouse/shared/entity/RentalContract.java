package com.group7.minihouse.shared.entity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import jakarta.persistence.*;
import org.hibernate.annotations.DynamicInsert;
import org.hibernate.annotations.Nationalized;

/** Bang `rental_contracts`. */
@DynamicInsert
@Entity
@Table(name = "rental_contracts")
public class RentalContract {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "contract_id")
    private Integer contractId;

    @Column(name = "contract_code", nullable = false, unique = true, length = 50)
    private String contractCode;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "room_id", nullable = false)
    private Room room;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @ManyToOne(fetch = FetchType.LAZY, optional = true)
    @JoinColumn(name = "template_id")
    private ContractTemplate template;

    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    @Column(name = "temp_residence_registered_on")
    private LocalDate tempResidenceRegisteredOn;

    @Column(name = "temp_residence_move_in_on")
    private LocalDate tempResidenceMoveInOn;

    public LocalDate getTempResidenceRegisteredOn() { return tempResidenceRegisteredOn; }
    public void setTempResidenceRegisteredOn(LocalDate value) { this.tempResidenceRegisteredOn = value; }
    public LocalDate getTempResidenceMoveInOn() { return tempResidenceMoveInOn; }
    public void setTempResidenceMoveInOn(LocalDate value) { this.tempResidenceMoveInOn = value; }

    @Column(name = "temp_residence_exempt")
    private Boolean tempResidenceExempt;

    @Column(name = "temp_residence_note", length = 255)
    private String tempResidenceNote;

    /** Ngày đã nhắc người thuê tự đăng ký tạm trú: tự ghi khi người thuê ký hợp đồng (hợp đồng có điều khoản này). */
    @Column(name = "residence_reminded_on")
    private java.time.LocalDate residenceRemindedOn;

    public java.time.LocalDate getResidenceRemindedOn() { return residenceRemindedOn; }
    public void setResidenceRemindedOn(java.time.LocalDate value) { this.residenceRemindedOn = value; }
    public Boolean getTempResidenceExempt() { return tempResidenceExempt; }
    public void setTempResidenceExempt(Boolean value) { this.tempResidenceExempt = value; }
    public String getTempResidenceNote() { return tempResidenceNote; }
    public void setTempResidenceNote(String value) { this.tempResidenceNote = value; }

    @Column(name = "end_date", nullable = false)
    private LocalDate endDate;

    @Column(name = "handover_date")
    private LocalDate handoverDate;

    @Column(name = "moved_in_on")
    private LocalDate movedInOn;

    @Column(name = "actual_end_date")
    private LocalDate actualEndDate;

    @Column(name = "monthly_rent_price", nullable = false, precision = 18, scale = 2)
    private BigDecimal monthlyRentPrice;

    @Column(name = "deposit_amount", nullable = false, precision = 18, scale = 2)
    private BigDecimal depositAmount;

    @Column(name = "payment_cycle_months", nullable = false)
    private Integer paymentCycleMonths;

    @Column(name = "payment_due_day", nullable = false)
    private Integer paymentDueDay;

    @Column(name = "payment_method", length = 20)
    private String paymentMethod;

    @Column(name = "late_fee_per_day", precision = 18, scale = 2)
    private BigDecimal lateFeePerDay;

    @Column(name = "electric_terms", length = 255)
    private String electricTerms;

    @Column(name = "water_terms", length = 255)
    private String waterTerms;

    /** Đơn giá điện/nước ghi trong hợp đồng; null = dùng bảng giá của khu (hợp đồng lập trước patch 32). */
    @Column(name = "electric_unit_price", precision = 18, scale = 2)
    private BigDecimal electricUnitPrice;

    @Column(name = "water_unit_price", precision = 18, scale = 2)
    private BigDecimal waterUnitPrice;

    @Column(name = "electric_mode", nullable = false, length = 12)
    private String electricMode = "BY_METER";

    @Column(name = "water_mode", nullable = false, length = 12)
    private String waterMode = "BY_METER";

    @Column(name = "water_fixed_price", precision = 18, scale = 2)
    private BigDecimal waterFixedPrice;

    @Column(name = "rent_increase_notice_days", nullable = false)
    private Integer rentIncreaseNoticeDays = 30;

    @Column(name = "handover_electric_meter")
    private Integer handoverElectricMeter;

    @Column(name = "handover_water_meter")
    private Integer handoverWaterMeter;

    @Column(name = "service_terms", length = 255)
    private String serviceTerms;

    @Column(name = "deposit_refund_conditions", columnDefinition = "NVARCHAR(MAX)")
    private String depositRefundConditions;

    @Column(name = "digital_signature_url", length = 500)
    private String digitalSignatureUrl;

    @Column(name = "pdf_contract_url", length = 500)
    private String pdfContractUrl;

    @Nationalized
    @Column(name = "status", nullable = false, length = 21)
    private String status;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    public RentalContract() {}

    public Integer getContractId() { return contractId; }
    public void setContractId(Integer contractId) { this.contractId = contractId; }

    public String getContractCode() { return contractCode; }
    public void setContractCode(String contractCode) { this.contractCode = contractCode; }

    public Room getRoom() { return room; }
    public void setRoom(Room room) { this.room = room; }

    public Tenant getTenant() { return tenant; }
    public void setTenant(Tenant tenant) { this.tenant = tenant; }

    public ContractTemplate getTemplate() { return template; }
    public void setTemplate(ContractTemplate template) { this.template = template; }

    public LocalDate getStartDate() { return startDate; }
    public void setStartDate(LocalDate startDate) { this.startDate = startDate; }

    public LocalDate getEndDate() { return endDate; }
    public void setEndDate(LocalDate endDate) { this.endDate = endDate; }
    public LocalDate getHandoverDate() { return handoverDate; }
    public void setHandoverDate(LocalDate handoverDate) { this.handoverDate = handoverDate; }
    public LocalDate getMovedInOn() { return movedInOn; }
    public void setMovedInOn(LocalDate movedInOn) { this.movedInOn = movedInOn; }
    public LocalDate getActualEndDate() { return actualEndDate; }
    public void setActualEndDate(LocalDate actualEndDate) { this.actualEndDate = actualEndDate; }

    public BigDecimal getMonthlyRentPrice() { return monthlyRentPrice; }
    public void setMonthlyRentPrice(BigDecimal monthlyRentPrice) { this.monthlyRentPrice = monthlyRentPrice; }

    public BigDecimal getDepositAmount() { return depositAmount; }
    public void setDepositAmount(BigDecimal depositAmount) { this.depositAmount = depositAmount; }

    public Integer getPaymentCycleMonths() { return paymentCycleMonths; }
    public void setPaymentCycleMonths(Integer paymentCycleMonths) { this.paymentCycleMonths = paymentCycleMonths; }

    public Integer getPaymentDueDay() { return paymentDueDay; }
    public void setPaymentDueDay(Integer paymentDueDay) { this.paymentDueDay = paymentDueDay; }
    public String getPaymentMethod() { return paymentMethod; }
    public void setPaymentMethod(String paymentMethod) { this.paymentMethod = paymentMethod; }

    public BigDecimal getLateFeePerDay() { return lateFeePerDay; }
    public void setLateFeePerDay(BigDecimal lateFeePerDay) { this.lateFeePerDay = lateFeePerDay; }

    public String getElectricTerms() { return electricTerms; }
    public void setElectricTerms(String electricTerms) { this.electricTerms = electricTerms; }

    public String getWaterTerms() { return waterTerms; }
    public void setWaterTerms(String waterTerms) { this.waterTerms = waterTerms; }

    public BigDecimal getElectricUnitPrice() { return electricUnitPrice; }
    public void setElectricUnitPrice(BigDecimal electricUnitPrice) { this.electricUnitPrice = electricUnitPrice; }

    public BigDecimal getWaterUnitPrice() { return waterUnitPrice; }
    public void setWaterUnitPrice(BigDecimal waterUnitPrice) { this.waterUnitPrice = waterUnitPrice; }

    public String getElectricMode() { return electricMode; }
    public void setElectricMode(String electricMode) { this.electricMode = electricMode; }

    public String getWaterMode() { return waterMode; }
    public void setWaterMode(String waterMode) { this.waterMode = waterMode; }

    public BigDecimal getWaterFixedPrice() { return waterFixedPrice; }
    public void setWaterFixedPrice(BigDecimal waterFixedPrice) { this.waterFixedPrice = waterFixedPrice; }

    public Integer getRentIncreaseNoticeDays() { return rentIncreaseNoticeDays; }
    public void setRentIncreaseNoticeDays(Integer rentIncreaseNoticeDays) { this.rentIncreaseNoticeDays = rentIncreaseNoticeDays; }

    public Integer getHandoverElectricMeter() { return handoverElectricMeter; }
    public void setHandoverElectricMeter(Integer handoverElectricMeter) { this.handoverElectricMeter = handoverElectricMeter; }

    public Integer getHandoverWaterMeter() { return handoverWaterMeter; }
    public void setHandoverWaterMeter(Integer handoverWaterMeter) { this.handoverWaterMeter = handoverWaterMeter; }

    public String getServiceTerms() { return serviceTerms; }
    public void setServiceTerms(String serviceTerms) { this.serviceTerms = serviceTerms; }

    public String getDepositRefundConditions() { return depositRefundConditions; }
    public void setDepositRefundConditions(String depositRefundConditions) { this.depositRefundConditions = depositRefundConditions; }

    public String getDigitalSignatureUrl() { return digitalSignatureUrl; }
    public void setDigitalSignatureUrl(String digitalSignatureUrl) { this.digitalSignatureUrl = digitalSignatureUrl; }

    public String getPdfContractUrl() { return pdfContractUrl; }
    public void setPdfContractUrl(String pdfContractUrl) { this.pdfContractUrl = pdfContractUrl; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

}

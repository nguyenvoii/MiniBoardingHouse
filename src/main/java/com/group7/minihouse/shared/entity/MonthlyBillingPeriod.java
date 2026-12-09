package com.group7.minihouse.shared.entity;

import java.time.LocalDateTime;
import jakarta.persistence.*;
import org.hibernate.annotations.DynamicInsert;

/** Bang `monthly_billing_periods`. */
@DynamicInsert
@Entity
@Table(name = "monthly_billing_periods")
public class MonthlyBillingPeriod {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "billing_period_id")
    private Integer billingPeriodId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "property_id", nullable = false)
    private Property property;

    @Column(name = "month_year", nullable = false, length = 7)
    private String monthYear;

    @Enumerated(EnumType.STRING)
    @Column(name = "rent_billing_mode", nullable = false, length = 10)
    private RentBillingMode rentBillingMode = RentBillingMode.ARREARS;

    public RentBillingMode getRentBillingMode() { return rentBillingMode; }
    public void setRentBillingMode(RentBillingMode mode) { this.rentBillingMode = mode; }

    @Column(name = "creation_date", nullable = false)
    private LocalDateTime creationDate;

    @Column(name = "status", nullable = false, length = 20)
    private String status;

    /** Tổng tiền trên hóa đơn của điện lực trong kỳ (tùy chọn), để đối chiếu với tiền điện đã thu. */
    @Column(name = "utility_provider_bill", precision = 18, scale = 2)
    private java.math.BigDecimal utilityProviderBill;

    public MonthlyBillingPeriod() {}

    public Integer getBillingPeriodId() { return billingPeriodId; }
    public void setBillingPeriodId(Integer billingPeriodId) { this.billingPeriodId = billingPeriodId; }

    public Property getProperty() { return property; }
    public void setProperty(Property property) { this.property = property; }

    public String getMonthYear() { return monthYear; }
    public void setMonthYear(String monthYear) { this.monthYear = monthYear; }

    public LocalDateTime getCreationDate() { return creationDate; }
    public void setCreationDate(LocalDateTime creationDate) { this.creationDate = creationDate; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public java.math.BigDecimal getUtilityProviderBill() { return utilityProviderBill; }
    public void setUtilityProviderBill(java.math.BigDecimal utilityProviderBill) { this.utilityProviderBill = utilityProviderBill; }

}

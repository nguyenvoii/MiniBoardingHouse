package com.group7.minihouse.shared.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import jakarta.persistence.*;
import org.hibernate.annotations.DynamicInsert;
import org.hibernate.annotations.Nationalized;

/** Bang `properties`. */
@DynamicInsert
@Entity
@Table(name = "properties")
public class Property {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "property_id")
    private Integer propertyId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "landlord_id", nullable = false)
    private User landlord;

    @Column(name = "property_name", nullable = false, length = 150)
    private String propertyName;

    @Column(name = "address", nullable = false, length = 255)
    private String address;

    @Column(name = "total_floors")
    private Integer totalFloors;

    @Column(name = "support_phone", length = 20)
    private String supportPhone;

    @Nationalized
    @Column(name = "landlord_name", length = 100)
    private String landlordName;

    @Nationalized
    @Column(name = "landlord_address", length = 255)
    private String landlordAddress;

    @Column(name = "landlord_identity_number", length = 20)
    private String landlordIdentityNumber;

    @Column(name = "landlord_phone", length = 20)
    private String landlordPhone;

    @Nationalized
    @Column(name = "house_rules", columnDefinition = "NVARCHAR(MAX)")
    private String houseRules;

    @Nationalized
    @Column(name = "default_electric_terms", length = 255)
    private String defaultElectricTerms;

    @Nationalized
    @Column(name = "default_water_terms", length = 255)
    private String defaultWaterTerms;

    @Column(name = "electric_mode", nullable = false, length = 12)
    private String electricMode = "BY_METER";

    @Column(name = "water_mode", nullable = false, length = 12)
    private String waterMode = "BY_METER";

    @Column(name = "water_fixed_price", precision = 18, scale = 2)
    private BigDecimal waterFixedPrice;

    @Column(name = "shared_allocation", nullable = false, length = 12)
    private String sharedAllocation = "PER_RESIDENT";

    public String getDefaultElectricTerms() { return defaultElectricTerms; }
    public void setDefaultElectricTerms(String v) { this.defaultElectricTerms = v; }
    public String getDefaultWaterTerms() { return defaultWaterTerms; }
    public void setDefaultWaterTerms(String v) { this.defaultWaterTerms = v; }

    public String getElectricMode() { return electricMode; }
    public void setElectricMode(String electricMode) { this.electricMode = electricMode; }

    public String getWaterMode() { return waterMode; }
    public void setWaterMode(String waterMode) { this.waterMode = waterMode; }

    public BigDecimal getWaterFixedPrice() { return waterFixedPrice; }
    public void setWaterFixedPrice(BigDecimal waterFixedPrice) { this.waterFixedPrice = waterFixedPrice; }

    public String getSharedAllocation() { return sharedAllocation; }
    public void setSharedAllocation(String sharedAllocation) { this.sharedAllocation = sharedAllocation; }

    @Enumerated(EnumType.STRING)
    @Column(name = "rent_billing_mode", nullable = false, length = 10)
    private RentBillingMode rentBillingMode = RentBillingMode.ARREARS;

    @Column(name = "refund_unused_rent", nullable = false)
    private boolean refundUnusedRent = true;

    public RentBillingMode getRentBillingMode() { return rentBillingMode; }
    public void setRentBillingMode(RentBillingMode mode) { this.rentBillingMode = mode; }
    public boolean isRefundUnusedRent() { return refundUnusedRent; }
    public void setRefundUnusedRent(boolean refundUnusedRent) { this.refundUnusedRent = refundUnusedRent; }

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    public Property() {}

    public Integer getPropertyId() { return propertyId; }
    public void setPropertyId(Integer propertyId) { this.propertyId = propertyId; }

    public User getLandlord() { return landlord; }
    public void setLandlord(User landlord) { this.landlord = landlord; }

    public String getPropertyName() { return propertyName; }
    public void setPropertyName(String propertyName) { this.propertyName = propertyName; }

    public String getAddress() { return address; }
    public void setAddress(String address) { this.address = address; }

    public Integer getTotalFloors() { return totalFloors; }
    public void setTotalFloors(Integer totalFloors) { this.totalFloors = totalFloors; }

    public String getSupportPhone() { return supportPhone; }
    public void setSupportPhone(String supportPhone) { this.supportPhone = supportPhone; }
    public String getLandlordName() { return landlordName; }
    public void setLandlordName(String landlordName) { this.landlordName = landlordName; }
    public String getLandlordAddress() { return landlordAddress; }
    public void setLandlordAddress(String landlordAddress) { this.landlordAddress = landlordAddress; }
    public String getLandlordIdentityNumber() { return landlordIdentityNumber; }
    public void setLandlordIdentityNumber(String landlordIdentityNumber) { this.landlordIdentityNumber = landlordIdentityNumber; }
    public String getLandlordPhone() { return landlordPhone; }
    public void setLandlordPhone(String landlordPhone) { this.landlordPhone = landlordPhone; }
    public String getHouseRules() { return houseRules; }
    public void setHouseRules(String houseRules) { this.houseRules = houseRules; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

}

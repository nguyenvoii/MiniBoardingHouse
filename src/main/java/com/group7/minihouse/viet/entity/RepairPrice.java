package com.group7.minihouse.viet.entity;

import com.group7.minihouse.shared.entity.IncidentCategory;
import jakarta.persistence.*;
import java.math.BigDecimal;

@Entity
@Table(name = "repair_prices")
public class RepairPrice {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "price_id")
    private Integer priceId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "category_id", nullable = false)
    private IncidentCategory category;

    @Column(name = "item_name", nullable = false, columnDefinition = "NVARCHAR(120)")
    private String name;

    @Column(name = "unit_price", nullable = false, precision = 14, scale = 0)
    private BigDecimal unitPrice;

    @Column(name = "unit", nullable = false, columnDefinition = "NVARCHAR(20)")
    private String unit;

    @Column(name = "payer", nullable = false, length = 10)
    private String payer;

    @Column(name = "is_active", nullable = false)
    private boolean active;

    public Integer getPriceId() { return priceId; }
    public void setPriceId(Integer priceId) { this.priceId = priceId; }

    public IncidentCategory getCategory() { return category; }
    public void setCategory(IncidentCategory category) { this.category = category; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public BigDecimal getUnitPrice() { return unitPrice; }
    public void setUnitPrice(BigDecimal unitPrice) { this.unitPrice = unitPrice; }

    public String getUnit() { return unit; }
    public void setUnit(String unit) { this.unit = unit; }

    public String getPayer() { return payer; }
    public void setPayer(String payer) { this.payer = payer; }

    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
}

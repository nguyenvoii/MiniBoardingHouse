package com.group7.minihouse.phi.service;

import com.group7.minihouse.phi.repository.ContractAddendumRepository;
import com.group7.minihouse.shared.entity.ContractAddendum;
import com.group7.minihouse.shared.entity.RentalContract;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.springframework.stereotype.Service;

@Service
public class ContractPricing {

    private final ContractAddendumRepository addenda;

    public ContractPricing(ContractAddendumRepository addenda) {
        this.addenda = addenda;
    }

    /** Đơn giá điện hiệu lực ngày {@code day}: phụ lục đổi giá đã ký, rồi giá ghi trên hợp đồng, rồi {@code planPrice} (bảng giá khu, có thể null). */
    public BigDecimal electricOn(RentalContract c, LocalDate day, BigDecimal planPrice) {
        return utilityOn(c, day, c.getElectricUnitPrice(), planPrice, ContractAddendum::getNewElectricPrice);
    }

    public BigDecimal waterOn(RentalContract c, LocalDate day, BigDecimal planPrice) {
        return utilityOn(c, day, c.getWaterUnitPrice(), planPrice, ContractAddendum::getNewWaterPrice);
    }

    /** Hợp đồng đã ghi cả hai đơn giá điện nước, không cần bảng giá của khu. */
    public static boolean hasOwnUtilityPrices(RentalContract c) {
        return c.getElectricUnitPrice() != null && c.getWaterUnitPrice() != null;
    }

    private BigDecimal utilityOn(RentalContract c, LocalDate day, BigDecimal contractPrice, BigDecimal planPrice,
                                 java.util.function.Function<ContractAddendum, BigDecimal> field) {
        if (c.getContractId() != null) {
            for (ContractAddendum a : addenda.findByContractContractIdAndTypeAndStatusAndEffectiveFromLessThanEqualOrderByEffectiveFromDescAddendumNoDesc(
                    c.getContractId(), "PRICE", "SIGNED", day)) {
                if (field.apply(a) != null) {
                    return field.apply(a);
                }
            }
        }
        return contractPrice != null ? contractPrice : planPrice;
    }

    public BigDecimal rentOn(RentalContract c, LocalDate day) {
        return addenda.findFirstByContractContractIdAndTypeAndStatusAndEffectiveFromLessThanEqualOrderByEffectiveFromDescAddendumNoDesc(
                        c.getContractId(), "PRICE", "SIGNED", day)
                .map(ContractAddendum::getNewMonthlyRent)
                .orElseGet(c::getMonthlyRentPrice);
    }
}

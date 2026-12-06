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

    public BigDecimal rentOn(RentalContract c, LocalDate day) {
        return addenda.findFirstByContractContractIdAndTypeAndStatusAndEffectiveFromLessThanEqualOrderByEffectiveFromDescAddendumNoDesc(
                        c.getContractId(), "PRICE", "SIGNED", day)
                .map(ContractAddendum::getNewMonthlyRent)
                .orElseGet(c::getMonthlyRentPrice);
    }
}

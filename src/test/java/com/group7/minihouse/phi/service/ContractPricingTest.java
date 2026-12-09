package com.group7.minihouse.phi.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.group7.minihouse.phi.repository.ContractAddendumRepository;
import com.group7.minihouse.shared.entity.ContractAddendum;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import org.junit.jupiter.api.Test;

class ContractPricingTest {

    @Test
    void rentOn_chonDungPhuLuc() {
        var repository = mock(ContractAddendumRepository.class);
        var pricing = new ContractPricing(repository);
        var contract = ContractFixtures.completeContract();
        contract.setContractId(100);
        LocalDate january = LocalDate.of(2027, 1, 1);
        LocalDate march = january.plusMonths(2);
        var changes = List.of(
                price(1, january, "3200000", "SIGNED"),
                price(2, march, "3400000", "SIGNED"),
                price(3, march, "3500000", "SIGNED"),
                price(4, march, "3600000", "PENDING_LANDLORD_SIGN"));
        when(repository.findFirstByContractContractIdAndTypeAndStatusAndEffectiveFromLessThanEqualOrderByEffectiveFromDescAddendumNoDesc(
                eq(100), eq("PRICE"), eq("SIGNED"), any(LocalDate.class))).thenAnswer(inv -> {
                    LocalDate day = inv.getArgument(3);
                    return changes.stream().filter(a -> a.getType().equals(inv.getArgument(1)))
                            .filter(a -> a.getStatus().equals(inv.getArgument(2)))
                            .filter(a -> !a.getEffectiveFrom().isAfter(day))
                            .max(Comparator.comparing(ContractAddendum::getEffectiveFrom)
                                    .thenComparing(ContractAddendum::getAddendumNo));
                });

        assertEquals(new BigDecimal("3000000"), pricing.rentOn(contract, january.minusDays(1)));
        assertEquals(new BigDecimal("3200000"), pricing.rentOn(contract, january));
        assertEquals(new BigDecimal("3200000"), pricing.rentOn(contract, march.minusDays(1)));
        assertEquals(new BigDecimal("3500000"), pricing.rentOn(contract, march));
        assertEquals(new BigDecimal("3500000"), pricing.rentOn(contract, march.plusDays(1)));
    }

    @Test
    void giaDienNuoc_phuLucRoiHopDongRoiBangGiaKhu() {
        var repository = mock(ContractAddendumRepository.class);
        var pricing = new ContractPricing(repository);
        var contract = ContractFixtures.completeContract();
        contract.setContractId(100);
        LocalDate march = LocalDate.of(2027, 3, 1);
        // phụ lục mới nhất chỉ đổi giá điện, phụ lục trước đó đổi giá nước: mỗi giá lấy phụ lục gần nhất có ghi giá đó
        var newest = price(2, march, "3000000", "SIGNED");
        newest.setNewElectricPrice(new BigDecimal("4200"));
        var older = price(1, LocalDate.of(2027, 1, 1), "3000000", "SIGNED");
        older.setNewWaterPrice(new BigDecimal("18000"));
        when(repository.findByContractContractIdAndTypeAndStatusAndEffectiveFromLessThanEqualOrderByEffectiveFromDescAddendumNoDesc(
                eq(100), eq("PRICE"), eq("SIGNED"), eq(march))).thenReturn(List.of(newest, older));

        assertEquals(new BigDecimal("4200"), pricing.electricOn(contract, march, new BigDecimal("3500")));
        assertEquals(new BigDecimal("18000"), pricing.waterOn(contract, march, new BigDecimal("15000")));
        // chưa có phụ lục: giá ghi trên hợp đồng (3800 / 16000 trong dữ liệu mẫu), rồi mới đến bảng giá khu
        LocalDate before = LocalDate.of(2026, 12, 1);
        assertEquals(new BigDecimal("3800"), pricing.electricOn(contract, before, new BigDecimal("3500")));
        contract.setElectricUnitPrice(null);
        assertEquals(new BigDecimal("3500"), pricing.electricOn(contract, before, new BigDecimal("3500")));
        assertEquals(null, pricing.electricOn(contract, before, null));
    }

    private static ContractAddendum price(int no, LocalDate day, String rent, String status) {
        var addendum = new ContractAddendum();
        addendum.setType("PRICE");
        addendum.setAddendumNo(no);
        addendum.setEffectiveFrom(day);
        addendum.setNewMonthlyRent(new BigDecimal(rent));
        addendum.setStatus(status);
        return addendum;
    }
}

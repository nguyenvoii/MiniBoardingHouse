package com.group7.minihouse.phi.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.group7.minihouse.shared.entity.RentalContract;
import java.math.BigDecimal;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class ContractCompletenessTest {

    @Test
    void hopDongDu_duocDeTrongNgayBanGiaoVaCoTheKhongThuCoc() {
        var contract = ContractFixtures.completeContract();
        contract.setDepositAmount(BigDecimal.ZERO);

        assertEquals(List.of(), ContractCompleteness.missing(contract));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("com.group7.minihouse.phi.service.ContractFixtures#missingFields")
    void thieuTungMuc_traDungNhan(String label, Consumer<RentalContract> remove) {
        var contract = ContractFixtures.completeContract();
        remove.accept(contract);

        assertEquals(List.of(label), ContractCompleteness.missing(contract));
    }
}

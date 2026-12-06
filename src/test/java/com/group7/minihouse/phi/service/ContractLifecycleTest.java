package com.group7.minihouse.phi.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.group7.minihouse.shared.entity.RentalContract;
import com.group7.minihouse.shared.exception.BusinessException;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class ContractLifecycleTest {

    private static final Map<String, Set<String>> EXPECTED = Map.of(
            "DRAFT", Set.of("PENDING_TENANT_SIGN", "CANCELLED"),
            "PENDING_TENANT_SIGN", Set.of("PENDING_LANDLORD_SIGN", "CHANGE_REQUESTED", "CANCELLED"),
            "CHANGE_REQUESTED", Set.of("PENDING_TENANT_SIGN", "CANCELLED"),
            "PENDING_LANDLORD_SIGN", Set.of("ACTIVE", "CANCELLED"),
            "ACTIVE", Set.of("EXPIRING_SOON", "EXPIRED", "TERMINATED"),
            "EXPIRING_SOON", Set.of("ACTIVE", "EXPIRED", "TERMINATED"),
            "EXPIRED", Set.of("ACTIVE", "TERMINATED"),
            "TERMINATED", Set.of(),
            "CANCELLED", Set.of());

    @Test
    void moiCapTrongBang_duocPhep() {
        for (String from : EXPECTED.keySet()) {
            for (String to : EXPECTED.keySet()) {
                if (from.equals(to) || !EXPECTED.get(from).contains(to)) {
                    continue;
                }
                String pair = from + " -> " + to;
                RentalContract contract = new RentalContract();
                contract.setStatus(from);

                assertTrue(ContractLifecycle.canMove(from, to), pair);
                ContractLifecycle.move(contract, to);
                assertEquals(to, contract.getStatus(), pair);
            }
        }
    }

    @Test
    void moiCapNgoaiBang_nemConflict() {
        for (String from : EXPECTED.keySet()) {
            for (String to : EXPECTED.keySet()) {
                if (from.equals(to) || EXPECTED.get(from).contains(to)) {
                    continue;
                }
                String pair = from + " -> " + to;
                RentalContract contract = new RentalContract();
                contract.setStatus(from);

                assertFalse(ContractLifecycle.canMove(from, to), pair);
                BusinessException error = assertThrows(BusinessException.class,
                        () -> ContractLifecycle.move(contract, to), pair);
                assertEquals(HttpStatus.CONFLICT, error.getStatus(), pair);
                assertEquals("Hợp đồng không thể chuyển từ " + from + " sang " + to, error.getMessage(), pair);
                assertEquals(from, contract.getStatus(), pair);
            }
        }
    }

    @Test
    void move_datStatusVaKhongDoiGiMacKhiBiTuChoi() {
        RentalContract contract = new RentalContract();
        contract.setStatus("EXPIRING_SOON");

        ContractLifecycle.move(contract, "ACTIVE");
        assertEquals("ACTIVE", contract.getStatus());

        // Dùng chuỗi cùng nội dung nhưng khác tham chiếu để phát hiện việc gán lại.
        String active = contract.getStatus();
        ContractLifecycle.move(contract, new String(active));
        assertSame(active, contract.getStatus());

        assertThrows(BusinessException.class, () -> ContractLifecycle.move(contract, "CANCELLED"));
        assertEquals("ACTIVE", contract.getStatus());
    }
}

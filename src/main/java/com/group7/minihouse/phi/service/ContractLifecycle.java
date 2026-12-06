package com.group7.minihouse.phi.service;

import com.group7.minihouse.shared.entity.RentalContract;
import com.group7.minihouse.shared.exception.BusinessException;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.http.HttpStatus;

/** Quy tắc chuyển trạng thái hợp đồng thuê phòng. */
public final class ContractLifecycle {

    static final Map<String, Set<String>> ALLOWED = Map.of(
            "DRAFT", Set.of("PENDING_TENANT_SIGN", "CANCELLED"),
            "PENDING_TENANT_SIGN", Set.of("PENDING_LANDLORD_SIGN", "CHANGE_REQUESTED", "CANCELLED"),
            "CHANGE_REQUESTED", Set.of("PENDING_TENANT_SIGN", "CANCELLED"),
            "PENDING_LANDLORD_SIGN", Set.of("ACTIVE", "CANCELLED"),
            "ACTIVE", Set.of("EXPIRING_SOON", "EXPIRED", "TERMINATED"),
            "EXPIRING_SOON", Set.of("ACTIVE", "EXPIRED", "TERMINATED"),
            "EXPIRED", Set.of("ACTIVE", "TERMINATED"),
            "TERMINATED", Set.of(),
            "CANCELLED", Set.of());

    public static final Set<String> PRE_EFFECTIVE =
            Set.of("DRAFT", "PENDING_TENANT_SIGN", "CHANGE_REQUESTED", "PENDING_LANDLORD_SIGN");
    public static final Set<String> OCCUPYING_ALL;

    static {
        Set<String> occupying = new HashSet<>(PRE_EFFECTIVE);
        occupying.addAll(Set.of("ACTIVE", "EXPIRING_SOON", "EXPIRED"));
        OCCUPYING_ALL = Set.copyOf(occupying);
    }

    private ContractLifecycle() {}

    static boolean canMove(String from, String to) {
        return from != null && to != null && ALLOWED.getOrDefault(from, Set.of()).contains(to);
    }

    public static void move(RentalContract c, String to) {
        String from = c.getStatus();
        if (Objects.equals(from, to)) {
            return;
        }
        if (!canMove(from, to)) {
            throw new BusinessException(HttpStatus.CONFLICT, "Hợp đồng không thể chuyển từ " + from + " sang " + to);
        }
        c.setStatus(to);
    }
}

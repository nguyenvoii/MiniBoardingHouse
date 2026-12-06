package com.group7.minihouse.chi.service;

import jakarta.persistence.EntityManager;
import java.util.Set;

final class RoomContractOccupancy {

    // Đồng bộ với ContractLifecycle.OCCUPYING_ALL.
    static final Set<String> STATUSES = Set.of("DRAFT", "PENDING_TENANT_SIGN", "CHANGE_REQUESTED",
            "PENDING_LANDLORD_SIGN", "ACTIVE", "EXPIRING_SOON", "EXPIRED");
    static final String OCCUPIED_MESSAGE = "Phòng đang có hợp đồng chờ ký hoặc còn ghi nhận khách ở";

    private RoomContractOccupancy() {}

    static boolean hasContract(EntityManager em, Integer roomId) {
        return em.createQuery("select count(c) from RentalContract c where c.room.roomId = :r "
                        + "and c.status in :statuses", Long.class)
                .setParameter("r", roomId)
                .setParameter("statuses", STATUSES)
                .getSingleResult() > 0;
    }
}

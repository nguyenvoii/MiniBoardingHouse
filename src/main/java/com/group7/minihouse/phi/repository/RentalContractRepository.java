package com.group7.minihouse.phi.repository;

import com.group7.minihouse.phi.service.ContractLifecycle;
import com.group7.minihouse.shared.entity.RentalContract;
import java.util.List;
import java.util.Set;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RentalContractRepository extends JpaRepository<RentalContract, Integer> {

    boolean existsByContractCode(String contractCode);

    @Query("select distinct c.room.roomId from RentalContract c where c.status in :statuses order by c.room.roomId")
    List<Integer> findOccupiedRoomIds(@Param("statuses") Set<String> statuses);

    /** Đếm hợp đồng đang giữ phòng, trừ hợp đồng excludeId (truyền 0 nếu không trừ). */
    default long countLiveByRoom(Integer roomId, Integer excludeId) {
        return countByRoomAndStatuses(roomId, excludeId, ContractLifecycle.OCCUPYING_ALL);
    }

    @Query("select count(c) from RentalContract c where c.room.roomId = :roomId "
            + "and c.status in :statuses and c.contractId <> :excludeId")
    long countByRoomAndStatuses(@Param("roomId") Integer roomId, @Param("excludeId") Integer excludeId,
                                @Param("statuses") Set<String> statuses);

    /** kw la mau LIKE da escape (ky tu escape '\'), status '' = tat ca. */
    @Query("select c from RentalContract c where (:status = '' or c.status = :status) "
            + "and (lower(c.contractCode) like :kw escape '\\' or lower(c.tenant.fullName) like :kw escape '\\' "
            + "or lower(c.room.roomCode) like :kw escape '\\')")
    Page<RentalContract> search(@Param("kw") String kw, @Param("status") String status, Pageable pageable);

    List<RentalContract> findByTenantTenantIdOrderByStartDateDesc(Integer tenantId);
}

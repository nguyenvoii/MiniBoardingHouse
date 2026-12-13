package com.group7.minihouse.phi.repository;

import com.group7.minihouse.phi.service.ContractLifecycle;
import com.group7.minihouse.shared.entity.ContractChangeRequest;
import com.group7.minihouse.shared.entity.ContractSignature;
import com.group7.minihouse.shared.entity.RentalContract;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RentalContractRepository extends JpaRepository<RentalContract, Integer> {

    boolean existsByContractCode(String contractCode);

    Optional<RentalContract> findFirstByRoomRoomIdAndTenantTenantIdAndStatusAndMovedInOnIsNotNullOrderByContractIdDesc(
            Integer roomId, Integer tenantId, String status);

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

    String SEARCH_FILTER = """
            where (:propertyId is null or r.property.propertyId = :propertyId)
              and (:allStatuses = true or c.status in :statuses)
              and (:endingFrom is null or (c.status in :occupying and c.endDate between :endingFrom and :endingTo))
              and (:startFrom is null or c.startDate >= :startFrom)
              and (:startTo is null or c.startDate <= :startTo)
              and (:endFrom is null or c.endDate >= :endFrom)
              and (:endTo is null or c.endDate <= :endTo)
              and (:rentMin is null or c.monthlyRentPrice >= :rentMin)
              and (:rentMax is null or c.monthlyRentPrice <= :rentMax)
              and (:paymentMethod is null or c.paymentMethod = :paymentMethod)
              and (lower(c.contractCode) like :kw escape '\\' or lower(t.fullName) like :kw escape '\\'
                   or lower(r.roomCode) like :kw escape '\\')
            """;

    interface SearchRow {
        RentalContract getRentalContract();
        Integer getVersionNo();
        ContractSignature getTenantSignature();
        ContractSignature getLandlordSignature();
        ContractChangeRequest getOpenRequest();
    }

    // Mỗi phiên bản có tối đa một chữ ký mỗi bên. Chỉ lấy yêu cầu sửa mở mới nhất để giữ một dòng mỗi hợp đồng.
    @Query(value = """
            select c as rentalContract, cv.versionNo as versionNo, tenantSig as tenantSignature,
                   landlordSig as landlordSignature, cr as openRequest
            from RentalContract c join fetch c.room r join fetch c.tenant t left join fetch c.template
            left join ContractVersion cv on cv.contract = c and c.status <> 'DRAFT'
                  and cv.versionNo = (select max(v.versionNo) from ContractVersion v where v.contract = c)
            left join ContractSignature tenantSig on tenantSig.contract = c and tenantSig.versionNo = cv.versionNo
                  and tenantSig.addendumId is null and tenantSig.party = 'TENANT'
            left join ContractSignature landlordSig on landlordSig.contract = c and landlordSig.versionNo = cv.versionNo
                  and landlordSig.addendumId is null and landlordSig.party = 'LANDLORD'
            left join ContractChangeRequest cr on cr.contract = c and c.status <> 'DRAFT'
                  and cr.requestId = (select max(q.requestId) from ContractChangeRequest q
                                      where q.contract = c and q.status = 'OPEN')
            """ + SEARCH_FILTER,
            countQuery = "select count(c) from RentalContract c join c.room r join c.tenant t " + SEARCH_FILTER)
    Page<SearchRow> search(@Param("propertyId") Integer propertyId, @Param("kw") String kw,
                           @Param("allStatuses") boolean allStatuses, @Param("statuses") Set<String> statuses,
                           @Param("occupying") Set<String> occupying, @Param("endingFrom") LocalDate endingFrom,
                           @Param("endingTo") LocalDate endingTo, @Param("startFrom") LocalDate startFrom,
                           @Param("startTo") LocalDate startTo, @Param("endFrom") LocalDate endFrom,
                           @Param("endTo") LocalDate endTo, @Param("rentMin") BigDecimal rentMin,
                           @Param("rentMax") BigDecimal rentMax, @Param("paymentMethod") String paymentMethod,
                           Pageable pageable);

    List<RentalContract> findByTenantTenantIdOrderByStartDateDesc(Integer tenantId);
}

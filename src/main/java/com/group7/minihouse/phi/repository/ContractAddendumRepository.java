package com.group7.minihouse.phi.repository;

import com.group7.minihouse.shared.entity.ContractAddendum;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ContractAddendumRepository extends JpaRepository<ContractAddendum, Integer> {

    List<ContractAddendum> findByContractContractIdOrderByAddendumNoDesc(Integer contractId);

    Optional<ContractAddendum> findByContractContractIdAndAddendumNo(Integer contractId, Integer addendumNo);

    boolean existsByContractContractIdAndTypeAndStatusIn(Integer contractId, String type, Collection<String> statuses);

    @Query("select a from ContractAddendum a where a.contract.contractId = :contractId "
            + "and a.status in ('PENDING_TENANT_SIGN', 'PENDING_LANDLORD_SIGN') order by a.addendumNo")
    List<ContractAddendum> findPendingByContractId(@Param("contractId") Integer contractId);

    @Query("select coalesce(max(a.addendumNo), 0) from ContractAddendum a where a.contract.contractId = :contractId")
    int maxAddendumNo(@Param("contractId") Integer contractId);

    Optional<ContractAddendum> findFirstByContractContractIdAndTypeAndStatusAndEffectiveFromLessThanEqualOrderByEffectiveFromDescAddendumNoDesc(
            Integer contractId, String type, String status, LocalDate day);

    /** Phụ lục đổi giá đã ký có hiệu lực đến ngày {@code day}, mới nhất trước (để tìm giá điện/nước gần nhất). */
    List<ContractAddendum> findByContractContractIdAndTypeAndStatusAndEffectiveFromLessThanEqualOrderByEffectiveFromDescAddendumNoDesc(
            Integer contractId, String type, String status, LocalDate day);
}

package com.group7.minihouse.phi.repository;

import com.group7.minihouse.shared.entity.ContractVersion;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ContractVersionRepository extends JpaRepository<ContractVersion, Integer> {

    List<ContractVersion> findByContractContractIdOrderByVersionNoDesc(Integer contractId);

    Optional<ContractVersion> findFirstByContractContractIdOrderByVersionNoDesc(Integer contractId);

    interface VersionNumber {
        Integer getContractId();
        Integer getVersionNo();
    }

    @Query("select v.contract.contractId as contractId, max(v.versionNo) as versionNo from ContractVersion v "
            + "where v.contract.contractId in :ids group by v.contract.contractId")
    List<VersionNumber> findLatestNumbers(@Param("ids") Collection<Integer> contractIds);
}

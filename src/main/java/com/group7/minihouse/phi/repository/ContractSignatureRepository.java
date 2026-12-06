package com.group7.minihouse.phi.repository;

import com.group7.minihouse.shared.entity.ContractSignature;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ContractSignatureRepository extends JpaRepository<ContractSignature, Integer> {

    boolean existsByContractContractIdAndVersionNoAndAddendumIdAndParty(
            Integer contractId, Integer versionNo, Integer addendumId, String party);
}

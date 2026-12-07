package com.group7.minihouse.phi.repository;

import com.group7.minihouse.shared.entity.ContractSignature;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ContractSignatureRepository extends JpaRepository<ContractSignature, Integer> {

    boolean existsByContractContractIdAndVersionNoAndAddendumIdAndParty(
            Integer contractId, Integer versionNo, Integer addendumId, String party);

    Optional<ContractSignature> findFirstByContractContractIdAndPartyAndAddendumIdIsNullOrderByVersionNoDesc(
            Integer contractId, String party);

    Optional<ContractSignature> findByContractContractIdAndVersionNoAndAddendumIdIsNullAndParty(
            Integer contractId, Integer versionNo, String party);

    List<ContractSignature> findByContractContractIdAndAddendumId(Integer contractId, Integer addendumId);

    List<ContractSignature> findByContractContractIdAndAddendumIdIsNotNull(Integer contractId);

    List<ContractSignature> findByContractContractIdAndAddendumIdIsNullOrderBySignedAtAscSignatureIdAsc(
            Integer contractId);

    @Query("select s from ContractSignature s where s.contract.contractId in :ids and s.addendumId is null "
            + "and s.versionNo = (select max(v.versionNo) from ContractVersion v where v.contract = s.contract) "
            + "order by s.signedAt, s.signatureId")
    List<ContractSignature> findLatestContractSignatures(@Param("ids") Collection<Integer> contractIds);
}

package com.group7.minihouse.phi.repository;

import com.group7.minihouse.shared.entity.ContractCharge;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ContractChargeRepository extends JpaRepository<ContractCharge, Integer> {
    List<ContractCharge> findByContractContractIdOrderByChargeIdDesc(Integer contractId);

    Optional<ContractCharge> findByChargeIdAndContractContractId(Integer chargeId, Integer contractId);

    List<ContractCharge> findByContractContractIdInAndStatusOrderByChargeId(
            Collection<Integer> contractIds, String status);
}

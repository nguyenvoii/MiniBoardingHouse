package com.group7.minihouse.phi.repository;

import com.group7.minihouse.shared.entity.ContractChangeRequest;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ContractChangeRequestRepository extends JpaRepository<ContractChangeRequest, Integer> {

    List<ContractChangeRequest> findByContractContractIdAndStatus(Integer contractId, String status);

    List<ContractChangeRequest> findByContractContractIdInAndStatusOrderByRequestIdDesc(
            Collection<Integer> contractIds, String status);
}

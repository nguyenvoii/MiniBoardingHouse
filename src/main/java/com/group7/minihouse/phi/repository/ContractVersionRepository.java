package com.group7.minihouse.phi.repository;

import com.group7.minihouse.shared.entity.ContractVersion;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ContractVersionRepository extends JpaRepository<ContractVersion, Integer> {

    List<ContractVersion> findByContractContractIdOrderByVersionNoDesc(Integer contractId);
}

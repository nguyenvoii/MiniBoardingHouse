package com.group7.minihouse.phi.service;

import com.group7.minihouse.phi.dto.ContractDtos.ContractResponse;
import com.group7.minihouse.shared.entity.RentalContract;

final class ContractFixtures {

    private ContractFixtures() {}

    static ContractResponse activate(ContractWorkflowService workflow, RentalContract contract,
                                     byte[] image, Integer staffId, String ip) {
        Integer id = contract.getContractId();
        workflow.submit(id, staffId, ip);
        workflow.signAsTenant(id, contract.getTenant().getTenantId(), image, ip);
        return workflow.signAsLandlord(id, image, staffId, ip);
    }
}

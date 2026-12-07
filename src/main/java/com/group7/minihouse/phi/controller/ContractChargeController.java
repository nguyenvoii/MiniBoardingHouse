package com.group7.minihouse.phi.controller;

import com.group7.minihouse.phi.service.ContractChargeService;
import com.group7.minihouse.phi.service.ContractChargeService.CancelRequest;
import com.group7.minihouse.phi.service.ContractChargeService.ChargeOverview;
import com.group7.minihouse.phi.service.ContractChargeService.ChargeResponse;
import com.group7.minihouse.phi.service.ContractChargeService.CreateRequest;
import com.group7.minihouse.shared.dto.ApiResponse;
import com.group7.minihouse.shared.security.AuthUser;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/contracts/{id}/charges")
@PreAuthorize("hasAnyRole('LANDLORD','MANAGER')")
public class ContractChargeController {
    private final ContractChargeService service;

    public ContractChargeController(ContractChargeService service) {
        this.service = service;
    }

    @GetMapping
    public ApiResponse<List<ChargeResponse>> list(@PathVariable Integer id, @AuthenticationPrincipal AuthUser user) {
        return ApiResponse.ok(service.list(id, user));
    }

    @GetMapping("/overview")
    public ApiResponse<ChargeOverview> overview(@PathVariable Integer id, @AuthenticationPrincipal AuthUser user) {
        return ApiResponse.ok(service.overview(id, user));
    }

    @PostMapping
    public ApiResponse<ChargeResponse> create(@PathVariable Integer id, @RequestBody CreateRequest request,
                                              @AuthenticationPrincipal AuthUser user, HttpServletRequest http) {
        return ApiResponse.ok(service.create(id, request, user, http.getRemoteAddr()));
    }

    @PostMapping("/{chargeId}/cancel")
    public ApiResponse<ChargeResponse> cancel(@PathVariable Integer id, @PathVariable Integer chargeId,
                                              @RequestBody CancelRequest request,
                                              @AuthenticationPrincipal AuthUser user, HttpServletRequest http) {
        return ApiResponse.ok(service.cancel(id, chargeId, request, user, http.getRemoteAddr()));
    }
}

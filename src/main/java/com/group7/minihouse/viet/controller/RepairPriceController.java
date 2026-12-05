package com.group7.minihouse.viet.controller;

import com.group7.minihouse.shared.dto.ApiResponse;
import com.group7.minihouse.shared.security.AuthUser;
import com.group7.minihouse.viet.service.RepairPriceService;
import com.group7.minihouse.viet.service.RepairPriceService.PriceInput;
import com.group7.minihouse.viet.service.RepairPriceService.PriceView;
import java.util.List;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
public class RepairPriceController {
    private final RepairPriceService service;

    public RepairPriceController(RepairPriceService service) {
        this.service = service;
    }

    @GetMapping("/api/repair-prices")
    @PreAuthorize("hasAnyRole('LANDLORD','MANAGER')")
    public ApiResponse<List<PriceView>> staffCatalog() {
        return ApiResponse.ok(service.catalog(false));
    }

    @GetMapping("/api/me/repair-prices")
    @PreAuthorize("hasRole('TENANT')")
    public ApiResponse<List<PriceView>> tenantCatalog() {
        return ApiResponse.ok(service.catalog(false));
    }

    @GetMapping("/api/repair-prices/manage")
    @PreAuthorize("hasRole('LANDLORD')")
    public ApiResponse<List<PriceView>> manage() {
        return ApiResponse.ok(service.catalog(true));
    }

    @PostMapping("/api/repair-prices")
    @PreAuthorize("hasRole('LANDLORD')")
    public ApiResponse<PriceView> create(@RequestBody PriceInput input, @AuthenticationPrincipal AuthUser user,
                                         HttpServletRequest request) {
        return ApiResponse.ok(service.save(null, input, user == null ? null : user.userId(), request.getRemoteAddr()));
    }

    @PutMapping("/api/repair-prices/{id}")
    @PreAuthorize("hasRole('LANDLORD')")
    public ApiResponse<PriceView> update(@PathVariable Integer id, @RequestBody PriceInput input,
                                         @AuthenticationPrincipal AuthUser user, HttpServletRequest request) {
        return ApiResponse.ok(service.save(id, input, user == null ? null : user.userId(), request.getRemoteAddr()));
    }

    @PatchMapping("/api/repair-prices/{id}/active")
    @PreAuthorize("hasRole('LANDLORD')")
    public ApiResponse<PriceView> setActive(@PathVariable Integer id, @RequestParam boolean active,
                                            @AuthenticationPrincipal AuthUser user, HttpServletRequest request) {
        return ApiResponse.ok(service.setActive(id, active, user == null ? null : user.userId(), request.getRemoteAddr()));
    }
}

package com.group7.minihouse.phi.controller;

import com.group7.minihouse.phi.dto.CreateStaffRequest;
import com.group7.minihouse.phi.dto.StaffCreatedResponse;
import com.group7.minihouse.phi.dto.StaffResponse;
import com.group7.minihouse.phi.dto.UpdateStatusRequest;
import com.group7.minihouse.phi.service.StaffService;
import com.group7.minihouse.shared.dto.ApiResponse;
import com.group7.minihouse.shared.security.AuthUser;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Dong chu tro (Cai dat > Chu tro). Chi LANDLORD (khi app.security.enabled=true). */
@RestController
@RequestMapping("/api/owners")
@PreAuthorize("hasRole('LANDLORD')")
public class OwnerController {

    private final StaffService service;

    public OwnerController(StaffService service) {
        this.service = service;
    }

    @GetMapping
    public ApiResponse<List<StaffResponse>> list() {
        return ApiResponse.ok(service.owners());
    }

    /** Tra ve mat khau tam (chi hien 1 lan). */
    @PostMapping
    public ApiResponse<StaffCreatedResponse> create(@RequestBody CreateStaffRequest req,
                                                    @AuthenticationPrincipal AuthUser actor, HttpServletRequest http) {
        return ApiResponse.ok(service.createOwner(req, actorId(actor), http.getRemoteAddr()));
    }

    @PatchMapping("/{id}/status")
    public ApiResponse<StaffResponse> setStatus(@PathVariable Integer id, @RequestBody UpdateStatusRequest req,
                                                @AuthenticationPrincipal AuthUser actor, HttpServletRequest http) {
        return ApiResponse.ok(service.setOwnerStatus(id, req.status(), actorId(actor), http.getRemoteAddr()));
    }

    private static Integer actorId(AuthUser actor) {
        return actor == null ? null : actor.userId();
    }
}

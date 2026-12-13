package com.group7.minihouse.phi.controller;

import com.group7.minihouse.phi.dto.UtilityConfigDtos.PropertyConfig;
import com.group7.minihouse.phi.dto.UtilityConfigDtos.RoomConfigRequest;
import com.group7.minihouse.phi.dto.UtilityConfigDtos.RoomConfigResponse;
import com.group7.minihouse.phi.service.UtilityConfigService;
import com.group7.minihouse.shared.dto.ApiResponse;
import com.group7.minihouse.shared.security.AuthUser;
import com.group7.minihouse.shared.security.CurrentUser;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class UtilityConfigController {

    private final UtilityConfigService service;

    public UtilityConfigController(UtilityConfigService service) {
        this.service = service;
    }

    @GetMapping("/api/properties/{id}/utility-config")
    public ApiResponse<PropertyConfig> getProperty(@PathVariable Integer id) {
        return ApiResponse.ok(service.getProperty(id));
    }

    @PutMapping("/api/properties/{id}/utility-config")
    @PreAuthorize("hasAnyRole('LANDLORD','MANAGER')")
    public ApiResponse<PropertyConfig> updateProperty(@PathVariable Integer id, @RequestBody PropertyConfig request,
                                                     @AuthenticationPrincipal AuthUser user, HttpServletRequest http) {
        return ApiResponse.ok(service.updateProperty(id, request, CurrentUser.requireUserId(user), http.getRemoteAddr()));
    }

    @GetMapping("/api/rooms/{id}/utility-config")
    public ApiResponse<RoomConfigResponse> getRoom(@PathVariable Integer id) {
        return ApiResponse.ok(service.getRoom(id));
    }

    @PutMapping("/api/rooms/{id}/utility-config")
    @PreAuthorize("hasAnyRole('LANDLORD','MANAGER')")
    public ApiResponse<RoomConfigResponse> updateRoom(@PathVariable Integer id, @RequestBody RoomConfigRequest request,
                                                     @AuthenticationPrincipal AuthUser user, HttpServletRequest http) {
        return ApiResponse.ok(service.updateRoom(id, request, CurrentUser.requireUserId(user), http.getRemoteAddr()));
    }
}

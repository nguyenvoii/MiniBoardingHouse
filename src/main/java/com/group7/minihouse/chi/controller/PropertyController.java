package com.group7.minihouse.chi.controller;

import com.group7.minihouse.chi.dto.PropertyDTO;
import com.group7.minihouse.chi.service.PropertyService;
import com.group7.minihouse.shared.dto.ApiResponse;
import java.util.List;
import com.group7.minihouse.shared.security.AuthUser;
import com.group7.minihouse.shared.security.CurrentUser;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/chi/properties")
@PreAuthorize("hasAnyRole('LANDLORD','MANAGER','CASHIER','METER_READER')")
public class PropertyController {

    private final PropertyService propertyService;

    public PropertyController(PropertyService propertyService) {
        this.propertyService = propertyService;
    }

    @GetMapping
    public ApiResponse<List<PropertyDTO>> getAll() {
        return ApiResponse.ok(propertyService.getAll());
    }

    @GetMapping("/default")
    public ApiResponse<PropertyDTO> getDefault() {
        return ApiResponse.ok(propertyService.getDefault());
    }

    @PreAuthorize("hasRole('LANDLORD')")
    @PostMapping
    public ApiResponse<PropertyDTO> create(@RequestBody PropertyDTO dto, @AuthenticationPrincipal AuthUser user) {
        return ApiResponse.ok("Đã thêm khu trọ", propertyService.create(dto, CurrentUser.requireUserId(user)));
    }

    @PreAuthorize("hasAnyRole('LANDLORD','MANAGER')")
    @PutMapping("/{id}")
    public ApiResponse<PropertyDTO> update(@PathVariable Integer id, @RequestBody PropertyDTO dto,
                                           @AuthenticationPrincipal AuthUser user, HttpServletRequest request) {
        return ApiResponse.ok("Cập nhật thông tin khu trọ thành công",
                propertyService.update(id, dto, user == null ? null : user.userId(), request.getRemoteAddr()));
    }
}

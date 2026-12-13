package com.group7.minihouse.phi.controller;

import com.group7.minihouse.phi.dto.QuickCheckinDtos.QuickCheckinRequest;
import com.group7.minihouse.phi.dto.QuickCheckinDtos.QuickCheckinResult;
import com.group7.minihouse.phi.service.QuickCheckinService;
import com.group7.minihouse.shared.dto.ApiResponse;
import com.group7.minihouse.shared.security.AuthUser;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class QuickCheckinController {

    private final QuickCheckinService service;

    public QuickCheckinController(QuickCheckinService service) {
        this.service = service;
    }

    @PostMapping("/api/checkin/quick")
    @PreAuthorize("hasAnyRole('LANDLORD','MANAGER')")
    public ApiResponse<QuickCheckinResult> checkin(@RequestBody QuickCheckinRequest req,
                                                   @AuthenticationPrincipal AuthUser user,
                                                   HttpServletRequest http) {
        Integer actorId = user == null ? null : user.userId();
        return ApiResponse.ok(service.checkin(req, actorId, http.getRemoteAddr()));
    }
}

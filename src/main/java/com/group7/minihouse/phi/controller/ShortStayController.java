package com.group7.minihouse.phi.controller;

import com.group7.minihouse.phi.service.ShortStayService;
import com.group7.minihouse.phi.service.ShortStayService.CancelRequest;
import com.group7.minihouse.phi.service.ShortStayService.CreateRequest;
import com.group7.minihouse.phi.service.ShortStayService.GuestResponse;
import com.group7.minihouse.phi.service.ShortStayService.NoticeRequest;
import com.group7.minihouse.phi.service.ShortStayService.ReminderState;
import com.group7.minihouse.shared.dto.ApiResponse;
import com.group7.minihouse.shared.dto.PageResponse;
import com.group7.minihouse.shared.security.AuthUser;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/** Khách lưu trú ngắn hạn: nhân viên ghi và đánh dấu đã thông báo; người thuê tự báo bạn qua ở. */
@RestController
public class ShortStayController {
    private static final String STAFF = "hasAnyRole('LANDLORD','MANAGER','CASHIER')";
    private final ShortStayService service;

    public ShortStayController(ShortStayService service) {
        this.service = service;
    }

    @PostMapping("/api/short-stays")
    @PreAuthorize(STAFF)
    public ApiResponse<GuestResponse> create(@RequestBody CreateRequest req, @AuthenticationPrincipal AuthUser user,
                                             HttpServletRequest http) {
        return ApiResponse.ok(service.createByStaff(req, user, http.getRemoteAddr()));
    }

    @GetMapping("/api/short-stays")
    @PreAuthorize(STAFF)
    public ApiResponse<PageResponse<GuestResponse>> search(@RequestParam(required = false) Integer propertyId,
                                                           @RequestParam(required = false) Integer contractId,
                                                           @RequestParam(defaultValue = "ALL") String filter,
                                                           @RequestParam(defaultValue = "0") int page,
                                                           @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(service.search(propertyId, contractId, filter, page, size));
    }

    @PutMapping("/api/short-stays/{id}/notice")
    @PreAuthorize(STAFF)
    public ApiResponse<GuestResponse> notice(@PathVariable Integer id, @RequestBody NoticeRequest req,
                                             @AuthenticationPrincipal AuthUser user, HttpServletRequest http) {
        return ApiResponse.ok(service.markNotified(id, req, user, http.getRemoteAddr()));
    }

    @PostMapping("/api/short-stays/{id}/cancel")
    @PreAuthorize(STAFF)
    public ApiResponse<GuestResponse> cancel(@PathVariable Integer id, @RequestBody(required = false) CancelRequest req,
                                             @AuthenticationPrincipal AuthUser user, HttpServletRequest http) {
        return ApiResponse.ok(service.cancelByStaff(id, req, user, http.getRemoteAddr()));
    }

    @GetMapping("/api/contracts/{contractId}/residence-reminder")
    @PreAuthorize(STAFF)
    public ApiResponse<ReminderState> reminderState(@PathVariable Integer contractId) {
        return ApiResponse.ok(service.reminderState(contractId));
    }

    @PostMapping("/api/contracts/{contractId}/residence-reminder")
    @PreAuthorize(STAFF)
    public ApiResponse<ReminderState> remind(@PathVariable Integer contractId, @AuthenticationPrincipal AuthUser user,
                                             HttpServletRequest http) {
        return ApiResponse.ok(service.remind(contractId, user, http.getRemoteAddr()));
    }

    // ---- người thuê (dưới /api/me/**, chỉ role TENANT)

    @PostMapping("/api/me/short-stays")
    @PreAuthorize("hasRole('TENANT')")
    public ApiResponse<GuestResponse> createMine(@RequestBody CreateRequest req, @AuthenticationPrincipal AuthUser user,
                                                 HttpServletRequest http) {
        return ApiResponse.ok(service.createByTenant(req, user, http.getRemoteAddr()));
    }

    @GetMapping("/api/me/short-stays")
    @PreAuthorize("hasRole('TENANT')")
    public ApiResponse<List<GuestResponse>> mine(@AuthenticationPrincipal AuthUser user) {
        return ApiResponse.ok(service.listOfTenant(user));
    }

    @PostMapping("/api/me/short-stays/{id}/cancel")
    @PreAuthorize("hasRole('TENANT')")
    public ApiResponse<GuestResponse> cancelMine(@PathVariable Integer id, @RequestBody(required = false) CancelRequest req,
                                                 @AuthenticationPrincipal AuthUser user, HttpServletRequest http) {
        return ApiResponse.ok(service.cancelByTenant(id, req, user, http.getRemoteAddr()));
    }
}

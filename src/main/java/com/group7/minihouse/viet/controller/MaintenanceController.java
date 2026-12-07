package com.group7.minihouse.viet.controller;

import com.group7.minihouse.shared.dto.ApiResponse;
import com.group7.minihouse.shared.dto.PageResponse;
import com.group7.minihouse.shared.security.AuthUser;
import com.group7.minihouse.shared.security.CurrentUser;
import com.group7.minihouse.viet.dto.MaintenanceDtos.AssignRequest;
import com.group7.minihouse.viet.dto.MaintenanceDtos.CreateMaintenanceRequest;
import com.group7.minihouse.viet.dto.MaintenanceDtos.InvoiceAdjustmentRequest;
import com.group7.minihouse.viet.dto.MaintenanceDtos.InvoiceAdjustmentResponse;
import com.group7.minihouse.viet.dto.MaintenanceDtos.MaintenanceResponse;
import com.group7.minihouse.viet.dto.MaintenanceDtos.RejectRequest;
import com.group7.minihouse.viet.dto.MaintenanceDtos.ResolveRequest;
import com.group7.minihouse.viet.dto.MaintenanceDtos.SetChargeRequest;
import com.group7.minihouse.viet.service.MaintenanceService;
import java.io.IOException;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** UC110-115: su co / sua chua (phia nhan vien). Chi LANDLORD, MANAGER. */
@RestController
@RequestMapping("/api")
@PreAuthorize("hasAnyRole('LANDLORD','MANAGER')")
public class MaintenanceController {

    private static final String REQUESTS = "/maintenance-requests";

    private final MaintenanceService service;

    public MaintenanceController(MaintenanceService service) {
        this.service = service;
    }

    /** Nhan vien ghi nhan ho: bat buoc roomId, category (ma nhom su co), description. */
    @PostMapping(value = REQUESTS, consumes = MediaType.APPLICATION_JSON_VALUE)
    public ApiResponse<MaintenanceResponse> create(@RequestBody CreateMaintenanceRequest req) {
        return ApiResponse.ok(service.create(req, null));
    }

    @PostMapping(value = REQUESTS, consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<MaintenanceResponse> createWithPhoto(@RequestPart("request") CreateMaintenanceRequest req,
                                                             @RequestPart("file") MultipartFile file) throws IOException {
        return ApiResponse.ok(service.create(req, null, file.getBytes()));
    }

    @GetMapping(REQUESTS)
    public ApiResponse<PageResponse<MaintenanceResponse>> search(@RequestParam(required = false) String status,
                                                                 @RequestParam(required = false) String priority,
                                                                 @RequestParam(required = false) String category,
                                                                 @RequestParam(required = false) Integer roomId,
                                                                 @RequestParam(defaultValue = "0") int page,
                                                                 @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(service.search(status, priority, category, roomId, page, size));
    }

    @GetMapping(REQUESTS + "/{id}")
    public ApiResponse<MaintenanceResponse> get(@PathVariable Integer id) {
        return ApiResponse.ok(service.get(id));
    }

    /** UC114: phan cong nhan vien xu ly (OPEN -> ASSIGNED). */
    @PatchMapping(REQUESTS + "/{id}/assign")
    public ApiResponse<MaintenanceResponse> assign(@PathVariable Integer id, @RequestBody AssignRequest req) {
        return ApiResponse.ok(service.assign(id, req));
    }

    @PatchMapping(REQUESTS + "/{id}/start")
    public ApiResponse<MaintenanceResponse> start(@PathVariable Integer id) {
        return ApiResponse.ok(service.start(id));
    }

    /** UC114: nhap chi phi, ket qua xu ly (-> RESOLVED). */
    @PatchMapping(REQUESTS + "/{id}/resolve")
    public ApiResponse<MaintenanceResponse> resolve(@PathVariable Integer id,
                                                    @RequestBody(required = false) ResolveRequest req) {
        return ApiResponse.ok(service.resolve(id, req));
    }

    /** UC114: xac nhan hoan tat (RESOLVED -> CLOSED). */
    @PatchMapping(REQUESTS + "/{id}/close")
    public ApiResponse<MaintenanceResponse> close(@PathVariable Integer id) {
        return ApiResponse.ok(service.close(id));
    }

    @PostMapping("/maintenance/{id}/reject")
    public ApiResponse<MaintenanceResponse> reject(@PathVariable Integer id, @RequestBody RejectRequest req,
                                                   @AuthenticationPrincipal AuthUser user) {
        return ApiResponse.ok(service.reject(id, req.reason(), user == null ? null : user.userId()));
    }

    @PutMapping("/maintenance/{id}/charge")
    public ApiResponse<MaintenanceResponse> setCharge(@PathVariable Integer id, @RequestBody SetChargeRequest req,
                                                      @AuthenticationPrincipal AuthUser user) {
        return ApiResponse.ok(service.setCharge(id, req, user == null ? null : user.userId()));
    }

    @PostMapping("/maintenance/{id}/confirm-charge")
    @PreAuthorize("hasAnyRole('LANDLORD','MANAGER')")
    public ApiResponse<MaintenanceResponse> confirmCharge(@PathVariable Integer id,
                                                          @AuthenticationPrincipal AuthUser user) {
        return ApiResponse.ok(service.confirmCharge(id, CurrentUser.requireUserId(user)));
    }

    /** UC111: giam tien hoa don sau khi kiem tra cong to/dong ho nuoc (su co phai RESOLVED hoac CLOSED). */
    @PostMapping(REQUESTS + "/{id}/invoice-adjustment")
    public ApiResponse<InvoiceAdjustmentResponse> adjustInvoice(@PathVariable Integer id,
                                                                @RequestBody InvoiceAdjustmentRequest req) {
        return ApiResponse.ok(service.adjustInvoice(id, req));
    }
}

package com.group7.minihouse.phi.controller;

import com.group7.minihouse.phi.dto.PeopleDtos.PersonRow;
import com.group7.minihouse.phi.dto.PeopleDtos.VehicleHit;
import com.group7.minihouse.phi.service.ActivityLogService;
import com.group7.minihouse.phi.service.PeopleLookupService;
import com.group7.minihouse.shared.dto.ApiResponse;
import com.group7.minihouse.shared.export.TableData;
import com.group7.minihouse.shared.export.TableExporter;
import com.group7.minihouse.shared.security.AuthUser;
import com.group7.minihouse.shared.security.CurrentUser;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Arrays;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class PeopleLookupController {

    private static final String STAFF = "hasAnyRole('LANDLORD','MANAGER','CASHIER')";
    private static final String LANDLORD_OR_MANAGER = "hasAnyRole('LANDLORD','MANAGER')";

    private final PeopleLookupService service;
    private final ActivityLogService activityLogService;
    private final TableExporter exporter;

    public PeopleLookupController(PeopleLookupService service, ActivityLogService activityLogService,
                                  TableExporter exporter) {
        this.service = service;
        this.activityLogService = activityLogService;
        this.exporter = exporter;
    }

    @GetMapping("/api/occupancy/people")
    @PreAuthorize(STAFF)
    public ApiResponse<List<PersonRow>> people(@RequestParam Integer propertyId,
            @RequestParam(required = false) String q, @RequestParam(defaultValue = "false") boolean full,
            @AuthenticationPrincipal AuthUser user, HttpServletRequest http) {
        if (full && (user == null || !(user.hasRole("LANDLORD") || user.hasRole("MANAGER")))) {
            throw new AccessDeniedException("Bạn không có quyền xem CCCD đầy đủ");
        }
        List<PersonRow> rows = service.search(propertyId, q, full);
        if (full) {
            String keyword = q == null || q.isBlank() ? "(trống)" : q.strip();
            activityLogService.log(user.userId(), "VIEW_FULL_ID_CARDS",
                    "Xem CCCD đầy đủ tại khu trọ mã " + propertyId + ", từ khóa: " + keyword, http.getRemoteAddr());
        }
        return ApiResponse.ok(rows);
    }

    @GetMapping("/api/occupancy/people/export")
    @PreAuthorize(LANDLORD_OR_MANAGER)
    public ResponseEntity<byte[]> export(@RequestParam Integer propertyId, @AuthenticationPrincipal AuthUser user,
                                        HttpServletRequest http) {
        Integer actorId = CurrentUser.requireUserId(user);
        List<List<Object>> rows = service.search(propertyId, null, true).stream()
                .map(row -> Arrays.<Object>asList(row.fullName(), row.roomCode(), personKindLabel(row.kind()),
                        row.since(), row.phone(), row.idNumber(), residenceLabel(row.tempResidenceStatus()),
                        row.livingNoBilling() ? "Có" : "Không", String.join(", ", row.plates())))
                .toList();
        var data = new TableData("Danh sách người ở", List.of("Họ tên", "Phòng", "Vai trò", "Ngày vào ở",
                "SĐT", "CCCD", "Tạm trú", "Đang ở, chưa tính tiền", "Biển số xe"), rows);
        byte[] body = exporter.toExcel(data);
        activityLogService.log(actorId, "EXPORT_RESIDENTS", "Xuất danh sách người ở tại khu trọ mã " + propertyId,
                http.getRemoteAddr());
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(TableExporter.EXCEL_TYPE))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"danh-sach-nguoi-o.xlsx\"")
                .body(body);
    }

    @GetMapping("/api/vehicles/lookup")
    @PreAuthorize(STAFF)
    public ApiResponse<List<VehicleHit>> vehicles(@RequestParam Integer propertyId, @RequestParam String plate) {
        return ApiResponse.ok(service.vehicles(propertyId, plate));
    }

    private static String personKindLabel(String kind) {
        return switch (kind) {
            case "HOLDER" -> "Người đứng tên";
            case "RESIDENT" -> "Người ở cùng";
            case "SHORT_STAY" -> "Khách ngắn ngày";
            default -> kind;
        };
    }

    private static String residenceLabel(String status) {
        if (status == null) {
            return null;
        }
        return switch (status) {
            case "PENDING" -> "Chưa đăng ký";
            case "REGISTERED" -> "Đã đăng ký";
            case "EXEMPT" -> "Miễn đăng ký";
            default -> status;
        };
    }
}

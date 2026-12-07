package com.group7.minihouse.toan.controller;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import com.group7.minihouse.shared.exception.BusinessException;
import com.group7.minihouse.shared.export.TableExporter;
import com.group7.minihouse.shared.security.AuthUser;
import com.group7.minihouse.shared.storage.FileStorage;
import org.springframework.core.io.PathResource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.multipart.MultipartFile;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import com.group7.minihouse.toan.dto.MeterDtos.*;
import com.group7.minihouse.toan.service.MeterGridService;
import com.group7.minihouse.toan.service.MeterReadingService;

/** API chi so dien nuoc (UC 53-60). */
@RestController
@RequestMapping("/api")
@PreAuthorize(MeterReadingController.METER_ROLES)
public class MeterReadingController {

    private static final String PHOTO_FOLDER = "meter-photos";
    static final String METER_ROLES = "hasAnyRole('LANDLORD','MANAGER','METER_READER')";

    private final MeterReadingService service;
    private final FileStorage storage;
    private final MeterGridService gridService;
    private final TableExporter exporter;

    public MeterReadingController(MeterReadingService service, FileStorage storage,
                                  MeterGridService gridService, TableExporter exporter) {
        this.service = service;
        this.storage = storage;
        this.gridService = gridService;
        this.exporter = exporter;
    }

    // UC 53
    @PostMapping("/meter-periods")
    @PreAuthorize("hasAnyRole('LANDLORD','MANAGER')")
    @ResponseStatus(HttpStatus.CREATED)
    public PeriodResponse createPeriod(@RequestBody PeriodRequest req) {
        return service.createPeriod(req);
    }

    @GetMapping("/meter-periods")
    public List<PeriodResponse> listPeriods(@RequestParam("propertyId") Integer propertyId) {
        return service.listPeriods(propertyId);
    }

    @PatchMapping("/meter-periods/{id}/closed")
    @PreAuthorize("hasAnyRole('LANDLORD','MANAGER')")
    public PeriodResponse closePeriod(@PathVariable("id") Integer id,
                                      @RequestParam(value = "value", defaultValue = "true") boolean value) {
        return service.closePeriod(id, value);
    }

    // UC 54, 55
    @PostMapping("/meter-readings")
    @ResponseStatus(HttpStatus.CREATED)
    public ReadingResponse record(@RequestBody ReadingRequest req,
                                  @org.springframework.security.core.annotation.AuthenticationPrincipal
                                  com.group7.minihouse.shared.security.AuthUser actor) {
        // da dang nhap thi ghi dung nguoi dang nhap, khong tin recordedByUserId client gui
        ReadingRequest r = actor == null ? req : new ReadingRequest(req.periodId(), req.roomId(), req.oldElectric(),
                req.newElectric(), req.oldWater(), req.newWater(), actor.userId(), req.electricPhotoUrl(),
                req.waterPhotoUrl());
        return service.recordReading(r);
    }

    @GetMapping("/meter-periods/{periodId}/readings")
    public List<ReadingResponse> listReadings(@PathVariable("periodId") Integer periodId) {
        return service.listReadings(periodId);
    }

    @PostMapping("/meter-periods/{periodId}/readings/bulk")
    public List<BulkResult> saveGrid(@PathVariable("periodId") int periodId, @RequestBody BulkRequest request,
                                     @AuthenticationPrincipal AuthUser actor) {
        return gridService.save(periodId, request, actor);
    }

    @GetMapping("/meter-periods/{periodId}/grid")
    public GridResponse grid(@PathVariable("periodId") int periodId) {
        return gridService.grid(periodId);
    }

    @GetMapping("/meter-periods/{periodId}/export")
    public ResponseEntity<byte[]> export(@PathVariable("periodId") int periodId,
                                         @RequestParam(defaultValue = "xlsx") String format) {
        boolean pdf = "pdf".equalsIgnoreCase(format);
        if (!pdf && !"xlsx".equalsIgnoreCase(format)) {
            throw new BusinessException("format chỉ nhận xlsx hoặc pdf");
        }
        var grid = gridService.grid(periodId);
        var table = MeterGridService.exportTable(grid);
        String name = grid.periodName().replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "").replaceAll("[ .]+$", "").strip();
        String filename = "chi-so-dien-nuoc-" + (name.isBlank() ? periodId : name) + (pdf ? ".pdf" : ".xlsx");
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(pdf ? TableExporter.PDF_TYPE : TableExporter.EXCEL_TYPE))
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(filename, StandardCharsets.UTF_8).build().toString())
                .body(pdf ? exporter.toPdf(table) : exporter.toExcel(table));
    }

    @PostMapping("/meter-periods/{periodId}/readings/confirm-all")
    @PreAuthorize("hasAnyRole('LANDLORD','MANAGER')")
    public ConfirmAllResult confirmAll(@PathVariable("periodId") int periodId) {
        return gridService.confirmAll(periodId);
    }

    /** Phong can ghi chi so cua ky (theo hop dong chong len ky, khong chi hop dong hom nay). Cho ca METER_READER. */
    @GetMapping("/meter-periods/{periodId}/missing-rooms")
    public List<MissingRoom> missingRooms(@PathVariable("periodId") Integer periodId) {
        return service.missingRooms(periodId);
    }

    @GetMapping("/meter-readings/{id}")
    public ReadingResponse getReading(@PathVariable("id") Integer id) {
        return service.getReading(id);
    }

    @PostMapping(value = "/meter-readings/{id}/photos", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public PhotoResponse addPhoto(@PathVariable("id") Integer id, @RequestBody PhotoRequest req) {
        return service.addPhoto(id, req);
    }

    @PostMapping(value = "/meter-readings/{id}/photos", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public PhotoResponse uploadPhoto(@PathVariable("id") Integer id, @RequestParam String meterType,
                                     @RequestParam("file") MultipartFile file) throws IOException {
        String name = storage.saveImage(PHOTO_FOLDER, file.getBytes(), 5L * 1024 * 1024);
        try {
            return service.addPhoto(id, new PhotoRequest(meterType, "/api/meter-photos/" + name));
        } catch (RuntimeException failure) {
            try {
                storage.delete(PHOTO_FOLDER, name);
            } catch (RuntimeException cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
    }

    @GetMapping("/meter-photos/{name}")
    public ResponseEntity<PathResource> photo(@PathVariable String name) {
        return storage.find(PHOTO_FOLDER, name)
                .map(path -> ResponseEntity.ok()
                        .contentType(MediaType.parseMediaType(FileStorage.contentTypeOf(name)))
                        .cacheControl(CacheControl.noStore())
                        .header("X-Content-Type-Options", "nosniff")
                        .body(new PathResource(path)))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping("/meter-readings/{id}/photos")
    public List<PhotoResponse> listPhotos(@PathVariable("id") Integer id) {
        return service.listPhotos(id);
    }

    // UC 56
    @PostMapping("/meter-readings/{id}/confirm")
    @PreAuthorize("hasAnyRole('LANDLORD','MANAGER')")
    public ReadingResponse confirm(@PathVariable("id") Integer id) {
        return service.confirmReading(id);
    }

    @PutMapping("/meter-readings/{id}/adjust")
    @PreAuthorize("hasAnyRole('LANDLORD','MANAGER')")
    public ReadingResponse adjust(@PathVariable("id") Integer id, @RequestBody AdjustRequest req) {
        return service.adjustReading(id, req);
    }

    @GetMapping("/meter-readings/{id}/adjustments")
    public List<AdjustmentLogResponse> adjustments(@PathVariable("id") Integer id) {
        return service.listAdjustments(id);
    }

    // UC 57
    @GetMapping("/meter-alerts")
    public List<AlertResponse> alerts(@RequestParam("propertyId") Integer propertyId,
                                      @RequestParam(value = "resolved", required = false) Boolean resolved,
                                      @RequestParam(value = "roomId", required = false) Integer roomId) {
        return service.searchAlerts(propertyId, resolved, roomId);
    }

    @PostMapping("/meter-alerts/{id}/resolve")
    @PreAuthorize("hasAnyRole('LANDLORD','MANAGER')")
    public AlertResponse resolve(@PathVariable("id") Integer id) {
        return service.resolveAlert(id);
    }

    // UC 58
    @GetMapping("/rooms/{roomId}/consumption")
    public ConsumptionHistory roomHistory(
            @PathVariable("roomId") Integer roomId,
            @RequestParam(value = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(value = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return service.roomHistory(roomId, from, to);
    }

    // UC 59: du lieu bieu do so sanh cac thang
    @GetMapping("/properties/{propertyId}/consumption-comparison")
    public List<ConsumptionPoint> comparison(
            @PathVariable("propertyId") Integer propertyId,
            @RequestParam(value = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(value = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return service.propertyComparison(propertyId, from, to);
    }

    // UC 60
    @PostMapping("/meter-readings/move-in")
    public MoveInResponse moveIn(@RequestBody MoveInRequest req) {
        return service.recordMoveIn(req);
    }

    @PostMapping("/meter-readings/move-out")
    @ResponseStatus(HttpStatus.CREATED)
    public ReadingResponse moveOut(@RequestBody MoveOutRequest req,
                                   @org.springframework.security.core.annotation.AuthenticationPrincipal
                                   com.group7.minihouse.shared.security.AuthUser actor) {
        MoveOutRequest r = actor == null ? req : new MoveOutRequest(req.roomId(), req.periodId(), req.electric(),
                req.water(), actor.userId(), req.electricPhotoUrl(), req.waterPhotoUrl());
        return service.recordMoveOut(r);
    }
}

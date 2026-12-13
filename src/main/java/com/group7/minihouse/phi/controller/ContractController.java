package com.group7.minihouse.phi.controller;

import com.group7.minihouse.phi.dto.ContractAddendumDtos.AddendumResponse;
import com.group7.minihouse.phi.dto.ContractAddendumDtos.CreateAddendumRequest;
import com.group7.minihouse.phi.dto.ContractDtos.AdjustRequest;
import com.group7.minihouse.phi.dto.ContractDtos.ContractDetail;
import com.group7.minihouse.phi.dto.ContractDtos.ContractResponse;
import com.group7.minihouse.phi.dto.ContractDtos.ContractSearch;
import com.group7.minihouse.phi.dto.ContractDtos.CreateContractRequest;
import com.group7.minihouse.phi.dto.ContractDtos.ExtendRequest;
import com.group7.minihouse.phi.dto.ContractDtos.PaymentTermsRequest;
import com.group7.minihouse.phi.dto.ContractDtos.PricingRequest;
import com.group7.minihouse.phi.dto.ContractDtos.TerminateRequest;
import com.group7.minihouse.phi.dto.ContractDtos.TransferRequest;
import com.group7.minihouse.phi.dto.ContractDtos.UtilityTermsRequest;
import com.group7.minihouse.phi.dto.ContractWorkflowDtos.CancelRequest;
import com.group7.minihouse.phi.dto.ContractWorkflowDtos.ChangeRequest;
import com.group7.minihouse.phi.dto.ContractWorkflowDtos.DraftDatesRequest;
import com.group7.minihouse.phi.dto.ContractWorkflowDtos.ReviseRequest;
import com.group7.minihouse.phi.dto.ContractWorkflowDtos.SubmitResponse;
import com.group7.minihouse.phi.dto.ContractWorkflowDtos.VersionResponse;
import com.group7.minihouse.phi.service.AddendumService;
import com.group7.minihouse.phi.service.ContractService;
import com.group7.minihouse.phi.service.ContractWorkflowService;
import com.group7.minihouse.shared.dto.ApiResponse;
import com.group7.minihouse.shared.dto.PageResponse;
import com.group7.minihouse.shared.export.TableExporter;
import com.group7.minihouse.shared.security.AuthUser;
import com.group7.minihouse.shared.security.CurrentUser;
import com.group7.minihouse.shared.storage.FileStorage;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import org.springframework.core.io.PathResource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * UC41-51: hop dong thue phong. Nhan vien (LANDLORD, MANAGER) quan ly; xem hop dong cua minh qua /api/me/contracts
 * (TENANT). @PreAuthorize chi co tac dung khi app.security.enabled=true.
 */
@RestController
public class ContractController {

    private static final String STAFF = "hasAnyRole('LANDLORD','MANAGER')";
    private static final String SIGNING_STAFF = "hasAnyRole('LANDLORD','MANAGER','CASHIER')";

    private final ContractService service;
    private final ContractWorkflowService workflow;
    private final AddendumService addenda;
    private final FileStorage fileStorage;

    public ContractController(ContractService service, ContractWorkflowService workflow, AddendumService addenda,
                              FileStorage fileStorage) {
        this.service = service;
        this.workflow = workflow;
        this.addenda = addenda;
        this.fileStorage = fileStorage;
    }

    @PostMapping("/api/contracts")
    @PreAuthorize(STAFF)
    public ApiResponse<ContractResponse> create(@RequestBody CreateContractRequest req,
                                                @AuthenticationPrincipal AuthUser user, HttpServletRequest http) {
        return ApiResponse.ok(service.create(req, actor(user), http.getRemoteAddr()));
    }

    /** Xem trước tờ hợp đồng từ dữ liệu đang điền trong form (không lưu gì). */
    @PostMapping("/api/contracts/preview")
    @PreAuthorize(STAFF)
    public ApiResponse<com.group7.minihouse.shared.export.PaperDocument> preview(@RequestBody CreateContractRequest req) {
        return ApiResponse.ok(service.preview(req));
    }

    @GetMapping("/api/contracts/preflight")
    @PreAuthorize(STAFF)
    public ApiResponse<java.util.List<String>> preflight(@RequestParam Integer roomId, @RequestParam Integer tenantId) {
        return ApiResponse.ok(service.preflight(roomId, tenantId));
    }

    @GetMapping("/api/contracts")
    @PreAuthorize(STAFF)
    public ApiResponse<PageResponse<ContractResponse>> search(
            @RequestParam(required = false) Integer propertyId,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Integer endingWithinDays,
            @RequestParam(required = false) String startFrom,
            @RequestParam(required = false) String startTo,
            @RequestParam(required = false) String endFrom,
            @RequestParam(required = false) String endTo,
            @RequestParam(required = false) BigDecimal rentMin,
            @RequestParam(required = false) BigDecimal rentMax,
            @RequestParam(required = false) String paymentMethod,
            @RequestParam(defaultValue = "createdAt") String sort,
            @RequestParam(defaultValue = "desc") String dir,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(service.search(new ContractSearch(propertyId, keyword, status, endingWithinDays,
                startFrom, startTo, endFrom, endTo, rentMin, rentMax, paymentMethod, sort, dir, page, size)));
    }

    @GetMapping("/api/contracts/occupied-room-ids")
    @PreAuthorize(STAFF)
    public ApiResponse<List<Integer>> occupiedRoomIds() {
        return ApiResponse.ok(service.occupiedRoomIds());
    }

    @GetMapping("/api/contracts/{id}/versions")
    @PreAuthorize(STAFF)
    public ApiResponse<List<VersionResponse>> versions(@PathVariable Integer id) {
        return ApiResponse.ok(workflow.listVersions(id));
    }

    @GetMapping("/api/contracts/{id}")
    @PreAuthorize(STAFF)
    public ApiResponse<ContractDetail> detail(@PathVariable Integer id) {
        return ApiResponse.ok(service.detail(id));
    }

    @PutMapping("/api/contracts/{id}/pricing")
    @PreAuthorize(STAFF)
    public ApiResponse<ContractResponse> pricing(@PathVariable Integer id, @RequestBody PricingRequest req,
                                                 @AuthenticationPrincipal AuthUser user, HttpServletRequest http) {
        return ApiResponse.ok(service.updatePricing(id, req, actor(user), http.getRemoteAddr()));
    }

    @PutMapping("/api/contracts/{id}/payment-terms")
    @PreAuthorize(STAFF)
    public ApiResponse<ContractResponse> paymentTerms(@PathVariable Integer id,
                                                      @RequestBody PaymentTermsRequest req,
                                                      @AuthenticationPrincipal AuthUser user,
                                                      HttpServletRequest http) {
        return ApiResponse.ok(service.updatePaymentTerms(id, req, actor(user), http.getRemoteAddr()));
    }

    @PutMapping("/api/contracts/{id}/utility-terms")
    @PreAuthorize(STAFF)
    public ApiResponse<ContractResponse> utilityTerms(@PathVariable Integer id,
                                                      @RequestBody UtilityTermsRequest req,
                                                      @AuthenticationPrincipal AuthUser user,
                                                      HttpServletRequest http) {
        return ApiResponse.ok(service.updateUtilityTerms(id, req, actor(user), http.getRemoteAddr()));
    }

    /** UC45 + UC47: tai PDF hop dong (nhan vien). */
    @GetMapping("/api/contracts/{id}/pdf")
    @PreAuthorize(SIGNING_STAFF)
    public ResponseEntity<byte[]> pdf(@PathVariable Integer id, @AuthenticationPrincipal AuthUser user) {
        // Thu ngân chỉ cần PDF để in cho hai bên ký tại quầy: bản hợp đồng có CCCD/địa chỉ, nên chỉ cho khi đang chờ ký
        boolean cashierOnly = user != null && !user.hasRole("LANDLORD") && !user.hasRole("MANAGER");
        if (cashierOnly) {
            service.requirePrintableForCashier(id);
        }
        return pdfResponse(service.pdf(id, actor(user)), id);
    }

    @PostMapping("/api/contracts/{id}/send")
    @PreAuthorize(STAFF)
    public ApiResponse<Void> send(@PathVariable Integer id, @AuthenticationPrincipal AuthUser user,
                                  HttpServletRequest http) {
        return ApiResponse.ok(service.send(id, actor(user), http.getRemoteAddr()), null);
    }

    @PostMapping("/api/contracts/{id}/submit")
    @PreAuthorize(SIGNING_STAFF)
    public ApiResponse<SubmitResponse> submit(@PathVariable Integer id, @AuthenticationPrincipal AuthUser user,
                                             HttpServletRequest http) {
        return ApiResponse.ok(workflow.submit(id, actor(user), http.getRemoteAddr()));
    }

    @PutMapping("/api/contracts/{id}/draft-dates")
    @PreAuthorize(STAFF)
    public ApiResponse<ContractResponse> updateDraftDates(@PathVariable Integer id, @RequestBody DraftDatesRequest req,
                                                          @AuthenticationPrincipal AuthUser user, HttpServletRequest http) {
        return ApiResponse.ok(workflow.updateDraftDates(id, req, actor(user), http.getRemoteAddr()));
    }

    @PutMapping("/api/contracts/{id}/revise")
    @PreAuthorize(STAFF)
    public ApiResponse<ContractResponse> revise(@PathVariable Integer id, @RequestBody ReviseRequest req,
                                                @AuthenticationPrincipal AuthUser user, HttpServletRequest http) {
        return ApiResponse.ok(workflow.revise(id, req, actor(user), http.getRemoteAddr()));
    }

    @PostMapping(value = "/api/contracts/{id}/sign-in-person", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize(SIGNING_STAFF)
    public ApiResponse<ContractResponse> signInPerson(@PathVariable Integer id, @RequestParam("image") MultipartFile image,
                                                      @RequestParam(value = "method", required = false) String method,
                                                      @RequestParam(value = "versionNo", required = false) Integer versionNo,
                                                      @AuthenticationPrincipal AuthUser user, HttpServletRequest http)
            throws IOException {
        return ApiResponse.ok(workflow.signInPerson(id, image.getBytes(), method, versionNo, actor(user), http.getRemoteAddr()));
    }

    @PostMapping(value = "/api/contracts/{id}/landlord-sign", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAnyRole('LANDLORD','MANAGER')")
    public ApiResponse<ContractResponse> landlordSign(@PathVariable Integer id, @RequestParam("image") MultipartFile image,
                                                      @RequestParam(value = "method", required = false) String method,
                                                      @RequestParam(value = "versionNo", required = false) Integer versionNo,
                                                      @AuthenticationPrincipal AuthUser user, HttpServletRequest http)
            throws IOException {
        return ApiResponse.ok(workflow.signAsLandlord(id, image.getBytes(), method, versionNo, actor(user), http.getRemoteAddr()));
    }

    @PostMapping("/api/contracts/{id}/cancel")
    @PreAuthorize(STAFF)
    public ApiResponse<ContractResponse> cancel(@PathVariable Integer id, @RequestBody CancelRequest req,
                                                @AuthenticationPrincipal AuthUser user, HttpServletRequest http) {
        return ApiResponse.ok(workflow.cancel(id, req.reason(), actor(user), http.getRemoteAddr()));
    }

    /** Nhân viên bổ sung ảnh còn thiếu cho chữ ký của khách trên hợp đồng đang hiệu lực. */
    @PostMapping(value = "/api/contracts/{id}/sign", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize(STAFF)
    public ApiResponse<ContractResponse> sign(@PathVariable Integer id, @RequestParam("file") MultipartFile file,
                                              @RequestParam(value = "method", required = false) String method,
                                              @AuthenticationPrincipal AuthUser user, HttpServletRequest http)
            throws IOException {
        return ApiResponse.ok(service.sign(id, file.getBytes(), method, actor(user), http.getRemoteAddr()));
    }

    @PutMapping("/api/contracts/{id}/extend")
    @PreAuthorize(STAFF)
    public ApiResponse<AddendumResponse> extend(@PathVariable Integer id, @RequestBody ExtendRequest req,
                                                @AuthenticationPrincipal AuthUser user, HttpServletRequest http) {
        var addendum = new CreateAddendumRequest("EXTENSION", req.newEndDate(), null, null, null);
        return ApiResponse.ok(addenda.create(id, addendum, actor(user), http.getRemoteAddr()));
    }

    @PostMapping("/api/contracts/{id}/addenda")
    @PreAuthorize(STAFF)
    public ApiResponse<AddendumResponse> createAddendum(@PathVariable Integer id, @RequestBody CreateAddendumRequest req,
                                                       @AuthenticationPrincipal AuthUser user, HttpServletRequest http) {
        return ApiResponse.ok(addenda.create(id, req, actor(user), http.getRemoteAddr()));
    }

    @GetMapping("/api/contracts/{id}/addenda")
    @PreAuthorize(STAFF)
    public ApiResponse<List<AddendumResponse>> listAddenda(@PathVariable Integer id) {
        return ApiResponse.ok(addenda.list(id));
    }

    @PostMapping(value = "/api/contracts/{id}/addenda/{no}/sign-in-person", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize(SIGNING_STAFF)
    public ApiResponse<AddendumResponse> signAddendumInPerson(@PathVariable Integer id, @PathVariable Integer no,
                                                              @RequestParam("image") MultipartFile image,
                                                              @AuthenticationPrincipal AuthUser user,
                                                              HttpServletRequest http) throws IOException {
        return ApiResponse.ok(addenda.signInPerson(id, no, image.getBytes(), actor(user), http.getRemoteAddr()));
    }

    @PostMapping(value = "/api/contracts/{id}/addenda/{no}/landlord-sign", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize(STAFF)
    public ApiResponse<AddendumResponse> landlordSignAddendum(@PathVariable Integer id, @PathVariable Integer no,
                                                              @RequestParam("image") MultipartFile image,
                                                              @AuthenticationPrincipal AuthUser user,
                                                              HttpServletRequest http) throws IOException {
        return ApiResponse.ok(addenda.signAsLandlord(id, no, image.getBytes(), actor(user), http.getRemoteAddr()));
    }

    @PostMapping("/api/contracts/{id}/addenda/{no}/cancel")
    @PreAuthorize(STAFF)
    public ApiResponse<AddendumResponse> cancelAddendum(@PathVariable Integer id, @PathVariable Integer no,
                                                        @RequestBody CancelRequest req,
                                                        @AuthenticationPrincipal AuthUser user, HttpServletRequest http) {
        return ApiResponse.ok(addenda.cancel(id, no, req.reason(), actor(user), http.getRemoteAddr()));
    }

    @PatchMapping("/api/contracts/{id}")
    @PreAuthorize(STAFF)
    public ApiResponse<ContractResponse> adjust(@PathVariable Integer id, @RequestBody AdjustRequest req,
                                                @AuthenticationPrincipal AuthUser user, HttpServletRequest http) {
        return ApiResponse.ok(service.adjust(id, req, actor(user), http.getRemoteAddr()));
    }

    @PostMapping("/api/contracts/{id}/transfer")
    @PreAuthorize(STAFF)
    public ApiResponse<ContractResponse> transfer(@PathVariable Integer id, @RequestBody TransferRequest req,
                                                  @AuthenticationPrincipal AuthUser user, HttpServletRequest http) {
        return ApiResponse.ok(service.transferRoom(id, req, actor(user), http.getRemoteAddr()));
    }

    @PostMapping("/api/contracts/{id}/terminate")
    @PreAuthorize(STAFF)
    public ApiResponse<ContractResponse> terminate(@PathVariable Integer id, @RequestBody TerminateRequest req,
                                                   @AuthenticationPrincipal AuthUser user, HttpServletRequest http) {
        return ApiResponse.ok(service.terminate(id, req, actor(user), http.getRemoteAddr()));
    }

    /** Anh chu ky: cong khai, ten file la UUID ngau nhien. */
    @GetMapping("/api/contracts/signatures/{name}")
    public ResponseEntity<PathResource> signature(@PathVariable String name) {
        return fileStorage.find(ContractService.SIGNATURE_FOLDER, name)
                .map(p -> ResponseEntity.ok()
                        .contentType(MediaType.parseMediaType(FileStorage.contentTypeOf(name)))
                        .header("X-Content-Type-Options", "nosniff")
                        .cacheControl(CacheControl.maxAge(Duration.ofHours(1)).cachePublic())
                        .body(new PathResource(p)))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping("/api/contracts/{id}/versions/{versionNo}/paper-signatures/{party}")
    @PreAuthorize(SIGNING_STAFF)
    public ResponseEntity<PathResource> paperSignature(@PathVariable Integer id, @PathVariable Integer versionNo,
                                                       @PathVariable String party, @AuthenticationPrincipal AuthUser user) {
        CurrentUser.requireUserId(user);
        var path = service.paperSignature(id, versionNo, party);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .header("X-Content-Type-Options", "nosniff")
                .contentType(MediaType.parseMediaType(FileStorage.contentTypeOf(path.getFileName().toString())))
                .body(new PathResource(path));
    }

    // ------------------------------------------------------------------ nguoi thue (UC36/37)

    @GetMapping("/api/me/contracts")
    public ApiResponse<List<ContractResponse>> mine(@AuthenticationPrincipal AuthUser user) {
        return ApiResponse.ok(service.mine(CurrentUser.requireTenantId(user)));
    }

    @GetMapping("/api/me/contracts/{id}")
    public ApiResponse<ContractDetail> mineDetail(@PathVariable Integer id, @AuthenticationPrincipal AuthUser user) {
        return ApiResponse.ok(service.detailOfTenant(id, CurrentUser.requireTenantId(user)));
    }

    @GetMapping("/api/me/contracts/{id}/versions")
    @PreAuthorize("hasRole('TENANT')")
    public ApiResponse<List<VersionResponse>> mineVersions(@PathVariable Integer id,
                                                          @AuthenticationPrincipal AuthUser user) {
        return ApiResponse.ok(workflow.listVersionsOfTenant(id, CurrentUser.requireTenantId(user)));
    }

    @GetMapping("/api/me/contracts/{id}/addenda")
    @PreAuthorize("hasRole('TENANT')")
    public ApiResponse<List<AddendumResponse>> mineAddenda(@PathVariable Integer id, @AuthenticationPrincipal AuthUser user) {
        return ApiResponse.ok(addenda.listOfTenant(id, CurrentUser.requireTenantId(user)));
    }

    @PostMapping(value = "/api/me/contracts/{id}/addenda/{no}/sign", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasRole('TENANT')")
    public ApiResponse<AddendumResponse> mineSignAddendum(@PathVariable Integer id, @PathVariable Integer no,
                                                          @RequestParam("file") MultipartFile file,
                                                          @AuthenticationPrincipal AuthUser user,
                                                          HttpServletRequest http) throws IOException {
        return ApiResponse.ok(addenda.signAsTenant(id, no, CurrentUser.requireTenantId(user), file.getBytes(),
                CurrentUser.requireUserId(user), http.getRemoteAddr()));
    }

    @PostMapping("/api/me/contracts/{id}/change-request")
    @PreAuthorize("hasRole('TENANT')")
    public ApiResponse<ContractResponse> requestChange(@PathVariable Integer id, @RequestBody ChangeRequest req,
                                                       @AuthenticationPrincipal AuthUser user) {
        return ApiResponse.ok(workflow.requestChange(id, CurrentUser.requireTenantId(user), req.clauseText(),
                req.reason()));
    }

    @PostMapping(value = "/api/me/contracts/{id}/sign", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<ContractResponse> mineSign(@PathVariable Integer id, @RequestParam("file") MultipartFile file,
                                                  @RequestParam(value = "versionNo", required = false) Integer versionNo,
                                                  @AuthenticationPrincipal AuthUser user, HttpServletRequest http)
            throws IOException {
        return ApiResponse.ok(workflow.signByTenant(id, CurrentUser.requireTenantId(user), file.getBytes(),
                CurrentUser.requireUserId(user), versionNo, http.getRemoteAddr()));
    }

    private static ResponseEntity<byte[]> pdfResponse(byte[] data, Integer id) {
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(TableExporter.PDF_TYPE))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename("hop-dong-" + id + ".pdf").build().toString())
                .body(data);
    }

    /** Tat bao mat (dev) thi khong co nguoi dung: tra null, service bo qua ghi nhat ky va nguoi sua. */
    private static Integer actor(AuthUser user) {
        return user == null ? null : user.userId();
    }
}

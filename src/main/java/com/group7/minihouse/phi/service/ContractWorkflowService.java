package com.group7.minihouse.phi.service;

import com.group7.minihouse.phi.dto.ContractDtos.ContractResponse;
import com.group7.minihouse.phi.dto.ContractDtos.PaymentTermsRequest;
import com.group7.minihouse.phi.dto.ContractDtos.PricingRequest;
import com.group7.minihouse.phi.dto.ContractDtos.UtilityTermsRequest;
import com.group7.minihouse.phi.dto.ContractWorkflowDtos.DraftDatesRequest;
import com.group7.minihouse.phi.dto.ContractWorkflowDtos.ReviseRequest;
import com.group7.minihouse.phi.dto.ContractWorkflowDtos.SignatureResponse;
import com.group7.minihouse.phi.dto.ContractWorkflowDtos.SubmitResponse;
import com.group7.minihouse.phi.dto.ContractWorkflowDtos.VersionResponse;
import com.group7.minihouse.phi.repository.ContractChangeRequestRepository;
import com.group7.minihouse.phi.repository.ContractSignatureRepository;
import com.group7.minihouse.phi.repository.ContractVersionRepository;
import com.group7.minihouse.shared.entity.ContractChangeRequest;
import com.group7.minihouse.shared.entity.ContractSignature;
import com.group7.minihouse.shared.entity.ContractVersion;
import com.group7.minihouse.shared.entity.RentalContract;
import com.group7.minihouse.shared.entity.Room;
import com.group7.minihouse.shared.entity.User;
import com.group7.minihouse.shared.exception.BusinessException;
import com.group7.minihouse.shared.util.DepositLedger;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class ContractWorkflowService {

    private static final String TENANT = "TENANT";
    private static final String LANDLORD = "LANDLORD";

    private final ContractService contracts;
    private final ContractVersionRepository versions;
    private final ContractSignatureRepository signatures;
    private final ContractChangeRequestRepository changeRequests;
    private final TenantAccountService tenantAccounts;
    private final EntityManager em;

    public ContractWorkflowService(ContractService contracts, ContractVersionRepository versions,
                                   ContractSignatureRepository signatures, ContractChangeRequestRepository changeRequests,
                                   TenantAccountService tenantAccounts, EntityManager em) {
        this.contracts = contracts;
        this.versions = versions;
        this.signatures = signatures;
        this.changeRequests = changeRequests;
        this.tenantAccounts = tenantAccounts;
        this.em = em;
    }

    @Transactional(readOnly = true)
    public List<VersionResponse> listVersions(Integer contractId) {
        return versionHistory(contracts.load(contractId).getContractId());
    }

    @Transactional(readOnly = true)
    public List<VersionResponse> listVersionsOfTenant(Integer contractId, Integer tenantId) {
        return versionHistory(contracts.loadOfTenant(contractId, tenantId).getContractId());
    }

    private List<VersionResponse> versionHistory(Integer contractId) {
        var rows = versions.findByContractContractIdOrderByVersionNoDesc(contractId);
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<Integer, List<SignatureResponse>> byVersion = new HashMap<>();
        for (var signature : signatures
                .findByContractContractIdAndAddendumIdIsNullOrderBySignedAtAscSignatureIdAsc(contractId)) {
            byVersion.computeIfAbsent(signature.getVersionNo(), key -> new ArrayList<>())
                    .add(SignatureResponse.from(signature));
        }
        return rows.stream().map(version -> new VersionResponse(version.getVersionNo(), version.getCreatedAt(),
                version.getReason(), version.getContentSnapshot(), byVersion.getOrDefault(version.getVersionNo(), List.of())))
                .toList();
    }

    public SubmitResponse submit(Integer contractId, Integer actorId, String ip) {
        RentalContract c = contracts.lock(contractId);
        requireStatus(c, "DRAFT");
        requireComplete(c);

        // Hai hợp đồng của cùng một khách có thể được gửi đồng thời.
        em.refresh(c.getTenant(), LockModeType.PESSIMISTIC_WRITE);
        Integer tenantId = c.getTenant().getTenantId();
        var account = tenantAccounts.accountInfo(tenantId);
        Integer userId = account.userId();
        String temporaryPassword = null;
        if (!account.exists()) {
            var created = tenantAccounts.createAccount(tenantId, actorId, ip);
            userId = created.userId();
            temporaryPassword = created.temporaryPassword();
        }
        if (versions.findFirstByContractContractIdOrderByVersionNoDesc(contractId).isEmpty()) {
            saveVersion(c, 1, null, actorId);
        }
        ContractLifecycle.move(c, "PENDING_TENANT_SIGN");
        contracts.record(c, "SUBMITTED", "DRAFT", c.getStatus(), actorId);
        contracts.send(c, user(userId), actorId, ip);
        return new SubmitResponse(contracts.toResponse(c), temporaryPassword);
    }

    public ContractResponse requestChange(Integer contractId, Integer tenantId, String clauseText, String reason) {
        RentalContract c = contracts.lockOfTenant(contractId, tenantId);
        requireStatus(c, "PENDING_TENANT_SIGN");
        String clause = requiredText(clauseText, "Điều khoản cần sửa", 1000);
        String why = requiredText(reason, "Lý do yêu cầu sửa", 500);
        Integer requesterId = tenantAccounts.accountInfo(tenantId).userId();
        if (requesterId == null) {
            throw conflict("Khách thuê chưa có tài khoản để yêu cầu sửa hợp đồng");
        }
        var request = new ContractChangeRequest();
        request.setContract(c);
        request.setVersionNo(latestVersion(c));
        request.setRequestedBy(user(requesterId));
        request.setClauseText(clause);
        request.setReason(why);
        request.setStatus("OPEN");
        request.setCreatedAt(LocalDateTime.now());
        changeRequests.save(request);
        ContractLifecycle.move(c, "CHANGE_REQUESTED");
        contracts.record(c, "CHANGE_REQUESTED", "PENDING_TENANT_SIGN", why, requesterId);
        return contracts.toResponse(c);
    }

    public ContractResponse updateDraftDates(Integer contractId, DraftDatesRequest req, Integer actorId, String ip) {
        RentalContract c = contracts.lock(contractId);
        requireStatus(c, "DRAFT");
        if (req == null) {
            throw bad("Thiếu ngày bắt đầu hoặc kết thúc hợp đồng");
        }
        LocalDate start = req.startDate() == null ? c.getStartDate() : req.startDate();
        LocalDate end = req.endDate() == null ? c.getEndDate() : req.endDate();
        validateDates(start, end);
        confirmUnbilledDays(c, start, req.acknowledgeUnbilledDays(), actorId, ip);
        c.setStartDate(start);
        c.setEndDate(end);
        return contracts.toResponse(c);
    }

    public ContractResponse revise(Integer contractId, ReviseRequest req, Integer actorId, String ip) {
        RentalContract c = contracts.lock(contractId);
        requireStatus(c, "CHANGE_REQUESTED");
        if (req == null) {
            throw bad("Thiếu nội dung chỉnh sửa hợp đồng");
        }
        LocalDate start = req.startDate() == null ? c.getStartDate() : req.startDate();
        LocalDate end = req.endDate() == null ? c.getEndDate() : req.endDate();
        validateDates(start, end);
        String paymentMethod = ContractService.checkedPaymentMethod(
                req.paymentMethod() == null ? c.getPaymentMethod() : req.paymentMethod());
        String reason = req.reason() == null ? null : req.reason().trim();
        if (reason != null && reason.length() > 255) {
            throw bad("Lý do sửa hợp đồng tối đa 255 ký tự");
        }
        int oldVersion = latestVersion(c);
        int newVersion = oldVersion + 1;
        contracts.applyPricing(c, new PricingRequest(req.monthlyRentPrice(), req.depositAmount(),
                req.paymentCycleMonths(), req.paymentDueDay()), actorId);
        confirmUnbilledDays(c, start, req.acknowledgeUnbilledDays(), actorId, ip);
        contracts.applyPaymentTerms(c, new PaymentTermsRequest(req.lateFeePerDay(), req.depositRefundConditions(),
                null, null),
                actorId);
        contracts.applyUtilityTerms(c, new UtilityTermsRequest(req.electricTerms(), req.waterTerms(), req.serviceTerms(),
                req.electricUnitPrice(), req.waterUnitPrice(), req.rentIncreaseNoticeDays(),
                req.handoverElectricMeter(), req.handoverWaterMeter()), actorId);
        c.setStartDate(start);
        c.setEndDate(end);
        c.setPaymentMethod(paymentMethod);
        requireComplete(c);
        saveVersion(c, newVersion, reason, actorId);

        LocalDateTime resolvedAt = LocalDateTime.now();
        for (var request : changeRequests.findByContractContractIdAndStatus(contractId, "OPEN")) {
            request.setStatus("RESOLVED");
            request.setResolvedInVersionNo(newVersion);
            request.setResolvedAt(resolvedAt);
        }
        ContractLifecycle.move(c, "PENDING_TENANT_SIGN");
        contracts.record(c, "REVISED", String.valueOf(oldVersion), String.valueOf(newVersion), actorId);
        contracts.audit(actorId, "REVISE_CONTRACT", "Sửa hợp đồng " + c.getContractCode() + " lên bản " + newVersion, ip);
        return contracts.toResponse(c);
    }

    private static void validateDates(LocalDate start, LocalDate end) {
        if (!end.isAfter(start)) {
            throw bad("Ngày kết thúc phải sau ngày bắt đầu");
        }
    }

    private void confirmUnbilledDays(RentalContract c, LocalDate start, Boolean acknowledged, Integer actorId, String ip) {
        LocalDate movedInOn = c.getMovedInOn();
        if (movedInOn == null || !start.isAfter(movedInOn) || start.equals(c.getStartDate())) {
            return;
        }
        long days = ChronoUnit.DAYS.between(movedInOn, start);
        BigDecimal amount = unbilledRent(c.getMonthlyRentPrice(), movedInOn, start.minusDays(1));
        String summary = days + " ngày đã ở không tính tiền (khoảng " + amount.stripTrailingZeros().toPlainString() + " đồng)";
        if (!Boolean.TRUE.equals(acknowledged)) {
            throw conflict(summary + ". Hãy đặt ngày bắt đầu bằng ngày vào ở hoặc tick xác nhận miễn tiền khoảng này.");
        }
        contracts.audit(actorId, "CONFIRM_UNBILLED_DAYS", "Hợp đồng " + c.getContractCode() + " có " + summary, ip);
    }

    private static BigDecimal unbilledRent(BigDecimal monthlyRent, LocalDate firstDay, LocalDate lastDay) {
        YearMonth firstMonth = YearMonth.from(firstDay);
        YearMonth lastMonth = YearMonth.from(lastDay);
        if (firstMonth.equals(lastMonth)) {
            int days = lastDay.getDayOfMonth() - firstDay.getDayOfMonth() + 1;
            return BillingService.prorateRent(monthlyRent, days, firstMonth.lengthOfMonth());
        }
        BigDecimal firstAmount = BillingService.prorateRent(monthlyRent,
                firstMonth.lengthOfMonth() - firstDay.getDayOfMonth() + 1, firstMonth.lengthOfMonth());
        BigDecimal lastAmount = BillingService.prorateRent(monthlyRent, lastDay.getDayOfMonth(), lastMonth.lengthOfMonth());
        // Mỗi tháng trọn vẹn giữa hai mốc tính đủ giá thuê tháng.
        long fullMonths = ChronoUnit.MONTHS.between(firstMonth, lastMonth) - 1;
        return firstAmount.add(monthlyRent.multiply(BigDecimal.valueOf(fullMonths))).add(lastAmount);
    }

    public ContractResponse signAsTenant(Integer contractId, Integer tenantId, byte[] image, String ip) {
        RentalContract c = contracts.lockOfTenant(contractId, tenantId);
        requireStatus(c, "PENDING_TENANT_SIGN");
        Integer signerId = tenantAccounts.accountInfo(tenantId).userId();
        if (signerId == null) {
            throw conflict("Khách thuê chưa có tài khoản để ký hợp đồng từ xa");
        }
        return signTenant(c, latestVersion(c), image, signerId, null, "REMOTE", ip);
    }

    /** Đường ký từ xa hiện có, bao gồm bổ sung ảnh cho hợp đồng đã backfill. */
    public ContractResponse signByTenant(Integer contractId, Integer tenantId, byte[] image, Integer actorId,
                                         Integer versionNo, String ip) {
        RentalContract c = contracts.lockOfTenant(contractId, tenantId);
        if (ContractService.LIVE.contains(c.getStatus())) {
            return contracts.uploadLegacyTenantSignature(c, image, actorId, ip);
        }
        requireStatus(c, "PENDING_TENANT_SIGN");
        int latest = latestVersion(c);
        if (versionNo == null ? latest > 1 : versionNo != latest) {
            throw conflict("Phiên bản hợp đồng đã thay đổi, hãy tải lại và xem bản mới trước khi ký");
        }
        return signTenant(c, latest, image, actorId, null, "REMOTE", ip);
    }

    public ContractResponse signInPerson(Integer contractId, byte[] image, Integer staffUserId, String ip) {
        return signInPerson(contractId, image, "PAD", null, staffUserId, ip);
    }

    public ContractResponse signInPerson(Integer contractId, byte[] image, String method, Integer versionNo,
                                         Integer staffUserId, String ip) {
        boolean paper = ContractService.isPaperMethod(method);
        RentalContract c = contracts.lock(contractId);
        requireStatus(c, "PENDING_TENANT_SIGN");
        int version = latestSigningVersion(c, versionNo);
        Integer signerId = tenantAccounts.accountInfo(c.getTenant().getTenantId()).userId();
        return signTenant(c, version, image, signerId, staffUserId, paper ? "PAPER" : "IN_PERSON", ip);
    }

    public ContractResponse signAsLandlord(Integer contractId, byte[] image, Integer landlordUserId, String ip) {
        return signAsLandlord(contractId, image, "PAD", null, landlordUserId, ip);
    }

    public ContractResponse signAsLandlord(Integer contractId, byte[] image, String method, Integer versionNo,
                                           Integer landlordUserId, String ip) {
        boolean paper = ContractService.isPaperMethod(method);
        Room room = contracts.load(contractId).getRoom();
        em.refresh(room, LockModeType.PESSIMISTIC_WRITE);
        RentalContract c = contracts.lock(contractId);
        requireStatus(c, "PENDING_LANDLORD_SIGN");
        int version = latestSigningVersion(c, versionNo);
        if (!hasSignature(c, version, TENANT)) {
            throw conflict("Khách thuê chưa ký phiên bản hiện tại của hợp đồng");
        }
        if (!"VACANT".equals(room.getStatus()) || room.activeHold(LocalDateTime.now()) != null) {
            throw conflict("Phòng không trống hoặc đang được giữ chỗ");
        }
        String url = saveSignature(c, version, LANDLORD, paper ? "PAPER" : "REMOTE", image, landlordUserId, null, ip);
        ContractLifecycle.move(c, "ACTIVE");
        room.setStatus("RENTED");
        contracts.record(c, "LANDLORD_SIGNED", "PENDING_LANDLORD_SIGN",
                paper ? ContractService.paperSignatureUrl(contractId, version, LANDLORD) : url, landlordUserId);
        contracts.audit(landlordUserId, "LANDLORD_SIGN_CONTRACT", "Ký bên cho thuê hợp đồng " + c.getContractCode(), ip);
        return contracts.toResponse(c);
    }

    public ContractResponse cancel(Integer contractId, String reason, Integer actorId, String ip) {
        RentalContract c = contracts.lock(contractId);
        if (!ContractLifecycle.PRE_EFFECTIVE.contains(c.getStatus())) {
            throw conflict("Chỉ được hủy hợp đồng chưa có hiệu lực");
        }
        String why = reason == null ? "" : reason.trim();
        if (why.length() < 10) {
            throw bad("Cần lý do hủy hợp đồng ít nhất 10 ký tự");
        }
        String previous = c.getStatus();
        BigDecimal held = DepositLedger.collected(em, contractId);
        ContractLifecycle.move(c, "CANCELLED");
        contracts.record(c, "CANCELLED", previous, why, actorId);
        String description = "Hủy hợp đồng " + c.getContractCode() + " vì " + why;
        if (held.signum() > 0) {
            String depositNote = "Đã thu cọc " + held.stripTrailingZeros().toPlainString()
                    + " đồng chưa hoàn khi hủy hợp đồng";
            contracts.record(c, "DEPOSIT_HELD", held.toPlainString(), depositNote, actorId);
            description += ". " + depositNote;
        }
        contracts.audit(actorId, "CANCEL_CONTRACT", description, ip);
        return contracts.toResponse(c);
    }

    private ContractResponse signTenant(RentalContract c, int version, byte[] image, Integer signerId,
                                         Integer witnessId, String method, String ip) {
        String url = saveSignature(c, version, TENANT, method, image, signerId, witnessId, ip);
        contracts.setTenantSignatureUrl(c,
                "PAPER".equals(method) ? ContractService.paperSignatureUrl(c.getContractId(), version, TENANT) : url,
                witnessId == null ? signerId : witnessId, ip);
        ContractLifecycle.move(c, "PENDING_LANDLORD_SIGN");
        if (c.getResidenceRemindedOn() == null) {
            c.setResidenceRemindedOn(java.time.LocalDate.now()); // điều khoản tự đăng ký tạm trú nằm trong bản hợp đồng khách vừa ký
        }
        return contracts.toResponse(c);
    }

    private String saveSignature(RentalContract c, int version, String party, String method, byte[] image,
                                 Integer signerId, Integer witnessId, String ip) {
        if (hasSignature(c, version, party)) {
            throw conflict("Bên này đã ký phiên bản hợp đồng hiện tại");
        }
        String url = "PAPER".equals(method) ? contracts.savePaperSignature(image) : contracts.saveSignature(image);
        var signature = new ContractSignature();
        signature.setContract(c);
        signature.setVersionNo(version);
        signature.setParty(party);
        signature.setSignedAt(LocalDateTime.now());
        signature.setMethod(method);
        signature.setSignatureUrl(url);
        signature.setSignerUser(user(signerId));
        signature.setWitnessUser(user(witnessId));
        signature.setIp(ip);
        signatures.save(signature);
        return url;
    }

    private boolean hasSignature(RentalContract c, int version, String party) {
        return signatures.existsByContractContractIdAndVersionNoAndAddendumIdAndParty(
                c.getContractId(), version, null, party);
    }

    private int latestVersion(RentalContract c) {
        return versions.findFirstByContractContractIdOrderByVersionNoDesc(c.getContractId())
                .map(ContractVersion::getVersionNo)
                .orElseThrow(() -> conflict("Hợp đồng chưa có phiên bản để ký hoặc yêu cầu sửa"));
    }

    private int latestSigningVersion(RentalContract c, Integer expectedVersion) {
        int version = latestVersion(c);
        if (expectedVersion != null && expectedVersion != version) {
            throw conflict("Phiên bản hợp đồng đã thay đổi, hãy tải lại và xem bản mới trước khi ký");
        }
        return version;
    }

    private void saveVersion(RentalContract c, int versionNo, String reason, Integer actorId) {
        var version = new ContractVersion();
        version.setContract(c);
        version.setVersionNo(versionNo);
        version.setCreatedBy(user(actorId));
        version.setCreatedAt(LocalDateTime.now());
        version.setContentSnapshot(snapshot(c));
        version.setReason(reason);
        versions.save(version);
    }

    private static String snapshot(RentalContract c) {
        return """
                Mã hợp đồng: %s
                Phòng: %s
                Khách thuê: %s (mã %s)
                Thời hạn: %s đến %s
                Giá thuê: %s đồng/tháng
                Tiền cọc: %s đồng
                Chu kỳ: %s tháng/lần
                Hạn thanh toán: ngày %s
                Phạt trễ hạn: %s đồng/ngày
                Đơn giá điện: %s đồng/kWh
                Đơn giá nước: %s đồng/m3
                Báo trước khi tăng giá: %s ngày
                Điều khoản điện: %s
                Điều khoản nước: %s
                Điều khoản dịch vụ: %s
                Điều kiện hoàn cọc: %s
                Phương thức thanh toán: %s
                """.formatted(c.getContractCode(), c.getRoom().getRoomCode(), c.getTenant().getFullName(),
                c.getTenant().getTenantId(), ContractText.date(c.getStartDate()), ContractText.date(c.getEndDate()),
                ContractText.money(c.getMonthlyRentPrice(), 2), ContractText.money(c.getDepositAmount(), 2),
                c.getPaymentCycleMonths(), c.getPaymentDueDay(), ContractText.money(c.getLateFeePerDay(), 2),
                c.getElectricUnitPrice() == null ? "theo bảng giá khu" : ContractText.money(c.getElectricUnitPrice(), 2),
                c.getWaterUnitPrice() == null ? "theo bảng giá khu" : ContractText.money(c.getWaterUnitPrice(), 2),
                c.getRentIncreaseNoticeDays(),
                orBlank(c.getElectricTerms()), orBlank(c.getWaterTerms()), orBlank(c.getServiceTerms()),
                orBlank(c.getDepositRefundConditions()), ContractText.paymentMethod(c.getPaymentMethod(), "Chưa chọn"));
    }

    private User user(Integer userId) {
        return userId == null ? null : em.getReference(User.class, userId);
    }

    private static String orBlank(String text) {
        return text == null ? "" : text;
    }

    private static String requiredText(String text, String label, int max) {
        String value = orBlank(text).trim();
        if (value.isEmpty() || value.length() > max) {
            throw bad(label + " là bắt buộc và tối đa " + max + " ký tự");
        }
        return value;
    }

    private static void requireStatus(RentalContract c, String status) {
        if (!status.equals(c.getStatus())) {
            throw conflict("Hợp đồng ở trạng thái " + c.getStatus() + ", không thể thực hiện thao tác này");
        }
    }

    private static BusinessException bad(String message) {
        return new BusinessException(HttpStatus.BAD_REQUEST, message);
    }

    private static void requireComplete(RentalContract c) {
        List<String> missing = ContractCompleteness.missing(c);
        if (!missing.isEmpty()) {
            throw conflict("Hợp đồng còn thiếu: " + String.join("; ", ContractCompleteness.withHints(missing)));
        }
    }

    private static BusinessException conflict(String message) {
        return new BusinessException(HttpStatus.CONFLICT, message);
    }
}

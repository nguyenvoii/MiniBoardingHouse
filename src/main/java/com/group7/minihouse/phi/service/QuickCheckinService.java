package com.group7.minihouse.phi.service;

import com.group7.minihouse.chi.dto.TenantDTO;
import com.group7.minihouse.chi.repository.TenantRepository;
import com.group7.minihouse.chi.service.TenantService;
import com.group7.minihouse.phi.dto.ContractDtos.CreateContractRequest;
import com.group7.minihouse.phi.dto.OccupancyDtos.ResidentRequest;
import com.group7.minihouse.phi.dto.OccupancyDtos.VehicleRequest;
import com.group7.minihouse.phi.dto.QuickCheckinDtos.ExistingTenant;
import com.group7.minihouse.phi.dto.QuickCheckinDtos.QuickCheckinRequest;
import com.group7.minihouse.phi.dto.QuickCheckinDtos.QuickCheckinResult;
import com.group7.minihouse.phi.dto.QuickCheckinDtos.QuickVehicle;
import com.group7.minihouse.phi.repository.RentalContractRepository;
import com.group7.minihouse.shared.entity.RentalContract;
import com.group7.minihouse.shared.entity.Tenant;
import com.group7.minihouse.shared.exception.BusinessException;
import java.text.Normalizer;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class QuickCheckinService {

    private final TenantRepository tenants;
    private final TenantService tenantService;
    private final RentalContractRepository contracts;
    private final ContractService contractService;
    private final OccupancyService occupancy;
    private final ActivityLogService activity;
    private final Clock clock;

    public QuickCheckinService(TenantRepository tenants, TenantService tenantService,
                               RentalContractRepository contracts, ContractService contractService,
                               OccupancyService occupancy, ActivityLogService activity, Clock clock) {
        this.tenants = tenants;
        this.tenantService = tenantService;
        this.contracts = contracts;
        this.contractService = contractService;
        this.occupancy = occupancy;
        this.activity = activity;
        this.clock = clock;
    }

    @Transactional
    public QuickCheckinResult checkin(QuickCheckinRequest req, Integer actorId, String ip) {
        if (req == null || req.roomId() == null) {
            throw new BusinessException("Cần chọn phòng để nhập nhanh");
        }
        if (req.fullName() == null || normalizedName(req.fullName()).isEmpty()) {
            throw new BusinessException("Họ tên không được để trống");
        }
        String phone = digits(req.phone());
        if (phone.isEmpty() || phone.length() > 20) {
            throw new BusinessException("Số điện thoại phải có từ 1 đến 20 chữ số");
        }
        String identity = req.idNumber() == null ? null : req.idNumber().replaceAll("(?U)[\\s.\\-]", "");
        if (!TenantService.isValidIdentity(identity)) {
            throw new BusinessException("Cần nhập số CCCD hoặc CMND hợp lệ");
        }
        LocalDate movedInOn = req.movedInOn();
        if (movedInOn == null || movedInOn.isAfter(LocalDate.now(clock).plusDays(30))) {
            throw new BusinessException("Cần nhập ngày vào ở và ngày này không được quá 30 ngày trong tương lai");
        }
        int months = req.termMonths() == null ? 12 : req.termMonths();
        if (months < 1 || months > 120) {
            throw new BusinessException("Thời hạn hợp đồng phải từ 1 đến 120 tháng");
        }

        // Khóa phòng trước khi tìm khách để lượt lưu sau thấy dữ liệu mà lượt trước vừa ghi.
        contractService.lockRoom(req.roomId());
        Tenant existing = findTenant(phone, identity);
        if (existing != null) {
            requireNoOtherRoom(existing, req.roomId()); // chặn trước khi hỏi xác nhận tên: không bắt khách bấm xác nhận rồi mới báo lỗi
            if (!req.confirmSameName() && !normalizedName(existing.getFullName()).equals(normalizedName(req.fullName()))) {
                return new QuickCheckinResult("NEEDS_CONFIRM", null, null, null, null, existingTenant(existing));
            }
            var draft = contracts.findFirstByRoomRoomIdAndTenantTenantIdAndStatusAndMovedInOnIsNotNullOrderByContractIdDesc(
                    req.roomId(), existing.getTenantId(), "DRAFT");
            if (draft.isPresent()) {
                return result("REUSED", draft.get());
            }
        }

        var residents = req.residents() == null ? List.<ResidentRequest>of() : req.residents();
        var vehicles = req.vehicles() == null ? List.<QuickVehicle>of() : req.vehicles();
        validateOccupants(residents, vehicles);
        Integer tenantId = existing == null ? createTenant(req.fullName(), phone, identity) : existing.getTenantId();
        var created = contractService.create(new CreateContractRequest(req.roomId(), tenantId, null, movedInOn,
                movedInOn.plusMonths(months).minusDays(1), null, null, null, null, null), actorId, ip);
        RentalContract draft = contractService.load(created.contractId());
        draft.setMovedInOn(movedInOn);

        var residentIds = new ArrayList<Integer>(residents.size());
        for (var resident : residents) {
            var residentRequest = resident.startDate() != null ? resident : new ResidentRequest(resident.fullName(),
                    resident.phoneNumber(), resident.identityNumber(), resident.relationship(), movedInOn,
                    resident.dateOfBirth(), resident.permanentAddress(), resident.tempResidenceRegisteredOn(),
                    resident.endDate());
            residentIds.add(occupancy.addResident(req.roomId(), residentRequest, actorId, ip).residentId());
        }
        for (var quickVehicle : vehicles) {
            VehicleRequest vehicle = quickVehicle.vehicle();
            if (quickVehicle.residentIndex() != null) {
                vehicle = new VehicleRequest(vehicle.licensePlate(), vehicle.vehicleType(), vehicle.brand(),
                        vehicle.color(), residentIds.get(quickVehicle.residentIndex()));
            }
            occupancy.addVehicle(tenantId, vehicle, actorId, ip);
        }
        if (actorId != null) {
            activity.log(actorId, "QUICK_CHECKIN", "Nhập nhanh khách vào ở cho hợp đồng " + draft.getContractCode(), ip);
        }
        return result("CREATED", draft);
    }

    /** Một người chỉ đứng tên một phòng: đang giữ hoặc đang thuê phòng khác thì phải trả phòng đó trước. */
    private void requireNoOtherRoom(Tenant tenant, Integer roomId) {
        String rooms = contracts.findByTenantTenantIdOrderByStartDateDesc(tenant.getTenantId()).stream()
                .filter(c -> ContractLifecycle.OCCUPYING_ALL.contains(c.getStatus()))
                .filter(c -> !c.getRoom().getRoomId().equals(roomId))
                .map(c -> c.getRoom().getRoomCode()).distinct().collect(Collectors.joining(", "));
        if (!rooms.isEmpty()) {
            throw new BusinessException(HttpStatus.CONFLICT, tenant.getFullName() + " đang đứng tên hợp đồng phòng "
                    + rooms + ". Một người chỉ đứng tên một phòng: nếu là chuyển phòng, làm thủ tục Trả phòng ở phòng cũ "
                    + "trước; nếu là người khác trùng số điện thoại hoặc CCCD, kiểm tra lại hồ sơ ở màn Khách hàng.");
        }
    }

    private Tenant findTenant(String phone, String identity) {
        var matches = new LinkedHashMap<Integer, Tenant>();
        // Hồ sơ cũ có thể lưu dấu cách hoặc dấu phân cách trong số điện thoại.
        String candidatePattern = "%" + String.join("%", phone.split("")) + "%";
        for (var tenant : tenants.findByPhoneNumberLike(candidatePattern)) {
            if (phone.equals(digits(tenant.getPhoneNumber()))) {
                matches.put(tenant.getTenantId(), tenant);
            }
        }
        tenants.findByIdentityNumber(identity).ifPresent(tenant -> matches.put(tenant.getTenantId(), tenant));
        if (matches.size() > 1) {
            String profiles = matches.values().stream().map(this::describeProfile).collect(Collectors.joining(". "));
            throw new BusinessException(HttpStatus.CONFLICT, "Số điện thoại và CCCD khớp nhiều hồ sơ. " + profiles
                    + ". Vui lòng kiểm tra và xử lý các hồ sơ ở màn Khách hàng trước khi nhập nhanh.");
        }
        return matches.values().stream().findFirst().orElse(null);
    }

    private Integer createTenant(String name, String phone, String identity) {
        var request = new TenantDTO.CreateRequest();
        request.setFullName(name);
        request.setPhoneNumber(phone);
        request.setIdentityNumber(identity);
        return tenantService.createTenant(request).getTenantId();
    }

    private String describeProfile(Tenant tenant) {
        ExistingTenant profile = existingTenant(tenant);
        String rooms = contracts.findByTenantTenantIdOrderByStartDateDesc(tenant.getTenantId()).stream()
                .filter(c -> ContractLifecycle.OCCUPYING_ALL.contains(c.getStatus()))
                .filter(c -> !ContractLifecycle.PRE_EFFECTIVE.contains(c.getStatus()) || c.getMovedInOn() != null)
                .map(c -> c.getRoom().getRoomCode()).distinct().collect(Collectors.joining(", "));
        return "%s (SĐT %s, CCCD %s%s)".formatted(profile.fullName(), profile.phone(),
                profile.idMasked() == null ? "chưa có" : profile.idMasked(), rooms.isEmpty() ? "" : ", phòng " + rooms);
    }

    private static ExistingTenant existingTenant(Tenant tenant) {
        String identity = tenant.getIdentityNumber();
        String masked = null;
        if (identity != null && !identity.isBlank()) {
            int hidden = identity.length() > 4 ? identity.length() - 4 : identity.length();
            masked = "*".repeat(hidden) + identity.substring(hidden);
        }
        return new ExistingTenant(tenant.getTenantId(), tenant.getFullName(), tenant.getPhoneNumber(), masked);
    }

    private static void validateOccupants(List<ResidentRequest> residents, List<QuickVehicle> vehicles) {
        if (residents.stream().anyMatch(resident -> resident == null)) {
            throw new BusinessException("Thiếu thông tin người ở cùng");
        }
        for (var entry : vehicles) {
            if (entry == null || entry.vehicle() == null) {
                throw new BusinessException("Thiếu thông tin xe");
            }
            if (entry.vehicle().residentId() != null) {
                throw new BusinessException("Dùng residentIndex để chọn người ở cùng trong lần nhập này");
            }
            Integer index = entry.residentIndex();
            if (index != null && (index < 0 || index >= residents.size())) {
                throw new BusinessException("Chỉ số người ở cùng của xe nằm ngoài danh sách nhập nhanh");
            }
        }
    }

    private static String normalizedName(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT).replace('đ', 'd').replaceAll("(?U)\\s+", " ").trim();
    }

    private static String digits(String value) {
        return value == null ? "" : value.replaceAll("[^0-9]", "");
    }

    private static QuickCheckinResult result(String status, RentalContract draft) {
        return new QuickCheckinResult(status, draft.getContractId(), draft.getTenant().getTenantId(),
                draft.getMovedInOn(), draft.getEndDate(), null);
    }
}

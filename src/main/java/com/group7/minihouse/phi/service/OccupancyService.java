package com.group7.minihouse.phi.service;

import com.group7.minihouse.phi.dto.OccupancyDtos.ResidentRequest;
import com.group7.minihouse.phi.dto.OccupancyDtos.ResidentResponse;
import com.group7.minihouse.phi.dto.OccupancyDtos.TempResidence;
import com.group7.minihouse.phi.dto.OccupancyDtos.TempResidencePerson;
import com.group7.minihouse.phi.dto.OccupancyDtos.TempResidenceRequest;
import com.group7.minihouse.shared.entity.RentalContract;
import com.group7.minihouse.phi.dto.OccupancyDtos.VehicleRequest;
import com.group7.minihouse.phi.dto.OccupancyDtos.VehicleResponse;
import com.group7.minihouse.shared.entity.Room;
import com.group7.minihouse.shared.entity.RoomResident;
import com.group7.minihouse.shared.entity.Tenant;
import com.group7.minihouse.shared.entity.TenantVehicle;
import com.group7.minihouse.shared.exception.BusinessException;
import com.group7.minihouse.shared.util.PlateNormalizer;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Stream;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Xe cua khach thue va nguoi o cung trong phong. Day la nguon SO LUONG THAT cho cac dich vu tinh theo xe
 * (PER_VEHICLE) va theo dau nguoi (PER_PERSON) khi tinh tien thang. Xoa chi la ngung (is_active = false) de giu lich su.
 * Khach thue va phong la bang cua Chi (chua co service) nen doc/ghi qua EntityManager.
 */
@Service
public class OccupancyService {

    /** Mốc nhắc quản lý, tính từ ngày vào ở. */
    public static final int TEMP_RESIDENCE_DAYS = 30;

    static final Set<String> VEHICLE_TYPES = Set.of("MOTORBIKE", "BICYCLE", "ELECTRIC_BIKE", "CAR", "OTHER");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final EntityManager em;
    private final ActivityLogService activityLogService;
    private final Clock clock;

    public OccupancyService(EntityManager em, ActivityLogService activityLogService, Clock clock) {
        this.em = em;
        this.activityLogService = activityLogService;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ xe

    @Transactional(readOnly = true)
    public List<VehicleResponse> vehicles(Integer tenantId) {
        tenant(tenantId);
        return em.createQuery("select v from TenantVehicle v left join fetch v.resident "
                + "where v.tenant.tenantId = :t and v.isActive = true order by v.vehicleId", TenantVehicle.class)
                .setParameter("t", tenantId).getResultList().stream()
                .map(OccupancyService::toResponse).toList();
    }

    @Transactional
    public VehicleResponse addVehicle(Integer tenantId, VehicleRequest req, Integer actorId, String ip) {
        Tenant tenant = tenant(tenantId);
        String plate = plate(req);
        String normalizedPlate = normalizedVehiclePlate(plate);
        String type = type(req);
        RoomResident owner = req.residentId() == null ? null : vehicleResident(tenantId, req.residentId());
        List<TenantVehicle> same = em.createQuery("select v from TenantVehicle v where v.plateNormalized = :p",
                TenantVehicle.class).setParameter("p", normalizedPlate).getResultList();
        TenantVehicle v;
        boolean isNew = same.isEmpty();
        if (isNew) {
            v = new TenantVehicle();
        } else {
            v = same.get(0);
            if (Boolean.TRUE.equals(v.getIsActive())) {
                throw new BusinessException(HttpStatus.CONFLICT, "Biển số " + plate + " đã được đăng ký"
                        + (v.getTenant().getTenantId().equals(tenantId) ? " cho khách này" : " cho khách khác"));
            }
        }
        v.setTenant(tenant);
        v.setResident(owner);
        v.setLicensePlate(plate);
        v.setVehicleType(type);
        v.setBrand(blank(req.brand()));
        v.setColor(blank(req.color()));
        v.setIsActive(true);
        if (isNew) {
            em.persist(v);
        }
        audit(actorId, "ADD_VEHICLE", "Đăng ký xe " + plate + " cho khách thuê " + tenantId, ip);
        return toResponse(v);
    }

    @Transactional
    public VehicleResponse updateVehicle(Integer vehicleId, VehicleRequest req, Integer actorId, String ip) {
        TenantVehicle v = vehicle(vehicleId);
        String plate = plate(req);
        String normalizedPlate = normalizedVehiclePlate(plate);
        String type = type(req);
        if (req.residentId() != null && Boolean.TRUE.equals(req.holderOwned())) {
            throw bad("Chọn một chủ xe: người đứng tên hoặc một người ở cùng, không chọn cả hai");
        }
        // Không gửi gì về chủ xe = giữ nguyên; holderOwned = chuyển xe về người đứng tên hợp đồng.
        RoomResident owner = Boolean.TRUE.equals(req.holderOwned()) ? null
                : req.residentId() == null ? v.getResident()
                : vehicleResident(v.getTenant().getTenantId(), req.residentId());
        if (!normalizedPlate.equals(v.getPlateNormalized())) {
            long dup = em.createQuery("select count(x) from TenantVehicle x where x.plateNormalized = :p and x.vehicleId <> :id",
                    Long.class).setParameter("p", normalizedPlate).setParameter("id", vehicleId).getSingleResult();
            if (dup > 0) {
                throw new BusinessException(HttpStatus.CONFLICT, "Biển số " + plate + " đã tồn tại");
            }
        }
        v.setResident(owner);
        v.setLicensePlate(plate);
        v.setVehicleType(type);
        v.setBrand(blank(req.brand()));
        v.setColor(blank(req.color()));
        audit(actorId, "UPDATE_VEHICLE", "Sửa xe " + vehicleId, ip);
        return toResponse(v);
    }

    @Transactional
    public void removeVehicle(Integer vehicleId, Integer actorId, String ip) {
        TenantVehicle v = vehicle(vehicleId);
        v.setIsActive(false);
        audit(actorId, "REMOVE_VEHICLE", "Ngừng dùng xe " + v.getLicensePlate(), ip);
    }

    // ------------------------------------------------------------------ nguoi o cung

    @Transactional(readOnly = true)
    public List<ResidentResponse> residents(Integer roomId) {
        room(roomId);
        return em.createQuery("select r from RoomResident r where r.room.roomId = :x and r.isActive = true "
                + "order by r.residentId", RoomResident.class).setParameter("x", roomId).getResultList().stream()
                .map(this::residentResponse).toList();
    }

    @Transactional
    public ResidentResponse addResident(Integer roomId, ResidentRequest req, Integer actorId, String ip) {
        Room room = room(roomId);
        String name = name(req);
        long cohabitants = em.createQuery("select count(r) from RoomResident r where r.room.roomId = :x "
                + "and r.isActive = true", Long.class).setParameter("x", roomId).getSingleResult();
        // nguoi dung ten hop dong luon la 1 nguoi, nen tong so nguoi = 1 + nguoi o cung
        if (room.getMaxOccupants() != null && cohabitants + 2 > room.getMaxOccupants()) {
            throw new BusinessException(HttpStatus.CONFLICT, "Phòng " + room.getRoomCode() + " chỉ cho tối đa "
                    + room.getMaxOccupants() + " người (tính cả người đứng tên hợp đồng)");
        }
        LocalDate startDate = req.startDate() != null ? req.startDate() : LocalDate.now(clock);
        validateResidentContractDates(roomId, startDate, req.endDate());
        validateResidentDateOrder(startDate, req.endDate());
        RoomResident r = new RoomResident();
        r.setRoom(room);
        fill(r, req, name);
        r.setStartDate(startDate);
        r.setEndDate(req.endDate());
        r.setIsActive(true);
        em.persist(r);
        audit(actorId, "ADD_RESIDENT", "Them nguoi o cung " + name + " vao phong " + room.getRoomCode(), ip);
        return residentResponse(r);
    }

    @Transactional
    public ResidentResponse updateResident(Integer residentId, ResidentRequest req, Integer actorId, String ip) {
        RoomResident r = resident(residentId);
        String name = name(req);
        LocalDate startDate = req.startDate() != null ? req.startDate() : r.getStartDate();
        LocalDate endDate = req.endDate() != null ? req.endDate() : r.getEndDate();
        validateResidentContractDates(r.getRoom().getRoomId(), req.startDate(), req.endDate());
        validateResidentDateOrder(startDate, endDate);
        fill(r, req, name);
        r.setStartDate(startDate);
        r.setEndDate(endDate);
        audit(actorId, "UPDATE_RESIDENT", "Sua nguoi o cung " + residentId, ip);
        return residentResponse(r);
    }

    private void validateResidentContractDates(Integer roomId, LocalDate startDate, LocalDate endDate) {
        if (startDate == null && endDate == null) {
            return;
        }
        RentalContract contract = em.createQuery("""
                select c from RentalContract c where c.room.roomId = :roomId
                and c.status in ('ACTIVE','EXPIRING_SOON','EXPIRED')
                order by c.startDate desc, c.contractId desc
                """, RentalContract.class).setParameter("roomId", roomId).setMaxResults(1)
                .getResultList().stream().findFirst().orElse(null);
        if (contract != null) {
            LocalDate latest = "EXPIRED".equals(contract.getStatus()) ? null : contract.getEndDate();
            if (startDate != null) {
                validateContractDate(startDate, contract.getStartDate(), latest, "Ngày vào ở");
            }
            if (endDate != null) {
                validateContractDate(endDate, contract.getStartDate(), latest, "Ngày rời đi");
            }
        }
    }

    private static void validateResidentDateOrder(LocalDate startDate, LocalDate endDate) {
        if (startDate != null && endDate != null && endDate.isBefore(startDate)) {
            throw bad("Ngày rời đi phải từ ngày vào ở trở đi");
        }
    }

    private static void validateContractDate(LocalDate date, LocalDate earliest, LocalDate latest, String label) {
        if (date.isBefore(earliest) || (latest != null && date.isAfter(latest))) {
            String start = earliest.format(DATE);
            throw bad(latest == null
                    ? label + " phải từ ngày bắt đầu hợp đồng (" + start + ") trở đi"
                    : label + " phải nằm trong thời hạn hợp đồng (" + start + " - " + latest.format(DATE) + ")");
        }
    }

    @Transactional
    public void removeResident(Integer residentId, Integer actorId, String ip) {
        RoomResident r = resident(residentId);
        r.setIsActive(false);
        r.setEndDate(LocalDate.now(clock));
        audit(actorId, "REMOVE_RESIDENT", "Nguoi o cung " + r.getFullName() + " roi phong " + r.getRoom().getRoomCode(), ip);
    }

    // ------------------------------------------------------------------ tạm trú

    private static final String PRIMARY_QUERY = """
            select c, (select min(i.checkinDate) from CheckinInspection i where i.contract = c)
            from RentalContract c join fetch c.tenant join fetch c.room
            where c.status in ('ACTIVE','EXPIRING_SOON','EXPIRED')
            """;

    @Transactional(readOnly = true)
    public List<TempResidencePerson> primaryResidences(Integer tenantId) {
        var query = em.createQuery(PRIMARY_QUERY
                + (tenantId == null ? "" : " and c.tenant.tenantId = :tenantId"), Object[].class);
        if (tenantId != null) {
            query.setParameter("tenantId", tenantId);
        }
        LocalDate today = LocalDate.now(clock);
        return query.getResultList().stream().map(row -> primaryResidence(row, today)).toList();
    }

    @Transactional(readOnly = true)
    public List<TempResidencePerson> tempResidenceDue(Integer propertyId) {
        LocalDate today = LocalDate.now(clock);
        String primaryFilter = propertyId == null ? "" : " and c.room.property.propertyId = :pid";
        String residentFilter = propertyId == null ? "" : " and r.room.property.propertyId = :pid";
        var primary = em.createQuery(PRIMARY_QUERY + primaryFilter, Object[].class);
        var residents = em.createQuery("select r from RoomResident r join fetch r.room where r.isActive = true"
                + residentFilter, RoomResident.class);
        if (propertyId != null) {
            primary.setParameter("pid", propertyId);
            residents.setParameter("pid", propertyId);
        }
        return Stream.concat(primary.getResultList().stream().map(row -> primaryResidence(row, today)),
                        residents.getResultList().stream().map(r -> roommateResidence(r, today)))
                .filter(person -> person.residence().dueSoon())
                .sorted(Comparator.comparing(person -> person.residence().dueDate()))
                .toList();
    }

    @Transactional
    public TempResidencePerson updatePrimaryResidence(Integer contractId, TempResidenceRequest req, Integer actorId, String ip) {
        Object[] row = em.createQuery(PRIMARY_QUERY + " and c.contractId = :id", Object[].class)
                .setParameter("id", contractId).getResultList().stream().findFirst()
                .orElseThrow(() -> BusinessException.notFound("Hợp đồng đang thuê"));
        var registration = validateRegistration(req);
        var contract = (RentalContract) row[0];
        contract.setTempResidenceRegisteredOn(registration.registeredOn());
        contract.setTempResidenceExempt("EXEMPT".equals(registration.status()));
        contract.setTempResidenceNote(registration.note());
        audit(actorId, "UPDATE_TENANT_TEMP_RESIDENCE", "Cập nhật tạm trú hợp đồng " + contractId, ip);
        return primaryResidence(row, LocalDate.now(clock));
    }

    @Transactional
    public TempResidencePerson updateRoommateResidence(Integer id, TempResidenceRequest req, Integer actorId, String ip) {
        RoomResident r = resident(id);
        applyRegistration(r, validateRegistration(req));
        audit(actorId, "UPDATE_RESIDENT_TEMP_RESIDENCE", "Cập nhật tạm trú người ở cùng " + id, ip);
        return roommateResidence(r, LocalDate.now(clock));
    }

    private TempResidenceRequest validateRegistration(TempResidenceRequest req) {
        if (req == null || req.status() == null || !Set.of("PENDING", "REGISTERED", "EXEMPT").contains(req.status())) {
            throw bad("Chọn tình trạng tạm trú");
        }
        String note = blank(req.note());
        if (note != null && note.length() > 255) {
            throw bad("Ghi chú tạm trú tối đa 255 ký tự");
        }
        LocalDate registeredOn = req.registeredOn();
        if ("REGISTERED".equals(req.status())) {
            if (registeredOn == null || registeredOn.isAfter(LocalDate.now(clock))) {
                throw bad("Nhập ngày đăng ký tạm trú, không được ở tương lai");
            }
        } else {
            registeredOn = null;
        }
        return new TempResidenceRequest(req.status(), registeredOn, "PENDING".equals(req.status()) ? null : note);
    }

    private static void applyRegistration(RoomResident r, TempResidenceRequest req) {
        r.setTempResidenceRegisteredOn(req.registeredOn());
        r.setTempResidenceExempt("EXEMPT".equals(req.status()));
        r.setTempResidenceNote(req.note());
    }

    private static TempResidencePerson primaryResidence(Object[] row, LocalDate today) {
        var c = (RentalContract) row[0];
        var t = c.getTenant();
        LocalDate start = c.getTempResidenceMoveInOn();
        if (start == null) {
            start = row[1] == null ? c.getStartDate() : (LocalDate) row[1];
        }
        return new TempResidencePerson("PRIMARY", t.getTenantId(), null, c.getContractId(), c.getRoom().getRoomId(),
                c.getRoom().getRoomCode(), t.getFullName(),
                residence(start, c.getTempResidenceRegisteredOn(), c.getTempResidenceExempt(), c.getTempResidenceNote(), today));
    }

    static TempResidencePerson roommateResidence(RoomResident r, LocalDate today) {
        return new TempResidencePerson("ROOMMATE", null, r.getResidentId(), null, r.getRoom().getRoomId(),
                r.getRoom().getRoomCode(), r.getFullName(), residenceOf(r, today));
    }

    private static TempResidence residenceOf(RoomResident r, LocalDate today) {
        LocalDate start = r.getTempResidenceMoveInOn() == null ? r.getStartDate() : r.getTempResidenceMoveInOn();
        return residence(start, r.getTempResidenceRegisteredOn(), r.getTempResidenceExempt(), r.getTempResidenceNote(), today);
    }

    private static TempResidence residence(LocalDate start, LocalDate registeredOn, Boolean exempt, String note, LocalDate today) {
        LocalDate due = start == null ? null : start.plusDays(TEMP_RESIDENCE_DAYS);
        String status = tempResidenceStatus(registeredOn, exempt);
        return new TempResidence(status, due, due == null ? null : ChronoUnit.DAYS.between(today, due), registeredOn, note);
    }

    static String tempResidenceStatus(LocalDate registeredOn, Boolean exempt) {
        return registeredOn != null ? "REGISTERED" : Boolean.TRUE.equals(exempt) ? "EXEMPT" : "PENDING";
    }

    // ------------------------------------------------------------------ noi bo

    private Tenant tenant(Integer id) {
        Tenant t = em.find(Tenant.class, id);
        if (t == null) {
            throw BusinessException.notFound("Khách thuê " + id);
        }
        return t;
    }

    private Room room(Integer id) {
        Room r = em.find(Room.class, id);
        if (r == null) {
            throw BusinessException.notFound("Phòng " + id);
        }
        return r;
    }

    private TenantVehicle vehicle(Integer id) {
        TenantVehicle v = em.find(TenantVehicle.class, id);
        if (v == null) {
            throw BusinessException.notFound("Xe " + id);
        }
        return v;
    }

    private RoomResident resident(Integer id) {
        RoomResident r = em.find(RoomResident.class, id);
        if (r == null || !Boolean.TRUE.equals(r.getIsActive())) {
            throw BusinessException.notFound("Người ở cùng " + id);
        }
        return r;
    }

    private RoomResident vehicleResident(Integer tenantId, Integer residentId) {
        RoomResident owner = em.find(RoomResident.class, residentId);
        if (owner == null) {
            throw bad("Không tìm thấy người ở cùng");
        }
        long contracts = em.createQuery("""
                select count(c) from RentalContract c
                where c.tenant.tenantId = :tenantId and c.room.roomId = :roomId and c.status in :statuses
                """, Long.class)
                .setParameter("tenantId", tenantId)
                .setParameter("roomId", owner.getRoom().getRoomId())
                .setParameter("statuses", ContractLifecycle.OCCUPYING_ALL)
                .getSingleResult();
        if (contracts == 0) {
            throw bad("Người ở cùng phải thuộc phòng mà khách thuê đang ở theo hợp đồng");
        }
        return owner;
    }

    static String plate(VehicleRequest req) {
        if (req == null || req.licensePlate() == null || req.licensePlate().isBlank()) {
            throw bad("Cần biển số xe");
        }
        String p = req.licensePlate().trim().toUpperCase(Locale.ROOT);
        if (p.length() > 20) {
            throw bad("Biển số tối đa 20 ký tự");
        }
        return p;
    }

    private static String normalizedVehiclePlate(String plate) {
        String normalized = PlateNormalizer.normalize(plate);
        if (normalized == null) {
            throw bad("Biển số phải có ít nhất một chữ cái từ A đến Z hoặc một chữ số từ 0 đến 9");
        }
        return normalized;
    }

    static String type(VehicleRequest req) {
        String t = req.vehicleType() == null ? "MOTORBIKE" : req.vehicleType().trim().toUpperCase(Locale.ROOT);
        if (!VEHICLE_TYPES.contains(t)) {
            throw bad("Loại xe phải là " + VEHICLE_TYPES);
        }
        return t;
    }

    static String name(ResidentRequest req) {
        if (req == null || req.fullName() == null || req.fullName().isBlank()) {
            throw bad("Cần họ tên người ở cùng");
        }
        String n = req.fullName().trim();
        if (n.length() > 100) {
            throw bad("Họ tên tối đa 100 ký tự");
        }
        return n;
    }

    private void fill(RoomResident r, ResidentRequest req, String name) {
        r.setFullName(name);
        r.setPhoneNumber(blank(req.phoneNumber()));
        r.setIdentityNumber(checkedIdentity(req.identityNumber(), r));
        r.setRelationshipWithPrimary(blank(req.relationship()));
        if (req.dateOfBirth() != null && req.dateOfBirth().isAfter(LocalDate.now(clock))) {
            throw bad("Ngày sinh không được ở tương lai");
        }
        r.setDateOfBirth(req.dateOfBirth());
        r.setPermanentAddress(blank(req.permanentAddress()));
        if (!java.util.Objects.equals(req.tempResidenceRegisteredOn(), r.getTempResidenceRegisteredOn())) {
            applyRegistration(r, validateRegistration(new TempResidenceRequest(
                    req.tempResidenceRegisteredOn() == null ? "PENDING" : "REGISTERED",
                    req.tempResidenceRegisteredOn(), r.getTempResidenceNote())));
        }
    }

    /**
     * CCCD người ở cùng vẫn không bắt buộc (luật không đòi), nhưng đã nhập thì phải đúng 9 hoặc 12 chữ số và không trùng
     * người ở cùng đang ở nơi khác hoặc khách thuê đang có hợp đồng.
     */
    private String checkedIdentity(String raw, RoomResident self) {
        String id = blank(raw);
        if (id == null) {
            return null;
        }
        if (!com.group7.minihouse.chi.service.TenantService.isValidIdentity(id)) {
            throw bad("Số CCCD người ở cùng phải gồm đúng 9 hoặc 12 chữ số, không có chữ hay dấu cách. "
                    + "Sửa lại ô CCCD, hoặc để trống nếu chưa có.");
        }
        long sameResident = em.createQuery("select count(x) from RoomResident x where x.identityNumber = :id "
                        + "and x.isActive = true and x.residentId <> :self", Long.class)
                .setParameter("id", id).setParameter("self", self.getResidentId() == null ? -1 : self.getResidentId())
                .getSingleResult();
        if (sameResident > 0) {
            throw new BusinessException(HttpStatus.CONFLICT, "Số CCCD này đã được khai cho một người ở cùng khác. "
                    + "Kiểm tra lại số vừa nhập, hoặc cho người đó rời phòng cũ trước.");
        }
        long asTenant = em.createQuery("select count(c) from RentalContract c where c.tenant.identityNumber = :id "
                        + "and c.status in :live", Long.class)
                .setParameter("id", id).setParameter("live", Set.of("ACTIVE", "EXPIRING_SOON", "EXPIRED", "PENDING_LANDLORD_SIGN", "PENDING_TENANT_SIGN", "CHANGE_REQUESTED", "DRAFT"))
                .getSingleResult();
        if (asTenant > 0) {
            throw new BusinessException(HttpStatus.CONFLICT, "Số CCCD này đang là của một khách thuê có hợp đồng. "
                    + "Một người không thể vừa đứng tên hợp đồng vừa là người ở cùng; kiểm tra lại số CCCD.");
        }
        return id;
    }

    private static String blank(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private void audit(Integer actorId, String action, String description, String ip) {
        if (actorId != null) {
            activityLogService.log(actorId, action, description, ip);
        }
    }

    private static BusinessException bad(String m) {
        return new BusinessException(HttpStatus.BAD_REQUEST, m);
    }

    private static VehicleResponse toResponse(TenantVehicle v) {
        Tenant tenant = v.getTenant();
        RoomResident owner = v.getResident();
        return new VehicleResponse(v.getVehicleId(), tenant.getTenantId(), v.getLicensePlate(), v.getVehicleType(),
                v.getBrand(), v.getColor(), owner == null ? null : owner.getResidentId(),
                owner == null ? tenant.getFullName() : owner.getFullName());
    }

    public ResidentResponse residentResponse(RoomResident r) {
        var temp = residenceOf(r, LocalDate.now(clock));
        return new ResidentResponse(r.getResidentId(), r.getRoom().getRoomId(), r.getFullName(), r.getPhoneNumber(),
                r.getIdentityNumber(), r.getRelationshipWithPrimary(), r.getStartDate(), r.getDateOfBirth(),
                r.getPermanentAddress(), r.getTempResidenceRegisteredOn(), r.getIdFrontImageUrl(), r.getIdBackImageUrl(),
                temp.dueDate(), temp);
    }
}

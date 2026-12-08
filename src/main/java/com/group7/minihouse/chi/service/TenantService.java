package com.group7.minihouse.chi.service;

import com.group7.minihouse.chi.dto.ResidentStayHistoryDTO;
import com.group7.minihouse.chi.dto.RoomResidentDTO;
import com.group7.minihouse.chi.dto.TenantDTO;
import com.group7.minihouse.chi.dto.TenantVehicleDTO;
import com.group7.minihouse.chi.repository.*;
import com.group7.minihouse.shared.entity.*;
import com.group7.minihouse.shared.exception.BusinessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;

@Service
@Transactional
public class TenantService {

    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager em;

    private final TenantRepository tenantRepository;
    private final TenantIdCardRepository tenantIdCardRepository;
    private final TenantVehicleRepository tenantVehicleRepository;
    private final RoomResidentRepository roomResidentRepository;
    private final RoomRepository roomRepository;
    private final ResidentStayHistoryRepository residentStayHistoryRepository;

    public TenantService(TenantRepository tenantRepository,
                         TenantIdCardRepository tenantIdCardRepository,
                         TenantVehicleRepository tenantVehicleRepository,
                         RoomResidentRepository roomResidentRepository,
                         RoomRepository roomRepository,
                         ResidentStayHistoryRepository residentStayHistoryRepository) {
        this.tenantRepository = tenantRepository;
        this.tenantIdCardRepository = tenantIdCardRepository;
        this.tenantVehicleRepository = tenantVehicleRepository;
        this.roomResidentRepository = roomResidentRepository;
        this.roomRepository = roomRepository;
        this.residentStayHistoryRepository = residentStayHistoryRepository;
    }

    @Transactional(readOnly = true)
    public List<TenantDTO> getAllTenants(String keyword) {
        List<Tenant> list;
        if (keyword != null && !keyword.isBlank()) {
            list = tenantRepository.findByFullNameContainingIgnoreCaseOrPhoneNumberContainingOrIdentityNumberContaining(
                    keyword.trim(), keyword.trim(), keyword.trim());
        } else {
            list = tenantRepository.findAll();
        }
        return list.stream().map(this::toDTO).collect(Collectors.toList());
    }

    /**
     * Tìm khách cho các ô chọn: lọc ở DB và giới hạn số dòng để danh sách lớn không bị tải hết.
     * available=true: chỉ khách chưa có hợp đồng còn hiệu lực (ACTIVE / EXPIRING_SOON / EXPIRED chưa thanh lý); renting=true: ngược lại.
     * Từ khóa khớp tên, SĐT, CCCD hoặc mã phòng đang thuê.
     */
    @Transactional(readOnly = true)
    @SuppressWarnings("unchecked")
    public List<TenantDTO> search(String keyword, Integer limit, boolean available, boolean renting) {
        StringBuilder jpql = new StringBuilder("select t from Tenant t where 1=1");
        boolean hasKeyword = keyword != null && !keyword.isBlank();
        if (hasKeyword) {
            jpql.append(" and (lower(t.fullName) like :kw escape '!' or t.phoneNumber like :kw escape '!'"
                    + " or t.identityNumber like :kw escape '!'"
                    + " or exists (select 1 from RentalContract rc where rc.tenant = t and rc.status in ('ACTIVE','EXPIRING_SOON','EXPIRED')"
                    + " and lower(rc.room.roomCode) like :kw escape '!'))");
        }
        if (available) {
            jpql.append(" and not exists (select 1 from RentalContract c where c.tenant = t"
                    + " and c.status in ('ACTIVE','EXPIRING_SOON','EXPIRED'))");
        }
        if (renting) {
            jpql.append(" and exists (select 1 from RentalContract c2 where c2.tenant = t"
                    + " and c2.status in ('ACTIVE','EXPIRING_SOON','EXPIRED'))");
        }
        jpql.append(" order by t.fullName, t.tenantId");
        jakarta.persistence.Query q = em.createQuery(jpql.toString(), Tenant.class);
        if (hasKeyword) {
            String escaped = keyword.trim().toLowerCase().replace("!", "!!").replace("%", "!%").replace("_", "!_");
            q.setParameter("kw", "%" + escaped + "%");
        }
        if (limit != null) {
            q.setMaxResults(Math.max(1, Math.min(limit, 50)));
        }
        return ((List<Tenant>) q.getResultList()).stream().map(this::toDTO).collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public TenantDTO getById(Integer id) {
        Tenant tenant = tenantRepository.findById(id)
                .orElseThrow(() -> BusinessException.notFound("Khách thuê"));
        return toDTO(tenant);
    }

    /**
     * CCCD là bắt buộc với mọi khách thuê: chỉ gồm chữ số, từ 9 đến 12 số (12 số là căn cước/CCCD hiện hành, 9 số là
     * CMND cũ; nhận cả hai để không khóa khách cũ, giao diện nhắc cập nhật khi chưa đủ 12 số). Mã tạm "GUEST-..."
     * của yêu cầu thuê công khai không hợp lệ.
     */
    public static boolean isValidIdentity(String value) {
        if (value == null) {
            return false;
        }
        String v = value.trim();
        return v.matches("[0-9]{9,12}");
    }

    private static String requireIdentity(String value) {
        if (!isValidIdentity(value)) {
            throw new BusinessException("Số CCCD phải gồm 12 chữ số (CMND cũ 9 chữ số), không có chữ hay dấu cách");
        }
        return value.trim();
    }

    public TenantDTO createTenant(TenantDTO.CreateRequest req) {
        if (req == null) {
            throw new BusinessException("Thiếu thông tin khách thuê");
        }
        if (req.getFullName() == null || req.getFullName().isBlank()) {
            throw new BusinessException("Họ tên không được để trống");
        }
        if (req.getPhoneNumber() == null || req.getPhoneNumber().isBlank()) {
            throw new BusinessException("Số điện thoại không được để trống");
        }
        if (req.getIdentityNumber() == null || req.getIdentityNumber().isBlank()) {
            throw new BusinessException("Số CCCD không được để trống");
        }

        if (req.getFullName().trim().length() > 100) {
            throw new BusinessException("Họ tên tối đa 100 ký tự");
        }
        requireIdentity(req.getIdentityNumber());
        if (req.getPhoneNumber().trim().length() > 20 || req.getIdentityNumber().trim().length() > 20) {
            throw new BusinessException("Số điện thoại và số CCCD tối đa 20 ký tự");
        }
        if (tenantRepository.findByPhoneNumber(req.getPhoneNumber().trim()).isPresent()) {
            throw new BusinessException("Số điện thoại này đã tồn tại trong hệ thống");
        }
        if (tenantRepository.findByIdentityNumber(req.getIdentityNumber().trim()).isPresent()) {
            throw new BusinessException("Số CCCD này đã tồn tại trong hệ thống");
        }

        Tenant t = new Tenant();
        t.setFullName(req.getFullName().trim());
        t.setPhoneNumber(req.getPhoneNumber().trim());
        t.setEmail(req.getEmail() == null || req.getEmail().isBlank() ? null : req.getEmail().trim());
        t.setDob(req.getDob());
        t.setIdentityNumber(req.getIdentityNumber().trim());
        t.setPermanentAddress(req.getPermanentAddress());
        applyResidenceDates(t, req);
        t.setOccupation(req.getOccupation());
        t.setEmergencyContactName(req.getEmergencyContactName());
        t.setEmergencyContactPhone(req.getEmergencyContactPhone());
        t.setIsVerified(false);
        t.setCreatedAt(LocalDateTime.now());

        return toDTO(tenantRepository.save(t));
    }

    // UC 31: Sửa hồ sơ khách, ngày cư trú
    public TenantDTO updateTenant(Integer id, TenantDTO.CreateRequest req) {
        Tenant t = tenantRepository.findById(id)
                .orElseThrow(() -> BusinessException.notFound("Khách thuê"));

        applyResidenceDates(t, req);

        if (req.getFullName() != null && !req.getFullName().isBlank()) {
            t.setFullName(req.getFullName().trim());
        }
        if (req.getPhoneNumber() != null && !req.getPhoneNumber().trim().equalsIgnoreCase(t.getPhoneNumber())) {
            tenantRepository.findByPhoneNumber(req.getPhoneNumber().trim()).ifPresent(existing -> {
                if (!existing.getTenantId().equals(id)) {
                    throw new BusinessException("Số điện thoại này đã được sử dụng bởi khách thuê khác");
                }
            });
            String oldPhone = t.getPhoneNumber();
            String newPhone = req.getPhoneNumber().trim();
            t.setPhoneNumber(newPhone);
            syncAccountPhone(oldPhone, newPhone);
        }
        if (req.getIdentityNumber() != null && !req.getIdentityNumber().trim().equalsIgnoreCase(t.getIdentityNumber())) {
            requireIdentity(req.getIdentityNumber());
            tenantRepository.findByIdentityNumber(req.getIdentityNumber().trim()).ifPresent(existing -> {
                if (!existing.getTenantId().equals(id)) {
                    throw new BusinessException("Số CCCD này đã được sử dụng bởi khách thuê khác");
                }
            });
            t.setIdentityNumber(req.getIdentityNumber().trim());
            t.setIsVerified(false);
        }

        // M9: trường không gửi (null) thì giữ nguyên, không xóa trắng; muốn xóa thì gửi chuỗi rỗng
        if (req.getEmail() != null) {
            t.setEmail(req.getEmail());
        }
        if (req.getDob() != null) {
            t.setDob(req.getDob());
        }
        if (req.getPermanentAddress() != null) {
            t.setPermanentAddress(req.getPermanentAddress());
        }
        if (req.getOccupation() != null) {
            t.setOccupation(req.getOccupation());
        }
        if (req.getEmergencyContactName() != null) {
            t.setEmergencyContactName(req.getEmergencyContactName());
        }
        if (req.getEmergencyContactPhone() != null) {
            t.setEmergencyContactPhone(req.getEmergencyContactPhone());
        }

        return toDTO(tenantRepository.save(t));
    }

    private static void applyResidenceDates(Tenant tenant, TenantDTO.CreateRequest request) {
        LocalDate start = request.getResidenceStartDate() == null
                ? tenant.getResidenceStartDate() : request.getResidenceStartDate();
        LocalDate end = request.getResidenceEndDate() == null
                ? tenant.getResidenceEndDate() : request.getResidenceEndDate();
        if (end != null && (start == null || end.isBefore(start))) {
            throw new BusinessException("Ngày kết thúc cư trú phải từ ngày bắt đầu trở đi");
        }
        tenant.setResidenceStartDate(start);
        tenant.setResidenceEndDate(end);
    }

    /**
     * M9: SĐT là khóa nối tài khoản đăng nhập với hồ sơ khách (AuthService.findTenantId). Đổi SĐT hồ sơ thì đổi luôn
     * users.phone_number của tài khoản người thuê (nếu có) trong cùng giao dịch, nếu không khách mất liên kết.
     * SĐT mới đã thuộc tài khoản khác (unique) thì từ chối.
     */
    private void syncAccountPhone(String oldPhone, String newPhone) {
        if (em == null || oldPhone == null) {
            return;
        }
        List<User> accounts = em.createQuery("select u from User u where u.phoneNumber = :p and exists (select 1 from UserRole ur "
                        + "where ur.user = u and ur.role.roleCode = 'TENANT')", User.class)
                .setParameter("p", oldPhone.trim()).getResultList();
        if (accounts.isEmpty()) {
            return;
        }
        boolean taken = !em.createQuery("select u.userId from User u where u.phoneNumber = :p", Integer.class)
                .setParameter("p", newPhone).getResultList().isEmpty();
        if (taken) {
            throw new BusinessException(HttpStatus.CONFLICT, "Số điện thoại mới đã là tên đăng nhập của một tài khoản khác");
        }
        accounts.forEach(u -> u.setPhoneNumber(newPhone));
    }

    // UC 35: Xem lịch sử thuê phòng của khách
    @Transactional(readOnly = true)
    public List<ResidentStayHistoryDTO> getStayHistory(Integer tenantId) {
        return residentStayHistoryRepository.findByTenant_TenantIdOrderByStartDateDesc(tenantId).stream()
                .map(h -> {
                    ResidentStayHistoryDTO dto = new ResidentStayHistoryDTO();
                    dto.setHistoryId(h.getHistoryId());
                    if (h.getTenant() != null) {
                        dto.setTenantId(h.getTenant().getTenantId());
                        dto.setTenantName(h.getTenant().getFullName());
                    }
                    if (h.getRoom() != null) {
                        dto.setRoomId(h.getRoom().getRoomId());
                        dto.setRoomCode(h.getRoom().getRoomCode());
                    }
                    dto.setStartDate(h.getStartDate());
                    dto.setEndDate(h.getEndDate());
                    dto.setCheckoutReason(h.getCheckoutReason());
                    return dto;
                }).collect(Collectors.toList());
    }

    public void verifyTenant(Integer id) {
        Tenant tenant = tenantRepository.findById(id)
                .orElseThrow(() -> BusinessException.notFound("Khách thuê"));
        tenant.setIsVerified(true);
        tenantRepository.save(tenant);
    }

    public void saveIdCard(Integer tenantId, String frontUrl, String backUrl) {
        if (frontUrl == null || frontUrl.isBlank() || backUrl == null || backUrl.isBlank()) {
            throw new BusinessException("Cần đủ đường dẫn ảnh CCCD mặt trước (frontUrl) và mặt sau (backUrl)");
        }
        if (frontUrl.length() > 500 || backUrl.length() > 500) {
            throw new BusinessException("Đường dẫn ảnh tối đa 500 ký tự");
        }
        Tenant tenant = tenantRepository.findById(tenantId)
                .orElseThrow(() -> BusinessException.notFound("Khách thuê"));

        TenantIdCard card = tenantIdCardRepository.findByTenantTenantId(tenantId)
                .orElse(new TenantIdCard());

        card.setTenant(tenant);
        card.setFrontImageUrl(frontUrl);
        card.setBackImageUrl(backUrl);
        card.setUploadedAt(LocalDateTime.now());
        tenantIdCardRepository.save(card);
        tenant.setIsVerified(false);
    }

    @Transactional(readOnly = true)
    public boolean hasIdCardPhoto(Integer tenantId, String url) {
        return tenantIdCardRepository.findByTenantTenantId(tenantId)
                .filter(card -> url.equals(card.getFrontImageUrl()) || url.equals(card.getBackImageUrl()))
                .isPresent();
    }

    // --- Quản lý Xe ---
    @Transactional(readOnly = true)
    public List<TenantVehicleDTO> getVehiclesByTenant(Integer tenantId) {
        return tenantVehicleRepository.findByTenantTenantId(tenantId).stream()
                .map(v -> {
                    TenantVehicleDTO dto = new TenantVehicleDTO();
                    dto.setVehicleId(v.getVehicleId());
                    dto.setTenantId(v.getTenant().getTenantId());
                    dto.setTenantName(v.getTenant().getFullName());
                    dto.setLicensePlate(v.getLicensePlate());
                    dto.setVehicleType(v.getVehicleType());
                    dto.setBrand(v.getBrand());
                    dto.setColor(v.getColor());
                    dto.setIsActive(v.getIsActive());
                    return dto;
                }).collect(Collectors.toList());
    }

    /** Loại xe hợp lệ theo CHECK của bảng tenant_vehicles; nhận thêm vài tên tiếng Việt quen dùng. */
    static String normalizeVehicleType(String raw) {
        if (raw == null || raw.isBlank()) {
            return "MOTORBIKE";
        }
        String s = raw.trim().toUpperCase();
        switch (s) {
            case "MOTORBIKE": case "BICYCLE": case "ELECTRIC_BIKE": case "CAR": case "OTHER":
                return s;
            case "XE MÁY": case "XE MAY":
                return "MOTORBIKE";
            case "XE ĐẠP": case "XE DAP":
                return "BICYCLE";
            case "XE ĐIỆN": case "XE DIEN": case "XE ĐẠP ĐIỆN": case "XE DAP DIEN":
                return "ELECTRIC_BIKE";
            case "Ô TÔ": case "O TO":
                return "CAR";
            default:
                throw new BusinessException("Loại xe không hợp lệ (MOTORBIKE, BICYCLE, ELECTRIC_BIKE, CAR, OTHER)");
        }
    }

    public TenantVehicleDTO addVehicle(TenantVehicleDTO.CreateRequest req) {
        if (req == null || req.getTenantId() == null) {
            throw new BusinessException("Chưa chọn khách thuê");
        }
        if (req.getLicensePlate() == null || req.getLicensePlate().isBlank()) {
            throw new BusinessException("Biển số xe không được để trống");
        }
        String plate = req.getLicensePlate().trim().toUpperCase();
        if (plate.length() > 20) {
            throw new BusinessException("Biển số xe tối đa 20 ký tự");
        }
        String type = normalizeVehicleType(req.getVehicleType());
        Tenant tenant = tenantRepository.findById(req.getTenantId())
                .orElseThrow(() -> BusinessException.notFound("Khách thuê"));
        if (tenantVehicleRepository.existsByLicensePlateIgnoreCase(plate)) {
            throw new BusinessException(HttpStatus.CONFLICT, "Biển số " + plate + " đã được đăng ký");
        }

        TenantVehicle v = new TenantVehicle();
        v.setTenant(tenant);
        v.setLicensePlate(plate);
        v.setVehicleType(type);
        v.setBrand(req.getBrand());
        v.setColor(req.getColor());
        v.setIsActive(true);
        v.setCreatedAt(LocalDateTime.now());

        TenantVehicle saved = tenantVehicleRepository.save(v);
        TenantVehicleDTO dto = new TenantVehicleDTO();
        dto.setVehicleId(saved.getVehicleId());
        dto.setTenantId(tenant.getTenantId());
        dto.setTenantName(tenant.getFullName());
        dto.setLicensePlate(saved.getLicensePlate());
        dto.setVehicleType(saved.getVehicleType());
        dto.setBrand(saved.getBrand());
        dto.setColor(saved.getColor());
        dto.setIsActive(saved.getIsActive());
        return dto;
    }

    // --- Cư dân ở cùng phòng ---
    @Transactional(readOnly = true)
    public List<RoomResidentDTO> getResidentsByRoom(Integer roomId) {
        return roomResidentRepository.findByRoomRoomId(roomId).stream()
                .map(r -> {
                    RoomResidentDTO dto = new RoomResidentDTO();
                    dto.setResidentId(r.getResidentId());
                    dto.setRoomId(r.getRoom().getRoomId());
                    dto.setRoomCode(r.getRoom().getRoomCode());
                    if (r.getTenant() != null) dto.setTenantId(r.getTenant().getTenantId());
                    dto.setFullName(r.getFullName());
                    dto.setPhoneNumber(r.getPhoneNumber());
                    dto.setIdentityNumber(r.getIdentityNumber());
                    dto.setRelationshipWithPrimary(r.getRelationshipWithPrimary());
                    dto.setStartDate(r.getStartDate());
                    dto.setEndDate(r.getEndDate());
                    dto.setIsActive(r.getIsActive());
                    return dto;
                }).collect(Collectors.toList());
    }

    public RoomResidentDTO addResident(RoomResidentDTO.CreateRequest req) {
        if (req == null || req.getRoomId() == null) {
            throw new BusinessException("Chưa chọn phòng");
        }
        if (req.getFullName() == null || req.getFullName().isBlank()) {
            throw new BusinessException("Họ tên người ở cùng không được để trống");
        }
        Room room = roomRepository.findById(req.getRoomId())
                .orElseThrow(() -> BusinessException.notFound("Phòng"));

        Tenant tenant = null;
        if (req.getTenantId() != null) {
            tenant = tenantRepository.findById(req.getTenantId())
                    .orElseThrow(() -> BusinessException.notFound("Khách thuê"));
        }

        RoomResident resident = new RoomResident();
        resident.setRoom(room);
        resident.setTenant(tenant);
        resident.setFullName(req.getFullName().trim());
        resident.setPhoneNumber(req.getPhoneNumber());
        resident.setIdentityNumber(req.getIdentityNumber());
        resident.setRelationshipWithPrimary(req.getRelationshipWithPrimary() != null ? req.getRelationshipWithPrimary() : "Người ở cùng");
        resident.setStartDate(req.getStartDate() != null ? req.getStartDate() : java.time.LocalDate.now());
        resident.setIsActive(true);

        RoomResident saved = roomResidentRepository.save(resident);
        RoomResidentDTO dto = new RoomResidentDTO();
        dto.setResidentId(saved.getResidentId());
        dto.setRoomId(room.getRoomId());
        dto.setRoomCode(room.getRoomCode());
        if (tenant != null) dto.setTenantId(tenant.getTenantId());
        dto.setFullName(saved.getFullName());
        dto.setPhoneNumber(saved.getPhoneNumber());
        dto.setIdentityNumber(saved.getIdentityNumber());
        dto.setRelationshipWithPrimary(saved.getRelationshipWithPrimary());
        dto.setStartDate(saved.getStartDate());
        dto.setIsActive(saved.getIsActive());
        return dto;
    }

    public void removeResident(Integer residentId) {
        RoomResident r = roomResidentRepository.findById(residentId)
                .orElseThrow(() -> BusinessException.notFound("Cư dân"));
        r.setIsActive(false);
        r.setEndDate(java.time.LocalDate.now());
        roomResidentRepository.save(r);
    }

    private TenantDTO toDTO(Tenant t) {
        TenantDTO dto = new TenantDTO();
        dto.setTenantId(t.getTenantId());
        dto.setFullName(t.getFullName());
        dto.setPhoneNumber(t.getPhoneNumber());
        dto.setEmail(t.getEmail());
        dto.setDob(t.getDob());
        dto.setIdentityNumber(t.getIdentityNumber());
        dto.setPermanentAddress(t.getPermanentAddress());
        dto.setResidenceStartDate(t.getResidenceStartDate());
        dto.setResidenceEndDate(t.getResidenceEndDate());
        dto.setOccupation(t.getOccupation());
        dto.setEmergencyContactName(t.getEmergencyContactName());
        dto.setEmergencyContactPhone(t.getEmergencyContactPhone());
        dto.setIsVerified(Boolean.TRUE.equals(t.getIsVerified()));
        dto.setCreatedAt(t.getCreatedAt());

        tenantIdCardRepository.findByTenantTenantId(t.getTenantId()).ifPresent(card -> {
            dto.setFrontImageUrl(card.getFrontImageUrl());
            dto.setBackImageUrl(card.getBackImageUrl());
        });
        return dto;
    }
}

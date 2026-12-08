package com.group7.minihouse.chi.service;

import com.group7.minihouse.chi.dto.PropertyDTO;
import com.group7.minihouse.chi.repository.PropertyFloorRepository;
import com.group7.minihouse.chi.repository.PropertyRepository;
import com.group7.minihouse.chi.repository.RoomRepository;
import com.group7.minihouse.shared.entity.Property;
import com.group7.minihouse.shared.entity.RentBillingMode;
import com.group7.minihouse.shared.entity.User;
import com.group7.minihouse.shared.entity.UserActivityLog;
import com.group7.minihouse.shared.exception.BusinessException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;

/** Danh sách khu trọ (chỉ đọc) để giao diện chọn khu đang làm việc. */
@Service
@Transactional(readOnly = true)
public class PropertyService {

    private final PropertyRepository propertyRepository;
    private final RoomRepository roomRepository;
    private final PropertyFloorRepository floorRepository;
    private final EntityManager em;

    public PropertyService(PropertyRepository propertyRepository, RoomRepository roomRepository,
                           PropertyFloorRepository floorRepository, EntityManager em) {
        this.em = em;
        this.propertyRepository = propertyRepository;
        this.roomRepository = roomRepository;
        this.floorRepository = floorRepository;
    }

    @Cacheable("properties")
    public List<PropertyDTO> getAll() {
        return propertyRepository.findAllByOrderByPropertyIdAsc().stream().map(this::toDTO).collect(Collectors.toList());
    }

    public PropertyDTO getDefault() {
        List<Property> list = propertyRepository.findAllByOrderByPropertyIdAsc();
        return list.isEmpty() ? null : toDTO(list.get(0));
    }

    /** Thêm khu trọ mới; chủ khu là người đang đăng nhập. */
    @Transactional
    @CacheEvict(cacheNames = "properties", allEntries = true)
    public PropertyDTO create(PropertyDTO dto, Integer landlordUserId) {
        String name = dto.getPropertyName() == null ? "" : dto.getPropertyName().trim();
        String address = dto.getAddress() == null ? "" : dto.getAddress().trim();
        if (name.isEmpty() || address.isEmpty()) throw new BusinessException("Nhập tên và địa chỉ khu trọ");
        validateTotalFloors(dto.getTotalFloors());
        Property p = new Property();
        p.setLandlord(em.getReference(User.class, landlordUserId));
        p.setPropertyName(name);
        p.setAddress(address);
        p.setTotalFloors(dto.getTotalFloors());
        p.setRentBillingMode(dto.getRentBillingMode() == null ? RentBillingMode.ADVANCE : parseMode(dto.getRentBillingMode()));
        if (dto.getRefundUnusedRent() != null) p.setRefundUnusedRent(dto.getRefundUnusedRent());
        if (dto.getSupportPhone() != null && !dto.getSupportPhone().isBlank()) p.setSupportPhone(dto.getSupportPhone().trim());
        applyContractDetails(p, dto);
        p.setCreatedAt(LocalDateTime.now());
        return toDTO(propertyRepository.save(p));
    }

    /** UC 14: sửa thông tin khu trọ. */
    @Transactional
    @CacheEvict(cacheNames = "properties", allEntries = true)
    public PropertyDTO update(Integer id, PropertyDTO dto, Integer actorId, String ip) {
        Property p = propertyRepository.findById(id)
                .orElseThrow(() -> new BusinessException("Không tìm thấy khu trọ ID: " + id));
        if (dto.getRentBillingMode() != null || dto.getRefundUnusedRent() != null) {
            em.refresh(p, LockModeType.PESSIMISTIC_WRITE);
            updateBillingSettings(p, dto, actorId, ip);
        }
        validateTotalFloors(dto.getTotalFloors());
        if (dto.getPropertyName() != null && !dto.getPropertyName().isBlank()) p.setPropertyName(dto.getPropertyName().trim());
        if (dto.getAddress() != null && !dto.getAddress().isBlank()) p.setAddress(dto.getAddress().trim());
        if (dto.getTotalFloors() != null) p.setTotalFloors(dto.getTotalFloors());
        if (dto.getSupportPhone() != null) p.setSupportPhone(dto.getSupportPhone().trim());
        applyContractDetails(p, dto);
        return toDTO(propertyRepository.save(p));
    }

    private void updateBillingSettings(Property p, PropertyDTO dto, Integer actorId, String ip) {
        var oldMode = p.getRentBillingMode();
        boolean oldRefund = p.isRefundUnusedRent();
        if (dto.getRentBillingMode() != null) p.setRentBillingMode(parseMode(dto.getRentBillingMode()));
        if (dto.getRefundUnusedRent() != null) p.setRefundUnusedRent(dto.getRefundUnusedRent());
        if (oldMode != p.getRentBillingMode() || oldRefund != p.isRefundUnusedRent()) {
            if (actorId == null) {
                throw new BusinessException(HttpStatus.UNAUTHORIZED, "Cần đăng nhập để đổi cách thu tiền phòng hoặc hoàn tiền");
            }
            UserActivityLog log = new UserActivityLog();
            log.setUser(em.getReference(User.class, actorId));
            log.setActionType("UPDATE_RENT_BILLING_MODE");
            log.setDescription("Khu trọ " + p.getPropertyId() + ": " + oldMode + " → " + p.getRentBillingMode()
                    + ", hoàn tiền phòng: " + oldRefund + " → " + p.isRefundUnusedRent());
            log.setIpAddress(ip);
            log.setCreatedAt(LocalDateTime.now());
            em.persist(log);
        }
    }

    private static RentBillingMode parseMode(String value) {
        try {
            return RentBillingMode.valueOf(value);
        } catch (IllegalArgumentException ex) {
            throw new BusinessException("Cách thu tiền phòng phải là ARREARS hoặc ADVANCE");
        }
    }

    private static void applyContractDetails(Property property, PropertyDTO dto) {
        if (dto.getLandlordName() != null) {
            property.setLandlordName(optionalText(dto.getLandlordName(), "Họ tên bên cho thuê", 100));
        }
        if (dto.getLandlordAddress() != null) {
            property.setLandlordAddress(optionalText(dto.getLandlordAddress(), "Địa chỉ bên cho thuê", 255));
        }
        if (dto.getLandlordIdentityNumber() != null) {
            String identity = optionalText(dto.getLandlordIdentityNumber(), "CCCD bên cho thuê", 20);
            if (identity != null && !identity.matches("[0-9]{9}|[0-9]{12}")) {
                throw new BusinessException("CCCD bên cho thuê phải gồm 9 hoặc 12 chữ số");
            }
            property.setLandlordIdentityNumber(identity);
        }
        if (dto.getLandlordPhone() != null) {
            property.setLandlordPhone(optionalText(dto.getLandlordPhone(), "Số điện thoại bên cho thuê", 20));
        }
        if (dto.getHouseRules() != null) {
            property.setHouseRules(optionalText(dto.getHouseRules(), "Nội quy", 4000));
        }
        if (dto.getDefaultElectricTerms() != null) {
            property.setDefaultElectricTerms(optionalText(dto.getDefaultElectricTerms(), "Điều khoản điện mặc định", 255));
        }
        if (dto.getDefaultWaterTerms() != null) {
            property.setDefaultWaterTerms(optionalText(dto.getDefaultWaterTerms(), "Điều khoản nước mặc định", 255));
        }
    }

    private static String optionalText(String value, String label, int maxLength) {
        String text = value.strip();
        if (text.length() > maxLength) {
            throw new BusinessException(label + " không được dài quá " + maxLength + " ký tự");
        }
        return text.isEmpty() ? null : text;
    }

    private static void validateTotalFloors(Integer totalFloors) {
        if (totalFloors != null && totalFloors < 1) {
            throw new BusinessException("Tổng số tầng phải từ 1 trở lên");
        }
    }

    private PropertyDTO toDTO(Property p) {
        PropertyDTO dto = new PropertyDTO();
        dto.setPropertyId(p.getPropertyId());
        dto.setPropertyName(p.getPropertyName());
        dto.setAddress(p.getAddress());
        dto.setTotalFloors(p.getTotalFloors());
        dto.setSupportPhone(p.getSupportPhone());
        dto.setLandlordName(p.getLandlordName());
        dto.setLandlordAddress(p.getLandlordAddress());
        dto.setLandlordIdentityNumber(p.getLandlordIdentityNumber());
        dto.setLandlordPhone(p.getLandlordPhone());
        dto.setHouseRules(p.getHouseRules());
        dto.setDefaultElectricTerms(p.getDefaultElectricTerms());
        dto.setDefaultWaterTerms(p.getDefaultWaterTerms());
        dto.setRentBillingMode(p.getRentBillingMode().name());
        dto.setRefundUnusedRent(p.isRefundUnusedRent());
        dto.setRoomCount(roomRepository.countByProperty_PropertyId(p.getPropertyId()));
        dto.setFloors(floorRepository.findByProperty_PropertyIdOrderByFloorNumberAsc(p.getPropertyId()).stream()
                .map(f -> new PropertyDTO.Floor(f.getFloorId(), f.getFloorNumber(), f.getFloorName()))
                .collect(Collectors.toList()));
        return dto;
    }
}

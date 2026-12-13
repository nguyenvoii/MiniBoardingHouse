package com.group7.minihouse.phi.service;

import static com.group7.minihouse.shared.util.UtilityModes.BY_METER;
import static com.group7.minihouse.shared.util.UtilityModes.FIXED_ROOM;
import static com.group7.minihouse.shared.util.UtilityModes.PER_PERSON;
import static com.group7.minihouse.shared.util.UtilityModes.PER_RESIDENT;
import static com.group7.minihouse.shared.util.UtilityModes.PER_ROOM;
import static com.group7.minihouse.shared.util.UtilityModes.SHARED;

import com.group7.minihouse.chi.repository.PropertyRepository;
import com.group7.minihouse.chi.repository.RoomRepository;
import com.group7.minihouse.phi.dto.UtilityConfigDtos.EffectiveConfig;
import com.group7.minihouse.phi.dto.UtilityConfigDtos.PropertyConfig;
import com.group7.minihouse.phi.dto.UtilityConfigDtos.RoomConfigRequest;
import com.group7.minihouse.phi.dto.UtilityConfigDtos.RoomConfigResponse;
import com.group7.minihouse.shared.entity.Property;
import com.group7.minihouse.shared.entity.Room;
import com.group7.minihouse.shared.exception.BusinessException;
import com.group7.minihouse.shared.util.UtilityModes;
import java.math.BigDecimal;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UtilityConfigService {

    private static final Set<String> ELECTRIC_MODES = Set.of(BY_METER, SHARED);
    private static final Set<String> WATER_MODES = Set.of(BY_METER, FIXED_ROOM, PER_PERSON, SHARED);
    private static final Set<String> SHARED_ALLOCATIONS = Set.of(PER_RESIDENT, PER_ROOM);
    private static final String UPDATE_UTILITY_CONFIG = "UPDATE_UTILITY_CONFIG";
    private static final BigDecimal FIXED_PRICE_LIMIT = BigDecimal.TEN.pow(16);

    private final PropertyRepository properties;
    private final RoomRepository rooms;
    private final ActivityLogService activityLog;

    public UtilityConfigService(PropertyRepository properties, RoomRepository rooms, ActivityLogService activityLog) {
        this.properties = properties;
        this.rooms = rooms;
        this.activityLog = activityLog;
    }

    @Transactional(readOnly = true)
    public PropertyConfig getProperty(Integer id) {
        return propertyConfig(property(id));
    }

    @Transactional
    public PropertyConfig updateProperty(Integer id, PropertyConfig request, Integer actorId, String ip) {
        requireAllowed(request.electricMode(), ELECTRIC_MODES, "Cách tính điện không hợp lệ");
        requireAllowed(request.waterMode(), WATER_MODES, "Cách tính nước không hợp lệ");
        requireAllowed(request.sharedAllocation(), SHARED_ALLOCATIONS, "Cách phân bổ điện nước chung không hợp lệ");
        validateFixedWaterPrice(request.waterMode(), request.waterFixedPrice());
        validatePricePrecision(request.waterFixedPrice());

        Property property = property(id);
        property.setElectricMode(request.electricMode());
        property.setWaterMode(request.waterMode());
        property.setWaterFixedPrice(request.waterFixedPrice());
        property.setSharedAllocation(request.sharedAllocation());
        activityLog.log(actorId, UPDATE_UTILITY_CONFIG, "Cập nhật cấu hình điện nước khu " + id, ip);
        return propertyConfig(property);
    }

    @Transactional(readOnly = true)
    public RoomConfigResponse getRoom(Integer id) {
        return roomConfig(room(id));
    }

    @Transactional
    public RoomConfigResponse updateRoom(Integer id, RoomConfigRequest request, Integer actorId, String ip) {
        if (request.electricMode() != null) {
            requireAllowed(request.electricMode(), ELECTRIC_MODES, "Cách tính điện không hợp lệ");
        }
        if (request.waterMode() != null) {
            requireAllowed(request.waterMode(), WATER_MODES, "Cách tính nước không hợp lệ");
        }

        Room room = room(id);
        Property property = room.getProperty();
        if (request.waterMode() == null && property != null) {
            validateFixedWaterPrice(property.getWaterMode(), property.getWaterFixedPrice());
        } else {
            validateFixedWaterPrice(request.waterMode(), request.waterFixedPrice());
        }
        validatePricePrecision(request.waterFixedPrice());

        room.setElectricMode(request.electricMode());
        room.setWaterMode(request.waterMode());
        room.setWaterFixedPrice(request.waterFixedPrice());
        activityLog.log(actorId, UPDATE_UTILITY_CONFIG, "Cập nhật cấu hình điện nước phòng " + id, ip);
        return roomConfig(room);
    }

    private Property property(Integer id) {
        return properties.findById(id).orElseThrow(() -> BusinessException.notFound("Khu trọ " + id));
    }

    private Room room(Integer id) {
        return rooms.findById(id).orElseThrow(() -> BusinessException.notFound("Phòng " + id));
    }

    private static PropertyConfig propertyConfig(Property property) {
        return new PropertyConfig(property.getElectricMode(), property.getWaterMode(), property.getWaterFixedPrice(),
                property.getSharedAllocation());
    }

    private static RoomConfigResponse roomConfig(Room room) {
        UtilityModes.Modes modes = UtilityModes.resolve(room);
        return new RoomConfigResponse(room.getElectricMode(), room.getWaterMode(), room.getWaterFixedPrice(),
                new EffectiveConfig(modes.electric(), modes.water(), modes.waterFixedPrice()));
    }

    private static void requireAllowed(String value, Set<String> allowed, String message) {
        if (value == null || !allowed.contains(value)) {
            throw new BusinessException(message);
        }
    }

    private static void validateFixedWaterPrice(String waterMode, BigDecimal price) {
        if ((FIXED_ROOM.equals(waterMode) || PER_PERSON.equals(waterMode)) && (price == null || price.signum() <= 0)) {
            throw new BusinessException("Cần nhập giá nước cố định lớn hơn 0");
        }
    }

    private static void validatePricePrecision(BigDecimal price) {
        if (price != null && (price.abs().compareTo(FIXED_PRICE_LIMIT) >= 0 || price.stripTrailingZeros().scale() > 2)) {
            throw new BusinessException("Giá nước cố định chỉ được có tối đa 16 chữ số phần nguyên và 2 chữ số thập phân");
        }
    }
}

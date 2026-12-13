package com.group7.minihouse.phi.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.group7.minihouse.chi.repository.PropertyRepository;
import com.group7.minihouse.chi.repository.RoomRepository;
import com.group7.minihouse.phi.dto.UtilityConfigDtos.PropertyConfig;
import com.group7.minihouse.phi.dto.UtilityConfigDtos.RoomConfigRequest;
import com.group7.minihouse.shared.entity.Property;
import com.group7.minihouse.shared.entity.Room;
import com.group7.minihouse.shared.exception.BusinessException;
import java.math.BigDecimal;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

@ExtendWith(MockitoExtension.class)
class UtilityConfigServiceTest {

    @Mock PropertyRepository properties;
    @Mock RoomRepository rooms;
    @Mock ActivityLogService activityLog;

    private UtilityConfigService service;

    @BeforeEach
    void setUp() {
        service = new UtilityConfigService(properties, rooms, activityLog);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = "OTHER")
    void rejectsUnknownPropertyModesOrAllocation(String invalid) {
        var water = new PropertyConfig("BY_METER", invalid, null, "PER_RESIDENT");
        var allocation = new PropertyConfig("BY_METER", "SHARED", null, invalid);

        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(BusinessException.class,
                () -> service.updateProperty(1, water, 7, "ip")).getStatus());
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(BusinessException.class,
                () -> service.updateProperty(1, allocation, 7, "ip")).getStatus());
        verifyNoInteractions(activityLog);
    }

    @ParameterizedTest
    @ValueSource(strings = {"FIXED_ROOM", "PER_PERSON"})
    void rejectsFixedWaterWithoutPositivePrice(String mode) {
        Property property = new Property();
        property.setWaterMode("PER_PERSON");
        property.setWaterFixedPrice(new BigDecimal("45000"));
        Room room = new Room();
        room.setProperty(property);
        when(rooms.findById(2)).thenReturn(Optional.of(room));

        var propertyConfig = new PropertyConfig("BY_METER", mode, BigDecimal.ZERO, "PER_RESIDENT");
        assertMissingFixedPrice(assertThrows(BusinessException.class,
                () -> service.updateProperty(1, propertyConfig, 7, "ip")));
        var roomConfig = new RoomConfigRequest(null, mode, null);
        assertMissingFixedPrice(assertThrows(BusinessException.class,
                () -> service.updateRoom(2, roomConfig, 7, "ip")));
        assertNull(room.getWaterMode());
        verifyNoInteractions(activityLog);
    }

    @ParameterizedTest
    @ValueSource(strings = {"FIXED_ROOM", "PER_PERSON"})
    void rejectsFixedElectricMode(String mode) {
        var propertyConfig = new PropertyConfig(mode, "BY_METER", null, "PER_RESIDENT");
        var roomConfig = new RoomConfigRequest(mode, null, null);

        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(BusinessException.class,
                () -> service.updateProperty(1, propertyConfig, 7, "ip")).getStatus());
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(BusinessException.class,
                () -> service.updateRoom(2, roomConfig, 7, "ip")).getStatus());
        verifyNoInteractions(activityLog);
    }

    @Test
    void rejectsInvalidInheritedWaterPrice() {
        Property property = new Property();
        property.setWaterMode("FIXED_ROOM");
        Room room = new Room();
        room.setProperty(property);
        when(rooms.findById(2)).thenReturn(Optional.of(room));

        var request = new RoomConfigRequest(null, null, new BigDecimal("45000"));
        assertMissingFixedPrice(assertThrows(BusinessException.class,
                () -> service.updateRoom(2, request, 7, "ip")));
        verifyNoInteractions(activityLog);
    }

    @Test
    void updatesPropertyAndRoomAndWritesActivityLog() {
        Property property = new Property();
        Room room = new Room();
        room.setProperty(property);
        room.setElectricMode("BY_METER");
        room.setWaterMode("SHARED");
        when(properties.findById(1)).thenReturn(Optional.of(property));
        when(rooms.findById(2)).thenReturn(Optional.of(room));
        var propertyConfig = new PropertyConfig("SHARED", "PER_PERSON", new BigDecimal("45000"), "PER_ROOM");

        assertEquals(propertyConfig, service.updateProperty(1, propertyConfig, 7, "ip"));
        assertEquals(propertyConfig, service.getProperty(1));
        var roomConfig = service.updateRoom(2, new RoomConfigRequest(null, null, null), 7, "ip");
        assertNull(roomConfig.electricMode());
        assertNull(roomConfig.waterMode());
        assertNull(roomConfig.waterFixedPrice());
        assertEquals("SHARED", roomConfig.effective().electricMode());
        assertEquals("PER_PERSON", roomConfig.effective().waterMode());
        assertEquals(new BigDecimal("45000"), roomConfig.effective().waterFixedPrice());
        assertEquals(roomConfig, service.getRoom(2));
        verify(activityLog).log(7, "UPDATE_UTILITY_CONFIG", "Cập nhật cấu hình điện nước khu 1", "ip");
        verify(activityLog).log(7, "UPDATE_UTILITY_CONFIG", "Cập nhật cấu hình điện nước phòng 2", "ip");
    }

    private static void assertMissingFixedPrice(BusinessException ex) {
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatus());
        assertEquals("Cần nhập giá nước cố định lớn hơn 0", ex.getMessage());
    }
}

package com.group7.minihouse.chi.service;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.group7.minihouse.chi.dto.PropertyDTO;
import com.group7.minihouse.chi.repository.PropertyFloorRepository;
import com.group7.minihouse.chi.repository.PropertyRepository;
import com.group7.minihouse.chi.repository.RoomRepository;
import com.group7.minihouse.shared.entity.Property;
import com.group7.minihouse.shared.exception.BusinessException;
import jakarta.persistence.EntityManager;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;

class PropertyServiceTest {

    private static final int PROPERTY_ID = 7;
    private static final int LANDLORD_ID = 1;

    private final PropertyRepository properties = mock(PropertyRepository.class);
    private final PropertyService service = new PropertyService(properties, mock(RoomRepository.class),
            mock(PropertyFloorRepository.class), mock(EntityManager.class));

    @ParameterizedTest
    @ValueSource(strings = {"12345", "0123456789012", "01234567A"})
    void taoKhuTro_CccdKhongHopLeTra400(String identityNumber) {
        var dto = newPropertyRequest();
        dto.setLandlordIdentityNumber(identityNumber);

        assertBadRequest(() -> service.create(dto, LANDLORD_ID), "CCCD bên cho thuê phải gồm 9 hoặc 12 chữ số");
    }

    @ParameterizedTest
    @ValueSource(strings = {"012345678", "012345678901"})
    void taoKhuTro_nhanCccd9Hoac12ChuSo(String identityNumber) {
        var dto = newPropertyRequest();
        dto.setLandlordIdentityNumber(identityNumber);
        when(properties.save(any(Property.class))).thenAnswer(call -> {
            Property saved = call.getArgument(0);
            saved.setPropertyId(PROPERTY_ID);
            return saved;
        });

        var created = service.create(dto, LANDLORD_ID);
        assertEquals("ADVANCE", created.getRentBillingMode());
        assertTrue(created.getRefundUnusedRent());

        var saved = ArgumentCaptor.forClass(Property.class);
        verify(properties).save(saved.capture());
        assertEquals(identityNumber, saved.getValue().getLandlordIdentityNumber());
        assertEquals(identityNumber, created.getLandlordIdentityNumber());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("fieldsWithLengthLimit")
    void suaKhuTro_truongQuaDaiTra400(String label, int maxLength, BiConsumer<PropertyDTO, String> setter) {
        existingProperty();
        var dto = new PropertyDTO();
        setter.accept(dto, "a".repeat(maxLength + 1));

        assertBadRequest(() -> service.update(PROPERTY_ID, dto, LANDLORD_ID, null),
                label + " không được dài quá " + maxLength + " ký tự");
    }

    private static Stream<Arguments> fieldsWithLengthLimit() {
        return Stream.of(
                Arguments.of("Họ tên bên cho thuê", 100, (BiConsumer<PropertyDTO, String>) PropertyDTO::setLandlordName),
                Arguments.of("Địa chỉ bên cho thuê", 255, (BiConsumer<PropertyDTO, String>) PropertyDTO::setLandlordAddress),
                Arguments.of("Nội quy", 4000, (BiConsumer<PropertyDTO, String>) PropertyDTO::setHouseRules));
    }

    @Test
    void suaKhuTro_chuoiRongXoaThongTinBenChoThue() {
        var property = existingProperty();
        when(properties.save(property)).thenReturn(property);
        var dto = new PropertyDTO();
        dto.setLandlordName("");
        dto.setLandlordAddress("");
        dto.setLandlordIdentityNumber("");
        dto.setLandlordPhone("");
        dto.setHouseRules("");

        service.update(PROPERTY_ID, dto, LANDLORD_ID, null);

        verify(properties).save(property);
        assertAll(
                () -> assertNull(property.getLandlordName()),
                () -> assertNull(property.getLandlordAddress()),
                () -> assertNull(property.getLandlordIdentityNumber()),
                () -> assertNull(property.getLandlordPhone()),
                () -> assertNull(property.getHouseRules()));
    }

    @Test
    void suaKhuTro_giaTriNullGiuThongTinBenChoThue() {
        var property = existingProperty();
        when(properties.save(property)).thenReturn(property);
        var dto = new PropertyDTO();
        dto.setPropertyName("Khu B");

        var updated = service.update(PROPERTY_ID, dto, LANDLORD_ID, null);

        verify(properties).save(property);
        assertAll(
                () -> assertEquals("Khu B", updated.getPropertyName()),
                () -> assertEquals("Trần Thị Hồng", updated.getLandlordName()),
                () -> assertEquals("5 Lê Lợi", updated.getLandlordAddress()),
                () -> assertEquals("012345678901", updated.getLandlordIdentityNumber()),
                () -> assertEquals("0901234567", updated.getLandlordPhone()),
                () -> assertEquals("Giữ vệ sinh chung.", updated.getHouseRules()));
    }

    private void assertBadRequest(Executable action, String message) {
        var error = assertThrows(BusinessException.class, action);
        assertEquals(HttpStatus.BAD_REQUEST, error.getStatus());
        assertEquals(message, error.getMessage());
        verify(properties, never()).save(any(Property.class));
    }

    private static PropertyDTO newPropertyRequest() {
        var dto = new PropertyDTO();
        dto.setPropertyName("Khu A");
        dto.setAddress("10 Lê Lợi");
        return dto;
    }

    private Property existingProperty() {
        var property = new Property();
        property.setPropertyId(PROPERTY_ID);
        property.setPropertyName("Khu A");
        property.setAddress("10 Lê Lợi");
        property.setLandlordName("Trần Thị Hồng");
        property.setLandlordAddress("5 Lê Lợi");
        property.setLandlordIdentityNumber("012345678901");
        property.setLandlordPhone("0901234567");
        property.setHouseRules("Giữ vệ sinh chung.");
        when(properties.findById(PROPERTY_ID)).thenReturn(Optional.of(property));
        return property;
    }
}

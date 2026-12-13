package com.group7.minihouse.toan.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.group7.minihouse.shared.entity.Property;
import com.group7.minihouse.shared.entity.PropertyServiceRate;
import com.group7.minihouse.shared.exception.BusinessException;
import com.group7.minihouse.toan.dto.RateDtos.ServiceRateRequest;
import com.group7.minihouse.toan.repository.PropertyServiceRateRepository;
import com.group7.minihouse.toan.repository.RateChangeHistoryRepository;
import com.group7.minihouse.toan.repository.RoomCustomRateRepository;
import com.group7.minihouse.toan.repository.ServiceRatePlanRepository;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class ServiceRateServiceTest {

    @Mock ServiceRatePlanRepository plans;
    @Mock PropertyServiceRateRepository rates;
    @Mock RoomCustomRateRepository customRates;
    @Mock RateChangeHistoryRepository history;
    @Mock EntityManager em;
    private ServiceRateService service;

    @BeforeEach
    void setUp() {
        service = new ServiceRateService(plans, rates, customRates, history);
        ReflectionTestUtils.setField(service, "em", em);
    }

    @ParameterizedTest
    @ValueSource(strings = {"nước", " ĐIỆN ", "Nuoc", "nu\u031bo\u031b\u0301c"})
    void serviceNamedNuocOrDienRejected(String name) {
        var request = request(name);

        assertReservedName(assertThrows(BusinessException.class, () -> service.createServiceRate(request)));
        assertReservedName(assertThrows(BusinessException.class, () -> service.updateServiceRate(9, request)));
        verifyNoInteractions(rates, em, history);
    }

    @Test
    void serviceNamedInternetAccepted() {
        Property property = new Property();
        property.setPropertyId(1);
        when(em.getReference(Property.class, 1)).thenReturn(property);
        when(rates.save(any(PropertyServiceRate.class))).thenAnswer(i -> i.getArgument(0));

        var response = service.createServiceRate(request(" Internet "));

        assertEquals(1, response.propertyId());
        assertEquals("Internet", response.serviceName());
        assertTrue(response.active());
    }

    private static ServiceRateRequest request(String name) {
        return new ServiceRateRequest(1, name, "FIXED_ROOM", new BigDecimal("90000"), null, null);
    }

    private static void assertReservedName(BusinessException ex) {
        assertEquals(HttpStatus.CONFLICT, ex.getStatus());
        assertEquals("Điện và nước tính theo cấu hình điện nước của khu, không đặt thành dịch vụ", ex.getMessage());
    }
}

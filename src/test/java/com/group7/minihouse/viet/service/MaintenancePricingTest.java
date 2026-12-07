package com.group7.minihouse.viet.service;

import com.group7.minihouse.phi.repository.FeeItemRepository;
import com.group7.minihouse.phi.service.BillingService;
import com.group7.minihouse.shared.entity.IncidentCategory;
import com.group7.minihouse.shared.entity.MaintenanceRequest;
import com.group7.minihouse.shared.entity.Room;
import com.group7.minihouse.shared.exception.BusinessException;
import com.group7.minihouse.shared.storage.FileStorage;
import com.group7.minihouse.viet.dto.MaintenanceDtos.CreateMaintenanceRequest;
import com.group7.minihouse.viet.dto.MaintenanceDtos.MaintenanceResponse;
import com.group7.minihouse.viet.entity.RepairPrice;
import com.group7.minihouse.viet.repository.IncidentCategoryRepository;
import com.group7.minihouse.viet.repository.MaintenanceLogRepository;
import com.group7.minihouse.viet.repository.MaintenanceRequestRepository;
import com.group7.minihouse.viet.repository.RepairPriceRepository;
import com.group7.minihouse.viet.service.RepairPriceService.Selection;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class MaintenancePricingTest {
    private final RepairPriceRepository prices = mock(RepairPriceRepository.class);
    private final IncidentCategoryRepository categories = mock(IncidentCategoryRepository.class);
    private final MaintenanceRequestRepository requests = mock(MaintenanceRequestRepository.class);
    private final MaintenanceService service = new MaintenanceService(requests, mock(MaintenanceLogRepository.class),
            categories, mock(TenantRoomResolver.class), mock(NotificationSender.class), mock(FileStorage.class),
            new RepairPriceService(prices, categories, mock(com.group7.minihouse.phi.service.ActivityLogService.class)),
            mock(FeeItemRepository.class), mock(BillingService.class), Clock.systemUTC());
    private final RepairPrice faucet = new RepairPrice();
    private final RepairPrice drain = new RepairPrice();

    @BeforeEach
    void setUp() {
        var water = new IncidentCategory();
        water.setCategoryCode("WATER_ISSUE");
        water.setIsActive(true);
        when(categories.findActive("WATER_ISSUE", "INCIDENT")).thenReturn(Optional.of(water));
        setPrice(faucet, 1, "Sửa vòi nước", "80000", water);
        setPrice(drain, 2, "Thông nghẹt cống", "150000", water);
        when(prices.findAllById(Set.of(1, 2))).thenReturn(List.of(faucet, drain));
        var room = new Room();
        room.setRoomId(5);
        var em = mock(EntityManager.class);
        when(em.find(Room.class, 5)).thenReturn(room);
        ReflectionTestUtils.setField(service, "em", em);
        when(requests.save(any())).thenAnswer(call -> call.getArgument(0));
    }

    @Test
    void savesBothItemsAndKeepsTheirOriginalPricesAfterCatalogEdits() {
        var result = service.create(request(null, selections("80000")), null);

        assertEquals(new BigDecimal("310000"), result.estimatedCost());
        assertEquals("NORMAL", result.priority());
        assertEquals("Sửa vòi nước, Thông nghẹt cống", result.description());

        var saved = ArgumentCaptor.forClass(MaintenanceRequest.class);
        verify(requests).save(saved.capture());
        faucet.setUnitPrice(new BigDecimal("120000"));
        faucet.setName("Thay vòi");
        drain.setActive(false);

        var historical = MaintenanceResponse.from(saved.getValue(), null, false);
        assertEquals(result.pricedItems(), historical.pricedItems());
        assertEquals(new BigDecimal("310000"), historical.estimatedCost());
    }

    @Test
    void rejectsStalePricesAndHiddenItemsWithoutSaving() {
        assertThrows(BusinessException.class, () -> service.create(request(null, selections("70000")), null));
        drain.setActive(false);
        assertThrows(BusinessException.class, () -> service.create(request(null, selections("80000")), null));
        verify(requests, never()).save(any());
    }

    @Test
    void acceptsUnpricedIncidentWithDescriptionAndLeavesEstimateUnknown() {
        var result = service.create(request("Mất nước", null), null);
        assertNull(result.estimatedCost());
        assertTrue(result.pricedItems().isEmpty());
        verifyNoInteractions(prices);
        assertThrows(BusinessException.class, () -> service.create(request(" ", List.of()), null));
    }

    private static void setPrice(RepairPrice p, int id, String name, String price, IncidentCategory water) {
        p.setPriceId(id);
        p.setName(name);
        p.setCategory(water);
        p.setUnitPrice(new BigDecimal(price));
        p.setUnit("lần");
        p.setPayer("LANDLORD");
        p.setActive(true);
    }

    private static List<Selection> selections(String faucetPrice) {
        return List.of(new Selection(1, BigDecimal.valueOf(2), new BigDecimal(faucetPrice)),
                new Selection(2, BigDecimal.ONE, new BigDecimal("150000")));
    }

    private static CreateMaintenanceRequest request(String description, List<Selection> selections) {
        return new CreateMaintenanceRequest(5, null, "WATER_ISSUE", description, null, null, selections);
    }
}

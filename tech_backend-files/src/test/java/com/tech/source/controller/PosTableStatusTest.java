package com.tech.source.controller;

import com.tech.source.model.Company;
import com.tech.source.model.CustomerOrder;
import com.tech.source.model.RestaurantTable;
import com.tech.source.model.User;
import com.tech.source.repository.CustomerOrderRepository;
import com.tech.source.repository.RestaurantTableRepository;
import com.tech.source.repository.UserRepository;
import com.tech.source.service.OrderPlacementService;
import com.tech.source.service.UrbanPiperService;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PosTableStatusTest {
    @Mock private UserRepository userRepo;
    @Mock private RestaurantTableRepository tableRepo;
    @Mock private CustomerOrderRepository orderRepo;
    @Mock private OrderPlacementService orderPlacementService;
    @Mock private UrbanPiperService urbanPiperService;
    @Mock private HttpServletRequest request;
    @InjectMocks private PosController controller;

    private Company company;
    private RestaurantTable table;

    @BeforeEach
    void setUp() {
        company = new Company();
        company.setId(1L);
        table = new RestaurantTable();
        table.setId(10L);
        table.setCompany(company);
        table.setStatus("Free");

        User user = new User();
        user.setCompany(company);
        when(userRepo.findByEmail("cashier@example.com")).thenReturn(Optional.of(user));
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new UsernamePasswordAuthenticationToken("cashier@example.com", null, List.of()));
        SecurityContextHolder.setContext(context);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @ParameterizedTest
    @ValueSource(strings = {"Completed", "Parked"})
    void dineInCheckoutPassesSelectedTableToTransactionalPlacement(String status) {
        when(tableRepo.findByIdAndCompany(10L, company)).thenReturn(Optional.of(table));
        when(orderPlacementService.saveOrder(any(CustomerOrder.class))).thenAnswer(invocation -> invocation.getArgument(0));

        ResponseEntity<?> response = controller.createOrder(dineInPayload(10L, status));

        assertEquals(200, response.getStatusCode().value());
        ArgumentCaptor<CustomerOrder> placedOrder = ArgumentCaptor.forClass(CustomerOrder.class);
        verify(orderPlacementService).saveOrder(placedOrder.capture());
        assertSame(table, placedOrder.getValue().getRestaurantTable());
        assertEquals(status, placedOrder.getValue().getStatus());
        verify(tableRepo, never()).save(any());
    }

    @Test
    void malformedTableIsRejectedWithoutCreatingOrder() {
        ResponseEntity<?> response = controller.createOrder(dineInPayload("invalid", "Completed"));

        assertEquals(400, response.getStatusCode().value());
        verifyNoInteractions(orderPlacementService);
        verify(tableRepo, never()).save(any());
    }

    @Test
    void missingOrForeignTableIsRejectedWithoutCreatingOrder() {
        when(tableRepo.findByIdAndCompany(99L, company)).thenReturn(Optional.empty());

        ResponseEntity<?> response = controller.createOrder(dineInPayload(99L, "Completed"));

        assertEquals(400, response.getStatusCode().value());
        verifyNoInteractions(orderPlacementService);
        verify(tableRepo, never()).save(any());
    }

    @Test
    void failedOrderDoesNotOccupyTableInController() {
        when(tableRepo.findByIdAndCompany(10L, company)).thenReturn(Optional.of(table));
        when(orderPlacementService.saveOrder(any(CustomerOrder.class))).thenThrow(new IllegalStateException("Order save failed"));

        ResponseEntity<?> response = controller.createOrder(dineInPayload(10L, "Completed"));

        assertEquals(500, response.getStatusCode().value());
        assertEquals("Free", table.getStatus());
        verify(tableRepo, never()).save(any());
    }

    @Test
    void kitchenCompletionKeepsDinersTableOccupied() {
        table.setStatus("Occupied");
        CustomerOrder order = new CustomerOrder();
        order.setCompany(company);
        order.setOrderType("Dine-In");
        order.setStatus("Completed");
        order.setRestaurantTable(table);
        when(orderRepo.findById(20L)).thenReturn(Optional.of(order));
        when(orderRepo.save(order)).thenReturn(order);

        ResponseEntity<?> response = controller.updateKitchenStatus(20L, Map.of("kitchenStatus", "Completed"));

        assertEquals(200, response.getStatusCode().value());
        assertEquals("Occupied", table.getStatus());
        verify(tableRepo, never()).save(any());
    }

    @Test
    void staffCanExplicitlyReleaseOccupiedTable() {
        table.setStatus("Occupied");
        when(tableRepo.findById(10L)).thenReturn(Optional.of(table));
        when(tableRepo.save(table)).thenReturn(table);

        ResponseEntity<?> response = controller.updateTableStatus(10L, Map.of("status", "Free"));

        assertEquals(200, response.getStatusCode().value());
        assertEquals("Free", table.getStatus());
        verify(tableRepo).save(table);
    }

    @Test
    void staffCannotReleaseAnotherCompanyTable() {
        Company otherCompany = new Company();
        otherCompany.setId(2L);
        table.setCompany(otherCompany);
        table.setStatus("Occupied");
        when(tableRepo.findById(10L)).thenReturn(Optional.of(table));

        ResponseEntity<?> response = controller.updateTableStatus(10L, Map.of("status", "Free"));

        assertEquals(403, response.getStatusCode().value());
        assertEquals("Occupied", table.getStatus());
        verify(tableRepo, never()).save(any());
    }

    private Map<String, Object> dineInPayload(Object tableId, String status) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("orderType", "Dine-In");
        payload.put("status", status);
        payload.put("tableId", tableId);
        payload.put("totalAmount", "100.00");
        payload.put("paymentMethod", "Cash");
        return payload;
    }
}

package com.tech.source.service;

import com.tech.source.model.CustomerOrder;
import com.tech.source.model.RestaurantTable;
import com.tech.source.repository.CustomerOrderRepository;
import com.tech.source.repository.RestaurantTableRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.SimpleTransactionStatus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderPlacementServiceTest {

    @Mock private CustomerOrderRepository orderRepository;
    @Mock private RestaurantTableRepository tableRepository;

    private OrderPlacementService service;
    private RestaurantTable table;

    @BeforeEach
    void setUp() {
        service = new OrderPlacementService(orderRepository, tableRepository);
        table = new RestaurantTable();
        table.setStatus("Free");
    }

    @ParameterizedTest
    @ValueSource(strings = {"Completed", "Parked"})
    void dineInCheckoutReleasesTableOnlyWhenSettled(String status) {
        CustomerOrder order = order("Dine-In", status, table);
        when(orderRepository.save(order)).thenReturn(order);

        CustomerOrder saved = service.saveOrder(order);

        assertSame(order, saved);
        assertEquals("Completed".equals(status) ? "Free" : "Occupied", table.getStatus());
        assertEquals(status, saved.getStatus());
        InOrder writes = inOrder(orderRepository, tableRepository);
        writes.verify(orderRepository).save(order);
        writes.verify(tableRepository).save(table);
    }

    @ParameterizedTest
    @ValueSource(strings = {"Reserved", "Occupied"})
    void acceptsReservedOrAlreadyOccupiedTable(String initialStatus) {
        table.setStatus(initialStatus);
        CustomerOrder order = order("Dine-In", "Parked", table);
        when(orderRepository.save(order)).thenReturn(order);

        assertSame(order, service.saveOrder(order));

        assertEquals("Occupied", table.getStatus());
        verify(tableRepository).save(table);
    }

    @ParameterizedTest
    @ValueSource(strings = {"Takeaway", "Delivery"})
    void nonDineInOrderDoesNotMutateAnAttachedTable(String orderType) {
        table.setStatus("Reserved");
        CustomerOrder order = order(orderType, "Completed", table);
        when(orderRepository.save(order)).thenReturn(order);

        assertSame(order, service.saveOrder(order));

        assertEquals("Reserved", table.getStatus());
        verifyNoInteractions(tableRepository);
    }

    @Test
    void orderWithoutTableStillSaves() {
        CustomerOrder order = order("Dine-In", "Completed", null);
        when(orderRepository.save(order)).thenReturn(order);

        assertSame(order, service.saveOrder(order));

        verifyNoInteractions(tableRepository);
    }

    @Test
    void failedOrderSaveLeavesTableUnchanged() {
        CustomerOrder order = order("Dine-In", "Completed", table);
        RuntimeException failure = new IllegalStateException("Order save failed");
        when(orderRepository.save(order)).thenThrow(failure);

        assertSame(failure, assertThrows(RuntimeException.class, () -> service.saveOrder(order)));

        assertEquals("Free", table.getStatus());
        verifyNoInteractions(tableRepository);
    }

    @Test
    void failedTableSavePropagatesAndRollsBackThePlacementTransaction() {
        CustomerOrder order = order("Dine-In", "Completed", table);
        RuntimeException failure = new IllegalStateException("Table save failed");
        when(orderRepository.save(order)).thenReturn(order);
        when(tableRepository.save(table)).thenThrow(failure);

        PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);
        SimpleTransactionStatus transaction = new SimpleTransactionStatus();
        when(transactionManager.getTransaction(any())).thenReturn(transaction);
        TransactionInterceptor interceptor = new TransactionInterceptor();
        interceptor.setTransactionManager(transactionManager);
        interceptor.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
        ProxyFactory proxyFactory = new ProxyFactory(service);
        proxyFactory.addAdvice(interceptor);
        OrderPlacementService transactionalService = (OrderPlacementService) proxyFactory.getProxy();

        assertSame(failure, assertThrows(RuntimeException.class, () -> transactionalService.saveOrder(order)));

        verify(transactionManager).rollback(transaction);
        verify(transactionManager, never()).commit(any());
        verify(orderRepository).save(order);
    }

    private CustomerOrder order(String orderType, String status, RestaurantTable restaurantTable) {
        CustomerOrder order = new CustomerOrder();
        order.setOrderType(orderType);
        order.setStatus(status);
        order.setRestaurantTable(restaurantTable);
        return order;
    }
}

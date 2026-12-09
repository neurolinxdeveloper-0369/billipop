package com.tech.source.service;

import com.tech.source.model.CustomerOrder;
import com.tech.source.model.RestaurantTable;
import com.tech.source.repository.CustomerOrderRepository;
import com.tech.source.repository.RestaurantTableRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class OrderPlacementService {

    private final CustomerOrderRepository orderRepository;
    private final RestaurantTableRepository tableRepository;

    public OrderPlacementService(CustomerOrderRepository orderRepository,
                                 RestaurantTableRepository tableRepository) {
        this.orderRepository = orderRepository;
        this.tableRepository = tableRepository;
    }

    @Transactional
    public CustomerOrder saveOrder(CustomerOrder order) {
        CustomerOrder savedOrder = orderRepository.save(order);
        RestaurantTable table = savedOrder.getRestaurantTable();
        if ("Dine-In".equalsIgnoreCase(savedOrder.getOrderType()) && table != null) {
            String status = savedOrder.getStatus();
            boolean isCompletedOrPaid = "Completed".equalsIgnoreCase(status) || "Paid".equalsIgnoreCase(status);
            if (isCompletedOrPaid || "Voided".equalsIgnoreCase(status) || "Refunded".equalsIgnoreCase(status)) {
                // Table is released only after successful settlement/payment and no other active orders remain
                List<CustomerOrder> activeOrders = orderRepository.findByCompanyAndRestaurantTableAndStatusIn(
                    savedOrder.getCompany(), table,
                    List.of("Parked", "Active", "Pending", "Running", "Preparing", "Kitchen", "Served", "Ordered")
                );
                boolean hasOtherActive = activeOrders.stream().anyMatch(o -> o.getId() != null && !o.getId().equals(savedOrder.getId()));
                if (!hasOtherActive) {
                    table.setStatus("Free");
                    tableRepository.save(table);
                }
            } else if (!"Cancelled".equalsIgnoreCase(status)) {
                // Table must remain Occupied for any active, parked, or pending order
                table.setStatus("Occupied");
                tableRepository.save(table);
            }
        }
        return savedOrder;
    }
}

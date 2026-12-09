package com.tech.source.repository;
import com.tech.source.model.CustomerOrder;
import com.tech.source.model.Company;
import com.tech.source.model.RestaurantTable;
import org.springframework.data.jpa.repository.JpaRepository;
import java.time.LocalDateTime;
import java.util.List;

public interface CustomerOrderRepository extends JpaRepository<CustomerOrder, Long> {
    List<CustomerOrder> findByCompany(Company company);
    List<CustomerOrder> findByCompanyAndBranchId(Company company, Long branchId);
    List<CustomerOrder> findTop10ByCompanyAndBranchIdOrderByIdDesc(Company company, Long branchId);

    CustomerOrder findTopByCompanyOrderByIdDesc(Company company);
    CustomerOrder findTopByOrderByIdDesc();
    List<CustomerOrder> findTop10ByCompanyOrderByIdDesc(Company company);
    boolean existsByRestaurantTable(RestaurantTable restaurantTable);
    List<CustomerOrder> findByCompanyAndCreatedAtBetween(Company company, LocalDateTime start, LocalDateTime end);
    List<CustomerOrder> findByCompanyAndCreatedAtBetweenOrderByIdDesc(Company company, LocalDateTime start, LocalDateTime end);
    List<CustomerOrder> findByCompanyAndBranchIdAndCreatedAtBetweenOrderByIdDesc(Company company, Long branchId, LocalDateTime start, LocalDateTime end);
    List<CustomerOrder> findByCompanyAndOrderTypeOrderByIdDesc(Company company, String orderType);
    List<CustomerOrder> findByCompanyAndBranchIdAndOrderTypeOrderByIdDesc(Company company, Long branchId, String orderType);
    List<CustomerOrder> findByCompanyAndDeliveryStatusIn(Company company, List<String> deliveryStatuses);
    long countByCompanyAndStatus(Company company, String status);
    long countByCompanyAndStatusIn(Company company, List<String> statuses);
    List<CustomerOrder> findByCompanyAndStatus(Company company, String status);
    List<CustomerOrder> findByCompanyAndStatusIn(Company company, List<String> statuses);

    boolean existsByOrderNumber(String orderNumber);
    CustomerOrder findTopByOrderNumberStartingWithOrderByIdDesc(String prefix);
    CustomerOrder findTopByCompanyAndOrderNumberStartingWithOrderByIdDesc(Company company, String prefix);
    CustomerOrder findTopByCompanyAndOrderNumber(Company company, String orderNumber);
    CustomerOrder findTopByCompanyAndRestaurantTableAndStatusInOrderByIdDesc(Company company, RestaurantTable restaurantTable, List<String> statuses);
    List<CustomerOrder> findByCompanyAndRestaurantTableAndStatusIn(Company company, RestaurantTable restaurantTable, List<String> statuses);
}
package com.tech.source.repository;
import com.tech.source.model.CustomerOrder;
import java.util.List;
import com.tech.source.model.PaymentTransaction;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PaymentTransactionRepository extends JpaRepository<PaymentTransaction, Long> {
    boolean existsByOrderAndStatusNot(CustomerOrder order, String status);
    List<PaymentTransaction> findByOrderAndStatus(CustomerOrder order, String status);
    List<PaymentTransaction> findByOrderInAndStatus(List<CustomerOrder> orders, String status);
}

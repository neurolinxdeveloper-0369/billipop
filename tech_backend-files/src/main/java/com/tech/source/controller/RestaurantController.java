package com.tech.source.controller;

import com.tech.source.model.*;
import com.tech.source.repository.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.ZoneOffset;
import java.util.*;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/restaurant")
public class RestaurantController {

    @Autowired private CustomerOrderRepository orderRepo;
    @Autowired private RestaurantTableRepository tableRepo;
    @Autowired private UserRepository userRepo;
    @Autowired private BranchRepository branchRepo;

    @GetMapping("/dashboard-stats")
    public ResponseEntity<?> getDashboardStats(@RequestHeader(value = "X-Branch-Id", required = false) String branchHeader) {
        String email = SecurityContextHolder.getContext().getAuthentication().getName();
        User user = userRepo.findByEmail(email).orElse(null);
        Company company = user == null ? null : user.getCompany();
        if (company == null && user != null && user.getRole() != null) company = user.getRole().getCompany();
        if (company == null) return ResponseEntity.status(403).body(Map.of("message", "Company not available."));
        Long branchId = user.getBranch() == null ? null : user.getBranch().getId();
        if (branchHeader != null && !branchHeader.isBlank() && !"global".equalsIgnoreCase(branchHeader)) {
            try {
                long requested = Long.parseLong(branchHeader);
                if ((branchId != null && branchId != requested) || branchRepo.findByIdAndCompany(requested, company).isEmpty()) {
                    return ResponseEntity.status(403).body(Map.of("message", "Branch access denied."));
                }
                branchId = requested;
            } catch (NumberFormatException invalidBranch) {
                return ResponseEntity.badRequest().body(Map.of("message", "Invalid branch."));
            }
        }

        List<CustomerOrder> orders = branchId == null ? orderRepo.findByCompany(company) : orderRepo.findByCompanyAndBranchId(company, branchId);
        LocalDate today = LocalDate.now(SalesRules.BUSINESS_ZONE);
        List<CustomerOrder> todayOrders = orders.stream().filter(o -> today.equals(SalesRules.businessDate(o))).toList();
        List<CustomerOrder> paidToday = todayOrders.stream().filter(o -> "PAID".equals(o.getSalesStatus())).toList();

        Map<String, Object> stats = new HashMap<>();
        BigDecimal todayRevenue = SalesRules.total(paidToday);
        stats.put("businessDate", today.toString());
        stats.put("todayRevenue", todayRevenue);
        stats.put("todayOrders", paidToday.size());
        stats.put("avgOrderValue", paidToday.isEmpty() ? BigDecimal.ZERO
                : todayRevenue.divide(BigDecimal.valueOf(paidToday.size()), 2, RoundingMode.HALF_UP));
        stats.put("weeklyRevenue", SalesRules.week(orders, today));
        stats.put("todayUnpaidOrders", todayOrders.stream().filter(o -> "UNPAID".equals(o.getSalesStatus())).count());
        stats.put("todayRefundedOrders", todayOrders.stream().filter(o -> "REFUNDED".equals(o.getSalesStatus())).count());
        stats.put("todayUnavailableOrders", todayOrders.stream().filter(o -> "UNAVAILABLE".equals(o.getSalesStatus())).count());
        for (String type : List.of("Dine-In", "Takeaway", "Delivery")) {
            List<CustomerOrder> subset = paidToday.stream().filter(o -> type.equalsIgnoreCase(o.getOrderType())).toList();
            String suffix = type.replace("-", "");
            stats.put("todayRevenue" + suffix, SalesRules.total(subset));
            stats.put("todayOrders" + suffix, subset.size());
        }

        List<CustomerOrder> openOrders = orders.stream().filter(o -> Set.of("pending", "preparing", "kitchen", "parked", "active", "running", "served", "ordered")
                .contains(SalesRules.normalize(o.getStatus()))).toList();
        stats.put("activeTables", openOrders.stream().map(CustomerOrder::getRestaurantTable).filter(Objects::nonNull)
                .map(RestaurantTable::getId).distinct().count());
        stats.put("totalTables", tableRepo.countByCompany(company));
        stats.put("pendingKots", openOrders.stream().filter(o -> Set.of("pending", "preparing", "kitchen", "parked")
                .contains(SalesRules.normalize(o.getStatus()))).count());
        stats.put("recentOrders", orders.stream().filter(o -> !"parked".equals(SalesRules.normalize(o.getStatus())))
                .sorted(Comparator.comparing(CustomerOrder::getId).reversed()).limit(5).map(this::recentOrder).toList());

        Map<String, Integer> items = new HashMap<>();
        for (CustomerOrder order : orders) {
            if (!"PAID".equals(order.getSalesStatus()) || order.getItems() == null) continue;
            for (OrderItem item : order.getItems()) {
                String name = item.getDishName() != null ? item.getDishName()
                        : (item.getDish() != null ? item.getDish().getName() : "Unknown");
                items.merge(name, item.getQuantity(), Integer::sum);
            }
        }
        stats.put("topSellingItems", items.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed()).limit(5)
                .map(item -> Map.of("name", item.getKey(), "sales", item.getValue())).collect(Collectors.toList()));
        return ResponseEntity.ok(stats);
    }

    private Map<String, Object> recentOrder(CustomerOrder order) {
        Map<String, Object> view = new HashMap<>();
        view.put("id", order.getOrderNumber());
        view.put("orderNumber", order.getOrderNumber());
        view.put("table", order.getRestaurantTable() == null ? order.getOrderType() : order.getRestaurantTable().getTableName());
        view.put("orderType", order.getOrderType());
        view.put("createdAt", order.getSalesAt());
        view.put("time", order.getCreatedAt() == null ? "" : order.getCreatedAt().atOffset(ZoneOffset.UTC)
                .atZoneSameInstant(SalesRules.BUSINESS_ZONE).format(DateTimeFormatter.ofPattern("hh:mm a")));
        view.put("amount", order.getTotalAmount());
        view.put("status", order.getStatus());
        view.put("paymentMethod", order.getPaymentMethod());
        view.put("salesStatus", order.getSalesStatus());
        return view;
    }
}

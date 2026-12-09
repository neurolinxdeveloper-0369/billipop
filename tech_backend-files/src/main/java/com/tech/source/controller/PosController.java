package com.tech.source.controller;

import com.tech.source.model.*;
import com.tech.source.repository.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;
import java.math.BigDecimal;
import java.util.*;
import java.util.stream.Collectors;
import java.time.Year;

@RestController
@RequestMapping("/api/pos")
public class PosController {

    @Autowired private DishCategoryRepository categoryRepo;
    @Autowired private DishRepository dishRepo;
    @Autowired private RestaurantTableRepository tableRepo;
    @Autowired private CustomerOrderRepository orderRepo;
    @Autowired private UserRepository userRepo;
    @Autowired private CompanyRepository companyRepo;
    @Autowired private EmployeeRepository employeeRepo;
    @Autowired private com.tech.source.service.OrderPlacementService orderPlacementService;
    @Autowired(required = false) private com.tech.source.service.InventoryRecipeProductionService recipeProductionService;
    @Autowired(required = false) private com.tech.source.service.DishImageService dishImageService;
    @Autowired private com.tech.source.service.UrbanPiperService urbanPiperService;
    @Autowired private org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;
    

    @Autowired private BranchRepository branchRepo;
    @Autowired private jakarta.servlet.http.HttpServletRequest request;

    private Long getBranchId() {
        String header = request.getHeader("X-Branch-Id");
        if (header != null && !header.isEmpty() && !header.equals("global")) {
            try { return Long.parseLong(header); } catch (Exception e) {}
        }
        return null;
    }

    private Company getUserCompany() {
        String email = SecurityContextHolder.getContext().getAuthentication().getName();
        var userOpt = userRepo.findByEmail(email);
        if (userOpt.isPresent()) {
            User user = userOpt.get();
            if (user.getCompany() != null) {
                return user.getCompany();
            }
            if (user.getRole() != null && user.getRole().getCompany() != null) {
                return user.getRole().getCompany();
            }
        }
        return null;
    }

    @GetMapping("/categories")
    public ResponseEntity<?> getCategories() {
        Company company = getUserCompany();
        if (company == null) return ResponseEntity.status(403).body(java.util.Map.of("message", "Company not found for user: " + SecurityContextHolder.getContext().getAuthentication().getName()));
        return ResponseEntity.ok(categoryRepo.findByCompany(company));
    }

    @GetMapping("/dishes")
    public ResponseEntity<?> getDishes() {
        Company company = getUserCompany();
        if (company == null) return ResponseEntity.status(403).body(java.util.Map.of("message", "Company not found for user: " + SecurityContextHolder.getContext().getAuthentication().getName()));
        return ResponseEntity.ok(dishRepo.findByCompany(company));
    }

    @GetMapping("/tables")
    public ResponseEntity<?> getTables(@RequestParam(required = false) Integer floor) {
        Company company = getUserCompany();
        if (company == null) return ResponseEntity.status(403).body(java.util.Map.of("message", "Company not found for user: " + SecurityContextHolder.getContext().getAuthentication().getName()));
        
        List<RestaurantTable> tables = (floor != null)
            ? tableRepo.findByCompanyAndFloorOrderByPositionAscIdAsc(company, floor)
            : tableRepo.findByCompanyOrderByFloorAscPositionAscIdAsc(company);

        // Authoritative Database Sync: Ensure any table with an active unsettled order is marked Occupied
        List<CustomerOrder> activeOrders = orderRepo.findByCompanyAndStatusIn(
            company, List.of("Parked", "Active", "Pending", "Running", "Preparing", "Kitchen", "Served", "Ordered")
        );
        java.util.Set<Long> occupiedTableIds = new java.util.HashSet<>();
        for (CustomerOrder ao : activeOrders) {
            if (ao.getRestaurantTable() != null && ao.getRestaurantTable().getId() != null) {
                occupiedTableIds.add(ao.getRestaurantTable().getId());
            }
        }

        for (RestaurantTable t : tables) {
            if (occupiedTableIds.contains(t.getId())) {
                if (!"Occupied".equalsIgnoreCase(t.getStatus())) {
                    t.setStatus("Occupied");
                    tableRepo.save(t);
                }
            } else if (!"Reserved".equalsIgnoreCase(t.getStatus()) && "Occupied".equalsIgnoreCase(t.getStatus())) {
                // Table was lingering as Occupied despite having 0 active orders in the database
                t.setStatus("Free");
                tableRepo.save(t);
            }
        }

        return ResponseEntity.ok(tables);
    }

    @PostMapping("/tables/configure")
    @org.springframework.transaction.annotation.Transactional
    public ResponseEntity<?> configureTables(@RequestBody Map<String, Object> payload) {
        Company company = getUserCompany();
        if (company == null) return ResponseEntity.status(403).body(java.util.Map.of("message", "Company not found for user: " + SecurityContextHolder.getContext().getAuthentication().getName()));
        
        if (!payload.containsKey("floor") || !payload.containsKey("tables")) {
            return ResponseEntity.badRequest().body(java.util.Map.of("message", "floor and tables are required"));
        }
        
        Integer floor = Integer.parseInt(payload.get("floor").toString());
        List<Map<String, Object>> tablesData = (List<Map<String, Object>>) payload.get("tables");
        if (tablesData == null) {
            return ResponseEntity.badRequest().body(java.util.Map.of("message", "tables cannot be null"));
        }
        
        List<RestaurantTable> existing = tableRepo.findByCompanyAndFloorOrderByPositionAscIdAsc(company, floor);
        List<RestaurantTable> result = new java.util.ArrayList<>();
        
        for (int i = 0; i < tablesData.size(); i++) {
            Map<String, Object> tData = tablesData.get(i);
            int capacity = Integer.parseInt(tData.getOrDefault("capacity", 4).toString());
            RestaurantTable table;
            if (i < existing.size()) {
                table = existing.get(i);
            } else {
                table = new RestaurantTable();
                table.setCompany(company);
                table.setFloor(floor);
                table.setStatus("Free");
            }
            table.setTableName(tData.containsKey("tableName") ? tData.get("tableName").toString() : "Table " + (i + 1));
            table.setCapacity(capacity);
            table.setPosition(i + 1);
            if (table.getStatus() == null) {
                table.setStatus("Free");
            }
            result.add(tableRepo.save(table));
        }
        
        if (existing.size() > tablesData.size()) {
            for (int i = tablesData.size(); i < existing.size(); i++) {
                RestaurantTable surplus = existing.get(i);
                try {
                    if (orderRepo.existsByRestaurantTable(surplus)) {
                        surplus.setPosition(null);
                        tableRepo.save(surplus);
                    } else {
                        tableRepo.delete(surplus);
                    }
                } catch (Exception e) {
                    // Safe cleanup fallback
                }
            }
        }
        
        return ResponseEntity.ok(result);
    }

    @PutMapping("/tables/{id}/status")
    public ResponseEntity<?> updateTableStatus(@PathVariable Long id, @RequestBody Map<String, Object> payload) {
        Company company = getUserCompany();
        if (company == null) return ResponseEntity.status(403).body(java.util.Map.of("message", "Company not found for user: " + SecurityContextHolder.getContext().getAuthentication().getName()));
        
        return tableRepo.findById(id).map(table -> {
            if (!table.getCompany().getId().equals(company.getId())) {
                return ResponseEntity.status(403).body(java.util.Map.of("message", "Unauthorized"));
            }
            if (payload.containsKey("status") && payload.get("status") != null) {
                String newStatus = payload.get("status").toString().trim();
                if ("Free".equalsIgnoreCase(newStatus) || "Available".equalsIgnoreCase(newStatus)) {
                    List<CustomerOrder> activeOrders = orderRepo.findByCompanyAndRestaurantTableAndStatusIn(
                        company, table, List.of("Parked", "Active", "Pending", "Running", "Preparing", "Kitchen", "Served", "Ordered")
                    );
                    boolean hasUnsettled = activeOrders.stream().anyMatch(o -> {
                        String st = o.getStatus();
                        return st != null && !st.equalsIgnoreCase("Completed") && !st.equalsIgnoreCase("Paid") && !st.equalsIgnoreCase("Cancelled");
                    });
                    if (hasUnsettled) {
                        return ResponseEntity.status(400).body(java.util.Map.of(
                            "error", "Table has unsettled order",
                            "message", "Cannot mark table as Free: Table has an active order that must be settled and paid first."
                        ));
                    }
                }
                table.setStatus(newStatus);
                return ResponseEntity.ok(tableRepo.save(table));
            }
            return ResponseEntity.badRequest().body(java.util.Map.of("message", "status is required"));
        }).orElse(ResponseEntity.notFound().build());
    }

    @PutMapping("/tables/{id}")
    public ResponseEntity<?> updateTable(@PathVariable Long id, @RequestBody Map<String, Object> payload) {
        Company company = getUserCompany();
        if (company == null) return ResponseEntity.status(403).body(java.util.Map.of("message", "Company not found for user: " + SecurityContextHolder.getContext().getAuthentication().getName()));
        
        return tableRepo.findById(id).map(table -> {
            if (!table.getCompany().getId().equals(company.getId())) {
                return ResponseEntity.status(403).body(java.util.Map.of("message", "Unauthorized"));
            }
            if (payload.containsKey("capacity") && payload.get("capacity") != null) {
                table.setCapacity(Integer.parseInt(payload.get("capacity").toString()));
            }
            if (payload.containsKey("tableName") && payload.get("tableName") != null) {
                table.setTableName(payload.get("tableName").toString());
            }
            return ResponseEntity.ok(tableRepo.save(table));
        }).orElse(ResponseEntity.notFound().build());
    }
    
    private synchronized String generateUniqueOrderNumber(Company company) {
        String yearPrefix = String.valueOf(Year.now().getValue()).substring(2);
        int nextSeq = 1;
        try {
            CustomerOrder lastMatching = orderRepo.findTopByOrderNumberStartingWithOrderByIdDesc(yearPrefix);
            if (lastMatching != null && lastMatching.getOrderNumber() != null && lastMatching.getOrderNumber().startsWith(yearPrefix)) {
                String numPart = lastMatching.getOrderNumber().substring(yearPrefix.length());
                StringBuilder digits = new StringBuilder();
                for (char c : numPart.toCharArray()) {
                    if (Character.isDigit(c)) digits.append(c);
                    else break;
                }
                if (digits.length() > 0) {
                    try {
                        nextSeq = Integer.parseInt(digits.toString()) + 1;
                    } catch (Exception ignored) {}
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }

        String candidate = yearPrefix + String.format("%04d", nextSeq);
        int attempts = 0;
        while (orderRepo.existsByOrderNumber(candidate) && attempts < 10000) {
            nextSeq++;
            candidate = yearPrefix + String.format("%04d", nextSeq);
            attempts++;
        }
        if (orderRepo.existsByOrderNumber(candidate)) {
            candidate = yearPrefix + System.currentTimeMillis();
        }
        return candidate;
    }

    @PostMapping("/orders")
    @org.springframework.transaction.annotation.Transactional(rollbackFor = Exception.class)
    public ResponseEntity<?> createOrder(@RequestBody Map<String, Object> payload) {
        try {
            Company company = getUserCompany();
            if (company == null) return ResponseEntity.status(403).body(java.util.Map.of("message", "Company not found for user: " + SecurityContextHolder.getContext().getAuthentication().getName()));
            
            String orderType = (String) payload.getOrDefault("orderType", "Dine-In");
            Long reqTableId = null;
            if (payload.get("tableId") != null && !payload.get("tableId").toString().isEmpty()) {
                try { reqTableId = Long.parseLong(payload.get("tableId").toString()); } catch (Exception ignored) {}
            }

            CustomerOrder order = null;
            // 1. Try to find existing ongoing order by orderNumber if provided
            if (payload.containsKey("orderNumber") && payload.get("orderNumber") != null) {
                String reqOrderNum = payload.get("orderNumber").toString().trim();
                if (!reqOrderNum.isEmpty()) {
                    order = orderRepo.findTopByCompanyAndOrderNumber(company, reqOrderNum);
                }
            }

            // 2. If not found by orderNumber and order is Dine-In, check if table already has an active ongoing session
            if (order == null && "Dine-In".equalsIgnoreCase(orderType) && reqTableId != null) {
                RestaurantTable tbl = tableRepo.findByIdAndCompany(reqTableId, company).orElse(null);
                if (tbl != null) {
                    order = orderRepo.findTopByCompanyAndRestaurantTableAndStatusInOrderByIdDesc(
                        company, tbl, List.of("Parked", "Active", "Pending", "Running", "Preparing", "Kitchen", "Served", "Ordered")
                    );
                }
            }

            boolean isExisting = (order != null);
            if (!isExisting) {
                order = new CustomerOrder();
                order.setCompany(company);
                order.setCreatedAt(java.time.LocalDateTime.now(java.time.ZoneOffset.UTC));
                if (payload.containsKey("orderNumber") && payload.get("orderNumber") != null && !payload.get("orderNumber").toString().trim().isEmpty()) {
                    order.setOrderNumber(payload.get("orderNumber").toString().trim());
                } else {
                    order.setOrderNumber(generateUniqueOrderNumber(company));
                }
            }

            order.setOrderType(orderType);
            order.setTotalAmount(new BigDecimal(payload.getOrDefault("totalAmount", "0").toString()));
            if (payload.containsKey("paymentMethod") && payload.get("paymentMethod") != null) {
                order.setPaymentMethod(payload.get("paymentMethod").toString());
            }
            order.setTaxApplied(new BigDecimal(payload.getOrDefault("taxApplied", "0").toString()));
            order.setDiscountApplied(new BigDecimal(payload.getOrDefault("discountApplied", "0").toString()));
            
            if (payload.containsKey("status") && payload.get("status") != null) {
                String newStatus = payload.get("status").toString();
                if ("Completed".equalsIgnoreCase(newStatus) || "Paid".equalsIgnoreCase(newStatus)) {
                    if (order.getPaymentMethod() == null || order.getPaymentMethod().trim().isEmpty()) {
                        return ResponseEntity.badRequest().body(java.util.Map.of("message", "Payment method is required to settle and complete an order."));
                    }
                    if (order.getCompletedAt() == null) {
                        order.setCompletedAt(java.time.LocalDateTime.now(java.time.ZoneOffset.UTC));
                    }
                }
                order.setStatus(newStatus);
            } else if (!isExisting) {
                order.setStatus("Pending");
            }
            if (payload.containsKey("kitchenStatus") && payload.get("kitchenStatus") != null) {
                order.setKitchenStatus(payload.get("kitchenStatus").toString());
            } else if (!isExisting) {
                order.setKitchenStatus("Pending");
            }
            if (payload.containsKey("notes") && payload.get("notes") != null) {
                order.setNotes(payload.get("notes").toString());
            }

            Long branchId = getBranchId();
            if (branchId == null && payload.get("branchId") != null) {
                try { branchId = Long.parseLong(payload.get("branchId").toString()); } catch (Exception e) {}
            }
            if (branchId != null) {
                Branch branch = branchRepo.findById(branchId).orElse(null);
                if (branch == null || branch.getCompany() == null || !branch.getCompany().getId().equals(company.getId())) {
                    return ResponseEntity.status(403).body(Map.of("message", "Cross-company branch access denied."));
                }
                order.setBranch(branch);
            }

            if ("Dine-In".equalsIgnoreCase(orderType) && reqTableId != null) {
                RestaurantTable table = tableRepo.findByIdAndCompany(reqTableId, company).orElse(null);
                if (table == null) {
                    return ResponseEntity.badRequest().body(Map.of("message", "Selected table was not found for this restaurant. Refresh the table list and try again."));
                }
                order.setRestaurantTable(table);
            } else if ("Delivery".equalsIgnoreCase(orderType)) {
                String custName = payload.get("customerName") != null ? payload.get("customerName").toString().trim() : "";
                if (custName.isEmpty()) {
                    return ResponseEntity.badRequest().body(java.util.Map.of("message", "Customer name is required for delivery orders."));
                }
                order.setCustomerName(custName);

                String custPhone = payload.get("customerPhone") != null ? payload.get("customerPhone").toString().trim() : "";
                if (custPhone.isEmpty()) {
                    return ResponseEntity.badRequest().body(java.util.Map.of("message", "Customer contact number is required for delivery orders."));
                }
                order.setCustomerPhone(custPhone);

                String delivAddr = payload.get("deliveryAddress") != null ? payload.get("deliveryAddress").toString().trim() : "";
                if (delivAddr.isEmpty()) {
                    return ResponseEntity.badRequest().body(java.util.Map.of("message", "Delivery address is required for delivery orders."));
                }
                order.setDeliveryAddress(delivAddr);

                if (payload.containsKey("deliveryArea") && payload.get("deliveryArea") != null) {
                    order.setDeliveryArea(payload.get("deliveryArea").toString().trim());
                }
                if (payload.containsKey("deliveryCity") && payload.get("deliveryCity") != null) {
                    order.setDeliveryCity(payload.get("deliveryCity").toString().trim());
                }
                if (payload.containsKey("deliveryPostalCode") && payload.get("deliveryPostalCode") != null) {
                    order.setDeliveryPostalCode(payload.get("deliveryPostalCode").toString().trim());
                }
                if (payload.containsKey("deliveryInstructions") && payload.get("deliveryInstructions") != null) {
                    order.setDeliveryInstructions(payload.get("deliveryInstructions").toString().trim());
                }

                String delivStatus = payload.getOrDefault("deliveryStatus", "Order Placed").toString().trim();
                order.setDeliveryStatus(delivStatus);

                int prepMins = 20;
                if (payload.containsKey("estimatedPrepMinutes") && payload.get("estimatedPrepMinutes") != null) {
                    try { prepMins = Integer.parseInt(payload.get("estimatedPrepMinutes").toString()); } catch (Exception ignored) {}
                }
                order.setEstimatedPrepMinutes(prepMins);
                java.time.LocalDateTime readyTime = java.time.LocalDateTime.now().plusMinutes(prepMins);
                order.setExpectedReadyTime(readyTime);

                int delivMins = 30;
                if (payload.containsKey("estimatedDeliveryMinutes") && payload.get("estimatedDeliveryMinutes") != null) {
                    try { delivMins = Integer.parseInt(payload.get("estimatedDeliveryMinutes").toString()); } catch (Exception ignored) {}
                }
                order.setEstimatedDeliveryMinutes(delivMins);
                order.setExpectedDeliveryTime(readyTime.plusMinutes(delivMins));

                if (payload.containsKey("deliveryStaffId") && payload.get("deliveryStaffId") != null && !payload.get("deliveryStaffId").toString().isEmpty()) {
                    try {
                        Long staffId = Long.parseLong(payload.get("deliveryStaffId").toString());
                        var empOpt = employeeRepo.findByIdAndCompany(staffId, company);
                        if (empOpt.isPresent()) {
                            Employee emp = empOpt.get();
                            order.setDeliveryStaffId(emp.getId());
                            order.setDeliveryStaffName(emp.getName());
                            order.setDeliveryStaffPhone(emp.getPhone());
                            order.setDeliveryAssignedBy(SecurityContextHolder.getContext().getAuthentication().getName());
                            order.setDeliveryAssignedAt(java.time.LocalDateTime.now());
                        }
                    } catch (Exception ignored) {}
                }
            }

            if (payload.containsKey("items") && payload.get("items") instanceof List) {
                List<Map<String, Object>> itemsList = (List<Map<String, Object>>) payload.get("items");
                List<OrderItem> currentItems = order.getItems() != null ? order.getItems() : new java.util.ArrayList<>();
                for (Map<String, Object> itemData : itemsList) {
                    if (itemData.get("dishId") != null) {
                        try {
                            Long dishId = Long.parseLong(itemData.get("dishId").toString());
                            int qty = itemData.containsKey("quantity") ? Integer.parseInt(itemData.get("quantity").toString()) : 1;
                            
                            OrderItem existingItem = currentItems.stream()
                                .filter(it -> it.getDish() != null && it.getDish().getId().equals(dishId))
                                .findFirst().orElse(null);

                            if (existingItem != null) {
                                existingItem.setQuantity(qty);
                                if (itemData.containsKey("notes") && itemData.get("notes") != null) {
                                    existingItem.setNotes(itemData.get("notes").toString());
                                }
                            } else {
                                Dish dish = dishRepo.findById(dishId).orElse(null);
                                if (dish != null && dish.getCompany() != null && dish.getCompany().getId().equals(company.getId())) {
                                    OrderItem item = new OrderItem();
                                    item.setOrder(order);
                                    item.setDish(dish);
                                    item.setDishName(dish.getName());
                                    item.setQuantity(qty);
                                    item.setPrice(dish.getPrice() != null ? dish.getPrice() : BigDecimal.ZERO);
                                    if (itemData.containsKey("notes") && itemData.get("notes") != null) {
                                        item.setNotes(itemData.get("notes").toString());
                                    }
                                    currentItems.add(item);
                                }
                            }
                        } catch (Exception e) {
                            e.printStackTrace();
                        }
                    }
                }
                order.setItems(currentItems);
            }
            
            // Persist order & manage table status transactionally inside orderPlacementService
            order = orderPlacementService.saveOrder(order);
            syncInventoryForOrderLifecycle(order, "POS order update");

            return ResponseEntity.ok(order);
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.status(500).body(java.util.Map.of(
                "message", "Failed to place order: " + (e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName()),
                "error", e.getClass().getName()
            ));
        }
    }

    @GetMapping("/orders/all")
    public ResponseEntity<?> getAllOrders() {
        Company company = getUserCompany();
        if (company == null) return ResponseEntity.status(403).body(java.util.Map.of("message", "Company not found for user"));
        Long companyId = company.getId();

        Long branchId = getBranchId();
        List<CustomerOrder> list;
        if (branchId != null) {
            list = new java.util.ArrayList<>(orderRepo.findByCompanyAndBranchId(company, branchId));
        } else {
            list = new java.util.ArrayList<>(orderRepo.findByCompany(company));
        }
        list.removeIf(o -> {
            if (o == null) return true;
            if (o.getStatus() != null && o.getStatus().trim().equalsIgnoreCase("Parked")) return true;
            String num = o.getOrderNumber() != null ? o.getOrderNumber().replace("#", "").trim() : "";
            if (num.matches("26000[1-9]") || (num.contains("26000") && num.length() <= 10)) return true;
            if (o.getCreatedAt() != null && o.getCreatedAt().toString().startsWith("2026-11-23")) return true;
            return false;
        });
        list.sort((a, b) -> Long.compare(b.getId() != null ? b.getId() : 0L, a.getId() != null ? a.getId() : 0L));
        return ResponseEntity.ok(list);
    }

    @DeleteMapping("/orders/all")
    @PostMapping("/orders/clear-all")
    @org.springframework.transaction.annotation.Transactional
    public ResponseEntity<?> clearAllOrders() {
        Company company = getUserCompany();
        if (company == null) return ResponseEntity.status(403).body(java.util.Map.of("message", "Company not found for user"));
        Long companyId = company.getId();
        Long branchId = getBranchId();

        try {
            if (branchId != null) {
                jdbcTemplate.update("UPDATE restaurant_tables SET status = 'Available' WHERE company_id = ? AND branch_id = ?", companyId, branchId);
                jdbcTemplate.update("DELETE FROM payment_transactions WHERE order_id IN (SELECT id FROM customer_orders WHERE company_id = ? AND branch_id = ?)", companyId, branchId);
                jdbcTemplate.update("DELETE FROM order_items WHERE order_id IN (SELECT id FROM customer_orders WHERE company_id = ? AND branch_id = ?)", companyId, branchId);
                int deleted = jdbcTemplate.update("DELETE FROM customer_orders WHERE company_id = ? AND branch_id = ?", companyId, branchId);
                return ResponseEntity.ok(java.util.Map.of("message", "All order history successfully cleared", "deletedCount", deleted));
            } else {
                jdbcTemplate.update("UPDATE restaurant_tables SET status = 'Available' WHERE company_id = ?", companyId);
                jdbcTemplate.update("DELETE FROM payment_transactions WHERE order_id IN (SELECT id FROM customer_orders WHERE company_id = ?)", companyId);
                jdbcTemplate.update("DELETE FROM order_items WHERE order_id IN (SELECT id FROM customer_orders WHERE company_id = ?)", companyId);
                int deleted = jdbcTemplate.update("DELETE FROM customer_orders WHERE company_id = ?", companyId);
                return ResponseEntity.ok(java.util.Map.of("message", "All order history successfully cleared", "deletedCount", deleted));
            }
        } catch (Exception e) {
            return ResponseEntity.status(500).body(java.util.Map.of("message", "Failed to clear order history: " + e.getMessage()));
        }
    }

    @DeleteMapping("/orders/{idOrNumber}")
    @org.springframework.transaction.annotation.Transactional
    public ResponseEntity<?> deleteOrder(@PathVariable String idOrNumber) {
        Company company = getUserCompany();
        if (company == null) return ResponseEntity.status(403).body(Map.of("message", "Company not found"));
        Long companyId = company.getId();

        String cleanNumber = idOrNumber.startsWith("#") ? idOrNumber.substring(1).trim() : idOrNumber.trim();
        List<Long> orderIds = jdbcTemplate.queryForList(
                "SELECT id FROM customer_orders WHERE company_id = ? AND (order_number = ? OR CAST(id AS TEXT) = ?)",
                Long.class,
                companyId, cleanNumber, cleanNumber
        );

        if (orderIds.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("message", "Order not found"));
        }

        String idList = orderIds.stream().map(String::valueOf).collect(Collectors.joining(","));
        jdbcTemplate.update("DELETE FROM payment_transactions WHERE order_id IN (" + idList + ")");
        jdbcTemplate.update("DELETE FROM order_items WHERE order_id IN (" + idList + ")");
        jdbcTemplate.update("UPDATE restaurant_tables SET status = 'Available' WHERE id IN (SELECT restaurant_table_id FROM customer_orders WHERE id IN (" + idList + ") AND restaurant_table_id IS NOT NULL)");
        int deleted = jdbcTemplate.update("DELETE FROM customer_orders WHERE id IN (" + idList + ")");

        return ResponseEntity.ok(Map.of("success", true, "message", "Order and invoice deleted successfully", "deletedCount", deleted));
    }

    @PostMapping("/orders/delete-multiple")
    @org.springframework.transaction.annotation.Transactional
    public ResponseEntity<?> deleteMultipleOrders(@RequestBody Map<String, Object> payload) {
        Company company = getUserCompany();
        if (company == null) return ResponseEntity.status(403).body(Map.of("message", "Company not found"));
        Long companyId = company.getId();

        List<?> orderNumbers = (List<?>) payload.getOrDefault("orderNumbers", payload.get("orderIds"));
        if (orderNumbers == null || orderNumbers.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("message", "orderNumbers list is required"));
        }

        List<Long> orderIds = new ArrayList<>();
        for (Object it : orderNumbers) {
            String str = it.toString().trim();
            if (str.startsWith("#")) str = str.substring(1).trim();
            List<Long> ids = jdbcTemplate.queryForList(
                    "SELECT id FROM customer_orders WHERE company_id = ? AND (order_number = ? OR CAST(id AS TEXT) = ?)",
                    Long.class,
                    companyId, str, str
            );
            orderIds.addAll(ids);
        }

        if (orderIds.isEmpty()) {
            return ResponseEntity.ok(Map.of("message", "No matching orders found", "deletedCount", 0));
        }

        Set<Long> uniqueIds = new HashSet<>(orderIds);
        String idList = uniqueIds.stream().map(String::valueOf).collect(Collectors.joining(","));

        jdbcTemplate.update("DELETE FROM payment_transactions WHERE order_id IN (" + idList + ")");
        jdbcTemplate.update("DELETE FROM order_items WHERE order_id IN (" + idList + ")");
        jdbcTemplate.update("UPDATE restaurant_tables SET status = 'Available' WHERE id IN (SELECT restaurant_table_id FROM customer_orders WHERE id IN (" + idList + ") AND restaurant_table_id IS NOT NULL)");
        int deleted = jdbcTemplate.update("DELETE FROM customer_orders WHERE id IN (" + idList + ")");

        return ResponseEntity.ok(Map.of("success", true, "deletedCount", deleted));
    }

    @PutMapping("/orders/{id}/kitchen-status")
    public ResponseEntity<?> updateKitchenStatus(@PathVariable Long id, @RequestBody Map<String, Object> payload) {
        Company company = getUserCompany();
        if (company == null) return ResponseEntity.status(403).body(Map.of("message", "Company not found"));
        return orderRepo.findById(id).map(order -> {
            if (!order.getCompany().getId().equals(company.getId())) return ResponseEntity.status(403).body(Map.of("message", "Unauthorized"));
            if (payload.containsKey("kitchenStatus") && payload.get("kitchenStatus") != null) {
                String kStatus = payload.get("kitchenStatus").toString();
                order.setKitchenStatus(kStatus);
                urbanPiperService.notifyKitchenStatusChange(order, kStatus);
                if ("Completed".equalsIgnoreCase(kStatus) && "Pending".equalsIgnoreCase(order.getStatus())) {
                    order.setStatus("Completed");
                }
                if ("Delivery".equalsIgnoreCase(order.getOrderType())) {
                    if ("Preparing".equalsIgnoreCase(kStatus) && ("Order Placed".equalsIgnoreCase(order.getDeliveryStatus()) || order.getDeliveryStatus() == null)) {
                        order.setDeliveryStatus("Preparing");
                    } else if ("Ready".equalsIgnoreCase(kStatus) && !"Out for Delivery".equalsIgnoreCase(order.getDeliveryStatus()) && !"Delivered".equalsIgnoreCase(order.getDeliveryStatus())) {
                        order.setDeliveryStatus("Ready for Dispatch");
                    }
                }
            }
            if (payload.containsKey("status") && payload.get("status") != null) {
                String newStatus = payload.get("status").toString();
                order.setStatus(newStatus);
            }
            if (payload.containsKey("notes") && payload.get("notes") != null) {
                order.setNotes(payload.get("notes").toString());
            }
            CustomerOrder saved = orderRepo.save(order);
            syncInventoryForOrderLifecycle(saved, "Kitchen status update");
            return ResponseEntity.ok(saved);
        }).orElse(ResponseEntity.notFound().build());
    }

    @PutMapping("/orders/{id}/status")
    public ResponseEntity<?> updateOrderStatus(@PathVariable Long id, @RequestBody Map<String, Object> payload) {
        Company company = getUserCompany();
        if (company == null) return ResponseEntity.status(403).body(Map.of("message", "Company not found"));
        return orderRepo.findById(id).map(order -> {
            if (!order.getCompany().getId().equals(company.getId())) return ResponseEntity.status(403).body(Map.of("message", "Unauthorized"));
            if (payload.containsKey("status") && payload.get("status") != null) {
                String newStatus = payload.get("status").toString();
                order.setStatus(newStatus);
                if ("Completed".equalsIgnoreCase(newStatus) && order.getCompletedAt() == null) {
                    order.setCompletedAt(java.time.LocalDateTime.now(java.time.ZoneOffset.UTC));
                }
            }
            if (payload.containsKey("paymentMethod") && payload.get("paymentMethod") != null) {
                order.setPaymentMethod(payload.get("paymentMethod").toString());
            }
            if (payload.containsKey("totalAmount") && payload.get("totalAmount") != null) {
                try { order.setTotalAmount(new java.math.BigDecimal(payload.get("totalAmount").toString())); } catch (Exception e) {}
            }
            if (payload.containsKey("taxApplied") && payload.get("taxApplied") != null) {
                try { order.setTaxApplied(new java.math.BigDecimal(payload.get("taxApplied").toString())); } catch (Exception e) {}
            }
            if (payload.containsKey("discountApplied") && payload.get("discountApplied") != null) {
                try { order.setDiscountApplied(new java.math.BigDecimal(payload.get("discountApplied").toString())); } catch (Exception e) {}
            }
            CustomerOrder saved = orderRepo.save(order);
            syncInventoryForOrderLifecycle(saved, "Order status updated to " + saved.getStatus());
            return ResponseEntity.ok(saved);
        }).orElse(ResponseEntity.notFound().build());
    }

    @PostMapping("/orders/{id}/refund")
    @org.springframework.transaction.annotation.Transactional
    public ResponseEntity<?> refundOrder(@PathVariable Long id, @RequestBody(required = false) Map<String, Object> payload) {
        Company company = getUserCompany();
        if (company == null) return ResponseEntity.status(403).body(Map.of("message", "Company not found"));
        return orderRepo.findById(id).map(order -> {
            if (!order.getCompany().getId().equals(company.getId())) {
                return ResponseEntity.status(403).body(Map.of("message", "Unauthorized"));
            }
            if ("Refunded".equalsIgnoreCase(order.getStatus())) {
                return ResponseEntity.ok(order);
            }
            String reason = payload != null && payload.get("reason") != null
                    ? payload.get("reason").toString().trim()
                    : "POS Order Refund";
            order.setStatus("Refunded");
            if (order.getNotes() == null || order.getNotes().isBlank()) {
                order.setNotes("Refunded: " + reason);
            }
            CustomerOrder saved = orderRepo.save(order);
            syncInventoryForOrderLifecycle(saved, reason);
            return ResponseEntity.ok(saved);
        }).orElse(ResponseEntity.notFound().build());
    }

    private void syncInventoryForOrderLifecycle(CustomerOrder order, String reason) {
        if (recipeProductionService == null || order == null) return;
        String actor = SecurityContextHolder.getContext().getAuthentication() != null
                ? SecurityContextHolder.getContext().getAuthentication().getName()
                : "pos";
        String st = order.getStatus();
        if ("Completed".equalsIgnoreCase(st) || "Paid".equalsIgnoreCase(st)) {
            boolean before = Boolean.TRUE.equals(order.getInventoryDeducted());
            recipeProductionService.deductForSoldOrder(order, actor);
            if (!before && Boolean.TRUE.equals(order.getInventoryDeducted())) {
                orderRepo.save(order);
            }
        } else if ("Cancelled".equalsIgnoreCase(st) || "Voided".equalsIgnoreCase(st) || "Refunded".equalsIgnoreCase(st)) {
            boolean before = Boolean.TRUE.equals(order.getInventoryRestored());
            recipeProductionService.restoreForCancelledOrRefundedOrder(order, reason, actor);
            if (!before && Boolean.TRUE.equals(order.getInventoryRestored())) {
                orderRepo.save(order);
            }
        }
    }

    @GetMapping("/orders/deliveries")
    public ResponseEntity<?> getDeliveryOrders() {
        Company company = getUserCompany();
        if (company == null) return ResponseEntity.status(403).body(java.util.Map.of("message", "Company not found for user"));
        Long branchId = getBranchId();
        if (branchId != null) {
            return ResponseEntity.ok(orderRepo.findByCompanyAndBranchIdAndOrderTypeOrderByIdDesc(company, branchId, "Delivery"));
        }
        return ResponseEntity.ok(orderRepo.findByCompanyAndOrderTypeOrderByIdDesc(company, "Delivery"));
    }

    @PutMapping("/orders/{id}/delivery-assign")
    public ResponseEntity<?> assignDeliveryPerson(@PathVariable Long id, @RequestBody Map<String, Object> payload) {
        Company company = getUserCompany();
        if (company == null) return ResponseEntity.status(403).body(java.util.Map.of("message", "Company not found for user"));

        return orderRepo.findById(id).map(order -> {
            if (!order.getCompany().getId().equals(company.getId())) {
                return ResponseEntity.status(403).body(java.util.Map.of("message", "Unauthorized"));
            }
            if (!"Delivery".equalsIgnoreCase(order.getOrderType())) {
                return ResponseEntity.badRequest().body(java.util.Map.of("message", "Order is not a Delivery order"));
            }
            if ("Cancelled".equalsIgnoreCase(order.getDeliveryStatus()) || "Delivered".equalsIgnoreCase(order.getDeliveryStatus())) {
                return ResponseEntity.badRequest().body(java.util.Map.of("message", "Cannot reassign staff for " + order.getDeliveryStatus() + " orders."));
            }

            if (!payload.containsKey("staffId") || payload.get("staffId") == null || payload.get("staffId").toString().isEmpty()) {
                order.setDeliveryStaffId(null);
                order.setDeliveryStaffName(null);
                order.setDeliveryStaffPhone(null);
                order.setDeliveryAssignedBy(null);
                order.setDeliveryAssignedAt(null);
            } else {
                try {
                    Long staffId = Long.parseLong(payload.get("staffId").toString());
                    var empOpt = employeeRepo.findByIdAndCompany(staffId, company);
                    if (empOpt.isEmpty()) {
                        return ResponseEntity.badRequest().body(java.util.Map.of("message", "Staff member not found or does not belong to company"));
                    }
                    Employee emp = empOpt.get();
                    order.setDeliveryStaffId(emp.getId());
                    order.setDeliveryStaffName(emp.getName());
                    order.setDeliveryStaffPhone(emp.getPhone());
                    order.setDeliveryAssignedBy(SecurityContextHolder.getContext().getAuthentication().getName());
                    order.setDeliveryAssignedAt(java.time.LocalDateTime.now());
                } catch (Exception e) {
                    return ResponseEntity.badRequest().body(java.util.Map.of("message", "Invalid staff ID"));
                }
            }
            CustomerOrder saved = orderRepo.save(order);
            return ResponseEntity.ok(saved);
        }).orElse(ResponseEntity.notFound().build());
    }

    @PutMapping("/orders/{id}/delivery-status")
    public ResponseEntity<?> updateDeliveryStatus(@PathVariable Long id, @RequestBody Map<String, Object> payload) {
        Company company = getUserCompany();
        if (company == null) return ResponseEntity.status(403).body(java.util.Map.of("message", "Company not found for user"));

        return orderRepo.findById(id).map(order -> {
            if (!order.getCompany().getId().equals(company.getId())) {
                return ResponseEntity.status(403).body(java.util.Map.of("message", "Unauthorized"));
            }
            if (!"Delivery".equalsIgnoreCase(order.getOrderType())) {
                return ResponseEntity.badRequest().body(java.util.Map.of("message", "Order is not a Delivery order"));
            }
            if (!payload.containsKey("deliveryStatus") || payload.get("deliveryStatus") == null) {
                return ResponseEntity.badRequest().body(java.util.Map.of("message", "deliveryStatus is required"));
            }

            String newStatus = payload.get("deliveryStatus").toString().trim();
            String currentStatus = order.getDeliveryStatus() != null ? order.getDeliveryStatus() : "Order Placed";

            if ("Delivered".equalsIgnoreCase(currentStatus) && !"Delivered".equalsIgnoreCase(newStatus)) {
                return ResponseEntity.badRequest().body(java.util.Map.of("message", "Cannot modify status of an already delivered order."));
            }
            if ("Cancelled".equalsIgnoreCase(currentStatus) && !"Cancelled".equalsIgnoreCase(newStatus)) {
                return ResponseEntity.badRequest().body(java.util.Map.of("message", "Cannot modify status of a cancelled order."));
            }

            switch (newStatus) {
                case "Order Placed":
                    order.setDeliveryStatus("Order Placed");
                    order.setKitchenStatus("Pending");
                    break;
                case "Preparing":
                    order.setDeliveryStatus("Preparing");
                    order.setKitchenStatus("Preparing");
                    break;
                case "Ready for Dispatch":
                    order.setDeliveryStatus("Ready for Dispatch");
                    order.setKitchenStatus("Ready");
                    break;
                case "Out for Delivery":
                    if (payload.containsKey("staffId") && payload.get("staffId") != null && !payload.get("staffId").toString().isEmpty()) {
                        try {
                            Long staffId = Long.parseLong(payload.get("staffId").toString());
                            employeeRepo.findByIdAndCompany(staffId, company).ifPresent(emp -> {
                                order.setDeliveryStaffId(emp.getId());
                                order.setDeliveryStaffName(emp.getName());
                                order.setDeliveryStaffPhone(emp.getPhone());
                                order.setDeliveryAssignedBy(SecurityContextHolder.getContext().getAuthentication().getName());
                                order.setDeliveryAssignedAt(java.time.LocalDateTime.now());
                            });
                        } catch (Exception ignored) {}
                    }
                    order.setDeliveryStatus("Out for Delivery");
                    order.setKitchenStatus("Completed");
                    if (order.getDispatchedAt() == null) {
                        order.setDispatchedAt(java.time.LocalDateTime.now());
                    }
                    break;
                case "Delivered":
                    order.setDeliveryStatus("Delivered");
                    order.setKitchenStatus("Completed");
                    order.setStatus("Completed");
                    if (order.getDeliveredAt() == null) {
                        order.setDeliveredAt(java.time.LocalDateTime.now());
                    }
                    break;
                case "Cancelled":
                    order.setDeliveryStatus("Cancelled");
                    order.setStatus("Cancelled");
                    break;
                default:
                    return ResponseEntity.badRequest().body(java.util.Map.of("message", "Invalid delivery status: " + newStatus));
            }

            CustomerOrder saved = orderRepo.save(order);
            syncInventoryForOrderLifecycle(saved, "Delivery status updated to " + saved.getStatus());
            return ResponseEntity.ok(saved);
        }).orElse(ResponseEntity.notFound().build());
    }

    @PutMapping("/orders/{id}/delivery-estimates")
    public ResponseEntity<?> updateDeliveryEstimates(@PathVariable Long id, @RequestBody Map<String, Object> payload) {
        Company company = getUserCompany();
        if (company == null) return ResponseEntity.status(403).body(java.util.Map.of("message", "Company not found for user"));

        return orderRepo.findById(id).map(order -> {
            if (!order.getCompany().getId().equals(company.getId())) {
                return ResponseEntity.status(403).body(java.util.Map.of("message", "Unauthorized"));
            }
            if (!"Delivery".equalsIgnoreCase(order.getOrderType())) {
                return ResponseEntity.badRequest().body(java.util.Map.of("message", "Order is not a Delivery order"));
            }

            if (payload.containsKey("estimatedPrepMinutes") && payload.get("estimatedPrepMinutes") != null) {
                try {
                    int prepMins = Integer.parseInt(payload.get("estimatedPrepMinutes").toString());
                    order.setEstimatedPrepMinutes(prepMins);
                    java.time.LocalDateTime base = order.getCreatedAt() != null ? order.getCreatedAt() : java.time.LocalDateTime.now();
                    order.setExpectedReadyTime(base.plusMinutes(prepMins));
                } catch (Exception ignored) {}
            }
            if (payload.containsKey("estimatedDeliveryMinutes") && payload.get("estimatedDeliveryMinutes") != null) {
                try {
                    int delivMins = Integer.parseInt(payload.get("estimatedDeliveryMinutes").toString());
                    order.setEstimatedDeliveryMinutes(delivMins);
                    java.time.LocalDateTime readyBase = order.getExpectedReadyTime() != null ? order.getExpectedReadyTime() : java.time.LocalDateTime.now();
                    order.setExpectedDeliveryTime(readyBase.plusMinutes(delivMins));
                } catch (Exception ignored) {}
            }
            if (payload.containsKey("expectedReadyTime") && payload.get("expectedReadyTime") != null) {
                try {
                    order.setExpectedReadyTime(java.time.LocalDateTime.parse(payload.get("expectedReadyTime").toString()));
                } catch (Exception ignored) {}
            }
            if (payload.containsKey("expectedDeliveryTime") && payload.get("expectedDeliveryTime") != null) {
                try {
                    order.setExpectedDeliveryTime(java.time.LocalDateTime.parse(payload.get("expectedDeliveryTime").toString()));
                } catch (Exception ignored) {}
            }

            return ResponseEntity.ok(orderRepo.save(order));
        }).orElse(ResponseEntity.notFound().build());
    }

    @GetMapping("/orders/recent")
    public ResponseEntity<?> getRecentOrders() {
        Company company = getUserCompany();
        if (company == null) return ResponseEntity.status(403).body(java.util.Map.of("message", "Company not found for user: " + SecurityContextHolder.getContext().getAuthentication().getName()));
        Long branchId = getBranchId();

        java.time.ZoneId istZone = java.time.ZoneId.of("Asia/Kolkata");
        java.time.LocalDate todayIST = java.time.LocalDate.now(istZone);
        java.time.LocalDateTime startOfToday = todayIST.atStartOfDay(istZone).withZoneSameInstant(java.time.ZoneOffset.UTC).toLocalDateTime();
        java.time.LocalDateTime endOfToday = todayIST.plusDays(1).atStartOfDay(istZone).withZoneSameInstant(java.time.ZoneOffset.UTC).toLocalDateTime();

        List<CustomerOrder> orders;
        if (branchId != null) {
            orders = orderRepo.findByCompanyAndBranchIdAndCreatedAtBetweenOrderByIdDesc(company, branchId, startOfToday, endOfToday);
        } else {
            orders = orderRepo.findByCompanyAndCreatedAtBetweenOrderByIdDesc(company, startOfToday, endOfToday);
        }
        // Parked orders are strictly excluded from Recent Orders
        return ResponseEntity.ok(orders.stream().filter(o -> !"Parked".equalsIgnoreCase(o.getStatus())).toList());
    }

    @GetMapping("/orders/active-tables")
    public ResponseEntity<?> getActiveTableOrders() {
        Company company = getUserCompany();
        if (company == null) return ResponseEntity.status(403).body(java.util.Map.of("message", "Company not found for user: " + SecurityContextHolder.getContext().getAuthentication().getName()));
        List<CustomerOrder> activeOrders = orderRepo.findByCompanyAndStatusIn(
            company, List.of("Parked", "Active", "Pending", "Running", "Preparing", "Kitchen", "Served", "Ordered")
        );
        for (CustomerOrder ao : activeOrders) {
            if (ao.getRestaurantTable() != null) {
                RestaurantTable tbl = ao.getRestaurantTable();
                if (!"Occupied".equalsIgnoreCase(tbl.getStatus())) {
                    tbl.setStatus("Occupied");
                    tableRepo.save(tbl);
                }
            }
        }
        return ResponseEntity.ok(activeOrders);
    }

    @DeleteMapping("/orders/active-tables/{tableId}")
    @PostMapping("/orders/active-tables/{tableId}/clear")
    public ResponseEntity<?> clearActiveTableSession(@PathVariable Long tableId) {
        Company company = getUserCompany();
        if (company == null) return ResponseEntity.status(403).body(java.util.Map.of("message", "Unauthorized"));
        try {
            // Guard: refuse releasing table if it has active unsettled orders
            RestaurantTable table = tableRepo.findByIdAndCompany(tableId, company).orElse(null);
            if (table != null) {
                List<CustomerOrder> activeOrders = orderRepo.findByCompanyAndRestaurantTableAndStatusIn(
                    company, table, List.of("Parked", "Active", "Pending", "Running", "Preparing", "Kitchen", "Served", "Ordered")
                );
                boolean hasUnsettled = activeOrders.stream().anyMatch(o -> {
                    String st = o.getStatus();
                    return st != null && !st.equalsIgnoreCase("Completed") && !st.equalsIgnoreCase("Paid") && !st.equalsIgnoreCase("Cancelled");
                });
                if (hasUnsettled) {
                    return ResponseEntity.status(400).body(java.util.Map.of(
                        "error", "Table has unsettled order",
                        "message", "Cannot release table without bill settlement and payment. Please settle and complete payment first."
                    ));
                }
            }
            jdbcTemplate.update(
                "UPDATE restaurant_tables SET status = 'Free' WHERE company_id = ? AND id = ?",
                company.getId(), tableId
            );
            return ResponseEntity.ok(java.util.Map.of("message", "Table session cleared and table marked Free"));
        } catch (Exception e) {
            return ResponseEntity.status(500).body(java.util.Map.of("message", "Failed to clear table: " + e.getMessage()));
        }
    }

    @PostMapping("/categories")
    public ResponseEntity<?> createCategory(@RequestBody Map<String, Object> payload) {
        Company company = getUserCompany();
        if (company == null) return ResponseEntity.status(403).body(java.util.Map.of("message", "Company not found for user: " + SecurityContextHolder.getContext().getAuthentication().getName()));
        DishCategory cat = new DishCategory();
        cat.setName((String) payload.get("name"));
        cat.setCompany(company);
        return ResponseEntity.ok(categoryRepo.save(cat));
    }

    @PostMapping("/dishes")
    public ResponseEntity<?> createDish(@RequestBody Map<String, Object> payload) {
        Company company = getUserCompany();
        if (company == null) return ResponseEntity.status(403).body(java.util.Map.of("message", "Company not found for user: " + SecurityContextHolder.getContext().getAuthentication().getName()));
        Dish dish = new Dish();
        dish.setName((String) payload.get("name"));
        if (payload.get("price") == null || payload.get("price").toString().isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("message", "Selling price is required"));
        }
        BigDecimal price;
        try {
            price = new BigDecimal(payload.get("price").toString().trim());
        } catch (NumberFormatException ex) {
            return ResponseEntity.badRequest().body(Map.of("message", "Invalid selling price"));
        }
        if (price.compareTo(BigDecimal.ZERO) < 0) {
            return ResponseEntity.badRequest().body(Map.of("message", "Selling price cannot be negative"));
        }
        dish.setPrice(price);
        if (payload.containsKey("categoryId") && payload.get("categoryId") != null) {
            try {
                Long catId = Long.parseLong(payload.get("categoryId").toString());
                dish.setCategory(categoryRepo.findById(catId).orElse(null));
            } catch (Exception e) {}
        }
        dish.setCompany(company);

        String actor = SecurityContextHolder.getContext().getAuthentication() != null
                ? SecurityContextHolder.getContext().getAuthentication().getName() : "system";
        String inlineImage = payload.get("imageBase64") != null ? String.valueOf(payload.get("imageBase64")).trim() : "";
        if (payload.containsKey("isTodaysSpecial")) dish.setIsTodaysSpecial((Boolean) payload.get("isTodaysSpecial"));
        if (payload.containsKey("discountPercentage")) dish.setDiscountPercentage(new BigDecimal(payload.get("discountPercentage").toString()));
        if (inlineImage.isEmpty()) {
            dish.setImageUrl(null);
            dish.setImageBase64(null);
            dish.setImageSource("NONE");
            dish.setImageVerificationStatus("MISSING");
        } else if (inlineImage.startsWith("data:image/")) {
            dish.setImageBase64(inlineImage);
            dish.setImageSource("OWNER_UPLOADED");
            dish.setImageVerificationStatus("VERIFIED");
        }

        Dish saved = dishRepo.save(dish);
        try {
            if (dishImageService != null) {
                if (inlineImage.startsWith("data:image/")) {
                    dishImageService.syncInlineDataUrlForDish(company, saved, inlineImage, actor);
                    saved = dishRepo.findById(saved.getId()).orElse(saved);
                } else if (payload.get("confirmedImage") instanceof Map<?, ?> cm) {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> confirmedMap = (Map<String, Object>) cm;
                    dishImageService.assignConfirmedExternalImage(company, saved.getId(), confirmedMap, actor);
                    saved = dishRepo.findById(saved.getId()).orElse(saved);
                }
            }
        } catch (IllegalArgumentException | IllegalStateException | SecurityException ex) {
            return ResponseEntity.badRequest().body(Map.of("message", ex.getMessage()));
        }
        return ResponseEntity.ok(saved);
    }

    @PutMapping("/dishes/{id}/availability")
    public ResponseEntity<?> toggleDishAvailability(@PathVariable Long id, @RequestBody Map<String, Object> payload) {
        Company company = getUserCompany();
        return dishRepo.findById(id).map(dish -> {
            if (company != null && dish.getCompany() != null && !dish.getCompany().getId().equals(company.getId())) {
                return ResponseEntity.status(403).body(Map.of("message", "Unauthorized"));
            }
            dish.setIsAvailable((Boolean) payload.get("isAvailable"));
            return ResponseEntity.ok(dishRepo.save(dish));
        }).orElse(ResponseEntity.notFound().build());
    }

    @PutMapping("/categories/{id}")
    public ResponseEntity<?> updateCategory(@PathVariable Long id, @RequestBody Map<String, Object> payload) {
        Company company = getUserCompany();
        return categoryRepo.findById(id).map(cat -> {
            if (!cat.getCompany().getId().equals(company.getId())) return ResponseEntity.status(403).body(Map.of("message", "Unauthorized"));
            if (payload.containsKey("name")) cat.setName((String) payload.get("name"));
            return ResponseEntity.ok(categoryRepo.save(cat));
        }).orElse(ResponseEntity.notFound().build());
    }

    @DeleteMapping("/categories/{id}")
    public ResponseEntity<?> deleteCategory(@PathVariable Long id) {
        Company company = getUserCompany();
        return categoryRepo.findById(id).map(cat -> {
            if (!cat.getCompany().getId().equals(company.getId())) return ResponseEntity.status(403).body(Map.of("message", "Unauthorized"));
            categoryRepo.delete(cat);
            return ResponseEntity.ok(Map.of("message", "Deleted"));
        }).orElse(ResponseEntity.notFound().build());
    }

    @PutMapping("/dishes/{id}")
    public ResponseEntity<?> updateDish(@PathVariable Long id, @RequestBody Map<String, Object> payload) {
        Company company = getUserCompany();
        return dishRepo.findById(id).map(dish -> {
            if (!dish.getCompany().getId().equals(company.getId())) return ResponseEntity.status(403).body(Map.of("message", "Unauthorized"));
            if (payload.containsKey("name")) dish.setName((String) payload.get("name"));
            if (payload.containsKey("price")) {
                if (payload.get("price") == null || payload.get("price").toString().isBlank()) {
                    return ResponseEntity.badRequest().body(Map.of("message", "Selling price cannot be empty"));
                }
                try {
                    BigDecimal newPrice = new BigDecimal(payload.get("price").toString().trim());
                    if (newPrice.compareTo(BigDecimal.ZERO) < 0) {
                        return ResponseEntity.badRequest().body(Map.of("message", "Selling price cannot be negative"));
                    }
                    dish.setPrice(newPrice);
                } catch (NumberFormatException ex) {
                    return ResponseEntity.badRequest().body(Map.of("message", "Invalid selling price"));
                }
            }
            if (payload.containsKey("categoryId") && payload.get("categoryId") != null) {
                try {
                    Long catId = Long.parseLong(payload.get("categoryId").toString());
                    dish.setCategory(categoryRepo.findById(catId).orElse(null));
                } catch (Exception e) {}
            }
            if (payload.containsKey("isTodaysSpecial")) dish.setIsTodaysSpecial((Boolean) payload.get("isTodaysSpecial"));
            if (payload.containsKey("discountPercentage")) dish.setDiscountPercentage(new BigDecimal(payload.get("discountPercentage").toString()));
            String actor = SecurityContextHolder.getContext().getAuthentication() != null
                    ? SecurityContextHolder.getContext().getAuthentication().getName() : "system";
            String inlineImage = payload.containsKey("imageBase64") && payload.get("imageBase64") != null
                    ? String.valueOf(payload.get("imageBase64")).trim() : null;
            if (payload.containsKey("imageBase64") && (inlineImage == null || inlineImage.isEmpty())) {
                if (dishImageService != null) {
                    dishImageService.removeDishImage(company, dish.getId(), actor);
                    return ResponseEntity.ok(dishRepo.findById(dish.getId()).orElse(dish));
                }
                dish.setImageBase64(null);
                dish.setImageUrl(null);
                dish.setImageSource("NONE");
                dish.setImageVerificationStatus("MISSING");
            } else if (inlineImage != null && inlineImage.startsWith("data:image/")) {
                dish.setImageBase64(inlineImage);
            }
            Dish saved = dishRepo.save(dish);
            try {
                if (dishImageService != null) {
                    if (inlineImage != null && inlineImage.startsWith("data:image/")) {
                        dishImageService.syncInlineDataUrlForDish(company, saved, inlineImage, actor);
                        saved = dishRepo.findById(saved.getId()).orElse(saved);
                    } else if (payload.get("confirmedImage") instanceof Map<?, ?> cm) {
                        @SuppressWarnings("unchecked")
                        Map<String, Object> confirmedMap = (Map<String, Object>) cm;
                        dishImageService.assignConfirmedExternalImage(company, saved.getId(), confirmedMap, actor);
                        saved = dishRepo.findById(saved.getId()).orElse(saved);
                    }
                }
            } catch (IllegalArgumentException | IllegalStateException | SecurityException ex) {
                return ResponseEntity.badRequest().body(Map.of("message", ex.getMessage()));
            }
            return ResponseEntity.ok(saved);
        }).orElse(ResponseEntity.notFound().build());
    }

    @DeleteMapping("/dishes/{id}")
    public ResponseEntity<?> deleteDish(@PathVariable Long id) {
        Company company = getUserCompany();
        return dishRepo.findById(id).map(dish -> {
            if (!dish.getCompany().getId().equals(company.getId())) return ResponseEntity.status(403).body(Map.of("message", "Unauthorized"));
            dishRepo.delete(dish);
            return ResponseEntity.ok(Map.of("message", "Deleted"));
        }).orElse(ResponseEntity.notFound().build());
    }
}

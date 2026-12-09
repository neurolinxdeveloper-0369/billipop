package com.tech.source.controller;

import com.tech.source.model.*;
import com.tech.source.repository.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;
import java.math.BigDecimal;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.tech.source.service.PosOrderAmounts;
import java.security.MessageDigest;
import java.util.*;

@RestController
@RequestMapping("/api/pos")
public class PosController {

    @Autowired private DishCategoryRepository categoryRepo;
    @Autowired private DishRepository dishRepo;
    @Autowired private RestaurantTableRepository tableRepo;
    @Autowired private CustomerOrderRepository orderRepo;
    @Autowired private UserRepository userRepo;
    @Autowired private CompanyRepository companyRepo;
    @Autowired private RestaurantSettingsRepository settingsRepo;
    @Autowired private PaymentTransactionRepository paymentRepo;
    @Autowired private InvAuditLogRepository invoiceAuditRepo;
    @Autowired private RegisterShiftRepository registerShifts;

    private static final List<String> OPEN_ORDER_STATUSES =
            List.of("Parked", "Active", "Pending", "Running", "Preparing", "Kitchen", "Served", "Ordered");
    private static final ObjectMapper POS_REQUEST_MAPPER = new ObjectMapper()
            .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS);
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

        // Derive occupancy for legacy rows without mutating a table during a read.
        return ResponseEntity.ok(tables.stream().map(table -> {
            Map<String, Object> view = new LinkedHashMap<>();
            view.put("id", table.getId());
            view.put("tableName", table.getTableName());
            view.put("capacity", table.getCapacity());
            view.put("floor", table.getFloor());
            view.put("position", table.getPosition());
            String status = occupiedTableIds.contains(table.getId()) ? "Occupied"
                    : ("Occupied".equalsIgnoreCase(table.getStatus()) ? "Free" : table.getStatus());
            view.put("status", status);
            return view;
        }).toList());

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
    @org.springframework.transaction.annotation.Transactional
    public ResponseEntity<?> updateTableStatus(@PathVariable Long id, @RequestBody Map<String, Object> payload) {
        Company company = getUserCompany();
        if (company == null) return ResponseEntity.status(403).body(java.util.Map.of("message", "Company not found for user: " + SecurityContextHolder.getContext().getAuthentication().getName()));
        
        companyRepo.lockForPosWrite(company.getId());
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
    
    @PostMapping("/orders")
    @org.springframework.transaction.annotation.Transactional(rollbackFor = Exception.class)
    public ResponseEntity<?> createOrder(@RequestBody Map<String, Object> payload) {
        try {
            Company company = getUserCompany();
            if (company == null) return ResponseEntity.status(403).body(java.util.Map.of("message", "Company not found for user: " + SecurityContextHolder.getContext().getAuthentication().getName()));
            
            companyRepo.lockForPosWrite(company.getId());
            String orderType = String.valueOf(payload.getOrDefault("orderType", "Dine-In"));
            String requestedStatus = String.valueOf(payload.getOrDefault("status", "Parked"));
            String register = RegisterShift.normalizeCode(Objects.toString(payload.get("registerCode"), null));
            boolean settling = "Completed".equalsIgnoreCase(requestedStatus) || "Paid".equalsIgnoreCase(requestedStatus);
            if (!settling && !"Parked".equalsIgnoreCase(requestedStatus) && !"Pending".equalsIgnoreCase(requestedStatus)) {
                return ResponseEntity.badRequest().body(Map.of("message", "POS orders must be parked or settled."));
            }

            RestaurantTable table = null;
            if ("Dine-In".equalsIgnoreCase(orderType)) {
                Long tableId = Long.parseLong(String.valueOf(payload.get("tableId")));
                table = tableRepo.findByIdAndCompany(tableId, company).orElse(null);
                if (table == null) {
                    return ResponseEntity.badRequest().body(Map.of("message", "Selected table is not available for this restaurant."));
                }
            }

            String orderNumber = Objects.toString(payload.get("orderNumber"), "").trim();
            if (orderNumber.isEmpty() || orderNumber.length() > 80) {
                return ResponseEntity.badRequest().body(Map.of("message", "A stable order number is required to save or retry a POS bill."));
            }
            Long branchId = getBranchId();
            Branch assignedBranch = userRepo.findByEmail(SecurityContextHolder.getContext().getAuthentication().getName())
                    .map(User::getBranch).orElse(null);
            if (assignedBranch != null) {
                if (branchId != null && !branchId.equals(assignedBranch.getId())) {
                    return ResponseEntity.status(403).body(Map.of("message", "Branch access denied."));
                }
                branchId = assignedBranch.getId();
            }
            if (branchId == null && payload.get("branchId") != null) {
                branchId = Long.parseLong(payload.get("branchId").toString());
            }
            Branch branch = branchId == null ? null : branchRepo.findById(branchId).orElse(null);
            if (branchId != null && (branch == null || branch.getCompany() == null
                    || !branch.getCompany().getId().equals(company.getId()))) {
                return ResponseEntity.status(403).body(Map.of("message", "Cross-company branch access denied."));
            }

            String requestHash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(POS_REQUEST_MAPPER.writeValueAsBytes(payload)));
            CustomerOrder order = orderRepo.findTopByCompanyAndOrderNumber(company, orderNumber);
            if (order != null) {
                Long existingBranch = order.getBranch() == null ? null : order.getBranch().getId();
                if (branchId != null && existingBranch != null && !branchId.equals(existingBranch)
                        || !Objects.equals(table == null ? null : table.getId(),
                                order.getRestaurantTable() == null ? null : order.getRestaurantTable().getId())
                        || !orderType.equalsIgnoreCase(order.getOrderType())) {
                    return ResponseEntity.status(409).body(Map.of("message", "This order belongs to another table, branch, or order type."));
                }
                if (requestHash.equals(order.getPosRequestHash()) && ("Completed".equals(order.getStatus()) || OPEN_ORDER_STATUSES.contains(order.getStatus()))) {
                    return ResponseEntity.ok(posOrderResponse(order));
                }
                if (!OPEN_ORDER_STATUSES.contains(order.getStatus())) {
                    return ResponseEntity.status(409).body(Map.of("message", "This bill is already closed. Refresh the order before continuing."));
                }
            } else if (table != null) {
                CustomerOrder active = orderRepo.findTopByCompanyAndRestaurantTableAndStatusInOrderByIdDesc(
                        company, table, OPEN_ORDER_STATUSES);
                if (active != null) {
                    return ResponseEntity.status(409).body(Map.of("message", "This table already has an open bill. Reopen the bill to continue."));
                }
            }

            if (settling && registerShifts.existsByCompanyIdAndBranchIdAndRegisterCodeAndBusinessDateAndClosedAtIsNotNull(
                    company.getId(), branchId == null ? 0L : branchId, register, java.time.LocalDate.now(SalesRules.BUSINESS_ZONE))) {
                return ResponseEntity.status(409).body(Map.of("message", "This register is closed for today."));
            }
            if (order == null) {
                order = new CustomerOrder();
                order.setCompany(company);
                order.setOrderNumber(orderNumber);
                order.setCreatedAt(java.time.LocalDateTime.now(java.time.ZoneOffset.UTC));
            }
            order.setOrderType(orderType);
            order.setRegisterCode(register);
            order.setStatus(settling ? "Completed" : ("Parked".equalsIgnoreCase(requestedStatus) ? "Parked" : "Pending"));
            order.setRestaurantTable(table);
            if (branch != null) order.setBranch(branch);
            if (payload.get("notes") != null) order.setNotes(payload.get("notes").toString());
            if ("Delivery".equalsIgnoreCase(orderType)) {
                String custName = payload.get("customerName") != null ? payload.get("customerName").toString().trim() : "";
                if (custName.isEmpty()) {
                    throw new IllegalArgumentException("Customer name is required for delivery orders.");
                }
                order.setCustomerName(custName);

                String custPhone = payload.get("customerPhone") != null ? payload.get("customerPhone").toString().trim() : "";
                if (custPhone.isEmpty()) {
                    throw new IllegalArgumentException("Customer contact number is required for delivery orders.");
                }
                order.setCustomerPhone(custPhone);

                String delivAddr = payload.get("deliveryAddress") != null ? payload.get("deliveryAddress").toString().trim() : "";
                if (delivAddr.isEmpty()) {
                    throw new IllegalArgumentException("Delivery address is required for delivery orders.");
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

            List<OrderItem> items = PosOrderAmounts.buildItems(payload, company, order, dishRepo);
            RestaurantSettings settings = settingsRepo.findByCompany(company).orElseGet(RestaurantSettings::new);
            PosOrderAmounts.calculate(order, items, settings);
            if (settling && payload.get("expectedTotal") != null
                    && PosOrderAmounts.money(new BigDecimal(payload.get("expectedTotal").toString())).compareTo(order.getTotalAmount()) != 0) {
                markPosRollback();
                return ResponseEntity.status(409).body(Map.of("message", "The current bill total is ₹" + order.getTotalAmount()
                        + ". Refresh menu prices and tax settings before collecting payment."));
            }

            List<PaymentTransaction> tenders = settling ? PosOrderAmounts.manualTenders(order, payload) : List.of();
            if (settling) order.setCompletedAt(java.time.LocalDateTime.now(java.time.ZoneOffset.UTC));
            if (order.getItems() != null && !order.getItems().isEmpty()
                    && !kitchenItems(order.getItems()).equals(kitchenItems(items))) {
                order.reviseKitchenTicket();
            }
            if (order.getItems() == null) {
                order.setItems(items);
            } else {
                order.getItems().clear();
                order.getItems().addAll(items);
            }
            order.setPosRequestHash(requestHash);
            order = orderPlacementService.saveOrder(order);
            if (!tenders.isEmpty()) paymentRepo.saveAll(tenders);
            syncInventoryForOrderLifecycle(order, "POS settlement");
            return ResponseEntity.ok(posOrderResponse(order));
        } catch (IllegalArgumentException ex) {
            markPosRollback();
            return ResponseEntity.badRequest().body(Map.of("message", ex.getMessage()));
        } catch (Exception ex) {
            markPosRollback();
            return ResponseEntity.internalServerError().body(Map.of("message", "Could not save the bill. Retry the same order."));
        }
    }

    private void markPosRollback() {
        if (org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()) {
            org.springframework.transaction.interceptor.TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
        }
    }

    private Map<String, Object> posOrderResponse(CustomerOrder order) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("id", order.getId());
        response.put("orderNumber", order.getOrderNumber());
        response.put("status", order.getStatus());
        response.put("createdAt", order.getCreatedAt());
        response.put("completedAt", order.getCompletedAt());
        response.put("totalAmount", order.getTotalAmount());
        response.put("discountApplied", order.getDiscountApplied());
        response.put("taxApplied", order.getTaxApplied());
        response.put("cgstApplied", order.getCgstApplied());
        response.put("sgstApplied", order.getSgstApplied());
        response.put("paymentMethod", order.getPaymentMethod());
        response.put("salesStatus", order.getSalesStatus());
        response.put("salesAt", order.getSalesAt());
        response.put("tableStatus", order.getRestaurantTable() == null ? null : order.getRestaurantTable().getStatus());
        response.put("items", (order.getItems() == null ? List.<OrderItem>of() : order.getItems()).stream().map(item -> Map.of(
                "dishName", item.getDishName(), "quantity", item.getQuantity(), "price", item.getPrice())).toList());
        return response;
    }

    @GetMapping("/orders/all")
    public ResponseEntity<?> getAllOrders() {
        Company company = getUserCompany();
        if (company == null) return ResponseEntity.status(403).body(java.util.Map.of("message", "Company not found for user"));
        Long branchId = getBranchId();
        Branch assignedBranch = userRepo.findByEmail(SecurityContextHolder.getContext().getAuthentication().getName())
                .map(User::getBranch).orElse(null);
        if (assignedBranch != null) {
            if (branchId != null && !branchId.equals(assignedBranch.getId())) {
                return ResponseEntity.status(403).body(Map.of("message", "Branch access denied."));
            }
            branchId = assignedBranch.getId();
        }
        if (branchId != null && branchRepo.findByIdAndCompany(branchId, company).isEmpty()) {
            return ResponseEntity.status(403).body(Map.of("message", "Branch access denied."));
        }
        List<CustomerOrder> list;
        if (branchId != null) {
            list = new java.util.ArrayList<>(orderRepo.findByCompanyAndBranchId(company, branchId));
        } else {
            list = new java.util.ArrayList<>(orderRepo.findByCompany(company));
        }
        list.sort((a, b) -> Long.compare(b.getId() != null ? b.getId() : 0L, a.getId() != null ? a.getId() : 0L));
        return ResponseEntity.ok(list);
    }

    @DeleteMapping({"/orders/all", "/orders/{idOrNumber}"})
    public ResponseEntity<?> invoiceDeletionDisabled() {
        return ResponseEntity.status(405).body(Map.of("message", "Invoices are retained. Use the authorized void or refund action."));
    }

    @PostMapping({"/orders/clear-all", "/orders/delete-multiple"})
    public ResponseEntity<?> bulkInvoiceDeletionDisabled() {
        return invoiceDeletionDisabled();
    }

    private List<List<Object>> kitchenItems(List<OrderItem> items) {
        return items.stream().map(item -> List.<Object>of(
                item.getDish() == null ? Objects.toString(item.getDishName(), "") : item.getDish().getId(),
                item.getQuantity(), Objects.toString(item.getNotes(), ""))).toList();
    }

    @PutMapping("/orders/{id}/kitchen-status")
    @org.springframework.transaction.annotation.Transactional
    public ResponseEntity<?> updateKitchenStatus(@PathVariable Long id, @RequestBody Map<String, Object> payload) {
        Company company = getUserCompany();
        if (company == null) return ResponseEntity.status(403).body(Map.of("message", "Company not found"));
        Long branchId = getBranchId();
        User user = userRepo.findByEmail(SecurityContextHolder.getContext().getAuthentication().getName()).orElse(null);
        Long assignedBranch = user == null || user.getBranch() == null ? null : user.getBranch().getId();
        companyRepo.lockForPosWrite(company.getId());
        return orderRepo.findById(id).map(order -> {
            if (!order.getCompany().getId().equals(company.getId())) return ResponseEntity.status(403).body(Map.of("message", "Unauthorized"));
            Long orderBranch = order.getBranch() == null ? null : order.getBranch().getId();
            if ((assignedBranch != null && !assignedBranch.equals(orderBranch))
                    || (branchId != null && !branchId.equals(orderBranch))) {
                return ResponseEntity.status(403).body(Map.of("message", "This ticket belongs to another branch."));
            }
            if (Set.of("VOIDED", "REFUNDED", "PARKED").contains(Objects.toString(order.getStatus(), "").toUpperCase(Locale.ROOT))
                    || "Cancelled".equalsIgnoreCase(order.getStatus())) {
                return ResponseEntity.status(409).body(Map.of("message", "This ticket is no longer active."));
            }
            String expected = Objects.toString(payload.get("expectedRevision"), "");
            if (payload.containsKey("expectedRevision") && !Long.toString(order.getKitchenRevision()).equals(expected)) {
                if (Long.toString(order.getKitchenRevision() - 1).equals(expected)
                        && Objects.equals(order.getKitchenStatus(), payload.get("kitchenStatus")) && !payload.containsKey("notes")) {
                    return ResponseEntity.ok(order);
                }
                return ResponseEntity.status(409).body(Map.of("message", "This ticket changed. Refresh before updating it."));
            }
            if (payload.containsKey("kitchenStatus") && payload.get("kitchenStatus") != null) {
                String kStatus = payload.get("kitchenStatus").toString();
                if (!Set.of("Pending", "Preparing", "Ready", "Completed").contains(kStatus)) {
                    return ResponseEntity.badRequest().body(Map.of("message", "Invalid kitchen status."));
                }
                boolean changed = !kStatus.equals(order.getKitchenStatus());
                order.setKitchenStatus(kStatus);
                if (changed) urbanPiperService.notifyKitchenStatusChange(order, kStatus);
                if ("Delivery".equalsIgnoreCase(order.getOrderType())) {
                    if ("Preparing".equalsIgnoreCase(kStatus) && ("Order Placed".equalsIgnoreCase(order.getDeliveryStatus()) || order.getDeliveryStatus() == null)) {
                        order.setDeliveryStatus("Preparing");
                    } else if ("Ready".equalsIgnoreCase(kStatus) && !"Out for Delivery".equalsIgnoreCase(order.getDeliveryStatus()) && !"Delivered".equalsIgnoreCase(order.getDeliveryStatus())) {
                        order.setDeliveryStatus("Ready for Dispatch");
                    }
                }
            }
            if (payload.containsKey("notes") && payload.get("notes") != null) {
                order.setNotes(payload.get("notes").toString());
            }
            CustomerOrder saved = orderRepo.save(order);

            return ResponseEntity.ok(saved);
        }).orElse(ResponseEntity.notFound().build());
    }

    @PutMapping("/orders/{id}/status")
    @org.springframework.transaction.annotation.Transactional
    public ResponseEntity<?> updateOrderStatus(@PathVariable Long id, @RequestBody Map<String, Object> payload) {
        Company company = getUserCompany();
        if (company == null) return ResponseEntity.status(403).body(Map.of("message", "Company not found"));
        companyRepo.lockForPosWrite(company.getId());
        return orderRepo.findById(id).map(order -> {
            if (!order.getCompany().getId().equals(company.getId())) return ResponseEntity.status(403).body(Map.of("message", "Unauthorized"));
            String status = Objects.toString(payload.get("status"), order.getStatus());
            if (!OPEN_ORDER_STATUSES.contains(order.getStatus()) || !OPEN_ORDER_STATUSES.contains(status)
                    || payload.keySet().stream().anyMatch(Set.of("paymentMethod", "totalAmount", "taxApplied", "discountApplied")::contains)) {
                return ResponseEntity.status(409).body(Map.of("message", "Use settlement, void, or refund to change the bill."));
            }
            order.setStatus(status);
            return ResponseEntity.ok(orderRepo.save(order));
        }).orElse(ResponseEntity.notFound().build());
    }

    @PostMapping("/orders/{id}/refund")
    @org.springframework.transaction.annotation.Transactional
    public ResponseEntity<?> refundOrder(@PathVariable Long id, @RequestBody Map<String, Object> payload) {
        return adjustInvoice(id, payload, "Refunded");
    }

    @PostMapping("/orders/{id}/void")
    @org.springframework.transaction.annotation.Transactional
    public ResponseEntity<?> voidOrder(@PathVariable Long id, @RequestBody Map<String, Object> payload) {
        return adjustInvoice(id, payload, "Voided");
    }

    private ResponseEntity<?> adjustInvoice(Long id, Map<String, Object> payload, String targetStatus) {
        Company company = getUserCompany();
        if (company == null) return ResponseEntity.status(403).body(Map.of("message", "Company not found"));
        String actor = SecurityContextHolder.getContext().getAuthentication().getName();
        String role = userRepo.findByEmail(actor).map(User::getRole).map(Role::getName).orElse("");
        if (!Set.of("company admin", "owner", "manager", "restaurant manager").contains(role.toLowerCase(Locale.ROOT))) {
            return ResponseEntity.status(403).body(Map.of("message", "Only a company administrator, owner, or manager can adjust invoices."));
        }
        String reason = Objects.toString(payload.get("reason"), "").trim();
        if (reason.isEmpty() || reason.length() > 500) {
            return ResponseEntity.badRequest().body(Map.of("message", "Enter a reason of 1 to 500 characters."));
        }

        companyRepo.lockForPosWrite(company.getId());
        CustomerOrder order = orderRepo.findById(id).orElse(null);
        Long branchId = getBranchId();
        if (order == null || !company.getId().equals(order.getCompany().getId())
                || (branchId != null && (order.getBranch() == null || !branchId.equals(order.getBranch().getId())))) {
            return ResponseEntity.notFound().build();
        }
        String before = order.getStatus();
        if (targetStatus.equalsIgnoreCase(before)) return ResponseEntity.ok(posOrderResponse(order));
        boolean refund = "Refunded".equals(targetStatus);
        boolean paid = "Completed".equalsIgnoreCase(before) || "Paid".equalsIgnoreCase(before);
        if (refund ? !paid : !OPEN_ORDER_STATUSES.contains(before)) {
            return ResponseEntity.status(409).body(Map.of("message", "Only a settled bill can be refunded and only an open bill can be voided."));
        }
        if (refund && (!"POS".equalsIgnoreCase(order.getOrderSource())
                || !isManualPaymentLabel(order.getPaymentMethod())
                || paymentRepo.existsByOrderAndStatusNot(order, PaymentTransaction.RECORDED_MANUALLY))) {
            return ResponseEntity.status(409).body(Map.of("message", "This payment must be refunded through its original payment channel."));
        }

        order.setStatus(targetStatus);
        orderPlacementService.saveOrder(order);
        if (refund) recordManualRefund(order);
        syncInventoryForOrderLifecycle(order, reason);

        InvAuditLog audit = new InvAuditLog();
        audit.setCompany(company);
        audit.setBranch(order.getBranch());
        audit.setModule("BILLING");
        audit.setAction(refund ? "MANUAL_REFUND_RECORDED" : "INVOICE_VOIDED");
        audit.setEntityType("CustomerOrder");
        audit.setEntityId(order.getId());
        audit.setActor(actor);
        audit.setActorRole(role);
        audit.setSummary(reason);
        audit.setBeforeState(before);
        audit.setAfterState(targetStatus + (refund ? " ₹" + order.getTotalAmount() : ""));
        invoiceAuditRepo.save(audit);
        return ResponseEntity.ok(posOrderResponse(order));
    }

    private boolean isManualPaymentLabel(String method) {
        return method != null && (Set.of("Cash", "UPI", "Card").contains(method) || method.startsWith("Split ("));
    }

    private void recordManualRefund(CustomerOrder order) {
        List<PaymentTransaction> payments = paymentRepo.findByOrderAndStatus(order, PaymentTransaction.RECORDED_MANUALLY);
        if (payments.isEmpty()) {
            saveManualRefund(order, "MANUAL", order.getTotalAmount());
        } else {
            for (PaymentTransaction payment : payments) {
                saveManualRefund(order, payment.getGateway(), payment.getAmount());
            }
        }
    }

    private void saveManualRefund(CustomerOrder order, String method, BigDecimal amount) {
        PaymentTransaction refund = new PaymentTransaction();
        refund.setOrder(order);
        refund.setGateway(method);
        refund.setAmount(amount.negate());
        refund.setStatus(PaymentTransaction.MANUAL_REFUND_RECORDED);
        paymentRepo.save(refund);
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

                    if (order.getDeliveredAt() == null) {
                        order.setDeliveredAt(java.time.LocalDateTime.now());
                    }
                    break;
                case "Cancelled":
                    order.setDeliveryStatus("Cancelled");

                    break;
                default:
                    return ResponseEntity.badRequest().body(java.util.Map.of("message", "Invalid delivery status: " + newStatus));
            }

            CustomerOrder saved = orderRepo.save(order);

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
        return ResponseEntity.ok(activeOrders);
    }

    @DeleteMapping("/orders/active-tables/{tableId}")
    @org.springframework.transaction.annotation.Transactional
    public ResponseEntity<?> clearActiveTableSession(@PathVariable Long tableId) {
        Company company = getUserCompany();
        if (company == null) return ResponseEntity.status(403).body(java.util.Map.of("message", "Unauthorized"));
        companyRepo.lockForPosWrite(company.getId());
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

    @PostMapping("/orders/active-tables/{tableId}/clear")
    @org.springframework.transaction.annotation.Transactional
    public ResponseEntity<?> clearActiveTableSessionFromPost(@PathVariable Long tableId) {
        return clearActiveTableSession(tableId);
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

package com.tech.source.controller;

import com.tech.source.model.*;
import com.tech.source.repository.*;
import com.tech.source.service.DishImageService;
import com.tech.source.service.OrderPlacementService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.Year;
import java.util.*;
import java.util.concurrent.TimeUnit;

@RestController
@CrossOrigin(origins = "*", allowedHeaders = "*")
public class PublicMenuController {

    @Autowired private CompanyRepository companyRepo;
    @Autowired private DishCategoryRepository categoryRepo;
    @Autowired private DishRepository dishRepo;
    @Autowired private RestaurantTableRepository tableRepo;
    @Autowired private CustomerOrderRepository orderRepo;
    @Autowired private OrderPlacementService orderPlacementService;
    @Autowired(required = false) private DishImageService dishImageService;

    private Company findCompanyBySlug(String slug) {
        if (slug == null || slug.trim().isEmpty()) {
            return companyRepo.findAll().stream().findFirst().orElse(null);
        }
        String cleanSlug = slug.trim().toLowerCase();
        
        // 1. Match by websiteUrl ending with slug
        Optional<Company> found = companyRepo.findByWebsiteUrlEndingWith(cleanSlug);
        if (found.isPresent()) return found.get();

        // 2. Match by websiteUrl containing slug
        for (Company c : companyRepo.findAll()) {
            if (c.getWebsiteUrl() != null && c.getWebsiteUrl().toLowerCase().contains(cleanSlug)) {
                return c;
            }
            if (c.getName() != null && c.getName().toLowerCase().replaceAll("\\s+", "").contains(cleanSlug.replaceAll("\\s+", ""))) {
                return c;
            }
        }
        return companyRepo.findAll().stream().findFirst().orElse(null);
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

    @GetMapping("/api/public/dish-images/{dishId}")
    public ResponseEntity<byte[]> getPublicDishImage(@PathVariable Long dishId) {
        if (dishImageService == null) {
            return ResponseEntity.notFound().build();
        }
        return dishImageService.resolvePublicImageBinary(dishId)
                .map(bin -> ResponseEntity.ok()
                        .contentType(MediaType.parseMediaType(bin.contentType()))
                        .cacheControl(CacheControl.maxAge(1, TimeUnit.DAYS).cachePublic())
                        .eTag("\"" + bin.checksum() + "\"")
                        .header(HttpHeaders.CONTENT_DISPOSITION, "inline")
                        .body(bin.bytes()))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping({"/api/public/menu/{slug}", "/api/auth/client/{slug}/menu", "/api/public/menu"})
    public ResponseEntity<?> getPublicMenu(@PathVariable(required = false) String slug) {
        Company company = findCompanyBySlug(slug);
        if (company == null) {
            return ResponseEntity.notFound().build();
        }

        List<DishCategory> categories = categoryRepo.findByCompany(company);
        List<Dish> dishes = dishRepo.findByCompany(company);
        List<RestaurantTable> tables = tableRepo.findByCompanyOrderByFloorAscPositionAscIdAsc(company);

        List<Map<String, Object>> mappedDishes = new ArrayList<>();
        for (Dish d : dishes) {
            if (Boolean.FALSE.equals(d.getIsAvailable())) continue;
            Map<String, Object> map = new HashMap<>();
            String effectiveImg = DishImageService.resolveEffectiveDisplayUrl(d);
            map.put("id", d.getId());
            map.put("name", d.getName());
            map.put("description", d.getDescription());
            map.put("price", d.getPrice());
            map.put("imageUrl", effectiveImg);
            map.put("imageBase64", effectiveImg);
            map.put("imageSource", d.getImageSource());
            map.put("imageVerificationStatus", d.getImageVerificationStatus());
            map.put("isTodaysSpecial", d.getIsTodaysSpecial());
            map.put("stockLevel", d.getStockLevel());
            if (d.getCategory() != null) {
                map.put("category", Map.of("id", d.getCategory().getId(), "name", d.getCategory().getName()));
                map.put("categoryName", d.getCategory().getName());
            } else {
                map.put("categoryName", "General");
            }
            mappedDishes.add(map);
        }

        List<Map<String, Object>> mappedTables = new ArrayList<>();
        for (RestaurantTable t : tables) {
            mappedTables.add(Map.of(
                "id", t.getId(),
                "tableName", t.getTableName(),
                "capacity", t.getCapacity() != null ? t.getCapacity() : 4,
                "floor", t.getFloor() != null ? t.getFloor() : 1,
                "status", t.getStatus() != null ? t.getStatus() : "Free"
            ));
        }

        Map<String, Object> response = new HashMap<>();
        response.put("restaurantName", company.getName());
        response.put("logo", company.getLogoBase64() != null ? company.getLogoBase64() : "");
        response.put("websiteUrl", company.getWebsiteUrl());
        response.put("categories", categories);
        response.put("dishes", mappedDishes);
        response.put("tables", mappedTables);

        return ResponseEntity.ok(response);
    }

    @PostMapping({"/api/public/order/{slug}", "/api/auth/client/{slug}/order", "/api/public/order"})
    public ResponseEntity<?> placeCustomerOrder(@PathVariable(required = false) String slug,
                                               @RequestBody Map<String, Object> payload) {
        Company company = findCompanyBySlug(slug);
        if (company == null) {
            return ResponseEntity.badRequest().body(Map.of("message", "Restaurant not found"));
        }

        try {
            CustomerOrder order = new CustomerOrder();
            order.setCompany(company);
            order.setCreatedAt(LocalDateTime.now(ZoneOffset.UTC));
            order.setOrderNumber(generateUniqueOrderNumber(company));
            order.setOrderType("Dine-In");
            order.setOrderSource("QR");
            order.setStatus("Pending");
            order.setKitchenStatus("Pending");

            if (payload.containsKey("customerName") && payload.get("customerName") != null) {
                order.setCustomerName(payload.get("customerName").toString().trim());
            }
            if (payload.containsKey("customerPhone") && payload.get("customerPhone") != null) {
                order.setCustomerPhone(payload.get("customerPhone").toString().trim());
            }
            if (payload.containsKey("notes") && payload.get("notes") != null) {
                order.setNotes(payload.get("notes").toString().trim());
            }

            // Associate Table
            String tableIdentifier = null;
            if (payload.get("table") != null) tableIdentifier = payload.get("table").toString().trim();
            else if (payload.get("tableName") != null) tableIdentifier = payload.get("tableName").toString().trim();
            else if (payload.get("tableId") != null) tableIdentifier = payload.get("tableId").toString().trim();

            if (tableIdentifier != null && !tableIdentifier.isEmpty()) {
                String lookup = tableIdentifier;
                RestaurantTable matchedTable = tableRepo.findByCompanyOrderByFloorAscPositionAscIdAsc(company).stream()
                    .filter(t -> t.getTableName().equalsIgnoreCase(lookup) ||
                                 String.valueOf(t.getId()).equals(lookup) ||
                                 lookup.toLowerCase().endsWith(t.getTableName().toLowerCase()) ||
                                 t.getTableName().toLowerCase().endsWith(lookup.toLowerCase()))
                    .findFirst().orElse(null);

                if (matchedTable == null) {
                    // Try parsing as ID
                    try {
                        Long tid = Long.parseLong(lookup.replaceAll("[^0-9]", ""));
                        matchedTable = tableRepo.findByIdAndCompany(tid, company).orElse(null);
                    } catch (Exception ignored) {}
                }

                if (matchedTable != null) {
                    order.setRestaurantTable(matchedTable);
                }
            }

            // Order Items
            BigDecimal totalAmount = BigDecimal.ZERO;
            List<OrderItem> orderItems = new ArrayList<>();

            if (payload.containsKey("items") && payload.get("items") instanceof List) {
                List<Map<String, Object>> itemsList = (List<Map<String, Object>>) payload.get("items");
                for (Map<String, Object> it : itemsList) {
                    if (it.get("dishId") != null) {
                        try {
                            Long dishId = Long.parseLong(it.get("dishId").toString());
                            Dish dish = dishRepo.findById(dishId).orElse(null);
                            if (dish != null) {
                                OrderItem item = new OrderItem();
                                item.setOrder(order);
                                item.setDish(dish);
                                item.setDishName(dish.getName());
                                int qty = it.containsKey("quantity") ? Integer.parseInt(it.get("quantity").toString()) : 1;
                                item.setQuantity(Math.max(1, qty));
                                BigDecimal itemPrice = dish.getPrice() != null ? dish.getPrice() : BigDecimal.ZERO;
                                item.setPrice(itemPrice);
                                if (it.containsKey("notes") && it.get("notes") != null) {
                                    item.setNotes(it.get("notes").toString().trim());
                                }
                                orderItems.add(item);
                                totalAmount = totalAmount.add(itemPrice.multiply(BigDecimal.valueOf(qty)));
                            }
                        } catch (Exception e) {
                            e.printStackTrace();
                        }
                    }
                }
            }

            if (orderItems.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("message", "Cannot place an empty order. Please select at least one item."));
            }

            order.setItems(orderItems);
            
            // Taxes & Totals
            BigDecimal taxAmount = BigDecimal.ZERO;
            if (payload.containsKey("taxApplied") && payload.get("taxApplied") != null) {
                try { taxAmount = new BigDecimal(payload.get("taxApplied").toString()); } catch (Exception ignored) {}
            } else {
                // 5% standard restaurant GST (2.5% CGST + 2.5% SGST)
                taxAmount = totalAmount.multiply(new BigDecimal("0.05")).setScale(2, java.math.RoundingMode.HALF_UP);
            }
            order.setTaxApplied(taxAmount);
            order.setTotalAmount(totalAmount.add(taxAmount));
            order.setPaymentMethod("QR Customer Order");

            CustomerOrder saved = orderPlacementService.saveOrder(order);

            return ResponseEntity.ok(Map.of(
                "success", true,
                "orderId", saved.getId(),
                "orderNumber", saved.getOrderNumber(),
                "table", saved.getRestaurantTable() != null ? saved.getRestaurantTable().getTableName() : (tableIdentifier != null ? tableIdentifier : "Table"),
                "totalAmount", saved.getTotalAmount(),
                "status", saved.getStatus(),
                "message", "Order placed successfully!"
            ));

        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.internalServerError().body(Map.of("message", "Failed to place order: " + e.getMessage()));
        }
    }
}

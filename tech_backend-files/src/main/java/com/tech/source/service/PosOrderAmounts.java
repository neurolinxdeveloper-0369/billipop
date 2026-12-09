package com.tech.source.service;

import com.tech.source.model.Company;
import com.tech.source.model.CustomerOrder;
import com.tech.source.model.Dish;
import com.tech.source.model.OrderItem;
import com.tech.source.model.PaymentTransaction;
import com.tech.source.model.RestaurantSettings;
import com.tech.source.repository.DishRepository;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.StringJoiner;

public final class PosOrderAmounts {
    private static final Set<String> MANUAL_METHODS = Set.of("Cash", "UPI", "Card");

    private PosOrderAmounts() {}

    public static BigDecimal money(BigDecimal amount) {
        return amount.setScale(2, RoundingMode.HALF_UP);
    }

    private static BigDecimal percent(BigDecimal amount, BigDecimal rate) {
        if (rate.signum() < 0 || rate.compareTo(BigDecimal.valueOf(100)) > 0) {
            throw new IllegalArgumentException("Check the restaurant's tax and discount settings.");
        }
        return money(amount.multiply(rate).movePointLeft(2));
    }

    public static List<OrderItem> buildItems(Map<String, Object> payload, Company company, CustomerOrder order, DishRepository dishRepo) {
        if (!(payload.get("items") instanceof List<?> entries) || entries.isEmpty() || entries.size() > 500) {
            throw new IllegalArgumentException("Add at least one valid item before saving a bill.");
        }
        List<OrderItem> items = new ArrayList<>();
        Set<Long> dishIds = new HashSet<>();
        for (Object entry : entries) {
            if (!(entry instanceof Map<?, ?> fields)) throw new IllegalArgumentException("Invalid order item.");
            long dishId = Long.parseLong(String.valueOf(fields.get("dishId")));
            int quantity = Integer.parseInt(String.valueOf(fields.get("quantity")));
            if (quantity < 1 || quantity > 10000 || !dishIds.add(dishId)) {
                throw new IllegalArgumentException("Each dish must have one positive whole-number quantity.");
            }
            Dish dish = dishRepo.findById(dishId).filter(candidate -> candidate.getCompany() != null
                    && company.getId().equals(candidate.getCompany().getId())
                    && !Boolean.FALSE.equals(candidate.getIsAvailable()) && candidate.getPrice() != null && candidate.getPrice().signum() >= 0)
                    .orElseThrow(() -> new IllegalArgumentException("A dish is no longer available for this restaurant."));
            OrderItem item = new OrderItem();
            item.setOrder(order);
            item.setDish(dish);
            item.setDishName(dish.getName());
            item.setPrice(money(dish.getPrice()));
            item.setQuantity(quantity);
            item.setNotes(Objects.toString(fields.get("notes"), null));
            items.add(item);
        }
        return items;
    }

    public static void calculate(CustomerOrder order, List<OrderItem> items, RestaurantSettings settings) {
        BigDecimal subtotal = items.stream()
                .map(item -> item.getPrice().multiply(BigDecimal.valueOf(item.getQuantity())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal discountRate = settings.getDefaultDiscount() == null ? BigDecimal.ZERO : settings.getDefaultDiscount();
        BigDecimal defaultTax = settings.getDefaultTaxRate() == null ? BigDecimal.valueOf(5) : settings.getDefaultTaxRate();
        BigDecimal halfTax = defaultTax.divide(BigDecimal.valueOf(2));
        BigDecimal discount = percent(subtotal, discountRate);
        BigDecimal taxable = subtotal.subtract(discount);
        BigDecimal cgst = percent(taxable, settings.getCgstRate() == null ? halfTax : settings.getCgstRate());
        BigDecimal sgst = percent(taxable, settings.getSgstRate() == null ? halfTax : settings.getSgstRate());
        order.setDiscountApplied(discount);
        order.setCgstApplied(cgst);
        order.setSgstApplied(sgst);
        order.setTaxApplied(cgst.add(sgst));
        order.setTotalAmount(money(taxable.add(order.getTaxApplied())));
    }

    public static List<PaymentTransaction> manualTenders(CustomerOrder order, Map<String, Object> payload) {
        String method = String.valueOf(payload.get("paymentMethod"));
        if (MANUAL_METHODS.contains(method)) {
            order.setPaymentMethod(method);
            return List.of(tender(order, method, order.getTotalAmount()));
        }
        if (!"Split".equals(method) || !(payload.get("tenders") instanceof List<?> entries)
                || entries.size() < 2 || entries.size() > MANUAL_METHODS.size()) {
            throw new IllegalArgumentException("Choose Cash, UPI, Card, or a split of manual tenders.");
        }
        List<PaymentTransaction> tenders = new ArrayList<>();
        Set<String> usedMethods = new HashSet<>();
        StringJoiner summary = new StringJoiner(", ", "Split (", ")");
        BigDecimal sum = BigDecimal.ZERO;
        for (Object entry : entries) {
            if (!(entry instanceof Map<?, ?> fields)) throw new IllegalArgumentException("Invalid split tender.");
            String type = String.valueOf(fields.get("method"));
            BigDecimal amount;
            try {
                amount = new BigDecimal(String.valueOf(fields.get("amount"))).setScale(2, RoundingMode.UNNECESSARY);
            } catch (NumberFormatException | ArithmeticException ex) {
                throw new IllegalArgumentException("Use a valid tender amount with at most two decimal places.");
            }
            if (!MANUAL_METHODS.contains(type) || !usedMethods.add(type) || amount.signum() <= 0
                    || amount.compareTo(order.getTotalAmount()) > 0) {
                throw new IllegalArgumentException("Use each manual tender once with a positive amount.");
            }
            sum = sum.add(amount);
            tenders.add(tender(order, type, amount));
            summary.add(type + ": ₹" + amount.toPlainString());
        }
        if (sum.compareTo(order.getTotalAmount()) != 0) {
            throw new IllegalArgumentException("Split tenders must equal the saved total of ₹" + order.getTotalAmount());
        }
        order.setPaymentMethod(summary.toString());
        return tenders;
    }

    private static PaymentTransaction tender(CustomerOrder order, String method, BigDecimal amount) {
        PaymentTransaction tender = new PaymentTransaction();
        tender.setOrder(order);
        tender.setGateway(method.toUpperCase(java.util.Locale.ROOT));
        tender.setStatus(PaymentTransaction.RECORDED_MANUALLY);
        tender.setAmount(amount);
        return tender;
    }
}

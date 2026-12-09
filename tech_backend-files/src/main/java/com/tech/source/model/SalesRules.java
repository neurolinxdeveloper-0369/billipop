package com.tech.source.model;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.Instant;
import java.time.DayOfWeek;
import java.time.temporal.TemporalAdjusters;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import java.util.Locale;
import java.util.Set;

public final class SalesRules {
    public static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Kolkata");

    private static final java.util.regex.Pattern TENDER = java.util.regex.Pattern.compile(
            "(cash|upi|card):\\s*₹?([0-9]+(?:\\.[0-9]{1,2})?)");

    private SalesRules() {}

    public static Map<String, BigDecimal> splitTenders(CustomerOrder order) {
        String method = normalize(order.getPaymentMethod());
        if (!method.startsWith("split (") || !method.endsWith(")")) return Map.of();
        Map<String, BigDecimal> tenders = new java.util.HashMap<>();
        for (String entry : method.substring(7, method.length() - 1).split(",", -1)) {
            var match = TENDER.matcher(entry.trim());
            if (!match.matches()) return Map.of();
            tenders.merge(match.group(1), new BigDecimal(match.group(2)), BigDecimal::add);
        }
        return totalMatches(order, tenders) ? tenders : Map.of();
    }

    private static boolean totalMatches(CustomerOrder order, Map<String, BigDecimal> tenders) {
        return order.getTotalAmount() != null && tenders.values().stream()
                .reduce(BigDecimal.ZERO, BigDecimal::add).compareTo(order.getTotalAmount()) == 0;
    }

    public static String status(CustomerOrder order) {
        String status = normalize(order.getStatus());
        if ("refunded".equals(status)) return "REFUNDED";
        if (Set.of("voided", "cancelled").contains(status)) return "VOIDED";
        if (status.isEmpty()) return "UNAVAILABLE";
        if (!Set.of("paid", "completed").contains(status)) return "UNPAID";
        String method = normalize(order.getPaymentMethod());
        if (Set.of("", "unpaid", "null", "none", "qr customer order").contains(method)) return "UNPAID";
        if (order.getTotalAmount() == null || order.getTotalAmount().signum() < 0
                || !(Set.of("cash", "upi", "card").contains(method) || !splitTenders(order).isEmpty())) {
            return "UNAVAILABLE";
        }
        return "PAID";
    }

    public static String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    public static LocalDateTime utcStart(LocalDate date) {
        return date.atStartOfDay(BUSINESS_ZONE).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
    }

    public static LocalDate businessDate(CustomerOrder order) {
        return order.getSalesAt() == null ? null : Instant.parse(order.getSalesAt()).atZone(BUSINESS_ZONE).toLocalDate();
    }

    public static BigDecimal total(List<CustomerOrder> paid) {
        return paid.stream().map(CustomerOrder::getTotalAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public static List<Map<String, Object>> week(List<CustomerOrder> orders, LocalDate date) {
        LocalDate monday = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        var paidByDate = orders.stream().filter(o -> "PAID".equals(status(o)) && businessDate(o) != null)
                .collect(java.util.stream.Collectors.groupingBy(SalesRules::businessDate));
        return IntStream.range(0, 7).mapToObj(i -> {
            LocalDate day = monday.plusDays(i);
            List<CustomerOrder> paid = paidByDate.getOrDefault(day, List.of());
            return Map.<String, Object>of("date", day.toString(), "day",
                    day.getDayOfWeek().getDisplayName(java.time.format.TextStyle.SHORT, Locale.ENGLISH),
                    "amount", total(paid), "orderCount", paid.size());
        }).toList();
    }
}

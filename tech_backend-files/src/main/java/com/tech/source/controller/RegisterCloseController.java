package com.tech.source.controller;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tech.source.model.*;
import com.tech.source.repository.*;
import jakarta.transaction.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;

@RestController
@RequestMapping("/api/restaurant/register")
public class RegisterCloseController {
    private static final BigDecimal ZERO = new BigDecimal("0.00");
    private static final ObjectMapper JSON = new ObjectMapper();
    private final UserRepository users;
    private final CompanyRepository companies;
    private final BranchRepository branches;
    private final RegisterShiftRepository shifts;
    private final CustomerOrderRepository orders;
    private final PaymentTransactionRepository payments;
    private final RestaurantSettingsRepository settings;

    public RegisterCloseController(UserRepository users, CompanyRepository companies, BranchRepository branches,
                                   RegisterShiftRepository shifts, CustomerOrderRepository orders,
                                   PaymentTransactionRepository payments, RestaurantSettingsRepository settings) {
        this.users = users;
        this.companies = companies;
        this.branches = branches;
        this.shifts = shifts;
        this.orders = orders;
        this.payments = payments;
        this.settings = settings;
    }

    private record Scope(Company company, long branch, String register, LocalDate date, String actor) {}

    @GetMapping
    @Transactional
    public Map<String, Object> view(@RequestHeader(value = "X-Branch-Id", required = false) String branch,
                                    @RequestParam(defaultValue = "MAIN") String register) {
        Scope scope = scope(branch, register);
        return view(scope, current(scope));
    }

    @PostMapping("/{action}")
    @Transactional
    public Map<String, Object> mutate(@PathVariable String action,
            @RequestHeader(value = "X-Branch-Id", required = false) String branch,
            @RequestParam(defaultValue = "MAIN") String register, @RequestBody Map<String, Object> body) {
        Scope scope = scope(branch, register);
        companies.lockForPosWrite(scope.company().getId());
        RegisterShift shift = current(scope);
        if ("open".equals(action)) {
            if (shift == null) {
                shift = new RegisterShift();
                shift.companyId = scope.company().getId();
                shift.branchId = scope.branch();
                shift.registerCode = scope.register();
                shift.businessDate = scope.date();
                shift.openingCash = money(body.get("openingCash"), "Opening float");
                shift.openedBy = scope.actor();
                shift.openedAt = Instant.now();
                shifts.save(shift);
            }
            return view(scope, shift);
        }
        if (shift == null || !shift.id.toString().equals(Objects.toString(body.get("shiftId"), ""))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Refresh the register and select the current shift.");
        }
        if (shift.closedAt != null) {
            if ("close".equals(action)) return view(scope, shift);
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This register shift is already closed.");
        }
        switch (action) {
            case "movement" -> shift.movements = append(scope, shift, body, false);
            case "expense" -> shift.expenses = append(scope, shift, body, true);
            case "close" -> close(scope, shift, body);
            default -> throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        shifts.save(shift);
        return view(scope, shift);
    }

    private Scope scope(String branchHeader, String register) {
        String actor = SecurityContextHolder.getContext().getAuthentication().getName();
        User user = users.findByEmail(actor).orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN));
        Company company = user.getCompany() != null ? user.getCompany() : user.getRole() == null ? null : user.getRole().getCompany();
        if (company == null) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        long branch = user.getBranch() == null ? 0 : user.getBranch().getId();
        try {
            if (branchHeader != null && !branchHeader.isBlank() && !"global".equalsIgnoreCase(branchHeader)) {
                long requested = Long.parseLong(branchHeader);
                if ((branch != 0 && branch != requested) || branches.findByIdAndCompany(requested, company).isEmpty()) {
                    throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Branch access denied.");
                }
                branch = requested;
            }
            if (branch == 0 && !branches.findByCompany(company).isEmpty()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Select a branch before opening register reconciliation.");
            }
            return new Scope(company, branch, RegisterShift.normalizeCode(register), LocalDate.now(SalesRules.BUSINESS_ZONE), actor);
        } catch (IllegalArgumentException invalid) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid branch or register code.");
        }
    }

    private RegisterShift current(Scope scope) {
        return shifts.findByCompanyIdAndBranchIdAndRegisterCodeAndBusinessDate(
                scope.company().getId(), scope.branch(), scope.register(), scope.date()).orElse(null);
    }

    private Map<String, Object> view(Scope scope, RegisterShift shift) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("businessDate", scope.date().toString());
        view.put("registerCode", scope.register());
        view.put("branchId", scope.branch());
        view.put("shift", shift == null ? null : shiftFields(shift));
        view.put("cashMovements", shift == null ? List.of() : rows(shift.movements));
        view.put("expenses", shift == null ? List.of() : rows(shift.expenses));
        view.put("totals", shift == null ? null : (shift.closingSnapshot == null ? totals(scope, shift) : snapshot(shift)));
        view.put("closing", shift == null || shift.closingSnapshot == null ? null : snapshot(shift));
        view.put("history", shifts.findTop100ByCompanyIdAndBranchIdAndRegisterCodeAndClosedAtIsNotNullOrderByBusinessDateDesc(
                scope.company().getId(), scope.branch(), scope.register()).stream().map(this::snapshot).toList());
        return view;
    }

    private Map<String, Object> shiftFields(RegisterShift shift) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("id", shift.id.toString());
        fields.put("shiftNumber", "SHIFT-" + shift.businessDate + "-" + shift.registerCode);
        fields.put("businessDate", shift.businessDate.toString());
        fields.put("registerCode", shift.registerCode);
        fields.put("branchId", shift.branchId);
        fields.put("status", shift.closedAt == null ? "OPEN" : "CLOSED");
        fields.put("openingCash", shift.openingCash);
        fields.put("openedAt", shift.openedAt.toString());
        fields.put("openedBy", shift.openedBy);
        fields.put("closedAt", shift.closedAt == null ? null : shift.closedAt.toString());
        fields.put("closedBy", shift.closedBy);
        return fields;
    }

    private String append(Scope scope, RegisterShift shift, Map<String, Object> body, boolean expense) {
        List<Map<String, Object>> entries = rows(expense ? shift.expenses : shift.movements);
        String id = required(body, "id", 80);
        if (entries.stream().anyMatch(entry -> id.equals(entry.get("id")))) return json(entries);
        BigDecimal amount = money(body.get("amount"), "Amount");
        if (amount.signum() == 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Amount must be positive.");
        String method = required(body, "paymentMethod", 20);
        if (!(expense ? Set.of("Cash", "UPI", "Card", "Bank Transfer") : Set.of("Cash", "UPI")).contains(method)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid payment method.");
        }
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", id);
        row.put("amount", amount);
        row.put("paymentMethod", method);
        row.put("businessDate", shift.businessDate.toString());
        row.put("timestamp", Instant.now().toString());
        row.put("category", required(body, "category", 120));
        if (expense) {
            row.put("description", required(body, "description", 500));
            row.put("recordedBy", scope.actor());
            row.put("paidFromTill", "Cash".equals(method));
        } else {
            String type = required(body, "type", 20);
            if (!Set.of("CASH_IN", "CASH_OUT").contains(type)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid cash movement.");
            row.put("type", type);
            row.put("reason", required(body, "reason", 500));
            row.put("employeeName", scope.actor());
            row.put("shiftNumber", shiftFields(shift).get("shiftNumber"));
        }
        entries.add(0, row);
        return json(entries);
    }

    private void close(Scope scope, RegisterShift shift, Map<String, Object> body) {
        BigDecimal actual = money(body.get("actualCash"), "Counted cash");
        Map<String, Object> totals = totals(scope, shift);
        BigDecimal variance = actual.subtract((BigDecimal) totals.get("expectedCash"));
        String reason = Objects.toString(body.get("varianceReason"), "").trim();
        if (reason.length() > 500 || (variance.signum() != 0 && reason.isEmpty())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter a variance reason of up to 500 characters.");
        }
        shift.closedAt = Instant.now();
        shift.closedBy = scope.actor();
        totals.putAll(shiftFields(shift));
        totals.put("actualCash", actual);
        totals.put("variance", variance);
        totals.put("varianceStatus", variance.signum() == 0 ? "BALANCED" : variance.signum() < 0 ? "SHORTAGE" : "EXCESS");
        totals.put("varianceReason", reason);
        totals.put("denominations", denominations(body.get("denominations"), actual));
        RestaurantSettings store = settings.findByCompany(scope.company()).orElseGet(RestaurantSettings::new);
        totals.put("restaurantName", Objects.toString(store.getStoreName(), scope.company().getName()));
        totals.put("restaurantAddress", store.getAddress());
        totals.put("restaurantGst", store.getGstNumber());
        totals.put("cashMovements", rows(shift.movements));
        totals.put("expenses", rows(shift.expenses));
        shift.closingSnapshot = json(totals);
    }

    private Map<String, Object> totals(Scope scope, RegisterShift shift) {
        List<CustomerOrder> branchOrders = scope.branch() == 0 ? orders.findByCompany(scope.company())
                : orders.findByCompanyAndBranchId(scope.company(), scope.branch());
        List<CustomerOrder> paid = branchOrders.stream().filter(order -> "PAID".equals(order.getSalesStatus())
                && scope.date().equals(SalesRules.businessDate(order))
                && (scope.branch() != 0 || order.getBranch() == null)
                && scope.register().equals(RegisterShift.normalizeCode(order.getRegisterCode()))).toList();
        var recorded = (paid.isEmpty() ? List.<PaymentTransaction>of() : payments.findByOrderInAndStatus(paid, PaymentTransaction.RECORDED_MANUALLY))
                .stream().collect(java.util.stream.Collectors.groupingBy(entry -> entry.getOrder().getId()));
        Map<String, BigDecimal> byMethod = new HashMap<>();
        Map<String, Integer> counts = new HashMap<>();
        int splitCount = 0;
        BigDecimal splitAmount = ZERO;
        for (CustomerOrder order : paid) {
            String method = SalesRules.normalize(order.getPaymentMethod());
            if (method.startsWith("split (")) {
                splitCount++;
                splitAmount = splitAmount.add(order.getTotalAmount());
            }
            Map<String, BigDecimal> orderTenders = new HashMap<>();
            var entries = recorded.get(order.getId());
            if (entries != null) {
                for (PaymentTransaction tender : entries) {
                    orderTenders.merge(SalesRules.normalize(tender.getGateway()), tender.getAmount(), BigDecimal::add);
                }
            } else if (method.startsWith("split (")) {
                orderTenders.putAll(SalesRules.splitTenders(order));
            } else {
                orderTenders.put(method, order.getTotalAmount());
            }
            orderTenders.forEach((type, amount) -> {
                byMethod.merge(type, amount, BigDecimal::add);
                counts.merge(type, 1, Integer::sum);
            });
        }
        var movements = rows(shift.movements);
        var expenses = rows(shift.expenses);
        BigDecimal cash = byMethod.getOrDefault("cash", ZERO);
        BigDecimal upi = byMethod.getOrDefault("upi", ZERO);
        BigDecimal card = byMethod.getOrDefault("card", ZERO);
        BigDecimal cashIn = sum(movements, "Cash", "CASH_IN");
        BigDecimal cashOut = sum(movements, "Cash", "CASH_OUT");
        BigDecimal upiOut = sum(movements, "UPI", "CASH_OUT");
        BigDecimal expensesCash = sum(expenses, "Cash", null);
        BigDecimal cashFlow = cash.add(cashIn).subtract(cashOut).subtract(expensesCash);
        Map<String, Object> totals = new LinkedHashMap<>();
        totals.put("grossRevenue", SalesRules.total(paid));
        totals.put("cashSales", cash);
        totals.put("cardSales", card);
        totals.put("upiSales", upi);
        totals.put("aggregatorSales", ZERO);
        totals.put("vendorPayoutsTotal", ZERO);
        totals.put("vendorPayoutsCash", ZERO);
        totals.put("otherExpensesTotal", sum(expenses, null, null));
        totals.put("otherExpensesCash", expensesCash);
        totals.put("totalCashExpenses", expensesCash);
        totals.put("totalCashIn", cashIn);
        totals.put("totalCashOut", cashOut);
        totals.put("totalUpiOut", upiOut);
        totals.put("netCashFlow", cashFlow);
        totals.put("expectedCash", shift.openingCash.add(cashFlow));
        totals.put("eligibleOrdersCount", paid.size());
        totals.put("paymentBreakdown", Map.of("cashCount", counts.getOrDefault("cash", 0), "cashAmount", cash,
                "cardCount", counts.getOrDefault("card", 0), "cardAmount", card, "upiCount", counts.getOrDefault("upi", 0),
                "upiAmount", upi, "aggregatorCount", 0, "aggregatorAmount", ZERO, "splitOrdersCount", splitCount, "splitOrdersAmount", splitAmount));
        return totals;
    }

    private BigDecimal sum(List<Map<String, Object>> entries, String method, String type) {
        return entries.stream().filter(row -> (method == null || method.equals(row.get("paymentMethod")))
                && (type == null || type.equals(row.get("type"))))
                .map(row -> new BigDecimal(row.get("amount").toString())).reduce(ZERO, BigDecimal::add);
    }

    private Map<String, Object> denominations(Object input, BigDecimal actual) {
        Map<String, Integer> values = Map.of("c500", 500, "c200", 200, "c100", 100, "c50", 50,
                "c20", 20, "c10", 10, "coins", 1);
        Map<String, Object> counts = new HashMap<>();
        BigDecimal sum = ZERO;
        for (var denomination : values.entrySet()) {
            Object value = input instanceof Map<?, ?> provided ? provided.get(denomination.getKey()) : null;
            BigDecimal count = value == null ? ZERO : money(value, "Denomination");
            if (!"coins".equals(denomination.getKey()) && count.stripTrailingZeros().scale() > 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Use whole note counts.");
            }
            counts.put(denomination.getKey(), count);
            sum = sum.add(count.multiply(BigDecimal.valueOf(denomination.getValue())));
        }
        if (input != null && sum.compareTo(actual) != 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Denominations do not match counted cash.");
        }
        return counts;
    }

    private BigDecimal money(Object input, String label) {
        try {
            BigDecimal amount = new BigDecimal(Objects.toString(input, "")).setScale(2, RoundingMode.UNNECESSARY);
            if (amount.signum() < 0 || amount.precision() > 14) throw new ArithmeticException();
            return amount;
        } catch (NumberFormatException | ArithmeticException invalid) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, label + " must be a nonnegative amount with up to two decimal places.");
        }
    }

    private String required(Map<String, Object> payload, String name, int maxLength) {
        String value = Objects.toString(payload.get(name), "").trim();
        if (value.isEmpty() || value.length() > maxLength) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid " + name + ".");
        }
        return value;
    }

    private String json(Object input) {
        try { return JSON.writeValueAsString(input); }
        catch (Exception ex) { throw new IllegalStateException("Cannot persist register state.", ex); }
    }

    private List<Map<String, Object>> rows(String input) {
        try { return JSON.readValue(input, new TypeReference<>() {}); }
        catch (Exception ex) { throw new IllegalStateException("Cannot read register entries.", ex); }
    }

    private Map<String, Object> snapshot(RegisterShift shift) {
        try { return JSON.readValue(shift.closingSnapshot, new TypeReference<>() {}); }
        catch (Exception ex) { throw new IllegalStateException("Cannot read register close.", ex); }
    }
}


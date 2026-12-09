package com.tech.source.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tech.source.model.*;
import com.tech.source.repository.InvPoHistoryRepository;
import com.tech.source.repository.InvPurchaseOrderRepository;
import com.tech.source.repository.InvWhatsappLogRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.*;

@Service
public class WhatsAppNotificationService {

    private final InvWhatsappLogRepository whatsappLogRepository;
    private final InvPurchaseOrderRepository poRepository;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private HttpClient httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    @Autowired(required = false)
    private InvPoHistoryRepository poHistoryRepository;

    @Autowired(required = false)
    private InventoryAuditService auditService;

    @Value("${whatsapp.api.enabled:false}")
    private boolean apiEnabled;

    @Value("${whatsapp.api.url:https://graph.facebook.com/v21.0}")
    private String apiUrl;

    @Value("${whatsapp.api.phone-number-id:}")
    private String phoneNumberId;

    @Value("${whatsapp.api.access-token:}")
    private String accessToken;

    public WhatsAppNotificationService(
            InvWhatsappLogRepository whatsappLogRepository,
            InvPurchaseOrderRepository poRepository) {
        this.whatsappLogRepository = whatsappLogRepository;
        this.poRepository = poRepository;
    }

    // Package-private setter for unit tests
    void setHttpClient(HttpClient httpClient) {
        this.httpClient = httpClient;
    }

    void setApiConfig(boolean enabled, String url, String phoneNumberId, String accessToken) {
        this.apiEnabled = enabled;
        this.apiUrl = url;
        this.phoneNumberId = phoneNumberId;
        this.accessToken = accessToken;
    }

    public List<Map<String, Object>> listLogs(Company company, Long poId) {
        List<InvWhatsappLog> logs = poId != null
                ? whatsappLogRepository.findByCompanyAndPurchaseOrderOrderByCreatedAtDesc(
                        company, poRepository.findByIdAndCompany(poId, company)
                                .orElseThrow(() -> new IllegalArgumentException("Purchase order not found")))
                : whatsappLogRepository.findByCompanyOrderByCreatedAtDesc(company);
        return logs.stream().map(this::toDto).toList();
    }

    @Transactional
    public Map<String, Object> sendPurchaseOrderToVendor(Company company, Branch branch, Long poId, String actor) {
        InvPurchaseOrder po = poRepository.findByIdAndCompany(poId, company)
                .orElseThrow(() -> new IllegalArgumentException("Purchase order not found"));

        if (!Set.of("APPROVED", "SENT", "PARTIALLY_RECEIVED").contains(po.getStatus())) {
            throw new IllegalStateException("Purchase order must be APPROVED before sending via WhatsApp (current status: " + po.getStatus() + ").");
        }

        InvVendor vendor = po.getVendor();
        if (vendor == null || !Boolean.TRUE.equals(vendor.getWhatsappVerified())) {
            throw new SecurityException("Cannot send WhatsApp message: vendor WhatsApp number is not verified.");
        }
        String targetPhone = normalizePhone(vendor.getWhatsappNumber() != null && !vendor.getWhatsappNumber().isBlank()
                ? vendor.getWhatsappNumber() : vendor.getPhone());
        if (targetPhone == null) {
            throw new IllegalArgumentException("Vendor has no valid WhatsApp phone number configured.");
        }

        String body = formatPurchaseOrderMessage(po);
        InvWhatsappLog log = new InvWhatsappLog();
        log.setCompany(company);
        log.setBranch(branch != null ? branch : po.getBranch());
        log.setPurchaseOrder(po);
        log.setVendor(vendor);
        log.setRecipientPhone(targetPhone);
        log.setMessageBody(body);
        log.setProvider("WHATSAPP_CLOUD_API");
        log.setStatus("PENDING");
        log.setRetryCount(0);
        log.setSentBy(actor);
        log = whatsappLogRepository.save(log);

        return dispatchAndPersist(log, po, actor);
    }

    @Transactional
    public Map<String, Object> retryMessage(Company company, Long logId, String actor) {
        InvWhatsappLog log = whatsappLogRepository.findByIdAndCompany(logId, company)
                .orElseThrow(() -> new IllegalArgumentException("WhatsApp log entry not found"));
        if ("DELIVERED".equals(log.getStatus())) {
            throw new IllegalStateException("Message has already been delivered.");
        }
        InvPurchaseOrder po = log.getPurchaseOrder();
        if (!Boolean.TRUE.equals(log.getVendor().getWhatsappVerified())) {
            throw new SecurityException("Cannot retry: vendor WhatsApp number is no longer verified.");
        }
        log.setRetryCount((log.getRetryCount() != null ? log.getRetryCount() : 0) + 1);
        log.setStatus("PENDING");
        log.setErrorMessage(null);
        log = whatsappLogRepository.save(log);

        return dispatchAndPersist(log, po, actor);
    }

    @Transactional
    public void handleWebhookStatusUpdate(String providerMessageId, String rawStatus) {
        if (providerMessageId == null || providerMessageId.isBlank() || rawStatus == null) {
            return;
        }
        whatsappLogRepository.findByProviderMessageId(providerMessageId).ifPresent(log -> {
            String upper = rawStatus.trim().toUpperCase(Locale.ROOT);
            if ("DELIVERED".equals(upper) || "READ".equals(upper)) {
                log.setStatus("DELIVERED");
                log.setDeliveredAt(LocalDateTime.now(ZoneOffset.UTC));
                if (log.getPurchaseOrder() != null) {
                    log.getPurchaseOrder().setWhatsappStatus("DELIVERED");
                    poRepository.save(log.getPurchaseOrder());
                }
            } else if ("FAILED".equals(upper) || "UNDELIVERED".equals(upper)) {
                log.setStatus("FAILED");
                log.setErrorMessage("Delivery failed reported by WhatsApp provider webhook");
                if (log.getPurchaseOrder() != null) {
                    log.getPurchaseOrder().setWhatsappStatus("FAILED");
                    poRepository.save(log.getPurchaseOrder());
                }
            }
            whatsappLogRepository.save(log);
        });
    }

    private Map<String, Object> dispatchAndPersist(InvWhatsappLog log, InvPurchaseOrder po, String actor) {
        if (!apiEnabled || phoneNumberId == null || phoneNumberId.isBlank() || accessToken == null || accessToken.isBlank()) {
            log.setStatus("FAILED");
            log.setErrorMessage("WhatsApp Business API is not configured (set WHATSAPP_API_ENABLED=true, phone number ID, and access token).");
            log = whatsappLogRepository.save(log);
            po.setWhatsappStatus("FAILED");
            poRepository.save(po);
            return toDto(log);
        }

        try {
            String endpoint = apiUrl.replaceAll("/$", "") + "/" + phoneNumberId.trim() + "/messages";
            Map<String, Object> payloadMap = Map.of(
                    "messaging_product", "whatsapp",
                    "to", log.getRecipientPhone().replace("+", ""),
                    "type", "text",
                    "text", Map.of("body", log.getMessageBody())
            );
            String json = objectMapper.writeValueAsString(payloadMap);
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(endpoint))
                    .timeout(Duration.ofSeconds(15))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + accessToken.trim())
                    .POST(HttpRequest.BodyPublishers.ofString(json))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 200 && response.statusCode() < 300) {
                String msgId = extractMessageId(response.body());
                // Provider submission confirms SENT only — never claim DELIVERED without delivery webhook
                log.setStatus("SENT");
                log.setProviderMessageId(msgId);
                log.setSentAt(LocalDateTime.now(ZoneOffset.UTC));
                log.setErrorMessage(null);
                log = whatsappLogRepository.save(log);

                String prevStatus = po.getStatus();
                if ("APPROVED".equals(prevStatus)) {
                    po.setStatus("SENT");
                }
                po.setWhatsappStatus("SENT");
                po.setWhatsappSentAt(log.getSentAt());
                poRepository.save(po);

                if (poHistoryRepository != null) {
                    InvPoHistory hist = new InvPoHistory();
                    hist.setCompany(po.getCompany());
                    hist.setPurchaseOrder(po);
                    hist.setAction("WHATSAPP_SENT");
                    hist.setFromStatus(prevStatus);
                    hist.setToStatus(po.getStatus());
                    hist.setActor(actor);
                    hist.setNotes("Sent PO via WhatsApp to " + log.getRecipientPhone() + " (msgId=" + msgId + ")");
                    poHistoryRepository.save(hist);
                }
            } else {
                log.setStatus("FAILED");
                log.setErrorMessage("WhatsApp API HTTP " + response.statusCode() + ": " + truncate(response.body(), 350));
                log = whatsappLogRepository.save(log);
                po.setWhatsappStatus("FAILED");
                poRepository.save(po);
            }
        } catch (Exception ex) {
            log.setStatus("FAILED");
            log.setErrorMessage("WhatsApp dispatch error: " + truncate(ex.getMessage(), 350));
            log = whatsappLogRepository.save(log);
            po.setWhatsappStatus("FAILED");
            poRepository.save(po);
        }

        if (auditService != null) {
            auditService.record(po.getCompany(), po.getBranch(), "WHATSAPP", "WHATSAPP_" + log.getStatus(),
                    "PURCHASE_ORDER", po.getId(), actor, null,
                    "WhatsApp PO dispatch to " + log.getRecipientPhone() + ": " + log.getStatus(), null, toDto(log));
        }

        return toDto(log);
    }

    private String extractMessageId(String responseBody) {
        try {
            JsonNode root = objectMapper.readTree(responseBody);
            JsonNode msgs = root.get("messages");
            if (msgs != null && msgs.isArray() && !msgs.isEmpty() && msgs.get(0).has("id")) {
                return msgs.get(0).get("id").asText();
            }
        } catch (Exception ignored) {}
        return null;
    }

    public String formatPurchaseOrderMessage(InvPurchaseOrder po) {
        StringBuilder sb = new StringBuilder();
        sb.append("PURCHASE ORDER: ").append(po.getPoNumber()).append("\n");
        sb.append("Vendor: ").append(po.getVendor().getName()).append("\n");
        if (po.getBranch() != null) {
            sb.append("Branch: ").append(po.getBranch().getName()).append("\n");
        }
        if (po.getExpectedDate() != null) {
            sb.append("Expected Delivery: ").append(po.getExpectedDate()).append("\n");
        }
        sb.append("Items:\n");
        for (InvPurchaseOrderItem item : po.getItems()) {
            sb.append("- ").append(item.getMaterial().getName())
                    .append(": ").append(item.getOrderedQty())
                    .append(" ").append(item.getMaterial().getPurchaseUnit())
                    .append(" @ ").append(item.getUnitPrice())
                    .append(" (Line: ").append(item.getLineTotal()).append(")\n");
        }
        sb.append("Total Amount: ").append(po.getTotalAmount());
        if (po.getNotes() != null && !po.getNotes().isBlank()) {
            sb.append("\nNotes: ").append(po.getNotes());
        }
        return sb.toString();
    }

    static String normalizePhone(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String cleaned = raw.trim().replaceAll("[\\s\\-()]", "");
        if (cleaned.startsWith("+")) {
            String digits = cleaned.substring(1);
            return digits.matches("\\d{8,15}") ? "+" + digits : null;
        }
        if (cleaned.matches("\\d{10}")) {
            return "+91" + cleaned;
        }
        if (cleaned.matches("\\d{8,15}")) {
            return "+" + cleaned;
        }
        return null;
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() > max ? s.substring(0, max) : s;
    }

    private Map<String, Object> toDto(InvWhatsappLog l) {
        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("id", l.getId());
        dto.put("purchaseOrderId", l.getPurchaseOrder().getId());
        dto.put("poNumber", l.getPurchaseOrder().getPoNumber());
        dto.put("vendorId", l.getVendor().getId());
        dto.put("vendorName", l.getVendor().getName());
        dto.put("recipientPhone", l.getRecipientPhone());
        dto.put("messageBody", l.getMessageBody());
        dto.put("provider", l.getProvider());
        dto.put("providerMessageId", l.getProviderMessageId());
        dto.put("status", l.getStatus());
        dto.put("errorMessage", l.getErrorMessage());
        dto.put("retryCount", l.getRetryCount());
        dto.put("sentBy", l.getSentBy());
        dto.put("createdAt", l.getCreatedAt());
        dto.put("sentAt", l.getSentAt());
        dto.put("deliveredAt", l.getDeliveredAt());
        return dto;
    }
}

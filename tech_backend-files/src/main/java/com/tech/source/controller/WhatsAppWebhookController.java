package com.tech.source.controller;

import com.tech.source.service.WhatsAppNotificationService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/public/webhooks/whatsapp")
public class WhatsAppWebhookController {

    @Autowired(required = false)
    private WhatsAppNotificationService whatsAppService;

    @Value("${whatsapp.webhook.verify-token:}")
    private String verifyToken;

    @GetMapping
    public ResponseEntity<String> verifyWebhook(
            @RequestParam(name = "hub.mode", required = false) String mode,
            @RequestParam(name = "hub.verify_token", required = false) String token,
            @RequestParam(name = "hub.challenge", required = false) String challenge) {
        if ("subscribe".equals(mode) && verifyToken != null && !verifyToken.isBlank() && verifyToken.equals(token)) {
            return ResponseEntity.ok(challenge != null ? challenge : "");
        }
        return ResponseEntity.status(403).body("Verification failed");
    }

    @PostMapping
    @SuppressWarnings("unchecked")
    public ResponseEntity<?> receiveWebhook(@RequestBody Map<String, Object> payload) {
        if (whatsAppService == null || payload == null) {
            return ResponseEntity.ok(Map.of("status", "ignored"));
        }
        Object entryObj = payload.get("entry");
        if (entryObj instanceof List<?> entries) {
            for (Object e : entries) {
                if (!(e instanceof Map<?, ?> entryMap)) continue;
                Object changesObj = entryMap.get("changes");
                if (!(changesObj instanceof List<?> changes)) continue;
                for (Object c : changes) {
                    if (!(c instanceof Map<?, ?> changeMap)) continue;
                    Object valueObj = changeMap.get("value");
                    if (!(valueObj instanceof Map<?, ?> valueMap)) continue;
                    Object statusesObj = valueMap.get("statuses");
                    if (!(statusesObj instanceof List<?> statuses)) continue;
                    for (Object s : statuses) {
                        if (!(s instanceof Map<?, ?> stMap)) continue;
                        String id = stMap.get("id") != null ? String.valueOf(stMap.get("id")) : null;
                        String status = stMap.get("status") != null ? String.valueOf(stMap.get("status")) : null;
                        whatsAppService.handleWebhookStatusUpdate(id, status);
                    }
                }
            }
        }
        return ResponseEntity.ok(Map.of("status", "processed"));
    }
}

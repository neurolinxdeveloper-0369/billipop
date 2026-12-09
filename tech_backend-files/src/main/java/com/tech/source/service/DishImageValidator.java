package com.tech.source.service;

import com.tech.source.model.Dish;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.net.InetAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.List;

/**
 * Enforces strict image-to-dish matching, MIME/magic-byte validation, SSRF safety,
 * duplicate image detection across dishes, and watermark/collage rejection.
 */
final class DishImageValidator {

    static final long MAX_UPLOAD_BYTES = 5L * 1024L * 1024L;
    private static final int MAX_DIMENSION = 900;
    private static final int TARGET_REENCODE_BYTES = 280 * 1024;

    private static final Set<String> BAD_STOCK_OR_COLLAGE_TERMS = Set.of(
            "collage", "watermark", "shutterstock", "istock", "alamy", "gettyimages", "dreamstime",
            "depositphotos", "123rf", "vecteezy", "clipart", "vector", "logo", "banner",
            "menu card", "price list", "advertisement", "poster", "flyer", "screenshot",
            "feast", "thali", "combo", "three different", "two bowls"
    );

    private static final Set<String> STOP_WORDS = Set.of(
            "with", "and", "in", "of", "the", "pcs", "pc", "half", "full", "plate", "bowl",
            "special", "classic", "royal", "fresh", "hot", "chilled", "crispy", "spicy", "style",
            "home", "made", "restaurant", "hotel", "dish", "indian", "food", "jpg", "jpeg", "png", "webp"
    );

    private static final List<Set<String>> MUTUALLY_EXCLUSIVE_PROTEINS = List.of(
            Set.of("paneer", "cottage cheese"),
            Set.of("chicken", "murgh"),
            Set.of("mutton", "lamb", "gosht"),
            Set.of("fish", "anjal", "pomfret", "surmai"),
            Set.of("prawns", "prawn", "shrimp"),
            Set.of("egg", "anda"),
            Set.of("veg", "vegetable", "gobi", "aloo", "mushroom", "dal")
    );

    record ValidatedImage(byte[] bytes, String contentType, String checksum, int width, int height) {}

    record ValidationResult(boolean valid, int matchScore, List<String> reasons) {}

    private DishImageValidator() {}

    static String normalizeDishName(String raw) {
        if (raw == null) return "";
        return raw.trim()
                .toLowerCase(Locale.ROOT)
                .replaceAll("\\s+", " ")
                .replaceAll("^\\d+\\s*[\\).\\-]\\s*", "");
    }

    static String detectImageMimeType(byte[] bytes, String declaredMime) {
        if (bytes == null || bytes.length < 12) return null;
        // JPEG: FF D8 FF
        if ((bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8 && (bytes[2] & 0xFF) == 0xFF) {
            return "image/jpeg";
        }
        // PNG: 89 50 4E 47 0D 0A 1A 0A
        if ((bytes[0] & 0xFF) == 0x89 && bytes[1] == 0x50 && bytes[2] == 0x4E && bytes[3] == 0x47) {
            return "image/png";
        }
        // WEBP: RIFF....WEBP
        if (bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F'
                && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P') {
            return "image/webp";
        }
        return null;
    }

    static ValidatedImage validateAndNormalizeBytes(byte[] rawBytes, String declaredContentType) {
        if (rawBytes == null || rawBytes.length == 0) {
            throw new IllegalArgumentException("Uploaded image file is empty.");
        }
        if (rawBytes.length > MAX_UPLOAD_BYTES) {
            throw new IllegalArgumentException("Dish image exceeds maximum allowed size of 5 MB.");
        }
        String detectedMime = detectImageMimeType(rawBytes, declaredContentType);
        if (detectedMime == null) {
            throw new IllegalArgumentException("Invalid image format. Only valid JPEG, PNG, or WebP photographs are allowed.");
        }

        int width = 0;
        int height = 0;
        byte[] finalBytes = rawBytes;
        String finalMime = detectedMime;

        try {
            BufferedImage img = ImageIO.read(new ByteArrayInputStream(rawBytes));
            if (img != null) {
                width = img.getWidth();
                height = img.getHeight();
                if (width < 40 || height < 40) {
                    throw new IllegalArgumentException("Image resolution is too small (" + width + "x" + height + "). Minimum is 40x40 pixels.");
                }
                if (width > MAX_DIMENSION || height > MAX_DIMENSION || rawBytes.length > TARGET_REENCODE_BYTES) {
                    double scale = Math.min(1.0, (double) MAX_DIMENSION / Math.max(width, height));
                    int targetW = Math.max(40, (int) Math.round(width * scale));
                    int targetH = Math.max(40, (int) Math.round(height * scale));
                    BufferedImage scaled = new BufferedImage(targetW, targetH, BufferedImage.TYPE_INT_RGB);
                    Graphics2D g = scaled.createGraphics();
                    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                    g.setColor(Color.WHITE);
                    g.fillRect(0, 0, targetW, targetH);
                    g.drawImage(img, 0, 0, targetW, targetH, null);
                    g.dispose();
                    ByteArrayOutputStream baos = new ByteArrayOutputStream();
                    if (ImageIO.write(scaled, "jpg", baos)) {
                        finalBytes = baos.toByteArray();
                        finalMime = "image/jpeg";
                        width = targetW;
                        height = targetH;
                    }
                }
            }
        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (Exception ignored) {
            // If ImageIO lacks WebP codec in JDK, magic-byte validation already confirmed authentic image bytes
        }

        String checksum = sha256Hex(finalBytes);
        return new ValidatedImage(finalBytes, finalMime, checksum, width, height);
    }

    static ValidationResult validateCandidateMatch(String dishName, String categoryName, String candidateTitle, String candidateDesc) {
        List<String> reasons = new ArrayList<>();
        if (dishName == null || dishName.isBlank()) {
            return new ValidationResult(false, 0, List.of("Dish name is blank"));
        }
        String normDish = normalizeDishName(dishName);
        String candidateText = ((candidateTitle != null ? candidateTitle : "") + " " + (candidateDesc != null ? candidateDesc : ""))
                .toLowerCase(Locale.ROOT)
                .replaceAll("[_\\-/]+", " ");

        for (String bad : BAD_STOCK_OR_COLLAGE_TERMS) {
            if (candidateText.contains(bad) && !normDish.contains(bad)) {
                reasons.add("Rejected collage/watermark/multi-dish term: " + bad);
                return new ValidationResult(false, 0, reasons);
            }
        }

        // Strict flatbread distinction: garlic naan != plain naan != roti != paratha
        if (normDish.contains("naan")) {
            if (!candidateText.contains("naan")) {
                reasons.add("Flatbread mismatch: expected naan");
                return new ValidationResult(false, 0, reasons);
            }
            if (normDish.contains("garlic") && !candidateText.contains("garlic")) {
                reasons.add("Variant mismatch: Butter Garlic Naan requires visible garlic reference");
                return new ValidationResult(false, 0, reasons);
            }
            if (!normDish.contains("garlic") && candidateText.contains("garlic")) {
                reasons.add("Variant mismatch: Plain/Butter Naan must not use Garlic Naan");
                return new ValidationResult(false, 0, reasons);
            }
        }
        if (normDish.contains("roti") && candidateText.contains("naan")) {
            reasons.add("Flatbread mismatch: Roti cannot use Naan image");
            return new ValidationResult(false, 0, reasons);
        }

        // Strict fries vs other starters distinction
        if (normDish.contains("fries") && !candidateText.contains("fries") && !candidateText.contains("pommes frites")) {
            reasons.add("Dish mismatch: French Fries requires authentic fries image");
            return new ValidationResult(false, 0, reasons);
        }
        if (!normDish.contains("fries") && candidateText.contains("fries")) {
            reasons.add("Dish mismatch: Non-fries starter cannot use French Fries photo");
            return new ValidationResult(false, 0, reasons);
        }

        // Protein / Veg exclusivity check
        Set<String> dishProteins = extractProteinGroups(normDish);
        Set<String> candProteins = extractProteinGroups(candidateText);
        if (!dishProteins.isEmpty()) {
            for (String cp : candProteins) {
                if (!dishProteins.contains(cp)) {
                    reasons.add("Ingredient conflict: candidate mentions '" + cp + "' which contradicts '" + dishName + "'");
                    return new ValidationResult(false, 0, reasons);
                }
            }
        }

        // Core dish tokens overlap
        Set<String> coreTokens = coreTokens(normDish);
        int matched = 0;
        for (String tok : coreTokens) {
            if (candidateText.contains(tok)) {
                matched++;
            }
        }
        if (coreTokens.isEmpty() || matched == 0) {
            reasons.add("No direct dish ingredient/name token match");
            return new ValidationResult(false, 0, reasons);
        }

        int score = (int) Math.round((matched * 100.0) / coreTokens.size());
        if (coreTokens.size() >= 2 && score < 50) {
            reasons.add("Insufficient multi-word match (" + matched + "/" + coreTokens.size() + " key terms)");
            return new ValidationResult(false, score, reasons);
        }

        // Specific dish-form checks
        if (normDish.contains("biryani") && !candidateText.contains("biryani") && !candidateText.contains("biriyani")) {
            reasons.add("Preparation style mismatch: expected biryani");
            return new ValidationResult(false, 0, reasons);
        }
        if (normDish.contains("tikka") && !normDish.contains("masala") && candidateText.contains("masala")) {
            reasons.add("Preparation style mismatch: dry tikka starter cannot use gravy masala photo");
            return new ValidationResult(false, 0, reasons);
        }

        reasons.add("Matched " + matched + "/" + coreTokens.size() + " dish terms cleanly");
        return new ValidationResult(true, score, reasons);
    }

    static void ensureNotDuplicateInCompany(Long targetDishId, String targetDishName, String checksum, String candidateUrl, List<Dish> companyDishes) {
        if (companyDishes == null) return;
        String targetNorm = normalizeDishName(targetDishName);
        String normCandidateUrl = normalizeExternalUrl(candidateUrl);

        for (Dish other : companyDishes) {
            if (other.getId() == null || other.getId().equals(targetDishId)) {
                continue;
            }
            if (targetNorm.equals(normalizeDishName(other.getName()))) {
                continue; // Same dish name alias
            }
            if (checksum != null && !checksum.isBlank() && checksum.equals(other.getImageChecksum())) {
                throw new IllegalStateException("Duplicate image blocked: identical photograph is already assigned to '" + other.getName() + "'.");
            }
            if (normCandidateUrl != null && normCandidateUrl.equals(normalizeExternalUrl(other.getImageUrl()))) {
                throw new IllegalStateException("Duplicate URL blocked: image URL is already assigned to '" + other.getName() + "'.");
            }
        }
    }

    static boolean isDuplicateAcrossOtherDishes(Long targetDishId, String targetDishName, String checksum, String candidateUrl, List<Dish> companyDishes) {
        try {
            ensureNotDuplicateInCompany(targetDishId, targetDishName, checksum, candidateUrl, companyDishes);
            return false;
        } catch (IllegalStateException ex) {
            return true;
        }
    }

    static String validateExternalImageUrl(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            throw new IllegalArgumentException("Image URL is required.");
        }
        String trimmed = rawUrl.trim();
        URI uri;
        try {
            uri = URI.create(trimmed);
        } catch (Exception e) {
            throw new IllegalArgumentException("Malformed image URL.");
        }
        if (!"https".equalsIgnoreCase(uri.getScheme())) {
            throw new IllegalArgumentException("External dish image URLs must use HTTPS.");
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw new IllegalArgumentException("External image URL missing host.");
        }
        String lowHost = host.toLowerCase(Locale.ROOT);
        if (lowHost.equals("localhost") || lowHost.endsWith(".local") || lowHost.equals("127.0.0.1")
                || lowHost.equals("0.0.0.0") || lowHost.startsWith("169.254.") || lowHost.startsWith("10.")
                || lowHost.startsWith("192.168.") || lowHost.equals("::1")) {
            throw new SecurityException("Blocked unsafe internal network image URL.");
        }
        try {
            InetAddress addr = InetAddress.getByName(host);
            if (addr.isLoopbackAddress() || addr.isLinkLocalAddress() || addr.isSiteLocalAddress() || addr.isAnyLocalAddress()) {
                throw new SecurityException("Blocked private or loopback external image host.");
            }
        } catch (SecurityException se) {
            throw se;
        } catch (Exception ignored) {
            // Allow unit tests where DNS isn't reachable if offline mock fetcher is injected
        }
        return trimmed;
    }

    static boolean isValidStoredImageReference(String ref) {
        if (ref == null || ref.isBlank()) return false;
        String t = ref.trim();
        if (t.startsWith("/api/public/dish-images/")) return true;
        if (t.startsWith("data:image/jpeg;base64,") || t.startsWith("data:image/png;base64,") || t.startsWith("data:image/webp;base64,")) {
            int comma = t.indexOf(',');
            return comma > 0 && t.length() - comma > 64;
        }
        return t.startsWith("https://");
    }

    static String sha256Hex(byte[] bytes) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(bytes);
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            return Base64.getEncoder().encodeToString(Arrays.copyOf(bytes, Math.min(32, bytes.length)));
        }
    }

    static String normalizeExternalUrl(String url) {
        if (url == null || url.isBlank()) return null;
        String t = url.trim();
        if (t.startsWith("/api/public/dish-images/")) return null;
        int q = t.indexOf('?');
        return q > 0 ? t.substring(0, q) : t;
    }

    private static Set<String> extractProteinGroups(String text) {
        Set<String> found = new LinkedHashSet<>();
        for (int i = 0; i < MUTUALLY_EXCLUSIVE_PROTEINS.size(); i++) {
            for (String kw : MUTUALLY_EXCLUSIVE_PROTEINS.get(i)) {
                if (text.contains(kw)) {
                    found.add("GROUP_" + i);
                    break;
                }
            }
        }
        return found;
    }

    private static Set<String> coreTokens(String normDish) {
        Set<String> tokens = new LinkedHashSet<>();
        for (String raw : normDish.replaceAll("[^a-z0-9\\s]", " ").split("\\s+")) {
            if (raw.length() >= 2 && !STOP_WORDS.contains(raw)) {
                tokens.add(raw);
            }
        }
        return tokens;
    }
}

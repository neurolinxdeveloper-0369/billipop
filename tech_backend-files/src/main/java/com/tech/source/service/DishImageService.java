package com.tech.source.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tech.source.model.*;
import com.tech.source.repository.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.*;

/**
 * Manages accurate dish-to-image mapping, image validation, secure upload storage,
 * Wikimedia Commons licensed search suggestions, duplicate checks, and restore history.
 */
@Service
public class DishImageService {

    private static final Logger log = LoggerFactory.getLogger(DishImageService.class);
    private static final String WIKIMEDIA_UA = "BillipopPOS/1.0 (https://billipop.in; support@rollintechno.in)";

    public interface ImageTransport {
        byte[] downloadBytes(String httpsUrl) throws IOException;
        String fetchJson(String httpsUrl) throws IOException;
    }

    public record ResolvedImageBinary(byte[] bytes, String contentType, String checksum, int version) {}

    private final DishRepository dishRepository;
    private final DishImageAssetRepository assetRepository;
    private final DishImageHistoryRepository historyRepository;

    @Autowired(required = false)
    private InventoryAuditService auditService;

    @Value("${erp.upload.dish-image-dir:uploads/dish-images}")
    private String uploadDir = "uploads/dish-images";

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(6))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    private ImageTransport transport = new ImageTransport() {
        @Override
        public byte[] downloadBytes(String httpsUrl) throws IOException {
            try {
                HttpRequest req = HttpRequest.newBuilder(URI.create(httpsUrl))
                        .timeout(Duration.ofSeconds(10))
                        .header("User-Agent", WIKIMEDIA_UA)
                        .GET()
                        .build();
                HttpResponse<byte[]> res = httpClient.send(req, HttpResponse.BodyHandlers.ofByteArray());
                if (res.statusCode() < 200 || res.statusCode() >= 300) {
                    throw new IOException("HTTP " + res.statusCode() + " while downloading image");
                }
                return res.body();
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                throw new IOException("Interrupted downloading image", ie);
            }
        }

        @Override
        public String fetchJson(String httpsUrl) throws IOException {
            try {
                HttpRequest req = HttpRequest.newBuilder(URI.create(httpsUrl))
                        .timeout(Duration.ofSeconds(8))
                        .header("User-Agent", WIKIMEDIA_UA)
                        .header("Accept", "application/json")
                        .GET()
                        .build();
                HttpResponse<String> res = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                if (res.statusCode() < 200 || res.statusCode() >= 300) {
                    throw new IOException("HTTP " + res.statusCode() + " from image search provider");
                }
                return res.body();
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                throw new IOException("Interrupted searching image provider", ie);
            }
        }
    };

    public DishImageService(
            DishRepository dishRepository,
            DishImageAssetRepository assetRepository,
            DishImageHistoryRepository historyRepository) {
        this.dishRepository = dishRepository;
        this.assetRepository = assetRepository;
        this.historyRepository = historyRepository;
    }

    void setUploadDir(String dir) {
        this.uploadDir = dir;
    }

    void setImageTransport(ImageTransport customTransport) {
        this.transport = customTransport;
    }

    public List<Map<String, Object>> listDishImageMappings(Company company) {
        List<Dish> dishes = dishRepository.findByCompany(company);
        Map<String, List<String>> dishesByChecksum = new HashMap<>();
        for (Dish d : dishes) {
            if (d.getImageChecksum() != null && !d.getImageChecksum().isBlank()) {
                dishesByChecksum.computeIfAbsent(d.getImageChecksum(), k -> new ArrayList<>()).add(d.getName());
            }
        }
        return dishes.stream()
                .sorted(Comparator.comparing(Dish::getName, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER)))
                .map(d -> toMappingDto(company, d, dishesByChecksum))
                .toList();
    }

    public Map<String, Object> getDishImageMapping(Company company, Long dishId) {
        Dish dish = requireCompanyDish(company, dishId);
        return toMappingDto(company, dish, Map.of());
    }

    /**
     * Suggests verified dish photo candidates from the curated Indian culinary library
     * and live Wikimedia Commons CC-licensed search. Never mutates DB state or overwrites images.
     */
    public Map<String, Object> suggestCandidatesForDish(
            Company company,
            Long dishId,
            String dishNameOverride,
            String categoryOverride) {
        Dish targetDish = dishId != null ? requireCompanyDish(company, dishId) : null;
        String dishName = (dishNameOverride != null && !dishNameOverride.isBlank())
                ? dishNameOverride.trim()
                : (targetDish != null ? targetDish.getName() : "");
        String categoryName = (categoryOverride != null && !categoryOverride.isBlank())
                ? categoryOverride.trim()
                : (targetDish != null && targetDish.getCategory() != null ? targetDish.getCategory().getName() : "");

        if (dishName.isBlank()) {
            throw new IllegalArgumentException("Dish name is required for image suggestions.");
        }

        List<Dish> companyDishes = dishRepository.findByCompany(company);
        List<Map<String, Object>> candidates = new ArrayList<>();
        Set<String> seenUrls = new HashSet<>();

        CuratedDishImageCatalog.findExactMatch(dishName).ifPresent(entry -> {
            DishImageValidator.ValidationResult val = DishImageValidator.validateCandidateMatch(
                    dishName, categoryName, entry.displayTitle(), entry.attribution());
            boolean dup = DishImageValidator.isDuplicateAcrossOtherDishes(
                    dishId, dishName, null, entry.imageUrl(), companyDishes);
            if (val.valid() && !dup) {
                seenUrls.add(DishImageValidator.normalizeExternalUrl(entry.imageUrl()));
                Map<String, Object> c = new LinkedHashMap<>();
                c.put("title", entry.displayTitle());
                c.put("imageUrl", entry.imageUrl());
                c.put("previewUrl", entry.imageUrl());
                c.put("source", "CURATED_VERIFIED");
                c.put("attribution", entry.attribution());
                c.put("matchScore", Math.max(98, val.matchScore()));
                c.put("validationReasons", val.reasons());
                c.put("requiresConfirmation", true);
                candidates.add(c);
            }
        });

        try {
            String query = URLEncoder.encode(dishName + " filetype:bitmap", StandardCharsets.UTF_8);
            String apiUrl = "https://commons.wikimedia.org/w/api.php?action=query&generator=search"
                    + "&gsrsearch=" + query
                    + "&gsrnamespace=6&gsrlimit=8&prop=imageinfo&iiprop=url|mime|size|extmetadata&iiurlwidth=500&format=json";
            String rawJson = transport.fetchJson(apiUrl);
            JsonNode root = objectMapper.readTree(rawJson);
            JsonNode pages = root.path("query").path("pages");
            if (pages.isObject()) {
                Iterator<JsonNode> it = pages.elements();
                while (it.hasNext() && candidates.size() < 6) {
                    JsonNode p = it.next();
                    String title = p.path("title").asText("").replaceFirst("^File:", "");
                    JsonNode ii = p.path("imageinfo").isArray() && !p.path("imageinfo").isEmpty()
                            ? p.path("imageinfo").get(0) : null;
                    if (ii == null) continue;

                    String mime = ii.path("mime").asText("");
                    int width = ii.path("width").asInt(0);
                    int height = ii.path("height").asInt(0);
                    if (!Set.of("image/jpeg", "image/png", "image/webp").contains(mime.toLowerCase(Locale.ROOT))) {
                        continue;
                    }
                    if (width < 200 || height < 150) {
                        continue;
                    }
                    String thumbUrl = stripQuery(ii.path("thumburl").asText(""));
                    if (thumbUrl.isBlank()) {
                        thumbUrl = stripQuery(ii.path("url").asText(""));
                    }
                    if (thumbUrl.isBlank() || seenUrls.contains(DishImageValidator.normalizeExternalUrl(thumbUrl))) {
                        continue;
                    }
                    String desc = ii.path("extmetadata").path("ImageDescription").path("value").asText("")
                            .replaceAll("<[^>]+>", " ");
                    String license = ii.path("extmetadata").path("LicenseShortName").path("value").asText("Wikimedia Commons");

                    DishImageValidator.ValidationResult val = DishImageValidator.validateCandidateMatch(
                            dishName, categoryName, title, desc);
                    if (!val.valid()) {
                        continue;
                    }
                    if (DishImageValidator.isDuplicateAcrossOtherDishes(dishId, dishName, null, thumbUrl, companyDishes)) {
                        continue;
                    }

                    seenUrls.add(DishImageValidator.normalizeExternalUrl(thumbUrl));
                    Map<String, Object> c = new LinkedHashMap<>();
                    c.put("title", title);
                    c.put("imageUrl", thumbUrl);
                    c.put("previewUrl", thumbUrl);
                    c.put("source", "IMAGE_SEARCH_CONFIRMED");
                    c.put("attribution", "Wikimedia Commons (" + license + ") — " + title);
                    c.put("matchScore", val.matchScore());
                    c.put("validationReasons", val.reasons());
                    c.put("dimensions", width + "x" + height);
                    c.put("requiresConfirmation", true);
                    candidates.add(c);
                }
            }
        } catch (Exception ex) {
            log.debug("Wikimedia Commons search skipped/unavailable for '{}': {}", dishName, ex.getMessage());
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("dishId", dishId);
        result.put("dishName", dishName);
        result.put("categoryName", categoryName);
        result.put("candidateCount", candidates.size());
        result.put("candidates", candidates);
        result.put("placeholderText", "Image not available");
        return result;
    }

    @Transactional
    public Map<String, Object> uploadDishImage(Company company, Long dishId, MultipartFile file, String actor) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Please select an image file to upload.");
        }
        Dish dish = requireCompanyDish(company, dishId);
        byte[] raw;
        try {
            raw = file.getBytes();
        } catch (IOException e) {
            throw new IllegalArgumentException("Failed to read uploaded image file: " + e.getMessage());
        }

        DishImageValidator.ValidatedImage normalized = DishImageValidator.validateAndNormalizeBytes(raw, file.getContentType());
        List<Dish> companyDishes = dishRepository.findByCompany(company);
        DishImageValidator.ensureNotDuplicateInCompany(dish.getId(), dish.getName(), normalized.checksum(), null, companyDishes);

        snapshotHistory(company, dish, actor, "Replaced by owner/manager upload (" + file.getOriginalFilename() + ")");
        persistAssetAndUpdateDish(
                company,
                dish,
                normalized,
                null,
                "OWNER_UPLOADED",
                "VERIFIED",
                "Uploaded by " + actor,
                actor
        );
        return getDishImageMapping(company, dish.getId());
    }

    @Transactional
    public void syncInlineDataUrlForDish(Company company, Dish dish, String dataUrl, String actor) {
        if (company == null || dish == null || dish.getId() == null || dataUrl == null || !dataUrl.startsWith("data:image/")) {
            return;
        }
        int comma = dataUrl.indexOf(',');
        if (comma <= 0) {
            throw new IllegalArgumentException("Malformed uploaded dish image data.");
        }
        byte[] raw = Base64.getDecoder().decode(dataUrl.substring(comma + 1));
        DishImageValidator.ValidatedImage normalized = DishImageValidator.validateAndNormalizeBytes(raw, null);
        List<Dish> companyDishes = dishRepository.findByCompany(company);
        DishImageValidator.ensureNotDuplicateInCompany(dish.getId(), dish.getName(), normalized.checksum(), null, companyDishes);
        snapshotHistory(company, dish, actor, "Updated via menu dish editor upload");
        persistAssetAndUpdateDish(company, dish, normalized, null, "OWNER_UPLOADED", "VERIFIED", "Uploaded by " + actor, actor);
    }

    @Transactional
    public Map<String, Object> assignConfirmedExternalImage(
            Company company,
            Long dishId,
            Map<String, Object> payload,
            String actor) {
        if (!Boolean.TRUE.equals(payload.get("confirmed"))) {
            throw new IllegalArgumentException("Explicit confirmation is required before assigning an externally sourced dish image.");
        }
        Dish dish = requireCompanyDish(company, dishId);
        String rawUrl = payload.get("imageUrl") != null ? String.valueOf(payload.get("imageUrl")) : "";
        String candidateTitle = payload.get("title") != null ? String.valueOf(payload.get("title")) : dish.getName();
        String attribution = payload.get("attribution") != null ? String.valueOf(payload.get("attribution")) : "Confirmed External Food Image";
        String requestedSource = payload.get("source") != null ? String.valueOf(payload.get("source")) : "IMAGE_SEARCH_CONFIRMED";
        String imageSource = "CURATED_VERIFIED".equalsIgnoreCase(requestedSource) ? "CURATED_VERIFIED" : "IMAGE_SEARCH_CONFIRMED";

        String safeUrl = DishImageValidator.validateExternalImageUrl(rawUrl);
        String catName = dish.getCategory() != null ? dish.getCategory().getName() : "";
        DishImageValidator.ValidationResult val = DishImageValidator.validateCandidateMatch(
                dish.getName(), catName, candidateTitle, attribution);
        if (!val.valid()) {
            throw new IllegalArgumentException("Image does not accurately match '" + dish.getName() + "': "
                    + String.join("; ", val.reasons()));
        }

        byte[] downloaded;
        try {
            downloaded = transport.downloadBytes(safeUrl);
        } catch (IOException ex) {
            throw new IllegalStateException("Could not verify or download selected image URL: " + ex.getMessage());
        }

        DishImageValidator.ValidatedImage normalized = DishImageValidator.validateAndNormalizeBytes(downloaded, "image/jpeg");
        List<Dish> companyDishes = dishRepository.findByCompany(company);
        DishImageValidator.ensureNotDuplicateInCompany(dish.getId(), dish.getName(), normalized.checksum(), safeUrl, companyDishes);

        snapshotHistory(company, dish, actor, "Assigned confirmed " + imageSource + " photograph");
        persistAssetAndUpdateDish(
                company,
                dish,
                normalized,
                safeUrl,
                imageSource,
                "VERIFIED",
                attribution,
                actor
        );
        return getDishImageMapping(company, dish.getId());
    }

    @Transactional
    public Map<String, Object> removeDishImage(Company company, Long dishId, String actor) {
        Dish dish = requireCompanyDish(company, dishId);
        snapshotHistory(company, dish, actor, "Image removed by " + actor);

        dish.setImageUrl(null);
        dish.setImageBase64(null);
        dish.setImageSource("NONE");
        dish.setImageVerificationStatus("MISSING");
        dish.setImageAttribution(null);
        dish.setImageChecksum(null);
        dish.setImageUpdatedAt(LocalDateTime.now(ZoneOffset.UTC));
        dish.setImageVersion((dish.getImageVersion() != null ? dish.getImageVersion() : 1) + 1);
        dishRepository.save(dish);

        assetRepository.findByDishIdAndCompanyId(dish.getId(), company.getId())
                .ifPresent(assetRepository::delete);

        if (auditService != null) {
            auditService.record(company, null, "MENU_IMAGES", "DISH_IMAGE_REMOVED",
                    "DISH", dish.getId(), actor, null,
                    "Removed image for dish " + dish.getName(), null, null);
        }
        return getDishImageMapping(company, dish.getId());
    }

    public List<Map<String, Object>> listImageHistory(Company company, Long dishId) {
        Dish dish = requireCompanyDish(company, dishId);
        return historyRepository.findByDishIdAndCompanyIdOrderByCreatedAtDescIdDesc(dish.getId(), company.getId())
                .stream()
                .map(h -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", h.getId());
                    row.put("dishId", h.getDishId());
                    row.put("dishName", h.getDishName());
                    row.put("imageUrl", h.getImageUrl());
                    row.put("imageSource", h.getImageSource());
                    row.put("verificationStatus", h.getVerificationStatus());
                    row.put("attribution", h.getAttribution());
                    row.put("changedBy", h.getChangedBy());
                    row.put("changeReason", h.getChangeReason());
                    row.put("createdAt", h.getCreatedAt());
                    row.put("restorable", h.getImageBytes() != null
                            || (h.getImageDataUrl() != null && !h.getImageDataUrl().isBlank())
                            || (h.getImageUrl() != null && !h.getImageUrl().isBlank()));
                    return row;
                })
                .toList();
    }

    @Transactional
    public Map<String, Object> restoreDishImage(Company company, Long dishId, Long historyId, String actor) {
        Dish dish = requireCompanyDish(company, dishId);
        DishImageHistory hist = historyRepository.findByIdAndDishIdAndCompanyId(historyId, dish.getId(), company.getId())
                .orElseThrow(() -> new IllegalArgumentException("Image history snapshot not found."));

        snapshotHistory(company, dish, actor, "Pre-restore backup before restoring snapshot #" + historyId);

        int nextVer = (dish.getImageVersion() != null ? dish.getImageVersion() : 1) + 1;
        if (hist.getImageBytes() != null && hist.getImageBytes().length > 0) {
            DishImageValidator.ValidatedImage norm = DishImageValidator.validateAndNormalizeBytes(
                    hist.getImageBytes(), hist.getContentType());
            persistAssetAndUpdateDish(
                    company,
                    dish,
                    norm,
                    null,
                    hist.getImageSource(),
                    "VERIFIED",
                    hist.getAttribution(),
                    actor
            );
        } else if (hist.getImageDataUrl() != null && hist.getImageDataUrl().startsWith("data:image/")) {
            dish.setImageBase64(hist.getImageDataUrl());
            dish.setImageUrl(hist.getImageUrl());
            dish.setImageSource(hist.getImageSource());
            dish.setImageVerificationStatus("VERIFIED");
            dish.setImageAttribution(hist.getAttribution());
            dish.setImageChecksum(hist.getImageChecksum());
            dish.setImageUpdatedAt(LocalDateTime.now(ZoneOffset.UTC));
            dish.setImageVersion(nextVer);
            dishRepository.save(dish);
        } else if (hist.getImageUrl() != null && DishImageValidator.isValidStoredImageReference(hist.getImageUrl())) {
            dish.setImageUrl(hist.getImageUrl());
            dish.setImageBase64(null);
            dish.setImageSource(hist.getImageSource());
            dish.setImageVerificationStatus(hist.getVerificationStatus());
            dish.setImageAttribution(hist.getAttribution());
            dish.setImageChecksum(hist.getImageChecksum());
            dish.setImageUpdatedAt(LocalDateTime.now(ZoneOffset.UTC));
            dish.setImageVersion(nextVer);
            dishRepository.save(dish);
        } else {
            throw new IllegalStateException("Selected history entry had no restorable image.");
        }
        return getDishImageMapping(company, dish.getId());
    }

    /**
     * Non-destructive exact catalog sync for existing dishes.
     * Never overwrites OWNER_UPLOADED or already VERIFIED photos, never modifies prices/recipes/stock,
     * and never uses category-level guessing or duplicate photos across distinct dishes.
     */
    @Transactional
    public Map<String, Object> syncVerifiedCatalogImages(Company company, String actor, boolean retryMissing) {
        List<Dish> dishes = dishRepository.findByCompany(company);
        int matchedCount = 0;
        int preservedCount = 0;
        int missingCount = 0;
        int brokenCount = 0;

        for (Dish dish : dishes) {
            String src = dish.getImageSource() != null ? dish.getImageSource() : "NONE";
            String status = dish.getImageVerificationStatus() != null ? dish.getImageVerificationStatus() : "UNVERIFIED";

            // Priority 1 & 2: Always preserve owner-uploaded or already verified images
            if ("OWNER_UPLOADED".equals(src) && "VERIFIED".equals(status)) {
                preservedCount++;
                continue;
            }
            if ("VERIFIED".equals(status) && assetRepository.findByDishId(dish.getId()).isPresent()) {
                preservedCount++;
                continue;
            }

            // Preserve existing valid legacy data URLs on the dish
            if (dish.getImageBase64() != null && !dish.getImageBase64().isBlank()) {
                if (DishImageValidator.isValidStoredImageReference(dish.getImageBase64())) {
                    if (dish.getImageBase64().startsWith("data:image/")) {
                        try {
                            String rawB64 = dish.getImageBase64().substring(dish.getImageBase64().indexOf(',') + 1);
                            byte[] decoded = Base64.getDecoder().decode(rawB64);
                            DishImageValidator.ValidatedImage norm = DishImageValidator.validateAndNormalizeBytes(decoded, null);
                            persistAssetAndUpdateDish(company, dish, norm, null,
                                    "OWNER_UPLOADED".equals(src) ? "OWNER_UPLOADED" : "EXISTING_VERIFIED",
                                    "VERIFIED", "Existing dish image preserved & verified", actor);
                            preservedCount++;
                            continue;
                        } catch (Exception ignored) {
                            // Fall through to broken check
                        }
                    } else if (dish.getImageBase64().startsWith("https://")) {
                        dish.setImageUrl(dish.getImageBase64());
                        dish.setImageSource("EXISTING_VERIFIED");
                        dish.setImageVerificationStatus("VERIFIED");
                        dish.setImageUpdatedAt(LocalDateTime.now(ZoneOffset.UTC));
                        dishRepository.save(dish);
                        preservedCount++;
                        continue;
                    }
                }
                // Corrupt or broken image string -> clear broken reference and look for curated exact match
                dish.setImageBase64(null);
                dish.setImageVerificationStatus("BROKEN_URL");
                brokenCount++;
            }

            if ("MISSING".equals(status) && !retryMissing) {
                missingCount++;
                continue;
            }

            // Priority 3: Strictly exact curated dish match (zero random fallback, zero duplicates)
            Optional<CuratedDishImageCatalog.CuratedEntry> curatedOpt = CuratedDishImageCatalog.findExactMatch(dish.getName());
            if (curatedOpt.isPresent()) {
                CuratedDishImageCatalog.CuratedEntry entry = curatedOpt.get();
                if (!DishImageValidator.isDuplicateAcrossOtherDishes(dish.getId(), dish.getName(), null, entry.imageUrl(), dishes)) {
                    try {
                        byte[] bytes = transport.downloadBytes(entry.imageUrl());
                        DishImageValidator.ValidatedImage norm = DishImageValidator.validateAndNormalizeBytes(bytes, "image/jpeg");
                        if (!DishImageValidator.isDuplicateAcrossOtherDishes(dish.getId(), dish.getName(), norm.checksum(), entry.imageUrl(), dishes)) {
                            persistAssetAndUpdateDish(company, dish, norm, entry.imageUrl(),
                                    "CURATED_VERIFIED", "VERIFIED", entry.attribution(), actor);
                            matchedCount++;
                            continue;
                        }
                    } catch (Exception ex) {
                        log.warn("Curated download failed for dish '{}': {}", dish.getName(), ex.getMessage());
                        dish.setImageUrl(null);
                        dish.setImageSource("NONE");
                        dish.setImageVerificationStatus("BROKEN_URL");
                        dish.setImageUpdatedAt(LocalDateTime.now(ZoneOffset.UTC));
                        dishRepository.save(dish);
                        brokenCount++;
                        continue;
                    }
                }
            }

            dish.setImageUrl(null);
            dish.setImageSource("NONE");
            if (!"BROKEN_URL".equals(dish.getImageVerificationStatus())) {
                dish.setImageVerificationStatus("MISSING");
            }
            dish.setImageUpdatedAt(LocalDateTime.now(ZoneOffset.UTC));
            dishRepository.save(dish);
            missingCount++;
        }

        return Map.of(
                "totalDishes", dishes.size(),
                "matchedCount", matchedCount,
                "preservedCount", preservedCount,
                "missingCount", missingCount,
                "repairedBrokenCount", brokenCount
        );
    }

    /**
     * Resolves clean image bytes for public /api/public/dish-images/{dishId} serving.
     */
    public Optional<ResolvedImageBinary> resolvePublicImageBinary(Long dishId) {
        if (dishId == null) return Optional.empty();
        Optional<Dish> dishOpt = dishRepository.findById(dishId);
        if (dishOpt.isEmpty()) return Optional.empty();
        Dish dish = dishOpt.get();
        int ver = dish.getImageVersion() != null ? dish.getImageVersion() : 1;

        Optional<DishImageAsset> assetOpt = assetRepository.findByDishId(dishId);
        if (assetOpt.isPresent()) {
            DishImageAsset asset = assetOpt.get();
            // 1. Try persistent DB asset bytes first (works across Portainer container restarts without volume)
            if (asset.getImageBytes() != null && asset.getImageBytes().length > 0) {
                return Optional.of(new ResolvedImageBinary(
                        asset.getImageBytes(), asset.getContentType(), asset.getSha256Checksum(), ver));
            }
            // 2. Fallback to disk file path if configured
            if (asset.getStoredFilePath() != null && !asset.getStoredFilePath().isBlank()) {
                try {
                    Path p = Paths.get(asset.getStoredFilePath());
                    if (Files.exists(p)) {
                        return Optional.of(new ResolvedImageBinary(
                                Files.readAllBytes(p), asset.getContentType(), asset.getSha256Checksum(), ver));
                    }
                } catch (IOException ignored) {}
            }
        }

        // Legacy fallback: decode compact data:image/* if stored directly on dish.imageBase64
        if (dish.getImageBase64() != null && dish.getImageBase64().startsWith("data:image/")) {
            try {
                int comma = dish.getImageBase64().indexOf(',');
                if (comma > 0) {
                    byte[] decoded = Base64.getDecoder().decode(dish.getImageBase64().substring(comma + 1));
                    String mime = DishImageValidator.detectImageMimeType(decoded, null);
                    if (mime != null) {
                        return Optional.of(new ResolvedImageBinary(
                                decoded, mime, DishImageValidator.sha256Hex(decoded), ver));
                    }
                }
            } catch (Exception ignored) {}
        }

        return Optional.empty();
    }

    /**
     * Resolves consistent effective display URL for any dish DTO without mutating DB state.
     */
    public static String resolveEffectiveDisplayUrl(Dish dish) {
        if (dish == null) return null;
        if ("MISSING".equals(dish.getImageVerificationStatus()) || "BROKEN_URL".equals(dish.getImageVerificationStatus())) {
            return null;
        }
        if (dish.getImageUrl() != null && DishImageValidator.isValidStoredImageReference(dish.getImageUrl())) {
            return dish.getImageUrl();
        }
        if (dish.getImageBase64() != null && DishImageValidator.isValidStoredImageReference(dish.getImageBase64())) {
            return dish.getImageBase64();
        }
        return null;
    }

    private void persistAssetAndUpdateDish(
            Company company,
            Dish dish,
            DishImageValidator.ValidatedImage norm,
            String sourceExternalUrl,
            String imageSource,
            String verificationStatus,
            String attribution,
            String actor) {
        int nextVer = (dish.getImageVersion() != null ? dish.getImageVersion() : 0) + 1;
        String storedPath = writeFileSafely(company.getId(), dish.getId(), nextVer, norm);

        DishImageAsset asset = assetRepository.findByDishIdAndCompanyId(dish.getId(), company.getId())
                .orElseGet(DishImageAsset::new);
        asset.setCompanyId(company.getId());
        asset.setDishId(dish.getId());
        asset.setStoredFilePath(storedPath);
        asset.setContentType(norm.contentType());
        asset.setFileSize((long) norm.bytes().length);
        asset.setSha256Checksum(norm.checksum());
        asset.setImageBytes(norm.bytes());
        asset.setUpdatedAt(LocalDateTime.now(ZoneOffset.UTC));
        assetRepository.save(asset);

        String localEndpointUrl = "/api/public/dish-images/" + dish.getId() + "?v=" + nextVer;
        dish.setImageUrl(localEndpointUrl);
        // Keep legacy field lightweight without giant multi-MB base64 blobs
        dish.setImageBase64(localEndpointUrl);
        dish.setImageSource(imageSource);
        dish.setImageVerificationStatus(verificationStatus);
        dish.setImageAttribution(attribution);
        dish.setImageChecksum(norm.checksum());
        dish.setImageUpdatedAt(LocalDateTime.now(ZoneOffset.UTC));
        dish.setImageVersion(nextVer);
        dishRepository.save(dish);

        if (auditService != null) {
            auditService.record(company, null, "MENU_IMAGES", "DISH_IMAGE_UPDATED",
                    "DISH", dish.getId(), actor, null,
                    "Updated verified image for " + dish.getName() + " (" + imageSource + ")",
                    sourceExternalUrl, Map.of("imageUrl", localEndpointUrl, "checksum", norm.checksum()));
        }
    }

    private String writeFileSafely(Long companyId, Long dishId, int version, DishImageValidator.ValidatedImage img) {
        try {
            Path dir = Paths.get(uploadDir, String.valueOf(companyId));
            Files.createDirectories(dir);
            String ext = switch (img.contentType()) {
                case "image/png" -> ".png";
                case "image/webp" -> ".webp";
                default -> ".jpg";
            };
            String filename = "dish_" + dishId + "_v" + version + ext;
            Path target = dir.resolve(filename);
            Files.write(target, img.bytes());
            return target.toString();
        } catch (IOException ex) {
            log.warn("Could not write dish image cache to disk (DB asset still persisted): {}", ex.getMessage());
            return null;
        }
    }

    private void snapshotHistory(Company company, Dish dish, String actor, String reason) {
        if (historyRepository == null) return;
        byte[] prevBytes = null;
        String prevMime = null;
        String prevPath = null;
        Optional<DishImageAsset> prevAsset = assetRepository.findByDishIdAndCompanyId(dish.getId(), company.getId());
        if (prevAsset.isPresent()) {
            prevBytes = prevAsset.get().getImageBytes();
            prevMime = prevAsset.get().getContentType();
            prevPath = prevAsset.get().getStoredFilePath();
        }
        String prevUrl = dish.getImageUrl();
        String prevData = (dish.getImageBase64() != null && dish.getImageBase64().startsWith("data:image/"))
                ? dish.getImageBase64() : null;
        if (prevBytes == null && prevData == null && (prevUrl == null || prevUrl.isBlank())) {
            return; // Nothing previous to snapshot
        }

        DishImageHistory hist = new DishImageHistory();
        hist.setCompanyId(company.getId());
        hist.setDishId(dish.getId());
        hist.setDishName(dish.getName());
        hist.setImageUrl(prevUrl);
        hist.setImageDataUrl(prevData);
        hist.setStoredFilePath(prevPath);
        hist.setContentType(prevMime);
        hist.setImageBytes(prevBytes);
        hist.setImageSource(dish.getImageSource() != null ? dish.getImageSource() : "NONE");
        hist.setVerificationStatus(dish.getImageVerificationStatus() != null ? dish.getImageVerificationStatus() : "UNVERIFIED");
        hist.setAttribution(dish.getImageAttribution());
        hist.setImageChecksum(dish.getImageChecksum());
        hist.setChangedBy(actor);
        hist.setChangeReason(reason);
        hist.setCreatedAt(LocalDateTime.now(ZoneOffset.UTC));
        historyRepository.save(hist);
    }

    private Map<String, Object> toMappingDto(Company company, Dish d, Map<String, List<String>> dishesByChecksum) {
        String effectiveUrl = resolveEffectiveDisplayUrl(d);
        String status = d.getImageVerificationStatus() != null
                ? d.getImageVerificationStatus()
                : (effectiveUrl != null ? "VERIFIED" : "MISSING");
        if (effectiveUrl == null && !"BROKEN_URL".equals(status) && !"UNVERIFIED".equals(status)) {
            status = "MISSING";
        }

        List<String> dupNames = d.getImageChecksum() != null
                ? dishesByChecksum.getOrDefault(d.getImageChecksum(), List.of()).stream()
                    .filter(n -> n != null && !DishImageValidator.normalizeDishName(n).equals(DishImageValidator.normalizeDishName(d.getName())))
                    .toList()
                : List.of();

        int histCount = historyRepository != null
                ? historyRepository.findByDishIdAndCompanyIdOrderByCreatedAtDescIdDesc(d.getId(), company.getId()).size()
                : 0;

        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("menuItemId", d.getId());
        dto.put("dishName", d.getName());
        dto.put("categoryName", d.getCategory() != null ? d.getCategory().getName() : "Uncategorized");
        dto.put("sellingPrice", d.getPrice());
        dto.put("imageUrl", effectiveUrl);
        dto.put("hasImage", effectiveUrl != null);
        dto.put("imageSource", d.getImageSource() != null ? d.getImageSource() : "NONE");
        dto.put("verificationStatus", status);
        dto.put("attribution", d.getImageAttribution());
        dto.put("imageChecksum", d.getImageChecksum());
        dto.put("imageVersion", d.getImageVersion() != null ? d.getImageVersion() : 1);
        dto.put("updatedAt", d.getImageUpdatedAt());
        dto.put("historyCount", histCount);
        dto.put("hasDuplicateWarning", !dupNames.isEmpty());
        dto.put("duplicateDishNames", dupNames);
        dto.put("placeholderText", "Image not available");
        return dto;
    }

    private Dish requireCompanyDish(Company company, Long dishId) {
        Dish dish = dishRepository.findById(dishId)
                .orElseThrow(() -> new IllegalArgumentException("Menu dish not found"));
        if (dish.getCompany() == null || !dish.getCompany().getId().equals(company.getId())) {
            throw new SecurityException("Access denied: dish belongs to another company.");
        }
        return dish;
    }

    private static String stripQuery(String url) {
        if (url == null) return "";
        int idx = url.indexOf("?utm_");
        return idx > 0 ? url.substring(0, idx) : url;
    }
}

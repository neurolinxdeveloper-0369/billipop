package com.tech.source.service;

import com.tech.source.model.*;
import com.tech.source.repository.DishImageAssetRepository;
import com.tech.source.repository.DishImageHistoryRepository;
import com.tech.source.repository.DishRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DishImageServiceTest {

    @Mock private DishRepository dishRepository;
    @Mock private DishImageAssetRepository assetRepository;
    @Mock private DishImageHistoryRepository historyRepository;

    private DishImageService dishImageService;
    private Company company;

    @TempDir
    Path tempDishImageDir;

    @BeforeEach
    void setUp() {
        company = new Company("Aakash Food Spicy", "Restaurant");
        company.setId(1L);
        dishImageService = new DishImageService(dishRepository, assetRepository, historyRepository);
        dishImageService.setUploadDir(tempDishImageDir.toString());
    }

    @Test
    void curatedCatalogHasNoDuplicateUrlsNoCategoryFallbacksAndMatchesKeyDishes() {
        List<CuratedDishImageCatalog.CuratedEntry> entries = CuratedDishImageCatalog.allEntries();
        Set<String> uniqueUrls = new HashSet<>();
        for (CuratedDishImageCatalog.CuratedEntry e : entries) {
            assertTrue(uniqueUrls.add(e.imageUrl()), "Duplicate curated URL detected for " + e.canonicalKey());
        }

        String friesUrl = CuratedDishImageCatalog.findExactMatch("Crispy French Fries").orElseThrow().imageUrl();
        String paneerUrl = CuratedDishImageCatalog.findExactMatch("Paneer Butter Masala").orElseThrow().imageUrl();
        String chickenUrl = CuratedDishImageCatalog.findExactMatch("Butter Chicken").orElseThrow().imageUrl();
        String vegBiryaniUrl = CuratedDishImageCatalog.findExactMatch("Veg Dum Biryani").orElseThrow().imageUrl();
        String chickenBiryaniUrl = CuratedDishImageCatalog.findExactMatch("Hyderabadi Chicken Dum Biryani").orElseThrow().imageUrl();
        String garlicNaanUrl = CuratedDishImageCatalog.findExactMatch("Butter Garlic Naan").orElseThrow().imageUrl();
        String plainNaanUrl = CuratedDishImageCatalog.findExactMatch("Plain Naan").orElseThrow().imageUrl();

        assertEquals(6, Set.of(friesUrl, paneerUrl, chickenUrl, vegBiryaniUrl, chickenBiryaniUrl, garlicNaanUrl).size());
        assertNotEquals(garlicNaanUrl, plainNaanUrl);
        assertTrue(CuratedDishImageCatalog.findExactMatch("Mystery House Special Starter").isEmpty());
    }

    @Test
    void validatorRejectsProteinConflictsCollagesWatermarksAndDuplicates() {
        // Ingredient/protein & variant conflict checks
        assertFalse(DishImageValidator.validateCandidateMatch("Butter Chicken", "Main Course", "Paneer Butter Masala.jpg", "").valid());
        assertFalse(DishImageValidator.validateCandidateMatch("Veg Dum Biryani", "Biryani", "Chicken Dum Biryani.jpg", "").valid());
        assertFalse(DishImageValidator.validateCandidateMatch("Butter Garlic Naan", "Breads", "Plain Naan tandoor.jpg", "").valid());
        assertFalse(DishImageValidator.validateCandidateMatch("Chicken 65", "Starters", "Crispy French Fries plate.jpg", "").valid());
        assertFalse(DishImageValidator.validateCandidateMatch("Crispy French Fries", "Starters", "Shutterstock french fries collage.jpg", "").valid());

        // Accurate match succeeds
        DishImageValidator.ValidationResult good = DishImageValidator.validateCandidateMatch(
                "Butter Garlic Naan", "Breads", "Garlic Butter Naan Food by Ujwala.jpg", "Indian flatbread");
        assertTrue(good.valid());
        assertTrue(good.matchScore() >= 50);

        // Cross-dish duplicate checksum blocked
        Dish fries = dish(10L, "Crispy French Fries", "Starters", "140");
        fries.setImageChecksum("abc12345");
        assertThrows(IllegalStateException.class, () ->
                DishImageValidator.ensureNotDuplicateInCompany(11L, "Gobi Manchurian", "abc12345", null, List.of(fries)));
    }

    @Test
    void uploadPreviewRemoveRestoreAndAssignConfirmationEnforcePermissionsAndMagicBytes() throws Exception {
        Dish paneer = dish(20L, "Paneer Butter Masala", "Main Course", "260");
        when(dishRepository.findById(20L)).thenReturn(Optional.of(paneer));
        when(dishRepository.findByCompany(company)).thenReturn(List.of(paneer));
        when(dishRepository.save(any(Dish.class))).thenAnswer(inv -> inv.getArgument(0));

        Map<Long, DishImageAsset> assetStore = new HashMap<>();
        when(assetRepository.findByDishIdAndCompanyId(20L, 1L)).thenAnswer(inv -> Optional.ofNullable(assetStore.get(20L)));
        when(assetRepository.findByDishId(20L)).thenAnswer(inv -> Optional.ofNullable(assetStore.get(20L)));
        when(assetRepository.save(any(DishImageAsset.class))).thenAnswer(inv -> {
            DishImageAsset a = inv.getArgument(0);
            if (a.getId() == null) a.setId(501L);
            assetStore.put(a.getDishId(), a);
            return a;
        });
        doAnswer(inv -> {
            DishImageAsset a = inv.getArgument(0);
            assetStore.remove(a.getDishId());
            return null;
        }).when(assetRepository).delete(any(DishImageAsset.class));

        List<DishImageHistory> histories = new ArrayList<>();
        AtomicLong histSeq = new AtomicLong(1);
        when(historyRepository.save(any(DishImageHistory.class))).thenAnswer(inv -> {
            DishImageHistory h = inv.getArgument(0);
            h.setId(histSeq.getAndIncrement());
            histories.add(0, h);
            return h;
        });
        when(historyRepository.findByDishIdAndCompanyIdOrderByCreatedAtDescIdDesc(20L, 1L)).thenAnswer(inv -> List.copyOf(histories));
        when(historyRepository.findByIdAndDishIdAndCompanyId(anyLong(), eq(20L), eq(1L))).thenAnswer(inv -> {
            Long hid = inv.getArgument(0);
            return histories.stream().filter(h -> Objects.equals(h.getId(), hid)).findFirst();
        });

        // 1. Spoofed non-image payload disguised as JPEG must be rejected
        MockMultipartFile badFile = new MockMultipartFile(
                "file", "fake.jpg", "image/jpeg", "<html>not an image</html>".getBytes(StandardCharsets.UTF_8));
        assertThrows(IllegalArgumentException.class, () ->
                dishImageService.uploadDishImage(company, 20L, badFile, "manager@billipop.com"));

        // 2. Valid owner upload succeeds and stores both disk file + DB asset
        byte[] jpegBytes = createSampleJpeg(160, 120, Color.ORANGE);
        MockMultipartFile realJpg = new MockMultipartFile("file", "paneer.jpg", "image/jpeg", jpegBytes);
        Map<String, Object> uploaded = dishImageService.uploadDishImage(company, 20L, realJpg, "manager@billipop.com");
        assertEquals("OWNER_UPLOADED", uploaded.get("imageSource"));
        assertEquals("VERIFIED", uploaded.get("verificationStatus"));
        assertTrue(String.valueOf(uploaded.get("imageUrl")).startsWith("/api/public/dish-images/20"));
        assertTrue(dishImageService.resolvePublicImageBinary(20L).isPresent());
        assertTrue(Files.exists(Path.of(assetStore.get(20L).getStoredFilePath())));

        // 3. Assigning external image without explicit confirmation fails
        assertThrows(IllegalArgumentException.class, () -> dishImageService.assignConfirmedExternalImage(
                company, 20L, Map.of("confirmed", false, "imageUrl", "https://upload.wikimedia.org/test.jpg"), "manager@billipop.com"));

        // 4. Remove image -> sets MISSING & snapshots uploaded image in history
        Map<String, Object> removed = dishImageService.removeDishImage(company, 20L, "manager@billipop.com");
        assertEquals("MISSING", removed.get("verificationStatus"));
        assertEquals(Boolean.FALSE, removed.get("hasImage"));
        assertEquals(1, dishImageService.listImageHistory(company, 20L).size());

        // 5. Restore previous uploaded image from history
        Long histId = histories.get(0).getId();
        Map<String, Object> restored = dishImageService.restoreDishImage(company, 20L, histId, "manager@billipop.com");
        assertEquals("OWNER_UPLOADED", restored.get("imageSource"));
        assertEquals("VERIFIED", restored.get("verificationStatus"));
        assertEquals(Boolean.TRUE, restored.get("hasImage"));
    }

    @Test
    void syncVerifiedCatalogImagesPreservesOwnerImagesFixesBrokenOnesAndLeavesUnknownAsMissing() throws Exception {
        byte[] sampleJpg = createSampleJpeg(120, 90, Color.RED);
        dishImageService.setImageTransport(new DishImageService.ImageTransport() {
            @Override
            public byte[] downloadBytes(String httpsUrl) {
                return createUniqueSampleJpeg(httpsUrl.hashCode());
            }

            @Override
            public String fetchJson(String httpsUrl) {
                return "{}";
            }
        });

        Dish ownerDish = dish(31L, "Butter Chicken", "Main Course", "340");
        ownerDish.setImageSource("OWNER_UPLOADED");
        ownerDish.setImageVerificationStatus("VERIFIED");
        ownerDish.setImageUrl("/api/public/dish-images/31?v=2");

        Dish brokenKnown = dish(32L, "Gobi Manchurian", "Starters", "180");
        brokenKnown.setImageBase64("broken-path-404");

        Dish unknownDish = dish(33L, "Secret Signature Thali", "Specials", "450");

        when(dishRepository.findByCompany(company)).thenReturn(List.of(ownerDish, brokenKnown, unknownDish));
        when(dishRepository.save(any(Dish.class))).thenAnswer(inv -> inv.getArgument(0));
        when(assetRepository.save(any(DishImageAsset.class))).thenAnswer(inv -> {
            DishImageAsset a = inv.getArgument(0);
            if (a.getId() == null) a.setId(a.getDishId() + 100);
            return a;
        });

        Map<String, Object> summary = dishImageService.syncVerifiedCatalogImages(company, "manager@billipop.com", true);
        assertEquals(1, summary.get("preservedCount"));
        assertEquals(1, summary.get("matchedCount"));
        assertEquals(1, summary.get("missingCount"));

        // Owner image untouched
        assertEquals("OWNER_UPLOADED", ownerDish.getImageSource());
        assertEquals("/api/public/dish-images/31?v=2", ownerDish.getImageUrl());

        // Broken known dish repaired to CURATED_VERIFIED
        assertEquals("CURATED_VERIFIED", brokenKnown.getImageSource());
        assertEquals("VERIFIED", brokenKnown.getImageVerificationStatus());
        assertEquals("/api/public/dish-images/32?v=2", brokenKnown.getImageUrl());

        // Unknown dish strictly left as MISSING ("Image not available"), zero random substitution
        assertEquals("MISSING", unknownDish.getImageVerificationStatus());
        assertNull(unknownDish.getImageUrl());
        assertNull(DishImageService.resolveEffectiveDisplayUrl(unknownDish));
    }

    private Dish dish(Long id, String name, String catName, String price) {
        Dish d = new Dish();
        d.setId(id);
        d.setCompany(company);
        d.setName(name);
        d.setPrice(new java.math.BigDecimal(price));
        DishCategory c = new DishCategory();
        c.setId(id);
        c.setCompany(company);
        c.setName(catName);
        d.setCategory(c);
        return d;
    }

    private byte[] createSampleJpeg(int w, int h, Color color) throws Exception {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(color);
        g.fillRect(0, 0, w, h);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "jpg", out);
        return out.toByteArray();
    }

    private byte[] createUniqueSampleJpeg(int seed) {
        try {
            return createSampleJpeg(120, 90, new Color((seed >> 16) & 0xFF, (seed >> 8) & 0xFF, seed & 0xFF));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}

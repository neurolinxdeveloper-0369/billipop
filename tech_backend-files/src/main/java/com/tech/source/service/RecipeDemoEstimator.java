package com.tech.source.service;

import com.tech.source.model.Dish;
import com.tech.source.model.InvMaterial;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;

/**
 * Dynamically generates illustrative demo recipe estimates for existing menu dishes
 * by matching dish names and categories against Indian restaurant culinary templates
 * and linking to real InvMaterial records where available.
 * Never mutates InvMaterial prices, stock, purchase orders, or production data.
 */
final class RecipeDemoEstimator {

    record TemplateIngredient(
            String name,
            BigDecimal quantity,
            String unit,
            BigDecimal prepLossPercent,
            BigDecimal demoPricePerUnit,
            String notes,
            List<String> matchKeywords) {}

    record EstimatedTemplate(
            BigDecimal yieldQuantity,
            String yieldUnit,
            String consumptionMode,
            String rationale,
            List<TemplateIngredient> ingredients) {}

    private RecipeDemoEstimator() {}

    static EstimatedTemplate buildTemplate(Dish dish) {
        String name = dish != null && dish.getName() != null ? dish.getName().toLowerCase(Locale.ROOT) : "";
        String cat = dish != null && dish.getCategory() != null && dish.getCategory().getName() != null
                ? dish.getCategory().getName().toLowerCase(Locale.ROOT)
                : "";
        String combined = name + " " + cat;

        if (name.contains("biryani") || name.contains("pulao")) {
            if (name.contains("chicken")) {
                return new EstimatedTemplate(BigDecimal.ONE, "kg", "BATCH_PRODUCTION",
                        "Estimated 1 kg chicken dum biryani batch",
                        List.of(
                                ing("Basmati Rice", "350", "g", "2", "0.11", "Aged long-grain rice soaked 30 min", "rice", "basmati"),
                                ing("Chicken", "400", "g", "8", "0.28", "Bone-in/boneless biryani cut marinated", "chicken"),
                                ing("Onion", "100", "g", "10", "0.04", "Thinly sliced birista & masala base", "onion"),
                                ing("Cooking Oil", "50", "ml", "0", "0.16", "Frying birista & dum layering", "oil", "ghee"),
                                ing("Curd", "75", "g", "0", "0.09", "Marinade tenderizer", "curd", "yogurt", "dahi"),
                                ing("Spices & Herbs", "30", "g", "0", "0.60", "Whole garam masala, mint, coriander, saffron", "spice", "masala", "herb")
                        ));
            }
            if (name.contains("mutton") || name.contains("lamb")) {
                return new EstimatedTemplate(BigDecimal.ONE, "kg", "BATCH_PRODUCTION",
                        "Estimated 1 kg mutton biryani batch",
                        List.of(
                                ing("Basmati Rice", "350", "g", "2", "0.11", "Aged long-grain rice", "rice", "basmati"),
                                ing("Mutton", "400", "g", "10", "0.68", "Curry cut marinated overnight", "mutton", "lamb"),
                                ing("Onion", "110", "g", "10", "0.04", "Golden fried birista", "onion"),
                                ing("Cooking Oil", "55", "ml", "0", "0.16", "Cooking oil / ghee", "oil", "ghee"),
                                ing("Curd", "80", "g", "0", "0.09", "Marinade base", "curd", "yogurt"),
                                ing("Spices & Herbs", "35", "g", "0", "0.65", "Whole spices, mint, coriander", "spice", "masala", "herb")
                        ));
            }
            if (name.contains("paneer")) {
                return new EstimatedTemplate(BigDecimal.ONE, "kg", "BATCH_PRODUCTION",
                        "Estimated 1 kg paneer biryani batch",
                        List.of(
                                ing("Basmati Rice", "350", "g", "2", "0.11", "Soaked basmati rice", "rice", "basmati"),
                                ing("Paneer", "250", "g", "3", "0.38", "Diced & lightly seared paneer cubes", "paneer"),
                                ing("Mixed Vegetables", "100", "g", "8", "0.07", "Beans, carrot, peas", "vegetable", "veggies", "veg"),
                                ing("Onion", "100", "g", "10", "0.04", "Fried onions", "onion"),
                                ing("Cooking Oil", "50", "ml", "0", "0.16", "Cooking oil / ghee", "oil", "ghee"),
                                ing("Curd", "75", "g", "0", "0.09", "Yogurt marinade", "curd", "yogurt"),
                                ing("Spices & Herbs", "30", "g", "0", "0.60", "Biryani masala, mint, coriander", "spice", "masala", "herb")
                        ));
            }
            return new EstimatedTemplate(BigDecimal.ONE, "kg", "BATCH_PRODUCTION",
                    "Estimated 1 kg finished veg dum biryani",
                    List.of(
                            ing("Rice", "350", "g", "2", "0.11", "Basmati rice parboiled 70%", "rice", "basmati"),
                            ing("Vegetables", "250", "g", "8", "0.07", "Carrot, beans, cauliflower, peas", "vegetable", "veg"),
                            ing("Onion", "100", "g", "10", "0.04", "Fried birista & gravy base", "onion"),
                            ing("Oil", "50", "ml", "0", "0.16", "Refined cooking oil / ghee", "oil", "ghee"),
                            ing("Curd", "75", "g", "0", "0.09", "Spiced dum yogurt base", "curd", "yogurt", "dahi"),
                            ing("Spices & Herbs", "30", "g", "0", "0.60", "Whole spices, ginger-garlic, mint, coriander", "spice", "masala", "herb")
                    ));
        }

        if (name.contains("butter chicken")) {
            return new EstimatedTemplate(BigDecimal.ONE, "kg", "BATCH_PRODUCTION",
                    "Estimated 1 kg butter chicken batch",
                    List.of(
                            ing("Chicken Boneless", "400", "g", "8", "0.32", "Tandoor-charred tikka pieces", "chicken"),
                            ing("Tomato", "250", "g", "5", "0.05", "Rich makhani puree", "tomato"),
                            ing("Butter", "65", "g", "0", "0.52", "White/salted finishing butter", "butter"),
                            ing("Fresh Cream", "65", "ml", "0", "0.24", "Makhani enrichment", "cream"),
                            ing("Onion", "80", "g", "10", "0.04", "Sauteed base aromatics", "onion"),
                            ing("Spices & Cashew", "45", "g", "0", "0.65", "Cashew paste, kasuri methi, kashmiri chilli", "spice", "cashew", "masala")
                    ));
        }

        if (name.contains("paneer") && (name.contains("butter") || name.contains("masala") || name.contains("kadai") || name.contains("palak") || name.contains("curry") || cat.contains("main"))) {
            return new EstimatedTemplate(BigDecimal.ONE, "kg", "BATCH_PRODUCTION",
                    "Estimated 1 kg paneer curry batch",
                    List.of(
                            ing("Paneer", "320", "g", "3", "0.38", "Fresh malai paneer cubes", "paneer"),
                            ing("Tomato", "240", "g", "5", "0.05", "Silky tomato gravy base", "tomato"),
                            ing("Onion", "110", "g", "10", "0.04", "Gravy onion paste", "onion"),
                            ing("Butter", "50", "g", "0", "0.52", "Butter finish", "butter"),
                            ing("Fresh Cream", "55", "ml", "0", "0.24", "Rich dairy cream", "cream"),
                            ing("Spices & Cashew", "40", "g", "0", "0.62", "Cashew paste, garam masala, kasuri methi", "spice", "cashew", "masala")
                    ));
        }

        if (name.contains("fries")) {
            return new EstimatedTemplate(BigDecimal.ONE, "servings", "MADE_TO_ORDER",
                    "Estimated single portion crispy fries",
                    List.of(
                            ing("Potato", "220", "g", "12", "0.04", "Baton-cut par-fried potatoes", "potato", "aloo"),
                            ing("Cooking Oil", "35", "ml", "0", "0.16", "Deep frying oil absorption", "oil"),
                            ing("Seasoning & Salt", "10", "g", "0", "0.45", "Chaat/peri-peri seasoning & dip", "salt", "spice", "seasoning")
                    ));
        }

        if (name.contains("naan") || name.contains("roti") || name.contains("kulcha") || name.contains("paratha") || cat.contains("bread")) {
            boolean wheat = name.contains("roti") || name.contains("wheat") || name.contains("phulka");
            List<TemplateIngredient> list = new ArrayList<>();
            list.add(ing(wheat ? "Wheat Flour" : "Refined Flour (Maida)", "90", "g", "3", "0.05", "Rested tandoor dough ball", "flour", "maida", "atta", "wheat"));
            if (name.contains("butter") || name.contains("naan") || name.contains("paratha")) {
                list.add(ing("Butter", "15", "g", "0", "0.52", "Brushed melted butter", "butter", "ghee"));
            }
            if (name.contains("garlic")) {
                list.add(ing("Garlic & Coriander", "10", "g", "10", "0.25", "Finely chopped garlic topping", "garlic", "coriander"));
            }
            list.add(ing("Curd & Salt", "15", "g", "0", "0.09", "Dough tenderizer", "curd", "milk", "salt"));
            return new EstimatedTemplate(BigDecimal.ONE, "pcs", "MADE_TO_ORDER",
                    "Estimated single Indian bread piece", list);
        }

        if (name.contains("dosa") || name.contains("idli") || name.contains("uttapam") || name.contains("vada")) {
            List<TemplateIngredient> list = new ArrayList<>();
            list.add(ing("Dosa / Idli Batter", "180", "g", "2", "0.06", "Fermented rice-urad batter", "batter", "rice"));
            if (name.contains("masala")) {
                list.add(ing("Potato Masala", "95", "g", "8", "0.06", "Spiced potato-onion filling", "potato", "onion"));
            }
            list.add(ing("Cooking Oil / Ghee", "18", "ml", "0", "0.18", "Tawa roasting fat", "oil", "ghee"));
            list.add(ing("Chutney & Sambar Prep", "60", "g", "0", "0.09", "Coconut chutney & sambar accompaniment", "coconut", "dal", "spice"));
            return new EstimatedTemplate(BigDecimal.ONE, "servings", "MADE_TO_ORDER",
                    "Estimated single South Indian serving", list);
        }

        if (name.contains("manchurian") || name.contains("gobi")) {
            return new EstimatedTemplate(BigDecimal.ONE, "servings", "MADE_TO_ORDER",
                    "Estimated Indo-Chinese cauliflower starter",
                    List.of(
                            ing("Cauliflower (Gobi)", "180", "g", "15", "0.06", "Blanched florets", "gobi", "cauliflower", "vegetable"),
                            ing("Flour & Cornflour", "45", "g", "2", "0.06", "Crispy batter coating", "flour", "corn", "maida"),
                            ing("Onion & Capsicum", "55", "g", "8", "0.06", "Wok aromatics", "onion", "capsicum"),
                            ing("Cooking Oil", "40", "ml", "0", "0.16", "Frying & wok toss", "oil"),
                            ing("Sauces & Spices", "30", "g", "0", "0.35", "Soy, chilli, garlic-ginger paste", "sauce", "spice", "garlic")
                    ));
        }

        if (name.contains("tikka") || name.contains("65") || name.contains("kebab") || name.contains("tandoori") || name.contains("chilli")) {
            boolean paneerBased = name.contains("paneer");
            boolean chickenBased = name.contains("chicken") || !paneerBased;
            String mainName = paneerBased ? "Paneer" : (chickenBased ? "Chicken Boneless" : "Mixed Vegetables");
            String mainKey = paneerBased ? "paneer" : (chickenBased ? "chicken" : "vegetable");
            String mainCost = paneerBased ? "0.38" : (chickenBased ? "0.32" : "0.08");
            return new EstimatedTemplate(BigDecimal.ONE, "servings", "MADE_TO_ORDER",
                    "Estimated starter portion",
                    List.of(
                            ing(mainName, "200", "g", "6", mainCost, "Primary starter protein/base", mainKey),
                            ing("Curd & Marinade", "50", "g", "0", "0.09", "Spiced hung curd / batter", "curd", "flour"),
                            ing("Onion & Capsicum", "50", "g", "8", "0.06", "Plating & toss aromatics", "onion", "capsicum"),
                            ing("Cooking Oil / Butter", "25", "ml", "0", "0.18", "Basting / frying", "oil", "butter"),
                            ing("Spices & Lemon", "20", "g", "0", "0.55", "Tikka masala, ginger-garlic, chaat masala", "spice", "masala")
                    ));
        }

        if (name.contains("dal")) {
            return new EstimatedTemplate(BigDecimal.ONE, "kg", "BATCH_PRODUCTION",
                    "Estimated 1 kg lentil dal batch",
                    List.of(
                            ing("Yellow Lentils / Urad Dal", "240", "g", "2", "0.13", "Slow-simmered lentils", "dal", "lentil"),
                            ing("Tomato", "120", "g", "5", "0.05", "Tadka tomato base", "tomato"),
                            ing("Onion", "90", "g", "10", "0.04", "Tadka onion", "onion"),
                            ing("Butter / Ghee", "45", "g", "0", "0.50", "Tempering & finish", "butter", "ghee", "oil"),
                            ing("Spices & Garlic", "25", "g", "0", "0.50", "Cumin, asafoetida, garlic, chilli", "spice", "garlic")
                    ));
        }

        if (name.contains("noodles") || name.contains("fried rice") || name.contains("pasta")) {
            boolean chicken = name.contains("chicken");
            List<TemplateIngredient> list = new ArrayList<>();
            list.add(ing(name.contains("pasta") ? "Pasta" : (name.contains("rice") ? "Rice" : "Noodles"),
                    "210", "g", "2", "0.10", "Al-dente boiled base", "rice", "noodle", "pasta"));
            if (chicken) {
                list.add(ing("Chicken Boneless", "90", "g", "6", "0.32", "Wok seared strips", "chicken"));
            }
            list.add(ing("Mixed Vegetables", "85", "g", "8", "0.07", "Cabbage, carrot, capsicum, spring onion", "vegetable", "onion", "capsicum"));
            list.add(ing("Cooking Oil & Sauces", "30", "ml", "0", "0.20", "Oil, soy/tomato/chilli sauce", "oil", "sauce"));
            list.add(ing("Spices & Garlic", "15", "g", "0", "0.45", "Wok aromatics & seasoning", "spice", "garlic"));
            return new EstimatedTemplate(BigDecimal.ONE, "servings", "MADE_TO_ORDER",
                    "Estimated wok/pasta single serving", list);
        }

        if (combined.contains("drink") || combined.contains("beverage") || combined.contains("lassi")
                || combined.contains("shake") || combined.contains("mojito") || combined.contains("tea")
                || combined.contains("coffee") || combined.contains("juice") || combined.contains("soda")) {
            boolean dairy = name.contains("lassi") || name.contains("shake") || name.contains("coffee") || name.contains("chai") || name.contains("tea");
            return new EstimatedTemplate(BigDecimal.ONE, "servings", "MADE_TO_ORDER",
                    "Estimated single beverage serving",
                    List.of(
                            ing(dairy ? "Milk / Curd" : "Chilled Soda / Base", "200", "ml", "2", dairy ? "0.07" : "0.05", "Primary beverage base", "milk", "curd", "soda"),
                            ing("Syrup / Flavoring / Mix", "35", "ml", "0", "0.35", "Tea/coffee/fruit/mint extract", "syrup", "coffee", "tea", "sugar"),
                            ing("Sugar & Garnish", "20", "g", "0", "0.15", "Sweetener & lemon/mint garnish", "sugar", "lemon")
                    ));
        }

        if (combined.contains("dessert") || combined.contains("sweet") || name.contains("jamun")
                || name.contains("brownie") || name.contains("ice cream") || name.contains("kheer") || name.contains("halwa")) {
            return new EstimatedTemplate(BigDecimal.ONE, "servings", "MADE_TO_ORDER",
                    "Estimated single dessert portion",
                    List.of(
                            ing("Milk / Khoya / Dessert Base", "120", "g", "3", "0.28", "Primary dessert base", "milk", "khoya", "cream"),
                            ing("Sugar / Syrup", "45", "g", "0", "0.06", "Sugar syrup / sweetener", "sugar"),
                            ing("Ghee & Dry Fruits", "20", "g", "0", "0.60", "Ghee, pistachio, cardamom", "ghee", "butter", "nut")
                    ));
        }

        if (name.contains("soup") || name.contains("salad")) {
            return new EstimatedTemplate(BigDecimal.ONE, "servings", "MADE_TO_ORDER",
                    "Estimated fresh soup/salad bowl",
                    List.of(
                            ing("Vegetables & Greens", "160", "g", "10", "0.07", "Fresh seasonal vegetables", "vegetable", "tomato", "onion"),
                            ing("Stock / Dressing / Cream", "60", "ml", "0", "0.18", "Seasoned broth or dressing", "cream", "oil"),
                            ing("Herbs & Spices", "12", "g", "0", "0.45", "Pepper, herbs, croutons", "spice", "salt")
                    ));
        }

        if (cat.contains("main") || cat.contains("curry") || name.contains("masala") || name.contains("curry")) {
            boolean chicken = name.contains("chicken");
            return new EstimatedTemplate(BigDecimal.ONE, "kg", "BATCH_PRODUCTION",
                    "Estimated 1 kg restaurant main course curry",
                    List.of(
                            ing(chicken ? "Chicken" : "Main Base Ingredient", "350", "g", "6", chicken ? "0.32" : "0.24", "Primary curry protein/vegetable", chicken ? "chicken" : "paneer", "vegetable"),
                            ing("Onion & Tomato Gravy", "300", "g", "8", "0.05", "Slow-cooked onion-tomato masala", "onion", "tomato"),
                            ing("Cooking Oil / Butter", "55", "ml", "0", "0.22", "Curry fat base", "oil", "butter"),
                            ing("Spices & Aromatics", "40", "g", "0", "0.58", "Ginger-garlic, whole & ground spices", "spice", "masala")
                    ));
        }

        // Generic sensible single-serving dish template
        return new EstimatedTemplate(BigDecimal.ONE, "servings", "MADE_TO_ORDER",
                "Estimated dish serving based on menu category",
                List.of(
                        ing("Primary Ingredient Base", "180", "g", "5", "0.18", "Core dish ingredient", "chicken", "paneer", "vegetable", "rice", "potato"),
                        ing("Onion & Aromatics", "60", "g", "8", "0.05", "Onion, tomato, ginger-garlic", "onion", "tomato"),
                        ing("Cooking Oil", "25", "ml", "0", "0.16", "Cooking medium", "oil", "butter"),
                        ing("Spices & Seasoning", "15", "g", "0", "0.50", "House spice blend", "spice", "salt", "masala")
                ));
    }

    static InvMaterial findBestMatchingMaterial(TemplateIngredient ing, List<InvMaterial> materials) {
        if (materials == null || materials.isEmpty() || ing == null) {
            return null;
        }
        String ingName = ing.name().toLowerCase(Locale.ROOT);
        for (InvMaterial m : materials) {
            if (m.getName() != null && m.getName().trim().equalsIgnoreCase(ing.name())) {
                return m;
            }
        }
        for (InvMaterial m : materials) {
            if (m.getName() == null) continue;
            String mName = m.getName().trim().toLowerCase(Locale.ROOT);
            if (mName.contains(ingName) || ingName.contains(mName)) {
                return m;
            }
        }
        for (String kw : ing.matchKeywords()) {
            String k = kw.toLowerCase(Locale.ROOT);
            for (InvMaterial m : materials) {
                if (m.getName() != null && m.getName().toLowerCase(Locale.ROOT).contains(k)) {
                    return m;
                }
            }
        }
        return null;
    }

    static BigDecimal resolveRealUnitCost(InvMaterial mat) {
        if (mat == null) return BigDecimal.ZERO;
        if (mat.getAverageCost() != null && mat.getAverageCost().compareTo(BigDecimal.ZERO) > 0) {
            return mat.getAverageCost();
        }
        if (mat.getPurchasePrice() != null && mat.getPurchasePrice().compareTo(BigDecimal.ZERO) > 0) {
            BigDecimal factor = mat.getConversionFactor() != null && mat.getConversionFactor().compareTo(BigDecimal.ZERO) > 0
                    ? mat.getConversionFactor() : BigDecimal.ONE;
            return mat.getPurchasePrice().divide(factor, 4, RoundingMode.HALF_UP);
        }
        return BigDecimal.ZERO;
    }

    private static TemplateIngredient ing(String name, String qty, String unit, String prepLossPct, String demoPrice, String notes, String... keywords) {
        return new TemplateIngredient(
                name,
                new BigDecimal(qty),
                unit,
                new BigDecimal(prepLossPct),
                new BigDecimal(demoPrice),
                notes,
                Arrays.asList(keywords)
        );
    }
}

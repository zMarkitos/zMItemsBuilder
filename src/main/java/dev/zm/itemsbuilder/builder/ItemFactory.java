package dev.zm.itemsbuilder.builder;

import dev.zm.itemsbuilder.zMItemsBuilder;
import dev.zm.itemsbuilder.config.LanguageManager;
import dev.zm.itemsbuilder.builder.model.ItemBehaviorFlag;
import dev.zm.itemsbuilder.builder.model.EnchantLevelRule;
import dev.zm.itemsbuilder.builder.model.ItemDefinition;
import dev.zm.itemsbuilder.builder.model.ItemMode;
import dev.zm.itemsbuilder.util.ItemResolver;
import dev.zm.itemsbuilder.util.ItemFlagStore;
import dev.zm.itemsbuilder.util.ItemIdentityStore;
import dev.zm.itemsbuilder.util.PlaceholderUtils;
import dev.zm.itemsbuilder.util.HeadTextureUtils;
import dev.zm.itemsbuilder.util.ItemEffectsStore;
import dev.zm.itemsbuilder.util.TextUtils;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.kyori.adventure.text.Component;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.Color;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import dev.zm.itemsbuilder.builder.model.AttributeSettings;
import dev.zm.itemsbuilder.builder.model.PotionEffectRule;
import dev.zm.itemsbuilder.builder.model.PotionEffectSettings;
import java.util.UUID;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.OfflinePlayer;

public final class ItemFactory {

    private final zMItemsBuilder plugin;
    private final LanguageManager languageManager;

    public ItemFactory(zMItemsBuilder plugin, LanguageManager languageManager) {
        this.plugin = plugin;
        this.languageManager = languageManager;
    }

    public List<ItemStack> create(ItemDefinition definition, ItemBuildContext context) {
        ItemBuildContext effectiveContext = resolveEffectiveContext(definition, context);
        List<ItemStack> items = new ArrayList<>();
        ItemMode mode = definition.mode();
        if (mode == ItemMode.ARMOR_SET) {
            if (definition.baseMaterial() == null || definition.baseMaterial().isBlank()) {
                plugin.getLogger().warning(
                        "Missing base material (material/base-material) for armor set item: " + definition.id());
                return items;
            }
            for (ArmorPiece piece : selectedArmorPieces(definition)) {
                String fullName = definition.baseMaterial() + "_" + piece.suffix();
                ItemResolver.material(fullName)
                        .map(material -> createConfiguredItem(material, definition, effectiveContext, piece.name()))
                        .ifPresent(items::add);
            }
            return items;
        }
        if (mode == ItemMode.TOOL_SET) {
            if (definition.baseMaterial() == null || definition.baseMaterial().isBlank()) {
                plugin.getLogger().warning(
                        "Missing base material (material/base-material) for tool set item: " + definition.id());
                return items;
            }
            for (ToolPiece piece : selectedToolPieces(definition)) {
                String fullName = definition.baseMaterial() + "_" + piece.suffix();
                ItemResolver.material(fullName)
                        .map(material -> createConfiguredItem(material, definition, effectiveContext, piece.name()))
                        .ifPresent(items::add);
            }
            return items;
        }

        if (definition.material() == null || definition.material().isBlank()) {
            plugin.getLogger().warning("Missing material for single item: " + definition.id());
            return items;
        }

        ItemResolver.material(definition.material())
                .map(material -> createConfiguredItem(material, definition, effectiveContext, null))
                .ifPresentOrElse(
                        items::add,
                        () -> plugin.getLogger().warning(
                                "Invalid material for item: " + definition.id() + " -> " + definition.material()));
        return items;
    }

    private ItemBuildContext resolveEffectiveContext(ItemDefinition definition, ItemBuildContext context) {
        String itemRarity = definition.rarity();
        if (itemRarity == null || itemRarity.isBlank()) {
            return context;
        }
        return context.withRarityText(plugin.itemsConfig().resolveRarity(itemRarity));
    }

    private ItemStack createConfiguredItem(Material material, ItemDefinition definition, ItemBuildContext context,
            String pieceKey) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();

        applyHeadTexture(meta, material, definition, context);
        Map<String, Integer> validEnchantments = applyEnchantments(
                meta,
                definition.enchantments(),
                definition.enchantSlots(),
                definition.glow(),
                context.level(),
                pieceKey);
        applyBehaviorFlags(meta, definition.behaviorFlags());
        Map<String, Double> resolvedAttributes = applyAttributes(meta, definition.attributes(), pieceKey, material,
                context.level());
        Map<String, PotionEffectSettings> resolvedEffects = applyPotionEffects(meta, definition.customEffects(),
                context.level());
        Map<String, String> placeholders = basePlaceholders(material, definition, context, pieceKey);
        addAttributePlaceholders(placeholders, resolvedAttributes);
        addEffectPlaceholders(placeholders, resolvedEffects, plugin.settings().useRomanNumerals());
        String displayNameTemplate = definition.displayName();
        if (displayNameTemplate == null || displayNameTemplate.isBlank()) {
            org.bukkit.configuration.ConfigurationSection esthetic = plugin.itemsConfig().getEstheticSection();
            displayNameTemplate = esthetic != null
                    ? esthetic.getString("name-template",
                            esthetic.getString("name-format", "{primary_color}{item_type}"))
                    : "{primary_color}{item_type}";
        }
        String resolvedDisplayName = applyGradients(
                PlaceholderUtils.replace(displayNameTemplate, placeholders,
                        plugin.papiHook(), context.player()),
                context.prefixGradientColors());
        meta.displayName(TextUtils.toItemComponent(resolvedDisplayName));
        meta.lore(buildLore(definition, context, placeholders, validEnchantments));

        if (definition.amount() > 1) {
            item.setAmount(definition.amount());
        }
        if (definition.unbreakable()) {
            meta.setUnbreakable(true);
        }
        if (definition.customModelData() != null) {
            applyCustomModelData(meta, definition.customModelData());
        }
        ItemIdentityStore.writeSourceKey(plugin, meta, definition.sourceKey());
        if (definition.itemIdentifier() != null) {
            ItemIdentityStore.write(plugin, meta, definition.itemIdentifier());
        }
        applyItemFlags(meta, definition.itemFlags());

        item.setItemMeta(meta);

        if (definition.itemIdentifier() != null) {
            int maxUses = plugin.itemDataStore().getMaxUses(definition.itemIdentifier());
            if (maxUses > 0) {
                dev.zm.itemsbuilder.listener.ItemActionListener actionListener = plugin.itemActionListener();
                if (actionListener != null) {
                    List<dev.zm.itemsbuilder.listener.ItemActionListener.LoreTemplateLine> templates = actionListener
                            .detectLoreTemplates(item);
                    if (templates.isEmpty()) {
                        actionListener.stampUses(item, maxUses);
                    } else {
                        actionListener.stampUsesWithLore(item, maxUses, templates);
                    }
                }
            }
        }

        return item;
    }

    private Map<String, Double> applyAttributes(ItemMeta meta, List<AttributeSettings> attributes, String pieceKey,
            Material material, int level) {
        if (attributes == null || attributes.isEmpty()) {
            return java.util.Collections.emptyMap();
        }

        // Restore default modifiers of the material.
        // Minecraft clears all vanilla attributes across the item as soon as a custom
        // modifier is injected.
        try {
            com.google.common.collect.Multimap<Attribute, AttributeModifier> existing = meta.getAttributeModifiers();
            if (existing == null || existing.isEmpty()) {
                for (org.bukkit.inventory.EquipmentSlot defaultSlot : org.bukkit.inventory.EquipmentSlot.values()) {
                    com.google.common.collect.Multimap<Attribute, AttributeModifier> defaultModifiers = material
                            .getDefaultAttributeModifiers(defaultSlot);
                    if (defaultModifiers != null) {
                        for (java.util.Map.Entry<Attribute, AttributeModifier> entry : defaultModifiers.entries()) {
                            meta.addAttributeModifier(entry.getKey(), entry.getValue());
                        }
                    }
                }
            }
        } catch (Exception ignored) {
        }

        Map<String, Double> resolved = new LinkedHashMap<>();
        for (AttributeSettings attrConfig : attributes) {
            if (attrConfig == null) {
                continue;
            }
            String attrName = attrConfig.attribute().toUpperCase(java.util.Locale.ROOT);
            Attribute attribute = null;
            try {
                attribute = Attribute.valueOf(attrName);
            } catch (IllegalArgumentException e1) {
                try {
                    attribute = Attribute.valueOf("GENERIC_" + attrName);
                } catch (IllegalArgumentException e2) {
                    plugin.getLogger().warning("Invalid attribute configuration: " + attrConfig.attribute());
                    continue;
                }
            }

            try {
                String opName = attrConfig.operation().toUpperCase(java.util.Locale.ROOT);
                Object slotGroup = parseSlotGroup(attrConfig.slot(), pieceKey);

                // Filter attributes to only apply to the relevant piece
                if (pieceKey != null && attrConfig.slot() != null
                        && !attrConfig.slot().equalsIgnoreCase("ALL")
                        && !attrConfig.slot().equalsIgnoreCase("ANY")) {
                    Object pieceSlot = parseSlotFromPiece(pieceKey);
                    if (slotGroup != null && !slotGroup.equals(pieceSlot)) {
                        continue;
                    }
                }

                double amount = attrConfig.amount() == null ? 0.0D : attrConfig.amount().resolve(level, 0.0D);
                AttributeModifier modifier = buildAttributeModifierCompat(plugin, attrName, amount, opName, slotGroup);
                if (modifier != null) {
                    meta.addAttributeModifier(attribute, modifier);
                    if (attrConfig.id() != null && !attrConfig.id().isBlank()) {
                        resolved.put(attrConfig.id(), amount);
                    }
                }
            } catch (IllegalArgumentException e) {
                plugin.getLogger().warning(e.getMessage());
            }
        }

        return resolved.isEmpty() ? java.util.Collections.emptyMap() : java.util.Collections.unmodifiableMap(resolved);
    }

    private Object parseSlotGroup(String rawSlot, String pieceKey) {
        if (rawSlot == null || rawSlot.isBlank() || rawSlot.equalsIgnoreCase("ALL")
                || rawSlot.equalsIgnoreCase("ANY")) {
            if (pieceKey != null) {
                return parseSlotFromPiece(pieceKey);
            }
            return getSlotGroupCompat("ANY");
        }

        String slotUpper = rawSlot.toUpperCase(java.util.Locale.ROOT);
        // Map common intuitive aliases to official group names
        String mappedSlot = switch (slotUpper) {
            case "HELMET" -> "HEAD";
            case "CHESTPLATE" -> "CHEST";
            case "LEGGINGS" -> "LEGS";
            case "BOOTS" -> "FEET";
            default -> slotUpper;
        };

        try {
            Object group = getSlotGroupCompat(mappedSlot);
            return group != null ? group : getSlotGroupCompat("ANY");
        } catch (Exception e) {
            return getSlotGroupCompat("ANY");
        }
    }

    private Object parseSlotFromPiece(String pieceKey) {
        String key = pieceKey.toUpperCase(java.util.Locale.ROOT);
        return switch (key) {
            case "HELMET" -> getSlotGroupCompat("HEAD");
            case "CHESTPLATE" -> getSlotGroupCompat("CHEST");
            case "LEGGINGS" -> getSlotGroupCompat("LEGS");
            case "BOOTS" -> getSlotGroupCompat("FEET");
            case "SWORD", "AXE", "PICKAXE", "SHOVEL", "HOE", "TOOLS" -> getSlotGroupCompat("MAINHAND");
            default -> getSlotGroupCompat("ANY");
        };
    }

    private Map<String, PotionEffectSettings> applyPotionEffects(ItemMeta meta, List<PotionEffectRule> effects,
            int level) {
        if (effects == null || effects.isEmpty()) {
            ItemEffectsStore.write(plugin, meta, List.of());
            return java.util.Collections.emptyMap();
        }

        Map<String, PotionEffectSettings> resolved = new LinkedHashMap<>();
        List<PotionEffectSettings> resolvedList = new ArrayList<>();
        for (PotionEffectRule rule : effects) {
            if (rule == null) {
                continue;
            }
            PotionEffectSettings settings = rule.resolve(level);
            resolved.put(rule.id(), settings);
            resolvedList.add(settings);
        }

        ItemEffectsStore.write(plugin, meta, resolvedList);

        if (meta instanceof PotionMeta potionMeta) {
            int r = 0, g = 0, b = 0, count = 0;
            for (PotionEffectSettings eff : resolvedList) {
                try {
                    NamespacedKey key = NamespacedKey.minecraft(eff.type().toLowerCase(java.util.Locale.ROOT));
                    PotionEffectType type = null;
                    try {
                        type = Registry.POTION_EFFECT_TYPE.get(key);
                    } catch (Exception | NoSuchFieldError e) {
                    }
                    if (type == null) {
                        type = PotionEffectType.getByKey(key);
                    }
                    if (type == null) {
                        type = PotionEffectType.getByName(eff.type().toUpperCase(java.util.Locale.ROOT));
                    }
                    if (type != null) {
                        PotionEffect potionEffect = new PotionEffect(type, eff.durationTicks(), eff.amplifier());
                        potionMeta.addCustomEffect(potionEffect, true);

                        // Mix colors based on effects
                        Color effectColor = type.getColor();
                        r += effectColor.getRed();
                        g += effectColor.getGreen();
                        b += effectColor.getBlue();
                        count++;
                    } else {
                        plugin.getLogger().warning("Invalid potion effect type: " + eff.type());
                    }
                } catch (Exception e) {
                    plugin.getLogger().warning("Error applying potion effect: " + eff.type());
                }
            }

            // Apply the blended color
            if (count > 0) {
                potionMeta.setColor(Color.fromRGB(r / count, g / count, b / count));
            }
        }

        return resolved.isEmpty() ? java.util.Collections.emptyMap() : java.util.Collections.unmodifiableMap(resolved);
    }

    private void applyHeadTexture(ItemMeta meta, Material material, ItemDefinition definition,
            ItemBuildContext context) {
        if (material != Material.PLAYER_HEAD) {
            return;
        }
        if (!(meta instanceof SkullMeta skullMeta)) {
            return;
        }

        String base64 = resolveHeadBase64(definition, context);
        if (base64 == null || base64.isBlank()) {
            return;
        }
        if (!HeadTextureUtils.applyBase64Texture(skullMeta, base64)) {
            plugin.getLogger().warning("Invalid head texture for item: " + definition.id());
        }
    }

    private String resolveHeadBase64(ItemDefinition definition, ItemBuildContext context) {
        if (definition.headBase64() != null && !definition.headBase64().isBlank()) {
            return definition.headBase64();
        }
        org.bukkit.configuration.ConfigurationSection heads = plugin.itemsConfig().getHeadsTextureSection();
        if (definition.headTextureKey() != null && !definition.headTextureKey().isBlank()) {
            String configured = heads != null ? heads.getString(definition.headTextureKey()) : null;
            if (configured != null && !configured.isBlank()) {
                return configured;
            }
            // Allow using a direct base64 value via `head:` as a shortcut.
            String raw = definition.headTextureKey().trim();
            if (raw.regionMatches(true, 0, "http", 0, 4)) {
                return raw;
            }
            return looksLikeBase64(raw) ? raw : null;
        }
        if (context.headTextureKey() != null && !context.headTextureKey().isBlank()) {
            String configured = heads != null ? heads.getString(context.headTextureKey()) : null;
            if (configured != null && !configured.isBlank()) {
                return configured;
            }
            String raw = context.headTextureKey().trim();
            if (raw.regionMatches(true, 0, "http", 0, 4)) {
                return raw;
            }
            return looksLikeBase64(raw) ? raw : null;
        }

        // Intuitive fallback: if `heads-texture.<kitId>` exists, use it without forcing
        // `kits.<kit>.head`.
        String byKitId = heads != null ? heads.getString(context.kitId()) : null;
        if (byKitId != null && !byKitId.isBlank()) {
            return byKitId;
        }
        return null;
    }

    private boolean looksLikeBase64(String value) {
        if (value == null) {
            return false;
        }
        String trimmed = value.trim();
        if (trimmed.length() < 32) {
            return false;
        }
        // Very light heuristic: avoid treating keys like "level_1" as base64.
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z')
                    || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9')
                    || c == '+' || c == '/' || c == '=';
            if (!ok) {
                return false;
            }
        }
        return true;
    }

    private void addAttributePlaceholders(Map<String, String> placeholders, Map<String, Double> resolvedAttributes) {
        if (placeholders == null) {
            return;
        }

        // Fill placeholders from actually-applied attributes first.
        if (resolvedAttributes != null && !resolvedAttributes.isEmpty()) {
            for (Map.Entry<String, Double> entry : resolvedAttributes.entrySet()) {
                String id = entry.getKey();
                if (id == null || id.isBlank()) {
                    continue;
                }
                double amount = entry.getValue() == null ? 0.0D : entry.getValue();
                putAttributePlaceholder(placeholders, id, amount);
            }
        }

        String first = null;
        if (resolvedAttributes != null && !resolvedAttributes.isEmpty()) {
            Map.Entry<String, Double> entry = resolvedAttributes.entrySet().iterator().next();
            if (entry.getKey() != null && !entry.getKey().isBlank()) {
                first = formatAttributeLevel(entry.getKey(), entry.getValue() == null ? 0.0D : entry.getValue());
            }
        }
        if (first != null) {
            placeholders.put("attribute_level", first);
        }
    }

    private void putAttributePlaceholder(Map<String, String> placeholders, String id, double amount) {
        String value = formatAttributeLevel(id, amount);
        placeholders.put("attribute_level:" + id, value);
        placeholders.put("attribute_amount:" + id, stripTrailingZeros(amount));
        placeholders.put("attribute_percent:" + id, formatPercent(amount));
    }

    private void addEffectPlaceholders(Map<String, String> placeholders, Map<String, PotionEffectSettings> effects,
            boolean useRomanNumerals) {
        if (placeholders == null || effects == null || effects.isEmpty()) {
            return;
        }
        String firstLevel = null;
        for (Map.Entry<String, PotionEffectSettings> entry : effects.entrySet()) {
            String id = entry.getKey();
            PotionEffectSettings eff = entry.getValue();
            if (eff == null) {
                continue;
            }
            int level = Math.max(1, eff.amplifier() + 1);
            String levelText = TextUtils.formatLevel(level, useRomanNumerals);
            placeholders.put("effect_level:" + id, levelText);
            placeholders.put("effect_duration:" + id, formatDuration(Math.max(0, eff.durationTicks() / 20)));
            if (firstLevel == null) {
                firstLevel = levelText;
            }
        }
        if (firstLevel != null) {
            placeholders.put("effect_level", firstLevel);
            // Common typo support: {effect_leve}
            placeholders.put("effect_leve", firstLevel);
        }
    }

    private String stripTrailingZeros(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return "0";
        }
        String text = String.valueOf(value);
        if (text.endsWith(".0")) {
            return text.substring(0, text.length() - 2);
        }
        return text;
    }

    private double roundTo(double value, int decimals) {
        if (decimals <= 0) {
            return Math.round(value);
        }
        double scale = Math.pow(10, decimals);
        return Math.round(value * scale) / scale;
    }

    private String formatPercent(double amount) {
        double percent = amount * 100.0D;
        String text = stripTrailingZeros(roundTo(percent, 2));
        return text + "%";
    }

    private String formatAttributeLevel(String id, double amount) {
        if (id != null && isHeartsAttributeId(id)) {
            double hearts = amount / 2.0D;
            return stripTrailingZeros(roundTo(hearts, 4));
        }
        double abs = Math.abs(amount);
        if (abs > 0.0D && abs < 1.0D) {
            return formatPercent(amount);
        }
        return stripTrailingZeros(roundTo(amount, 4));
    }

    private boolean isHeartsAttributeId(String id) {
        String key = id.trim().toLowerCase(java.util.Locale.ROOT);
        return key.equals("max_health")
                || key.equals("attack_damage")
                || key.endsWith(":max_health")
                || key.endsWith(":attack_damage");
    }

    private String formatDuration(int seconds) {
        int s = Math.max(0, seconds);
        int m = s / 60;
        int r = s % 60;
        return m + ":" + (r < 10 ? "0" + r : String.valueOf(r));
    }

    private Map<String, Integer> applyEnchantments(ItemMeta meta, Map<String, EnchantLevelRule> source,
            Map<String, String> enchantSlots, boolean glow, int level, String pieceKey) {
        Map<String, Integer> validEnchantments = new LinkedHashMap<>();
        for (Map.Entry<String, EnchantLevelRule> entry : source.entrySet()) {
            String enchantKey = entry.getKey().toLowerCase(java.util.Locale.ROOT);
            String configuredSlot = enchantSlots == null ? null : enchantSlots.get(enchantKey);
            if (!matchesEnchantSlot(configuredSlot, pieceKey)) {
                continue;
            }
            int enchantLevel = Math.max(1, entry.getValue().resolve(level));
            Optional<Enchantment> enchantment = ItemResolver.enchantment(enchantKey);
            if (enchantment.isPresent()) {
                meta.addEnchant(enchantment.get(), enchantLevel, true);
                validEnchantments.put(enchantKey, enchantLevel);
            }
        }
        if (glow && validEnchantments.isEmpty()) {
            ItemResolver.enchantment("unbreaking").ifPresent(e -> meta.addEnchant(e, 1, true));
        }
        return validEnchantments;
    }

    private boolean matchesEnchantSlot(String configuredSlot, String pieceKey) {
        if (pieceKey == null) {
            return true;
        }
        if (configuredSlot == null || configuredSlot.isBlank()) {
            return true;
        }
        String slot = configuredSlot.trim().toUpperCase(java.util.Locale.ROOT);
        if (slot.equals("ALL") || slot.equals("ANY")) {
            return true;
        }

        String piece = pieceKey.trim().toUpperCase(java.util.Locale.ROOT);
        String normalizedPiece = switch (piece) {
            case "HELMETH", "HEAD" -> "HELMET";
            case "CHEST" -> "CHESTPLATE";
            case "LEGS" -> "LEGGINGS";
            case "FEET" -> "BOOTS";
            case "HAND", "MAINHAND", "TOOLS" -> "MAINHAND";
            case "OFF_HAND" -> "OFFHAND";
            default -> piece;
        };
        String normalizedSlot = switch (slot) {
            case "HELMETH", "HEAD" -> "HELMET";
            case "CHEST" -> "CHESTPLATE";
            case "LEGS" -> "LEGGINGS";
            case "FEET" -> "BOOTS";
            case "HAND", "MAINHAND", "TOOLS" -> "MAINHAND";
            case "OFF_HAND" -> "OFFHAND";
            default -> slot;
        };

        if (normalizedSlot.equals("MAINHAND")) {
            return normalizedPiece.equals("MAINHAND")
                    || normalizedPiece.equals("AXE")
                    || normalizedPiece.equals("HOE")
                    || normalizedPiece.equals("SHOVEL")
                    || normalizedPiece.equals("PICKAXE")
                    || normalizedPiece.equals("SWORD");
        }
        return normalizedSlot.equals(normalizedPiece);
    }

    private List<Component> buildLore(ItemDefinition definition, ItemBuildContext context,
            Map<String, String> placeholders, Map<String, Integer> enchantments) {
        if (definition.loreDefined() && definition.lore().isEmpty()) {
            return List.of();
        }

        org.bukkit.configuration.ConfigurationSection esthetic = plugin.itemsConfig().getEstheticSection();
        List<String> template = definition.loreDefined() ? definition.lore() : null;
        if (template == null || template.isEmpty()) {
            template = esthetic != null ? esthetic.getStringList("lore-template") : List.of();
        }
        String enchantTemplate = esthetic != null ? esthetic.getString("enchant-format", "{enchant_name} {level}")
                : "{enchant_name} {level}";
        boolean useRomanNumerals = plugin.settings().useRomanNumerals();
        boolean useRarity = plugin.getConfig().getBoolean(
                "settings.use-rarity",
                plugin.getConfig().getBoolean("settings.use-raritys", true));
        List<Component> enchantLines = new ArrayList<>();
        for (Map.Entry<String, Integer> entry : enchantments.entrySet()) {
            Map<String, String> enchantPlaceholders = new LinkedHashMap<>(placeholders);
            enchantPlaceholders.put("enchant_name", languageManager.enchantName(entry.getKey()));
            enchantPlaceholders.put("level", TextUtils.formatLevel(entry.getValue(), useRomanNumerals));
            String resolvedEnchantLine = applyGradients(PlaceholderUtils.replace(enchantTemplate, enchantPlaceholders),
                    context.prefixGradientColors());
            enchantLines.add(TextUtils.toItemComponent(resolvedEnchantLine));
        }

        List<Component> lore = new ArrayList<>();
        for (String rawLine : template) {
            if (rawLine.contains("{rarity}") && !useRarity) {
                continue;
            }
            if (rawLine.contains("{enchants}")) {
                lore.addAll(enchantLines);
                continue;
            }
            // Apply internal placeholders first, then PAPI %placeholders%
            String replaced = PlaceholderUtils.replace(rawLine, placeholders,
                    plugin.papiHook(), context.player());
            if (containsUnresolvedAttributeOrEffectPlaceholders(replaced)) {
                continue;
            }
            String resolvedLine = applyGradients(replaced, context.prefixGradientColors());
            lore.add(TextUtils.toItemComponent(resolvedLine));
        }
        return lore;
    }

    private boolean containsUnresolvedAttributeOrEffectPlaceholders(String text) {
        if (text == null || text.isBlank()) {
            return false;
        }
        return text.contains("{attribute_level}")
                || text.contains("{attribute_level:")
                || text.contains("{attribute_amount:")
                || text.contains("{attribute_percent:")
                || text.contains("{effect_level}")
                || text.contains("{effect_level:")
                || text.contains("{effect_duration:")
                || text.contains("{effect_leve}");
    }

    private Map<String, String> basePlaceholders(Material material, ItemDefinition definition, ItemBuildContext context,
            String pieceKey) {
        Map<String, String> placeholders = new LinkedHashMap<>();

        String primary = (context.primaryHex() != null && !context.primaryHex().isEmpty())
                ? stripLeadingHash(context.primaryHex())
                : "FDFF5C";
        String secondary = (context.secondaryHex() != null && !context.secondaryHex().isEmpty())
                ? stripLeadingHash(context.secondaryHex())
                : "FEFF91";

        String rarityText = context.rarityText();
        placeholders.put("rarity", rarityText == null ? "" : rarityText);

        placeholders.put("kit", context.kitId());
        placeholders.put("level", TextUtils.formatLevel(context.level(), plugin.settings().useRomanNumerals()));
        placeholders.put("prefix_item", context.prefixMiniMessage() != null ? context.prefixMiniMessage() : "");
        placeholders.put("prefix_kit", context.prefixMiniMessage() != null ? context.prefixMiniMessage() : "");

        placeholders.put("primary_color", "<#" + primary + ">");
        placeholders.put("secondary_color", "<#" + secondary + ">");
        placeholders.put("color_principal", "<#" + primary + ">");
        placeholders.put("color_secundario", "<#" + secondary + ">");

        placeholders.put("item_id",
                definition.itemIdentifier() == null ? definition.id() : definition.itemIdentifier());
        placeholders.put("item_mode", definition.mode().configKey());
        if (pieceKey != null) {
            placeholders.put("piece", pieceKey.toLowerCase());
        }
        placeholders.put("item_type", itemTypeName(material, definition));
        return placeholders;
    }

    private String itemTypeName(Material material, ItemDefinition definition) {
        if (definition.displayType() != null && !definition.displayType().isBlank()) {
            return definition.displayType();
        }
        String key = material.getKey().getKey();
        String itemTypeKey = resolveItemTypeKey(key);
        return languageManager.itemTypeName(itemTypeKey, TextUtils.humanizeKey(key));
    }

    private String resolveItemTypeKey(String materialKey) {
        if (materialKey.endsWith("_helmet")) {
            return "helmet";
        }
        if (materialKey.endsWith("_chestplate")) {
            return "chestplate";
        }
        if (materialKey.endsWith("_leggings")) {
            return "leggings";
        }
        if (materialKey.endsWith("_boots")) {
            return "boots";
        }
        if (materialKey.endsWith("_sword")) {
            return "sword";
        }
        if (materialKey.endsWith("_pickaxe")) {
            return "pickaxe";
        }
        if (materialKey.endsWith("_axe")) {
            return "axe";
        }
        if (materialKey.endsWith("_shovel")) {
            return "shovel";
        }
        if (materialKey.endsWith("_hoe")) {
            return "hoe";
        }
        if (materialKey.endsWith("_crossbow")) {
            return "crossbow";
        }
        if (materialKey.endsWith("_bow")) {
            return "bow";
        }
        if (materialKey.endsWith("_trident")) {
            return "trident";
        }
        return materialKey;
    }

    private String applyGradients(String input, List<String> gradientColors) {
        return PlaceholderUtils.replaceGradients(input, gradientColors);
    }

    private void applyItemFlags(ItemMeta meta, List<String> flags) {
        if (flags == null || flags.isEmpty()) {
            return;
        }
        EnumSet<ItemFlag> parsedFlags = EnumSet.noneOf(ItemFlag.class);
        boolean hideAll = false;
        for (String flag : flags) {
            if (flag == null || flag.isBlank()) {
                continue;
            }
            if ("HIDE_ALL".equalsIgnoreCase(flag.trim())) {
                hideAll = true;
                continue;
            }
            try {
                parsedFlags.add(ItemFlag.valueOf(flag.toUpperCase(java.util.Locale.ROOT)));
            } catch (IllegalArgumentException ignored) {
                // Ignore unknown flags.
            }
        }
        if (hideAll) {
            parsedFlags.addAll(EnumSet.allOf(ItemFlag.class));
        }
        if (!parsedFlags.isEmpty()) {
            meta.addItemFlags(parsedFlags.toArray(new ItemFlag[0]));
        }
    }

    private void applyBehaviorFlags(ItemMeta meta, List<String> rawFlags) {
        if (rawFlags == null || rawFlags.isEmpty()) {
            return;
        }
        EnumSet<ItemBehaviorFlag> parsed = EnumSet.noneOf(ItemBehaviorFlag.class);
        for (String raw : rawFlags) {
            ItemBehaviorFlag flag = ItemBehaviorFlag.from(raw);
            if (flag != null) {
                parsed.add(flag);
            }
        }
        if (!parsed.isEmpty()) {
            ItemFlagStore.write(plugin, meta, parsed);
        }
    }

    private List<ArmorPiece> selectedArmorPieces(ItemDefinition definition) {
        if (definition.pieces().isEmpty()) {
            return Arrays.asList(ArmorPiece.values());
        }
        List<ArmorPiece> pieces = new ArrayList<>();
        for (String piece : definition.pieces()) {
            ArmorPiece.from(piece).ifPresent(pieces::add);
        }
        return pieces.isEmpty() ? Arrays.asList(ArmorPiece.values()) : pieces;
    }

    private List<ToolPiece> selectedToolPieces(ItemDefinition definition) {
        if (definition.pieces().isEmpty()) {
            return Arrays.asList(ToolPiece.values());
        }
        List<ToolPiece> pieces = new ArrayList<>();
        for (String piece : definition.pieces()) {
            ToolPiece.from(piece).ifPresent(pieces::add);
        }
        return pieces.isEmpty() ? Arrays.asList(ToolPiece.values()) : pieces;
    }

    // --- COMPATIBILITY HELPERS ---
    private Object getSlotGroupCompat(String name) {
        try {
            Class<?> clazz = Class.forName("org.bukkit.inventory.EquipmentSlotGroup");
            return clazz.getMethod("getByName", String.class).invoke(null, name);
        } catch (Exception e) {
            try {
                if (name.equals("ANY"))
                    return null;
                if (name.equals("MAINHAND"))
                    name = "HAND";
                if (name.equals("OFFHAND"))
                    name = "OFF_HAND";
                return org.bukkit.inventory.EquipmentSlot.valueOf(name);
            } catch (Exception ex) {
                return null;
            }
        }
    }

    @SuppressWarnings({ "unchecked", "rawtypes" })
    private AttributeModifier buildAttributeModifierCompat(zMItemsBuilder plugin, String attrName, double amount,
            String opName, Object slot) {
        try {
            // Priority to 1.21 Constructor
            Class<?> opClass = Class.forName("org.bukkit.attribute.AttributeModifier$Operation");
            Object operation = null;
            try {
                operation = Enum.valueOf((Class<Enum>) opClass, opName);
            } catch (Exception e) {
                String mappedOp = switch (opName) {
                    case "ADD_NUMBER", "ADDITION" -> "ADD_VALUE";
                    case "ADD_SCALAR", "MULTIPLY_BASE" -> "ADD_MULTIPLIED_BASE";
                    case "MULTIPLY_SCALAR_1", "MULTIPLY_TOTAL" -> "ADD_MULTIPLIED_TOTAL";
                    default -> null;
                };
                if (mappedOp != null)
                    operation = Enum.valueOf((Class<Enum>) opClass, mappedOp);
            }
            if (operation == null)
                operation = Enum.valueOf((Class<Enum>) opClass, "ADD_VALUE");

            Class<?> slotGroupClass = Class.forName("org.bukkit.inventory.EquipmentSlotGroup");
            NamespacedKey key = new NamespacedKey(plugin,
                    "custom_attr_" + UUID.randomUUID().toString().substring(0, 8));
            java.lang.reflect.Constructor<AttributeModifier> constructor = AttributeModifier.class
                    .getConstructor(NamespacedKey.class, double.class, opClass, slotGroupClass);
            return constructor.newInstance(key, amount, operation, slot);
        } catch (Exception e) {
            // Fallback to 1.20 Constructor
            AttributeModifier.Operation operation = null;
            try {
                operation = AttributeModifier.Operation.valueOf(opName);
            } catch (Exception ex) {
                String mappedOp = switch (opName) {
                    case "ADD_VALUE", "ADDITION" -> "ADD_NUMBER";
                    case "ADD_MULTIPLIED_BASE" -> "ADD_SCALAR";
                    case "ADD_MULTIPLIED_TOTAL" -> "MULTIPLY_SCALAR_1";
                    default -> null;
                };
                if (mappedOp != null)
                    operation = AttributeModifier.Operation.valueOf(mappedOp);
            }
            if (operation == null)
                operation = AttributeModifier.Operation.ADD_NUMBER;

            UUID id = UUID.randomUUID();
            String name = "custom_attr_" + attrName;
            if (slot instanceof org.bukkit.inventory.EquipmentSlot eqSlot) {
                return new AttributeModifier(id, name, amount, operation, eqSlot);
            } else {
                return new AttributeModifier(id, name, amount, operation);
            }
        }
    }

    private void applyCustomModelData(ItemMeta meta, int value) {
        try {
            java.lang.reflect.Method getter = meta.getClass().getMethod("getCustomModelDataComponent");
            Object component = getter.invoke(meta);
            java.lang.reflect.Method getFloats = component.getClass().getMethod("getFloats");
            @SuppressWarnings("unchecked")
            java.util.List<Float> floats = (java.util.List<Float>) getFloats.invoke(component);
            floats.clear();
            floats.add((float) value);
            java.lang.reflect.Method setter = meta.getClass().getMethod("setCustomModelDataComponent",
                    component.getClass().getInterfaces()[0]);
            setter.invoke(meta, component);
        } catch (Exception e) {
            try {
                java.lang.reflect.Method legacy = meta.getClass().getMethod("setCustomModelData", Integer.class);
                legacy.invoke(meta, value);
            } catch (Exception ex) {
                plugin.getLogger().warning("Could not apply custom model data " + value + ": " + ex.getMessage());
            }
        }
    }

    private static String stripLeadingHash(String hex) {
        if (hex == null)
            return "";
        return hex.startsWith("#") ? hex.substring(1) : hex;
    }

    private enum ArmorPiece {
        HELMET("HELMET", "helmet"),
        CHESTPLATE("CHESTPLATE", "chestplate"),
        LEGGINGS("LEGGINGS", "leggings"),
        BOOTS("BOOTS", "boots");

        private final String suffix;
        private final String key;

        ArmorPiece(String suffix, String key) {
            this.suffix = suffix;
            this.key = key;
        }

        String suffix() {
            return suffix;
        }

        static Optional<ArmorPiece> from(String raw) {
            if (raw == null) {
                return Optional.empty();
            }
            return Arrays.stream(values())
                    .filter(piece -> piece.key.equalsIgnoreCase(raw) || piece.name().equalsIgnoreCase(raw))
                    .findFirst();
        }
    }

    private enum ToolPiece {
        AXE("AXE", "axe"),
        HOE("HOE", "hoe"),
        SHOVEL("SHOVEL", "shovel"),
        PICKAXE("PICKAXE", "pickaxe");

        private final String suffix;
        private final String key;

        ToolPiece(String suffix, String key) {
            this.suffix = suffix;
            this.key = key;
        }

        String suffix() {
            return suffix;
        }

        static Optional<ToolPiece> from(String raw) {
            if (raw == null) {
                return Optional.empty();
            }
            return Arrays.stream(values())
                    .filter(piece -> piece.key.equalsIgnoreCase(raw) || piece.name().equalsIgnoreCase(raw))
                    .findFirst();
        }
    }
}

package dev.zm.itemsbuilder.builder.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public record ItemDefinition(
    String id,
    ItemMode mode,
    String material,
    String baseMaterial,
    String headTextureKey,
    String headBase64,
    String displayName,
    String displayType,
    String rarity,
    List<String> lore,
    boolean loreDefined,
    Map<String, EnchantLevelRule> enchantments,
    Map<String, String> enchantSlots,
    int amount,
    boolean unbreakable,
    boolean glow,
    Integer customModelData,
    String itemIdentifier,  // user-facing id_item (null when not explicitly configured)
    String sourceKey,       // internal config key (always set; used for copy/lookup)
    List<String> itemFlags,
    List<String> behaviorFlags,
    List<String> pieces,
    List<PotionEffectRule> customEffects,
    List<AttributeSettings> attributes
) {

    public ItemDefinition {
        rarity = (rarity == null || rarity.trim().isEmpty()) ? null : rarity.trim();
        lore = lore == null ? Collections.emptyList() : Collections.unmodifiableList(new ArrayList<>(lore));
        enchantments = enchantments == null
            ? Collections.emptyMap()
            : Collections.unmodifiableMap(new LinkedHashMap<>(enchantments));
        enchantSlots = enchantSlots == null
            ? Collections.emptyMap()
            : Collections.unmodifiableMap(new LinkedHashMap<>(enchantSlots));
        itemIdentifier = normalizeIdentifier(itemIdentifier);
        sourceKey = normalizeIdentifier(sourceKey);
        itemFlags = itemFlags == null ? Collections.emptyList() : Collections.unmodifiableList(new ArrayList<>(itemFlags));
        behaviorFlags = behaviorFlags == null ? Collections.emptyList() : Collections.unmodifiableList(new ArrayList<>(behaviorFlags));
        pieces = pieces == null ? Collections.emptyList() : Collections.unmodifiableList(new ArrayList<>(pieces));
        customEffects = customEffects == null ? Collections.emptyList() : Collections.unmodifiableList(new ArrayList<>(customEffects));
        attributes = attributes == null ? Collections.emptyList() : Collections.unmodifiableList(new ArrayList<>(attributes));
    }

    private static String normalizeIdentifier(String raw) {
        if (raw == null) return null;
        String normalized = raw.trim().toLowerCase(java.util.Locale.ROOT);
        return normalized.isEmpty() ? null : normalized;
    }
}

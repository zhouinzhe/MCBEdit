package com.bedrockeditor.ui

import com.bedrockeditor.bridge.EnchantmentDef

/**
 * Minecraft Bedrock Edition (1.21–26.x) legal enchantment compatibility & mutual-exclusion engine.
 * Used when the user toggles "仅限合法附魔" ON in InventoryEditorScreen (e.g., Sharpness allowed on
 * Swords/Axes/Spears, disallowed on Bows; Power/Flame/Infinity allowed on Bows only).
 */
object EnchantmentRules {

    private val SWORD_ENCHANTS = setOf(9, 10, 11, 12, 13, 14, 17, 26, 28)
    private val AXE_ENCHANTS = setOf(9, 10, 11, 15, 16, 17, 18, 26, 28)
    private val DIGGER_ENCHANTS = setOf(15, 16, 17, 18, 26, 28) // Pickaxe, Shovel, Hoe
    private val BOW_ENCHANTS = setOf(17, 19, 20, 21, 22, 26, 28)
    private val CROSSBOW_ENCHANTS = setOf(17, 26, 28, 33, 34, 35)
    private val TRIDENT_ENCHANTS = setOf(17, 26, 28, 29, 30, 31, 32)
    private val MACE_ENCHANTS = setOf(10, 11, 13, 17, 26, 28, 38, 39, 40)
    private val SPEAR_ENCHANTS = setOf(9, 10, 11, 12, 13, 14, 17, 26, 28)
    private val HELMET_ENCHANTS = setOf(0, 1, 3, 4, 5, 6, 8, 17, 26, 27, 28)
    private val CHESTPLATE_ENCHANTS = setOf(0, 1, 3, 4, 5, 17, 26, 27, 28)
    private val LEGGINGS_ENCHANTS = setOf(0, 1, 3, 4, 5, 17, 26, 27, 28, 37)
    private val BOOTS_ENCHANTS = setOf(0, 1, 2, 3, 4, 5, 7, 17, 25, 26, 27, 28, 36)
    private val ELYTRA_ENCHANTS = setOf(17, 26, 27, 28)
    private val FISHING_ROD_ENCHANTS = setOf(17, 23, 24, 26, 28)
    private val SHEARS_ENCHANTS = setOf(15, 16, 17, 26, 28)
    private val BREAKABLE_UTILITY_ENCHANTS = setOf(17, 26, 28)
    private val WEARABLE_CURSE_ENCHANTS = setOf(27, 28)
    private val COMPASS_ENCHANTS = setOf(28)

    private val MUTUAL_EXCLUSION_GROUPS: List<Set<Int>> = listOf(
        setOf(0, 1, 3, 4),        // Protection / Fire / Blast / Projectile Protection
        setOf(9, 10, 11, 39, 40), // Sharpness / Smite / Bane / Density / Breach
        setOf(16, 18),            // Silk Touch / Fortune
        setOf(22, 26),            // Infinity / Mending
        setOf(7, 25),             // Depth Strider / Frost Walker
        setOf(33, 34),            // Multishot / Piercing
    )

    /**
     * Returns the set of Bedrock enchantment IDs legally compatible with `itemId`,
     * or `null` if ANY enchantment is legal (e.g., `minecraft:book` / `minecraft:enchanted_book`).
     * Returns an empty set if the item cannot be enchanted in vanilla Bedrock.
     */
    fun legalEnchantmentIdsFor(itemId: String): Set<Int>? {
        val short = itemId.trim().lowercase().removePrefix("minecraft:")
        if (short.isEmpty()) return emptySet()
        return when {
            short == "book" || short == "enchanted_book" -> null // Any enchantment legal
            short.endsWith("_sword") -> SWORD_ENCHANTS
            short.endsWith("_axe") -> AXE_ENCHANTS
            short.endsWith("_pickaxe") || short.endsWith("_shovel") || short.endsWith("_hoe") -> DIGGER_ENCHANTS
            short == "bow" -> BOW_ENCHANTS
            short == "crossbow" -> CROSSBOW_ENCHANTS
            short == "trident" -> TRIDENT_ENCHANTS
            short == "mace" -> MACE_ENCHANTS
            short.endsWith("_spear") -> SPEAR_ENCHANTS
            short.endsWith("_helmet") || short == "turtle_helmet" -> HELMET_ENCHANTS
            short.endsWith("_chestplate") -> CHESTPLATE_ENCHANTS
            short.endsWith("_leggings") -> LEGGINGS_ENCHANTS
            short.endsWith("_boots") -> BOOTS_ENCHANTS
            short == "elytra" -> ELYTRA_ENCHANTS
            short == "fishing_rod" -> FISHING_ROD_ENCHANTS
            short == "shears" -> SHEARS_ENCHANTS
            short in setOf(
                "shield",
                "flint_and_steel",
                "brush",
                "carrot_on_a_stick",
                "warped_fungus_on_a_stick",
            ) -> BREAKABLE_UTILITY_ENCHANTS
            short == "carved_pumpkin" || short.endsWith("_skull") || short.endsWith("_head") || short == "skull" ->
                WEARABLE_CURSE_ENCHANTS
            short == "compass" || short == "recovery_compass" -> COMPASS_ENCHANTS
            else -> emptySet()
        }
    }

    fun isEnchantmentLegalFor(itemId: String, enchantmentId: Int): Boolean {
        val allowed = legalEnchantmentIdsFor(itemId) ?: return true
        return enchantmentId in allowed
    }

    fun itemCategoryLabel(itemId: String): String {
        val short = itemId.trim().lowercase().removePrefix("minecraft:")
        return when {
            short == "book" || short == "enchanted_book" -> "附魔书（全附魔兼容）"
            short.endsWith("_sword") -> "剑类武器"
            short.endsWith("_axe") -> "斧类武器/工具"
            short.endsWith("_pickaxe") -> "镐类工具"
            short.endsWith("_shovel") -> "锹类工具"
            short.endsWith("_hoe") -> "锄类工具"
            short == "bow" -> "弓"
            short == "crossbow" -> "弩"
            short == "trident" -> "三叉戟"
            short == "mace" -> "重锤"
            short.endsWith("_spear") -> "长矛"
            short.endsWith("_helmet") || short == "turtle_helmet" -> "头盔"
            short.endsWith("_chestplate") -> "胸甲"
            short.endsWith("_leggings") -> "护腿"
            short.endsWith("_boots") -> "靴子"
            short == "elytra" -> "鞘翅"
            short == "fishing_rod" -> "钓鱼竿"
            short == "shears" -> "剪刀"
            short in setOf("shield", "flint_and_steel", "brush", "carrot_on_a_stick", "warped_fungus_on_a_stick") -> "耐久型工具"
            short == "carved_pumpkin" || short.endsWith("_skull") || short.endsWith("_head") -> "可穿戴头饰"
            short == "compass" || short == "recovery_compass" -> "指南针"
            else -> "原版不可附魔物品"
        }
    }

    /**
     * Returns IDs from `existingIds` that are mutually exclusive with `candidateId` in vanilla Bedrock.
     */
    fun findConflicts(candidateId: Int, existingIds: Set<Int>): Set<Int> {
        val conflicts = mutableSetOf<Int>()
        for (group in MUTUAL_EXCLUSION_GROUPS) {
            if (candidateId in group) {
                for (e in existingIds) {
                    if (e != candidateId && e in group) {
                        conflicts.add(e)
                    }
                }
            }
        }
        // Riptide (30) conflicts with both Loyalty (31) and Channeling (32)
        if (candidateId == 30) {
            if (31 in existingIds) conflicts.add(31)
            if (32 in existingIds) conflicts.add(32)
        } else if (candidateId == 31 || candidateId == 32) {
            if (30 in existingIds) conflicts.add(30)
        }
        return conflicts
    }

    fun formatConflictLabel(
        candidateId: Int,
        existingIds: Set<Int>,
        catalogMap: Map<Int, EnchantmentDef>,
    ): String? {
        val conflicts = findConflicts(candidateId, existingIds)
        if (conflicts.isEmpty()) return null
        val names = conflicts.map { catalogMap[it]?.zhName ?: "#$it" }
        return "与「${names.joinToString("、")}」互斥"
    }
}

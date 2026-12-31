package com.bedrockeditor.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EnchantmentRulesTest {

    @Test
    fun swordAcceptsSharpnessButBowRejectsSharpness() {
        assertTrue(EnchantmentRules.isEnchantmentLegalFor("minecraft:diamond_sword", 9))  // Sharpness
        assertTrue(EnchantmentRules.isEnchantmentLegalFor("minecraft:netherite_sword", 14)) // Looting
        assertFalse(EnchantmentRules.isEnchantmentLegalFor("minecraft:diamond_sword", 19)) // Power

        assertFalse(EnchantmentRules.isEnchantmentLegalFor("minecraft:bow", 9)) // Sharpness illegal on Bow
        assertTrue(EnchantmentRules.isEnchantmentLegalFor("minecraft:bow", 19)) // Power
        assertTrue(EnchantmentRules.isEnchantmentLegalFor("minecraft:bow", 21)) // Flame
        assertTrue(EnchantmentRules.isEnchantmentLegalFor("minecraft:bow", 22)) // Infinity
    }

    @Test
    fun maceAndArmorAndBookRulesMatchBedrock() {
        assertTrue(EnchantmentRules.isEnchantmentLegalFor("minecraft:mace", 38)) // Wind Burst
        assertTrue(EnchantmentRules.isEnchantmentLegalFor("minecraft:mace", 39)) // Density
        assertTrue(EnchantmentRules.isEnchantmentLegalFor("minecraft:mace", 40)) // Breach
        assertFalse(EnchantmentRules.isEnchantmentLegalFor("minecraft:mace", 9)) // Sharpness illegal on Mace

        assertTrue(EnchantmentRules.isEnchantmentLegalFor("minecraft:netherite_boots", 36)) // Soul Speed
        assertFalse(EnchantmentRules.isEnchantmentLegalFor("minecraft:netherite_helmet", 36))
        assertTrue(EnchantmentRules.isEnchantmentLegalFor("minecraft:enchanted_book", 9))
        assertTrue(EnchantmentRules.isEnchantmentLegalFor("minecraft:enchanted_book", 38))
        assertFalse(EnchantmentRules.isEnchantmentLegalFor("minecraft:diamond", 9))
    }

    @Test
    fun detectsMutualExclusions() {
        assertEquals(setOf(9), EnchantmentRules.findConflicts(10, setOf(9, 17))) // Smite conflicts with Sharpness
        assertEquals(setOf(18), EnchantmentRules.findConflicts(16, setOf(15, 18))) // Silk Touch vs Fortune
        assertEquals(setOf(26), EnchantmentRules.findConflicts(22, setOf(19, 26))) // Infinity vs Mending
        assertEquals(setOf(31, 32), EnchantmentRules.findConflicts(30, setOf(29, 31, 32))) // Riptide vs Loyalty+Channeling
    }
}

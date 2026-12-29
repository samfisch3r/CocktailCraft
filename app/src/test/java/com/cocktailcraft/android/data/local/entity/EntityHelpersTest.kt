package com.cocktailcraft.android.data.local.entity

import org.junit.Assert.assertEquals
import org.junit.Test

class EntityHelpersTest {

    @Test
    fun `formatAmount trims trailing zero for whole numbers`() {
        assertEquals("2", 2.0.formatAmount())
        assertEquals("0", 0.0.formatAmount())
        assertEquals("1.5", 1.5.formatAmount())
        assertEquals("0.25", 0.25.formatAmount())
    }

    @Test
    fun `GlassType fromString matches display name, enum name, and falls back to MARTINI`() {
        assertEquals(GlassType.ROCKS, GlassType.fromString("Rocks Glass"))
        assertEquals(GlassType.ROCKS, GlassType.fromString("rocks glass"))
        assertEquals(GlassType.MULE_MUG, GlassType.fromString("MULE_MUG"))
        assertEquals(GlassType.MARTINI, GlassType.fromString("Something Unknown"))
    }

    @Test
    fun `IngredientUnit displayName formats nicely`() {
        assertEquals("cl", IngredientUnit.CL.displayName)
        assertEquals("ml", IngredientUnit.ML.displayName)
        assertEquals("Top up", IngredientUnit.TOP_UP.displayName)
        assertEquals("Dash", IngredientUnit.DASH.displayName)
        assertEquals("Whole fruit", IngredientUnit.WHOLE_FRUIT.displayName)
    }
}

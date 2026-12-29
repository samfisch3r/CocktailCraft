package com.cocktailcraft.android.data.repository

import com.cocktailcraft.android.data.local.entity.GlassType
import com.cocktailcraft.android.data.local.entity.IngredientUnit
import com.cocktailcraft.android.data.remote.CocktailApiService
import com.cocktailcraft.android.data.remote.model.CocktailResponse
import com.cocktailcraft.android.data.remote.model.RemoteCocktail
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class NetworkRecipeRepositoryTest {

    private class FakeCocktailApiService(
        private val responses: Map<String, CocktailResponse>,
    ) : CocktailApiService {
        val queries = mutableListOf<String>()
        override suspend fun searchCocktails(name: String): CocktailResponse {
            queries.add(name)
            return responses[name] ?: CocktailResponse(drinks = null)
        }
    }

    private val repository = NetworkRecipeRepositoryImpl(FakeCocktailApiService(emptyMap()))

    @Test
    fun `getIngredientsWithMeasures skips blank slots and preserves measure alignment`() {
        val remote = RemoteCocktail(
            strDrink = "Negroni",
            strDrinkThumb = null,
            strGlass = "Old-fashioned glass",
            strIngredient1 = "Gin",
            strMeasure1 = "1 oz",
            strIngredient2 = "   ",
            strMeasure2 = "ignored",
            strIngredient3 = null,
            strMeasure3 = "also ignored",
            strIngredient4 = "Campari",
            strMeasure4 = "1 oz",
            strIngredient5 = "Sweet Vermouth ",
            strMeasure5 = " 1 oz ",
        )

        val pairs = remote.getIngredientsWithMeasures()
        assertEquals(
            listOf(
                "Gin" to "1 oz",
                "Campari" to "1 oz",
                "Sweet Vermouth" to "1 oz",
            ),
            pairs,
        )
    }

    @Test
    fun `parseMeasure handles oz, fractions, extra spaces, ranges, dashes, ml, cl, and top up`() {
        assertEquals(0.0 to IngredientUnit.TOP_UP, repository.parseMeasure(null))
        assertEquals(0.0 to IngredientUnit.TOP_UP, repository.parseMeasure("   "))
        assertEquals(0.0 to IngredientUnit.TOP_UP, repository.parseMeasure("Top with soda"))
        assertEquals(0.0 to IngredientUnit.TOP_UP, repository.parseMeasure("Fill with tonic"))
        assertEquals(1.5 to IngredientUnit.CL, repository.parseMeasure("1 splash"))
        assertEquals(6.0 to IngredientUnit.CL, repository.parseMeasure("2 oz"))
        assertEquals(4.5 to IngredientUnit.CL, repository.parseMeasure("1 1/2 oz"))
        assertEquals(4.5 to IngredientUnit.CL, repository.parseMeasure("1  1/2 oz fresh"))
        assertEquals(1.5 to IngredientUnit.CL, repository.parseMeasure("1/2 oz"))
        assertEquals(6.0 to IngredientUnit.CL, repository.parseMeasure("2-3 oz"))
        assertEquals(4.5 to IngredientUnit.CL, repository.parseMeasure("1.5 - 2 oz"))
        assertEquals(2.0 to IngredientUnit.DASH, repository.parseMeasure("2 dashes"))
        assertEquals(1.0 to IngredientUnit.DASH, repository.parseMeasure("dash"))
        assertEquals(30.0 to IngredientUnit.ML, repository.parseMeasure("30 ml"))
        assertEquals(4.0 to IngredientUnit.CL, repository.parseMeasure("4 cl"))
        assertEquals(1.0 to IngredientUnit.PIECE, repository.parseMeasure("1 wedge"))
        assertEquals(1.0 to IngredientUnit.PIECE, repository.parseMeasure("garnish"))
    }

    @Test
    fun `mapToGlassType maps known glass strings and falls back sensibly`() {
        assertEquals(GlassType.HIGHBALL.displayName, repository.mapToGlassType(null))
        assertEquals(GlassType.MARTINI.displayName, repository.mapToGlassType("Cocktail glass"))
        assertEquals(GlassType.HIGHBALL.displayName, repository.mapToGlassType("Collins glass"))
        assertEquals(GlassType.ROCKS.displayName, repository.mapToGlassType("Old-fashioned glass"))
        assertEquals(GlassType.CHAMPAGNE_FLUTE.displayName, repository.mapToGlassType("Champagne flute"))
        assertEquals(GlassType.MULE_MUG.displayName, repository.mapToGlassType("Copper Mug"))
        assertEquals(GlassType.SHOT_GLASS.displayName, repository.mapToGlassType("Shot glass"))
        assertEquals(GlassType.MARTINI.displayName, repository.mapToGlassType("Unknown Vessel"))
    }

    @Test
    fun `searchRecipes retries without apostrophe when initial search returns null`() = runTest {
        val fakeApi = FakeCocktailApiService(
            responses = mapOf(
                "Planters Punch" to CocktailResponse(
                    drinks = listOf(
                        RemoteCocktail(
                            strDrink = "Planter's Punch",
                            strInstructions = "Shake well",
                            strDrinkThumb = null,
                            strGlass = "Highball glass",
                            strIngredient1 = "Dark Rum",
                            strMeasure1 = "2 oz",
                        ),
                    ),
                ),
            ),
        )
        val repo = NetworkRecipeRepositoryImpl(fakeApi)

        val results = repo.searchRecipes("Planter’s Punch")
        assertEquals(listOf("Planter's Punch", "Planters Punch"), fakeApi.queries)
        assertEquals(1, results.size)
        assertEquals("Planter's Punch", results.first().name)
        assertEquals(6.0, results.first().ingredients.first().amount, 0.001)
        assertEquals(IngredientUnit.CL, results.first().ingredients.first().unit)
    }
}

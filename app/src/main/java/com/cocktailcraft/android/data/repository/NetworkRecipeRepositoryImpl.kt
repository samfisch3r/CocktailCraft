package com.cocktailcraft.android.data.repository

import com.cocktailcraft.android.data.local.entity.GlassType
import com.cocktailcraft.android.data.local.entity.IngredientUnit
import com.cocktailcraft.android.data.remote.CocktailApiService
import com.cocktailcraft.android.domain.repository.NetworkRecipeRepository
import com.cocktailcraft.android.domain.repository.RemoteIngredient
import com.cocktailcraft.android.domain.repository.RemoteRecipe
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NetworkRecipeRepositoryImpl @Inject constructor(
    private val apiService: CocktailApiService,
) : NetworkRecipeRepository {

    override suspend fun searchRecipes(name: String): List<RemoteRecipe> {
        val normalizedName = name.replace("’", "'").trim()
        val response = apiService.searchCocktails(normalizedName)

        val drinks = response.drinks ?: if (normalizedName.contains("'")) {
            // Try without apostrophe if first search failed (e.g. "Planter's" -> "Planters")
            apiService.searchCocktails(normalizedName.replace("'", "")).drinks
        } else {
            null
        }

        return drinks?.map { remote ->
            RemoteRecipe(
                name = remote.strDrink ?: "Unknown Cocktail",
                instructions = remote.strInstructions ?: "",
                imageUri = remote.strDrinkThumb,
                glassType = mapToGlassType(remote.strGlass),
                ingredients = remote.getIngredientsWithMeasures().map { pair ->
                    val parsed = parseMeasure(pair.second)
                    RemoteIngredient(name = pair.first, amount = parsed.first, unit = parsed.second)
                },
            )
        } ?: emptyList()
    }

    internal fun mapToGlassType(rawGlass: String?): String {
        if (rawGlass == null) return GlassType.HIGHBALL.displayName

        val normalized = rawGlass.lowercase()
        return when {
            normalized.contains("martini") || normalized.contains("cocktail") ||
                normalized.contains("coupe") || normalized.contains("saucer") ->
                GlassType.MARTINI.displayName

            normalized.contains("highball") || normalized.contains("collins") ||
                normalized.contains("hurricane") || normalized.contains("longdrink") ->
                GlassType.HIGHBALL.displayName

            normalized.contains("old fashioned") || normalized.contains("old-fashioned") ||
                normalized.contains("rocks") ->
                GlassType.ROCKS.displayName

            normalized.contains("flute") || normalized.contains("prosecco") ||
                normalized.contains("champagne") ->
                GlassType.CHAMPAGNE_FLUTE.displayName

            normalized.contains("wine") ->
                GlassType.WINE_GLASS.displayName

            normalized.contains("balloon") || normalized.contains("copa") ->
                GlassType.COPA_GLASS.displayName

            normalized.contains("mule") || normalized.contains("copper") ->
                GlassType.MULE_MUG.displayName

            normalized.contains("tiki") ->
                GlassType.TIKI_MUG.displayName

            normalized.contains("glencairn") || normalized.contains("whiskey") ->
                GlassType.RUM_GLASS.displayName

            normalized.contains("shot") ->
                GlassType.SHOT_GLASS.displayName

            else -> GlassType.MARTINI.displayName
        }
    }

    internal fun parseMeasure(measure: String?): Pair<Double, IngredientUnit> {
        if (measure.isNullOrBlank()) return 0.0 to IngredientUnit.TOP_UP

        val normalized = measure.lowercase().trim()

        // Handle "Top with" or "Fill with"
        if (normalized.contains("top") || normalized.contains("fill")) {
            return 0.0 to IngredientUnit.TOP_UP
        }

        // Handle splash -> Define as 1.5cl
        if (normalized.contains("splash")) {
            return 1.5 to IngredientUnit.CL
        }

        // Handle ranges like "2-3 oz" or "1.5 - 2 oz" -> Take the lower number
        val workingString = RANGE_REGEX.replace(normalized) { it.groupValues[1] }

        // Handle ounces to cl (1 oz = 3 cl)
        if (workingString.contains("oz") || workingString.contains("ounce")) {
            val amount = extractLeadingAmount(workingString)
            return (amount * 3.0) to IngredientUnit.CL
        }

        // Handle dashes
        if (workingString.contains("dash")) {
            val amount = extractLeadingAmount(workingString).coerceAtLeast(1.0)
            return amount to IngredientUnit.DASH
        }

        // Handle ml directly
        if (workingString.contains("ml")) {
            return extractLeadingAmount(workingString) to IngredientUnit.ML
        }

        // Handle cl directly
        if (workingString.contains("cl")) {
            return extractLeadingAmount(workingString) to IngredientUnit.CL
        }

        // Default to pieces for things like "1" or "garnish"
        val amount = extractLeadingAmount(workingString)
        return if (amount > 0.0) amount to IngredientUnit.PIECE else 1.0 to IngredientUnit.PIECE
    }

    internal fun extractLeadingAmount(input: String): Double {
        val match = AMOUNT_REGEX.find(input.trim()) ?: return 0.0
        val mixedWhole = match.groupValues[1]
        val mixedNum = match.groupValues[2]
        val mixedDen = match.groupValues[3]
        val fracNum = match.groupValues[4]
        val fracDen = match.groupValues[5]
        val decimal = match.groupValues[6]

        return when {
            mixedWhole.isNotEmpty() && mixedNum.isNotEmpty() && mixedDen.isNotEmpty() -> {
                val den = mixedDen.toDoubleOrNull() ?: return 0.0
                if (den == 0.0) 0.0 else (mixedWhole.toDoubleOrNull() ?: 0.0) + ((mixedNum.toDoubleOrNull() ?: 0.0) / den)
            }
            fracNum.isNotEmpty() && fracDen.isNotEmpty() -> {
                val den = fracDen.toDoubleOrNull() ?: return 0.0
                if (den == 0.0) 0.0 else (fracNum.toDoubleOrNull() ?: 0.0) / den
            }
            decimal.isNotEmpty() -> decimal.toDoubleOrNull() ?: 0.0
            else -> 0.0
        }
    }

    companion object {
        private val RANGE_REGEX = """(\d+(?:\.\d+)?)\s*-\s*\d+(?:\.\d+)?""".toRegex()
        // Matches "1 1/2", "1/2", or "1.5" / "2"
        private val AMOUNT_REGEX = """(\d+)\s+(\d+)/(\d+)|(\d+)/(\d+)|(\d+(?:\.\d+)?)""".toRegex()
    }
}

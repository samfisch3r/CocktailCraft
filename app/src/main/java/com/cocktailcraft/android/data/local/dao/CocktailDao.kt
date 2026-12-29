package com.cocktailcraft.android.data.local.dao

import androidx.room.*
import com.cocktailcraft.android.data.local.entity.*
import kotlinx.coroutines.flow.Flow

@Dao
interface CocktailDao {
    // --- Ingredients ---
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertIngredient(ingredient: IngredientEntity): Long

    @Query("SELECT * FROM ingredient ORDER BY name COLLATE NOCASE ASC")
    fun getAllIngredients(): Flow<List<IngredientEntity>>

    @Query("SELECT * FROM ingredient WHERE id = :id")
    suspend fun getIngredientById(id: Long): IngredientEntity?

    @Query("SELECT * FROM ingredient WHERE LOWER(name) = LOWER(:name) LIMIT 1")
    suspend fun getIngredientByName(name: String): IngredientEntity?

    @Update
    suspend fun updateIngredient(ingredient: IngredientEntity)

    @Delete
    suspend fun deleteIngredient(ingredient: IngredientEntity)

    @Query("UPDATE bottle_stock SET ingredientId = :targetId WHERE ingredientId = :oldId")
    suspend fun updateBottleIngredientId(oldId: Long, targetId: Long)

    @Query("UPDATE recipe_ingredient_xref SET ingredientId = :targetId WHERE ingredientId = :oldId")
    suspend fun updateRecipeIngredientId(oldId: Long, targetId: Long)

    @Query(
        """
        SELECT
            i.id AS ingredientId,
            (SELECT COUNT(*) FROM bottle_stock WHERE ingredientId = i.id) +
            (SELECT COUNT(*) FROM recipe_ingredient_xref WHERE ingredientId = i.id) AS usageCount
        FROM ingredient i
        """
    )
    fun getAllIngredientUsageCounts(): Flow<List<IngredientUsageCount>>

    @Transaction
    suspend fun getOrCreateIngredient(name: String, isPerishable: Boolean = false): Long {
        val trimmed = name.trim()
        val existing = getIngredientByName(trimmed)
        if (existing != null) return existing.id
        return insertIngredient(IngredientEntity(name = trimmed, isPerishable = isPerishable))
    }

    @Transaction
    suspend fun renameOrMergeIngredient(ingredient: IngredientEntity, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isBlank()) return
        val existing = getIngredientByName(trimmed)
        if (existing != null && existing.id != ingredient.id) {
            updateBottleIngredientId(ingredient.id, existing.id)
            updateRecipeIngredientId(ingredient.id, existing.id)
            deleteIngredient(ingredient)
        } else {
            updateIngredient(ingredient.copy(name = trimmed))
        }
    }

    // --- Bottles ---
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBottle(bottle: BottleStockEntity): Long

    @Update
    suspend fun updateBottle(bottle: BottleStockEntity)

    @Query("SELECT * FROM bottle_stock WHERE id = :id")
    suspend fun getBottleById(id: Long): BottleStockEntity?

    @Query("DELETE FROM bottle_stock WHERE id = :bottleId")
    suspend fun deleteBottle(bottleId: Long)

    @Query(
        """
        SELECT
            b.id,
            b.name AS brandName,
            i.name AS ingredientName,
            b.notes,
            b.expiresAt,
            b.imageUri,
            b.inStock
        FROM bottle_stock b
        JOIN ingredient i ON b.ingredientId = i.id
        ORDER BY i.name COLLATE NOCASE ASC, b.name COLLATE NOCASE ASC
        """
    )
    fun getAllBottles(): Flow<List<BottleItem>>

    @Query(
        """
        SELECT b.* FROM bottle_stock b
        JOIN ingredient i ON b.ingredientId = i.id
        WHERE i.id = :ingredientId
        """
    )
    suspend fun getBottlesForIngredient(ingredientId: Long): List<BottleStockEntity>

    // --- Recipes ---
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRecipe(recipe: CocktailRecipeEntity): Long

    @Update
    suspend fun updateRecipe(recipe: CocktailRecipeEntity)

    @Query("SELECT * FROM cocktail_recipe WHERE id = :recipeId")
    suspend fun getRecipeById(recipeId: Long): CocktailRecipeEntity?

    @Query("SELECT * FROM cocktail_recipe WHERE id = :recipeId")
    fun getRecipeByIdFlow(recipeId: Long): Flow<CocktailRecipeEntity?>

    @Delete
    suspend fun deleteRecipe(recipe: CocktailRecipeEntity)

    @Query("DELETE FROM recipe_ingredient_xref WHERE recipeId = :recipeId")
    suspend fun deleteIngredientsForRecipe(recipeId: Long)

    @Transaction
    suspend fun saveRecipeWithIngredients(
        recipe: CocktailRecipeEntity,
        ingredients: List<RecipeIngredientCrossRefEntity>,
    ) {
        val recipeId = if (recipe.id > 0) {
            updateRecipe(recipe)
            recipe.id
        } else {
            insertRecipe(recipe)
        }
        deleteIngredientsForRecipe(recipeId)
        insertRecipeIngredients(ingredients.map { it.copy(recipeId = recipeId) })
    }

    @Query(
        """
        SELECT
            i.id AS ingredientId,
            i.name AS ingredientName,
            xref.amount,
            xref.unit,
            xref.assignedBottleId,
            xref.preferredBrand,
            b_assigned.name AS assignedBottleName,
            CASE
                WHEN xref.assignedBottleId IS NOT NULL THEN
                    (SELECT COUNT(*) FROM bottle_stock WHERE id = xref.assignedBottleId AND inStock = 1 AND (expiresAt IS NULL OR expiresAt > :currentTime)) > 0
                WHEN xref.preferredBrand IS NOT NULL AND TRIM(xref.preferredBrand) != '' THEN
                    (SELECT COUNT(*) FROM bottle_stock WHERE ingredientId = i.id AND LOWER(name) = LOWER(xref.preferredBrand) AND inStock = 1 AND (expiresAt IS NULL OR expiresAt > :currentTime)) > 0
                ELSE
                    (SELECT COUNT(*) FROM bottle_stock WHERE ingredientId = i.id AND inStock = 1 AND (expiresAt IS NULL OR expiresAt > :currentTime)) > 0
            END AS isAvailable,
            (SELECT GROUP_CONCAT(name, ', ') FROM bottle_stock WHERE ingredientId = i.id AND inStock = 1 AND (expiresAt IS NULL OR expiresAt > :currentTime)) AS bottleNames
        FROM recipe_ingredient_xref AS xref
        JOIN ingredient AS i ON xref.ingredientId = i.id
        LEFT JOIN bottle_stock AS b_assigned ON xref.assignedBottleId = b_assigned.id
        WHERE xref.recipeId = :recipeId
        """
    )
    suspend fun getDetailedIngredientsForRecipe(recipeId: Long, currentTime: Long): List<RecipeIngredient>

    @Query(
        """
        SELECT
            i.id AS ingredientId,
            i.name AS ingredientName,
            xref.amount,
            xref.unit,
            xref.assignedBottleId,
            xref.preferredBrand,
            b_assigned.name AS assignedBottleName,
            CASE
                WHEN xref.assignedBottleId IS NOT NULL THEN
                    (SELECT COUNT(*) FROM bottle_stock WHERE id = xref.assignedBottleId AND inStock = 1 AND (expiresAt IS NULL OR expiresAt > :currentTime)) > 0
                WHEN xref.preferredBrand IS NOT NULL AND TRIM(xref.preferredBrand) != '' THEN
                    (SELECT COUNT(*) FROM bottle_stock WHERE ingredientId = i.id AND LOWER(name) = LOWER(xref.preferredBrand) AND inStock = 1 AND (expiresAt IS NULL OR expiresAt > :currentTime)) > 0
                ELSE
                    (SELECT COUNT(*) FROM bottle_stock WHERE ingredientId = i.id AND inStock = 1 AND (expiresAt IS NULL OR expiresAt > :currentTime)) > 0
            END AS isAvailable,
            (SELECT GROUP_CONCAT(name, ', ') FROM bottle_stock WHERE ingredientId = i.id AND inStock = 1 AND (expiresAt IS NULL OR expiresAt > :currentTime)) AS bottleNames
        FROM recipe_ingredient_xref AS xref
        JOIN ingredient AS i ON xref.ingredientId = i.id
        LEFT JOIN bottle_stock AS b_assigned ON xref.assignedBottleId = b_assigned.id
        WHERE xref.recipeId = :recipeId
        """
    )
    fun getDetailedIngredientsForRecipeFlow(recipeId: Long, currentTime: Long): Flow<List<RecipeIngredient>>

    @Transaction
    @Query(
        """
        SELECT DISTINCT
            r.*,
            (
                SELECT COUNT(*) FROM recipe_ingredient_xref xref
                JOIN ingredient i ON xref.ingredientId = i.id
                WHERE xref.recipeId = r.id
                AND (
                    (assignedBottleId IS NULL AND (preferredBrand IS NULL OR TRIM(preferredBrand) = '') AND xref.ingredientId NOT IN (
                        SELECT ingredientId FROM bottle_stock
                        WHERE inStock = 1 AND (expiresAt IS NULL OR expiresAt > :currentTime)
                    ))
                    OR
                    (assignedBottleId IS NOT NULL AND assignedBottleId NOT IN (
                        SELECT id FROM bottle_stock
                        WHERE inStock = 1 AND (expiresAt IS NULL OR expiresAt > :currentTime)
                    ))
                    OR
                    (preferredBrand IS NOT NULL AND TRIM(preferredBrand) != '' AND assignedBottleId IS NULL AND xref.ingredientId NOT IN (
                        SELECT ingredientId FROM bottle_stock
                        WHERE LOWER(name) = LOWER(xref.preferredBrand) AND inStock = 1 AND (expiresAt IS NULL OR expiresAt > :currentTime)
                    ))
                )
            ) AS missingCount,
            (SELECT AVG(rating) FROM recipe_version_history WHERE recipeId = r.id) AS averageRating
        FROM cocktail_recipe r
        JOIN recipe_ingredient_xref xref ON r.id = xref.recipeId
        JOIN bottle_stock b ON xref.ingredientId = b.ingredientId
        WHERE b.id = :bottleId AND b.inStock = 1 AND (b.expiresAt IS NULL OR b.expiresAt > :currentTime)
        ORDER BY missingCount ASC, r.name COLLATE NOCASE ASC
        """
    )
    fun getRecipesMatchingBottleWithMissingCount(bottleId: Long, currentTime: Long): Flow<List<RecipeWithMissingCount>>

    @Query(
        """
        SELECT
            r.*,
            (SELECT AVG(rating) FROM recipe_version_history WHERE recipeId = r.id) AS averageRating
        FROM cocktail_recipe r
        WHERE EXISTS (SELECT 1 FROM recipe_ingredient_xref WHERE recipeId = r.id)
        AND id NOT IN (
            SELECT recipeId FROM recipe_ingredient_xref xref
            JOIN ingredient i ON xref.ingredientId = i.id
            WHERE
                (assignedBottleId IS NULL AND (preferredBrand IS NULL OR TRIM(preferredBrand) = '') AND xref.ingredientId NOT IN (SELECT ingredientId FROM bottle_stock WHERE inStock = 1 AND (expiresAt IS NULL OR expiresAt > :currentTime)))
                OR
                (assignedBottleId IS NOT NULL AND assignedBottleId NOT IN (SELECT id FROM bottle_stock WHERE inStock = 1 AND (expiresAt IS NULL OR expiresAt > :currentTime)))
                OR
                (preferredBrand IS NOT NULL AND TRIM(preferredBrand) != '' AND assignedBottleId IS NULL AND xref.ingredientId NOT IN (SELECT ingredientId FROM bottle_stock WHERE LOWER(name) = LOWER(xref.preferredBrand) AND inStock = 1 AND (expiresAt IS NULL OR expiresAt > :currentTime)))
        )
        ORDER BY (CASE WHEN (SELECT AVG(rating) FROM recipe_version_history WHERE recipeId = r.id) IS NULL THEN 0 ELSE 1 END) ASC, r.name COLLATE NOCASE ASC
        """
    )
    fun getAvailableRecipesWithRating(currentTime: Long): Flow<List<RecipeWithRating>>

    @Query(
        """
        SELECT
            r.*,
            (SELECT AVG(rating) FROM recipe_version_history WHERE recipeId = r.id) AS averageRating
        FROM cocktail_recipe r
        WHERE id NOT IN (SELECT DISTINCT recipeId FROM recipe_version_history)
        ORDER BY id DESC
        """
    )
    fun getUnratedRecipesWithRating(): Flow<List<RecipeWithRating>>

    @Query(
        """
        SELECT
            r.*,
            (
                SELECT COUNT(*) FROM recipe_ingredient_xref xref
                JOIN ingredient i ON xref.ingredientId = i.id
                WHERE xref.recipeId = r.id
                AND (
                    (assignedBottleId IS NULL AND (preferredBrand IS NULL OR TRIM(preferredBrand) = '') AND xref.ingredientId NOT IN (
                        SELECT ingredientId FROM bottle_stock
                        WHERE inStock = 1 AND (expiresAt IS NULL OR expiresAt > :currentTime)
                    ))
                    OR
                    (assignedBottleId IS NOT NULL AND assignedBottleId NOT IN (
                        SELECT id FROM bottle_stock
                        WHERE inStock = 1 AND (expiresAt IS NULL OR expiresAt > :currentTime)
                    ))
                    OR
                    (preferredBrand IS NOT NULL AND TRIM(preferredBrand) != '' AND assignedBottleId IS NULL AND xref.ingredientId NOT IN (
                        SELECT ingredientId FROM bottle_stock
                        WHERE LOWER(name) = LOWER(xref.preferredBrand) AND inStock = 1 AND (expiresAt IS NULL OR expiresAt > :currentTime)
                    ))
                )
            ) AS missingCount,
            (SELECT AVG(rating) FROM recipe_version_history WHERE recipeId = r.id) AS averageRating
        FROM cocktail_recipe r
        ORDER BY r.name COLLATE NOCASE ASC
        """
    )
    fun getAllRecipesWithMissingCount(currentTime: Long): Flow<List<RecipeWithMissingCount>>

    @Query("SELECT * FROM cocktail_recipe")
    suspend fun getAllRecipesSync(): List<CocktailRecipeEntity>

    @Query("SELECT * FROM recipe_ingredient_xref")
    suspend fun getAllIngredientRefsSync(): List<RecipeIngredientCrossRefEntity>

    @Query("SELECT * FROM recipe_version_history")
    suspend fun getAllRatingsSync(): List<RecipeVersionHistoryEntity>

    @Query("SELECT * FROM bottle_stock")
    suspend fun getAllBottlesSync(): List<BottleStockEntity>

    @Query("SELECT * FROM ingredient")
    suspend fun getAllIngredientsSync(): List<IngredientEntity>

    @Transaction
    suspend fun restoreFullBackup(
        ingredients: List<IngredientEntity>,
        bottles: List<BottleStockEntity>,
        recipes: List<CocktailRecipeEntity>,
        ingredientRefs: List<RecipeIngredientCrossRefEntity>,
        ratings: List<RecipeVersionHistoryEntity>,
    ) {
        deleteAllRatings()
        deleteAllRecipeIngredients()
        deleteAllRecipes()
        deleteAllBottles()
        deleteAllIngredients()
        insertIngredients(ingredients)
        insertBottles(bottles)
        insertRecipes(recipes)
        insertRecipeIngredients(ingredientRefs)
        insertRatings(ratings)
    }

    @Query("DELETE FROM bottle_stock")
    suspend fun deleteAllBottles()

    @Query("DELETE FROM recipe_ingredient_xref")
    suspend fun deleteAllRecipeIngredients()

    @Query("DELETE FROM cocktail_recipe")
    suspend fun deleteAllRecipes()

    @Query("DELETE FROM ingredient")
    suspend fun deleteAllIngredients()

    @Query("DELETE FROM recipe_version_history")
    suspend fun deleteAllRatings()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertIngredients(ingredients: List<IngredientEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBottles(bottles: List<BottleStockEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRecipes(recipes: List<CocktailRecipeEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRecipeIngredients(refs: List<RecipeIngredientCrossRefEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRatings(ratings: List<RecipeVersionHistoryEntity>)

    // --- Version History ---
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertVersionHistory(version: RecipeVersionHistoryEntity)

    @Update
    suspend fun updateVersionHistory(version: RecipeVersionHistoryEntity)

    @Delete
    suspend fun deleteVersionHistory(version: RecipeVersionHistoryEntity)

    @Query("SELECT * FROM recipe_version_history WHERE recipeId = :recipeId ORDER BY versionNumber DESC")
    fun getVersionHistory(recipeId: Long): Flow<List<RecipeVersionHistoryEntity>>
}

package com.cocktailcraft.android.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.cocktailcraft.android.data.local.dao.CocktailDao
import com.cocktailcraft.android.data.local.entity.BottleStockEntity
import com.cocktailcraft.android.data.local.entity.CocktailRecipeEntity
import com.cocktailcraft.android.data.local.entity.IngredientEntity
import com.cocktailcraft.android.data.local.entity.RecipeIngredientCrossRefEntity
import com.cocktailcraft.android.data.local.entity.RecipeVersionHistoryEntity

@Database(
    entities = [
        IngredientEntity::class,
        BottleStockEntity::class,
        CocktailRecipeEntity::class,
        RecipeIngredientCrossRefEntity::class,
        RecipeVersionHistoryEntity::class,
    ],
    version = 8,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class CocktailDatabase : RoomDatabase() {
    abstract fun cocktailDao(): CocktailDao

    companion object {
        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_recipe_ingredient_xref_recipeId` " +
                        "ON `recipe_ingredient_xref` (`recipeId`)"
                )
            }
        }
    }
}

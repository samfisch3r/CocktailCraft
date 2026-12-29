package com.cocktailcraft.android.util

import com.cocktailcraft.android.data.local.entity.BottleStockEntity
import com.cocktailcraft.android.data.local.entity.CocktailRecipeEntity
import com.cocktailcraft.android.data.local.entity.IngredientEntity
import com.cocktailcraft.android.data.local.entity.IngredientUnit
import com.cocktailcraft.android.data.local.entity.RecipeIngredientCrossRefEntity
import com.cocktailcraft.android.data.local.entity.RecipeVersionHistoryEntity
import com.cocktailcraft.android.data.local.entity.SourceType
import com.cocktailcraft.android.domain.model.BarBackup
import kotlinx.serialization.json.Json
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class BackupArchiveCodecTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val codec = BackupArchiveCodec()

    @Test
    fun `export and import ZIP round-trips data and only bundles referenced images`() {
        val sourceImagesDir = tempFolder.newFolder("source_images")
        val recipeImg = File(sourceImagesDir, "recipe_1.jpg").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
        val bottleImg = File(sourceImagesDir, "bottle_1.jpg").apply { writeBytes(byteArrayOf(5, 6, 7, 8)) }
        File(sourceImagesDir, "orphaned.jpg").writeBytes(byteArrayOf(9, 9, 9))

        val original = BarBackup(
            ingredients = listOf(IngredientEntity(id = 1, name = "Gin", isPerishable = false)),
            bottles = listOf(
                BottleStockEntity(
                    id = 10,
                    ingredientId = 1,
                    name = "Tanqueray",
                    notes = "Dry",
                    imageUri = bottleImg.toURI().toString(),
                    inStock = true,
                ),
            ),
            recipes = listOf(
                CocktailRecipeEntity(
                    id = 100,
                    name = "Martini",
                    instructions = "Stir with ice",
                    imageUri = recipeImg.toURI().toString(),
                    glassType = "Martini Glass",
                    sourceType = SourceType.CLASSIC,
                ),
            ),
            ingredientRefs = listOf(
                RecipeIngredientCrossRefEntity(
                    id = 1000,
                    recipeId = 100,
                    ingredientId = 1,
                    amount = 6.0,
                    unit = IngredientUnit.CL,
                    assignedBottleId = 10,
                    preferredBrand = "Tanqueray",
                ),
            ),
            ratings = listOf(
                RecipeVersionHistoryEntity(
                    id = 500,
                    recipeId = 100,
                    versionNumber = 1,
                    timestamp = 1_700_000_000_000L,
                    rating = 5f,
                    tweakNotes = "Perfect",
                    instructions = "Stir with ice",
                    glassType = "Martini Glass",
                    ingredientsJson = "[]",
                ),
            ),
        )

        val zipBytes = ByteArrayOutputStream().use { out ->
            codec.exportBackupZip(original, out)
            out.toByteArray()
        }

        // Verify ZIP entries do not include orphaned.jpg
        val entryNames = mutableSetOf<String>()
        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zin ->
            var entry = zin.nextEntry
            while (entry != null) {
                entryNames.add(entry.name)
                entry = zin.nextEntry
            }
        }
        assertTrue("backup.json" in entryNames)
        assertTrue("images/recipe_1.jpg" in entryNames)
        assertTrue("images/bottle_1.jpg" in entryNames)
        assertFalse("images/orphaned.jpg" in entryNames)

        // Import into a brand new target images directory
        val targetImagesDir = tempFolder.newFolder("restored_images")
        val restored = codec.importBackupZip(ByteArrayInputStream(zipBytes), targetImagesDir)

        assertEquals(original.ingredients, restored.ingredients)
        assertEquals(original.ingredientRefs, restored.ingredientRefs)
        assertEquals(original.ratings, restored.ratings)

        val restoredRecipeFile = File(targetImagesDir, "recipe_1.jpg")
        val restoredBottleFile = File(targetImagesDir, "bottle_1.jpg")
        assertTrue(restoredRecipeFile.exists())
        assertTrue(restoredBottleFile.exists())
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), restoredRecipeFile.readBytes())
        assertArrayEquals(byteArrayOf(5, 6, 7, 8), restoredBottleFile.readBytes())
        assertEquals(restoredRecipeFile.toURI().toString(), restored.recipes.first().imageUri)
        assertEquals(restoredBottleFile.toURI().toString(), restored.bottles.first().imageUri)
    }

    @Test
    fun `import supports legacy plain JSON backups`() {
        val original = BarBackup(
            ingredients = listOf(IngredientEntity(id = 1, name = "Rum", isPerishable = false)),
            bottles = emptyList(),
            recipes = emptyList(),
            ingredientRefs = emptyList(),
            ratings = emptyList(),
        )
        val jsonBytes = Json.encodeToString(original).toByteArray(Charsets.UTF_8)
        val targetImagesDir = tempFolder.newFolder("legacy_images")

        val restored = codec.importBackupZip(ByteArrayInputStream(jsonBytes), targetImagesDir)
        assertEquals(original, restored)
    }

    @Test(expected = IllegalStateException::class)
    fun `import rejects ZIP archive missing backup json`() {
        val badZip = ByteArrayOutputStream().use { out ->
            ZipOutputStream(out).use { zout ->
                zout.putNextEntry(ZipEntry("images/test.jpg"))
                zout.write(byteArrayOf(1, 2, 3))
                zout.closeEntry()
            }
            out.toByteArray()
        }

        codec.importBackupZip(ByteArrayInputStream(badZip), tempFolder.newFolder("bad_zip_images"))
    }
}

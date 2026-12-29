package com.cocktailcraft.android.ui.detail

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.cocktailcraft.android.data.local.entity.*
import com.cocktailcraft.android.domain.repository.CocktailRepository
import com.cocktailcraft.android.ui.navigation.Destination
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import javax.inject.Inject

data class RecipeDetailUiState(
    val recipe: CocktailRecipeEntity? = null,
    val ingredients: List<RecipeIngredient> = emptyList(),
    val ratings: List<RecipeVersionHistoryEntity> = emptyList(),
    val isLoading: Boolean = true,
    val selectedRating: RecipeVersionHistoryEntity? = null,
    val selectedRatingIngredients: List<IngredientSnapshot> = emptyList(),
    val matchingBottles: List<BottleStockEntity> = emptyList(),
    val selectedIngredientName: String? = null,
)

@HiltViewModel
class RecipeDetailViewModel @Inject constructor(
    private val repository: CocktailRepository,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val recipeId: Long = savedStateHandle.toRoute<Destination.RecipeDetail>().recipeId
    private val json = Json { ignoreUnknownKeys = true }

    private val _currentTime = MutableStateFlow(System.currentTimeMillis())
    private val _selectedRating = MutableStateFlow<RecipeVersionHistoryEntity?>(null)
    private val _selectedRatingIngredients = MutableStateFlow<List<IngredientSnapshot>>(emptyList())
    private val _matchingBottles = MutableStateFlow<List<BottleStockEntity>>(emptyList())
    private val _selectedIngredientName = MutableStateFlow<String?>(null)

    @OptIn(ExperimentalCoroutinesApi::class)
    private val recipeIngredientsFlow = _currentTime.flatMapLatest { now ->
        repository.getIngredientsForRecipeFlow(recipeId, now)
    }

    val uiState: StateFlow<RecipeDetailUiState> = combine(
        repository.getRecipeByIdFlow(recipeId),
        recipeIngredientsFlow,
        repository.getVersionHistory(recipeId),
        combine(_selectedRating, _selectedRatingIngredients) { rating, ingredients -> rating to ingredients },
        combine(_matchingBottles, _selectedIngredientName) { bottles, name -> bottles to name },
    ) { recipe, ingredients, ratings, ratingSelection, bottleSelection ->
        RecipeDetailUiState(
            recipe = recipe,
            ingredients = ingredients,
            ratings = ratings,
            isLoading = false,
            selectedRating = ratingSelection.first,
            selectedRatingIngredients = ratingSelection.second,
            matchingBottles = bottleSelection.first,
            selectedIngredientName = bottleSelection.second,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = RecipeDetailUiState(isLoading = true),
    )

    fun refreshTime() {
        _currentTime.value = System.currentTimeMillis()
    }

    fun loadMatchingBottles(ingredientId: Long, ingredientName: String) {
        viewModelScope.launch {
            val bottles = repository.getBottlesForIngredient(ingredientId)
            _matchingBottles.value = bottles
            _selectedIngredientName.value = ingredientName
        }
    }

    fun clearMatchingBottles() {
        _matchingBottles.value = emptyList()
        _selectedIngredientName.value = null
    }

    fun addRating(rating: Float, notes: String?) {
        val currentState = uiState.value
        val currentRecipe = currentState.recipe ?: return

        viewModelScope.launch {
            val snapshots = currentState.ingredients.map {
                IngredientSnapshot(
                    ingredientId = it.ingredientId,
                    ingredientName = it.ingredientName,
                    amount = it.amount,
                    unit = it.unit,
                    assignedBottleId = it.assignedBottleId,
                    assignedBottleName = it.assignedBottleName,
                    preferredBrand = it.preferredBrand?.takeIf { brand -> brand.isNotBlank() },
                )
            }

            val nextRatingNumber = (currentState.ratings.maxOfOrNull { it.versionNumber } ?: 0) + 1
            val ratingEntry = RecipeVersionHistoryEntity(
                recipeId = recipeId,
                versionNumber = nextRatingNumber,
                timestamp = System.currentTimeMillis(),
                rating = rating,
                tweakNotes = notes?.trim()?.takeIf { it.isNotEmpty() },
                instructions = currentRecipe.instructions,
                glassType = currentRecipe.glassType,
                ingredientsJson = json.encodeToString(snapshots),
            )
            repository.addVersion(ratingEntry)
        }
    }

    fun updateRating(version: RecipeVersionHistoryEntity, newRating: Float, newNotes: String?) {
        viewModelScope.launch {
            val updated = version.copy(
                rating = newRating,
                tweakNotes = newNotes?.trim()?.takeIf { it.isNotEmpty() },
            )
            repository.updateVersion(updated)
            selectRating(null)
        }
    }

    fun deleteRating(version: RecipeVersionHistoryEntity) {
        viewModelScope.launch {
            repository.deleteVersion(version)
            selectRating(null)
        }
    }

    fun selectRating(rating: RecipeVersionHistoryEntity?) {
        val ingredients = if (rating != null) {
            try {
                json.decodeFromString<List<IngredientSnapshot>>(rating.ingredientsJson)
            } catch (_: Exception) {
                emptyList()
            }
        } else {
            emptyList()
        }

        _selectedRating.value = rating
        _selectedRatingIngredients.value = ingredients
    }

    fun restoreRating(rating: RecipeVersionHistoryEntity) {
        val currentRecipe = uiState.value.recipe ?: return
        viewModelScope.launch {
            val restoredRecipe = currentRecipe.copy(
                instructions = rating.instructions,
                glassType = rating.glassType,
            )

            val snapshots: List<IngredientSnapshot> = try {
                json.decodeFromString(rating.ingredientsJson)
            } catch (_: Exception) {
                emptyList()
            }

            val ingredientRefs = snapshots.mapNotNull { snapshot ->
                val resolvedIngredientId = repository.getIngredientById(snapshot.ingredientId)?.id
                    ?: snapshot.ingredientName.takeIf { it.isNotBlank() }?.let {
                        repository.getOrCreateIngredient(it)
                    }
                    ?: return@mapNotNull null

                val validBottleId = snapshot.assignedBottleId?.let { bottleId ->
                    repository.getBottleById(bottleId)?.id
                }

                RecipeIngredientCrossRefEntity(
                    recipeId = recipeId,
                    ingredientId = resolvedIngredientId,
                    amount = snapshot.amount,
                    unit = snapshot.unit,
                    assignedBottleId = validBottleId,
                    preferredBrand = snapshot.preferredBrand?.takeIf { it.isNotBlank() },
                )
            }

            repository.saveRecipe(restoredRecipe, ingredientRefs)
            selectRating(null)
        }
    }

    fun deleteRecipe(onSuccess: () -> Unit) {
        val recipe = uiState.value.recipe ?: return
        viewModelScope.launch {
            repository.deleteRecipe(recipe)
            onSuccess()
        }
    }
}

package com.cocktailcraft.android.ui.addedit

import android.net.Uri
import androidx.core.net.toUri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.cocktailcraft.android.data.local.entity.*
import com.cocktailcraft.android.domain.repository.CocktailRepository
import com.cocktailcraft.android.domain.repository.NetworkRecipeRepository
import com.cocktailcraft.android.domain.repository.RemoteRecipe
import com.cocktailcraft.android.ui.navigation.Destination
import com.cocktailcraft.android.util.FilePersistenceHelper
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

data class IngredientInputState(
    val ingredient: IngredientEntity? = null,
    val pendingName: String? = null,
    val amount: String = "",
    val unit: IngredientUnit = IngredientUnit.CL,
    val assignedBottleId: Long? = null,
    val preferredBrand: String? = null,
)

data class AddEditRecipeUiState(
    val recipeId: Long? = null,
    val name: String = "",
    val instructions: String = "",
    val glassType: String = "",
    val sourceType: SourceType = SourceType.ORIGINAL,
    val imageUri: Uri? = null,
    val ingredients: List<IngredientInputState> = listOf(IngredientInputState()),
    val availableIngredients: List<IngredientEntity> = emptyList(),
    val ingredientUsages: Map<Long, Int> = emptyMap(),
    val inventory: List<BottleItem> = emptyList(),
    val isSaving: Boolean = false,
    val isSaved: Boolean = false,
    val isFetching: Boolean = false,
    val isInitialLoadDone: Boolean = false,
    val searchResults: List<RemoteRecipe> = emptyList(),
    val userMessage: String? = null,
)

@HiltViewModel
class AddEditRecipeViewModel @Inject constructor(
    private val repository: CocktailRepository,
    private val networkRepository: NetworkRecipeRepository,
    private val filePersistenceHelper: FilePersistenceHelper,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val recipeId: Long? = savedStateHandle.toRoute<Destination.AddEditRecipe>().recipeId

    private val _uiState = MutableStateFlow(AddEditRecipeUiState(recipeId = recipeId))
    val uiState: StateFlow<AddEditRecipeUiState> = _uiState.asStateFlow()

    init {
        combine(
            repository.getAllIngredients(),
            repository.getAllBottles(),
            repository.getIngredientUsageCounts(),
        ) { ingredients, bottles, usages ->
            _uiState.update { state ->
                state.copy(
                    availableIngredients = ingredients,
                    inventory = bottles,
                    ingredientUsages = usages,
                    isInitialLoadDone = state.isInitialLoadDone || (recipeId == null),
                )
            }
        }.launchIn(viewModelScope)

        if (recipeId != null) {
            viewModelScope.launch {
                val ingredients = repository.getAllIngredients().first()
                loadExistingRecipe(recipeId, ingredients)
            }
        }
    }

    private suspend fun loadExistingRecipe(id: Long, availableIngredients: List<IngredientEntity>) {
        val recipe = repository.getRecipeById(id)
        if (recipe != null) {
            val ingredients = repository.getIngredientsForRecipe(id, System.currentTimeMillis())
            _uiState.update { state ->
                state.copy(
                    name = recipe.name,
                    instructions = recipe.instructions,
                    glassType = recipe.glassType,
                    sourceType = recipe.sourceType,
                    imageUri = recipe.imageUri?.toUri(),
                    ingredients = ingredients.map { ing ->
                        IngredientInputState(
                            ingredient = availableIngredients.find { it.id == ing.ingredientId },
                            amount = ing.amount.formatAmount(),
                            unit = ing.unit,
                            assignedBottleId = ing.assignedBottleId,
                            preferredBrand = ing.preferredBrand?.takeIf { it.isNotBlank() },
                        )
                    }.ifEmpty { listOf(IngredientInputState()) },
                    isInitialLoadDone = true,
                )
            }
        } else {
            _uiState.update { it.copy(isInitialLoadDone = true) }
        }
    }

    fun onNameChange(name: String) {
        _uiState.update { it.copy(name = name) }
    }

    fun onInstructionsChange(instructions: String) {
        _uiState.update { it.copy(instructions = instructions) }
    }

    fun onGlassTypeChange(glassType: String) {
        _uiState.update { it.copy(glassType = glassType) }
    }

    fun clearUserMessage() {
        _uiState.update { it.copy(userMessage = null) }
    }

    fun onImageSelected(uri: Uri?) {
        viewModelScope.launch {
            val localUri = uri?.let { filePersistenceHelper.saveImageToInternalStorage(it) }
            _uiState.update { it.copy(imageUri = localUri) }
        }
    }

    fun fetchClassicSpecs() {
        val name = _uiState.value.name.trim()
        if (name.isBlank()) {
            _uiState.update { it.copy(userMessage = "Enter a cocktail name first to look up classic specs.") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isFetching = true) }
            try {
                val results = networkRepository.searchRecipes(name)
                val exactMatch = results.find { it.name.equals(name, ignoreCase = true) }

                if ((results.size == 1) && (exactMatch != null)) {
                    onSearchResultSelected(results.first())
                } else if (results.isNotEmpty()) {
                    _uiState.update { it.copy(searchResults = results, isFetching = false) }
                } else {
                    _uiState.update {
                        it.copy(
                            isFetching = false,
                            searchResults = emptyList(),
                            userMessage = "No classic recipes found for \"$name\".",
                        )
                    }
                }
            } catch (_: Exception) {
                _uiState.update {
                    it.copy(
                        isFetching = false,
                        searchResults = emptyList(),
                        userMessage = "Could not fetch classic recipes. Check your connection.",
                    )
                }
            }
        }
    }

    fun onSearchResultSelected(remote: RemoteRecipe) {
        val available = _uiState.value.availableIngredients
        val mappedIngredients = remote.ingredients.map { remoteIng ->
            val exactMatch = available.find { it.name.equals(remoteIng.name, ignoreCase = true) }
            val fallbackMatch = if (exactMatch == null) {
                available.find { remoteIng.name.contains(it.name, ignoreCase = true) }
            } else {
                null
            }

            val existingMatch = exactMatch ?: fallbackMatch

            if (existingMatch != null) {
                IngredientInputState(
                    ingredient = existingMatch,
                    amount = if (remoteIng.amount > 0) remoteIng.amount.formatAmount() else "",
                    unit = remoteIng.unit,
                )
            } else {
                IngredientInputState(
                    pendingName = remoteIng.name,
                    amount = if (remoteIng.amount > 0) remoteIng.amount.formatAmount() else "",
                    unit = remoteIng.unit,
                )
            }
        }

        _uiState.update {
            it.copy(
                name = remote.name,
                instructions = remote.instructions,
                glassType = remote.glassType,
                sourceType = SourceType.CLASSIC,
                ingredients = mappedIngredients.ifEmpty { listOf(IngredientInputState()) },
                imageUri = remote.imageUri?.toUri(),
                isFetching = false,
                searchResults = emptyList(),
            )
        }
    }

    fun onSearchDialogDismiss() {
        _uiState.update { it.copy(searchResults = emptyList()) }
    }

    fun addIngredient() {
        _uiState.update { it.copy(ingredients = it.ingredients + IngredientInputState()) }
    }

    fun removeIngredient(index: Int) {
        _uiState.update {
            val newList = it.ingredients.toMutableList()
            if (newList.size > 1) {
                newList.removeAt(index)
            }
            it.copy(ingredients = newList)
        }
    }

    fun updateIngredient(index: Int, update: (IngredientInputState) -> IngredientInputState) {
        _uiState.update {
            val newList = it.ingredients.toMutableList()
            newList[index] = update(newList[index])
            it.copy(ingredients = newList)
        }
    }

    fun onAddNewIngredient(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            repository.getOrCreateIngredient(trimmed)
        }
    }

    fun deleteCatalogIngredient(ingredient: IngredientEntity) {
        viewModelScope.launch {
            repository.deleteIngredient(ingredient)
        }
    }

    fun renameIngredient(ingredient: IngredientEntity, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            repository.renameOrMergeIngredient(ingredient, trimmed)
        }
    }

    fun saveRecipe() {
        val currentState = _uiState.value
        if (currentState.isSaving) return

        val trimmedName = currentState.name.trim()
        if (trimmedName.isEmpty()) {
            _uiState.update { it.copy(userMessage = "Please enter a recipe name.") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true) }

            val finalIngredientRefs = currentState.ingredients.mapNotNull { input ->
                val ingredientId = when {
                    input.ingredient != null -> input.ingredient.id
                    !input.pendingName.isNullOrBlank() -> {
                        repository.getOrCreateIngredient(input.pendingName)
                    }
                    else -> null
                }

                ingredientId?.let { id ->
                    val normalizedBrand = input.preferredBrand?.trim()?.takeIf { it.isNotEmpty() }
                    RecipeIngredientCrossRefEntity(
                        recipeId = currentState.recipeId ?: 0,
                        ingredientId = id,
                        amount = if (input.unit == IngredientUnit.TOP_UP) {
                            0.0
                        } else {
                            input.amount.replace(',', '.').toDoubleOrNull() ?: 0.0
                        },
                        unit = input.unit,
                        assignedBottleId = input.assignedBottleId,
                        preferredBrand = normalizedBrand,
                    )
                }
            }

            val recipe = CocktailRecipeEntity(
                id = currentState.recipeId ?: 0,
                name = trimmedName,
                instructions = currentState.instructions.trim(),
                imageUri = currentState.imageUri?.toString(),
                glassType = currentState.glassType,
                sourceType = currentState.sourceType,
            )

            repository.saveRecipe(recipe, finalIngredientRefs)
            _uiState.update { it.copy(isSaving = false, isSaved = true) }
        }
    }
}

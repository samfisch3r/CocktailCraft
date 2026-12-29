package com.cocktailcraft.android.ui.inventory

import android.net.Uri
import androidx.core.net.toUri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.cocktailcraft.android.data.local.entity.BottleStockEntity
import com.cocktailcraft.android.data.local.entity.IngredientEntity
import com.cocktailcraft.android.domain.repository.CocktailRepository
import com.cocktailcraft.android.ui.navigation.Destination
import com.cocktailcraft.android.util.FilePersistenceHelper
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AddBottleUiState(
    val bottleId: Long? = null,
    val name: String = "",
    val selectedIngredient: IngredientEntity? = null,
    val availableIngredients: List<IngredientEntity> = emptyList(),
    val ingredientUsages: Map<Long, Int> = emptyMap(),
    val isTemporary: Boolean = false,
    val existingExpiresAt: Long? = null,
    val inStock: Boolean = true,
    val notes: String = "",
    val imageUri: Uri? = null,
    val isSaving: Boolean = false,
    val isSaved: Boolean = false,
    val isDeleted: Boolean = false,
    val isInitialLoadDone: Boolean = false,
    val userMessage: String? = null,
)

@HiltViewModel
class AddBottleViewModel @Inject constructor(
    private val repository: CocktailRepository,
    private val filePersistenceHelper: FilePersistenceHelper,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val bottleId: Long? = savedStateHandle.toRoute<Destination.AddBottle>().bottleId

    private val _uiState = MutableStateFlow(AddBottleUiState(bottleId = bottleId))
    val uiState: StateFlow<AddBottleUiState> = _uiState.asStateFlow()

    init {
        combine(
            repository.getAllIngredients(),
            repository.getIngredientUsageCounts(),
        ) { ingredients, usages ->
            _uiState.update { state ->
                val updatedSelected = state.selectedIngredient?.let { selected ->
                    ingredients.find { it.id == selected.id } ?: selected
                }
                state.copy(
                    availableIngredients = ingredients,
                    ingredientUsages = usages,
                    selectedIngredient = updatedSelected,
                )
            }
        }.launchIn(viewModelScope)

        viewModelScope.launch {
            if (bottleId != null) {
                loadExistingBottle(bottleId)
            } else {
                _uiState.update { it.copy(isInitialLoadDone = true) }
            }
        }
    }

    private suspend fun loadExistingBottle(id: Long) {
        val bottle = repository.getBottleById(id)
        if (bottle != null) {
            val ingredient = repository.getIngredientById(bottle.ingredientId)
            _uiState.update { state ->
                state.copy(
                    name = bottle.name,
                    selectedIngredient = ingredient,
                    notes = bottle.notes ?: "",
                    imageUri = bottle.imageUri?.toUri(),
                    isTemporary = bottle.expiresAt != null,
                    existingExpiresAt = bottle.expiresAt,
                    inStock = bottle.inStock,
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

    fun onIngredientChange(ingredient: IngredientEntity) {
        _uiState.update { it.copy(selectedIngredient = ingredient) }
    }

    fun onTemporaryChange(isTemporary: Boolean) {
        _uiState.update { it.copy(isTemporary = isTemporary) }
    }

    fun onInStockChange(inStock: Boolean) {
        _uiState.update { it.copy(inStock = inStock) }
    }

    fun onNotesChange(notes: String) {
        _uiState.update { it.copy(notes = notes) }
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

    fun saveBottle() {
        val state = _uiState.value
        if (state.isSaving) return

        val trimmedName = state.name.trim()
        if (trimmedName.isEmpty()) {
            _uiState.update { it.copy(userMessage = "Please enter a brand or item name.") }
            return
        }
        val selectedIngredient = state.selectedIngredient
        if (selectedIngredient == null) {
            _uiState.update { it.copy(userMessage = "Please select a catalog ingredient.") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true) }
            val expiresAt = if (state.isTemporary) {
                state.existingExpiresAt ?: (System.currentTimeMillis() + SEVEN_DAYS_MILLIS)
            } else {
                null
            }

            val bottle = BottleStockEntity(
                id = state.bottleId ?: 0,
                ingredientId = selectedIngredient.id,
                name = trimmedName,
                notes = state.notes.trim().takeIf { it.isNotEmpty() },
                imageUri = state.imageUri?.toString(),
                expiresAt = expiresAt,
                inStock = state.inStock,
            )

            if (state.bottleId == null) {
                repository.addBottle(bottle)
            } else {
                repository.updateBottle(bottle)
            }
            _uiState.update { it.copy(isSaving = false, isSaved = true) }
        }
    }

    fun deleteBottle() {
        val id = _uiState.value.bottleId ?: return
        viewModelScope.launch {
            repository.deleteBottle(id)
            _uiState.update { it.copy(isDeleted = true) }
        }
    }

    fun onAddNewIngredient(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            val id = repository.getOrCreateIngredient(trimmed)
            val saved = repository.getIngredientById(id)
            if (saved != null) {
                _uiState.update { it.copy(selectedIngredient = saved) }
            }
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

    companion object {
        private const val SEVEN_DAYS_MILLIS = 7 * 24 * 60 * 60 * 1000L
    }
}

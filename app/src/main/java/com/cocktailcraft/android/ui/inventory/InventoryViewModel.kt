package com.cocktailcraft.android.ui.inventory

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cocktailcraft.android.data.local.entity.BottleItem
import com.cocktailcraft.android.data.local.entity.RecipeWithMissingCount
import com.cocktailcraft.android.domain.repository.CocktailRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

data class InventoryUiState(
    val bottles: List<BottleItem> = emptyList(),
    val searchQuery: String = "",
    val isLoading: Boolean = false,
    val selectedImageUri: String? = null,
    val selectedBottle: BottleItem? = null,
    val matchingRecipes: List<RecipeWithMissingCount> = emptyList(),
    val currentTime: Long = System.currentTimeMillis(),
)

@HiltViewModel
class InventoryViewModel @Inject constructor(
    private val repository: CocktailRepository,
) : ViewModel() {

    private val _currentTime = MutableStateFlow(System.currentTimeMillis())
    private val _searchQuery = MutableStateFlow("")
    private val _selectedImageUri = MutableStateFlow<String?>(null)
    private val _selectedBottle = MutableStateFlow<BottleItem?>(null)

    @OptIn(ExperimentalCoroutinesApi::class)
    val uiState: StateFlow<InventoryUiState> = combine(
        repository.getAllBottles(),
        _searchQuery,
        _selectedImageUri,
        _selectedBottle,
        _currentTime,
    ) { bottles, query, selectedImage, selectedBottle, now ->
        val filteredBottles = if (query.isBlank()) {
            bottles
        } else {
            bottles.filter {
                it.brandName.contains(query, ignoreCase = true) ||
                    it.ingredientName.contains(query, ignoreCase = true)
            }
        }
        InventoryUiState(
            bottles = filteredBottles,
            searchQuery = query,
            selectedImageUri = selectedImage,
            selectedBottle = selectedBottle,
            currentTime = now,
        )
    }.flatMapLatest { state ->
        if (state.selectedBottle != null) {
            repository.getRecipesMatchingBottle(state.selectedBottle.id, state.currentTime).map { recipes ->
                state.copy(matchingRecipes = recipes)
            }
        } else {
            flowOf(state.copy(matchingRecipes = emptyList()))
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = InventoryUiState(isLoading = true),
    )

    fun refreshTime() {
        _currentTime.value = System.currentTimeMillis()
    }

    fun onSearchQueryChange(query: String) {
        _searchQuery.value = query
    }

    fun showImage(uri: String?) {
        _selectedImageUri.value = uri
    }

    fun hideImage() {
        _selectedImageUri.value = null
    }

    fun selectBottle(bottle: BottleItem?) {
        _selectedBottle.value = bottle
    }

    fun refreshBottle(bottleId: Long) {
        viewModelScope.launch {
            val bottle = repository.getBottleById(bottleId) ?: return@launch
            val now = System.currentTimeMillis()
            val updated = bottle.copy(
                expiresAt = now + SEVEN_DAYS_MILLIS,
            )
            repository.updateBottle(updated)
            _currentTime.value = now
        }
    }

    companion object {
        private const val SEVEN_DAYS_MILLIS = 7 * 24 * 60 * 60 * 1000L
    }
}

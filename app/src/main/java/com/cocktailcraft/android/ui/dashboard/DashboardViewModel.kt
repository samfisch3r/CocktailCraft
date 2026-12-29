package com.cocktailcraft.android.ui.dashboard

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cocktailcraft.android.data.local.entity.RecipeWithRating
import com.cocktailcraft.android.domain.repository.CocktailRepository
import com.cocktailcraft.android.util.FilePersistenceHelper
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.text.Collator
import javax.inject.Inject

data class DashboardUiState(
    val recipes: List<RecipeWithRating> = emptyList(),
    val unratedRecipes: List<RecipeWithRating> = emptyList(),
    val isLoading: Boolean = false,
    val userMessage: String? = null,
)

@HiltViewModel
class DashboardViewModel @Inject constructor(
    private val repository: CocktailRepository,
    private val filePersistenceHelper: FilePersistenceHelper,
) : ViewModel() {

    private val _currentTime = MutableStateFlow(System.currentTimeMillis())
    private val _userMessage = MutableStateFlow<String?>(null)

    @OptIn(ExperimentalCoroutinesApi::class)
    private val availableRecipesFlow = _currentTime.flatMapLatest { now ->
        repository.getAvailableRecipes(now)
    }

    val uiState: StateFlow<DashboardUiState> = combine(
        availableRecipesFlow,
        repository.getUnratedRecipes(),
        _userMessage,
    ) { available, unrated, message ->
        val collator = Collator.getInstance()
        val sortedAvailable = available.sortedWith(
            compareBy<RecipeWithRating> { it.averageRating != null }
                .thenComparator { a, b -> collator.compare(a.recipe.name, b.recipe.name) },
        )
        val availableIds = sortedAvailable.asSequence().map { it.recipe.id }.toSet()
        DashboardUiState(
            recipes = sortedAvailable,
            unratedRecipes = unrated.filter { it.recipe.id !in availableIds }.take(5),
            isLoading = false,
            userMessage = message,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = DashboardUiState(isLoading = true),
    )

    fun refreshTime() {
        _currentTime.value = System.currentTimeMillis()
    }

    fun clearUserMessage() {
        _userMessage.value = null
    }

    fun exportBackup(uri: Uri) {
        viewModelScope.launch {
            try {
                val backup = repository.getFullBackup()
                filePersistenceHelper.exportBackupToUri(backup, uri)
                _userMessage.value = "Backup exported successfully."
            } catch (e: Exception) {
                _userMessage.value = "Export failed: ${e.message ?: "Unknown error"}"
            }
        }
    }

    fun restoreBackup(uri: Uri) {
        viewModelScope.launch {
            try {
                val backup = filePersistenceHelper.importBackupFromUri(uri)
                repository.restoreBackup(backup)
                refreshTime()
                _userMessage.value = "Backup restored successfully."
            } catch (e: Exception) {
                _userMessage.value = "Restore failed: ${e.message ?: "Invalid backup file"}"
            }
        }
    }
}

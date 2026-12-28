package dev.bookkeeper.android.feature.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.bookkeeper.android.core.network.ApiResult
import dev.bookkeeper.android.core.network.generated.apis.DefaultApi
import dev.bookkeeper.android.core.network.generated.models.CreateShelfInput
import dev.bookkeeper.android.core.network.generated.models.Shelf
import dev.bookkeeper.android.core.network.generated.models.UpdateShelfInput
import dev.bookkeeper.android.core.network.safeApiCall
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

data class CategoriesUiState(
    val categories: List<Shelf> = emptyList(),
    val isRefreshing: Boolean = false,
    val isMutating: Boolean = false,
    val error: String? = null,
)

@HiltViewModel
class CategoriesViewModel @Inject constructor(
    private val api: DefaultApi,
) : ViewModel() {

    private val _uiState = MutableStateFlow(CategoriesUiState())
    val uiState: StateFlow<CategoriesUiState> = _uiState.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _uiState.update { it.copy(isRefreshing = true, error = null) }
            when (val result = safeApiCall { api.listShelves() }) {
                is ApiResult.Success -> {
                    _uiState.update {
                        it.copy(
                            categories = result.data.items,
                            isRefreshing = false,
                        )
                    }
                }
                is ApiResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isRefreshing = false,
                            error = result.message,
                        )
                    }
                }
            }
        }
    }

    fun createCategory(name: String, description: String?) {
        val trimmedName = name.trim()
        if (trimmedName.isEmpty()) return
        val trimmedDescription = description?.trim()?.ifEmpty { null }
        viewModelScope.launch {
            _uiState.update { it.copy(isMutating = true, error = null) }
            val input = CreateShelfInput(name = trimmedName, description = trimmedDescription)
            when (val result = safeApiCall { api.createShelf(input) }) {
                is ApiResult.Success -> {
                    _uiState.update { state ->
                        state.copy(
                            categories = (state.categories + result.data).sortedBy { it.name.lowercase() },
                            isMutating = false,
                        )
                    }
                }
                is ApiResult.Failure -> {
                    _uiState.update { it.copy(isMutating = false, error = result.message) }
                }
            }
        }
    }

    fun updateCategory(id: String, name: String, description: String?) {
        val trimmedName = name.trim()
        if (trimmedName.isEmpty()) return
        val trimmedDescription = description?.trim()?.ifEmpty { null }
        viewModelScope.launch {
            _uiState.update { it.copy(isMutating = true, error = null) }
            val input = UpdateShelfInput(name = trimmedName, description = trimmedDescription)
            when (val result = safeApiCall { api.updateShelf(UUID.fromString(id), input) }) {
                is ApiResult.Success -> {
                    _uiState.update { state ->
                        state.copy(
                            categories = state.categories
                                .map { if (it.id == result.data.id) result.data else it }
                                .sortedBy { it.name.lowercase() },
                            isMutating = false,
                        )
                    }
                }
                is ApiResult.Failure -> {
                    _uiState.update { it.copy(isMutating = false, error = result.message) }
                }
            }
        }
    }

    fun deleteCategory(id: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isMutating = true, error = null) }
            when (val result = safeApiCall { api.deleteShelf(UUID.fromString(id)) }) {
                is ApiResult.Success -> {
                    _uiState.update { state ->
                        state.copy(
                            categories = state.categories.filterNot { it.id.toString() == id },
                            isMutating = false,
                        )
                    }
                }
                is ApiResult.Failure -> {
                    _uiState.update { it.copy(isMutating = false, error = result.message) }
                }
            }
        }
    }
}

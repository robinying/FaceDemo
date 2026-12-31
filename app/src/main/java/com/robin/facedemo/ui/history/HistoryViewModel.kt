package com.robin.facedemo.ui.history

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.robin.facedemo.domain.model.HistoryType
import com.robin.facedemo.domain.model.RecognitionHistoryItem
import com.robin.facedemo.domain.repository.HistoryRepository
import com.robin.facedemo.domain.service.HistoryCsvFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class HistoryUiState(
    val selectedFilter: HistoryType? = null,
    val items: List<RecognitionHistoryItem> = emptyList(),
    val isExporting: Boolean = false
)

@OptIn(ExperimentalCoroutinesApi::class)
class HistoryViewModel(
    private val appContext: Context,
    private val historyRepository: HistoryRepository
) : ViewModel() {

    private val _selectedFilter = MutableStateFlow<HistoryType?>(null)
    private val _isExporting = MutableStateFlow(false)

    private val _events = Channel<String>(Channel.BUFFERED)
    val events: Flow<String> = _events.receiveAsFlow()

    val uiState: StateFlow<HistoryUiState> = combine(
        _selectedFilter,
        _selectedFilter.flatMapLatest { filter -> historyRepository.observeHistory(filter) },
        _isExporting
    ) { filter, items, exporting ->
        HistoryUiState(
            selectedFilter = filter,
            items = items,
            isExporting = exporting
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = HistoryUiState()
    )

    fun setFilter(filter: HistoryType?) {
        _selectedFilter.value = filter
    }

    fun deleteItem(id: Long) {
        viewModelScope.launch {
            try {
                historyRepository.deleteById(id)
                _events.trySend("已删除该条记录")
            } catch (e: Exception) {
                _events.trySend("删除失败: ${e.message}")
            }
        }
    }

    fun clearAll() {
        viewModelScope.launch {
            try {
                historyRepository.clearAll()
                _events.trySend("已清空全部历史记录")
            } catch (e: Exception) {
                _events.trySend("清空失败: ${e.message}")
            }
        }
    }

    fun exportCsvToUri(targetUri: Uri) {
        if (_isExporting.value) return
        viewModelScope.launch {
            _isExporting.value = true
            try {
                val filter = _selectedFilter.value
                val all = historyRepository.getAllSnapshot()
                val toExport = if (filter == null) all else all.filter { it.type == filter }
                val csv = HistoryCsvFormatter.format(toExport)
                withContext(Dispatchers.IO) {
                    appContext.contentResolver.openOutputStream(targetUri)?.use { out ->
                        out.write(csv.toByteArray(Charsets.UTF_8))
                        out.flush()
                    } ?: throw IllegalStateException("无法写入导出文件")
                }
                _events.trySend("已导出 ${toExport.size} 条记录到 CSV")
            } catch (e: Exception) {
                _events.trySend("导出 CSV 失败: ${e.message}")
            } finally {
                _isExporting.value = false
            }
        }
    }
}

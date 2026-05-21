package io.pocketdj.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.pocketdj.app.llm.ModelState
import io.pocketdj.app.llm.TalkGeneratorService
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val talkGeneratorService: TalkGeneratorService,
) : ViewModel() {

    val modelState: StateFlow<ModelState> = talkGeneratorService.modelStateFlow

    fun downloadModel() {
        viewModelScope.launch {
            talkGeneratorService.initialize()
        }
    }

    fun retryDownload() {
        viewModelScope.launch {
            talkGeneratorService.retryInitialize()
        }
    }
}

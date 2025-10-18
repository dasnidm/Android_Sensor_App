package com.example.sensor

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

object FileReceivedEventBus {
    private val _fileReceivedEvents = MutableSharedFlow<String>()
    val fileReceivedEvents: SharedFlow<String> = _fileReceivedEvents.asSharedFlow()
    
    suspend fun emitFileReceived(fileName: String) {
        _fileReceivedEvents.emit(fileName)
    }
}

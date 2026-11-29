package com.arick.androidlocalllmlab

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class LocalLlmRuntime {
    @Volatile private var loaded = false
    @Volatile private var modelPath: String? = null
    @Volatile private var loadError: String? = null

    suspend fun load(path: String, contextSize: Int = 2048) = withContext(Dispatchers.IO) {
        check(!loaded) { "A model is already loaded" }
        loadError = null
        loaded = NativeLlmBridge.load(path, contextSize)
        if (loaded) modelPath = path else loadError = NativeLlmBridge.lastError().ifBlank { "Native model loading failed without a diagnostic." }
        loaded
    }

    suspend fun primeSystemPrompt(prompt: String): Boolean = withContext(Dispatchers.IO) {
        check(loaded) { "Load a GGUF model first" }
        NativeLlmBridge.primeSystemPrompt(prompt)
    }

    suspend fun answer(prompt: String, maxTokens: Int = 256): String = withContext(Dispatchers.IO) {
        check(loaded) { "Load a GGUF model first" }
        NativeLlmBridge.generate(prompt, maxTokens)
    }

    suspend fun clearConversationCache() = withContext(Dispatchers.IO) {
        if (loaded) NativeLlmBridge.clearConversation()
    }

    suspend fun unload() = withContext(Dispatchers.IO) {
        if (loaded) NativeLlmBridge.unload()
        loaded = false
        modelPath = null
    }

    val isLoaded: Boolean get() = loaded
    val loadedModelName: String? get() = modelPath?.substringAfterLast('/')
    val lastLoadError: String? get() = loadError
}

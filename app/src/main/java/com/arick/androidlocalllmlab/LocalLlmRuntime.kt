package com.arick.androidlocalllmlab

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class LocalLlmRuntime {
    private val operationLock = Mutex()

    @Volatile private var loaded = false
    @Volatile private var modelPath: String? = null
    @Volatile private var loadError: String? = null

    suspend fun load(path: String, contextSize: Int = 2048): Boolean = withContext(Dispatchers.IO) {
        operationLock.withLock {
            check(!loaded) { "A model is already loaded" }
            loadError = null
            val success = NativeLlmBridge.load(path, contextSize)
            loaded = success
            if (success) {
                modelPath = path
                loadError = null
            } else {
                modelPath = null
                loadError = NativeLlmBridge.lastError().ifBlank {
                    "Native model loading failed without a diagnostic."
                }
            }
            success
        }
    }

    suspend fun primeSystemPrompt(prompt: String): Boolean = withContext(Dispatchers.IO) {
        operationLock.withLock {
            check(loaded) { "Load a GGUF model first" }
            NativeLlmBridge.primeSystemPrompt(prompt)
        }
    }

    suspend fun answer(prompt: String, maxTokens: Int = 256): String = withContext(Dispatchers.IO) {
        operationLock.withLock {
            check(loaded) { "Load a GGUF model first" }
            NativeLlmBridge.generate(prompt, maxTokens)
        }
    }

    suspend fun clearConversationCache() = withContext(Dispatchers.IO) {
        operationLock.withLock {
            if (loaded) NativeLlmBridge.clearConversation()
        }
    }

    suspend fun unload() = withContext(Dispatchers.IO) {
        operationLock.withLock {
            if (loaded) NativeLlmBridge.unload()
            loaded = false
            modelPath = null
            loadError = null
        }
    }

    val isLoaded: Boolean get() = loaded
    val loadedModelName: String? get() = modelPath?.substringAfterLast('/')
    val lastLoadError: String? get() = loadError
}

package io.github.novr.kawarimi.okhttp

public object KawarimiScenarioHeaders {
    public const val SCENARIO_ID: String = "X-Kawarimi-Scenario-Id"
    public const val KAWARIMI_ID: String = "X-Kawarimi-Id"
    public const val NEXT_KAWARIMI_ID: String = "X-Next-Kawarimi-Id"
}

internal object KawarimiScenarioTokens {
    private val allowed = Regex("""^[A-Za-z0-9._-]+$""")

    fun normalize(raw: String?): String? {
        val token = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (!allowed.matches(token)) return null
        return token
    }
}

internal class KawarimiScenarioClientState {
    private val lock = Any()
    private val kawarimiIdsByScenarioId = mutableMapOf<String, String>()

    fun kawarimiId(scenarioId: String): String? =
        synchronized(lock) {
            kawarimiIdsByScenarioId[scenarioId]
        }

    fun setKawarimiId(kawarimiId: String, scenarioId: String) {
        synchronized(lock) {
            kawarimiIdsByScenarioId[scenarioId] = kawarimiId
        }
    }

    fun reset(scenarioId: String) {
        synchronized(lock) {
            kawarimiIdsByScenarioId.remove(scenarioId)
        }
    }

    fun resetAll() {
        synchronized(lock) {
            kawarimiIdsByScenarioId.clear()
        }
    }
}
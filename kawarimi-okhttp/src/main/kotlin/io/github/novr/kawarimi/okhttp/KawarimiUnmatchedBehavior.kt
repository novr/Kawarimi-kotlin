package io.github.novr.kawarimi.okhttp

/** What [KawarimiInterceptor] does with a request that no scenario, rule or handler answers. */
public enum class KawarimiUnmatchedBehavior {
    /** Passes the request on, normally to the network. */
    PASSTHROUGH,

    /** Throws [KawarimiNoStubException] and never passes a request on, including WebSocket upgrades. */
    FAIL,
}

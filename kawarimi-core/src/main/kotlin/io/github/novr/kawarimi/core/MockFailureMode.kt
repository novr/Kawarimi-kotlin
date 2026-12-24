package io.github.novr.kawarimi.core

/** Failure simulated instead of returning the stub. Takes precedence over [StubResponse.delayMillis]. */
public enum class MockFailureMode {
    /** Never responds; ends only when the call is canceled or times out. */
    HANG,

    /** Fails immediately, before any response is returned. */
    CONNECTION_CLOSE,
}

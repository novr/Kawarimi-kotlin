package io.github.novr.kawarimi.okhttp

import java.io.IOException

/**
 * Nothing answers the request and [KawarimiUnmatchedBehavior.FAIL] is set.
 *
 * An [IOException] because OkHttp rethrows other exceptions on the dispatcher thread, which crashes an Android app.
 */
public class KawarimiNoStubException internal constructor(
    public val method: String,
    public val host: String,
    public val encodedPath: String,
) : IOException("No Kawarimi scenario, rule or handler answers $method $host$encodedPath")

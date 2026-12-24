package io.github.novr.kawarimi.okhttp

public object KawarimiHeaders {
    public const val OVERRIDE_NAME: String = "X-Kawarimi-Override"
    public const val OVERRIDE_VALUE: String = "true"

    /** Request header that narrows the matching rules to those with this `exampleId`. */
    public const val EXAMPLE_ID: String = "X-Kawarimi-Example-Id"
}
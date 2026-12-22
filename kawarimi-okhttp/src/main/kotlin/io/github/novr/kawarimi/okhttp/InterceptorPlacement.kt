package io.github.novr.kawarimi.okhttp

import kotlin.reflect.KClass
import okhttp3.Interceptor

public sealed interface InterceptorPlacement {
    public data object First : InterceptorPlacement

    public data object Last : InterceptorPlacement

    public class Before(
        public val target: KClass<out Interceptor>,
    ) : InterceptorPlacement

    public class After(
        public val target: KClass<out Interceptor>,
    ) : InterceptorPlacement
}
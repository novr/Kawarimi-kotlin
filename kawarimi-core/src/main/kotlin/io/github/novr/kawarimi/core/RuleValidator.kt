package io.github.novr.kawarimi.core

private val BODY_LESS_STATUSES = setOf(204, 205, 304)
private const val MAX_DELAY_MS = 30_000L

public object RuleValidator {
    public fun validate(rules: List<OverrideRule>): List<ValidationIssue> {
        val issues = mutableListOf<ValidationIssue>()
        val seenIds = mutableSetOf<String>()
        rules.forEach { rule ->
            if (rule.id.isBlank()) {
                issues +=
                    ValidationIssue(
                        severity = Severity.ERROR,
                        code = "EMPTY_RULE_ID",
                        ruleId = rule.id,
                        message = "Rule id must not be blank",
                    )
            } else if (!seenIds.add(rule.id)) {
                issues +=
                    ValidationIssue(
                        severity = Severity.ERROR,
                        code = "DUPLICATE_RULE_ID",
                        ruleId = rule.id,
                        message = "Duplicate rule id: ${rule.id}",
                    )
            }
            validatePath(rule, issues)
            validateHost(rule, issues)
            validateResponse(rule, issues)
        }
        return issues
    }

    private fun validatePath(rule: OverrideRule, issues: MutableList<ValidationIssue>) {
        val pathString =
            when (val path = rule.matcher.path) {
                is PathMatcher.Exact -> path.encodedPath
                is PathMatcher.Template -> path.pattern
                is PathMatcher.Prefix -> path.encodedPrefix
            }
        if (!pathString.startsWith("/")) {
            issues +=
                ValidationIssue(
                    severity = Severity.ERROR,
                    code = "INVALID_PATH",
                    ruleId = rule.id,
                    message = "Path must start with /: $pathString",
                )
        }
        if (rule.matcher.path is PathMatcher.Template) {
            templateError(pathString)?.let { message ->
                issues += ValidationIssue(Severity.ERROR, "INVALID_TEMPLATE", rule.id, message)
            }
        }
    }

    // Clients report IPv6 hosts without brackets and internationalized names as punycode.
    private val hostPattern = Regex("""[A-Za-z0-9._-]+|[0-9A-Fa-f.]*(:[0-9A-Fa-f.]*){2,}""")

    private fun validateHost(rule: OverrideRule, issues: MutableList<ValidationIssue>) {
        val host = rule.matcher.host ?: return
        if (!hostPattern.matches(host)) {
            issues +=
                ValidationIssue(
                    severity = Severity.ERROR,
                    code = "INVALID_HOST",
                    ruleId = rule.id,
                    message = "Host must be a bare ASCII name or address without scheme, port or path: '$host'",
                )
        }
    }

    private fun validateResponse(rule: OverrideRule, issues: MutableList<ValidationIssue>) {
        val response = rule.response
        val status = response.statusCode
        if (status !in 200..599) {
            issues +=
                ValidationIssue(
                    severity = Severity.ERROR,
                    code = "INVALID_STATUS",
                    ruleId = rule.id,
                    message = "Status code must be 200..599: $status",
                )
        }
        if (response.delayMillis !in 0..MAX_DELAY_MS) {
            issues +=
                ValidationIssue(
                    severity = Severity.ERROR,
                    code = "INVALID_DELAY",
                    ruleId = rule.id,
                    message = "delayMillis must be 0..$MAX_DELAY_MS: ${response.delayMillis}",
                )
        }
        val hasBody = response.hasBody()
        val bodyLess = status in BODY_LESS_STATUSES
        if (bodyLess && hasBody) {
            issues +=
                ValidationIssue(
                    severity = Severity.ERROR,
                    code = "BODY_ON_BODY_LESS_STATUS",
                    ruleId = rule.id,
                    message = "Body not allowed for status $status",
                )
        }
        if (hasBody && response.contentType.isNullOrBlank()) {
            issues +=
                ValidationIssue(
                    severity = Severity.ERROR,
                    code = "MISSING_CONTENT_TYPE",
                    ruleId = rule.id,
                    message = "contentType required when body is set",
                )
        }
        val contentTypeHeader = response.headers.entries.firstOrNull { (name, _) -> name.equals("Content-Type", true) }
        if (contentTypeHeader != null &&
            !contentTypeHeader.value.equals(response.contentType, ignoreCase = true)
        ) {
            issues +=
                ValidationIssue(
                    severity = Severity.ERROR,
                    code = "CONTENT_TYPE_MISMATCH",
                    ruleId = rule.id,
                    message = "Content-Type header conflicts with contentType field",
                )
        }
        val headers = response.headers.toList() + listOfNotNull(response.contentType?.let { "Content-Type" to it })
        headers.filterNot { (name, value) -> isValidHeader(name, value) }.forEach { (name, _) ->
            issues +=
                ValidationIssue(
                    severity = Severity.ERROR,
                    code = "INVALID_RESPONSE_HEADER",
                    ruleId = rule.id,
                    message = "Header name or value has characters HTTP clients reject: $name",
                )
        }
        response.headers.keys.forEach { name ->
            val lower = name.lowercase()
            if (lower in forbiddenResponseHeaders) {
                issues +=
                    ValidationIssue(
                        severity = Severity.ERROR,
                        code = "FORBIDDEN_RESPONSE_HEADER",
                        ruleId = rule.id,
                        message = "Header not allowed on stub response: $name",
                    )
            }
        }
    }

    // Same character ranges as okhttp3.Headers, which throws IllegalArgumentException outside them.
    private fun isValidHeader(name: String, value: String): Boolean =
        name.isNotEmpty() && name.all { it in '!'..'~' } && value.all { it == '\t' || it in ' '..'~' }

    private val forbiddenResponseHeaders =
        setOf(
            "content-length",
            "content-encoding",
            "transfer-encoding",
            "x-kawarimi-override",
        )
}
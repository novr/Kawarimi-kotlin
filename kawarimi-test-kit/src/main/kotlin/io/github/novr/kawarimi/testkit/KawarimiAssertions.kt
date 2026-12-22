package io.github.novr.kawarimi.testkit

import io.github.novr.kawarimi.core.OverrideRule
import io.github.novr.kawarimi.core.Severity
import java.nio.file.Path

public object KawarimiAssertions {
    public fun assertScenarios(
        scenarioPath: Path,
        openApiPath: Path,
        basePath: String? = null,
        ignored: Set<Endpoint> = emptySet(),
        loader: ScenarioLoader = KawarimiJsonScenarioLoader(),
        parser: OpenApiSpecParser = DefaultOpenApiSpecParser(),
    ) {
        val document = loader.load(scenarioPath)
        val spec = parser.parse(openApiPath)
        val expected = spec.endpoints(basePath)
        val issues =
            ScenarioCoverageVerifier.verify(document, expected, ignored).issues +
                OpenApiAlignmentVerifier.verify(document.rules, spec, basePath).issues
        check(VerificationReport(issues))
    }

    public fun assertRulesAligned(
        rules: List<OverrideRule>,
        openApiPath: Path,
        basePath: String? = null,
        parser: OpenApiSpecParser = DefaultOpenApiSpecParser(),
    ) {
        val spec = parser.parse(openApiPath)
        check(OpenApiAlignmentVerifier.verify(rules, spec, basePath))
    }

    private fun check(report: VerificationReport) {
        report.issues
            .filter { it.severity == Severity.WARNING }
            .forEach { System.err.println("Kawarimi WARNING ${it.describe()}") }
        report.assertValid()
    }
}

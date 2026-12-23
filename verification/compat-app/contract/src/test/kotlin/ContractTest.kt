import io.github.novr.kawarimi.generated.KawarimiSpec
import io.github.novr.kawarimi.testkit.KawarimiAssertions
import java.nio.file.Paths
import org.junit.jupiter.api.Test

class ContractTest {
    @Test
    fun generatedRulesAlign() {
        KawarimiAssertions.assertRulesAligned(KawarimiSpec.defaultRules(), Paths.get(System.getProperty("openapi")))
    }
}

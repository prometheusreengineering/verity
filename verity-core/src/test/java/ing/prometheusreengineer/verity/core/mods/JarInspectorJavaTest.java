package ing.prometheusreengineer.verity.core.mods;

import static org.assertj.core.api.Assertions.assertThat;

import ing.prometheusreengineer.verity.core.install.JavaRuntimeManager;
import ing.prometheusreengineer.verity.core.util.Json;
import java.util.Map;
import org.junit.jupiter.api.Test;

class JarInspectorJavaTest {
    static int min(String json) {
        return JarInspector.fabricMinJava(Json.tree("{\"java\":" + json + "}").path("java"));
    }

    @Test
    void readsTheLowerBoundOfAFabricJavaRequirement() {
        assertThat(min("\">=25\"")).isEqualTo(25);
        assertThat(min("\">= 17\"")).isEqualTo(17);
        assertThat(min("\">16\"")).isEqualTo(17);
        assertThat(min("\"21\"")).isEqualTo(21);
        // any of a list may match, so the lowest counts
        assertThat(min("[\">=21\", \">=17\"]")).isEqualTo(17);
    }

    @Test
    void noLowerBoundMeansNoRequirement() {
        assertThat(min("\"*\"")).isZero();
        assertThat(min("\"<=17\"")).isZero();
        assertThat(min("[\">=21\", \"*\"]")).isZero();
        assertThat(JarInspector.fabricMinJava(Json.tree("{}").path("java"))).isZero();
    }

    @Test
    void picksTheOldestMojangRuntimeThatIsNewEnough() {
        assertThat(JavaRuntimeManager.atLeast(25)).isEqualTo(Map.entry(25, "java-runtime-epsilon"));
        assertThat(JavaRuntimeManager.atLeast(22)).isEqualTo(Map.entry(25, "java-runtime-epsilon"));
        assertThat(JavaRuntimeManager.atLeast(17)).isEqualTo(Map.entry(17, "java-runtime-gamma"));
        assertThat(JavaRuntimeManager.atLeast(9)).isEqualTo(Map.entry(16, "java-runtime-alpha"));
        assertThat(JavaRuntimeManager.atLeast(26)).isNull();
    }
}

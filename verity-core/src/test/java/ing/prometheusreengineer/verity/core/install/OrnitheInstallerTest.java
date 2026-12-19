package ing.prometheusreengineer.verity.core.install;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ing.prometheusreengineer.verity.core.home.GlobalSettings;
import ing.prometheusreengineer.verity.core.home.VerityHome;
import ing.prometheusreengineer.verity.core.meta.LoaderType;
import ing.prometheusreengineer.verity.core.meta.OrnitheMeta;
import ing.prometheusreengineer.verity.core.net.Http;
import ing.prometheusreengineer.verity.core.util.Hashing;
import ing.prometheusreengineer.verity.core.util.Json;
import ing.prometheusreengineer.verity.core.util.Progress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Installs from Ornithe's metadata already in the cache, so nothing reaches the network. */
class OrnitheInstallerTest {
    static final String MANIFEST_ENTRY_URL = "https://ornithemc.net/mc-versions/gen2/version/manifest/1.8.9.json";

    @TempDir
    Path tmp;

    VerityHome home;
    InstallContext ctx;

    void seed(String url, String body) throws Exception {
        Path file = home.metaCache().resolve(Hashing.sha1(url.getBytes(StandardCharsets.UTF_8)) + ".cache");
        Files.createDirectories(file.getParent());
        Files.writeString(file, body);
    }

    /** Ornithe's metadata for 1.8.9, generation 2, with Fabric Loader 0.20.1 and one library upgrade. */
    String seedOrnithe(String vanillaSha1) throws Exception {
        home = new VerityHome(tmp.resolve("home")).ensureCreated();
        ctx = new InstallContext(home, new GlobalSettings(), new Http());
        OrnitheMeta meta = ctx.meta().ornithe();
        seed(OrnitheMeta.BASE + "/intermediary_generations", "{\"latestIntermediaryGeneration\":2,\"stableIntermediaryGeneration\":2}");
        seed(OrnitheMeta.BASE + "/gen2/game", "[{\"version\":\"1.8.9\",\"stable\":true},{\"version\":\"1.8.2-pre7\",\"stable\":true}]");
        seed(OrnitheMeta.BASE + "/gen2/fabric-loader/1.8.9", "[{\"loader\":{\"version\":\"0.20.1\",\"stable\":true}},"
                + "{\"loader\":{\"version\":\"0.19.0\",\"stable\":true}}]");

        byte[] client = "client".getBytes(StandardCharsets.UTF_8);
        Path clientJar = new GameInstaller(ctx).clientJar("1.8.9-gen2");
        Files.createDirectories(clientJar.getParent());
        Files.write(clientJar, client);
        String vanilla = "{\"id\":\"1.8.9\",\"type\":\"release\",\"mainClass\":\"net.minecraft.client.main.Main\","
                + "\"downloads\":{\"client\":{\"url\":\"https://invalid.example/client.jar\",\"sha1\":\"" + Hashing.sha1(client)
                + "\",\"size\":" + client.length + "}},\"libraries\":[]}";
        seed(meta.manifestUrl(2), "{\"versions\":[{\"id\":\"1.8.9\",\"type\":\"release\",\"url\":\"" + MANIFEST_ENTRY_URL
                + "\",\"sha1\":\"" + (vanillaSha1 == null ? Hashing.sha1(vanilla.getBytes(StandardCharsets.UTF_8)) : vanillaSha1) + "\"}]}");
        seed(MANIFEST_ENTRY_URL, vanilla);
        seed(meta.profileUrl(2, "1.8.9", "0.20.1"), "{\"id\":\"fabric-loader-0.20.1-1.8.9-ornithe-gen2\","
                + "\"inheritsFrom\":\"1.8.9-vanilla\",\"mainClass\":\"net.fabricmc.loader.impl.launch.knot.KnotClient\","
                + "\"libraries\":[]}");
        seed(meta.libraryUpgradesUrl(2, "1.8.9"), "[{\"name\":\"com.google.code.gson:gson:2.10\",\"url\":\"https://invalid.example/\"}]");
        Path gson = home.libraries().resolve("com/google/code/gson/gson/2.10/gson-2.10.jar");
        Files.createDirectories(gson.getParent());
        Files.writeString(gson, "gson");
        return vanilla;
    }

    @Test
    void installsTheLoaderOnOrnithesOwnVanillaVersion() throws Exception {
        seedOrnithe(null);
        assertThat(ctx.meta().ornithe().supportedGameVersions()).containsExactly("1.8.9");
        assertThat(ctx.meta().ornithe().resolve("1.8.9", null)).isEqualTo("0.20.1");

        InstalledVersion v = new Installer(ctx).install("1.8.9", LoaderType.ORNITHE, "0.20.1", Progress.NONE);

        assertThat(v.id()).isEqualTo("fabric-loader-0.20.1-1.8.9-ornithe-gen2");
        assertThat(v.version().mainClass).isEqualTo("net.fabricmc.loader.impl.launch.knot.KnotClient");
        assertThat(v.version().libraries).extracting(l -> l.name).containsExactly("com.google.code.gson:gson:2.10");
        assertThat(Json.tree(ctx.resolver().jsonPath(v.id())).path("inheritsFrom").asText()).isEqualTo("1.8.9-gen2");
        assertThat(Json.tree(ctx.resolver().jsonPath("1.8.9-gen2")).path("id").asText()).isEqualTo("1.8.9-gen2");
        // Run from its own copy of the base jar, as every child version is.
        assertThat(v.clientJar()).hasContent("client");
    }

    @Test
    void aVanillaJsonThatDoesntMatchTheManifestIsRefused() throws Exception {
        seedOrnithe("0000000000000000000000000000000000000000");
        assertThatThrownBy(() -> new Installer(ctx).install("1.8.9", LoaderType.ORNITHE, "0.20.1", Progress.NONE))
                .hasMessageContaining("sha1");
    }
}

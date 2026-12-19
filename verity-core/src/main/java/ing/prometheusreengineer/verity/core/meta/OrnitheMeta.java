package ing.prometheusreengineer.verity.core.meta;

import com.fasterxml.jackson.databind.JsonNode;
import ing.prometheusreengineer.verity.core.net.MetaCache;
import ing.prometheusreengineer.verity.core.util.Json;
import ing.prometheusreengineer.verity.core.util.McVersion;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * OrnitheMC's meta API (meta.ornithemc.net): Fabric Loader on Ornithe's calamus intermediary, for the Minecraft
 * versions Fabric doesn't support. Everything is per intermediary generation; Verity uses the one Ornithe calls stable,
 * as its installer does by default.
 */
public final class OrnitheMeta implements LoaderMeta {
    public static final String BASE = "https://meta.ornithemc.net/v3/versions";
    /** Ornithe's own version manifest: vanilla versions with fixed libraries (e.g. LWJGL 2 that runs on modern OSes). */
    public static final String VERSIONS = "https://ornithemc.net/mc-versions";

    private final MetaCache cache;

    public OrnitheMeta(MetaCache cache) {
        this.cache = cache;
    }

    @Override
    public LoaderType type() {
        return LoaderType.ORNITHE;
    }

    /** The intermediary generation Ornithe calls stable. */
    public int generation() throws IOException {
        int gen = Json.tree(cache.get(BASE + "/intermediary_generations")).path("stableIntermediaryGeneration").asInt(0);
        if (gen <= 0) throw new IOException("Ornithe's meta names no stable intermediary generation");
        return gen;
    }

    private String gen() throws IOException {
        return BASE + "/gen" + generation();
    }

    @Override
    public List<String> supportedGameVersions() throws IOException {
        List<String> out = new ArrayList<>();
        for (JsonNode n : Json.tree(cache.get(gen() + "/game"))) {
            String v = n.path("version").asText();
            if (n.path("stable").asBoolean(false) && McVersion.isRelease(v)) out.add(v);
        }
        return out;
    }

    /** Fabric Loader entries for {@code mc}, newest first, as {version, stable}. */
    List<JsonNode> entries(String mc) throws IOException {
        List<JsonNode> out = new ArrayList<>();
        for (JsonNode n : Json.tree(cache.get(gen() + "/fabric-loader/" + enc(mc)))) out.add(n.path("loader"));
        return out;
    }

    @Override
    public List<String> loaderVersions(String mc) throws IOException {
        return entries(mc).stream().map(n -> n.path("version").asText()).toList();
    }

    @Override
    public String resolve(String mc, String spec) throws IOException {
        return FabricMeta.resolve("Ornithe", entries(mc), mc, spec);
    }

    /** The launcher profile of Fabric Loader {@code loader} on {@code mc}, inheriting from {@link #vanillaId}. */
    public String profileUrl(int gen, String mc, String loader) {
        return BASE + "/gen" + gen + "/fabric-loader/" + enc(mc) + "/" + enc(loader) + "/profile/json";
    }

    /** Libraries Ornithe's installer adds to the loader profile (newer log4j, slf4j, ...), as {name, url}. */
    public String libraryUpgradesUrl(int gen, String mc) {
        return BASE + "/gen" + gen + "/libraries/" + enc(mc);
    }

    public String manifestUrl(int gen) {
        return VERSIONS + "/gen" + gen + "/version_manifest.json";
    }

    /** The id the installer gives Ornithe's vanilla version, since its ids can differ from Mojang's. */
    public static String vanillaId(String mc, int gen) {
        return mc + "-gen" + gen;
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20");
    }
}

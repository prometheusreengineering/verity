package ing.prometheusreengineer.verity.core.install;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import ing.prometheusreengineer.verity.core.meta.OrnitheMeta;
import ing.prometheusreengineer.verity.core.meta.VersionManifest;
import ing.prometheusreengineer.verity.core.net.Downloader;
import ing.prometheusreengineer.verity.core.util.FileUtil;
import ing.prometheusreengineer.verity.core.util.Hashing;
import ing.prometheusreengineer.verity.core.util.Json;
import ing.prometheusreengineer.verity.core.util.Progress;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Installs Fabric Loader on Ornithe ({@code fabric-loader-<loader>-<mc>-ornithe-gen<n>}) the way Ornithe's installer
 * does: Ornithe's own vanilla version JSON as {@code <mc>-gen<n>} (its ids can differ from Mojang's, and it replaces
 * libraries such as LWJGL 2), then the loader profile from Ornithe's meta, inheriting from it, with the library
 * upgrades the installer adds.
 */
public final class OrnitheInstaller {
    private final InstallContext ctx;
    private final GameInstaller game;

    public OrnitheInstaller(InstallContext ctx, GameInstaller game) {
        this.ctx = ctx;
        this.game = game;
    }

    public static String versionId(String mc, String loader, int gen) {
        return "fabric-loader-" + loader + "-" + mc + "-ornithe-gen" + gen;
    }

    public InstalledVersion install(String mc, String loader, Progress progress) throws Exception {
        OrnitheMeta meta = ctx.meta().ornithe();
        int gen = meta.generation();
        String id = versionId(mc, loader, gen);
        return ctx.locks().withLock("install-" + id, () -> {
            String vanilla = ensureVanilla(meta, mc, gen, progress);
            Path json = ctx.resolver().jsonPath(id);
            if (!Files.isRegularFile(json)) {
                progress.stage("Fetching Ornithe's Fabric loader " + loader);
                JsonNode node = Json.tree(ctx.cache().getImmutable(meta.profileUrl(gen, mc, loader)));
                if (!(node instanceof ObjectNode profile) || !id.equals(profile.path("id").asText())) {
                    throw new IOException("Unexpected Ornithe profile id " + node.path("id").asText() + " (wanted " + id + ")");
                }
                profile.put("inheritsFrom", vanilla);
                JsonNode upgrades = Json.tree(ctx.cache().getImmutable(meta.libraryUpgradesUrl(gen, mc)));
                if (upgrades.isArray() && !upgrades.isEmpty()) {
                    JsonNode libs = profile.path("libraries");
                    ArrayNode list = libs instanceof ArrayNode a ? a : profile.putArray("libraries");
                    upgrades.forEach(list::add);
                }
                FileUtil.writeAtomically(json, Json.MAPPER.writeValueAsBytes(profile));
            }
            return game.complete(id, progress);
        });
    }

    /** Writes Ornithe's vanilla JSON for {@code mc} as {@code <mc>-gen<n>} and downloads its client jar; returns the id. */
    String ensureVanilla(OrnitheMeta meta, String mc, int gen, Progress progress) throws IOException {
        String id = OrnitheMeta.vanillaId(mc, gen);
        Path json = ctx.resolver().jsonPath(id);
        if (!Files.isRegularFile(json)) {
            progress.stage("Fetching Minecraft " + mc + " (Ornithe)");
            VersionManifest manifest = Json.MAPPER.readValue(ctx.cache().get(meta.manifestUrl(gen)), VersionManifest.class);
            VersionManifest.Entry e = manifest.find(mc)
                    .orElseThrow(() -> new IOException("Ornithe has no Minecraft " + mc + " (generation " + gen + ")"));
            String body = ctx.cache().getImmutable(e.url);
            if (e.sha1 != null && !e.sha1.equalsIgnoreCase(Hashing.sha1(body.getBytes(StandardCharsets.UTF_8)))) {
                throw new IOException("Ornithe's Minecraft " + mc + " JSON doesn't match its manifest's sha1");
            }
            JsonNode node = Json.tree(body);
            if (!(node instanceof ObjectNode version)) throw new IOException("Ornithe's Minecraft " + mc + " JSON isn't an object");
            version.put("id", id);
            FileUtil.writeAtomically(json, Json.MAPPER.writeValueAsBytes(version));
        }
        JsonNode client = Json.tree(json).path("downloads").path("client");
        if (!client.hasNonNull("url")) throw new IOException("Minecraft " + mc + " (Ornithe) has no client download");
        ctx.downloader().download(new Downloader.Artifact(List.of(URI.create(client.path("url").asText())), game.clientJar(id),
                client.path("sha1").asText(null), client.path("size").asLong(-1), true));
        return id;
    }
}

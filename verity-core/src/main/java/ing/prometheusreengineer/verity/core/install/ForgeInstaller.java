package ing.prometheusreengineer.verity.core.install;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import ing.prometheusreengineer.verity.core.meta.Library;
import ing.prometheusreengineer.verity.core.meta.LoaderType;
import ing.prometheusreengineer.verity.core.meta.NeoForgeMeta;
import ing.prometheusreengineer.verity.core.meta.ForgeMeta;
import ing.prometheusreengineer.verity.core.meta.Rule;
import ing.prometheusreengineer.verity.core.meta.VersionJson;
import ing.prometheusreengineer.verity.core.net.Downloader;
import ing.prometheusreengineer.verity.core.net.ProxyConfig;
import ing.prometheusreengineer.verity.core.util.FileUtil;
import ing.prometheusreengineer.verity.core.util.Hashing;
import ing.prometheusreengineer.verity.core.util.Json;
import ing.prometheusreengineer.verity.core.util.MavenCoordinate;
import ing.prometheusreengineer.verity.core.util.Os;
import ing.prometheusreengineer.verity.core.util.Progress;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import java.util.jar.JarFile;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Installs Forge and NeoForge clients from their official installer jars without running the installer GUI:
 * the legacy format (≤1.12.2, {@code versionInfo} + universal jar) and the processor-based format used since
 * 1.13 (and by NeoForge), whose processors Verity runs itself.
 */
public final class ForgeInstaller {
    private final InstallContext ctx;
    private final GameInstaller game;

    public ForgeInstaller(InstallContext ctx, GameInstaller game) {
        this.ctx = ctx;
        this.game = game;
    }

    public InstalledVersion install(LoaderType type, String mc, String loaderVersion, Progress progress) throws Exception {
        String url = switch (type) {
            case FORGE -> ForgeMeta.installerUrl(ctx.meta().forge().mavenVersion(mc, loaderVersion));
            case NEOFORGE -> NeoForgeMeta.installerUrl(loaderVersion);
            default -> throw new IllegalArgumentException(type + " is not installer based");
        };
        String fileName = url.substring(url.lastIndexOf('/') + 1);
        // NeoForge's 1.20.1 installers are named forge-<version>-installer.jar like Forge's own, and the two version
        // ranges overlap; a prefix keeps them from sharing a cached file and a lock.
        if (type == LoaderType.NEOFORGE) fileName = "neoforge-" + fileName;
        Path installer = ctx.home().installers().resolve(fileName);
        // Written by earlier Verity versions, which kept nothing in generated().
        Path marker = ctx.home().installers().resolve(fileName + ".installed");
        Path kept = ctx.home().generated().resolve(fileName);
        return ctx.locks().withLock("install-" + fileName, () -> {
            if (Files.isRegularFile(marker)) {
                String id = Files.readString(marker).trim();
                if (Files.isRegularFile(ctx.resolver().jsonPath(id))) {
                    game.ensureVanilla(mc, progress);
                    return game.complete(id, progress);
                }
            }
            String keptId = restore(kept);
            if (keptId != null) {
                // A cache holds only what was kept: vanilla's JSON and jar download again.
                game.ensureVanilla(mc, progress);
                return game.complete(keptId, progress);
            }
            game.ensureVanilla(mc, progress);
            // Some processors read vanilla's libraries (1.14.x's installertools needs the realms jar, and downloads it
            // itself from a URL that no longer works when it's missing), so fetch them before the installer runs.
            game.downloadLibraries(ctx.meta().mojang().vanillaVersion(mc), progress);
            progress.stage("Downloading " + type.displayName() + " " + loaderVersion + " installer");
            Downloader.Artifact artifact = new Downloader.Artifact(List.of(URI.create(url)), installer, null, -1, true);
            ctx.downloader().download(artifact);
            if (!isZip(installer)) {
                // No checksum is published with the installer, so a cached copy torn by a crash or power loss looks
                // valid to the downloader; fetch it again.
                Files.delete(installer);
                ctx.downloader().download(artifact);
            }
            String id;
            Set<Path> produced = new LinkedHashSet<>();
            try (ZipFile zip = new ZipFile(installer.toFile())) {
                JsonNode profile = readJson(zip, "install_profile.json");
                if (profile.has("versionInfo")) id = installLegacy(zip, profile, mc, produced);
                else id = installModern(zip, installer, profile, mc, progress, produced);
            }
            InstalledVersion v = game.complete(id, progress);
            produced.add(ctx.resolver().jsonPath(id));
            for (Libraries.Resolved r : Libraries.resolve(v.version(), Rule.Environment.current(), ctx.home().libraries())) {
                if (r.localOnly()) produced.add(r.path());
            }
            keep(kept, id, produced);
            return v;
        });
    }

    // ---------------------------------------------------------------- generated files

    private static final String KEPT_MARKER = ".installed";

    /**
     * Keeps a copy of {@code files} (those in the home) in {@code kept}, at their paths in the home, then marks the
     * install done. Hard links where the file system allows, so nothing is stored twice.
     */
    void keep(Path kept, String id, Collection<Path> files) throws IOException {
        Path root = ctx.home().root();
        FileUtil.deleteRecursively(kept);
        for (Path f : files) {
            Path file = f.toAbsolutePath().normalize();
            if (!file.startsWith(root.toAbsolutePath().normalize()) || !Files.isRegularFile(file)) continue;
            // Forge's slim jars only feed its processors, which don't run again once the install is kept.
            if (file.getFileName().toString().endsWith("-slim.jar")) continue;
            link(kept.resolve(root.toAbsolutePath().normalize().relativize(file).toString()), file);
        }
        FileUtil.writeAtomically(kept.resolve(KEPT_MARKER), id.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Puts the files {@code kept} holds back where they belong in the home when they're missing (as after a CI cache
     * restore, which holds only these). Returns the installed version's id, or null when nothing was kept.
     */
    String restore(Path kept) throws IOException {
        Path marker = kept.resolve(KEPT_MARKER);
        if (!Files.isRegularFile(marker)) return null;
        String id = Files.readString(marker, StandardCharsets.UTF_8).trim();
        List<Path> files;
        try (Stream<Path> walk = Files.walk(kept)) {
            files = walk.filter(Files::isRegularFile).filter(p -> !p.equals(marker)).toList();
        }
        Path root = ctx.home().root();
        for (Path f : files) {
            Path target = root.resolve(kept.relativize(f).toString());
            if (!Files.isRegularFile(target)) link(target, f);
        }
        return Files.isRegularFile(ctx.resolver().jsonPath(id)) ? id : null;
    }

    /** Makes {@code link} the same file as {@code existing}: a hard link, or a copy where links don't work. */
    static void link(Path link, Path existing) throws IOException {
        Files.createDirectories(link.getParent());
        Path tmp = link.resolveSibling(link.getFileName() + "." + java.util.UUID.randomUUID() + ".link");
        try {
            try {
                Files.createLink(tmp, existing);
            } catch (IOException | UnsupportedOperationException e) {
                Files.copy(existing, tmp);
            }
            FileUtil.moveAtomically(tmp, link);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    // ---------------------------------------------------------------- legacy (1.7.10 – 1.12.2)

    String installLegacy(ZipFile zip, JsonNode profile, String mc) throws IOException {
        return installLegacy(zip, profile, mc, new LinkedHashSet<>());
    }

    String installLegacy(ZipFile zip, JsonNode profile, String mc, Set<Path> produced) throws IOException {
        JsonNode install = profile.path("install");
        ObjectNode versionInfo = (ObjectNode) profile.path("versionInfo");
        String id = versionInfo.path("id").asText(install.path("target").asText());
        if (!versionInfo.hasNonNull("inheritsFrom")) versionInfo.put("inheritsFrom", mc);
        if (!versionInfo.hasNonNull("jar")) versionInfo.put("jar", mc);
        // Old installers declare the Forge universal jar as a library without a usable URL; ship it from the installer.
        String filePath = install.path("filePath").asText(null);
        String path = install.path("path").asText(null);
        if (filePath != null && path != null) {
            Path target = ctx.home().libraries().resolve(MavenCoordinate.parse(path).path());
            extractEntry(zip, filePath, target);
            produced.add(target);
        }
        Path json = ctx.resolver().jsonPath(id);
        FileUtil.writeAtomically(json, Json.MAPPER.writeValueAsBytes(versionInfo));
        return id;
    }

    // ---------------------------------------------------------------- modern (1.13+, NeoForge)

    String installModern(ZipFile zip, Path installerPath, JsonNode profile, String mc, Progress progress) throws Exception {
        return installModern(zip, installerPath, profile, mc, progress, new LinkedHashSet<>());
    }

    /** Adds what the install generated to {@code produced}: files from the installer and the processors' outputs. */
    String installModern(ZipFile zip, Path installerPath, JsonNode profile, String mc, Progress progress, Set<Path> produced)
            throws Exception {
        String jsonEntry = profile.path("json").asText("/version.json");
        JsonNode versionNode = readJson(zip, stripSlash(jsonEntry));
        String id = profile.path("version").asText(versionNode.path("id").asText());

        // 1. Artifacts bundled in the installer (forge universal/client jars, etc.)
        produced.addAll(extractMaven(zip));

        // 2. version JSON
        FileUtil.writeAtomically(ctx.resolver().jsonPath(id), Json.MAPPER.writeValueAsBytes(versionNode));

        // 3. Libraries the processors need
        VersionJson processorLibs = new VersionJson();
        processorLibs.libraries = new ArrayList<>();
        for (JsonNode l : profile.path("libraries")) processorLibs.libraries.add(Json.MAPPER.treeToValue(l, Library.class));
        List<Downloader.Artifact> downloads = new ArrayList<>();
        List<Path> profileLibraries = new ArrayList<>();
        for (Libraries.Resolved r : Libraries.resolve(processorLibs, Rule.Environment.current(), ctx.home().libraries())) {
            profileLibraries.add(r.path().toAbsolutePath().normalize());
            if (!r.localOnly()) downloads.add(r.artifact());
        }
        progress.stage("Downloading installer libraries");
        ctx.downloader().downloadAll(downloads, progress);

        // 4. Processors
        JsonNode processors = profile.path("processors");
        // The profile's libraries are the processors' tools, but also files the game finds by path in the libraries
        // rather than through its version JSON (Forge 1.17+'s fmlcore and language providers): keep all but the tools.
        Set<Path> tools = processorTools(processors);
        for (Path l : profileLibraries) if (!tools.contains(l)) produced.add(l);
        if (processors.isArray() && !processors.isEmpty()) {
            Path work = Files.createTempDirectory(ctx.home().installers(), "work-");
            try {
                Map<String, String> data = buildData(zip, installerPath, profile, mc, work);
                VersionJson base = ctx.meta().mojang().vanillaVersion(mc);
                String component = base.javaVersion != null && base.javaVersion.component != null ? base.javaVersion.component : "jre-legacy";
                int major = base.javaVersion != null && base.javaVersion.majorVersion > 0 ? base.javaVersion.majorVersion : 8;
                if (major < PROCESSOR_MIN_JAVA) {
                    // Forge's installer runs processors on the user's (modern) Java and its expected output hashes come
                    // from that: on Mojang's Java 8u51 jarsplitter writes different zip bytes (1.13.2 slim jar mismatch).
                    component = "java-runtime-gamma";
                    major = PROCESSOR_MIN_JAVA;
                }
                Path java = ctx.java().javaFor(component, major, progress);
                // Every Forge and NeoForge install of one Minecraft version writes the same deobfuscated client and
                // mappings into the shared libraries; two at once delete and rewrite each other's outputs.
                ctx.locks().withLock("forge-processors-" + mc, () -> {
                    int i = 0;
                    int total = processors.size();
                    for (JsonNode p : processors) {
                        i++;
                        if (!appliesToClient(p)) continue;
                        progress.stage("Running installer processor " + i + "/" + total);
                        runProcessor(p, data, java, installerPath.resolveSibling(installerPath.getFileName() + ".log"));
                    }
                    return null;
                });
                produced.addAll(processorFiles(processors, data, tools));
            } finally {
                FileUtil.deleteRecursively(work);
            }
        }
        return id;
    }

    /** The processors' own jars and class paths, which only installing needs. */
    Set<Path> processorTools(JsonNode processors) {
        Set<Path> tools = new HashSet<>();
        for (JsonNode p : processors) {
            tools.add(artifactPath(p.path("jar").asText()).toAbsolutePath().normalize());
            for (JsonNode c : p.path("classpath")) tools.add(artifactPath(c.asText()).toAbsolutePath().normalize());
        }
        return tools;
    }

    /**
     * The library files the client processors read or wrote, except their tools: their outputs, and anything the game
     * reads from the libraries by path rather than from its version JSON (Forge's patched client).
     */
    List<Path> processorFiles(JsonNode processors, Map<String, String> data, Set<Path> tools) throws IOException {
        Path libs = ctx.home().libraries().toAbsolutePath().normalize();
        List<String> candidates = new ArrayList<>(data.values());
        for (JsonNode p : processors) {
            if (!appliesToClient(p)) continue;
            for (JsonNode a : p.path("args")) candidates.add(processArg(a.asText(), data));
            var outs = p.path("outputs").properties().iterator();
            while (outs.hasNext()) candidates.add(replaceTokens(outs.next().getKey(), data));
        }
        List<Path> files = new ArrayList<>();
        for (String c : candidates) {
            Path f;
            try {
                f = Path.of(c).toAbsolutePath().normalize();
            } catch (java.nio.file.InvalidPathException e) {
                continue;
            }
            if (f.startsWith(libs) && !tools.contains(f) && Files.isRegularFile(f)) files.add(f);
        }
        return files;
    }

    static boolean appliesToClient(JsonNode processor) {
        JsonNode sides = processor.path("sides");
        if (!sides.isArray() || sides.isEmpty()) return true;
        for (JsonNode s : sides) if (s.asText().equals("client")) return true;
        return false;
    }

    Map<String, String> buildData(ZipFile zip, Path installerPath, JsonNode profile, String mc, Path work) throws IOException {
        Map<String, String> data = new HashMap<>();
        var it = profile.path("data").properties().iterator();
        while (it.hasNext()) {
            Map.Entry<String, JsonNode> e = it.next();
            String value = e.getValue().path("client").asText(null);
            if (value == null) continue;
            data.put(e.getKey(), resolveDataValue(zip, value, work));
        }
        data.put("SIDE", "client");
        data.put("MINECRAFT_JAR", game.clientJar(mc).toString());
        data.put("MINECRAFT_VERSION", mc);
        data.put("ROOT", ctx.home().root().toString());
        data.put("INSTALLER", installerPath.toString());
        data.put("LIBRARY_DIR", ctx.home().libraries().toString());
        return data;
    }

    String resolveDataValue(ZipFile zip, String value, Path work) throws IOException {
        if (value.startsWith("[") && value.endsWith("]")) return artifactPath(value).toString();
        if (value.startsWith("'") && value.endsWith("'")) return value.substring(1, value.length() - 1);
        if (value.startsWith("/")) {
            Path target = work.resolve(stripSlash(value)).normalize();
            if (!target.startsWith(work)) throw new IOException("Bad installer data path " + value);
            extractEntry(zip, stripSlash(value), target);
            return target.toString();
        }
        return value;
    }

    Path artifactPath(String coord) {
        return ctx.home().libraries().resolve(MavenCoordinate.parse(coord).path());
    }

    void runProcessor(JsonNode p, Map<String, String> data, Path java, Path log) throws Exception {
        Path jar = artifactPath(p.path("jar").asText());
        List<Path> cp = new ArrayList<>();
        cp.add(jar);
        for (JsonNode c : p.path("classpath")) cp.add(artifactPath(c.asText()));
        for (Path c : cp) if (!Files.isRegularFile(c)) throw new IOException("Processor classpath entry missing: " + c);

        Map<String, String> outputs = new LinkedHashMap<>();
        var outs = p.path("outputs").properties().iterator();
        while (outs.hasNext()) {
            Map.Entry<String, JsonNode> e = outs.next();
            outputs.put(replaceTokens(e.getKey(), data), replaceTokens(e.getValue().asText(), data));
        }
        if (!outputs.isEmpty() && outputsValid(outputs)) return;
        // Stale outputs must go: some processors (jarsplitter) skip work when their input-keyed cache file matches.
        for (String out : outputs.keySet()) Files.deleteIfExists(Path.of(out));

        String mainClass;
        try (JarFile jf = new JarFile(jar.toFile())) {
            mainClass = jf.getManifest() == null ? null : jf.getManifest().getMainAttributes().getValue("Main-Class");
        }
        if (mainClass == null) throw new IOException("Processor " + jar + " has no Main-Class");

        List<String> cmd = new ArrayList<>();
        cmd.add(java.toString());
        // Without a limit each processor JVM may reserve a quarter of RAM; several at once have run machines out of memory.
        cmd.add("-Xmx" + PROCESSOR_HEAP_MB + "M");
        cmd.addAll(ProxyConfig.jvmArgs());
        cmd.add("-cp");
        cmd.add(String.join(Os.current().classpathSeparator(), cp.stream().map(Path::toString).toList()));
        cmd.add(mainClass);
        for (JsonNode a : p.path("args")) cmd.add(processArg(a.asText(), data));

        Files.writeString(log, "\n$ " + String.join(" ", cmd) + "\n", StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        int exit;
        // Installs of different versions run concurrently (only launches are limited by maxParallel), so the
        // memory- and CPU-heavy processors (patching, remapping) get their own global limit.
        PROCESSOR_SLOTS.acquire();
        try {
            Process proc = new ProcessBuilder(cmd).redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.appendTo(log.toFile())).start();
            exit = proc.waitFor();
        } finally {
            PROCESSOR_SLOTS.release();
        }
        if (exit != 0) {
            throw new IOException("Installer processor " + mainClass + " failed with exit code " + exit + "; see " + log + "\n" + tail(log));
        }
        if (!outputs.isEmpty() && !outputsValid(outputs)) throw new IOException("Processor " + mainClass + " produced unexpected outputs");
    }

    static long crc32(Path file) throws IOException {
        java.util.zip.CRC32 crc = new java.util.zip.CRC32();
        try (InputStream in = Files.newInputStream(file)) {
            byte[] buf = new byte[1 << 16];
            for (int n; (n = in.read(buf)) > 0; ) crc.update(buf, 0, n);
        }
        return crc.getValue();
    }

    @SuppressWarnings("try")
    static boolean isZip(Path file) {
        try (ZipFile ignored = new ZipFile(file.toFile())) {
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    static final int PROCESSOR_HEAP_MB = 2048;
    static final int PROCESSOR_MIN_JAVA = 17;
    private static final java.util.concurrent.Semaphore PROCESSOR_SLOTS = new java.util.concurrent.Semaphore(2);

    String processArg(String arg, Map<String, String> data) throws IOException {
        if (arg.startsWith("[") && arg.endsWith("]")) return artifactPath(arg).toString();
        return replaceTokens(arg, data);
    }

    boolean outputsValid(Map<String, String> outputs) throws IOException {
        for (Map.Entry<String, String> e : outputs.entrySet()) {
            Path f = Path.of(e.getKey());
            if (!Files.isRegularFile(f)) return false;
            String expected = e.getValue().replace("'", "");
            if (!expected.equalsIgnoreCase(Hashing.sha1(f))) return false;
        }
        return true;
    }

    /** Forge installer token syntax: {@code {KEY}} from data, {@code 'literal'} segments, backslash escapes. */
    static String replaceTokens(String s, Map<String, String> data) throws IOException {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\') {
                if (i + 1 >= s.length()) throw new IOException("Illegal trailing escape in " + s);
                out.append(s.charAt(++i));
            } else if (c == '{' || c == '\'') {
                char close = c == '{' ? '}' : '\'';
                StringBuilder key = new StringBuilder();
                int j = i + 1;
                for (; ; j++) {
                    if (j >= s.length()) throw new IOException("Unclosed " + c + " in " + s);
                    char d = s.charAt(j);
                    if (d == '\\' && j + 1 < s.length()) key.append(s.charAt(++j));
                    else if (d == close) break;
                    else key.append(d);
                }
                i = j;
                if (c == '\'') {
                    out.append(key);
                } else {
                    String v = data.get(key.toString());
                    if (v == null) throw new IOException("Unknown installer token {" + key + "}");
                    out.append(v);
                }
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    // ---------------------------------------------------------------- zip helpers

    List<Path> extractMaven(ZipFile zip) throws IOException {
        List<Path> extracted = new ArrayList<>();
        Path libs = ctx.home().libraries();
        Enumeration<? extends ZipEntry> en = zip.entries();
        while (en.hasMoreElements()) {
            ZipEntry e = en.nextElement();
            if (e.isDirectory() || !e.getName().startsWith("maven/")) continue;
            Path target = libs.resolve(e.getName().substring("maven/".length())).normalize();
            if (!target.startsWith(libs)) continue;
            extracted.add(target);
            if (matches(target, e)) continue;
            try {
                extractEntry(zip, e.getName(), target);
            } catch (IOException ex) {
                // Another install bundling the same file may have just written it, and Windows won't replace a file
                // that is open (e.g. on a running processor's classpath).
                if (!matches(target, e)) throw ex;
            }
        }
        return extracted;
    }

    private static boolean matches(Path target, ZipEntry e) throws IOException {
        return Files.isRegularFile(target) && Files.size(target) == e.getSize() && crc32(target) == e.getCrc();
    }

    static void extractEntry(ZipFile zip, String name, Path target) throws IOException {
        ZipEntry e = zip.getEntry(name);
        if (e == null) throw new IOException("Installer is missing " + name);
        Files.createDirectories(target.getParent());
        Path tmp = target.resolveSibling(target.getFileName() + "." + java.util.UUID.randomUUID() + ".extract");
        try (InputStream in = zip.getInputStream(e)) {
            Files.copy(in, tmp, StandardCopyOption.REPLACE_EXISTING);
            FileUtil.moveAtomically(tmp, target);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    static JsonNode readJson(ZipFile zip, String name) throws IOException {
        ZipEntry e = zip.getEntry(name);
        if (e == null) throw new IOException("Installer has no " + name);
        try (InputStream in = zip.getInputStream(e)) {
            return Json.MAPPER.readTree(in);
        }
    }

    private static String stripSlash(String s) {
        return s.startsWith("/") ? s.substring(1) : s;
    }

    private static String tail(Path log) {
        try {
            List<String> lines = Files.readAllLines(log, StandardCharsets.UTF_8);
            return String.join("\n", lines.subList(Math.max(0, lines.size() - 30), lines.size()));
        } catch (IOException e) {
            return "";
        }
    }
}

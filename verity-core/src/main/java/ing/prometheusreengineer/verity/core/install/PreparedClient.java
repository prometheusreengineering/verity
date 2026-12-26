package ing.prometheusreengineer.verity.core.install;

import ing.prometheusreengineer.verity.core.meta.VersionJson;
import ing.prometheusreengineer.verity.core.util.Json;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * A client with its own launcher (Lunar Client, LabyMod), which something else downloaded into a folder: Verity only
 * runs it. The JSON file in that folder is Mojang's version format ({@code mainClass}, {@code arguments} or
 * {@code minecraftArguments}, with the same placeholders) plus what an installed version gets from Verity: the Java
 * and the class path. Its {@code libraries} are ignored. Paths are relative to the file's folder, which
 * {@code ${client_directory}} names in the arguments; there, {@code natives/}, {@code libraries/} and {@code assets/}
 * are what Mojang's placeholders for them name.
 */
public final class PreparedClient extends VersionJson {
    /** The java executable to run it with. */
    public String java;
    public List<String> classpath = new ArrayList<>();
    /** Where the profile's mods go, relative to the game directory. */
    public String mods = "mods";

    private Path directory;

    public static PreparedClient read(Path file) throws IOException {
        if (!Files.isRegularFile(file)) throw new IOException("Prepared client " + file + " not found: download it before the run");
        PreparedClient client = Json.read(file, PreparedClient.class);
        if (client.java == null || client.mainClass == null || client.classpath.isEmpty()) {
            throw new IOException(file + " needs java, mainClass and classpath");
        }
        client.directory = file.toAbsolutePath().getParent();
        return client;
    }

    public Path directory() {
        return directory;
    }

    public Path javaExecutable() {
        return directory.resolve(java).normalize();
    }

    public List<Path> classpathFiles() {
        return classpath.stream().map(p -> directory.resolve(p).normalize()).toList();
    }
}

package ing.prometheusreengineer.verity.core.meta;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import ing.prometheusreengineer.verity.core.net.Http;
import ing.prometheusreengineer.verity.core.net.MetaCache;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ProxySelector;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ForgeMetaTest {
    @TempDir
    Path tmp;

    HttpServer server;
    String base;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", ex -> {
            if (ex.getRequestURI().getPath().startsWith("/missing")) {
                ex.sendResponseHeaders(404, -1);
            } else {
                byte[] b = ("<metadata><versioning><versions><version>1.20.1-47.3.0</version>"
                        + "<version>1.20.1-47.4.0</version></versions></versioning></metadata>").getBytes(StandardCharsets.UTF_8);
                ex.sendResponseHeaders(200, b.length);
                ex.getResponseBody().write(b);
            }
            ex.close();
        });
        server.start();
        base = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    ForgeMeta meta(String metadata, String mirror) {
        Http http = new Http(HttpClient.newBuilder().proxy(ProxySelector.of(null)).build());
        return new ForgeMeta(new MetaCache(http, tmp, Duration.ZERO), base + metadata, base + mirror);
    }

    @Test
    void readsTheVersionsFromTheMirrorWhenForgesMavenAnswers404() throws Exception {
        assertThat(meta("/missing.xml", "/mirror.xml").loaderVersions("1.20.1")).containsExactly("47.4.0", "47.3.0");
        assertThatThrownBy(() -> meta("/missing.xml", "/missing-too.xml").loaderVersions("1.20.1"))
                .hasMessageContaining("/missing.xml");
    }
}

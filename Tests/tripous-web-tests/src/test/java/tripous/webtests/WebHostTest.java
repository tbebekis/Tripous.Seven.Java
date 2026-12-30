/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.webtests;

import java.net.JarURLConnection;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.regex.Pattern;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tripous.TripousImages;
import org.springframework.boot.SpringApplication;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Exercises MVC, compiled JTE views and the TripousJS resource JAR over loopback HTTP. */
class WebHostTest {
    private static final String ASSETS = "_content/TripousJS/";
    private static final String RESOURCES = "META-INF/resources/";
    private static final Pattern LINK = Pattern.compile("(?:src|href)=\"([^\"]+)\"");

    //  ● HTTP
    /** Fetches the response without following redirects or decoding the payload. */
    private static HttpResponse<byte[]> get(HttpClient client, URI uri) throws Exception {
        var request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(10)).build();
        return client.send(request, HttpResponse.BodyHandlers.ofByteArray());
    }
    /** Checks HTML escaping and resolves every stylesheet and script URL as a browser would. */
    private static void checkView(HttpClient client, URI root) throws Exception {
        String message = URLEncoder.encode("Αθήνα <b>&", StandardCharsets.UTF_8);
        var response = get(client, URI.create(root + "?message=" + message));
        assertEquals(200, response.statusCode());
        assertTrue(response.headers().firstValue("Content-Type").orElseThrow().startsWith("text/html"));
        String html = new String(response.body(), StandardCharsets.UTF_8);
        assertTrue(html.contains("<h1>Αθήνα &lt;b&gt;&amp;</h1>"));
        assertTrue(html.contains("<strong>RequiresLogin</strong>"));
        var links = LINK.matcher(html);
        int count = 0;
        while (links.find()) {
            String path = links.group(1);
            assertTrue(path.startsWith(root.getPath() + ASSETS), path);
            assertEquals(200, get(client, root.resolve(path)).statusCode(), path);
            count++;
        }
        assertEquals(8, count);
    }
    /** Verifies partial rendering with default and explicit view data. */
    private static void checkFragments(HttpClient client, URI root) throws Exception {
        String prefix = "<section><img src=\"" + root.getPath() + "images/toolbar/find.png\" alt=\"\">";
        String suffix = " <strong>RequiresLogin</strong></section>";
        var plain = get(client, root.resolve("fragment"));
        assertEquals(200, plain.statusCode());
        assertTrue(plain.headers().firstValue("Content-Type").orElseThrow().startsWith("text/html"));
        assertEquals(prefix + "Startup" + suffix, new String(plain.body(), StandardCharsets.UTF_8).strip());
        String caption = URLEncoder.encode("Αθήνα <b>&", StandardCharsets.UTF_8);
        var custom = get(client, root.resolve("fragment?caption=" + caption));
        assertEquals(200, custom.statusCode());
        assertEquals(prefix + "Αθήνα &lt;b&gt;&amp;" + suffix, new String(custom.body(), StandardCharsets.UTF_8).strip());
    }
    /** Checks the PNG bytes and both matching and stale cache validators. */
    private static void checkImage(HttpClient client, URI root, boolean dark) throws Exception {
        URI uri = root.resolve("images/toolbar/" + (dark ? "dark/" : "") + "find.png");
        var response = get(client, uri);
        assertEquals(200, response.statusCode());
        assertEquals("image/png", response.headers().firstValue("Content-Type").orElseThrow());
        try (var stream = TripousImages.open("find.png", dark)) {
            assertNotNull(stream);
            assertArrayEquals(stream.readAllBytes(), response.body());
        }
        String policy = "public, max-age=0, must-revalidate";
        assertEquals(policy, response.headers().firstValue("Cache-Control").orElseThrow());
        String tag = response.headers().firstValue("ETag").orElseThrow();
        assertEquals("\"" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(response.body()))
                + "\"", tag);
        var request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(10));
        var cached = client.send(request.setHeader("If-None-Match", tag).build(), HttpResponse.BodyHandlers.ofByteArray());
        assertEquals(304, cached.statusCode());
        assertEquals(0, cached.body().length);
        assertEquals(tag, cached.headers().firstValue("ETag").orElseThrow());
        assertEquals(policy, cached.headers().firstValue("Cache-Control").orElseThrow());
        var stale = client.send(request.setHeader("If-None-Match", "\"old\"").build(), HttpResponse.BodyHandlers.ofByteArray());
        assertEquals(200, stale.statusCode());
        assertArrayEquals(response.body(), stale.body());
    }
    /** Compares each public file with the exact bytes supplied by the Maven dependency. */
    private static void checkResources(HttpClient client, URI root) throws Exception {
        var script = WebHostTest.class.getResource("/" + RESOURCES + ASSETS + "js/tp.js");
        assertNotNull(script);
        var connection = (JarURLConnection) script.openConnection();
        connection.setUseCaches(false);
        try (var jar = connection.getJarFile()) {
            var files = jar.stream().filter(entry -> !entry.isDirectory()
                    && entry.getName().startsWith(RESOURCES + ASSETS)).toList();
            assertEquals(44, files.size());
            for (var entry : files) {
                String path = entry.getName().substring(RESOURCES.length());
                var response = get(client, root.resolve(path));
                assertEquals(200, response.statusCode(), path);
                try (var stream = jar.getInputStream(entry)) {
                    assertArrayEquals(stream.readAllBytes(), response.body(), path);
                }
            }
        }
        assertEquals(404, get(client, root.resolve(ASSETS + "js/missing.js")).statusCode());
        assertEquals(404, get(client, root.resolve("home.jte")).statusCode());
    }

    //  ● Browser host
    /** Exercises both a root deployment and an application with a context prefix. */
    @ParameterizedTest
    @ValueSource(strings = {"", "/minicrm"})
    void servesCompiledViewAndResources(String contextPath) throws Exception {
        try (var host = SpringApplication.run(WebTestHost.class, "--server.servlet.context-path=" + contextPath);
             var client = HttpClient.newHttpClient()) {
            int port = host.getEnvironment().getRequiredProperty("local.server.port", Integer.class);
            URI root = URI.create("http://127.0.0.1:" + port + contextPath + "/");
            checkView(client, root);
            checkResources(client, root);
            checkFragments(client, root);
            checkImage(client, root, false);
            checkImage(client, root, true);
            for (String name : new String[]{"missing.png", "dark/missing.png", "find.PNG", "find.js", "other/find.png"}) {
                assertEquals(404, get(client, root.resolve("images/toolbar/" + name)).statusCode(), name);
            }
            if (!contextPath.isEmpty()) {
                assertEquals(404, get(client, root.resolve("/" + ASSETS + "js/tp.js")).statusCode());
            }
        }
    }
}

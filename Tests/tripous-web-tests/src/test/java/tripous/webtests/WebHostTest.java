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
import java.time.Duration;
import java.util.regex.Pattern;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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
            if (!contextPath.isEmpty()) {
                assertEquals(404, get(client, root.resolve("/" + ASSETS + "js/tp.js")).statusCode());
            }
        }
    }
}

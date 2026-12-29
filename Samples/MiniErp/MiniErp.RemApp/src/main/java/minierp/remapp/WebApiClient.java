/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.remapp;

import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

import tripous.Json;
import tripous.JsonOptions;
import tripous.JsonProperty;
import tripous.StartupInfo;
import tripous.Strings;
import tripous.data.DbConnectionInfo;
import tripous.remoteops.RemoteRequest;

/** Shares one in-memory Mini ERP session across asynchronous HTTPS requests. */
public final class WebApiClient {
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(100);
    private final HttpClient http;
    private final URI address;
    private final Consumer<String> logSql;
    private final LongSupplier nanoTime;
    private final JsonOptions json = new JsonOptions();
    private final ReentrantLock gate = new ReentrantLock();
    private TokenPair tokens;
    private long expiresAt;
    private volatile boolean includeSqlLog;

    /** Keeps credentials out of diagnostic text. */
    private record TokenPair(@JsonProperty String accessToken, @JsonProperty String refreshToken,
                             @JsonProperty int expiresIn) {
        /** Avoids printing either token in logs. */
        @Override
        public String toString() {
            return "TokenPair";
        }
    }

    //  ● Transport
    /** Runs blocking HTTP calls off the UI thread and interrupts waits on cancellation. */
    private static <T> CompletionStage<T> run(Callable<T> action) {
        var result = new CompletableFuture<T>();
        var worker = Thread.ofVirtual().unstarted(() -> {
            try {
                result.complete(action.call());
            } catch (Throwable failure) {
                result.completeExceptionally(failure);
            }
        });
        result.whenComplete((value, error) -> {
            if (result.isCancelled())
                worker.interrupt();
        });
        worker.start();
        return result;
    }
    /** Sends a GET or JSON POST without putting credentials in the URL. */
    private HttpResponse<String> send(String path, String body, String bearer) throws IOException, InterruptedException {
        var request = HttpRequest.newBuilder(address.resolve(path)).timeout(REQUEST_TIMEOUT);
        if (bearer != null)
            request.header("Authorization", "Bearer " + bearer);
        if (body != null)
            request.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body));
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }
    /** Reports transport failures without exposing response bodies. */
    private static String checked(HttpResponse<String> response) throws IOException {
        if (response.statusCode() / 100 != 2)
            throw new IOException("Mini ERP API returned HTTP " + response.statusCode() + ".");
        return response.body();
    }

    //  ● Session
    /** Calculates expiry from the start of the request so network time counts against the lifetime. */
    private void readTokens(HttpResponse<String> response, long started) throws IOException {
        var pair = Json.deserialize(checked(response), TokenPair.class, json);
        if (pair == null || Strings.isBlank(pair.accessToken()) || Strings.isBlank(pair.refreshToken()))
            throw new IOException("The API did not return a token pair.");
        expiresAt = started + Duration.ofSeconds(pair.expiresIn()).toNanos();
        tokens = pair;
    }
    /** Serializes token changes while allowing independent operations to run concurrently. */
    private String accessToken() throws IOException, InterruptedException {
        gate.lockInterruptibly();
        try {
            if (tokens == null)
                throw new IllegalStateException("Sign in to Mini ERP first.");
            return getOrRefreshAccessToken();
        } finally {
            gate.unlock();
        }
    }
    /** Requires the session lock. A lost refresh response may already have consumed the old token. */
    private String getOrRefreshAccessToken() throws IOException, InterruptedException {
        long now = nanoTime.getAsLong();
        if (now - expiresAt >= 0) {
            String refresh = tokens.refreshToken();
            tokens = null;
            readTokens(send("api/refresh", Json.serialize(Map.of("RefreshToken", refresh), json), null), now);
        }
        return tokens.accessToken();
    }
    /** Replaces any previous session and distinguishes normal rejection from transport errors. */
    private CompletionStage<Boolean> startSession(String path, Map<String, String> fields, int rejectedStatus) {
        return run(() -> {
            gate.lockInterruptibly();
            try {
                tokens = null;
                long started = nanoTime.getAsLong();
                var response = send(path, Json.serialize(fields, json), null);
                if (response.statusCode() == rejectedStatus)
                    return false;
                readTokens(response, started);
                return true;
            } finally {
                gate.unlock();
            }
        });
    }

    //  ● Construction
    /** Uses the host's HTTP client and HTTPS service root. */
    public WebApiClient(HttpClient http, URI address) {
        this(http, address, null);
    }
    /** Receives server SQL statements on the request thread. The host owns the HTTP client. */
    public WebApiClient(HttpClient http, URI address, Consumer<String> logSql) {
        this(http, address, logSql, System::nanoTime);
    }
    /** Allows tests to advance the client clock independently of the server. */
    WebApiClient(HttpClient http, URI address, Consumer<String> logSql, LongSupplier nanoTime) {
        this.http = Objects.requireNonNull(http);
        if (http.followRedirects() != HttpClient.Redirect.NEVER)
            throw new IllegalArgumentException("The Mini ERP client requires redirects to be disabled.");
        if (!"https".equalsIgnoreCase(address.getScheme()) || address.getHost() == null
                || address.getUserInfo() != null || address.getQuery() != null || address.getFragment() != null)
            throw new IllegalArgumentException("A Mini ERP HTTPS service address is required.");
        this.address = address.getRawPath().endsWith("/") ? address : URI.create(address + "/");
        this.logSql = logSql;
        this.nanoTime = nanoTime;
        json.setFormatted(false);
        json.setAllowComments(false);
        json.setAllowTrailingCommas(false);
    }

    //  ● Startup
    /** Retries connection failures and HTTP 503 at 250 ms intervals within one deadline. */
    public CompletionStage<Void> waitUntilReadyAsync(Duration timeout) {
        long deadline = System.nanoTime() + timeout.toNanos();
        return run(() -> {
            while (true) {
                long remaining = deadline - System.nanoTime();
                if (remaining <= 0)
                    break;
                var request = HttpRequest.newBuilder(address.resolve("health/ready"))
                        .timeout(Duration.ofNanos(remaining)).build();
                try {
                    int status = http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
                    if (status == 204)
                        return null;
                    if (status != 503)
                        throw new IOException("Unexpected Mini ERP readiness status " + status + ".");
                } catch (ConnectException refused) {
                    // The host may still be starting.
                } catch (HttpTimeoutException expired) {
                    break;
                }
                remaining = deadline - System.nanoTime();
                if (remaining <= 0)
                    break;
                Thread.sleep(Duration.ofNanos(Math.min(Duration.ofMillis(250).toNanos(), remaining)));
            }
            throw new TimeoutException("The Mini ERP API did not become ready in time.");
        });
    }
    /** Reads the next startup step anonymously or with the current session. */
    public CompletionStage<StartupInfo> getStartupInfo(boolean signedIn) {
        return run(() -> {
            var response = send("api/startup", null, signedIn ? accessToken() : null);
            var info = Json.deserialize(checked(response), StartupInfo.class, json);
            if (info == null)
                throw new IOException("The API returned no startup information.");
            return info;
        });
    }
    /** Sends the selected connection or confirms the host's preconfigured database. */
    public CompletionStage<Void> setUpDatabase(DbConnectionInfo connection) {
        var fields = new LinkedHashMap<String, Object>();
        fields.put("ServerType", connection == null ? null : connection.dbServerType().name());
        fields.put("ConnectionString", connection == null ? null : connection.connectionString());
        return run(() -> {
            checked(send("api/startup/database", Json.serialize(fields, json), null));
            return null;
        });
    }

    //  ● Authentication
    /** Signs in with the account's default culture. */
    public CompletionStage<Boolean> signInAsync(String userName, String password) {
        return signInAsync(userName, password, null);
    }
    /** Returns false for rejected credentials. */
    public CompletionStage<Boolean> signInAsync(String userName, String password, String cultureCode) {
        var fields = new LinkedHashMap<String, String>();
        fields.put("UserName", userName);
        fields.put("Password", password);
        fields.put("CultureCode", cultureCode);
        return startSession("api/login", fields, 401);
    }
    /** Opens the initial administrator session or returns false if setup has already completed. */
    public CompletionStage<Boolean> createFirstAccountAsync(String userName, String fullName, String password) {
        var fields = new LinkedHashMap<String, String>();
        fields.put("UserName", userName);
        fields.put("FullName", fullName);
        fields.put("Password", password);
        return startSession("api/startup/first-account", fields, 409);
    }
    /** Drops local credentials even if the server cannot confirm revocation. */
    public CompletionStage<Void> signOutAsync() {
        return run(() -> {
            gate.lockInterruptibly();
            try {
                if (tokens != null) {
                    var response = send("api/logout", "", getOrRefreshAccessToken());
                    if (response.statusCode() != 401)
                        checked(response);
                }
                return null;
            } finally {
                tokens = null;
                gate.unlock();
            }
        });
    }

    //  ● Operations
    /** Sends one operation and preserves the server's flat result, including business failures. */
    public CompletionStage<Map<String, Object>> executeAsync(RemoteRequest request) {
        if (includeSqlLog)
            request.setParam("IncludeSqlLog", true);
        String body = Json.serialize(request, json);
        return run(() -> {
            var response = send("api/operations", body, accessToken());
            if (!(Json.deserialize(checked(response), Object.class, json) instanceof Map<?, ?> values))
                throw new IOException("The API did not return an operation response.");
            var result = new LinkedHashMap<String, Object>();
            values.forEach((key, value) -> result.put((String) key, value));
            if (logSql != null && result.get("SqlStatements") instanceof List<?> statements) {
                for (Object statement : statements)
                    logSql.accept((String) statement);
            }
            return result;
        });
    }

    //  ● Properties
    /** Returns whether every operation requests SQL statements. */
    public boolean includeSqlLog() {
        return includeSqlLog;
    }
    /** When enabled, requests SQL statements even if the operation opts out. */
    public void setIncludeSqlLog(boolean value) {
        includeSqlLog = value;
    }
}

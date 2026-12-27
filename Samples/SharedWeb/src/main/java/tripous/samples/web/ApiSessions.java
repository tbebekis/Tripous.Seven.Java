/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.samples.web;

import java.math.BigDecimal;
import java.security.GeneralSecurityException;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import tripous.*;
import tripous.data.*;

/** Issues and validates application sessions backed by AppUserSession. */
public final class ApiSessions {
    private static final Duration ACCESS_LIFETIME = Duration.ofMinutes(15);
    private static final Duration SESSION_LIFETIME = Duration.ofHours(8);
    private static final String LEVELS = Arrays.stream(UserLevel.values())
            .map(level -> Integer.toString(level.value())).collect(Collectors.joining(","));
    private final String userTable;
    private final DataProtector access;
    private final DataProtector refresh;
    private final SqlStore store;
    private final Supplier<Instant> clock;
    private final JsonOptions json = new JsonOptions();

    /** Protected payload. The version guards refresh rotation only. */
    public record SessionToken(@JsonProperty String sessionId, @JsonProperty String userId,
                               @JsonProperty Instant expiresAt, @JsonProperty long version,
                               @JsonProperty String cultureCode) {
        //  ● Diagnostics
        /** Keeps identifiers out of diagnostic text. */
        @Override
        public String toString() {
            return "SessionToken[expiresAt=" + expiresAt + "]";
        }
    }

    /** The verified access payload and the current database identity for this request. */
    public record AuthenticationResult(SessionToken token, UserContext userContext) {
    }

    //  ● Token protection
    /** Caps access at the original session deadline, including the final partial interval. */
    private TokenResponse issue(SessionToken session, Instant now) throws GeneralSecurityException {
        Instant expiry = now.plus(ACCESS_LIFETIME);
        if (expiry.isAfter(session.expiresAt()))
            expiry = session.expiresAt();
        var token = new SessionToken(session.sessionId(), session.userId(), expiry, session.version(), session.cultureCode());
        return new TokenResponse(access.protect(Json.serialize(token, json)), refresh.protect(Json.serialize(session, json)),
                (int) Duration.between(now, expiry).toSeconds());
    }
    /** Rejects invalid credentials without masking key repository or database failures. */
    private SessionToken read(DataProtector protector, String text, Instant now) {
        if (text == null || text.length() > 4096 || text.isBlank())
            return null;
        try {
            var token = Json.deserialize(protector.unprotect(text), SessionToken.class, json);
            if (token == null || token.expiresAt() == null || !token.expiresAt().isAfter(now)
                    || token.sessionId() == null || token.sessionId().isBlank()
                    || token.userId() == null || token.userId().isBlank() || token.version() < 1)
                return null;
            return token;
        } catch (GeneralSecurityException failure) {
            return null;
        } catch (RuntimeException failure) {
            if (Json.isJsonException(failure))
                return null;
            throw failure;
        }
    }

    //  ● Session storage
    /** Converts an absolute timestamp to the UTC database convention. */
    private static LocalDateTime utc(Instant time) {
        return LocalDateTime.ofInstant(time, ZoneOffset.UTC);
    }
    /** Identifies both the session and its owner. */
    private static SqlParams parameters(SessionToken token, Instant now) {
        return new SqlParams().add("Id", token.sessionId()).add("AppUserId", token.userId()).add("Now", utc(now));
    }
    /** An empty culture records an explicitly unspecified session language. */
    private static SessionToken newSession(AppUser user, Instant now) {
        return new SessionToken(UUID.randomUUID().toString(), user.id(), now.plus(SESSION_LIFETIME), 1,
                Objects.requireNonNullElse(user.cultureCode(), ""));
    }
    /** Joins the guarded login transaction when supplied. */
    private void saveSession(SessionToken session, Instant now, SqlTransactionContext transaction) throws SQLException {
        String sql = """
                insert into AppUserSession (Id, AppUserId, CreatedAt, ExpiresAt, RefreshTokenVersion)
                values (:Id, :AppUserId, :Now, :ExpiresAt, :Version)
                """;
        var params = parameters(session, now).add("ExpiresAt", utc(session.expiresAt())).add("Version", session.version());
        int count = transaction == null ? store.execSql(sql, params) : store.execSql(transaction, sql, params);
        if (count != 1)
            throw new IllegalStateException("Could not save the login session.");
    }

    //  ● Construction
    /** Uses distinct access and refresh purposes for the named application. */
    public ApiSessions(DbConnectionInfo connection, DataProtectionProvider protection, String applicationName) {
        this(connection, protection, applicationName, Instant::now);
    }
    /** Supplies a clock for deterministic lifetime checks. */
    ApiSessions(DbConnectionInfo connection, DataProtectionProvider protection, String applicationName, Supplier<Instant> clock) {
        if (applicationName == null || applicationName.isBlank())
            throw new IllegalArgumentException("Application name is required.");
        this.clock = Objects.requireNonNull(clock);
        access = protection.createProtector(applicationName + ".Access.v1");
        refresh = protection.createProtector(applicationName + ".Refresh.v1");
        store = new SqlStore(connection);
        userTable = DbConfig.sysAppUserTableName();
        DataTableDef.validateIdentifier(userTable);
        json.setFormatted(false);
    }

    //  ● Session creation
    /** Commits the login and session together before issuing any credentials. */
    public TokenResponse login(AppUserAccounts accounts, String userName, String password, String cultureCode)
            throws SQLException, GeneralSecurityException {
        var session = new SessionToken[1];
        var user = accounts.authenticate(userName, password, cultureCode, (transaction, profile) -> {
            Instant now = clock.get();
            session[0] = newSession(profile, now);
            saveSession(session[0], now, transaction);
        });
        return user == null ? null : issue(session[0], clock.get());
    }
    /** Opens a session for an already authenticated profile, including the first administrator. */
    public TokenResponse createSession(AppUser user) throws SQLException, GeneralSecurityException {
        Instant now = clock.get();
        var session = newSession(user, now);
        var tokens = issue(session, now);
        saveSession(session, now, null);
        return tokens;
    }

    //  ● Authentication
    /** Reloads the active account and its current level while preserving the session culture. */
    public AuthenticationResult authenticate(String accessToken) throws SQLException {
        Instant now = clock.get();
        var token = read(access, accessToken, now);
        if (token == null)
            return null;
        String sql = """
                select U.Id, U.UserName, U.FullName, U.UserLevelId, U.CultureCode
                from AppUserSession S join %s U on U.Id = S.AppUserId
                where S.Id = :Id and S.AppUserId = :AppUserId
                  and S.ExpiresAt > :Now and S.RevokedAt is null
                  and U.IsActive <> 0 and U.UserLevelId in (%s)
                """.formatted(userTable, LEVELS);
        try (var tblUsers = store.select(sql, parameters(token, now))) {
            if (tblUsers.rowCount() != 1)
                return null;
            var row = tblUsers.rows().getFirst();
            int level = new BigDecimal(row.get("UserLevelId").toString()).intValueExact();
            String culture = token.cultureCode();
            if (culture == null)
                culture = (String) row.get("CultureCode");
            else if (culture.isEmpty())
                culture = null;
            var user = AppUser.builder().id((String) row.get("Id")).userName((String) row.get("UserName"))
                    .fullName((String) row.get("FullName")).userLevel(UserLevel.fromValue(level))
                    .cultureCode(culture).isActive(true).build();
            return new AuthenticationResult(token, new UserContext(user, SystemSchema.DEFAULT_COMPANY_ID, token.sessionId()));
        }
    }
    /** Rotates a refresh credential once. Replay of a spent version revokes the entire session. */
    public TokenResponse refresh(String refreshToken) throws SQLException, GeneralSecurityException {
        Instant now = clock.get();
        var token = read(refresh, refreshToken, now);
        if (token == null)
            return null;
        var next = new SessionToken(token.sessionId(), token.userId(), token.expiresAt(),
                Math.incrementExact(token.version()), token.cultureCode());
        var tokens = issue(next, now);
        var params = parameters(token, now).add("Version", token.version());
        String rotate = """
                update AppUserSession set RefreshTokenVersion = RefreshTokenVersion + 1
                where Id = :Id and AppUserId = :AppUserId and ExpiresAt > :Now
                  and RevokedAt is null and RefreshTokenVersion = :Version
                  and exists (select 1 from %s U where U.Id = AppUserSession.AppUserId
                              and U.IsActive <> 0 and U.UserLevelId in (%s))
                """.formatted(userTable, LEVELS);
        try (var transaction = store.beginTransactionContext()) {
            int count = store.execSql(transaction, rotate, params);
            if (count == 0) {
                store.execSql(transaction, """
                        update AppUserSession set RevokedAt = :Now
                        where Id = :Id and AppUserId = :AppUserId and ExpiresAt > :Now
                          and RevokedAt is null and RefreshTokenVersion > :Version
                        """, params);
            }
            transaction.commit();
            return count == 1 ? tokens : null;
        }
    }
    /** Revokes the authenticated session. Repeating the operation has no effect. */
    public void revoke(SessionToken token) throws SQLException {
        store.execSql("""
                update AppUserSession set RevokedAt = :Now
                where Id = :Id and AppUserId = :AppUserId and RevokedAt is null
                """, parameters(token, clock.get()));
    }
}

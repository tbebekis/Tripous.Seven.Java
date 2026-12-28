/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.AppUser;
import tripous.Sec;
import tripous.Strings;
import tripous.UserContext;
import tripous.UserLevel;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;

/** Creates application accounts, authenticates users and manages password changes. */
public class AppUserAccounts {
    private static final int passwordIterations = 600_000;
    private static final String firstAdministratorId = "4878EC77-9C62-4958-990D-DE29FB1E5B63";
    private static final String active = "(IsActive is not null and IsActive <> 0)";
    private static final String profileFields = "Id, UserName, FullName, UserLevelId, CultureCode";
    private static final String unchanged = "Password = :OldHash and Salt = :OldSalt";
    private final SqlStore store;
    private final SqlProvider provider;
    private final String tableName;
    private final int commandTimeout;

    //  ● Account commands
    /** Executes a write without submitting credentials to SqlStore diagnostics. */
    private int update(SqlTransactionContext context, String sql, SqlParams params) throws SQLException {
        try (var command = createCommand(context, sql, params)) {
            return provider.executeUpdate(command);
        }
    }
    /** Returns the number of accounts, including inactive ones. */
    private long countUsers(SqlTransactionContext context) throws SQLException {
        try (var command = createCommand(context, "select count(*) from " + tableName, new SqlParams());
                var rows = command.statement().executeQuery()) {
            rows.next();
            return rows.getLong(1);
        }
    }
    /** Reads the exact stored identifier without narrowing invalid values to a valid level. */
    private static UserLevel readLevel(ResultSet rows, int index) throws SQLException {
        var value = rows.getBigDecimal(index);
        if (value == null) {
            throw new IllegalArgumentException("A user level is required.");
        }
        return UserLevel.fromValue(value.intValueExact());
    }
    /** Builds a profile without copying any credentials into application objects. */
    private static AppUser.Builder profile(ResultSet rows, String culture) throws SQLException {
        return AppUser.builder().id(rows.getString(1)).userName(rows.getString(2)).fullName(rows.getString(3))
                .userLevel(readLevel(rows, 4)).cultureCode(culture).isActive(true);
    }
    /** Records a login only while the account remains active with the same level, password and salt. */
    private AppUser readActiveUser(String userName, String password, String cultureCode,
                                   IAuthenticationAction beforeCommit) throws SQLException {
        String sql = "select " + profileFields + ", Password, Salt from " + tableName
                + " where UserName = :UserName and " + active;
        try (var context = store.beginTransactionContext()) {
            AppUser user;
            String oldHash;
            String oldSalt;
            try (var command = createCommand(context, sql, new SqlParams().add("UserName", userName));
                    var rows = command.statement().executeQuery()) {
                if (!rows.next()) {
                    return null;
                }
                oldHash = rows.getString(6);
                oldSalt = rows.getString(7);
                if (!Sec.verifyPassword(password, oldHash, oldSalt, passwordIterations)) {
                    return null;
                }
                String culture = Strings.isBlank(cultureCode) ? rows.getString(5) : cultureCode;
                user = profile(rows, culture).lastLoginAt(Instant.now()).build();
            }
            var params = new SqlParams().add("LastLoginAt", LocalDateTime.ofInstant(user.lastLoginAt(), ZoneOffset.UTC))
                    .add("Id", user.id()).add("LevelId", user.userLevel().value())
                    .add("OldHash", oldHash).add("OldSalt", oldSalt);
            String login = "update " + tableName + " set LastLoginAt = :LastLoginAt where Id = :Id"
                    + " and UserLevelId = :LevelId and " + active + " and " + unchanged;
            if (update(context, login, params) != 1) {
                return null;
            }
            if (beforeCommit != null) {
                beforeCommit.execute(context, user);
            }
            context.commit();
            return user;
        }
    }

    //  ● Validation
    /** Checks a required nonblank input without modifying whitespace in passwords. */
    private static void requireText(String value, String name) {
        if (Strings.isBlank(value)) {
            throw new IllegalArgumentException(name + " is required.");
        }
    }
    /** Trims account names and checks the corresponding schema length. */
    private static String checkedName(String value, String name, int maximum) {
        requireText(value, name);
        String result = Strings.trim(value);
        if (result.length() > maximum) {
            throw new IllegalArgumentException(name + " exceeds " + maximum + " characters.");
        }
        return result;
    }
    /** Requires an identified administrator or God user before consulting the database. */
    private static AppUser administrator(UserContext context) {
        var actor = context == null ? null : context.currentUser();
        if (actor == null || Strings.isBlank(actor.id()) || !(actor.isAdmin() || actor.isGod())) {
            throw new SecurityException("An administrator or God user is required.");
        }
        return actor;
    }
    /** Reads current permissions, optionally excluding inactive accounts. */
    private UserLevel storedLevel(SqlTransactionContext context, String id, boolean activeOnly)
            throws SQLException {
        String sql = "select UserLevelId from " + tableName + " where Id = :Id" + (activeOnly ? " and " + active : "");
        try (var command = createCommand(context, sql, new SqlParams().add("Id", id));
                var rows = command.statement().executeQuery()) {
            return rows.next() ? readLevel(rows, 1) : UserLevel.None;
        }
    }
    /** Rechecks the actor in the same transaction as the protected write. */
    private UserLevel checkAdministrator(SqlTransactionContext context, AppUser actor) throws SQLException {
        var level = storedLevel(context, actor.id(), true);
        if (level != UserLevel.Admin && level != UserLevel.God) {
            throw new SecurityException("An active administrator or God user is required.");
        }
        return level;
    }

    //  ● Credentials
    /** Generates a fresh salt and matching hash for one password assignment. */
    private static SqlParams credentials(String password) {
        String salt = Sec.createSalt();
        return new SqlParams().add("Password", Sec.hashPassword(password, salt, passwordIterations)).add("Salt", salt);
    }
    /** Writes the initial password timestamp together with the new account. */
    private void insert(SqlTransactionContext context, SqlParams params, String id, String userName, String fullName,
                        UserLevel level, String culture, Instant login) throws SQLException {
        var stamp = login == null ? LocalDateTime.now(ZoneOffset.UTC) : LocalDateTime.ofInstant(login, ZoneOffset.UTC);
        params.add("Id", id).add("UserName", userName).add("FullName", fullName).add("UserLevelId", level.value())
                .add("CultureCode", culture).add("PasswordChangedAt", stamp);
        if (login != null) {
            params.add("LastLoginAt", stamp);
        }
        String sql = "insert into " + tableName + " (Id, UserName, FullName, Password, Salt, UserLevelId,"
                + " CultureCode, PasswordChangedAt, IsActive" + (login == null ? "" : ", LastLoginAt") + ")"
                + " values (:Id, :UserName, :FullName, :Password, :Salt, :UserLevelId, :CultureCode,"
                + " :PasswordChangedAt, 1" + (login == null ? "" : ", :LastLoginAt") + ")";
        update(context, sql, params);
    }
    /** Applies a verified change or an administrative reset, then runs the caller's transactional work. */
    private void savePassword(SqlTransactionContext context, String id, String password, String oldHash, String oldSalt,
                              IPasswordChangeAction beforeCommit) throws SQLException {
        var params = credentials(password).add("Id", id).add("PasswordChangedAt", LocalDateTime.now(ZoneOffset.UTC));
        String sql = "update " + tableName + " set Password = :Password, Salt = :Salt,"
                + " PasswordChangedAt = :PasswordChangedAt where Id = :Id";
        if (oldHash != null) {
            sql += " and " + active + " and " + unchanged;
            params.add("OldHash", oldHash).add("OldSalt", oldSalt);
        }
        if (update(context, sql, params) != 1) {
            if (oldHash != null) {
                throw new SecurityException("The account or its password has changed. Sign in again.");
            }
            throw new IllegalStateException("The selected application user no longer exists.");
        }
        if (beforeCommit != null) {
            beforeCommit.execute(context, id);
        }
        context.commit();
    }

    //  ● Construction
    /** Captures the configured account table and command timeout for this service. */
    public AppUserAccounts(DbConnectionInfo connection) {
        Objects.requireNonNull(connection, "connection");
        tableName = DbConfig.sysAppUserTableName();
        DataTableDef.validateIdentifier(tableName);
        store = new SqlStore(connection);
        provider = connection.getSqlProvider();
        commandTimeout = connection.commandTimeoutSeconds();
    }

    //  ● Internal command creation
    /** Keeps account bindings out of SQL statement logs and exception metadata. */
    SqlCommand createCommand(SqlTransactionContext context, String sql, SqlParams params) throws SQLException {
        return provider.createCommand(context, sql, params, commandTimeout);
    }

    //  ● Profiles
    /** Returns whether the application already has any accounts. */
    public boolean hasUsers() throws SQLException {
        try (var context = store.beginTransactionContext()) {
            boolean found = countUsers(context) != 0;
            context.commit();
            return found;
        }
    }
    /** Loads the active profile using its stored language without recording a login. */
    public AppUser findActiveProfile(String id) throws SQLException {
        return findActiveProfile(id, null);
    }
    /** Keeps the session language. Null selects the stored preference and empty means no language. */
    public AppUser findActiveProfile(String id, String sessionCultureCode) throws SQLException {
        if (Strings.isBlank(id)) {
            return null;
        }
        String sql = "select " + profileFields + " from " + tableName + " where Id = :Id and " + active;
        try (var context = store.beginTransactionContext()) {
            AppUser user;
            try (var command = createCommand(context, sql, new SqlParams().add("Id", id));
                    var rows = command.statement().executeQuery()) {
                if (!rows.next()) {
                    return null;
                }
                String culture = sessionCultureCode == null ? rows.getString(5)
                        : sessionCultureCode.isEmpty() ? null : sessionCultureCode;
                user = profile(rows, culture).build();
            }
            context.commit();
            return user;
        }
    }

    //  ● Account creation
    /** Creates the initial God account only in an empty account table. */
    public AppUser createFirstAdministrator(String userName, String fullName, String password) throws SQLException {
        try (var context = store.beginTransactionContext()) {
            var user = createFirstAdministrator(context, userName, fullName, password);
            context.commit();
            return user;
        }
    }
    /** Inserts the initial God account in the caller's transaction without completing it. */
    public AppUser createFirstAdministrator(SqlTransactionContext context, String userName, String fullName, String password)
            throws SQLException {
        Objects.requireNonNull(context, "context");
        userName = checkedName(userName, "User name", 64);
        fullName = checkedName(fullName, "Full name", 96);
        requireText(password, "Password");
        var params = credentials(password);
        var user = AppUser.builder().id(firstAdministratorId).userName(userName).fullName(fullName)
                .userLevel(UserLevel.God).cultureCode("en-US").isActive(true).lastLoginAt(Instant.now()).build();
        if (countUsers(context) != 0) {
            throw new IllegalStateException("The first administrator requires an empty account table.");
        }
        insert(context, params, user.id(), userName, fullName, UserLevel.God, user.cultureCode(), user.lastLoginAt());
        return user;
    }
    /** Creates an active standard user with the administrator's session language. */
    public void createUser(UserContext context, String userName, String fullName, String password) throws SQLException {
        userName = checkedName(userName, "User name", 64);
        fullName = checkedName(fullName, "Full name", 96);
        requireText(password, "Password");
        var actor = administrator(context);
        if (!actor.isActive()) {
            throw new SecurityException("An active administrator or God user is required.");
        }
        var params = credentials(password);
        try (var transaction = store.beginTransactionContext()) {
            checkAdministrator(transaction, actor);
            insert(transaction, params, UUID.randomUUID().toString(), userName, fullName, UserLevel.User,
                    actor.cultureCode() == null ? "en-US" : actor.cultureCode(), null);
            transaction.commit();
        }
    }

    //  ● Authentication
    /** Authenticates with the stored language preference. */
    public AppUser authenticate(String userName, String password) throws SQLException {
        return authenticate(userName, password, null);
    }
    /** Returns null on rejected credentials. A language override applies only to this session. */
    public AppUser authenticate(String userName, String password, String cultureCode) throws SQLException {
        return authenticate(userName, password, cultureCode, null);
    }
    /**
     * Runs the optional action once after the guarded login update and before commit.
     * A rejected login returns null without invoking the action. If the action throws,
     * its writes and the login update roll back together. Issue session tokens only
     * after this method returns a non-null profile.
     */
    public AppUser authenticate(String userName, String password, String cultureCode,
                                IAuthenticationAction beforeCommit) throws SQLException {
        if (Strings.isBlank(userName) || password == null || password.isEmpty()) {
            return null;
        }
        return readActiveUser(Strings.trim(userName), password, cultureCode, beforeCommit);
    }

    //  ● Password changes
    /** Changes the current user's password after verifying the existing password. */
    public void changePassword(UserContext context, String currentPassword, String newPassword) throws SQLException {
        changePassword(context, currentPassword, newPassword, null);
    }
    /** Runs related work after the conditional password change and before committing. */
    public void changePassword(UserContext context, String currentPassword, String newPassword,
                               IPasswordChangeAction beforeCommit) throws SQLException {
        if (currentPassword == null || currentPassword.isEmpty()) {
            throw new IllegalArgumentException("Current password is required.");
        }
        requireText(newPassword, "New password");
        String id = context == null || context.currentUser() == null ? null : context.currentUser().id();
        if (Strings.isBlank(id)) {
            throw new SecurityException("An active account is required.");
        }
        try (var transaction = store.beginTransactionContext()) {
            String oldHash;
            String oldSalt;
            String sql = "select Password, Salt, UserLevelId from " + tableName + " where Id = :Id and " + active;
            try (var command = createCommand(transaction, sql, new SqlParams().add("Id", id));
                    var rows = command.statement().executeQuery()) {
                if (!rows.next()) {
                    throw new SecurityException("An active account is required.");
                }
                readLevel(rows, 3);
                oldHash = rows.getString(1);
                oldSalt = rows.getString(2);
            }
            if (!Sec.verifyPassword(currentPassword, oldHash, oldSalt, passwordIterations)) {
                throw new SecurityException("The current password is incorrect.");
            }
            savePassword(transaction, id, newPassword, oldHash, oldSalt, beforeCommit);
        }
    }
    /** Resets a password as an administrator, including for an inactive target. */
    public void resetPassword(UserContext context, String userId, String newPassword) throws SQLException {
        resetPassword(context, userId, newPassword, null);
    }
    /** Rechecks administrator permissions and protects God accounts before a transactional reset. */
    public void resetPassword(UserContext context, String userId, String newPassword,
                              IPasswordChangeAction beforeCommit) throws SQLException {
        requireText(userId, "User ID");
        requireText(newPassword, "New password");
        var actor = administrator(context);
        try (var transaction = store.beginTransactionContext()) {
            var level = checkAdministrator(transaction, actor);
            if (storedLevel(transaction, userId, false) == UserLevel.God && level != UserLevel.God) {
                throw new SecurityException("Only a God user can reset a God account's password.");
            }
            savePassword(transaction, userId, newPassword, null, null, beforeCommit);
        }
    }
}

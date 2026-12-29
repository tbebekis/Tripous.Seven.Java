/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.webapi.remoteoperations;

import java.sql.SQLException;

import minierp.webapi.WebApiUserSessions;
import tripous.data.AppUserAccounts;
import tripous.data.Db;
import tripous.remoteops.*;

/** Shares account services and limits error details returned to clients. */
abstract class PasswordOperation extends RemoteOperation {
    /** Performs one account operation with the application's database services. */
    @FunctionalInterface
    protected interface IAccountAction {
        /** Runs with both services bound to the same database. */
        void execute(AppUserAccounts accounts, WebApiUserSessions sessions) throws SQLException;
    }

    //  ● Account operations
    /** Preserves password whitespace and rejects non-string values. */
    protected static String readText(RemoteRequest request, String name) {
        return request.findParam(name) instanceof String text ? text : null;
    }
    /** Returns a client-safe failure without the underlying database error. */
    protected static RemoteResponse failure(String message) {
        var result = new RemoteResponse();
        result.setIsSuccess(false);
        result.setErrorText(message);
        return result;
    }
    /** Reports permission failures while concealing internal account errors. */
    protected static RemoteResponse executeAccountOperation(IAccountAction action) {
        try {
            var connection = Db.getDefaultConnectionInfo();
            action.execute(new AppUserAccounts(connection), new WebApiUserSessions(connection));
            return new RemoteResponse();
        } catch (SecurityException denied) {
            return failure(denied.getMessage());
        } catch (Exception error) {
            return failure("The password operation failed.");
        }
    }
}

/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.remoteops;

import tripous.Json;
import tripous.Sys;
import tripous.data.DataModule;
import tripous.data.DataRegistry;
import tripous.data.JsonDataModule;

import java.sql.SQLException;
import java.util.Objects;

/** Creates a server-side module for each request and reports its persistence outcome. */
public abstract class DataModuleRemoteOperation extends RemoteOperation {
    //  ● Results
    /** Keeps the persistence outcome separate from the operation's overall success. */
    private RemoteResponse complete(RemoteResponse response, DataModule module) {
        var result = module == null ? null : module.lastTableSetResult();
        response.setResult("TableSetResultStatus", result == null ? null : result.status().name());
        addOperationResults(response, module);
        return response;
    }
    /** Converts an operation or module creation exception to the standard failure response. */
    private static RemoteResponse failure(Exception error) {
        var response = new RemoteResponse();
        response.setIsSuccess(false);
        response.setErrorText(Objects.toString(error.getMessage(), error.getClass().getName()));
        return response;
    }

    //  ● Construction
    /** Creates an operation without an active module. */
    protected DataModuleRemoteOperation() {
    }

    //  ● Execution
    /** Captures results before closing the module and logs cleanup failures separately. */
    @Override
    public RemoteResponse execute(RemoteRequest request) {
        DataModule module;
        try {
            module = createModule(request);
        } catch (Exception error) {
            return complete(failure(error), null);
        }
        try {
            RemoteResponse response;
            try {
                response = Objects.requireNonNull(executeModule(request, module),
                        "The data module operation returned no response.");
            } catch (Exception error) {
                response = failure(error);
            }
            return complete(response, module);
        } finally {
            if (module != null) {
                try {
                    module.close();
                } catch (RuntimeException error) {
                    Sys.logError(error);
                }
            }
        }
    }
    /** Executes the requested operation on the newly initialized module. */
    protected abstract RemoteResponse executeModule(RemoteRequest request, DataModule module) throws Exception;
    /** Adds results even on failure. The module is null if creation failed. */
    protected void addOperationResults(RemoteResponse response, DataModule module) {
    }
    /** Resolves the registered module and checks access using the host's context. */
    protected DataModule createModule(RemoteRequest request) throws SQLException {
        String name = getStringParam(request, "ModuleName");
        if (name.isBlank()) {
            throw new IllegalArgumentException("A data module name is required.");
        }
        return DataRegistry.createModule(name, userContext());
    }

    //  ● Packets
    /** Accepts a typed packet or a JSON object under DataModule or the legacy Packet name. */
    protected JsonDataModule getDataModulePacket(RemoteRequest request) {
        Object value = request == null ? null : request.findParam("DataModule");
        if (value == null && request != null) {
            value = request.findParam("Packet");
        }
        if (value instanceof JsonDataModule packet) {
            return packet;
        }
        if (value != null) {
            var packet = Json.deserialize(Json.serialize(value), JsonDataModule.class);
            if (packet != null) {
                return packet;
            }
        }
        throw new IllegalArgumentException("A data module packet is required.");
    }
    /** Wraps an item packet in the standard named result. */
    protected RemoteResponse createDataModuleResponse(JsonDataModule packet) {
        var response = new RemoteResponse();
        response.setResult("DataModule", packet);
        return response;
    }
}

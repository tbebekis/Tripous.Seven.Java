/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.util.List;

/** Provides named access to related row providers. */
public interface IRowProviderHost {
    //  ● Row providers
    /** Reports whether a provider with the given name exists. */
    boolean rowProviderExists(String name);
    /** Finds a provider by name, or returns null if absent. */
    IRowProvider findRowProvider(String name);
    /** Returns a named provider or throws if it is absent. */
    IRowProvider getRowProvider(String name);
    /** Returns a read-only snapshot of the associated providers. */
    List<IRowProvider> rowProviders();
}

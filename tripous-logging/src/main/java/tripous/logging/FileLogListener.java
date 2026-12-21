/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.logging;

import java.io.IOException;
import java.nio.file.Path;

/** Registered log destination that writes one formatted line per entry. */
public final class FileLogListener extends LogListener {
    private final WriteLineFile logFile;
    private int counter;

    //  ● Construction
    /** Uses the default log folder, name, header and file size. */
    public FileLogListener() throws IOException {
        this(null, null, null, 512);
    }
    /** Uses the supplied folder and the default file settings. */
    public FileLogListener(Path folder) throws IOException {
        this(folder, null, null, 512);
    }
    /** Uses a custom base name and the standard column headings. */
    public FileLogListener(Path folder, String defaultFileName) throws IOException {
        this(folder, defaultFileName, null, 512);
    }
    /** Uses a custom file name and header with the default size limit. */
    public FileLogListener(Path folder, String defaultFileName, String columnLine) throws IOException {
        this(folder, defaultFileName, columnLine, 512);
    }
    /** Registers only after the writer has been configured successfully. */
    public FileLogListener(Path folder, String defaultFileName, String columnLine, int maxSizeKiloBytes)
            throws IOException {
        this(new WriteLineFile(folder, defaultFileName, columnLine, maxSizeKiloBytes));
    }
    /** Attaches the configured writer before publishing the listener to the worker. */
    FileLogListener(WriteLineFile writer) {
        super(false);
        logFile = writer;
        register();
    }

    //  ● Delivery
    /** Appends the entry and periodically removes expired files for this destination. */
    @Override
    public synchronized void processLog(LogEntry entry) throws IOException {
        logFile.writeLine(Logger.getAsLine(entry));
        if (++counter > retainPolicyCounter()) {
            counter = 0;
            logFile.deleteFilesOlderThan(retainDays());
        }
    }

    //  ● Properties
    /** Returns the folder selected at registration. */
    public Path folder() {
        return logFile.folder();
    }
    /** Returns the fixed rotation threshold selected at registration. */
    @Override
    public int maxSizeKiloBytes() {
        return logFile.maxSizeKiloBytes();
    }
    /** Rejects changes to the rotation threshold after construction. */
    @Override
    public void setMaxSizeKiloBytes(int value) {
        throw new UnsupportedOperationException("Changing maxSizeKiloBytes is not supported.");
    }
}

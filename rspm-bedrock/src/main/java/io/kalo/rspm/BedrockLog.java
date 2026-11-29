// SPDX-License-Identifier: LGPL-3.0-only
//
// Replaces ResourcePackManager's BedrockLog facade (MagmaGuy, LGPL-3.0-only) with java.util.logging, so the
// copied converter classes keep their original call sites. Written for Kalo.
package io.kalo.rspm;

import java.util.logging.Level;
import java.util.logging.Logger;

public final class BedrockLog {
    private static final Logger LOGGER = Logger.getLogger("Kalo");

    private BedrockLog() {
    }

    public static void info(String message) {
        LOGGER.info(message);
    }

    public static void warn(String message) {
        LOGGER.warning(message);
    }

    public static void debug(String message) {
        LOGGER.log(Level.FINE, message);
    }
}

// SPDX-License-Identifier: LGPL-3.0-only
//
// Derived from ResourcePackManager (https://github.com/MagmaGuy/ResourcePackManager) by MagmaGuy, listed on
// its Modrinth page under the GNU Lesser General Public License v3.0 only. This file is distributed under
// LGPL-3.0-only, not under Kalo's MIT license; see LICENSES/ and THIRD_PARTY_NOTICES.md.
// Changes for Kalo: moved to package io.kalo.rspm, project-internal imports removed (the helper classes now
// share this package), BedrockLog replaced by a java.util.logging shim.
package io.kalo.rspm;

/**
 * Tiny helpers for splitting Java Edition namespaced identifiers.
 */
public class BedrockNaming {

    /**
     * Extracts namespace from a namespaced ID like "elitemobs:gear/bronze_sword".
     * Returns "elitemobs". Defaults to "minecraft" when no colon is present.
     */
    public static String extractNamespace(String namespacedId) {
        if (namespacedId == null || namespacedId.isEmpty()) return "";
        int colonIndex = namespacedId.indexOf(':');
        if (colonIndex < 0) return "minecraft";
        return namespacedId.substring(0, colonIndex);
    }

    /**
     * Extracts path from a namespaced ID like "elitemobs:gear/bronze_sword".
     * Returns "gear/bronze_sword". Returns the raw input when no colon is present.
     */
    public static String extractPath(String namespacedId) {
        if (namespacedId == null || namespacedId.isEmpty()) return "";
        int colonIndex = namespacedId.indexOf(':');
        if (colonIndex < 0) return namespacedId;
        return namespacedId.substring(colonIndex + 1);
    }
}

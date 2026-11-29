// SPDX-License-Identifier: LGPL-3.0-only
//
// Derived from ResourcePackManager (https://github.com/MagmaGuy/ResourcePackManager) by MagmaGuy, listed on
// its Modrinth page under the GNU Lesser General Public License v3.0 only. This file is distributed under
// LGPL-3.0-only, not under Kalo's MIT license; see LICENSES/ and THIRD_PARTY_NOTICES.md.
// Changes for Kalo: moved to package io.kalo.rspm, project-internal imports removed (the helper classes now
// share this package), BedrockLog replaced by a java.util.logging shim.
package io.kalo.rspm;

/**
 * Position and dimensions of a single texture within a stitched atlas.
 */
public record SpriteInfo(int x, int y, int width, int height) {
}

# Third-party notices

Kalo itself is MIT licensed (see `LICENSE`). The files below are not, and keep their own terms.

## ResourcePackManager: held-item transform

| | |
|---|---|
| Upstream | https://github.com/MagmaGuy/ResourcePackManager (author: MagmaGuy) |
| License | LGPL-3.0-only, as listed on the project's Modrinth page. The GitHub repository carries no `LICENSE` file at the time of writing, so this is the author's published declaration, not a file we could copy. |
| Used in Kalo | The `rspm-bedrock` module (see below) and `core/src/main/java/io/kalo/platform/bedrock/BedrockHeldItemPoseSolver.java`, which is derived from the upstream `HeldItemTransform` class: the same solving method, hand rig and constants, rewritten against Kalo's own vector and matrix types. |
| Kalo's license for that file | LGPL-3.0-only, with an `SPDX-License-Identifier` header. Full texts: `LICENSES/LGPL-3.0-only.txt` and `LICENSES/GPL-3.0-only.txt` (the LGPL is a supplement to the GPL). |

### The `rspm-bedrock` module

The module `rspm-bedrock` is derived from ResourcePackManager's Java-to-Bedrock converter (the classes behind its
generic 3D item pipeline) and is **LGPL-3.0-only**; every file carries an `SPDX-License-Identifier` header and a note
of what was changed. Files, from `resourcepackmanager-bedrock`: `TextureStitcher`, `FmmGeometryConverter`,
`FmmAnimationGenerator`, `FmmAttachableGenerator`, `HeldItemTransform`, `IconRenderer`, `DecodedTextureCache`,
`BedrockNaming`, `SpriteInfo`. Changes: moved to package `io.kalo.rspm`, project-internal imports removed,
`BedrockLog` replaced by a `java.util.logging` shim (written for Kalo), and the held-item particle hook removed from
`FmmAttachableGenerator`. Kalo's own adapter, `RspmItemConverter`, is MIT and only calls the module.

What this means for you:

- You may use, modify and redistribute that file under the LGPL. Keep its header and these notices.
- Kalo is distributed as a single shaded jar. The LGPL asks that you can replace the LGPL part with a modified version: Kalo's complete source and build files are public, so edit the file and run `./gradlew shadowJar`.
- Everything else in Kalo remains MIT.

If you are the author and want this attribution changed, or want to grant different terms, please open an issue.

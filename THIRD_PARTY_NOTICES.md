# Third-party notices

Kalo itself is MIT licensed (see `LICENSE`). The files below are not, and keep their own terms.

## ResourcePackManager: held-item transform

| | |
|---|---|
| Upstream | https://github.com/MagmaGuy/ResourcePackManager (author: MagmaGuy) |
| License | LGPL-3.0-only, as listed on the project's Modrinth page. The GitHub repository carries no `LICENSE` file at the time of writing, so this is the author's published declaration, not a file we could copy. |
| Used in Kalo | `core/src/main/java/io/kalo/platform/bedrock/BedrockHeldItemPoseSolver.java` is derived from the upstream `HeldItemTransform` class: the same solving method, hand rig and constants, rewritten against Kalo's own vector and matrix types. |
| Kalo's license for that file | LGPL-3.0-only, with an `SPDX-License-Identifier` header. Full texts: `LICENSES/LGPL-3.0-only.txt` and `LICENSES/GPL-3.0-only.txt` (the LGPL is a supplement to the GPL). |

What this means for you:

- You may use, modify and redistribute that file under the LGPL. Keep its header and these notices.
- Kalo is distributed as a single shaded jar. The LGPL asks that you can replace the LGPL part with a modified version: Kalo's complete source and build files are public, so edit the file and run `./gradlew shadowJar`.
- Everything else in Kalo remains MIT.

If you are the author and want this attribution changed, or want to grant different terms, please open an issue.

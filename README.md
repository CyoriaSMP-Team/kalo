<div align="center">

<p><img src="docs-site/docs/assets/images/kalo-logo.png" alt="kalo logo" width="136" /></p>

# 🐈 Kalo

**Open Custom Content Engine for Minecraft**

*Build once. Play everywhere.*

[![Status](https://img.shields.io/badge/Status-Pre--alpha-orange?style=flat-square)](docs/RELEASING.md)
[![Java](https://img.shields.io/badge/Java-21%2B-orange?style=flat-square&logo=openjdk)](https://openjdk.org/)
[![Paper](https://img.shields.io/badge/Paper-1.21.4%20%E2%86%92%2026.2-green?style=flat-square&logo=papermc)](https://papermc.io/)
[![Folia](https://img.shields.io/badge/Folia-supported-success?style=flat-square)](https://papermc.io/software/folia)
[![License](https://img.shields.io/badge/License-MIT-blue?style=flat-square)](LICENSE)

</div>

<!-- CYTECH_README_REFRESH:START -->
<p align="center"><img alt="Open custom-content engine section accent" width="100%" height="10" src="https://capsule-render.vercel.app/api?type=rect&color=0:0F172A,100:22C55E&height=10&section=header"></p>

<p align="center"><sub>Open custom-content engine</sub></p>

<p align="center"><a href="#four-pillars">Four pillars</a> &nbsp;·&nbsp; <a href="#content-packs">Content packs</a> &nbsp;·&nbsp; <a href="#commands">Commands</a> &nbsp;·&nbsp; <a href="#asset-validation">Asset validation</a> &nbsp;·&nbsp; <a href="https://github.com/CyoriaSMP-Team/kalo/issues">Issues</a> &nbsp;·&nbsp; <a href="https://github.com/CyoriaSMP-Team/kalo/releases">Releases</a></p>

<!-- CYTECH_README_REFRESH:END -->

Kalo is a free and open-source engine for building custom items, blocks, furniture and
armor on Paper and Folia servers — no client mods, no player limits, no feature paywalls.

**Bedrock is not a DLC.** One YAML definition compiles to both a Java resource pack and
Bedrock output, because the content model is platform-neutral by design rather than by
translation. That is the thing Kalo exists to do.

> ⚠️ **Pre-alpha.** Items, blocks, furniture, armor, **all recipe stations** (crafting +
> furnace/blast/smoker/campfire/stonecutting/smithing), sounds and glyphs work on Java,
> verified on Paper 26.2 + Folia. Virtual blocks have a persistent index, chunk
> load/unload, explosion handling and a `/kalo migrate-world` dry-run.
>
> **Experimental Bedrock 3D:** Static Java cuboid models now have generated Bedrock geometry and held-item attachables. Real Bedrock-client validation of 3D rendering is still pending.
>
> **Bedrock is verified by a Bedrock player**, on a live server running Geyser and
> Floodgate: custom item icons, native blocks placed and mined, and worn armor all render.
> One thing does not, and cannot — see [the roadmap](#roadmap) for that and for everything
> else this is still too young for.

## Four pillars

| | |
|---|---|
| **Open Source** | MIT, no paid tier gating features |
| **Community First** | No player caps, item caps, or premium converters |
| **Paper / Folia** | Modern server API, current Minecraft — both verified on 26.2 |
| **Java + Bedrock** | One definition compiles to both. No converter, no companion plugin, no second jar — where Geyser shares the server, there is nothing to install or copy at all |

## Content packs

Packs live in `plugins/Kalo/packs/<pack>/`:

```
mypack/
├── pack.yml                          id, version, author
├── configs/
│   └── items.yml                     content definitions
└── assets/
    └── textures/item/ruby_sword.png  copied into the generated pack
```

```yaml
# configs/items.yml
ruby_sword:
  type: item
  display:
    name: "<gradient:#ff5f6d:#ffc371>Ruby Sword</gradient>"
    lore:
      - "<gray>A blade cut from a single ruby.</gray>"
    glint: true
  model:
    sprite: "item/ruby_sword"
  behaviour:
    durability: 250
  java:
    base_material: NETHERITE_SWORD
```

That compiles to a Java resource pack containing the item definition, the generated
model, the texture, and a lang entry — and the same definition is what the Bedrock
compiler consumes to produce the `.mcpack` and Geyser mappings.

Content keys are namespaced by the pack that defines them, so the item above is
`mypack:ruby_sword` and cannot collide with another pack's.

### Blocks and armor

```yaml
ruby_block:
  type: block
  model:
    cube_all: "block/ruby_block"     # or `cube:` per face, or `custom:`
  behaviour:
    hardness: 3.0
    requires_tool: true
  # java.mode defaults to `native` — a real vanilla block state. Switch to
  # `virtual` (ItemDisplay + anchor) once the 893 native states run out.

ruby_helmet:
  type: armor
  slot: head                          # head | chest | legs | feet
  model:
    sprite: "item/ruby_helmet"        # the hotbar icon
  equipment:
    humanoid: "ruby"                  # what is painted onto the player
  java:
    base_material: NETHERITE_HELMET
```

The default mode is **native**, and it is the one to prefer. A native block is a real
vanilla block placed in a spare state that the pack tells the client to draw differently —
so the server treats it as a block, it costs no entity, and vanilla mechanics apply to it.

```yaml
java:
  mode: native
  carrier: NOTE_BLOCK               # or TRIPWIRE for non-solid decorative content
```

Assignments are persisted in `plugins/Kalo/block-states.json` and never reused. Note Block
gives **799 usable states**, Tripwire adds 63 and Scaffolding adds 31 — **893** native
blocks and furniture in total, filled in that order.

**Virtual mode is what you reach for when those run out.** It swaps the borrowed state for
an invisible Barrier anchor plus a persistent `ItemDisplay` holding the Kalo key in its
entity PDC, which removes the state ceiling entirely:

```yaml
java:
  mode: virtual
```

It removes the **state-count** ceiling, not every trade-off. A server pays for one
persistent display entity per placed block — storage, tracking bandwidth and client
rendering — and entity-backed content does not inherit redstone, piston, fluid or other
native block behaviour. Either way the item model and block model are generated normally,
so the same YAML drives inventory, placement and the Java resource pack.

A sensible pack at scale mixes the two: mechanically meaningful blocks stay `native`,
bulk decorative content goes `virtual`. Existing native worlds can be moved one key at a
time — a key switched to virtual keeps its old state in the generated pack as a legacy
read path, so already-placed blocks do not change appearance.

Armor needs two textures, and they are different things: the `model:` sprite is the icon
in the hotbar, while `equipment:` is the sheet painted onto the player model. Leave
`equipment:` out and the piece is named after itself; set `equipment: {enabled: false}`
to keep the base material's vanilla armor texture.

The same `equipment:` sheet drives **both platforms**. Java paints it onto the player
through an equipment asset; Bedrock attaches a model and hides the vanilla layer beneath.
Two mechanisms with nothing in common, one line of config — which is the whole reason the
definition layer describes intent rather than either platform's output.

### Sounds and glyphs

```yaml
cave_wind:
  type: sound
  category: ambient
  subtitle: "subtitles.mypack.cave_wind"
  sounds:
    - "ambient/cave_wind"        # assets/sounds/ambient/cave_wind.ogg

coin:
  type: glyph
  texture: "font/coin"
  character: "U+E000"            # or a literal character, or a decimal codepoint
  ascent: 8
  height: 9
```

A glyph binds an image to a character, so writing that character draws the image — icons
in chat, item names and menus without a client mod. Use the **Private Use Area**
(`U+E000` and up): those codepoints have no meaning of their own, so nothing in ordinary
text can collide with them. Kalo warns if you pick one outside it, and if two glyphs claim
the same character.

Glyphs are **appended** to the font rather than replacing it. Overwriting
`minecraft:default` outright would drop the providers the game uses for ordinary text and
leave a server where nothing but the icons is legible.

### Recipes

```yaml
ruby_sword_recipe:
  type: recipe
  result: ruby_sword          # or "4x ruby_dust", or "otherpack:thing"
  pattern:
    - " R "
    - " R "
    - " S "
  ingredients:
    R: mypack:ruby            # Kalo content
    S: minecraft:stick        # vanilla
```

Leave `pattern` out for a shapeless recipe. **The namespace decides** whether an
ingredient is vanilla or Kalo content — a pack is free to define `mypack:diamond`, and it
must not silently resolve to the vanilla one, so an unqualified name means "in this pack".

Kalo ingredients match on the id stamped into the item rather than on the whole stack, so
a player who renamed one on an anvil can still craft with it.

Non-crafting stations use `station:` instead of a pattern:

```yaml
ruby_smelting:
  type: recipe
  station: furnace          # furnace | blast_furnace | smoker | campfire
  input: mypack:ruby_ore
  result: mypack:ruby
  experience: 0.7
  cooking_time: 200         # ticks, default 200

ruby_cut:
  type: recipe
  station: stonecutter
  input: mypack:ruby_block
  result: 4x mypack:ruby

ruby_upgrade:
  type: recipe
  station: smithing
  base: minecraft:netherite_sword
  addition: mypack:ruby
  result: mypack:ruby_sword
```

Check what was imported with `/kalo migrate-world` — it reports allocated states in loaded chunks without modifying the world.

### Model sources

```yaml
model:
  sprite: "item/ruby_sword"        # flat sprite, model generated for you
model:
  vanilla: "minecraft:apple"       # reuse a vanilla item's appearance
model:
  custom: "item/ruby_sword"        # a model you authored, shipped in assets/
  textures:
    layer0: "item/ruby_sword"
```

## Commands

| Command | Permission |
|---|---|
| `/kalo reload` | `kalo.command.reload` |
| `/kalo give <player> <item>` | `kalo.command.give` |
| `/kalo import <plugin>` | `kalo.command.import` |
| `/kalo import file <path>` | `kalo.command.import` |
| `/kalo doctor` | `kalo.command.doctor` |
| `/kalo migrate-world` | `kalo.command.migrate` |
| `/kalo gui open <player> <namespace:gui>` | `kalo.command.gui` |
| `/kalo export kalopack <pack>` | `kalo.command.export` |
| `/kalo inspect-pack <filename>` | `kalo.command.inspect-pack` |
| `/kalo learn-held` | `kalo.command.learn-held` |
| `/kalo discover-packs` | `kalo.command.discover-packs` |

## Mohist / DeadZone compatibility (experimental)

A separate Java-17-bytecode Bukkit 1.20.1 compatibility module is located
in mohist/ and builds Kalo-Mohist-<version>.jar. It is suitable for a Java 21
runtime, such as the current DeadZone server, without changing its Java version.
It is a separate jar from the Paper/Folia `Kalo-<version>.jar`: install only the
one that matches your server.

It discovers Java resource packs and mod asset jars, catalogs Minecraft
namespace-based models/textures/animation metadata and Forge registry IDs,
observes legacy CustomModelData on vanilla carrier items, and exports
experimental 2D plus limited single-sheet static 3D Bedrock assets and
Geyser legacy mappings. A versioned JSON inventory and handoff allows
additional bridge or mod adapters without hardcoding TaCZ. It does not port the native
Kalo content engine or bridge Forge/TaCZ gameplay. See docs/MOHIST_1201.md.

## External Java resource packs (experimental)

Kalo can now observe an existing server ItemStack's Java item_model component
and convert a matching plain model from an authored Java resource pack to a
Bedrock Geyser v2 mapping. This is in addition to, not a replacement for,
Kalo's own YAML item/block engine.

1. Set external-content.enabled: true in plugins/Kalo/config.yml.
   Leave base-pack empty or set it to "auto" and keep
   external-content.auto-discover-packs: true (default). Kalo scans local
   plugin-data directories for real Java Resource Pack ZIPs. If exactly one
   validated candidate exists, it merges the pack automatically. No manual
   ZIP lookup, external downloads or system-wide file scans are required.
2. Set external-content.auto-learn: true to observe actual server-visible
   items in inventories and GUIs automatically; or run /kalo learn-held while
   holding a custom Java item. Observations go to external-items.yml or
   legacy-items.yml.
3. Restart the server/Geyser after new item observations: Geyser's custom-item
   palette is frozen after initialization.

If several different ZIP candidates exist, Kalo does not guess which is in
use or merge incompatible packs. Run /kalo discover-packs for an exact
read-only list and set base-pack to the intended ZIP if needed. An explicitly
configured base-pack always wins and works as before. Files named as backups,
Kalo's own generated.zip, symbolic links, malformed packs and oversized ZIPs
are excluded. Discovery never modifies another plugin's files.

Supported (experimental): plain, conditional (broken/damaged/custom-model-data
flags/component/fishing-rod), range-dispatch (count/damage/custom-model-data/
bundle-fullness), and select (custom-model-data strings, charge type, trim
material, dimension) item models, including the existing static cuboid 3D
converter and plain 2D sprites. CustomModelData-only legacy items can also be
observed and mapped using the base pack's legacy item model overrides;
observations are saved to plugins/Kalo/legacy-items.yml.

Animated textures, composite selectors, complex nested geometry transforms,
external block mappings, skulls, waypoint icons, client-only packs and
mod-specific protocols are not automatically converted. Missing or
colliding assets are reported and skipped. The opt-in feature remains pre-alpha
and requires Bedrock-client verification. See docs/HYBRID_CONVERTER.md.

## Portable KaloPack export

`/kalo export kalopack <pack>` writes an actual, deterministic ZIP archive in
`plugins/Kalo/exports/<pack>.zip`. It contains `pack.yml`, configs and assets;
exports run asynchronously and never overwrite a previous export. Only
lowercase pack names are accepted.

Oraxen, ItemsAdder and Nexo export adapters remain partial/lossy. They are
not available as complete server commands; review API conversion reports.

## Asset validation

After generating, Kalo follows every texture and model reference in the pack and reports
the ones that go nowhere:

```
The generated pack has 1 broken reference(s) — these will render as missing textures:
  assets/testpack/models/item/ruby_sword.json references texture
  'testpack:item/ruby_sword_typo' (expected assets/testpack/textures/item/ruby_sword_typo.png)
```

A mistyped path used to produce no error anywhere — the pack built, the server started, and
the first sign of trouble was a player looking at a magenta cube. It reports rather than
refuses: a pack that is 95% right still loads, with the other 5% named.

## Building on an existing pack

Most servers already ship a pack — a font, a HUD, retextured vanilla. Kalo used to replace
it, forcing a choice between custom content and everything already built.

```yaml
# plugins/Kalo/config.yml
base-pack: "base.zip"    # relative to plugins/Kalo/, or absolute
```

Kalo's generated files win a collision, because they are the half that has to agree with
what the server sends clients — an item definition that disagrees with the `item_model`
component renders as missing texture. Language files and block states merge **entry by
entry** instead, since both packs' contents belong there: your translations survive, and a
base pack cannot take over a note block state Kalo allocated to a custom block.

## Serving the pack

Generating a pack is only half the job — without somewhere to fetch it from, the file sits
in the data folder and no player sees the content. Kalo can serve it itself:

```yaml
# plugins/Kalo/config.yml
pack-host:
  enabled: true
  port: 8163
  public-address: "play.example.com"   # what players actually connect to
  required: false                       # true kicks players who decline
```

Off by default deliberately: it opens a port, and the right public address is something
only you know — a wrong value hands out a URL nobody can reach.

The URL carries a token that rotates whenever the pack is regenerated. Minecraft caches a
pack by URL, so reusing one after a content change would strand every player on the old
pack with nothing to indicate anything was wrong. The SHA-1 is sent with it, which is what
lets an *unchanged* pack come from cache — the reason `ZipPackWriter` is deterministic.

This is the piece Kalo Cloud would later replace with a managed CDN. Self-hosting stays
free and fully functional.

## Add-ons

A third-party plugin can add its own content type — Kalo's own five are registered the
same way, through the same registry:

```java
@EventHandler
public void onRegistryInitialize(RegistryInitializeEvent event) {
    event.getRegistries().types().register(MyType.KEY, new MyType());
    event.getRegistries().features().register(MyFeature.KEY, new MyFeature.Factory());
}
```

Use the default event priority. Kalo reads content packs at `HIGHEST`, which runs last, so
a type registered at normal priority is in place before any pack is parsed.

A `ContentType` parses its own YAML, owns its registry, and contributes its own resource
pack assets — see `docs/IR_DESIGN.md` for the rule its definitions have to follow.

## PlaceholderAPI

Registered automatically when PlaceholderAPI is installed; nothing to configure, and
nothing happens on servers without it.

| Placeholder | Gives |
|---|---|
| `%kalo_held_id%` | the Kalo id of the held item, empty if it is not Kalo content |
| `%kalo_held_name%` | its display name as plain text |
| `%kalo_is_held_<key>%` | `true` / `false` |
| `%kalo_count_<key>%` | how many are in the player's inventory |
| `%kalo_items%`, `%kalo_blocks%` | how many are registered |

## Architecture

```
packs/*/configs/*.yml
        │
        ▼
  ItemDefinition            platform-neutral (no Bukkit, no Geyser)
        │
   ┌────┴────┐
   ▼         ▼
JavaCompiler  BedrockCompiler
   │             │
   ▼             ▼
resourcepack   .mcpack + Geyser mappings
+ ItemStack
```

The definition layer describes *intent*; each platform compiler owns every
platform-specific decision. `Material` appears only in `JavaOptions`, never in the
definition itself. See [`docs/IR_DESIGN.md`](docs/IR_DESIGN.md) for why this is the
load-bearing decision of the whole project.

Kalo writes its own resource packs rather than depending on a third-party pack library —
pack compilation is the product, and being blocked on someone else's release schedule
every Minecraft version is not an option. See [`docs/PHASE0_AUDIT.md`](docs/PHASE0_AUDIT.md) §2.4.

Deliberately **not** in v0.1: HUD, custom mobs, a scripting language, web editor,
marketplace. The basics have to be solid first.

Kalo Cloud, when it exists, sells *operations* — hosting, CDN, build workers — never
features. The Community Edition is standalone forever.

## Development

Requires **Java 21** for Paper 1.21.4, **Java 25** for 26.2 (supports **1.21.4+ → 26.2** with one jar — `pack_format` auto-selects 46 for 1.21.4, 88 for 26.2). The Gradle toolchain provisions the needed JDK automatically.

```bash
./gradlew build          # build + test
./gradlew runServer      # test Paper server
./gradlew runFolia       # test Folia server
```

Output: `build/libs/Kalo-<version>.jar`

### Modules

- **`api`** — public API: content model, definitions, registries, features, pack model
- **`core`** — implementation: managers, compilers, pack writer, commands, Geyser bridge
- **`nexo-compat`** — embedded Nexo item API and lifecycle event (shaded into Kalo)
- **`mohist`** — separate Mohist 1.20.1 compatibility plugin, compiled to Java 17 (`Kalo-Mohist-<version>.jar`, not part of the main jar)

## Migrating from another plugin

| From | Items | Blocks | Furniture | Recipes |
|---|---|---|---|---|
| **Oraxen** | ✅ | ✅ | ✅ | ✅ |
| **ItemsAdder** | ✅ | ✅ | ✅ | ✅ |
| **Neko** | ✅ | — | — | — |
| **CraftEngine** | ✅ | ✅ | — | — |

```
/kalo import Oraxen
/kalo import ItemsAdder
```

Kalo autocompletes installed plugins that contain a recognised content file. The command
scans the selected plugin's data folder, detects ItemsAdder/Oraxen/CraftEngine/Neko
files, creates `plugins/Kalo/packs/<plugin>/`, writes the converted configs into its
`configs/` folder, and prints the migration report. Copy the source textures/models into
that pack's `assets/` folder, then run `/kalo reload`.

`/kalo impor <plugin>` is accepted as a short alias too.

For a plugin that is not installed, or a single file you want to review first, use the
explicit path form:

```
/kalo import file plugins/Oraxen/items/weapons.yml
```

The format is detected, not asked for, and detection is **scored** rather than
first-match — these formats overlap (several are plain YAML maps
of content keys) so the most confident reader wins. A file nothing recognises is refused
rather than guessed at, because plausible nonsense is worse than a clear no.

The result is written as `<file>.kalo.yml` next to the source, never overwriting.

An add-on can support a format Kalo does not ship with:
`Importers.register(new MyVendorImporter())`.

What matters more than what converts is what does not. Both plugins drive their own
behaviour systems — Oraxen's `Mechanics`, ItemsAdder's `behaviours` — which Kalo expresses
through features instead. Those are **listed as needing hand-porting rather than mapped to
something plausible**, because a mechanic quietly dropped is something a server owner
learns about from their players. Unrecognised keys are reported by name for the same
reason, and non-item sections say how many entries they held so an empty result is not
mistaken for having nothing to do.

Blocks come across too — Oraxen expresses them as items carrying the `noteblock` mechanic,
ItemsAdder keeps them in a `blocks:` section — but **blocks already placed in a world are
not migrated**. All three plugins store a placed custom block as a note block in some
state and each decides independently which state means what, so existing blocks will read
as the wrong block until they are replaced. The importer says this every time it converts
one, because it is the most expensive thing to discover after going live.

Furniture converts too, but it is a **downgrade in capability, not a format change**. Both
plugins build furniture from entities, which buys rotation, custom hitboxes, seats and
multi-block models. Kalo's furniture is a single static block. The name and shape come
across; none of that behaviour does, and the importer names each lost property
individually — a chair losing its seat and a lamp losing its hitbox need different
follow-up work.

Both importers are written against the documented formats rather than validated against a
corpus of real packs, so treat a first import as a draft to review.

## Bedrock setup

Bedrock output is built **only when Geyser is running on this server**. A Java-only server
gets no `.mcpack` and no mapping file, because it has no use for them — at a thousand
items that is thousands of files written for nobody. Override with `bedrock: always` in
the config when Geyser runs as a separate process Kalo cannot see, or `never` to skip it
outright.

**If Geyser runs as a plugin on the same server — the usual setup — there is nothing to
install and nothing to copy.** Kalo registers its blocks with Geyser directly through
Geyser's own API:

```
[Kalo] Registering Kalo items, blocks and resource pack with Geyser directly — no extension needed
[Kalo] Registered and mapped 2 block(s) with Geyser natively; 1 virtual block(s) render as entities instead
[Kalo] Registered 8 item(s) with Geyser natively
[Kalo] Registered generated.mcpack with Geyser
```

Items, blocks **and `generated.mcpack` itself** are handed to Geyser through its own API,
so there is no pack to copy either. That is the whole setup, and it is the configuration a
Bedrock player has actually been through.

Reading from the live registry rather than a file is the point: there is nothing in
between to go stale, so regenerating content cannot leave Bedrock on an old copy.

Geyser reports its own tally on the next lines, and it should match. If Kalo says it
registered blocks and Geyser does not count them, the two disagree and nothing will render
— that is worth reading rather than scrolling past.

### Geyser running standalone

A separate process cannot be reached from inside the server, so it reads the same
decisions out of files instead. **There is no Kalo artifact to install inside Geyser** —
these are Geyser's own `custom_mappings` files, which it reads natively:

1. Copy `plugins/Kalo/geyser/kalo-items.json` and `kalo-blocks.json` into Geyser's
   `custom_mappings/` folder.
2. Copy `plugins/Kalo/generated.mcpack` into Geyser's `packs/` folder.

Repeat both whenever content changes. Items and blocks are two files because Geyser
versions the two formats separately (`format_version` 2 and 1).

Every copy step is a chance to serve stale content, and nothing in a separate process can
tell you when it happened. If you can run Geyser as a plugin on the server, do that
instead — then there is nothing to copy at all.

## Roadmap

Kalo is pre-alpha. This is the honest split between what has been run and what has only
been written. The second and third tables are the ones worth reading before you install it.

### Verified on a running server

| | Where |
|---|---|
| Items, blocks, furniture, armor | Java: Paper 26.2 + Folia |
| All recipe stations | crafting, furnace, blast, smoker, campfire, stonecutting, smithing |
| Sounds and glyphs | |
| Virtual blocks | persistent index, chunk load/unload, explosion handling |
| `/kalo migrate-world` | dry-run |
| Resource pack generation | deterministic zip, item-definition format |
| **Bedrock, as a player sees it** | A Bedrock player on a live Geyser 2.11.2 + Floodgate server confirmed custom item icons, native blocks placed and mined, and worn armor rendering |

Getting that last row took five release candidates. The registration never ran at all;
blocks were named inconsistently between the two paths; armor pointed at a geometry
Bedrock does not define; block items fell back to note blocks; native blocks could not be
mined by anyone. **Every one of those was green in CI**, and two were held in place by the
tests themselves. Treat the rest of this page accordingly.

### Implemented, never actually run

| | What is missing |
|---|---|
| Standalone-Geyser path | The mapping files generate on a real server and match Geyser's documented format, but nobody has copied them into a separate Geyser process and watched it work |
| The 1.21.4 end of the version range | One jar spans 1.21.4 → 26.2. It has been run on 26.2 and 1.21.11; the bottom of the range is untested |
| Oraxen / ItemsAdder import | Written against documented formats, never run against a real pack. Treat any import as a draft to review |

### Known not to work

| | |
|---|---|
| **Virtual blocks on Bedrock** | A Bedrock player sees nothing where one is placed, and this is structural rather than a bug: a virtual block is an `ItemDisplay` entity, which Geyser does not put on a Bedrock client, and it overrides no Java block state so it cannot be mapped either. Native blocks are unaffected. **On a server with Bedrock players, the 893 native states are the real ceiling** — see [docs/VIRTUAL_BLOCKS.md](docs/VIRTUAL_BLOCKS.md) |

### Not built

| | |
|---|---|
| Verified `pack_format` for 1.21.5 – 1.21.10 | 1.21.4 (46), 1.21.11 (75) and 26.2 (88) are read out of real client jars. The versions between get the nearest number in their family plus a console warning saying it is a guess. Read `pack_version.resource_major` from that version's client jar and add it to `PackFormats` |
| Bedrock geometry for custom **item** models | Only sprite items reach Bedrock; an item with a hand-authored model is skipped and counted in the generation warning. Blocks and furniture are fine — `BedrockGeometry` converts their custom models already |
| Real server-side block registration | Would still need a borrowed visual state on vanilla clients — see the `BlockCarrier` javadoc |

## License

MIT. Kalo is derived from [Neko](https://github.com/bindglam/Neko) by Woobeen Jeon, whose
copyright notice is retained in [LICENSE](LICENSE) as that license requires.

Some code is not MIT: `BedrockHeldItemPoseSolver` and the whole `rspm-bedrock` module are derived from
[ResourcePackManager](https://github.com/MagmaGuy/ResourcePackManager)'s converter
and are **LGPL-3.0-only**. Its terms, and what they mean when you modify or redistribute Kalo, are in
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md); the license texts are in [LICENSES/](LICENSES/).

---

<!-- CYTECH_STAR_HISTORY:START -->

## Star History

<a href="https://github.com/CyoriaSMP-Team/kalo/stargazers">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="https://raw.githubusercontent.com/CyoriaSMP-Team/kalo/refs/heads/main/assets/star-history-dark.svg" />
    <source media="(prefers-color-scheme: light)" srcset="https://raw.githubusercontent.com/CyoriaSMP-Team/kalo/refs/heads/main/assets/star-history-light.svg" />
    <img alt="Star history for CyoriaSMP-Team/kalo" src="https://raw.githubusercontent.com/CyoriaSMP-Team/kalo/refs/heads/main/assets/star-history-light.svg" width="1100" />
  </picture>
</a>

<sub>Updated automatically from GitHub's dated stargazers. Only currently starred accounts are included.</sub>

<!-- CYTECH_STAR_HISTORY:END -->

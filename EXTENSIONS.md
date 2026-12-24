# Extending TerraVita 0.3.0

**English** · [Русский](EXTENSIONS.ru.md) · [Setting reference](CONFIG.md) · [Schema](examples/terravita.schema.json) · [Java API](src/main/java/dev/terravita/api)

A server operator can tune a world with commands or JSON. A datapack can introduce species and read environmental values into functions. A NeoForge add-on can query plants, participate in growth and register integrations. All three work on the same server simulation.

Use Minecraft Java 1.21.1, JDK 21, NeoForge 21.1.248+ and Dynamic Waters 15. Install the full TerraVita 0.3.0 mod on both sides. Keep its compile-only artifacts out of `mods/`. Back up existing worlds before changing ecological rules.

## Quick start

1. In a source checkout run `./gradlew build addonKit`. Install `build/libs/terravita-0.3.0.jar`. The SDK in `build/distributions/` also includes ready-to-use samples in `samples/`.
2. Copy `build/examples/river-garden-0.3.0.zip` to `<world>/datapacks/`. Open the world or run `/reload`. Check `/datapack list`. If necessary run `/datapack enable "file/river-garden-0.3.0.zip"`.
3. Look for `grove:pink_birch` and `grove:meadow_daisy` in `/terravita species`. Shift + right-click open ground with pink petals or an oxeye daisy. The birch can grow on calcite near water. Give it daylight and space.
4. Try `/terravita checkplant grove:pink_birch X Y Z` on a second soil block. Use `/terravita plant grove:pink_birch X Y Z` to plant there. Substitute block coordinates for `X Y Z`. The commands below require permission level 2 in the Overworld.

## Tuning a server

Start with [terravita.json](examples/terravita.json). Copy the [schema](examples/terravita.schema.json) alongside it for editor suggestions or remove its optional `$schema` line. A minimal working file follows.

```json
{
  "format": 1,
  "settings": {
    "trees.growthRate": 1.25,
    "bees.flowersPerBee": 8,
    "rivers.erosion": false
  },
  "species": {
    "terravita:oak": { "maxCrown": 9, "seedChance": 0.8 }
  }
}
```

| Command | Effect |
| --- | --- |
| `/terravita config` | Current revision, registered counts, contributing sources and last reload error |
| `/terravita config get trees.growthRate` | Effective value, type and range. Use Tab for available keys |
| `/terravita config set trees.growthRate 1.5` | Save a world override and apply it immediately |
| `/terravita config unset trees.growthRate` | Remove the command override and reveal the value from earlier layers |
| `/terravita config check` | Validate a fresh candidate without applying or writing it |
| `/terravita config reload` | Reread files and profiles from the currently loaded resource manager |
| `/terravita config export` | Write `<world>/serverconfig/terravita-export.json`. Move the file before exporting again |
| `/reload` | Reload changed datapacks and tags, then reapply profiles |

The export contains all settings, available species and explicit item, biome and soil overrides. To reuse it, review the file and copy it to a profile location with the same content mods installed. Keep the underlying datapacks for tags, assets and other resources. A full export pins values that a small patch would inherit.

### Layer order

Later fields override earlier fields. Species, soils and biomes merge by id and property. Lists replace the whole previous list. Each reload starts at built-in defaults.

1. Add-on profiles from `RegisterProfilesEvent`, ordered by resource id.
2. `config/terravita.json` in the game or server directory.
3. Datapack files under `data/<namespace>/terravita/profiles/`, including subdirectories. Distinct resources apply in increasing `priority` from −10000 to 10000, then by full resource name. Default priority is zero. For the same resource path Minecraft selects the winning pack.
4. `<world>/serverconfig/terravita.json`.
5. `<world>/serverconfig/terravita-overrides.json`, managed by `set` and `unset`. These commands validate the complete candidate before replacing this file atomically. They preserve hand-written files.

Every profile requires `"format": 1`. An optional `"requires": ["nomansland"]` skips the whole profile when a listed mod is missing. Put optional content in its own file. Separate dependent resources by priority so definitions precede references. In one file species are processed before item bindings.

Unknown fields, duplicate JSON keys, invalid types, unsupported blocks, inverted ranges and conflicting natural tree identities reject the candidate. On a failed live reload TerraVita retains its previous revision. On an invalid first load it uses built-in defaults and logs the error. Vanilla tags and other mods follow their own reloads. A profile is limited to 262,144 characters, eight nesting levels and a combined catalog of 512 species including built-ins. An export exceeding the single-file limit is refused.

## Creating a species

See the [complete River Garden profile](examples/river-garden/data/grove/terravita/profiles/river_garden.json). Give each new species a stable id under your own namespace. Use a built-in `terravita:...` template such as `terravita:birch` or `terravita:sedge`. It supplies default traits and the growth algorithm. Other profiles can patch that id without repeating the template. Use lowercase ids and enum values.

| Fields | Meaning |
| --- | --- |
| `stem`, `foliage` | Registered blocks for a new species. Use an axis-bearing trunk and a leaves block for trees, or a non-crop bush for herbs. Omitted blocks come from the template |
| `enabled`, `pioneer`, `natural` | New establishments, spontaneous colonisation and recognition of existing trees. The last two default to false for custom species |
| `biomes`, `excludeBiomes`, `substrates` | Lists of exact ids or tags such as `#minecraft:dirt`. A match in an exclusion wins. Empty inclusions allow all. Selectors apply at establishment |
| `minMoisture`, `minNutrients`, `minLight` | Water and nutrient thresholds 0.001–1, sky light 0–15 |
| `minTemperature`, `maxTemperature`, `minPh`, `maxPh`, `resistance` | Tolerance in model °C, pH and resistance 0–1. Template-specific restrictions still apply |
| `growthRate`, `maturityDays`, `lifespanDays` | Growth multiplier, maturity and nominal lifespan. Maturity must precede natural death |
| `size`, `height`, `minCrown`, `maxCrown`, `branching` | Tree block budget and height multipliers, target diameter limits in blocks and branching multiplier. Birth limits persist on existing trees |
| `evergreen`, `nectar`, `flowering` | Winter canopy, bee food and list of `spring`, `summer`, `autumn`, `winter`. An empty list disables flowering. Colonies have no winter flower income |
| `dispersal`, `seedChance` | `stream`, `wind`, `animal` or `local`, plus a probability 0–1 per reproductive opportunity |

A tree uses its template's living seedling block, with an oak fallback. Datapacks reuse registered assets. A content mod must supply any new block types and models. For natural trees the pair of trunk and leaf blocks must identify a single enabled species. Try `/terravita adopt X Y Z` at the lowest log of an existing tree. This runs one survey even when automatic surveys are disabled. Ownership, building and protection checks still apply. A profile change does not rescan every previously surveyed chunk.

Removing a profile preserves stored plant ids, blocks and seed lots. Missing species report `available=false` and skip normal growth. Restore the same id and template to resume. Keep block ids stable in existing worlds. When removing a pack, remove any dependent overrides too. Disabling a species blocks new plantings while existing plants continue to age.

### Soils, climates and items

- `soils` maps block ids to `drainage`, `nutrients`, `organicMatter` in 0–1 and `ph` in 3.5–8.7. These are baselines. Existing soil cells retain stored reserves. Farmland remains available to crop integrations and reserved from forest planting.
- `biomes` maps explicit biome ids to `temperatureOffset` in −50…50 °C and `moistureOffset` in −1…1. The offsets affect the habitat model before Java providers run. Precipitation and season rendering stay under the weather system.
- `items` maps registered item ids to species ids for Shift + right-click planting. The inspection stick and TerraVita items are reserved. Vanilla block survival checks still apply.

### Datapack tags

Tags live in `data/terravita/tags/<registry>/<name>.json`. See [working examples](examples/river-garden/data/terravita/tags). Use `"replace": false` to extend a tag. Exclusions take precedence.

| Registry | Tag names | Effect |
| --- | --- | --- |
| `block` | `nectar_sources`, `no_nectar` | Include or exclude wild surface flowers in colony food accounting. Managed plants use species rules. Vanilla bee pathfinding uses its own flower tags |
| `entity_type` | `grazers`, `fruit_eaters`, `no_grazing` | Extend or restrict grazing for Animal entities. Fruit eaters use animal-dispersed plants. Bees, the sanctuary mode and mob griefing rules keep their own safeguards |
| `block` | `snow_coverable` | Permit eligible ground cover to be stored under snow. Crops and saplings remain excluded |
| `worldgen/biome` | `natural_snow` | Leave selected biomes on natural snowfall timing with Serene Seasons |

## Functions and command blocks

Use `/terravita read <metric> X Y Z`. The short key `soil.quality` is equivalent to `terravita:soil.quality`. Third-party meters use a namespace. Commands in a function omit the leading slash. Create the objective once, then run the second line for each sample.

```mcfunction
scoreboard objectives add ecology dummy
execute store result score nutrients ecology store success score valid ecology run terravita read soil.nutrients 5 245 5
execute if score valid ecology matches 1 if score nutrients ecology matches ..299 run terravita amend 5 245 5 0 0.01 0
```

River Garden includes a [sample function](examples/river-garden/data/grove/function/sample_soil.mcfunction). Run `/execute positioned 5 245 5 run function grove:sample_soil` at your soil coordinates, then `/data get storage grove:measurements soil`. Every call replaces the previous reading.

The scoreboard example adds a small amount of nutrient below 30%. A successful zero reading sets `valid` to 1. Missing data sets it to 0. Each entry below includes the prefix. Divide by 1,000 where indicated.

| Target | Metrics | Scale |
| --- | --- | --- |
| Soil | `soil.quality`, `soil.moisture`, `soil.nutrients`, `soil.organic`, `soil.drainage`, `soil.ph` | ×1000 |
| Soil | `soil.flooded`, `habitat.light` | 0/1, sky light |
| Soil | `habitat.temperature`, `habitat.groundwater`, `habitat.density`, `habitat.canopy`, `habitat.succession` | ×1000 for °C, blocks and fractions |
| Plant or owned part | `plant.age`, `plant.stress`, `plant.burning`, `plant.pollinated`, `plant.lifespan` | Ticks, except lifespan in days |
| Plant or owned part | `plant.flowering`, `plant.covered`, `plant.disease`, `plant.beetles` | First two 0/1, last two ×1000 |
| Tree or owned part | `tree.logs`, `tree.leaves`, `tree.limit`, `tree.crown`, `tree.height` | Blocks. Crown and height are targets |
| Loaded position | `bees.total`, `bees.flying`, `bees.inside`, `bees.nests` | Counts within 48 blocks. Nests count managed nests |
| Managed nest | `nest.food`, `nest.strength` | Food ×1000, worker count |
| Seed lot or water | `seeds.count`, `river.speed` | Seed count, mean speed ×1000 |
| Loaded position | `calendar.day`, `calendar.season` | Day and season. Spring 1, summer 2, autumn 3, winter 4 |

Operators and functions can request changes through the same protected paths as add-ons. Use ordinary decimal values for changes.

```mcfunction
terravita amend X Y Z water nutrients organic [ph succession depth]
terravita pollinate X Y Z
terravita health X Y Z disease beetles
terravita feed X Y Z food
terravita release grove:pink_birch X Y Z
terravita trace X Y Z
```

Replace the placeholders. Include all three optional deltas together. Health uses signed deltas from −1 to 1. Feeding requires a positive amount and a managed nest. Pollination needs a flowering plant. The release command marks 16 seeds on open water. Trace from the same origin.

## Java add-ons

Use the standalone SDK or build from the source checkout. Its wrapper uses JDK 21.

```sh
./gradlew build addonKit
./gradlew -p examples/orchard-care build
```

Inside an extracted SDK, only the second command is needed. The [example build](examples/orchard-care/build.gradle) resolves `dev.terravita:terravita-api:0.3.0` as `compileOnly`. In a checkout, `./gradlew publishApiPublicationToAddonRepository` writes `build/repository/`. In the SDK use `repository/`. You can also copy the API JAR into your own project's `libs/` and use the following Gradle dependency.

```groovy
dependencies {
    compileOnly files('libs/terravita-0.3.0-api.jar')
}
```

Declare the [runtime dependency](examples/orchard-care/resources/META-INF/neoforge.mods.toml) on `terravita` with version range `[0.3.0,)`. The full mod supplies the classes. Keep optional integrations in a separate class loaded only when the required mod is present. The public contract is the `dev.terravita.api` package. Both `TerraVitaApi.VERSION` and `SoilApi.VERSION` are 1. Existing 0.2.2 soil consumers retain their method signatures.

```java
var site = SoilApi.habitat(level, soil).orElse(null);
if (site != null && !site.soil().flooded() && site.soil().quality() >= 0.4f) {
    boolean paid = SoilApi.amend(level, soil, -0.015f, -0.008f, 0f).isPresent();
    if (paid) growCrop();
}
```

Call from the server thread with the active Overworld. World queries return immutable snapshots. Missing results can mean unsupported terrain, an unloaded chunk, a border, the wrong dimension or the wrong thread. No chunk tickets are added. Save ids and positions and read again when needed. Monitor the revision returned by `configuration(level)` to invalidate caches. Invalid numeric arguments throw `IllegalArgumentException`. Rejected edits return false or an empty result.

| Area | Methods |
| --- | --- |
| [SoilApi](src/main/java/dev/terravita/api/SoilApi.java) | `cell`, `sample`, `habitat`, `amend`, `amendHabitat` |
| [TerraVitaApi](src/main/java/dev/terravita/api/TerraVitaApi.java) | `configuration`, `species`, `speciesFor`, `calendar`, `status`, `metrics`, `measure` |
| Plants | `plantAt` resolves a leaf or log to its root. `parts` lists owned blocks and dormant sites. `nearby` returns live, uncovered plants nearest first within 0–64 blocks |
| Chunks | `chunk` gives root-indexed plants, seed lots, colonies, deadwood, leaf litter, sediment, covered plants, ice and protection state |
| Bees and water | `bees`, `forage`, `colonyAt`, `seedsAt`, `releases`, `flow`. Flow shares a limited sample budget. The world journal keeps 128 marked releases |
| Actions | `mayEdit`, `checkPlanting`, `plant`, `adoptTree`, `release` (1–128), `pollinate`, `changeHealth`, `feedColony` |

A soil cell spans 4×4 positions at one Y. `amendHabitat` accepts water, nutrients, organic matter, pH, succession and water table depth deltas in that order. Bounds are ±1 for fractions, ±14 for pH and ±64 for depth. Positive depth lowers groundwater. The result clamps pH to 3.5–8.7 and depth to 0–64. Insufficient reserves, draining flooded soil or a veto at any of the 16 positions rejects the whole change. Check your own player's permissions. `mayEdit` checks one position. Actual operations repeat their own checks. Pausing the simulation blocks plant, colony and seed edits through TerraVitaApi. Explicit SoilApi transactions remain available to farms.

## Integrations

Register listeners on `NeoForge.EVENT_BUS`. See [Orchard Care](examples/orchard-care/java/OrchardCare.java) for a profile, a growth multiplier and `orchardcare:water_deficit`. See the [test consumer](verification/consumer/ExtensionProbe.java) for negative cases. Use test helpers only in disposable worlds.

| Event | When to use it |
| --- | --- |
| `RegisterProfilesEvent` | Supply format-1 JSON defaults on each load and validation. Keep callbacks deterministic and side-effect free |
| `RegisterIntegrationsEvent` | Register microclimate providers, land protection and meters once per server start, before levels open |
| `RulesChangedEvent` | A revision was committed. Levels may still be opening on the first event |
| `HabitatEditEvent` | Veto one target block and operation |
| `PlantingEvent` | Veto a species by site and cause before it joins. Cancelling adoption leaves existing blocks in place |
| `GrowthEvent` | Cancel this tree growth opportunity or set the energy multiplier in 0–16 |
| `SoilChangedEvent` | Compare before and after a committed soil amendment. Passive ageing is silent |
| `CalendarEvent` | Observe day and phase changes. A time jump sends the destination |
| `EcologyEvent` | Observe [completed actions](src/main/java/dev/terravita/api/EcologyEvent.java) including germination, tree loss, pollination, grazing, erosion and leaf fall |

Callbacks run synchronously. Read snapshots, adjust a mutable event or cancel it, and defer new world writes to a later tick. API writes during callbacks are rejected. Climate providers receive the previous conditions in resource id order. A recursive climate read uses the baseline. A failed climate provider or meter is disabled for this server session.

A claim adapter registers the protection mod's real id and must check every operation. Detected `ftbchunks`, `openpartiesandclaims`, `flan`, `cadmus` or `yet_another_claim_mod` without an adapter, or a provider exception during a protection check, locks automatic edits. Inspect `/terravita status` for `claimsLock`. The SDK supplies the interface. Each claim system needs an implementation that understands its rules.

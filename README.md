# TerraVita

**English** · [Русский](README.ru.md)

TerraVita simulates forest ecosystems in **Minecraft Java 1.21.1**. Plant a willow on a riverbank and you may find its seedlings downstream. As the tree grows, its canopy shades the ground. Each autumn, fallen leaves return nutrients to the soil.

[**Download 0.2.2 Beta**](https://github.com/DmitryKlo/TerraVita/releases/download/v0.2.2/terravita-0.2.2.jar) · [Release notes and checksums](https://github.com/DmitryKlo/TerraVita/releases/tag/v0.2.2) · [Soil API](#soil-api)

## Extend TerraVita 0.3.0

The `main` branch adds [server profiles, datapacks and a Java API](EXTENSIONS.md). Build this version with `./gradlew build addonKit` and install `build/libs/terravita-0.3.0.jar`. The published 0.2.2 Beta linked above predates these features.

- Change [70 settings](CONFIG.md) in the running world. For example, `/terravita config set bees.flowersPerBee 8` changes the food requirement. Use `/terravita config unset bees.flowersPerBee` to clear the override.
- Create trees, herbs, soils and biome profiles with the [River Garden datapack](examples/river-garden) and [JSON Schema](examples/terravita.schema.json). Functions can send readings directly to a scoreboard.
- Build an add-on using the [Orchard Care example](examples/orchard-care) and the [public API](src/main/java/dev/terravita/api). The SDK ZIP in `build/distributions/` includes a local Maven repository, sources and offline Javadoc.

## Installation

You need **Java 21**, **NeoForge 21.1.248+** for Minecraft 1.21.1 and **[Dynamic Waters 15](https://modrinth.com/mod/dynamic-waters-realistic-flowing-rivers/version/15.0.0-neoforge%2B1.21.1)**.

1. **Back up your world.** TerraVita runs in the Overworld of every save, including existing worlds.
2. Put `terravita-0.2.2.jar` from the beta or `terravita-0.3.0.jar` from a source build alongside Dynamic Waters in your `mods` folder. Keep only one version of TerraVita installed. The separate `-api.jar` is for developers.
3. For multiplayer, install the same versions on the server and every client. The server runs the simulation.

| Optional mods tested with this beta | What they add |
| --- | --- |
| Serene Seasons 10.1.0.3 with GlitchCore 2.1.0.2 | A shared calendar for growth, foliage, snowfall and thaw |
| No Man’s Land 1.6.5 | Seven tree species, including cedar and two maples, plus grasses, clover and wetland plants |
| Good Ending 1.1.1 | Cypress trees |

## Grow your first tree

1. In Creative mode, open **TerraVita · Living Forest** and plant a **Living Oak Sapling** on open ground. You can also hold a regular oak sapling and **Shift + right-click** the top of a soil block.
2. Hold a stick in your main hand and **Shift + right-click** the top of a log or soil block to inspect it. Try `/terravita soil` under the canopy and again in a clearing.
3. In a test world with cheats enabled, run `/terravita speed max` to watch the seasons at **256×**. The date appears above the hotbar. Run `/terravita speed normal` to return to **1×**. Your speed setting persists between sessions.

## What changes in the world

- **Forests.** Naturally generated trees and living saplings compete for light, water and space. Each species has its own branching pattern. Trees can age, fall and leave stumps and logs for fungi to decompose.
- **Seasons.** TerraVita follows Serene Seasons when installed and uses its own 96-day year otherwise. Deciduous trees shed their leaves before winter. With Serene Seasons, snow covers grass and evergreen branches. During the thaw, grass can reappear and meltwater from live leaves enriches the soil below.
- **Rivers.** Dynamic Waters currents carry seeds and sediment. Fast water can erode an exposed bank, while slower stretches can build up shallows.
- **Wildlife.** Bees compete for flowers and swarm when food is plentiful. Animals can carry seeds and fertilize the ground. Bark beetles and lightning fires can open gaps in a mature forest.

## Commands

Anyone can use these commands in the Overworld. Some messages and the seasonal display are in Russian in this beta.

| Command | What you can check |
| --- | --- |
| `/terravita soil` | Soil quality beneath your feet |
| `/terravita forest` | Trees, wood, foliage and leaf litter within 48 blocks |
| `/terravita bees` | Nearby bees and nests, plus colony losses during the session |
| `/terravita season` | Current season, date and simulation speed |
| `/terravita species` | Species available with your installed mods |

<details>
<summary>Operator commands and a river experiment</summary>

These commands require permission level 2. Replace `X Y Z` with block coordinates.

| Command | Action |
| --- | --- |
| `/terravita inspect X Y Z` | Inspect soil, a tree’s size and growth limits, or water depth and current |
| `/terravita plant willow X Y Z` | Plant a willow on the selected soil block |
| `/terravita speed` | Show the current speed and recent activity |
| `/terravita speed 32` | Set a multiplier from 1 to 256 |
| `/terravita monitor false` | Hide the overlay and particles at the current speed. Use `true` to restore them |
| `/terravita pause true` | Pause automatic updates until `false` or a restart |
| `/terravita protect X Y Z true` | Protect the entire chunk from simulation and Soil API edits. Use `false` to remove protection |
| `/terravita status` | Check the simulation queue, river activity and server timing |

**Follow a seed downstream.** Find a surface water block just upstream of a fork. Run `/terravita release willow X Y Z` to release 16 marked seeds. Run `/terravita trace X Y Z` with the same starting coordinates as the current carries them away. The report counts seeds on the water, waiting, settled on a bank, sprouted or lost. These counts should add up to 16 for a single release.

</details>

<details>
<summary>Existing worlds and land protection</summary>

TerraVita gradually identifies natural trees in loaded chunks. It checks nearby buildings and player-placed blocks, but it can miss older structures. Use `/terravita protect X Y Z true` for each chunk you want to preserve. Returning to normal speed keeps any changes already made. Restore a backup to undo them.

The 0.2.2 beta suspends automatic changes when it detects FTB Chunks, Open Parties and Claims, Flan, Cadmus or Yet Another Claim Mod. Operators can check for `claimsLock=true` in `/terravita status`. Version 0.3.0 lets compatibility mods register [protection adapters](EXTENSIONS.md#integrations).

</details>

## Soil API

Farming mods can read moisture, nutrients, organic matter, pH and soil quality through [`SoilApi.sample`](src/main/java/dev/terravita/api/SoilApi.java). Use `SoilApi.habitat` for local temperature, light, groundwater depth and vegetation, or `SoilApi.amend` to change soil reserves.

For 0.3.0 use `build/libs/terravita-0.3.0-api.jar`. For the beta, add [`terravita-0.2.2-api.jar`](https://github.com/DmitryKlo/TerraVita/releases/download/v0.2.2/terravita-0.2.2-api.jar) as a `compileOnly` dependency. The full mod provides these classes at runtime. Call the API on the server thread with the position of the soil block. An empty result means the sample is unavailable.

## Build from source

Run the Gradle wrapper with JDK 21. On Windows, use `gradlew.bat`.

```sh
./gradlew build
```

The game, API, sources and Javadoc JARs appear in `build/libs/`. Run `./gradlew addonKit` to package the standalone SDK. The sample mod and datapack are in `build/examples/`. To build the separate test helpers in `build/verification/`, run `./gradlew checksJar consumerJar meterJar launchJar`.

**Further reading in Russian** · [Soil API examples](SOIL_API.md) · [Bee population experiments](BEES.md) · [Beta test results](VERIFICATION.md)

# Extension contract tests

Use JDK 21 in `JAVA_HOME`, Python 3.12+ and an existing Linux NeoForge 21.1.248 server installation for Minecraft 1.21.1 with an accepted EULA. Supply Dynamic Waters 15 in its `mods` directory or pass `--waters /path/to/the.jar`. Run from the project root.

```sh
./gradlew build addonKit checksJar consumerJar meterJar launchJar
python3 verification/extensions/server_test.py /path/to/neoforge-server
```

The portable [server test](server_test.py) creates a new directory in `build/`. It reuses the installation's libraries and copies its EULA file and the Dynamic Waters JAR. The game server binds to the loopback interface on a dynamic port. It creates a fresh world, saves on shutdown and leaves logs and the exported profile in the test directory. The input server and its saves remain untouched. This test uses English server log markers.

The first start uses the production TerraVita JAR, a separately compiled [consumer](../consumer/ExtensionProbe.java), [Orchard Care](../../examples/orchard-care) and [River Garden](../../examples/river-garden). It tests the following cases.

- Common, datapack and world precedence, optional mod requirements, typed command overrides and atomic file replacement.
- Scoreboard success versus a zero value, a datapack function, user-defined meters and field scaling.
- A custom tree and herb, recognition of a trunk and leaf pair, soil and biome rules, protected cells, microclimate and reentrancy.
- A cancelled growth phase and subsequent growth at 256×, leaf ownership, health, pollination and marked seeds.
- Live pack removal and restoration, profile export, reload and a byte-for-byte second export.
- Each malformed profile in [invalid.txt](invalid.txt) is a separate input. Rejected values must leave the current settings and species usable.
- A deliberately thrown protection adapter error must lock further edits. Its stack trace in `integration.log` is expected.

The next four launches use the same save. They check normal recovery, a missing datapack, the restored datapack and a broken startup profile followed by live recovery. Success produces five `PASS` lines. For the wider ecology and calendar tests, see [the test report](../../VERIFICATION.md).

Gradle `check` runs `verifyProfiles` and `verifyApi` without a game server. It verifies setting names, defaults and bounds, exercises the strict JSON reader, compiles both add-ons, compares public classes to the game JAR and checks test class exclusion. To test the published dependency in isolation, unpack the SDK and run `./gradlew -p examples/orchard-care build` inside it.

"""Exercise the production mod, sample datapack and independent NeoForge consumers.

Run from a checkout after building. The argument points to an existing NeoForge
server installation. The test never launches or writes that installation.
"""

from __future__ import annotations

import argparse
import json
import os
import shutil
import subprocess
import tempfile
import time
from collections.abc import Iterator
from contextlib import contextmanager
from pathlib import Path

PROJECT = Path(__file__).resolve().parents[2]
BUILD = PROJECT / "build"
VERSION = "0.3.0"
PACK = f"river-garden-{VERSION}.zip"
CONFIG = Path("test/serverconfig/terravita.json")
EXPORT = CONFIG.with_name("terravita-export.json")
OVERRIDES = CONFIG.with_name("terravita-overrides.json")


def profile(**fields: object) -> str:
    return json.dumps({"format": 1, **fields})


def prepare(installation: Path, waters: Path) -> Path:
    """Reuse the libraries and the server owner's existing EULA choice."""
    if "eula=true" not in (installation / "eula.txt").read_text().splitlines():
        raise ValueError("Provide a server with the EULA already accepted")
    directory = Path(tempfile.mkdtemp(prefix="extensions-", dir=BUILD))
    print(f"Test directory {directory}", flush=True)
    for subdir in ("mods", "config", "test/serverconfig", "test/datapacks"):
        (directory / subdir).mkdir(parents=True)
    (directory / "libraries").symlink_to(installation / "libraries", target_is_directory=True)
    shutil.copyfile(installation / "eula.txt", directory / "eula.txt")
    (directory / "server.properties").write_text(
        "level-name=test\nlevel-seed=875415\nserver-ip=127.0.0.1\nserver-port=0\n"
        "simulation-distance=4\nview-distance=5\nspawn-protection=0\n"
    )
    for jar in (
        waters,
        BUILD / f"libs/terravita-{VERSION}.jar",
        BUILD / f"examples/orchardcare-{VERSION}.jar",
        BUILD / f"verification/soilconsumer-{VERSION}.jar",
    ):
        shutil.copyfile(jar, directory / "mods" / jar.name)
    shutil.copyfile(BUILD / "examples" / PACK, directory / "test/datapacks" / PACK)
    # Higher priority wins even if its resource sorts first. The optional file
    # refers to a missing block and must be skipped as a whole.
    layers = directory / "test/datapacks/layers"
    profiles = layers / "data/fixture/terravita/profiles"
    profiles.mkdir(parents=True)
    (layers / "pack.mcmeta").write_text(json.dumps({"pack": {"pack_format": 48, "description": "Test"}}))
    (profiles / "a.json").write_text(profile(priority=2, settings={"bees.rainEffort": 0.25}))
    (profiles / "z.json").write_text(profile(priority=-2, settings={"bees.rainEffort": 0.6}))
    (profiles / "optional.json").write_text(profile(requires=["tv_missing_fixture"], soils={"missing:soil": {}}))
    (directory / "config/terravita.json").write_text(profile(settings={
        "trees.adoptNatural": False, "plants.pioneers": False,
        "litter.nutrients": 0.001, "bees.flowersPerBee": 5,
    }))
    (directory / CONFIG).write_text(profile(settings={"bees.flowersPerBee": 9}))
    return directory


class Console:
    def __init__(self, process: subprocess.Popen[str], path: Path):
        self.process = process
        self.path = path

    def log(self) -> str:
        return self.path.read_text(encoding="utf-8", errors="replace")

    def send(self, command: str) -> None:
        assert self.process.stdin is not None
        self.process.stdin.write(command + "\n")
        self.process.stdin.flush()

    def wait(self, marker: str, start: int, timeout: int) -> str:
        end = time.monotonic() + timeout
        while self.process.poll() is None and time.monotonic() < end:
            log = self.log()[start:]
            if any(s in log for s in ("EXT_FAIL", "Encountered an unexpected exception",
                                       "Failed to load function grove:", "Failed to start the minecraft server")):
                break
            if marker in log:
                return log
            time.sleep(0.1)
        raise RuntimeError(f"Missing {marker} in {self.path}\n{self.log()[-1500:]}")

    def query(self, command: str, expected: str, timeout: int = 25) -> str:
        start = len(self.log())
        self.send(command)
        return self.wait(expected, start, timeout)

    def probe(self, stage: str) -> None:
        self.query("extensioncheck " + stage, "EXT_PASS " + stage)


@contextmanager
def server(directory: Path, name: str, args: Path) -> Iterator[Console]:
    log = directory / f"{name}.log"
    java = Path(os.environ["JAVA_HOME"]) / "bin/java"
    command = [str(java), "-XX:ActiveProcessorCount=5", "-Xms512M", "-Xmx4G", f"@{args}", "nogui"]
    with log.open("w", encoding="utf-8") as out, subprocess.Popen(
        command, cwd=directory, stdin=subprocess.PIPE, text=True,
        stdout=out, stderr=subprocess.STDOUT,
    ) as process:
        console = Console(process, log)
        try:
            console.wait('For help, type "help"', 0, 180)
            console.send("forceload add -48 -48 63 63")
            console.send("gamerule randomTickSpeed 0\ngamerule doDaylightCycle false")
            console.send("time set noon\nweather clear")
            # The tree survey also reads the neighbouring chunks.
            time.sleep(10)
            yield console
        finally:
            if process.poll() is None:
                console.send("stop")
                try:
                    process.wait(timeout=120)
                except subprocess.TimeoutExpired:
                    process.kill()
                    process.wait()
                    raise
        if process.returncode != 0 or "All dimensions are saved" not in console.log():
            raise RuntimeError(f"Server did not save cleanly. See {log}")
    print(f"PASS {name}", flush=True)


def commands(c: Console, directory: Path) -> None:
    c.query("terravita config get bees.rainEffort", "bees.rainEffort=0.25")
    original = (directory / CONFIG).read_bytes()
    c.query("terravita config set bees.flowersPerBee 14", "bees.flowersPerBee=14")
    committed = (directory / OVERRIDES).read_bytes()
    for bad in ("bees.flowersPerBee 1.5", "trees.growthRate -2", "rivers.erosion 0",
                "bees.storage 12", "trees.stepTicks true", "trees.stepTicks NaN"):
        c.query("terravita config set " + bad, "Rules rejected")
        assert (directory / OVERRIDES).read_bytes() == committed
    c.query("reload", "Rules applied:")
    c.query("terravita config get bees.flowersPerBee", "bees.flowersPerBee=14")
    c.query("terravita config unset bees.flowersPerBee", "bees.flowersPerBee=9")
    assert (directory / CONFIG).read_bytes() == original
    c.send("scoreboard objectives add ecology dummy")
    c.send("setblock -10 245 10 minecraft:dirt")
    for metric, y, result, success in (("soil.nutrients", 245, 630, 1),
                                       ("soil.flooded", 245, 0, 1),
                                       ("soil.quality", 290, None, 0)):
        c.send("execute store result score measured ecology store success score valid ecology run "
               f"terravita read {metric} -10 {y} 10")
        c.query("scoreboard players get valid ecology", f"valid has {success} [ecology]")
        if result is not None:
            c.query("scoreboard players get measured ecology", f"measured has {result} [ecology]")
    c.query("terravita amend -10 245 10 0.01 0.01 0", "edit applied")
    c.query("terravita read soil.nutrients -10 245 10", "soil.nutrients=640")
    c.query("terravita amend -10 245 10 -1 0 0", "edit rejected")
    c.query("terravita read soil.ph 500000 245 0", "reading unavailable")


def integration(c: Console, directory: Path) -> None:
    c.send("fillbiome -8 240 -8 28 256 24 minecraft:forest")
    c.probe("setup")
    c.send("execute positioned 4 245 4 run function grove:sample_soil")
    c.query("data get storage grove:measurements soil.ph", "7000")
    c.query("data get storage grove:measurements soil.valid", "1b")
    c.send("execute positioned 4 290 4 run function grove:sample_soil")
    c.query("data get storage grove:measurements soil.valid", "0b")
    c.query("terravita read orchardcare:water_deficit 4 245 4", "orchardcare:water_deficit=")
    c.query("terravita read soilconsumer:recursive 4 245 4", "soilconsumer:recursive=42")
    c.send("terravita speed max")
    c.query("tick sprint 400", "Sprint completed", 60)
    c.probe("unblock")
    c.query("tick sprint 1400", "Sprint completed", 90)
    c.send("terravita speed normal")
    c.probe("grown")
    c.send("terravita protect 4 246 4 true")
    c.probe("protected")
    c.send("terravita protect 4 246 4 false")
    c.query(f'datapack disable "file/{PACK}"', "Rules applied:")
    c.probe("missing")
    c.query(f'datapack enable "file/{PACK}"', "Rules applied:")
    c.probe("restored")

    config = directory / CONFIG
    original = profile(settings={"trees.rootingTicks": 123}, species={
        "grove:pink_birch": {"minLight": 10}, "grove:meadow_daisy": {"enabled": False},
    })
    config.write_text(original)
    c.query("reload", "Rules applied:")
    c.probe("tuned")
    c.query("terravita config export", "Saved serverconfig")
    c.query("terravita config export", "Move the existing")
    export = directory / EXPORT
    saved = export.rename(directory / "saved-export.json")
    config.write_bytes(saved.read_bytes())
    c.query("terravita config reload", "Rules applied:")
    c.probe("tuned")
    c.probe("restored")
    c.query("terravita config export", "Saved serverconfig")
    assert export.read_bytes() == saved.read_bytes(), "Export changed after import"
    for invalid in (Path(__file__).with_name("invalid.txt")).read_text().splitlines():
        config.write_text(invalid)
        c.query("terravita config reload", "Rules rejected")
        c.probe("tuned")
    config.write_text(original)
    c.query("terravita config check", "Validated ")
    c.query("terravita config reload", "Rules applied:")
    c.probe("tuned")
    c.probe("restored")
    c.probe("adapter_failure")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("server", type=Path, help="NeoForge server with libraries and eula.txt")
    parser.add_argument("--waters", type=Path, help="Dynamic Waters 15 game JAR")
    parser.add_argument("--neo", default="21.1.248")
    options = parser.parse_args()
    base = options.server.resolve()
    waters = options.waters or base / "mods/dynamicwaters-15.0.0-neoforge+1.21.1.jar"
    args = Path("libraries/net/neoforged/neoforge") / options.neo / "unix_args.txt"
    if not (base / args).is_file() or not waters.is_file():
        parser.error("Expected an installed Linux NeoForge server and the Dynamic Waters JAR")
    if not __debug__:
        parser.error("Run without -O so that all checks are active")
    directory = prepare(base, waters.resolve())
    with server(directory, "integration", args) as c:
        commands(c, directory)
        integration(c, directory)
    with server(directory, "resume", args) as c:
        c.probe("restored")
    pack = directory / "test/datapacks" / PACK
    pack.rename(directory / PACK)
    (directory / CONFIG).rename(directory / "world-profile.json")
    with server(directory, "without-pack", args) as c:
        c.probe("missing")
    (directory / PACK).rename(pack)
    (directory / "world-profile.json").rename(directory / CONFIG)
    with server(directory, "restore", args) as c:
        c.probe("restored")
        c.probe("tuned")
    config = directory / CONFIG
    original = config.read_bytes()
    config.write_text(profile(settings={"trees.rootingTicks": -1}))
    with server(directory, "invalid-start", args) as c:
        c.query("terravita config", "revision=0")
        c.query("terravita config get trees.rootingTicks", "trees.rootingTicks=60")
        c.probe("missing")
        config.write_bytes(original)
        c.query("terravita config reload", "Rules applied:")
        c.probe("restored")
        c.probe("tuned")


if __name__ == "__main__":
    main()

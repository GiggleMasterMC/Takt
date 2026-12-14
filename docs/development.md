# Develop Takt

Parent: [Documentation index](README.md)

## Contents

- [Develop Takt](#develop-takt)
  - [Contents](#contents)
  - [Run the project checks](#run-the-project-checks)
  - [Run GameTests](#run-gametests)
  - [Run a local server smoke test](#run-a-local-server-smoke-test)

## Run the project checks

Start with a Git checkout, JDK 25 and Python 3.11 or newer. The Gradle wrapper and Fabric Loom fetch the build dependencies. CI runs the same check on Linux and Windows

```sh
python scripts/check.py
```

The script checks file encoding, final newlines, Git whitespace and local links. It also checks that you can get to every Markdown page from the root README. Gradle builds both JARs and runs Spotless. Takt uses the Android variant of Google Java Style with four spaces

```sh
./gradlew spotlessApply
```

Use `./gradlew.bat` in PowerShell or Command Prompt. You'll get `build/libs/takt-<version>.jar` and `build/libs/takt-test-probe.jar`

## Run GameTests

Run the server GameTests on their own when you're working on a patch. They're also part of `build`

```sh
./gradlew runGameTest
```

Use GameTests to check that the patch preserves behavior. For speed or memory claims, run the same workload with and without the patch and record what changes

## Run a local server smoke test

Set up a throwaway Minecraft 26.3 Fabric server on `127.0.0.1` with `server-port=0` and a compatible Carpet JAR. Put both Takt JARs in its `mods` folder. The script expects the server launcher to be named `fabric-server-launcher.jar`

```sh
python src/test/server_smoke.py /path/to/test-server --registration
python src/test/server_smoke.py /path/to/test-server --staggered
```

`--registration` checks feature loading without Spark. To test Spark too, install Spark and its Fabric API dependencies in the fixture and pass `--with-spark`

To check Vanilla saves, set `mixin.autosave=false`. Run registration with `--without-autosave` and the save test with `--vanilla-periodic` in place of `--staggered`

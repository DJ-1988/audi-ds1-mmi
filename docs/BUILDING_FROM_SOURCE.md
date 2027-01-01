# Building From Source &amp; QA Verification

This repository builds cleanly **out of the box with zero OEM files** using Eclipse Temurin JDK 8 on Windows.

---

## 1. Prerequisites

- **Windows PowerShell 5.1+**
- **Eclipse Temurin JDK 8** (required to emit Java 1.4 `major version: 48` bytecode for IBM J9 2.3):
  - Download: https://adoptium.net/temurin/releases/?version=8
  - Set `JAVA_HOME` to your JDK 8 folder (or pass `-JdkBin "C:\path\to\jdk8\bin"` to `build.ps1`).
- *(Optional, for QA Gate 3 string diff)* Python 3.
- *(Optional, for QA Gate 4 &amp; Gate 5)* WSL with `/bin/sh` (`dash`/`ash`).

---

## 2. Clean Build &amp; Full Self-Test Suite

From the repository root:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File mmi-java\build.ps1
```

What `build.ps1` does:
1. Compiles compile-only stubs in `mmi-java/hwg-stubs/` (never packaged into `ds1-gauges.jar`).
2. Compiles `mmi-java/com/**` and `mmi-java/de/**` with `-source 1.4 -target 1.4`.
3. Runs `javap -v` across **every** compiled `.class` file to verify `major version: 48` and reject non-CDC 1.1 APIs (`StringBuilder`, `String.split`, `String.format`, `System.nanoTime`, `Runtime.maxMemory`, `FileOutputStream(File, boolean)`, etc.).
4. Generates procedural installer screens, menu icons, web app icons, metallic dial plates, shift-light plates, and bottom-bar icons via `GenerateInstallerScreens.java`.
5. Packages `mmi-java/build/ds1-gauges.jar` (and `a8d4-ds1-core.jar`).
6. Runs the complete Java unit test suite (`A8D4SelfTest`) and HWG UI/bridge test suite (`HwgBridgeSelfTest`).
7. Stages pure-LF **`dist/SD1/`** (installer + encoded `copie_scr.sh` + rebuilt `payload/manifest.txt`) and **`dist/SD2/`** (rescue rollback card).

---

## 3. Running Clean QA Gates

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File mmi-java\tools\RunCleanQa.ps1
```

- **Gate 1:** Verifies zero forbidden third-party brand names or leaked Audi widget classes in sources, scripts, SD1/SD2, and JAR bytecode.
- **Gate 2:** Verifies every JAR class is Java 1.4 (`v48`) with zero leaked compile-time stubs.
- **Gate 3:** Verifies `copie_scr.sh` encode/decode round-trip on SD1 &amp; SD2 (and diffs `strings_*.data` index `126` only when user-supplied stock files are present).
- **Gate 4:** Verifies pure LF (`0x0A`), zero bashisms, QNX `ksh88` no-`case`-in-`$(...)` safety, POSIX `sh -n` syntax via WSL, and valid installer PNGs (SD2 `step2.png` distinct from SD1 `step2.png`).
- **Gate 5:** End-to-end WSL mock-car QNX install, upgrade, idempotency, corrupt-card abort, wrong-HW/wrong-FW block, watchdog suspension, and SD2 rollback tests (`wsl-qnx-qa.sh`) when user-supplied `mmi-java/tools/k0942-stock/lsd.sh` is present.

---

## 4. Optional User-Supplied OEM Files (Never Committed)

See:
- [`mmi-java/tools/k0942-stock/README.md`](../mmi-java/tools/k0942-stock/README.md) — `strings_en_US.data`, `strings_es_US.data`, `strings_fr_CA.data` (patches main-menu label `"Audi connect"` → `"DS1 Gauges"`), and `lsd.sh` (Gate 5 WSL mock-car suite).
- [`mmi-java/tools/bin/README.md`](../mmi-java/tools/bin/README.md) — `showScreen` (optional QNX framebuffer splash display during SD1/SD2 execution).

Pass `-RequireOemFiles` to `build.ps1` if you want release builds to fail loudly when any optional file is missing.

---

## 5. Repository Architecture

```text
├── mmi-java/
│   ├── com/a8d4/ds1/         # DS1 WebSocket protocol, state machine, config, logger, dyno/drag, CarGpsMonitor, wheel calibrator
│   ├── com/a8d4/mmi/         # Runtime hook, key distributor, UI app state, 800x480 HWG renderer
│   ├── com/a8d4/net/         # ExternalGpsClient (USB serial + Wi-Fi :10110), SdLogHttpServer (:8080)
│   ├── com/a8d4/ui/          # Controller & touchpad helpers
│   ├── de/audi/tghu/dsitrace/# Clean-room bootclasspath TraceConfigurator entry point
│   ├── hwg-stubs/            # Compile-only interoperability stubs (NEVER packaged)
│   ├── test/                 # A8D4SelfTest + HwgBridgeSelfTest
│   └── tools/                # EncodeCopieScr, GenerateInstallerScreens, PatchStringsData, PosixCksum, QA scripts
├── scripts/clean/            # QNX 6.3.2 ksh88 installer, wrapper, watchdog, Green Menu .esd, SD2 rescue
├── hardware/gps-enclosures/  # Parametric Build123d scripts, STEPs, STLs, and wiring diagrams
└── docs/                     # Guides & documentation images
```

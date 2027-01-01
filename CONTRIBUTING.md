# Contributing Guide

Thank you for helping improve this community project! Before opening a pull request or issue, please read these strict technical and legal rules.

## 1. Strict Licensing & Copyright Rules

- All contributions must be compatible with the **PolyForm Noncommercial License 1.0.0** ([`LICENSE`](./LICENSE)).
- **NEVER commit OEM or third-party proprietary files**, including:
  - Audi / Harman MMI binaries (`showScreen`, `lsd.sh`, `ifs-root`, `efs-system`, `strings_*.data`, splash PNGs)
  - Dyno Spectrum DS1 firmware, `.bin`/`.ben` tunes, `.xdf` definitions, or `.har` web captures
  - Real vehicle VINs, personal paths, or unredacted personal logs
- Any new UI icons, dial plates, or splash screens must be original or procedurally generated in Java2D.

## 2. Java 1.4 / IBM J9 2.3 (CDC 1.1) Runtime Rules

The Audi MMI 3G+ runs **IBM J9 2.3 (CDC 1.1)** on SH-4A QNX 6.3.2 with a tight **~13 MB Java heap**. Every class under `mmi-java/com/` and `mmi-java/de/` MUST strictly follow:

- Compile cleanly with JDK 8 flags `-source 1.4 -target 1.4` (`major version: 48`).
- **No Java 5+ syntax:** no generics, no enhanced `for` loops, no autoboxing, no enums, no varargs, no annotations.
- **No non-CDC 1.1 APIs:** `build.ps1` automatically rejects `StringBuilder`, `String.format`, `String.split`, `String.replaceAll`, `String.replaceFirst`, `String.matches`, `System.nanoTime()`, `Runtime.maxMemory()`, `Runtime.availableProcessors()`, `InetAddress.getByAddress`, and `new FileOutputStream(File, boolean)`. Use `StringBuffer` and manual parsing instead.
- **Hot-path allocation discipline:** Telemetry decoding, NMEA parsing, graph sampling, and gauge rendering run continuously while driving — reuse scratch buffers and avoid per-frame allocations.

## 3. QNX 6.3.2 Shell Script Rules (`scripts/clean/`)

- **Pure LF (`\n`) line endings only** (never CRLF `\r\n`).
- **Strict POSIX / `ksh88` syntax** — zero bashisms (`[[`, `local`, `grep -E`, `printf`, `pipefail` are blocked by QA Gate 4).
- Always keep installers **fail-closed** and **non-destructive** (verify checksums before writing, never touch unrelated files or `/dev/serusb1..4`, never break the 2-Strike Safe-Start Watchdog).

## 4. Required Verification Before Submitting a PR

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File mmi-java\build.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File mmi-java\tools\RunCleanQa.ps1
```

Confirm:
1. All compiled classes pass Java 1.4 (`major version: 48`) + CDC 1.1 bytecode audit.
2. `A8D4SelfTest` and `HwgBridgeSelfTest` both pass 100%.
3. `RunCleanQa.ps1` passes all available gates (add your own extracted `k0942-stock/lsd.sh` and `strings_*.data` locally if changing installer/watchdog scripts).
4. Document new calibration writes strictly behind exact ECU box-code + software-revision allow-lists (`VER.obdInfo`) verified against real `.xdf` addresses.

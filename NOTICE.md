# Legal Notices, Clean-Room Policy & Disclaimers

## 1. Noncommercial License Summary (Plain English)

This repository — including all source code, scripts, documentation, diagrams, and 3D-printable enclosure CAD/STL files — is licensed under the **PolyForm Noncommercial License 1.0.0** (full verbatim text in [`LICENSE`](./LICENSE)).

- **Allowed:** Download, build, modify, 3D print, and install for your own **personal, noncommercial** hobby, study, research, or testing use.
- **NOT Allowed (without separate written permission from the copyright holder):**
  - Selling pre-loaded SD cards or flash drives containing this software
  - Charging money for installation, setup, or "coding" services using this software
  - Bundling this software or the enclosure STLs with paid products, hardware kits, or tuning packages
  - Hosting or redistributing it for profit, paywalls, or paid memberships

If you paid money for this software on an auction site, marketplace, or forum, you were sold free community software without authorization.

---

## 2. Clean-Room Copyright & No-OEM-Files Policy

This repository contains **zero** copyrighted OEM firmware, binaries, images, string tables, or proprietary tuning files:

- **No Audi / Harman Becker firmware or binaries** (`ifs-root`, `efs-system`, `lsd.sh`, `strings_*.data`, `showScreen`, or MMI splash screens).
- **No Dyno Spectrum DS1 firmware, `.bin`/`.ben` tune files, or `.xdf` definition files.**
- **Compile-only stubs (`mmi-java/hwg-stubs/`):** Minimal Java interface/signature stubs required solely for clean-room bytecode compilation against the MMI 3G+ Java runtime. These stubs contain no OEM implementation code and are **never packaged** into `ds1-gauges.jar` (enforced by QA Gate 2 in `RunCleanQa.ps1`).
- **Procedural UI assets:** Gauges, shift-light bars, icons, installer screens, and web portal shortcut icons are generated procedurally in Java2D by `GenerateInstallerScreens.java`.

Where optional stock files from a user's own vehicle firmware (`strings_*.data`, `lsd.sh`, or `showScreen`) can enhance packaging or testing, placeholder READMEs under `mmi-java/tools/k0942-stock/` and `mmi-java/tools/bin/` document how to supply them locally (and `.gitignore` keeps them out of commits).

---

## 3. Trademarks & Non-Affiliation

Audi, A8, S8, S6, S7, RS7, MMI, Audi connect, Audi Music Interface (AMI), and S-line are trademarks of AUDI AG. Harman Becker is a trademark of Harman International Industries. QNX is a trademark of BlackBerry Limited. Bosch is a trademark of Robert Bosch GmbH. Dyno Spectrum, DS1, and DS2 are trademarks of Dyno Spectrum LLC. u-blox, FTDI, Silicon Labs, SparkFun, Adafruit, Beitian, DIYmalls, DSD TECH, Seeed Studio, Pulse, and Navilock are trademarks of their respective owners.

All brand, model, and part references are used strictly for technical compatibility and hardware identification. This is an **independent community project** with no affiliation, sponsorship, or endorsement from any vehicle manufacturer, tuning company, or electronics vendor.

---

## 4. Automotive Safety, Warranty & Legal Disclaimer

**THE SOFTWARE AND HARDWARE DESIGNS ARE PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED.**

- Modifying an infotainment unit (`MMI 3G+`) or sending commands to an engine control unit (`ECU`) carries inherent risk of software malfunction, hardware damage, or voided warranties. Always maintain a tested **SD2 Rescue Rollback** card and verify prerequisites before installing.
- **Launch Control**, **Virtual Dyno**, **Drag Timer**, and **MAP Fail Overs** are intended for **closed-course / off-road / controlled testing use only**. Never operate menus, gauges, or testing workflows in a way that distracts from safe driving. Obey all local traffic and emissions laws.
- **Launch Control** uses ECU-specific RAM calibration writes strictly gated to `4H0906014L__0005` (ZF 8HP55A). Launching at high torque/boost increases stress on engine mounts, half-shafts, transmission clutches, and torque converter components; a tuned TCU is recommended for Quick/Instant Power Release presets.
- **External GPS hardware** and DIY 3D-printed enclosures are built and installed at your own risk. Always use high-temperature filament (**ASA or ABS**, not PLA) inside a vehicle cabin and verify that the unit powers down with the MMI sleep cycle.

---

## 5. External Prerequisites & Reference Links

- **Java 8 JDK (for compiling Java 1.4 bytecode):** Eclipse Temurin JDK 8 — https://adoptium.net/temurin/releases/?version=8
- **u-blox GNSS Configuration Utility (`M10` / `M9N`):** u-center 2 — https://www.u-blox.com/en/product/u-center
- **u-blox Legacy Configuration Utility (`M8`):** u-center v1 — https://www.u-blox.com/en/product/u-center
- **Dyno Spectrum DS1 Documentation:** https://dynospectrum.com/
- **PolyForm Noncommercial License 1.0.0:** https://polyformproject.org/licenses/noncommercial/1.0.0
- **Audi MMI 3G+ (`HN+R_US_AU_K0942_3` / `HN+R_EU_AU_K0942_4`) Firmware Information:** Verify your train under `CAR → Setup MMI → Version information`. Firmware updates are sourced separately through official Audi / authorized dealer channels.

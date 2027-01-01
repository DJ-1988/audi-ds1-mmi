<p align="center">
  <img src="docs/images/ds1_web_shortcut_icon.png" width="110" alt="A8 D4 DS1 MMI Gauges Icon" />
</p>

<h1 align="center">Audi D4 MMI 3G+ DS1 Gauges &amp; Performance Suite (V6.96)</h1>

<p align="center">
  Live engine gauges, sequential shift lights, rolling graphs, ECU-native Launch Control, Virtual Dyno, Drag Timer, automatic MAP Failover, Tune Manager, DTC diagnostics, and a built-in phone web portal — running directly on your factory Audi MMI 3G+ screen over your Dyno Spectrum DS1.
</p>

<p align="center">
  <strong>License:</strong> <a href="./LICENSE">PolyForm Noncommercial 1.0.0</a> (Personal Use Only — <strong>Not For Sale</strong>) &nbsp;|&nbsp;
  <strong>Platform:</strong> Audi MMI 3G+ (<code>HN+R_US_AU_K0942_3</code> &amp; <code>HN+R_EU_AU_K0942_4</code>) &nbsp;|&nbsp;
  <strong>Target Runtime:</strong> QNX 6.3.2 / IBM J9 2.3 (Java 1.4)
</p>

<p align="center">
  <a href="https://buymeacoffee.com/dj1988" target="_blank" rel="noopener noreferrer">
    <img src="https://cdn.buymeacoffee.com/buttons/v2/default-yellow.png" alt="Buy Me A Coffee" height="48" />
  </a><br />
  <sub><em>100% free community software &mdash; if DS1 Gauges added something fun to your Audi, consider buying me a coffee!</em></sub>
</p>

<p align="center">
  <img src="docs/images/mmi_hero_cabin.png" width="800" alt="Illustrative in-cabin Audi A8 D4 preview featuring a live V6.96 800x480 MMI UI render" /><br />
  <sub><em>Illustrative in-cabin preview featuring a live 800&times;480 MMI UI render (4-gauge layout + S-line Bevel sequential shift light).</em></sub>
</p>

> **Free Community Software — Not For Sale.** If you paid money for a pre-loaded SD card or paid installation of this project, you were sold free noncommercial software without authorization. See [`LICENSE`](./LICENSE) and [`NOTICE.md`](./NOTICE.md).
>
> **No OEM Files Included.** This repository contains zero Audi, Harman Becker, or Dyno Spectrum copyrighted binaries, firmware images, string tables, `.xdf` files, or `.bin` tunes. See [Building From Source](./docs/BUILDING_FROM_SOURCE.md) and [`NOTICE.md`](./NOTICE.md).

---

## Quick Navigation

- [Easy 5-Step Install (No Coding Needed!)](#easy-5-step-install-no-coding-needed)
- [What This Is &amp; Compatibility](#what-this-is--compatibility)
- [In-Car Controls &amp; Daily Use](#in-car-controls--daily-use)
  - [DS1 Firmware Updates &amp; Lockup Sensitivity](#ds1-firmware-updates--lockup-sensitivity)
- [Main Screens: Gauges &amp; Rolling Graph](#main-screens)
  - [Gauges Screen &amp; Shift Light](#gauges-screen)
  - [Adding Manual-Mode (`M`) Detection for Automatic Shift Lights](#adding-manual-mode-m-detection-for-automatic-shift-lights)
  - [Rolling Graph Screen](#rolling-graph-screen)
- [Tools Hub (All 7 Tools)](#tools-hub)
  - [1. Launch Control](#1-launch-control)
  - [2. Virtual Dyno](#2-virtual-dyno)
  - [3. Drag Timer](#3-drag-timer)
  - [4. DS1 MAP Fail Overs](#4-ds1-map-fail-overs)
  - [5. DS1 Tune Manager](#5-ds1-tune-manager)
  - [6. DTC Diagnostics](#6-dtc-diagnostics)
  - [7. MMI File Manager &amp; Phone Web Portal](#7-mmi-file-manager--phone-web-portal)
- [Settings Pages (All 5 Categories)](#settings-pages)
- [GPS Options &amp; DIY Hardware Build Guide (All Options + Part Numbers)](#gps-options--diy-hardware-build-guide)
- [Installation, Updates &amp; Recovery](#installation-updates--recovery)
- [Building From Source &amp; QA](#building-from-source--qa)
- [Companion Docs &amp; Links](#companion-docs--links)
- [Support the Project](#support-the-project)

---

## Easy 5-Step Install (No Coding Needed!)

**Never used GitHub before? No problem — you do NOT need to write or compile any code.**

1. **Download the ready-to-use `.zip` file:**
   - Open the latest **[Releases (`V6.96`)](https://github.com/DJ-1988/audi-ds1-mmi/releases/latest)** page (or click **Releases** on the right side of this GitHub page).
   - Click **`Audi-D4-DS1-MMI-V6.96-Cleanroom-SD-Cards.zip`** to download it to your computer.
2. **Unzip it:**
   - Right-click the downloaded `.zip` file → **Extract All...** → **Extract**.
   - Inside you'll see two folders: **`SD1-Installer`** and **`SD2-Rescue-Rollback`** (plus `START-HERE.txt`).
3. **Prepare two plain SD cards** (`<= 32 GB` recommended, formatted **FAT32**, little lock slider on the side pushed **UP / unlocked**):
   - **SD1 (Installer):** Open the `SD1-Installer` folder, select **everything inside it**, and copy those files directly onto the blank root of SD Card 1 — *NOT inside a subfolder!*
     ```text
     SD1:\copie_scr.sh        <-- RIGHT (files right at top level)
     SD1:\run.sh
     SD1:\lib\
     SD1:\payload\
     ```
     *(Wrong: `SD1:\SD1-Installer\copie_scr.sh` — the MMI won't see it inside a folder!)*
   - **SD2 (Glovebox Rescue Card):** Do the same with everything inside **`SD2-Rescue-Rollback`** onto SD Card 2, label it **"MMI Rescue"**, and keep it in your glovebox forever.
4. **Install in the car (takes ~1 minute):**
   - Make sure your MMI train is **`HN+R_US_AU_K0942_3`** (US) or **`HN+R_EU_AU_K0942_4`** (EU/RoW) (`CAR → Setup MMI → Version information`).
   - Keep your **DS1 firmware up to date** before daily use — see [DS1 Firmware Updates &amp; Lockup Sensitivity](#ds1-firmware-updates--lockup-sensitivity).
   - Start the engine (or attach a battery charger) and wait ~60 s for the MMI to finish booting.
   - Insert **SD1** into **SD Slot 1** and wait **~45 seconds** without pulling it out.
   - Do a **3-finger MMI reboot**: hold **`TONE` + `Center Knob` + `Top-Right Softkey`** together until the screen goes black, then let go.
5. **Swap to a blank SD card for logs &amp; open the app:**
   - Remove **SD1** and put a blank unlocked FAT32 SD card in Slot 1 for datalogs.
   - Press the **`INFO`** button (enabled by default), open the **`Audi connect`** menu slot on your MMI, or **hold `CAR` for 650 ms** on any screen if Audi connect isn't coded on an EU/RoW car — **DS1 Gauges** launches right up! *(The pre-built download contains zero copyrighted Audi files, so the main-menu label stays `"Audi connect"`. If you want it renamed to `"DS1 Gauges"` or want on-screen install banners, developers can run the optional [Building From Source](./docs/BUILDING_FROM_SOURCE.md) flow using files from their own car.)*

> **Enjoying DS1 Gauges?** This project is 100% free and will never be behind a paywall. If it saved you time or made your Audi more fun, you can **[Buy Me a Coffee](https://buymeacoffee.com/dj1988)** (no account required — card, Apple Pay, and Google Pay accepted).

---

## What This Is &amp; Compatibility

Instead of strapping a phone mount or extra dash screen to your Audi, **DS1 Gauges** runs natively on the factory 800×480 MMI 3G+ screen and talks straight to your **Dyno Spectrum DS1** over Wi-Fi. Everything stays reversible: you always keep a stock factory boot backup, automatic crash-recovery watchdog, and a glovebox rescue SD card.

### Vehicle &amp; Firmware Compatibility

| Platform | MMI Hardware / Firmware | Telemetry, Gauges, Dyno, Drag, Logs, DTC, Tune Mgr | ECU-Native Launch Control | Status |
| :--- | :--- | :--- | :--- | :--- |
| **2013–2015 US Audi A8 / S8 D4 (4.0T)** | MMI 3G+ `HN+R_US_AU_K0942_3` | Yes | **`4H0906014L__0005` only** (ZF 8HP55A) | **Tested &amp; Supported** |
| **EU / RoW Audi A8 / S8 D4 (4.0T)** | MMI 3G+ `HN+R_EU_AU_K0942_4` | Yes (switch units to KPH/BAR/&deg;C in Settings; Hold `CAR` if Audi connect uncoded) | **`4H0906014L__0005` only** (ZF 8HP55A) | **Firmware-Audited / Community Beta** |
| **Other D4 A8 / S8 ECU revisions** | MMI 3G+ `K0942_3` / `K0942_4` | Yes (auto-maps from DS1 stream) | Locked off until box code is XDF-verified | Untested |
| **2013–2015 US &amp; EU/RoW C7 S6 / S7 / RS7 (4.0T)** | MMI 3G+ `K0942_3` / `K0942_4` | Likely (shares `MU9411` base &amp; `HMISystemD4`; verify keypad &amp; `Gbx_*` channels) | Disabled (S6/S7 DL501 DSG uses different ECU strategy) | **Untested** |
| **Older US or EU MMI 3G+ (`P0566` / `K0715` / `K0814` / `K0900` / `K0770`)** | Must upgrade first | Blocked safely (`wrong_fw.png`) | Blocked | Upgrade to US `K0942_3` or EU/RoW `K0942_4` |
| **EU/RoW `P1001` or non-`_4` `HN+R_EU_AU_K0942_3`** | Not yet audited | Blocked safely (`wrong_fw.png`) | Blocked | Pending offline firmware audit |
| **Other regions (`HN+R_JP_*`, etc.)** | Different region train | Blocked safely (`wrong_hw.png`) | Blocked | Not supported |
| **A6 C6 (`HNav` 3G High) &amp; 2016–2018 C7.5 (`MIB2`)** | Different hardware &amp; OS | Not compatible | Not compatible | Not supported |

> **Works with ANY DS1 monitors CSV filename.** Whether you run stock `monitors.csv`, renamed `monitors_custom.csv`, or any custom filename in DS1's *Custom logging* setting, the MMI automatically reads whatever active channel list DS1 streams — no hardcoded RAM addresses needed for telemetry.

#### C7 (2013–2015 S6 / S7 / RS7) &amp; Other D4 ECU Box Codes — Disabled &amp; ECU-Specific Features

Pre-facelift **C7 S6 / S7 / RS7** cars running MMI 3G+ (`HN+R_US_AU_K0942_3` or `HN+R_EU_AU_K0942_4`) share the same `MU9411` base train and `HMISystemD4` assets, so core gauges, `Mini Top` / `Mini Bottom` shift lights, rolling graph, Virtual Dyno, Drag Timer, MAP Failovers, Tune Manager, DTC Diagnostics, and the Phone Web Portal are expected to auto-map cleanly from DS1. However, **real-car C7 testing has not been completed yet** (always keep the **SD2 Rescue** card in the glovebox), and the following ECU-specific features are currently **disabled or limited** on C7 and non-`4H0906014L__0005` D4 ECUs:

- **ECU-Native Launch Control (`Tools → Launch Control` &amp; interactive `Launch` gauge) — Disabled:** Strictly allow-listed to **`4H0906014L__0005`** (ZF 8HP55A) so the MMI never writes to unverified RAM offsets. C7 S6/S7 uses the **DL501 DSG** (different ECU launch control architecture), and C7 RS7 / S8 / other D4 revisions use different TriCore RAM calibration addresses.
- **Shift Light `Auto Manual Detection` (`Gbx_stGearLvr == 14`) — ECU-Specific:** Requires that box code's verified `Gbx_stGearLvr` RAM address in `monitors_custom.csv` (and DL501 DSG may report a different selector variable/value). **`Mini Top` and `Mini Bottom`** work out of the box without it.
- **Gearbox Oil Temp (`Gbx_tOilConv`) &amp; Optional Torque Limits (`Tra_trq*`) — Channel-Dependent:** Reads ZF 8HP `Gbx_tOilConv`; DL501 DSG cars may use a different transmission temp variable name (any missing channel degrades cleanly to `--` with zero errors).
- **Physical C7 Keypad Verification:** Corner softkeys and center-knob mappings have not yet been verified on a live C7 console.

> **Have a C7 (S6 / S7 / RS7) or another D4 A8 / S8 ECU box code?**
> If you open a **GitHub Issue** and can share your **ECU box code**, your DS1 **`monitors.csv`**, and your box code's **`.xdf`** definition *(please do not commit copyrighted `.xdf` or `.bin` files directly into pull requests)*, we can look into verifying your channels and calibration addresses — either enabling these features safely per box code in this build or putting together a **C7-specific revision**, whichever makes the most sense!
> *(Note: 2005–2011 Audi A6 **C6** runs older MMI 2G / 3G High `HNav` hardware without DS1 and is not compatible.)*

<details>
<summary><b>Technical Details &amp; Safety Architecture</b></summary>

- **Runtime:** Compiled with JDK 8 (`-source 1.4 -target 1.4`, classfile major `v48.0`), verified **CDC 1.1 / IBM J9 2.3** safe (zero `StringBuilder`, `String.split`, `System.nanoTime`, generics, or Java 5+ APIs). Designed for the MMI 3G+'s SH-4A QNX 6.3.2 CPU and tight ~13 MB Java heap.
- **No Stock System Overwrites:** Custom payload lives under `/mnt/mediadisk/ds1gauges/` with persistent config/state under `/mnt/efs-persist/ds1gauges/`. Only `/lsd/lsd.sh` is wrapped (after CRC-verified backup to `/lsd/lsd.sh.factory`, persist flash, and SD card).
- **2-Strike Safe-Start Watchdog:** Tracks boot health (`boot.marker` / `boot.fails` / `boot.ok`). Two consecutive failed boots automatically suspend the mod and boot 100% stock MMI.
- **Optional Shift Light M-Mode Gate:** `Auto Manual Detection` uses `Gbx_stGearLvr` (`0x0E = Manual M`), which requires adding `Gbx_stGearLvr` to your custom DS1 monitors file if not present in stock `monitors.csv`. `Mini Top` and `Mini Bottom` work with stock `monitors.csv`.
- **Hardware &amp; Automated Verification:** Real-car verified on US `K0942_3` hardware (`~1–2 ms` GPU fast-sprite redraws inside the `~13 MB` J9 heap, zero internal MMI flash writes); EU/RoW `HN+R_EU_AU_K0942_4` verified via 6-point offline firmware audit (`6,037/6,038` J9 classes, `1,020/1,020` `HMISystemD4` PNGs, all `14` language string tables, and `343/345` `ifs-root` binaries identical). Automated QA enforces `65/65` Java 1.4 (`v48.0`) + CDC 1.1 bytecode checks, `4,903` Java unit tests, `57` HWG bridge tests, and `14` WSL QNX mock-car install/watchdog/rollback safety tests.
- **Platform Details:** See [`docs/MONITORS_AND_ECU_NOTES.md`](./docs/MONITORS_AND_ECU_NOTES.md) for D4 vs C7 notes, DS1 channel alignment, and `4H0906014L__0005` details.

</details>

---

## In-Car Controls &amp; Daily Use

You use the factory Audi MMI controls you already know:

- **Open DS1 Gauges:** Press the physical **`INFO`** button from any screen to jump straight to the Gauges page (**`INFO Button Shortcut`**, enabled by default; toggleable in **Settings → Gauges &amp; UI** — safely blocked over the backup camera), pick **DS1 Gauges** on the main MMI menu (replaces the *Audi connect* slot when optional stock `strings_*.data` files are supplied during build), or hold **`CAR`** for `0.65 s`.
- **Rotary Knob:** Scroll lists in native OEM Audi MMI direction (`Normal` = CCW down / CW up; switch to `Reverse` for CW down in **Settings → Gauges &amp; UI**), while numeric value adjustments and curve scrubbing always increase / move right CW.
- **Press Center Knob (`Enter`):** Open a tool/page, edit a setting, click the `Launch` gauge (in Manual mode), or open the MAP selector.
- **`Back` Button:** Step back one screen or cancel an edit.
- **Highlight Auto-Hide:** Focus rings automatically fade out after **6 seconds** so your dashboard stays clean while driving.
- **Rear-View Camera Handoff:** Shifting into Reverse immediately suspends drawing so Audi's factory backup camera appears with zero interference, then resumes cleanly when exiting Reverse.
- **Auto-Resume on Startup:** Configurable in Settings (*Start Screen*: `Last` resumes directly to DS1 Gauges after startup, including a delayed boot re-anchor up to **5 minutes** if the MMI initially settles on another system screen; `Menu` stays on stock MMI until opened).
- **Start/Stop Engine Button Hold:** Pressing Start/Stop briefly holds DS1 Gauges on screen (`2.0 s` normal, or `4.0 s` during calibration flash ignition-off guidance) instead of instantly snapping away to the Car menu.
- **Short-Stop DS1 Reconnect Hardening:** On ignition off (triggered cleanly on `< 450 RPM` or `> 1200 ms` stale-DS2 fallback), the MMI runs a graceful `ds2stop` → incoming frame drain (up to `1.5 s`) → `signal` → WebSocket Close / TCP FIN handoff and enters ignition-off radio silence so DS1 can sleep cleanly; on return, DS1 reconnects with faster known-host probing (`1000 ms`), deferred host commit until HTTP `101`, and automatic green status-dot parity during ECU flash/DTC operations (`CAL_WAIT_CLEAR_DTCS`). If your DS1 ever locks up on boot anyway, see [DS1 Firmware Updates &amp; Lockup Sensitivity](#ds1-firmware-updates--lockup-sensitivity).
- **Switching Between MMI and Phone Flashing:** DS1 only allows **one** Wi-Fi client at a time (`192.168.4.1:9997`). Tap **Release DS1** in DS1 &amp; Logging settings (or the header shortcut) whenever you want to connect your phone or laptop directly to DS1's browser UI for flashing, DS1 firmware updates, or editing `monitors_custom.csv`. You can toggle back to **Released** even while the MMI is actively trying to auto-connect.

<details>
<summary><b>Technical Details: Controls &amp; Single-Client DS1 Link</b></summary>

- **DS1 WebSocket Link:** Connects to `ws://192.168.4.1:9997/` (also scans local Wi-Fi subnet / ARP if DS1 is running in Station mode on a shared hotspot).
- **Non-Destructive Key Routing:** Intercepts rotary/softkey/back events only while a DS1 screen is actively displayed; returns control immediately to stock MMI when switching to Radio, Media, Nav, Car, or Reverse Camera (`CAM_ACTIVE` / `CAM_EXIT`).
- **Low-Overhead Rendering:** Pre-baked metallic dial plates and shift-light plates generated procedurally as PNGs (`800×480` canvas), drawn via dirty-key diffing so unchanged elements are never redrawn needlessly.
- **Zero Unbounded Internal Storage:** Logs write to the removable **SD card** (`/fs/sdb0/DS1_logs`), never filling MMI internal flash over time.

</details>

### DS1 Firmware Updates &amp; Lockup Sensitivity

- **DS1 Lockup Sensitivity &amp; Quick Recovery:** The DS1 hardware itself can be sensitive to repeated short ignition / Wi-Fi shutdown cycles when paired with an always-on MMI host. We have worked through every kink we can on the MMI side (`ds2stop` → `signal` → WebSocket Close / TCP FIN teardown, ignition-off radio silence, and reconnect hardening), **but if your DS1 ever locks up on boot** (no LEDs lit or refuses to reconnect after startup), simply **unplug the DS1 from the OBD-II port and plug it back in** to cleanly power-cycle it.
- **Updating Your DS1 Firmware:** Keep your DS1 firmware up to date (tested on DS1 OBD App **`1657`**) by following the **official Dyno Spectrum DS1 User Manual** at [dynospectrum.com](https://www.dynospectrum.com). Tap **Release DS1** on the MMI first so the DS1 isn't tied up while updating.
- **Hotspot &amp; Direct-IP Tip (when `http://ds1.local` won't open):** Because DS1's own Wi-Fi network doesn't pass cellular internet through, updating via a mobile hotspot drops your browser off `192.168.4.1` the moment DS1 joins the hotspot — and in our testing, the lettered **`http://ds1.local`** address never resolved reliably (especially on Android phones or Windows PCs without Bonjour). Here's the workaround that worked for us:
  1. Make sure your mobile hotspot is running on **2.4 GHz** (DS1 is 2.4 GHz only).
  2. Connect to DS1's direct Wi-Fi (`http://192.168.4.1`), open the **Internet** tab, and enter your hotspot's Wi-Fi name and password so DS1 joins it.
  3. Find the **DS1's assigned IP address** in your hotspot's **Connected Devices** list (or using a LAN IP scanner / second device connected to that same hotspot — typically `192.168.x.x`).
  4. Open **`http://<DS1-IP>`** directly in your browser (instead of `http://ds1.local`) and run the update from the **Update** tab per Dyno Spectrum's official guide.
  5. Once updated, reconnect DS1 to your Audi MMI Wi-Fi network if you switched it away.

---

## Main Screens

### Gauges Screen

A clean, dark metallic dashboard inspired by factory Audi Sport instruments. Choose **4**, **5**, or **6** secondary gauges alongside the large main Boost dial, customize every single slot to show the engine data you care about, and see critical warnings immediately without staring at tiny phone numbers.

<table>
  <tr>
    <td align="center"><img src="docs/images/ui_gauges_4_shift.png" width="380" alt="4-Gauge Layout with S-line Bevel Sequential Shift Light" /><br /><sub><b>4-Gauge + Shift Light</b> (S-line Bevel active)</sub></td>
    <td align="center"><img src="docs/images/ui_gauges_6.png" width="380" alt="6-Gauge Compact Layout" /><br /><sub><b>6-Gauge Layout</b> (3&times;2 compact cluster)</sub></td>
  </tr>
</table>

<p align="center">
  <img src="docs/images/ui_map_selector.png" width="520" alt="Interactive MAP 0-7 Selector Popup" /><br />
  <sub><b>Interactive MAP Selector</b> (Maps 0&ndash;7 with custom labels)</sub>
</p>

- **Layout Options:**
  - **4-Gauge:** Large centered Boost dial + 4 large side gauges (default slots: `Lambda`, `Knock`, `HPFP`, `Launch`).
  - **5-Gauge:** Left Boost dial + 3 upper compact gauges + 2 lower large gauges (default slots: `Lambda`, `LPFP`, `HPFP`, `Launch`, `Knock`).
  - **6-Gauge:** Left Boost dial + 6 compact 3×2 gauges (default slots: `Lambda`, `LPFP`, `HPFP`, `WGD`, `Knock`, `Launch`).
- **18 Selectable Gauge Metrics:** `Lambda / AFR`, `Knock`, `HPFP`, `LPFP`, `WGD` (Wastegate Duty), `Timing` (`zwist`), `IAT`, `Oil Temp`, `Coolant`, `Gearbox Oil Temp`, `STFT`, `Load`, `Battery`, `Boost Target`, `HP`, `TQ`, `MAP`, and interactive `Launch`.
- **Interactive MAP Selector:** Open the `MAP` popup to switch between DS1 Maps `0–7` with your own custom labels (e.g., `Safe`, `91`, `Meth`, `104`, `Stock`, `Valet`, `Max Cool`, `No Start`, or blank/custom).
- **Post-Pull Summary Popup (Optional):** After a WOT pull, briefly displays key pull highlights (RPM range, peak boost, knock, lambda, fuel pressures, IAT delta, speed) for an adjustable **3–30 seconds**.
- **Gear Oil Temp Ready Pill (Optional):** Lights a clean indicator on the bottom bar once transmission oil reaches your target temp (`100–210 °F`, default `140 °F`).
- **Sequential Shift Light:** 4 visual styles — **Unitronic**, **S-line Bevel**, **S-line Wing**, and **Classic F1** — filling from the **Center In** or **Left to Right**. Configure **`Auto Manual Shift Light`** (full-edge bar in Manual/Tiptronic `M` mode) and **`Mini Shift Light`** (`Off` / `Top` / `Bottom` / `Both`), with customizable Start RPM, Shift RPM, Shift Lead (`0–450 ms` so your hand shifts right at the target), and per-gear offsets (`Off` / `Mild` / `Sport` / `Track`).
- **High-Visibility Alerts:** Configurable screen-border flash and critical knock overlay when thresholds are crossed (knock, LPFP, HPFP, STFT, overboost, oil temp).

#### Adding Manual-Mode (`M`) Detection for Automatic Shift Lights

- **`Mini Top` and `Mini Bottom` shift lights work out of the box** on stock DS1 `monitors.csv` (they only need RPM and gear).
- **`Auto Manual Detection`** (which automatically arms the full-edge shift light *only* when you push the shifter over into Manual/Tiptronic **`M`** mode, and hides it in `D`/`S`) reads **`Gbx_stGearLvr == 14 (0x0E)`**. On stock `4H0906014L__0005`, `Gbx_stGearLvr` is not included in DS1's default `monitors.csv`, so you add **one single row** to a custom `monitors_custom.csv` file on your DS1.

> **IMPORTANT — ECU Box-Code RAM Address Warning (Column `G`):**
> The address **`0xD00107A1`** below is verified on **`4H0906014L__0005`** (US Audi A8 D4 4.0T `CEUA`). ECU RAM addresses (`0xD00xxxxx`) **change between ECU software revisions** (such as S8 `4H0907551*`, facelift D4, EU/RoW box codes, or C7 S6/S7/RS7).
> - Always press **`Ctrl+F`** in your downloaded `monitors.csv` first — if `Gbx_stGearLvr` is already listed for your car, just make sure Column **`Q` (`Log mask`)** is set to **`1`**.
> - If `Gbx_stGearLvr` is not listed and you have a **different ECU box code**, do **not** paste `0xD00107A1` blindly — confirm your ECU box code's `Gbx_stGearLvr` RAM address (via Dyno Spectrum support or your ECU's A2L definition) first. Without it, everything else works normally and you can still use **`Mini Top`** / **`Mini Bottom`**.

<p align="center">
  <img src="docs/images/monitors_custom_excel_example.png" width="820" alt="Microsoft Excel example showing the exact Gbx_stGearLvr row across Columns A through R for monitors_custom.csv" /><br />
  <sub><em>Exact 18-column row to add in Microsoft Excel (Columns A&ndash;I on top, Columns J&ndash;R below). Save as <code>CSV (Comma delimited) (*.csv)</code>.</em></sub>
</p>

**Copy-Paste Line** *(if editing in Notepad / plain text editor — for **`4H0906014L__0005`**)*:

```csv
Gbx_stGearLvr,Gear lever state(Gbx_stGearLvr),-,-,0,0,0xD00107A1,1,1,1,0,1,0,1,0xFFFFFFFF,0,1,0
```

**Step-by-Step Setup (Takes ~3 Minutes):**

1. **Release DS1 from the MMI:** On the MMI screen, tap **Release DS1** (in the top header or **Settings → DS1 &amp; Logging**) so your phone or laptop can connect to DS1 Wi-Fi.
2. **Download stock `monitors.csv`:** Connect your laptop/phone to DS1 Wi-Fi, open the DS1 browser UI (`http://192.168.4.1` on DS1's direct Wi-Fi, or `http://<DS1-IP>` if DS1 is joined to a hotspot/router — `http://ds1.local` often does not resolve on Android/Windows), go to the **`File`** tab, and download **`monitors.csv`**. *(Save an untouched backup copy first.)*
3. **Add the `Gbx_stGearLvr` row:** Open `monitors.csv` in **Microsoft Excel** (or **Notepad**):
   - Press **`Ctrl+F`** for `Gbx_stGearLvr`. If it is already in your file, just set Column **`Q` (`Log mask`)** to **`1`**.
   - If it is not in your file, scroll to the very bottom and add the single row shown in the Excel screenshot above (putting **one value per column `A` through `R`** in Excel — do *not* paste the entire comma-separated line into Column `A`!).
4. **Save as `monitors_custom.csv` (NOT `.xlsx`!):** In Excel, click **File → Save As**, set **Save as type** to **`CSV (Comma delimited) (*.csv)`**, and name the file **`monitors_custom.csv`**.
5. **Upload to DS1:** Back in DS1's browser UI → **`File`** tab → upload **`monitors_custom.csv`**.
6. **Activate it in DS1 `Settings`:** Open DS1's browser UI → **`Settings`** tab:
   - In the custom monitors filename box, type **`monitors_custom.csv`** *(filename only — do **not** include `/spiflash/`)*.
   - Change the **Log Mask** away from DS1's default `3` so DS1 switches to your custom file, while keeping bits `1` and `2` enabled so **Oil Temp (`toel`)** and **Brake Pressure (`Com_pBrk`)** keep streaming — for example **`19`** (`1 + 2 + 16`) or **`4115`** (`1 + 2 + 16 + 4096`, verified on our test car).
   - Click **Save**.
7. **Reconnect MMI &amp; verify:** Close the DS1 browser tab and disconnect your phone/laptop from DS1 Wi-Fi. On the MMI, reconnect DS1, turn **`Auto Manual Detection`** **ON** under **Settings → Gauges / Shift Light**, and move the shifter into **`M`** — the shift light bar arms immediately in `M` and clears when back in `D`/`S`.

<details>
<summary><b>Technical Details: Gauges, Units &amp; Shift Light</b></summary>

- **Boost Dial Range:** Adjustable `20–50 PSI` (default `30 PSI`) or equivalent `Bar`.
- **Knock Source:** Gauge knock display can independently track **Highest Cylinder (`worst`)** across `wkrv..wkrv_8` or **Average (`avg`)**.
- **Auto M-Detection:** Checks `Gbx_stGearLvr == 14` (`0x0E`). Add `Gbx_stGearLvr` to your DS1 custom monitors file if your stock CSV does not include it.
- **Interactive `Launch` Gauge Behavior:**
  - Title displays `Launch` with live gearbox oil readout (`Gear - XX F` / `C`).
  - Red ring lights **only** when Launch Control is active, post-apply `ds2start` telemetry has freshly resumed, **and** all readiness conditions pass (`Ready`, `130–220 °F` gearbox oil window). Any yellow `"Enabling Launch Control..."` / sync toast clears automatically the exact frame the red ring lights.
  - In **`Manual (Per-Run)`** mode, clicking the gauge toggles Launch Control ON/OFF directly from the Gauges screen (warns and turns back OFF if ATF is `< 130 °F` / `> 220 °F`, auto-disarms after a completed launch or driving off above ~`10 mph`).
  - In **`On (Auto)`** mode, the gauge shows stats and `On` (no red ring) while moving, flipping to `Ready` (red ring lit) only when stopped and all safety conditions are met.
  - In **`Off`** mode, the gauge displays `Off` in red and hides readiness numbers.
- **Bottom Status Bar:** Displays Intake Air Temp, Ethanol %, Density Altitude, and Gearbox Oil Temp using procedurally generated vector icons.

</details>

---

### Rolling Graph Screen

Think of this as a live chart recorder right on your MMI screen. It plots engine behavior across time so you can spot knock spikes, lean spots, fueling drops, or boost oscillations immediately after a pull without needing a laptop in the car.

<p align="center">
  <img src="docs/images/ui_rolling_graph.png" width="680" alt="Rolling Multi-Channel Graph Screen" />
</p>

- **11 Selectable Channels:** `RPM`, `Boost`, `Target`, `Knock`, `Lambda`, `IAT`, `LPFP`, `HPFP`, `WGD`, `STFT`, and `Pedal`.
- **Dual Color-Matched Axes:** Pick separate Left and Right vertical scales (e.g., Boost on the left, IAT on the right) that automatically match each trace color.
- **Optional Light-Grey Horizontal Gridlines:** Toggle right under the Right Axis setting for quick visual reference.
- **Knock Line &amp; WOT Lambda Band:** Draw a horizontal Knock reference line (`1.0–6.0°`) and a shaded target WOT Lambda window (`0.65–1.05`).
- **Pause, Pan &amp; Scrub:** Freeze the graph after a pull and turn the knob to walk through recent history.
- **Auto-Resume on WOT:** Optional toggle (default **On**) that automatically resumes recording the instant you go wide-open throttle so you never miss a pull.

<details>
<summary><b>Technical Details: Rolling Graph Buffer &amp; Scaling</b></summary>

- **Ring Buffer:** Fixed `2,000`-sample circular buffer (`double[11][2000]`), displaying a `200`-sample active window with pan/scrub offset (`graphPanOffset`) — zero dynamic heap growth over hours of driving.
- **Defaults:** Left Axis = `boost`, Right Axis = `iat`, Gridlines = `On`, Knock Line = `On` (`3.0°`), Lambda Band = `On` (`0.78–0.84`), enabled traces = `RPM, Boost, Target, Knock, Lambda, IAT`.
- **Non-blocking Sampling:** Plots are throttled independently of incoming telemetry packets so high-rate DS1 streams never stall UI responsiveness.

</details>

---

## Tools Hub

Open the **Tools** tab to access 7 dedicated in-car tools. Selecting any tool shows a quick summary or step-by-step instructions on the right side before you enter it.

<p align="center">
  <img src="docs/images/ui_tools_hub.png" width="680" alt="Tools Hub Screen showing all 7 tools" />
</p>

### 1. Launch Control

Built **exclusively** for the `4H0906014L__0005` Bosch MED17.1.1 ECU (Audi A8 D4 4.0T with ZF 8HP55A), this uses **Bosch's native, ECU-controlled launch torque reserve** — meaning **zero live bank switching**, **zero harsh rev-limiter cuts**, and **10 ms native release inside the ECU** even if Wi-Fi dropped right as you launched.

> **Locked Off on C7 &amp; Other D4 Box Codes:** On C7 S6/S7/RS7 and non-`4H0906014L__0005` D4 A8/S8 ECUs, Launch Control is automatically disabled for safety (`ECU not 4H0906014L__0005`). If you can share your ECU's DS1 `monitors.csv` and `.xdf` via a GitHub Issue, we can look into adding safe support for your box code or building a C7-specific revision.

<p align="center">
  <img src="docs/images/ui_launch_control.png" width="680" alt="Launch Control Tool Screen" />
</p>

**How to Launch:**
1. *(Optional)* Disable ESP.
2. Come to a complete stop (`< 0.5 mph`).
3. Hold the brake pedal firmly.
4. Press the throttle to `100%`.
5. Release the brake pedal to launch.

**Two Settings That Shape Your Launch (with built-in right-hand explanations on screen):**
- **Launch Boost:** Controls how hard the turbos spool up while holding the brake and full gas at a stop. Higher values build more boost off the line; lower values keep heat and wheelspin down.
- **Power Release:** Controls how quickly full engine power unlocks after letting off the brake. Normally the transmission ramps power up slowly (~1 second); lower Nm thresholds unlock full power sooner. *(A **tuned TCU** is recommended for `Quick` / `Instant` — factory line pressure may slip clutches on hard launches; avoid wheel hop.)*

**4 Built-In Presets (plus `Custom`):**

| Preset | Launch Boost | Power Release | Feel |
| :--- | :--- | :--- | :--- |
| **Street** *(UI default)* | `200 Nm` | `Soft (600 Nm)` | Gentle spool, easy on street tires &amp; drivetrain |
| **Sport** | `300 Nm` | `Quick (530 Nm)` | Strong boost build (~11 PSI on brake), crisp exit |
| **Drag Strip** | `450 Nm` | `Instant (480 Nm)` | Prepped-surface launch |
| **Max Strip** | `600 Nm` | `Instant (480 Nm)` | Maximum torque reserve |

**Activation Modes:**
- **`Off` *(fresh-install default)*:** Stays 100% on stock Bank 0 Flash. Displays in red and hides readiness numbers.
- **`Manual (Per-Run)`:** Applies Bank 1 RAM when you enable it (from the Launch page or by clicking the `Launch` gauge). Auto-reverts cleanly after a completed launch or if you drive away normally above ~10 mph.
- **`On (Auto)`:** Automatically applies Bank 1 RAM once per DS1 session after you settle cleanly at idle — **only** when all safety gates pass.

**Transmission Oil Temperature Safety Window (with Hysteresis):**
- **Too Cold:** Enables above **`130 °F`** (`54 °C`); if already active, holds until dropping below **`125 °F`** (`52 °C`) to prevent flickering right on the threshold (`HOLD` vs `ACTIVE` UI indicator).
- **Safe Window:** `130–220 °F` (`54–104 °C`) — green / ready to launch.
- **Too Hot:** `> 220 °F` (`> 104 °C`) — cruise lightly 2–3 min with converter locked to cool down below ~205–210 °F before launching again.

<details>
<summary><b>Technical Details: TriCore Addresses, Safety Clamps &amp; Bank 1 RAM Protocol</b></summary>

- **Strict ECU Lock:** Hard-gated to `VER.obdInfo` containing `4H0906014L__0005`. All other ECU box codes refuse Bank 1 writes.
- **Written Once While Parked (Zero Live Bank Toggling):** Writes two `OP_BIN` frames into DS1 `:9997` Bank 1 RAM, waits strictly for **2/2 `*Write success`** replies (`2500 ms` timeout), switches to Bank 1, and verifies `RTstat` reports `Bank: 1`. Any error/timeout aborts safely via `RTbank2` → `ds2start`.
  1. **`Tra_swtTrqPrtInCAN_C`** — TriCore `0x803D7546` (1-byte `uint8`, raw = `Nm / 10`). **Non-negotiable double safety clamp** (enforced in both `Ds1Config` and `Ds1State`): **ONLY `0` (`Stock / 6 mph`) or `48..70` (`480..700 Nm`) permitted.** Raw **`1`** (TCU flash mode — would cap midrange pulls) and **`2..47`** (would bypass the ZF 8HP55A's `460–464 Nm` converter brake-stall limit) are strictly forbidden. Turning clockwise steps *more aggressive* (`Stock → 700 → ... → 480`).
  2. **`MRESLC`** — TriCore `0x803E7B28` (Maps `0–3` Gas+Eth, 8× `int16 LE`, raw = `Nm * 10`, clamped `0..600 Nm` in `25 Nm` steps). Maps `4–9` (Stock/Valet/Max Cool/No Start) are never touched.
- **`On (Auto)` Settled-Idle Guardrails:** Requires `4H0906014L__0005`, `STATE_CONNECTED_STREAMING`, `500 <= RPM < 1500`, `speed < 0.5 mph`, `pedal < 10%`, and `battery >= 12.5 V` held continuously for **2.5 seconds**, with no active Flash/DTC/Ethanol op or pending `auto_wot` save. Max **1 attempt per WebSocket session** (no infinite retry loops if `RTperm` is disabled). Never runs on boot before connecting.
- **Native Bosch Hardware Gate (`lnchctrl_actvdetn`):** Inside MED17 at 10 ms: brake `> 1.1 MPa`, pedal `> 51%`, RPM `> 2,040`, speed `< 1.37 mph`, coolant `> 141.7 °F`. Releases instantly inside the ECU on brake release or speed rise.
- **Logging Safety:** `Ds1Logger` compares channel layouts structurally across `ds2stop → ds2start`, so Bank 1 apply/revert does **not** wipe an active rolling log or cancel a pending `auto_wot` CSV save.
- **Real-Car Self-Test Verification:** Verified `2/2 *Write success` in `307 ms`, Bank 1 confirmed, `Tra_trqInMax_mp` unlocked cleanly from `487.7 → 2000.0 Nm` at `538.0 Nm`, clean Bank 0 revert, `0` DTCs.

</details>

---

### 2. Virtual Dyno

Do repeatable **3rd-gear wide-open-throttle pulls** and watch a real road-load horsepower and torque curve appear right on your MMI — great for checking before/after tunes, ethanol blends, or bolt-ons on the same flat stretch of road.

<p align="center">
  <img src="docs/images/ui_virtual_dyno.png" width="680" alt="Virtual Dyno Screen with saved overlay comparison" />
</p>

- **Wheel vs. Crank Display:** Toggle cleanly between **`WHP / WTQ`** (measured at the wheels) and **`HP / TQ`** (estimated crank power).
- **Automatic Live Fuel-Weight Correction:** Enter your car's **total weight WITH a full tank + driver** (popup clarifies `23.8 gal` in `lb` mode or `90.1 L` in `kg` mode). The app reads your live fuel tank level (`tfst`) and automatically subtracts burned fuel weight for every pull.
- **Save, View &amp; 2-Step Compare:** Save up to **12 dyno runs** to the SD card. **Saved Dyno** opens any single saved run (showing peak WHP/TQ on top, date/time stamp, and tune name). **Compare Dyno** runs a simple 2-step overlay picker (`Saved #1 vs Current` or `Saved #1 vs Saved #2`, cyan vs red/brown curves).
- **Auto-Scaled Gridlines &amp; Axis Labels:** Horizontal gridlines with dual left/right HP/TQ axis labels automatically scale to your curve range (nearest 100) and adapt to your chosen power/torque units (`HP/kW` and `lb-ft/Nm`).
- **Runs Only When Needed:** Captures pulls only while Virtual Dyno is open so it never burns memory or interferes with daily driving.

<details>
<summary><b>Technical Details: Method 5 Road-Load Physics &amp; Accuracy</b></summary>

- **Why Road-Load Physics (Not Modeled ECU Torque):** Solves Newton's second law directly from calibrated 4-wheel ABS speed, CAN longitudinal accelerometer (`Com_aLng`), live mass, and live air density — unaffected by aftermarket torque-model scaling.
- **Capture Gates &amp; Outlier Filtering (`Ds1DynoTracker.onFrame` / `finalizePull`):**
  - Captures only while Virtual Dyno is open in **3rd gear (`gear == 3`)**, WOT (`pedal >= 90%`, `throttle >= 80%`, `RPM >= 2,000`), up to `2,000` samples (`20 s @ 100 Hz`).
  - Requires `>= 12` samples spanning `minRPM < 4,000` to `maxRPM > 6,000` (`fullRange` when `maxRPM >= 6,200` and span `>= 3,000 RPM`).
  - Rejects wheelspin (`|wheelSlip| > 2.5 km/h`), low-speed outliers (`v < 5.0 m/s`), and extreme acceleration samples (`aImu` outside `-2..15 m/s²` or `aWhl` outside `-3..15 m/s²`), and trims `150 ms` start / `50 ms` end on pulls `>= 1.0 s` to remove tip-in and lift-off transients.
- **Step-by-Step WHP &amp; WTQ Calculation:**
  1. **Live Fuel-Corrected Mass (`massKg`):** Starts from configured full-tank + driver weight (default `4,750 lb` = `4,550 lb` car full + `200 lb` driver; adjustable `2,500–6,500 lb`), averages live fuel level (`tfst`) across the pull, computes burned fuel against the `23.8 gal` (`90.09 L`) tank, and scales by ethanol-adjusted fuel density `rho_fuel = 0.740 + 0.00049 * ethanolPct` kg/L (fallback `0.745 kg/L`): `massKg = fullKg - (missingL * rho_fuel)`.
  2. **Live Air Density (`rho`):** Ideal gas law from pull-averaged barometric pressure (`baroHpa`, fallback `1013.25 hPa`) and outside air temp (`oatC`, fallback `20 °C`): `rho = (baroHpa * 100) / (287.058 * (oatC + 273.15))`.
  3. **Wheel Acceleration (`aWhl`) via Local Linear Regression:** Uses calibrated 4-wheel average ABS speed (`calWheelAvgMph = avg(4 wheels) * tireFactor`). Computes `dv/dt` via **ordinary least-squares regression** across a **`±250 ms` (`0.50 s`) sliding window** (`>= 3` samples, `0.10–0.60 s` span) around each sample `t` instead of noisy 2-point differentiation.
  4. **75 ms ABS Lag Alignment &amp; Road-Grade Cancellation (`aGrade`):** Averages raw CAN longitudinal G-sensor (`Com_aLng` — never idle-biased so a sloped launch light cannot skew flat-road pulls) over **`[t - 325 ms, t + 175 ms]`** (shifted `-75 ms` to match the D4 ABS wheel-speed lag and eliminate spool-ramp bias), then separates true slope from acceleration + nose-up squat (`PITCH_SQUAT_K = 0.025`): `aGrade = aImu - (1 + 0.025) * aWhl`.
  5. **Road-Load Force &amp; Wheel Power:**
     - `F_inert = massKg * (1.03 * aWhl + aGrade)` (`1.03` = 3rd-gear rotational inertia multiplier)
     - `F_aero  = 0.5 * rho * 0.651 * v²` (`CdA = 0.651 m²`)
     - `F_roll  = 0.013 * massKg * 9.80665` (`Crr = 0.013`)
     - `WHP = ((F_inert + F_aero + F_roll) * v) / 745.699872` (sanity-gated `20–1,500 WHP`)
  6. **Binning, Savitzky-Golay Smoothing, Torque &amp; Crank Mode:**
     - Averages valid samples into **`125 RPM` buckets** (`2,000–7,625 RPM`, centered at `+62 RPM`), linearly fills empty interior buckets, and applies a **5-point quadratic/cubic Savitzky-Golay filter** (`[-3, 12, 17, 12, -3] / 35` interior, degree-2 endpoints) to remove road jitter without flattening peaks.
     - Derives torque strictly from smoothed WHP so HP and TQ always cross at `5,252 RPM`: `WTQ = (WHP * 5252) / RPM`.
     - **Crank mode (`HP / TQ`):** Multiplies display values by `1 / (1 - 0.16)` (`16%` AWD drivetrain loss); saved `.dyno` files always store exact `roadload_v1` wheel curves.
- **Accuracy Best Practices &amp; Storage:** Calibrate Tire Factor first (speed enters squared in kinetic power and cubed in aero drag), weigh accurately with a full tank + driver, and test in calm wind (onboard sensors cannot measure wind). Keeps up to `8` recent pulls in bounded RAM and saves up to `12` persistent `.dyno` runs (with date, tune name, map slot, density altitude, OAT, weight, fuel level, grade, and wheel/crank basis) accessible via File Manager and `/tools/dyno/` on the web portal.
- **Road-Test Validation:** Verified on real-car 3rd-gear WOT pulls (`476.7 WHP @ 6,687 RPM` / `480.9 WTQ @ 4,187 RPM` at `4,679 lb` live fuel-corrected mass), closely matching independent raw road-load physics replay. Cross-correlating CAN `Com_aLng` against `dv_whl/dt` on D4 logs measured the `~75 ms` ABS wheel-speed lag — applying the `-75 ms` alignment cut acceleration residual RMS **`2.25×`** and removed `+1%` spool-ramp grade bias.

</details>

---

### 3. Drag Timer

Built-in Draggy-style performance timing with **automatic 1-ft rollout**, **60 ft**, **0–60 mph**, **0–100 mph**, **60–130 mph**, **1/8 mile + trap speed**, and **1/4 mile + trap speed** — complete with **road-slope validation** so you know whether a fast pass was truly flat or helped by a downhill.

<p align="center">
  <img src="docs/images/ui_drag_timer.png" width="680" alt="Drag Timer Screen with green GPS signal indicator and valid slopes" />
</p>

- **Works With or Without Extra Hardware:**
  - Runs straight off **calibrated ECU wheel speed + CAN IMU** (with automatic tire-size calibration against either the built-in 1 Hz Car GPS or an external GPS).
  - Automatically upgrades to **10–25 Hz External GPS** whenever signal quality is good (`>= 7` sats, `HDOP <= 2.0`, top-4 C/N0 `>= 28 dB-Hz` when `$GNGSV` is enabled).
- **Live Signal Strength & Automatic ECU Fallback:** Displays a clean green/red **`Sig: XX sat | Good / Bad`** readout right under `External GPS` (monitored **only** on Drag Timer and paused during WOT, shift lights, and active runs for zero extra CPU/RAM). If GPS signal drops or looks weak, the timer **never blocks your run** — it falls back automatically to calibrated ECU Wheel + IMU timing (and rejects bad-GPS altitude from overwriting IMU slope).
- **Whole-Number Speed Readout:** Live Drag Timer speed shows clean whole numbers (`0 mph` parked, with GPS drift `< 1.0 mph` clamped while wheel speed `< 0.3 mph`) while keeping full floating-point precision underneath for split math and CSV logs.
- **`Arm Timer` (Background Timing on Gauges):** Tap **Arm Timer** inside Drag Timer, then flip back to your Gauges screen — a clear indicator lets you know the timer is armed. Runs with a fast GPU sprite path (`dFast`), and **automatically disarms** after a completed run, 15 minutes idle, or overlay close.
- **Slope Validation &amp; Saved Slip Timestamps:** Checks each split's road grade (`>= -1.0%` required to count as valid, excluding the noisy 60-ft split from the headline primary slope). Loaded saved drag slips cleanly display their date/time stamp between split times and tune name.
- **One-Tap Tire Calibration:** Compares raw ABS wheel speed against GPS speed to auto-compute your **Tire Factor** (`0.850–1.150`), or dial it manually and reset to `1.000` anytime.

<details>
<summary><b>Technical Details: Wheel+IMU vs. External GPS Timing &amp; Slope Math</b></summary>

- **Per-Run Source Lock:** At WOT onset (`pedal >= 90%`), locks onto either **External GPS** (in `Auto` mode when a fresh external fix arrived within `<= 1,500 ms`) or **ECU Wheel + CAN IMU** for the entire pass — never switching speed sources mid-run.
- **Wheel + CAN IMU Mode (No External GPS):**
  - **4-Wheel Speed &amp; Anti-Spin Switching (`selectEcuDragSpeedMph`):** Uses calibrated 4-wheel average ABS speed (`calWheelAvgMph = avg(4 wheels) * tireFactor`); if wheelspin occurs (`|wheelSlip| >= 2.0 km/h`), automatically drops to the **average of the 2 slowest (non-spinning) wheels** (`calWheelMin2Mph`).
  - **Launch Onset &amp; Slip-Aware Complementary Fusion:** Triggers standing launch on fast-raster IMU acceleration (`aCorr >= 1.5 m/s²`, with `aCorr = (Com_aLng - idleBias) / (1 + 0.025)` where `idleBias` is learned strictly while stopped `< 0.1 mph` and `pedal < 5%` — used only for launch onset and fusion, never for road slope or dyno grade) or wheel movement (`>= 0.4 mph`). False IMU spikes cancel cleanly back to `ARMED` if wheels stay `< 0.3 mph` after `450 ms`. Between ~10 Hz ABS updates, velocity integrates `aCorr * dt` forward, then blends back to wheel speed on each fresh ABS frame with **`alpha = 0.75`** on clean traction or **`alpha = 0.20`** during wheelspin (`|slip| >= 2.5 km/h`).
  - **Auto Tire Calibration (`WheelSpeedCalibrator`):** 3-step cruise wizard (`40–80 mph`, `pedal < 45%`, `3.0 s` settle, then `5.0 s` sampling on External GPS or `8.0 s` on `1 Hz` Car GPS, `>= 20` samples) computes `sum(gpsMph) / sum(rawWheelMph)` (`0.850–1.150`) to eliminate tire-diameter and speedometer error.
- **External GPS Mode (`10–25 Hz` Hardwired USB or Wi-Fi NMEA):**
  - **Monotonic NMEA UTC Timeline:** Reads `$GNRMC` / `$GPRMC` speed-over-ground (falling back to `$VTG` only if RMC is stale `> 1.5 s`) and steps the integrator using the GNSS receiver's internal **UTC millisecond timestamps** (`utcMsOfDay`) rather than noisy serial/Wi-Fi arrival times, eliminating OS scheduling jitter.
  - **Native Rate Integration:** Every GPS speed sample directly drives distance and split crossing calculations at full `10–25 Hz` independently of CAN wheel packets. *(Factory `1 Hz` Car GPS is used for Tire Calibration and optional altitude, while Drag Timer speed stays on ECU Wheel+IMU unless an external `10–25 Hz` GPS is active.)*
- **Rollout, Split Interpolation &amp; NHRA Trap Speed (Both Modes):**
  - **Built-In `1 ft` (`0.3048 m`) Rollout:** Standing starts (`< 1.0 mph`) integrate trapezoidal distance `ds = 0.5 * (v0 + v1) * dt` through `ROLLING_1FT` and solve the exact `1 ft` start timestamp `t0` with a **constant-acceleration quadratic root** (`t = (-v0 + sqrt(v0² + 2*a*Δd)) / a`). Rolling starts (`>= 1.0 mph`) skip standing splits and arm `60–130 mph` only when crossing `60 mph` upward.
  - **Distance Splits (`60 ft` / `18.288 m`, `1/8 mi` / `201.168 m`, `1/4 mi` / `402.336 m`):** Solved with the same sub-sample **quadratic kinematics solver** (`interpolateDistanceTimeQuadratic`).
  - **Speed Splits (`0–60`, `0–100`, `60–130 mph`):** Linearly interpolated between bracketing samples.
  - **NHRA `66 ft` (`20.1168 m`) Trap Speed:** Solves quadratic entry time `66 ft` before the `1/8 mi` and `1/4 mi` finish lines and computes true drag-strip average trap speed (`(20.1168 / Δt_trap) / 0.44704`), not a single endpoint reading.
- **Per-Split Road-Slope Validation (`>= -1.0%` Valid, `>= 15 m` min distance, `±25%` sanity clamp):**
  - **Primary — GPS Altitude (fresh `<= 4.5 s`):** Zero-allocation **5-sample median filter** rejects vertical glitches, averages up to `25` stationary samples while `ARMED` for the launch elevation baseline, and computes `((alt_end - alt_start) / dist_m) * 100`.
  - **Fallback — Lag-Aligned CAN IMU Work-Energy Integration:** `Ds1State` packet coalescing averages intermediate fast-raster `Com_aLng` samples instead of dropping them; `Ds1DynoTracker` aligns IMU to the ~75 ms ABS wheel lag (`aAligned = 0.75 * prevImuAMean + 0.25 * aMean`), skips wheelspin (`|slip| > 2.5 km/h` + `3`-frame cooldown), restricts sub-step fraction interpolation to fresh wheel frames, and solves `slope% = (((ΔWork - ΔKE) / 9.80665) / Δdist) * 100` using raw `Com_aLng` and pitch-corrected KE (`1 + 0.025`). Steep downhill splits (`< -1.0%`) are flagged invalid and excluded from `BEST` records.
- **Auto-Stop, Dropout Protection &amp; Storage:** Finalizes on lift-off after `1/4 mi` (`pedal < 50%`), full coast (`pedal <= 5%`, `>= 20 mph`, `a <= 0.2 m/s²`), sustained low/soft pedal (`< 20%` for `400 ms` / `< 50%` for `800 ms`), moving brake (`> 0.5 MPa`, `> 5 mph`, `pedal < 70%`), decel (`> 3 mph` below peak with `pedal < 60%`), or `35 s` max run cap. Gaps `> 1,500 ms` flag the pass `DEG` (excluded from `BEST`). Saves up to `12` `.drag` slips accessible in File Manager and `/tools/drag/`.
- **Real-World Accuracy Validation:**
  - *ECU Wheel+IMU (`tireFactor=1.055`):* Real-road `1.943 s` 60 ft and `3.812 s` 0–60 mph matched calibrated ABS wheel ground truth within **`20–42 ms`** (`1.923 s` / `3.770 s`).
  - *10 Hz AMI USB GPS (`BE-880` + `SH-U09C`):* Side-by-side road pass against **Dragy** (`7.64 s` 1/8 mi) matched ET within **`0.01 s`**, while USB GPS slope (`+0.85%`) aligned closely with the car's coast-down and integrated IMU grade (`+0.67%` to `+1.15%`, within consumer GPS `±1.5–3 m` vertical scatter).

</details>

---

### 4. DS1 MAP Fail Overs

An automatic safety net for tuned cars running ethanol blends, meth injection, or aggressive timing. If knock spikes or fuel pressure drops dangerously during a wide-open-throttle pull, the MMI **automatically switches DS1 to a safe fallback map** (default `MAP 0`) and keeps it there until you manually change maps.

<p align="center">
  <img src="docs/images/ui_map_failover.png" width="680" alt="DS1 MAP Fail Overs Screen" />
</p>

- **Master Toggle:** **OFF by default** so nothing switches unexpectedly until you dial in your own safety thresholds.
- **Three Independent Monitors:** **Knock**, **LPFP (low-pressure fuel)**, and **HPFP (high-pressure rail deficit)**.
- **Instant + Timed Triggers:** Set a strict "switch immediately" spike limit *and* a softer "switch if sustained for X ms" limit for each monitor.
- **Stays Latched:** Once tripped, it shows a red `TRIPPED` banner with the exact reason and stays on your safe map until you manually switch back.

<details>
<summary><b>Technical Details: Failover Gate, Hysteresis &amp; Retry Logic</b></summary>

- **Universal WOT Gate:** `Pedal >= 88%`, `Load >= 135%` (adjustable `100–160%`), `RPM >= 3,000` (adjustable `2,000–3,500`), `150 ms` gate hysteresis, `450 ms` fuel-settle delay after WOT onset, and `500 ms` stale-data guard.
- **Independent Knock Source:** `failoverKnockSource` (`worst` or `avg`) is configured separately from your gauge display knock source.
- **Default Thresholds (V6.96):**
  - Knock: Instant `7.5°` / Timed `6.0°` for `1,000 ms` (`0.0` = Off)
  - LPFP: Instant `3.8 bar` / Timed `4.2 bar` for `1,000 ms` (with sanity latch `> 0.5 bar` / live latch `> 1.5 bar`)
  - HPFP Deficit below target: Instant `3.5 MPa` / Timed `2.5 MPa` for `700 ms` (gated on `hpfpFresh` and live rail target)
- **Confirmed Delivery:** Sends the map-switch command up to **3× (`250 ms` interval)** until DS1 confirms the target map changed. Instant triggers require `>= 2` fresh source-raster packets within `85 ms` debounce so a single bad sample won't false-trip.
- **Verification:** Validated across automated unit/replay tests (dual-bank HPFP deficit, `>= 2`-packet `85 ms` instant debounce, `450 ms` fuel-settle delay, `150 ms` WOT gate hysteresis, `3×` confirmed map-switch retry at `250 ms` intervals) with **`0` false trips** across multi-drive real-car street and WOT datalogs.

</details>

---

### 5. DS1 Tune Manager

Flash `.bin` / `.ben` tune files stored on your DS1 directly from the MMI screen — no laptop needed at the track or gas station — plus adjust manual ethanol percentage when your tune supports it.

<p align="center">
  <img src="docs/images/ui_tune_manager.png" width="680" alt="DS1 Tune Manager Screen" />
</p>

- **Guided, Safety-Gated Flashing:** Only allowed with **Engine OFF, Ignition ON**, and safe battery voltage.
- **Clear Ignition-Cycle Prompts:** Guides you step-by-step through the exact two-press ignition-off cycle (turning both cluster and MMI dark, then back ON) before enabling **Clear Fault Codes**, which stays greyed out until DS1 reconnects cleanly.
- **Phone Tune Upload:** Upload new `.bin` / `.ben` files straight from your phone browser via `/tunes` on the MMI Wi-Fi hotspot.

<details>
<summary><b>Technical Details: DIR Discovery &amp; Manual Ethanol</b></summary>

- Automatically discovers flash and ethanol scripts from DS1's `DIR` JSON response (never hardcodes script names).
- Manual ethanol discovery strictly requires `Info == "Ethanol manual set"`, `/worm/*.csv`, and rejects `monitors.csv`, `_`-prefixed, `flash`, or `stock` entries.
- Uses little-endian hex scaling matching DS1's web UI (`le16(pct * 10)` when indicated).
- Structural layout comparison preserves active logging buffers across `ds2stop → ds2start` transitions during flashing/DTC/ethanol ops.

</details>

---

### 6. DTC Diagnostics

Read, save, and clear ECU fault codes right from your MMI screen with ignition ON or engine running.

- **One-Tap Read &amp; Clear:** Pulls active/stored ECU codes directly through DS1's discovered diagnostic scripts.
- **Save Reports:** Exports timestamped `DTC_*.txt` reports to your SD card (`DS1_logs`), viewable in File Manager and downloadable from `/logs`.

---

### 7. MMI File Manager &amp; Phone Web Portal

Manage all your datalogs, dyno pulls, drag slips, tune uploads, and even software updates without pulling the SD card out of the dash.

- **In-Car File Manager:** Browse SD CSV datalogs, saved Dyno runs, and saved Drag slips; delete individual files or clear all CSV logs cleanly.
- **Phone Web Portal (`http://192.168.1.1:8080/MMI`):** Connect your phone to the MMI's Wi-Fi hotspot (installable as a home-screen web app icon — shown at the top of this README):
  - **`/MMI`** — Portal home hub
  - **`/logs`** — Download or delete CSV datalogs, `DTC_*.txt`, and `DIAG_*.txt` reports
  - **`/tunes`** — Upload `.bin` / `.ben` tunes from your phone to DS1
  - **`/update`** — Over-the-air (`OTA`) update of `ds1-gauges.jar` directly from your phone
  - **`/diag`** — Live diagnostic status snapshot

<details>
<summary><b>Technical Details: HTTP Server &amp; Reliability</b></summary>

- Runs a zero-dependency embedded HTTP server (`SdLogHttpServer.java`) bound to the MMI AP (`192.168.1.1:8080`) with safe QNX `pf` firewall rule validation.
- Includes dead-socket detection: if `accept()` throws `Bad socket` or `>= 3` consecutive errors, it closes, backs off `2–5 s`, rebinds cleanly, and throttles diagnostic log lines (preventing log-spam outages).
- Also serves PWA assets: `/manifest.webmanifest`, `/favicon.ico`, `/icon-48.png`, `/icon-180.png`, `/icon-192.png`, `/icon-512.png`, `/apple-touch-icon.png`.
- All cross-page navigation links sit neatly in small footer links on each sub-page for uncluttered mobile scrolling.

</details>

---

## Settings Pages

All settings persist across reboots in `/mnt/efs-persist/ds1gauges/ds1_a8.conf` and use the same clean layout as the Tools Hub:

<p align="center">
  <img src="docs/images/ui_settings.png" width="680" alt="Settings Hub Screen showing all 5 categories" />
</p>

1. **DS1 &amp; Logging:** Connect / Release DS1, Rescan network, Rolling Log length (`1 / 2 / 3 / 5 min`), Log Rate (`Auto-WOT / 20 / 30 / Full`), Log Save mode (`Manual / Auto-WOT`), Self-Diag Log (`Off / On`, max `1 / 2 / 5 MB`), plus read-only SD Folder &amp; Web Portal URL.
2. **Gauges &amp; UI:** Layout (`4 / 5 / 6`), **Customize Gauges** slot picker, Max Boost (`20–50 PSI`), Gear Oil Temp Ready Pill toggle &amp; temp (`100–210 °F`), **Units Setup** (`°F/°C`, `PSI/Bar`, `HP/kW`, `lb-ft/Nm`, `Lambda/AFR`, Fuel Press units, `lb+gal` / `kg+L`), **Knob Scroll** (`Normal` = OEM MMI list CCW down / `Reverse` = CW down), **INFO Button Shortcut** (`On` / `Off`, default `On`), and Boot Resume (`Last` / `Menu`).
3. **Shift &amp; Alerts:** Unified **Shift Indicator Setup** popup (all 8 shift options together: **`Auto Manual Shift Light`**, **`Mini Shift Light`** cycling `Off / Top / Bottom / Both`, Shift Style, Direction, Start RPM, Shift Point, Shift Flash Lead `0–450 ms`, and Low-Gear Shift Offset), **Post-Pull Report** toggle &amp; duration (`3–30 s`), Knock Source (`Highest Cyl / Avg`), and alert thresholds (Knock, LPFP, HPFP, STFT, Overboost).
4. **Map Labels (`0–7`):** Pick from presets (`Safe`, `91`, `93`, `94`, `100`, `104`, `E30`, `E40`, `E60`, `E85`, `Meth`, `Race`, `Stock`, `Valet`, `Max Cool`, `No Start`, blank) or enter custom text with the on-screen speller.
5. **Graph Options:** Left Axis, Right Axis, Horizontal Gridlines (`On/Off`), Knock Line toggle &amp; degree value, Lambda Band toggle, Min/Max values, and Auto-Resume on WOT.

---

## GPS Options &amp; DIY Hardware Build Guide

> Full step-by-step wiring, `u-center 2` setup, QNX sleep test, and 3D-printing instructions are in **[`docs/GPS_DIY_GUIDE.md`](./docs/GPS_DIY_GUIDE.md)**.

You have **5 ways** to feed speed and road-slope data into the Drag Timer and Tire Calibrator — from **$0** up to **25 Hz** external GNSS:

| Option | Hardware | Rate | Wiring / Soldering | Est. Cost (USD) | MMI Setting | Status |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **A. Built-In Car GPS** | Factory MMI GPS + ECU Wheel/IMU | `1 Hz` | None | **`$0`** | `Off` (`Cal: Auto/Car`) | Works out of box |
| **B. Hardwired USB (FTDI)** *(Recommended DIY)* | **Beitian `BE-880`** + **DSD TECH `SH-U09C`** + OEM AMI cable | **`10 Hz`** | 4 push-on Dupont wires (no soldering!) | **`~$25–$35`** + AMI cable | **`AMI USB`** *(auto-detected)* | **Road-tested!** |
| **C. Hardwired USB (CP2102)** | **Beitian `BE-880` / `BN-880`** + **CP2102/CP2102N** + OEM AMI cable | **`10 Hz`** | 4 wires (Adafruit needs header solder) | **`~$20–$32`** + AMI cable | **`AMI USB`** *(auto-detected)* | Supported |
| **D. Plug-and-Play Native USB u-blox** | **SparkFun NEO-M9N** / **GNSS.store M9N** / **Navilock M8** + OEM AMI cable | **`10–25 Hz`** | Zero wiring (single USB cable) | **`~$70–$175`** + AMI cable | **`AMI USB`** *(auto-detected)* | Supported |
| **E. DIY Wi-Fi NMEA Bridge** | **MAX-M10S** + **Seeed XIAO ESP32C3** + SMA antenna + 12V→5V kit | **`10 Hz`** | 4 soldered wires + ESP32 firmware | **`~$58–$75`** | **`Wi-Fi` (`:10110`)** | Fallback option |

### Exact Recommended Part Numbers (Quick Reference)

- **OEM Audi AMI-to-USB-A Data Cable (required for Options B, C, D):**
  - Genuine Audi **`4F0051510Q`**, **`4F0051510AB`**, or **`4F0051510G`** (discontinued new at dealers — source used genuine OEM on eBay; avoid cheap aftermarket "charging" cords). *Quick test: plug in a FAT32 flash drive with an MP3 and verify `MEDIA → Audi Music Interface` reads it.*
- **Option B — Road-Tested Budget 10 Hz Hardwired USB (FTDI FT232RL):**
  - **GNSS Module:** **DIYmalls / Beitian `BE-880`** (u-blox `M10050`, onboard Flash + backup battery, `25×25 mm` ceramic patch) — Amazon ASIN **`B0BTM5N5GS`** *(compass-free M10 alternative: **Beitian `BE-220`**; M8 fallback: **Geekstory / Beitian `BN-880` 4M Flash**, ASIN **`B078Y6323W`**, or RaceDayQuads **`RDQ BN-880`**)*.
  - **USB-to-TTL Bridge:** **DSD TECH `SH-U09C`** (genuine FTDI `FT232RL`, `0x0403:0x6001`) — Amazon ASIN **`B07BBPX8B8`** *(cased variant: **`SH-U09C2`**, ASIN **`B07TXVRQ7V`**)*.
  - **3D-Printed Enclosure:** [`hardware/gps-enclosures/usb-be880-shu09c/`](./hardware/gps-enclosures/usb-be880-shu09c/) (`113 × 45 × 19 mm`, snap-fit, zero screws, keeps clear `SH-U09C` shell ON, print in **ASA/ABS**).
- **Option C — Lowest-Cost Hardwired USB (CP2102 / CP2102N):**
  - **GNSS Module:** **`BE-880`** (`B0BTM5N5GS`), **`BN-880`** (`B078Y6323W`), **`BN-220`**, or 25 Hz **`Matek M9N-5883`**.
  - **USB-to-TTL Bridge (`0x10c4:0xea60`):** **Adafruit `CP2102N Friend` (`#5335`)**, **HiLetgo `CP2102`** (Micro-USB ASIN **`B01N47LXRA`** or USB-A ASIN **`B00LODGRV8`**), or **BetaFPV ExpressLRS Recovery Dongle**.
  - **3D-Printed Enclosure:** [`hardware/gps-enclosures/usb-be880-cp2102n/`](./hardware/gps-enclosures/usb-be880-cp2102n/).
- **Option D — Plug-and-Play Native USB (Zero Wiring, up to 25 Hz):**
  - **SparkFun `GPS-15733`** (NEO-M9N, built-in chip antenna, USB-C, DigiKey **`1568-15733-ND`**)
  - **SparkFun `GPS-17285`** (NEO-M9N, SMA jack, USB-C) or **`GPS-15712`** (u.FL) + `1559–1610 MHz` active SMA antenna (**Pulse `GNSSMMSMA`**)
  - **GNSS.store / Eltehs `ELT0103`** (NEO-M9N, IP67 USB)
  - **Navilock `NL-8002U` (`62523`) / `NL-8004U`** (u-blox M8, 10 Hz) or genuine **u-blox M8 `VK-162`** *(watch out for older u-blox 7 clones)*
- **Option E — DIY Wi-Fi NMEA Bridge (UDP/TCP `:10110`):**
  - **7Semi `MAX-M10S` Breakout** (SMA + U.FL) or **SparkFun `GPS-18037`** (MAX-M10S, direct edge SMA jack — no pigtail needed)
  - **Seeed Studio `XIAO ESP32C3`** *(unsoldered — includes stick-on `2.4 GHz` U.FL Wi-Fi antenna)*
  - **Pulse `GNSSMMSMA`** (or `1559–1610 MHz` active GNSS SMA magnetic puck, `3 m` coax — avoid GPS-only `1575 MHz` antennas)
  - **12V-to-5V USB-C hardwire kit** (`2A–3A`, Add-a-Fuse) + `4× M3×10 mm` SHCS + `4× M3×5×4 mm` brass heat-set inserts
  - **3D-Printed Enclosure:** [`hardware/gps-enclosures/wifi-max-m10s-xiao/`](./hardware/gps-enclosures/wifi-max-m10s-xiao/)
  - *Commercial Wi-Fi note:* **SparkFun RTK Postcard** or **Digital Yacht `GPS160` + `YDWN-02`** work on `:10110`; note **`WLN10SM`** defaults to port `2000`, not `10110`.

<p align="center">
  <img src="docs/images/beitian_be880_shu09c_wiring_closeup_v2.png" width="760" alt="Beitian BE-880 to DSD TECH SH-U09C Exact Wiring Diagram" />
</p>

> **WARNING — `BE-880` Wire Colors &amp; `3.3V`/`5V` Logic:**
> - **DO NOT assume Red = 5V or Black = GND!** On tested `BE-880` harnesses, Yellow = `VCC (5V)`, White = `GND`, Red = `RX`, Green = `TX`. **Always verify the silkscreen letters (`C / V / R / T / G / D`) on your board.**
> - Set the **`SH-U09C` J3 jumper cap to `3.3V`** (protects the `3.3V`-only M10 UART pins), then wire `BE-880 V (5V)` to the **open `5V` pin on J3** so the module gets full USB `5V` power while talking safe `3.3V` logic.

<details>
<summary><b>Technical Details: Supported vs. Unsupported QNX USB Serial Chips</b></summary>

Stock `HN+R_US_AU_K0942_3` includes `/sbin/devc-serusb` (QNX 6.3.2 build `632-2808`). The MMI launches an isolated instance bound to **`name=/dev/sergps`** (`/dev/sergps1`), strictly leaving the factory Cinterion cellular modem on `/dev/serusb1..4` untouched.

- **Supported:** `FTDI FT232R (0x0403:0x6001)` &amp; `FT2232 (0x0403:0x6010)`, `Silicon Labs CP2102 / CP2102N / CP2104 (0x10c4:0xea60)`, and native `u-blox` USB CDC-ACM (`vid=0x1546, module=cdc`).
- **AVOID (Not Supported on K0942_3):** `CH340` (no driver), `Prolific PL2303` (`0x067b:0x2303` intercepted by stock `umass-enum_def.cfg` pointing to a missing driver), `FT231X` (`0x6015`), and `FT232H` (`0x6014`).
- **One-Time `u-center 2` Setup (`BE-880`):** `115200 bps`, `10 Hz` (`100 ms`), `Dynamic Model = 4 (Automotive)`, `$GNRMC` + `$GNGGA` only (`VTG`/`GSA`/`GSV`/`GLL` off), save to **`RAM + BBR + Flash`**.
- **Sleep / Drain Check:** MMI `J794` cuts AMI `5V` roughly `10–15 minutes` after locking the car. Perform the 1-time 20-minute LED check documented in [`docs/GPS_DIY_GUIDE.md`](./docs/GPS_DIY_GUIDE.md) to verify your adapter doesn't keep the bus awake.
- **Road-Test Verification:** `BE-880` + `SH-U09C` cold-locked in `~3 s` and held steady **`10 Hz` / `12 satellites`** for 25+ minutes on real drives with zero dropouts and zero interference with `/dev/serusb1..4`.

</details>

---

## Installation, Updates &amp; Recovery

> Full step-by-step instructions and troubleshooting live in **[`docs/INSTALL_AND_RECOVERY.md`](./docs/INSTALL_AND_RECOVERY.md)**.

### What You Need
- **Audi MMI 3G+** running **`HN+R_US_AU_K0942_3`** (US) or **`HN+R_EU_AU_K0942_4`** (EU/RoW) (check `CAR → Setup MMI → Version information`).
- **Two FAT32 SD cards** (`<= 32 GB` recommended, unlocked):
  - **SD1 (Installer):** Either grab the **pre-built `.zip`** from the **Releases** page on the right (*easiest — no coding needed!*) **or** build locally using `mmi-java/build.ps1` (see [Building From Source](./docs/BUILDING_FROM_SOURCE.md)).
  - **SD2 (Glovebox Rescue Rollback):** Always keep this card in the glovebox!

### Quick Install Steps
1. Start the car (or keep on a steady battery maintainer) and let MMI finish booting.
2. Insert **SD1** into **SD Slot 1** and wait ~20–40 seconds. `run.sh` verifies every file CRC before touching flash, backs up stock `/lsd/lsd.sh`, installs to `/mnt/mediadisk/ds1gauges/`, and confirms completion. *(Optional `showScreen` displays progress PNGs; otherwise check `install-log.txt` on SD1.)*
3. Perform a **3-finger MMI reboot**: hold **`TONE` + `Center Knob` + `Top-Right Softkey`**, then release.
4. Remove **SD1** and insert a **blank FAT32 SD card** for datalogs and diagnostics.

### Built-In Safety &amp; Recovery Layers
- **Automatic 2-Strike Safe-Start Watchdog:** Two failed boots automatically suspend DS1 Gauges and boot stock MMI.
- **Green Engineering Menu (`CAR + MENU` → `DS1Gauges`):** Built-in actions to `Show Status`, `Enable / Re-Apply`, `Switch Back to Stock`, `Clear Safe-Start Suspended`, `Copy Diagnostic Logs to SD`, and `Full Factory Restore`.
- **SD2 Rescue Rollback Card:** Insert SD2 into Slot 1, wait ~15–20 seconds (check `rescue-log.txt`), and 3-finger reboot to restore 100% stock `/lsd/lsd.sh`, clean up `DS1Gauges.esd`, and restore any backed-up splash screens.
- **Wi-Fi OTA Updates:** Upload a new `ds1-gauges.jar` directly from your phone via `http://192.168.1.1:8080/update`.

---

## Building From Source &amp; QA

> Full build details live in **[`docs/BUILDING_FROM_SOURCE.md`](./docs/BUILDING_FROM_SOURCE.md)**.

Requires **Eclipse Temurin JDK 8** (`https://adoptium.net/temurin/releases/?version=8`) so compiled bytecode stays strictly **Java 1.4 (`v48.0`)** for IBM J9 2.3:

```powershell
# Compile, verify Java 1.4 + CDC 1.1 bytecode, run all unit & bridge tests, and stage dist/SD1 & dist/SD2
powershell -NoProfile -ExecutionPolicy Bypass -File mmi-java\build.ps1

# Run clean QA gates (no forbidden brands/stubs, pure LF, POSIX sh -n, copie_scr verify)
powershell -NoProfile -ExecutionPolicy Bypass -File mmi-java\tools\RunCleanQa.ps1
```

Optional user-supplied OEM files (never redistributed here; see [`mmi-java/tools/k0942-stock/README.md`](./mmi-java/tools/k0942-stock/README.md) and [`mmi-java/tools/bin/README.md`](./mmi-java/tools/bin/README.md)):
- `strings_*.data` (3 US or 14 EU/RoW locales) — enables patching the main-menu label `"Audi connect"` → `"DS1 Gauges"`.
- `showScreen` — displays full-screen `800×480` installer/rescue progress PNGs.
- `lsd.sh` — enables Gate 5 mock-car WSL QNX install/rollback simulation (`wsl-qnx-qa.sh`).

---

## Companion Docs &amp; Links

- **[`docs/GPS_DIY_GUIDE.md`](./docs/GPS_DIY_GUIDE.md)** — Complete hardware guide, BOMs, exact part numbers, `BE-880` + `SH-U09C` wiring, `u-center 2` setup, 3D-print settings, and sleep verification
- **[`docs/INSTALL_AND_RECOVERY.md`](./docs/INSTALL_AND_RECOVERY.md)** — Step-by-step SD1 install, OTA updates, Green Engineering Menu, Watchdog, and SD2 Rescue Rollback
- **[`docs/BUILDING_FROM_SOURCE.md`](./docs/BUILDING_FROM_SOURCE.md)** — JDK 8 build workflow, optional OEM file placement, QA gates, and architecture overview
- **[`docs/MONITORS_AND_ECU_NOTES.md`](./docs/MONITORS_AND_ECU_NOTES.md)** — Dynamic `monitors*.csv` handling, `Gbx_stGearLvr` note, D4 vs C7 platform matrix, and adding new ECU Launch Control definitions
- **[`hardware/gps-enclosures/`](./hardware/gps-enclosures/)** — Ready-to-print STLs, STEPs, parametric Build123d Python scripts, and wiring diagrams
- **[`LICENSE`](./LICENSE)** · **[`NOTICE.md`](./NOTICE.md)** · **[`CHANGELOG.md`](./CHANGELOG.md)** · **[`CONTRIBUTING.md`](./CONTRIBUTING.md)**

---

## Support the Project

This project is **100% free** for the Audi D4 community and will never be put behind a paywall. If the gauges, launch control, dyno, or drag timer added something fun to your car and you'd like to say thanks, you can buy me a coffee (no account required — card, Apple Pay, and Google Pay accepted):

<p align="left">
  <a href="https://buymeacoffee.com/dj1988" target="_blank" rel="noopener noreferrer">
    <img src="https://cdn.buymeacoffee.com/buttons/v2/default-yellow.png" alt="Buy Me A Coffee" height="48" />
  </a>
</p>

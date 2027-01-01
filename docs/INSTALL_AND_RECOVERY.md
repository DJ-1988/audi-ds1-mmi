# Installation, OTA Updates &amp; Recovery Guide

Always read compatibility and safety notices in [`README.md`](../README.md) and [`NOTICE.md`](../NOTICE.md) before installing.

---

## 1. Prerequisites

1. **Check Your MMI Firmware Train:**
   - On the MMI: **`CAR → Setup MMI → Version information`**.
   - **Required train:** **`HN+R_US_AU_K0942_3`** (US) or **`HN+R_EU_AU_K0942_4`** (EU/RoW).
   - Older US/EU trains (`P0566`, `P0609`, `K0715`, `K0814`, `K0900`, `K0770`), non-`_4` EU `K0942_3`, and unaudited EU `P1001` are safely blocked (`wrong_fw.png`). Other region trains (`HN+R_JP_*`, etc.) and 3G High (`HNav`) are safely blocked (`wrong_hw.png`).
2. **Prepare Two FAT32 SD Cards** (`<= 32 GB` recommended, write-protect lock switch **OFF / unlocked**):
   - **Option A — Easy Pre-Built Download (Recommended, No Coding Needed):**
     - Open **[Releases](https://github.com/DJ-1988/audi-ds1-mmi/releases/latest)** (on the right side of the GitHub page) and download **`Audi-D4-DS1-MMI-V6.96-Cleanroom-SD-Cards.zip`**.
     - Right-click → **Extract All...**, then copy the files **inside `SD1-Installer\`** to the root of **`SD1`** and the files **inside `SD2-Rescue-Rollback\`** to the root of **`SD2`**.
     - *(Top level of each SD card must show `copie_scr.sh` directly — NOT nested inside a folder!)*
   - **Option B — Build From Source (Optional):** Build via `mmi-java/build.ps1` → copy the contents of `dist/SD1/` to **`SD1`** and `dist/SD2/` to **`SD2`**.
   - **Keep `SD2` in your glovebox permanently.**
   - *(Note: The pre-built download contains zero copyrighted Audi files, so the install runs cleanly in log-only mode — check `SD1:\install-log.txt` — and the main-menu entry stays labeled `"Audi connect"`. Optional self-supplied OEM files only affect the `"DS1 Gauges"` menu label and install progress banners.)*
3. **Optional Visual Progress Screens:** If you supplied your own `showScreen` binary in `mmi-java/tools/bin/` before building, the MMI displays `800×480` status cards during install and rescue. Without `showScreen`, installation runs silently and writes full progress to `install-log.txt` (or `rescue-log.txt`) on the SD card.
4. **Keep Your DS1 Firmware Up to Date:** Follow the official Dyno Spectrum DS1 User Manual at [dynospectrum.com](https://www.dynospectrum.com) (tested on OBD App **`1657`**). Tap **`Release DS1`** on the MMI before updating. If you update through a mobile hotspot and **`http://ds1.local`** won't open, ensure the hotspot is **2.4 GHz**, look up the DS1's assigned IP address in your hotspot's **Connected Devices** list (or via a LAN IP scanner / second device on that hotspot), and open **`http://<DS1-IP>`** directly in your browser.

---

## 2. First-Time Installation (or Major SD Update)

1. Start the engine (or connect a stable battery charger/maintainer). Let the MMI fully finish booting (~60 seconds).
2. Insert **`SD1`** into **SD Slot 1**.
3. Wait **20–45 seconds** without removing the card or turning off the ignition.
   - `run.sh` checks card writability and **CRC-verifies every single file** in `payload/manifest.txt` *before* touching flash or HDD.
   - It verifies hardware (`MMI3GP`, `HN+R_US_AU_K0942_3` or `HN+R_EU_AU_K0942_4`, `HMISystemD4/9088.png`, stock `lsd.sh`).
   - It backs up genuine factory `/lsd/lsd.sh` to `/lsd/lsd.sh.factory`, `/mnt/efs-persist/ds1gauges/`, and `SD1`.
   - It migrates any existing `ds1_a8.conf` settings so updates preserve your gauge slots, map labels, alerts, and calibration factor.
   - It copies and CRC-verifies `/mnt/mediadisk/ds1gauges/` and installs the watchdog wrapper + `DS1Gauges.esd`.
4. Once complete (`step2.png` or after ~45 s in log-only mode), perform a **3-finger MMI reboot**:
   - Hold **`TONE` + `Center Knob` + `Top-Right Softkey`** together until the screen goes black, then release.
5. Remove **`SD1`** and insert a **blank FAT32 SD card** for datalogs and diagnostics. *(If you leave `SD1` inserted by mistake, it is idempotent — it performs zero flash/HDD writes and exits cleanly.)*

> **Tip:** Check `SD1:\install-log.txt` anytime on your PC to see exact CRC checks, hardware train detection, and backup locations.

---

## 3. Over-the-Air (OTA) Updates via Phone Wi-Fi

Once installed, routine `ds1-gauges.jar` updates don't require pulling an SD card:

1. Connect your phone to the MMI's Wi-Fi hotspot (`192.168.1.1`).
2. Open **`http://192.168.1.1:8080/update`** in your phone browser.
3. Upload the newly built `ds1-gauges.jar` file.
4. Perform a **3-finger MMI reboot** (or restart the ignition through a full sleep cycle).

*(Note: Full installer updates that modify shell scripts, `DS1Gauges.esd`, or baked PNG assets should still be applied via `SD1`.)*

---

## 4. Green Engineering Menu (`DS1Gauges`)

Hold **`CAR` + `MENU`** for ~5 seconds to open the Green Engineering Menu (if enabled on your MMI), then select **`DS1Gauges`**:

| Menu Action | What It Does |
| :--- | :--- |
| **Show Status &amp; Safe-Start State** | Shows install flags, watchdog counter, and active mode |
| **Enable / Re-Apply DS1 Gauges** | Re-stages images, wrapper, and enables `ds1gauges.on` |
| **Switch Back to Stock Factory Mode** | Cleanly disables DS1 Gauges without deleting saved settings |
| **Clear Safe-Start Suspended Flag** | Resets the 2-strike watchdog after fixing a crash condition |
| **Copy Diagnostic Logs to SD Card** | Copies internal boot/runtime logs to the inserted SD card |
| **Full Factory Restore (`/lsd/lsd.sh`)** | Restores untouched stock `/lsd/lsd.sh` immediately |

---

## 5. Automatic 2-Strike Safe-Start Watchdog

- Every custom HMI boot places a `boot.marker` and clears it only after successful initialization (`boot.ok`).
- If custom boot fails **twice in a row**, the wrapper automatically writes `suspended`, restores factory startup behavior, and boots **100% stock MMI** on the next startup — **no SD card needed**.
- To retry after a safe-start suspension, insert `SD1` once (arms a retry token) and insert it a second time during the same power cycle to re-apply with 1-strike protection.

---

## 6. Full Factory Rollback Using `SD2` (Rescue Card)

If you ever want to completely uninstall or recover from a bad update:

1. Boot the MMI (or turn ignition ON).
2. Insert **`SD2`** into **SD Slot 1** and wait **15–20 seconds**.
   - `sd2-rescue-run.sh` removes all `*.on` boot flags and safe-start markers.
   - Restores genuine stock `/lsd/lsd.sh` from backup with CRC verification.
   - Removes `/mnt/efs-system/engdefs/DS1Gauges.esd`.
   - Restores any backed-up stock splashscreens.
   - Writes full verification output to **`SD2:\rescue-log.txt`**.
3. Remove **`SD2`** and perform a **3-finger reboot** (`TONE` + `Center Knob` + `Top-Right Softkey`).

---

## 7. Quick Troubleshooting

| Symptom | Check First |
| :--- | :--- |
| `wrong_hw.png` | Verify train is US `HN+R_US_AU_*` or EU/RoW `HN+R_EU_AU_*` (`MMI 3G+`), not `3G High` (`HNav`) or another region. |
| `wrong_fw.png` | Upgrade MMI firmware to `HN+R_US_AU_K0942_3` (US) or `HN+R_EU_AU_K0942_4` (EU/RoW) before retrying (`P1001` is blocked pending offline audit). |
| `failed.png` / CRC error | Unlock SD card switch, re-format FAT32, re-copy `dist/SD1/`, inspect `install-log.txt`. |
| Can't connect phone to DS1 web UI | Tap **`Release DS1`** in DS1 &amp; Logging settings (DS1 allows only 1 Wi-Fi client). |
| DS1 locked up on boot / won't reconnect after a short stop (no LEDs lit) | DS1 hardware can be sensitive to repeated short ignition / Wi-Fi cycles despite MMI-side shutdown and radio-silence hardening. **Unplug the DS1 from the OBD-II port and plug it back in** to power-cycle it cleanly, and keep DS1 firmware updated per the official Dyno Spectrum guide at [dynospectrum.com](https://www.dynospectrum.com). |
| Can't reach DS1 after connecting it to a phone hotspot to update (`http://ds1.local` fails) | Tap **`Release DS1`** on the MMI first, make sure the hotspot is **2.4 GHz**, follow the official DS1 guide at [dynospectrum.com](https://www.dynospectrum.com), and find DS1's assigned IP in your hotspot's connected-devices list (or via a LAN IP scanner on that same hotspot) to connect directly to **`http://<DS1-IP>`**. |
| No CSV logs saving | Ensure a writable, unlocked FAT32 SD card is in Slot 1 (`DS1_logs/` folder). |
| USB GPS shows `USB Wait (/dev/sergps1)` | Test AMI cable with a FAT32 MP3 flash drive; confirm exact chip mode (`FTDI` vs `CP2102` vs `u-blox`). |
| Self-Diag log enabled but no new file | Enable Self-Diag in Settings, keep an unlocked FAT32 SD card inserted, wait for clean MMI boot/shutdown. |

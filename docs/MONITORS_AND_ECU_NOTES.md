# DS1 Monitors CSV, Telemetry Alignment &amp; ECU Platform Notes

## 1. Active `monitors*.csv` Filename Independence

**The MMI works with ANY DS1 monitors filename** — stock `monitors.csv`, renamed `monitors_custom.csv`, or any custom name configured in DS1's *Custom logging → monitors.csv file* box.

- When the MMI connects and sends `ds2start`, **DS1 itself** parses whichever monitors file is currently active and transmits the full JSON channel schema (`var`, `name`, `metric_unit`, `raster`, `byte_offset`, `byte_size`, `bit_mask`, `bit_offset`, `signed`, `metric_scaler`, `metric_offset`).
- The MMI resolves all telemetry channels dynamically from that JSON schema once per connection (`Ds1Protocol.resolveChannelRefs()`) — zero hardcoded DS1 RAM addresses (`0xD00xxxxx`) for telemetry and zero extra HTTP fetches.
- The only place `"monitors.csv"` is mentioned in Java is `Ds1State.findSafeEthanolScriptPath()`, which strictly requires `Info == "Ethanol manual set"` on `/worm/*.csv` scripts anyway.

---

## 2. Optional Custom Channels

All core gauges work with stock Bosch MED17.1.1 variable names (`nmot_w`, `psrg_w`, `pu_w`, `gangi`, `wkrv..wkrv_8`, `lamsoni_w`, `prroh_w`, `pbkist_w`, `toel`, `tmot`, `tans`, `wped_w`, `rl_w`, `wdkba`, `VehV_vWhl*`, `Com_aLng`, `Com_pBrk`, `tfst`, `mapswitch`, `ethanolpercent`).

A few optional enhancements light up automatically when present in your DS1 monitors file (and degrade gracefully to `--` / `NaN` when absent):

| Channel | Used For | Note |
| :--- | :--- | :--- |
| **`Gbx_stGearLvr`** | Shift Light **`Auto Manual Detection`** (`0x0E = Manual M`) | On `4H0906014L__0005`, this was custom-added to `monitors_custom.csv`. Without it, `Mini Top` and `Mini Bottom` work with stock `monitors.csv`. |
| `Tra_trqGbxPrtLim_mp` | Launch Monitor — TCU torque limit readout | Optional diagnostic telemetry |
| `Tra_trqInMax_mp` | Launch Monitor — ECU torque max readout | Optional diagnostic telemetry |
| `Tra_trqPrtIn_mp` | Optional effective torque limit | Optional diagnostic telemetry |
| `pvdg1_w` | Pre-throttle boost PSI readout | Optional diagnostic telemetry |
| `rlsol_w` | Load target % readout | Optional diagnostic telemetry |

### Enabling `Gbx_stGearLvr` (Manual-Mode Shift Light)

<p align="center">
  <img src="./images/monitors_custom_excel_example.png" width="800" alt="Microsoft Excel example showing the exact Gbx_stGearLvr row across Columns A through R for monitors_custom.csv" />
</p>

Verified **`4H0906014L__0005`** (US Audi A8 D4 4.0T `CEUA`) row to append to a copy of your stock `monitors.csv` saved as **`monitors_custom.csv`** (`CSV (Comma delimited) (*.csv)`, never `.xlsx`):

```csv
Gbx_stGearLvr,Gear lever state(Gbx_stGearLvr),-,-,0,0,0xD00107A1,1,1,1,0,1,0,1,0xFFFFFFFF,0,1,0
```

- **ECU Box-Code Warning:** `0xD00107A1` (Column `G`) is specific to **`4H0906014L__0005`**. On any other ECU software revision (S8, facelift D4, EU/RoW, or C7), first `Ctrl+F` your stock `monitors.csv` for `Gbx_stGearLvr` (if present, set Column `Q` `Log mask` = `1`); otherwise verify your box code's RAM address via Dyno Spectrum / A2L before adding it.
- **DS1 Settings Activation:** Upload `monitors_custom.csv` in DS1's **`File`** tab, then in DS1's **`Settings`** tab enter **`monitors_custom.csv`** *(without `/spiflash/`)* and set **Log Mask** away from default `3` while keeping bits `1` + `2` active (e.g., **`19`** = `1+2+16` or **`4115`** = `1+2+16+4096`) so `Gbx_stGearLvr`, `toel` (Oil Temp, mask `2`), and `Com_pBrk` (Brake Pressure, mask `2`) all continue streaming.

---

## 3. Platform Compatibility: D4 vs. C7

- **D4 A8 / S8 (`4H0906014*`, ZF 8HP55A, US `HN+R_US_AU_K0942_3` &amp; EU/RoW `HN+R_EU_AU_K0942_4`):**
  - Installer checks pass natively (`MMI3GP`, `HN+R_US_AU_K0942_3` or `HN+R_EU_AU_K0942_4`, `HMISystemD4/9088.png`).
  - EU/RoW `HN+R_EU_AU_K0942_4` passed full 6-point offline firmware verification (`6,037/6,038` J9 classes, `1,020/1,020` `HMISystemD4` PNGs, all `14` language tables, and `343/345` `ifs-root` binaries identical); community in-car confirmation is welcomed. EU `P1001` remains blocked pending audit.
  - Launch Control Bank 1 RAM writes are **strictly allow-listed to `4H0906014L__0005` only**.
- **Pre-Facelift US &amp; EU/RoW 2013–2015 C7 S6 / S7 / RS7 (`HN+R_US_AU_K0942_3` / `HN+R_EU_AU_K0942_4`):**
  - Uses the same `MU9411` base train and shares `HMISystemD4`, so the installer checks match, **but real-car C7 testing has NOT been completed yet** (verify keypad bindings and `Gbx_*` channel names before relying on it; always keep the SD2 rescue card handy).
  - **Currently disabled / ECU-specific on C7:**
    - **Launch Control (Disabled):** Locked off by the `4H0906014L__0005` ECU allow-list. **C7 S6 / S7** uses the **DL501 DSG** transmission (`4G0906014B__XXXX` / `4G0906014E__XXXX` ECU families) — **not** the ZF 8HP55A — so ZF `MRESLC` + `Tra_swtTrqPrtInCAN_C` launch writes must **never** be enabled on a DSG car. **C7 RS7 (2014–2015)** (`4G0906560*__XXXX` + ZF 8HP55A) also has different TriCore RAM calibration offsets requiring per-box-code `.xdf` verification.
    - **Shift Light `Auto Manual Detection` (`Gbx_stGearLvr == 14`) &amp; Gearbox Oil Temp (`Gbx_tOilConv`):** Depend on ECU-specific channel names / RAM addresses (DL501 DSG may report different selector/temp variables; missing channels degrade cleanly to `--`, and `Mini Top` / `Mini Bottom` shift lights still work out of the box).
  - **Want C7 (or another D4 A8/S8 ECU box code) enabled?** Open a **GitHub Issue** with your ECU box code and share your DS1 `monitors.csv` + box-code `.xdf` *(do not commit copyrighted `.xdf` or `.bin` files directly into PRs)* — we can audit your channels and calibration addresses to either add safe per-box-code support here or create a dedicated **C7-specific revision**, whichever makes more sense.
- **2005–2011 A6 C6 (`HNav` 3G High / MMI 2G) &amp; 2016–2018 C7.5 Facelift (`MIB2`):** Different hardware &amp; OS — incompatible.

---

## 4. Safety Rule for Adding New Launch Control ECU IDs

TriCore RAM calibration addresses (`0x803xxxxx`) shift between software revisions. Any PR proposing Launch Control support for another ECU box code MUST:
1. Match the exact `VER.obdInfo` string (`<ECU_PART>__<SW_REV>`).
2. Derive addresses strictly from that revision's verified calibration definition (`.xdf` — **do NOT commit the `.xdf`!**).
3. Enforce strict value clamps before constructing `OP_BIN` frames (mirroring the `0` or `48..70` clamp on `4H0906014L__0005`).
4. Add unit tests in `A8D4SelfTest.java` verifying exact bytes and out-of-range rejection.

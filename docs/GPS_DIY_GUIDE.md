# Complete DIY External GPS Build Guide

This guide covers every GPS configuration supported by **DS1 Gauges (V6.96)** on Audi MMI 3G+ (`HN+R_US_AU_K0942_3` &amp; `HN+R_EU_AU_K0942_4`), including exact part numbers, wiring diagrams, `u-center 2` configuration, 3D-printable ASA/ABS enclosures, and the 1-time battery-sleep verification test.

---

## 1. Which Option Should You Choose?

| Option | Best For | Update Rate | Total Est. Cost (USD) | Wiring Needed | MMI Setting |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **A. Built-in Car GPS + ECU Wheel/IMU** | Free zero-hardware baseline | `1 Hz` GPS + ABS wheels | `$0` | None | `Off` (`Cal: Auto/Car`) |
| **B. Beitian `BE-880` + DSD TECH `SH-U09C`** *(Recommended)* | Proven, road-tested 10 Hz hardwired setup | **`10 Hz`** | `~$25–$35` + AMI cable | 4 push-on Dupont wires (no soldering) | **`AMI USB`** *(auto-detected)* |
| **C. Beitian `BE-880`/`BN-880` + `CP2102`/`CP2102N`** | Lowest-cost hardwired build | **`10 Hz`** | `~$20–$32` + AMI cable | 4 wires (Adafruit `#5335` needs header solder) | **`AMI USB`** *(auto-detected)* |
| **D. Native USB u-blox (`NEO-M9N` / `M8`)** | Single-cable plug-and-play, up to 25 Hz | **`10–25 Hz`** | `~$70–$175` + AMI cable | None | **`AMI USB`** *(auto-detected)* |
| **E. DIY Wi-Fi (`MAX-M10S` + `XIAO ESP32C3`)** | If your AMI port is already occupied | **`10 Hz`** | `~$58–$75` | 4 soldered wires + ESP32 sketch | **`Wi-Fi` (`:10110`)** |

---

## 2. Required OEM Cable (All Hardwired USB Options B, C, D)

Audi discontinued new dealer stock of the MMI 3G+ **AMI-to-USB-A data cable**, so buy a **genuine used OEM cable** (eBay, US auto-salvage seller):

- **Exact Audi Part Numbers:** **`4F0051510Q`**, **`4F0051510AB`**, or **`4F0051510G`**

> **Avoid cheap aftermarket "charging" cords.** Many omit the `D+`/`D-` data pins or the AMI ID sense resistor.
>
> **30-Second Cable Verification Test:** Plug a **FAT32 USB flash drive** containing an MP3 into the AMI cable and open **`MEDIA → Source → Audi Music Interface`**. If the MMI reads the files, your cable carries true USB 2.0 host data and will work with USB GPS. *(Note: the same warning applies to aftermarket AMI-to-USB-C cables — many wire analog AUX instead of USB data.)*

---

## 3. Option B (Recommended &amp; Road-Tested): Beitian `BE-880` + DSD TECH `SH-U09C` (FTDI)

Tested on real road drives in V6.68/V6.69: locked in ~3 seconds and held steady **`10 Hz` / 12 satellites** for 25+ minutes with zero dropouts and zero QNX USB errors.

### Exact Parts List
| Part | Recommended Model | Part # / ASIN | Est. Price | Notes |
| :--- | :--- | :--- | :--- | :--- |
| **GNSS Module** | **DIYmalls / Beitian `BE-880`** (u-blox `M10050`) | Amazon **`B0BTM5N5GS`** | `$15–$22` | Onboard Flash + backup battery, `28×28×11 mm`, `25×25 mm` ceramic patch. Includes 6-pin Dupont cable. |
| *(Alt M10, no compass)* | **Beitian `BE-220`** | Search `Beitian BE-220` | `$12–$18` | `22×20×6 mm`, onboard Flash, 4 wires only (smaller patch antenna). |
| *(Alt M8 fallback)* | **Geekstory / Beitian `BN-880` (4M Flash)** | Amazon **`B078Y6323W`** or RaceDayQuads **`RDQ BN-880`** | `$20–$25` | Older M8030 chip, proven 10 Hz, 4M Flash. |
| **USB-to-TTL Bridge** | **DSD TECH `SH-U09C`** (genuine FTDI `FT232RL`) | Amazon **`B07BBPX8B8`** | `$10–$15` | `VID 0x0403 / PID 0x6001` — exact match for K0942_3 `devc-serusb`. |
| *(Cased alt)* | **DSD TECH `SH-U09C2`** | Amazon **`B07TXVRQ7V`** | `$12–$16` | Same `FT232RL` chip in a housing. |

### Exact Wiring Table (`BE-880` + `SH-U09C`)

![Assembly Diagram](./images/beitian_be880_shu09c_assembly_diagram_v2.png)
![Close-Up Wiring Diagram](./images/beitian_be880_shu09c_wiring_closeup_v2.png)

> **CRITICAL VOLTAGE TRICK:**
> - The `BE-880` wants **`5V` power on `VCC`** (`3.6–5.5 V` rated), **but its `TX`/`RX` UART pins are `3.3V` TTL logic (not 5V tolerant)**.
> - Setting `SH-U09C`'s **`J3` jumper cap to `3.3V`** locks `TXD`/`RXD` safely to `3.3V` logic **and** leaves the **`5V` male pin on `J3` open** — connect `BE-880 VCC` to that open `5V` pin on `J3` for full USB `5V` power + safe `3.3V` logic with zero extra parts!

> **CRITICAL WIRE COLOR WARNING:** Tested `BE-880` harnesses do **NOT** follow Red = 5V / Black = GND. Always verify the silkscreen letters **`C / V / R / T / G / D`** right next to the white PCB connector!

| `BE-880` Silkscreen | Signal | Typical Harness Color *(verify yours!)* | Connect To on `SH-U09C` *(`J3` cap on `3.3V`)* |
| :--- | :--- | :--- | :--- |
| **`C`** | `SCL` (compass) | Blue | Leave unconnected (insulate/tuck) |
| **`V`** | `VCC` (`5V` in) | Yellow | **Open `5V` pin on side `J3` jumper block** *(remove plastic sleeve, bend crimp flat, heat-shrink/tape)* |
| **`R`** | `RX` (GPS in) | Red | Rear header **`TXD`** *(only needed for PC setup)* |
| **`T`** | `TX` (GPS out) | Green | Rear header **`RXD`** |
| **`G`** | `GND` | White | Rear header **`GND`** |
| **`D`** | `SDA` (compass) | Black | Leave unconnected (insulate/tuck) |

Leave `SH-U09C` rear header `VCC`, `RTS`, and `CTS` unconnected.

### One-Time PC Configuration (`u-center 2`)
Plug the wired assembly **directly** into a Windows PC data USB port (make sure the metal USB-A plug seats fully so `D+`/`D-` connect) and open **u-blox `u-center 2`** (for `M10` chips like `BE-880`):

1. Connect at **`115200 bps`** (try `38400 bps` if blank — batches vary).
2. Configure these `CFG-VALSET` keys to **ALL 3 layers (`RAM + BBR + Flash`)**:
   - `CFG-UART1-BAUDRATE` = **`115200`**
   - `CFG-RATE-MEAS` = **`100 ms`** (`10 Hz`), `CFG-RATE-NAV` = **`1`**
   - `CFG-NAVSPG-DYNMODEL` = **`4` (`Automotive`)**
   - Keep **ON (`1`)**: **`$GNRMC`** and **`$GNGGA`**
   - Turn **OFF (`0`)**: `$GNVTG`, `$GNGSA`, `$GNGLL` (cuts SH-4A serial load cleanly)
   - **`$GNGSV` (Optional):** Leave **ON at `1 Hz`** (rate divider `10` at `10 Hz`) if you want live **C/N0 `dB-Hz` signal quality gating** on Drag Timer's `Sig: XX sat | Good / Bad` readout. Turning `$GNGSV` **OFF** still works cleanly using `$GNGGA` satellite count + `HDOP`.
3. Cold-reset / unplug and replug, then verify `$GNRMC` and `$GNGGA` still arrive at exact `.10 s` intervals (`~10 Hz`).
4. In the MMI: **Tools → Drag Timer → External GPS Source = `AMI USB`**, **Baud = `Auto` (or `115200`)**. The MMI automatically detects `FTDI`, `CP2102`, or native `u-blox` and remembers your working chipset for instant future boots.

*(For older M8 chips like **`BN-880`**, use legacy **`u-center v1`** and save via `UBX-CFG-CFG` to BBR + Flash.)*

### 3D-Printable Enclosure (`usb-be880-shu09c`)
![Interior Preview](./images/beitian_be880_shu09c_interior_preview.png)

- **Files:** [`hardware/gps-enclosures/usb-be880-shu09c/`](../hardware/gps-enclosures/usb-be880-shu09c/)
  - `beitian_be880_shu09c_print_plate.stl` (1-click plate: base upright + lid flat, zero supports)
  - `beitian_be880_shu09c_base.stl`, `beitian_be880_shu09c_lid.stl`, `.step`, `build_beitian_adafruit_enclosure.py`
- **Envelope:** `113.0 × 45.0 × 19.0 mm`, tool-less 4-tab snap-fit, zero screws/metal near the patch antenna, keeps the clear `SH-U09C` plastic shell **ON**. *(Includes **Lid v3** full-clearance ceiling: hanging retention ribs removed and `-X` dust lip notched `30.4 mm` wide across the entire `BE-880` bay.)*
- **Print Settings:** **ASA or ABS** (*never PLA — cabin heat warps it!*), `0.4 mm` nozzle, `0.2 mm` layers, `4–6` perimeters, **zero supports**.
- **Fitment Note:** Test-fit your AMI cable's female USB-A boot into the `+X` shroud pocket (`19.6 × 11.8 × 1.2 mm`) to verify full pin seating before snapping shut permanently.

---

## 4. Option C (Lowest Cost): Beitian `BE-880` / `BN-880` + `CP2102` / `CP2102N`

- **GNSS Module:** **`BE-880`** (`B0BTM5N5GS`), **`BN-880`** (`B078Y6323W` or `RDQ BN-880`), **`BN-220`**, or 25 Hz **`Matek M9N-5883`**.
- **USB-to-TTL Bridge (`0x10c4:0xea60`):**
  - **Adafruit `CP2102N Friend` (`#5335`)** — https://www.adafruit.com/product/5335 *(headers ship unsoldered; fits our compact enclosure below)*
  - **HiLetgo `CP2102`** — Amazon ASIN **`B01N47LXRA`** (Micro-USB) or **`B00LODGRV8`** (direct USB-A plug)
  - **BetaFPV ExpressLRS Recovery Dongle** (`CP2102`, USB-C)
- **MMI Setting:** **`AMI USB`** *(auto-detected)*, Baud = `Auto` (or `115200`).
- **3D-Printable Enclosure (for `Adafruit #5335`):** [`hardware/gps-enclosures/usb-be880-cp2102n/`](../hardware/gps-enclosures/usb-be880-cp2102n/).

---

## 5. Option D (Plug-and-Play, Up to 25 Hz): Native USB u-blox Receivers

Zero soldering or bridges — plug directly into the OEM AMI-to-USB cable using a standard USB data cord.

| Model | Chipset / Rate | Antenna | Notes |
| :--- | :--- | :--- | :--- |
| **SparkFun `GPS-15733`** (DigiKey `1568-15733-ND`) | `NEO-M9N` / **`25 Hz`** | Built-in chip antenna | Single USB-C cable, onboard Flash, best hassle-free value |
| **SparkFun `GPS-17285`** | `NEO-M9N` / **`25 Hz`** | Edge SMA jack | Pair with `1559–1610 MHz` active SMA puck (e.g., **Pulse `GNSSMMSMA`**) |
| **SparkFun `GPS-15712`** | `NEO-M9N` / **`25 Hz`** | U.FL jack | Needs U.FL-to-SMA pigtail + active SMA antenna |
| **GNSS.store / Eltehs `ELT0103`** | `NEO-M9N` / **`25 Hz`** | Built-in IP67 puck | Weatherproof housing, native USB |
| **Navilock `NL-8002U` (`62523`) / `NL-8004U`** | `u-blox M8` / `10 Hz` | Built-in puck | EU brand (higher US import pricing) |
| **Genuine `VK-162` (u-blox M8)** | `u-blox M8` / `10 Hz` | Built-in puck | Avoid cheap `u-blox 7` look-alike clones |

- **MMI Setting:** **`AMI USB`** *(auto-detected; binds `vid=0x1546, module=cdc` automatically)*.
- **Rate Init Option:** Default **`Flash`** (read-only — never overwrites your `u-center` Flash config). Optional RAM-only **`10 Hz`** / **`25 Hz`** UBX `CFG-RATE` init is available for BBR-only M8 units.

### Chips to AVOID on Audi MMI 3G+ (`K0942_3`)
- **`CH340` / `CH341`** — no QNX driver in firmware.
- **`Prolific PL2303`** (`0x067b:0x2303`) — intercepted by stock `/etc/umass-enum_def.cfg` pointing to a missing driver.
- **`FTDI FT231X` (`0x6015`) &amp; `FT232H` (`0x6014`)** — absent from the 2011 `devc-serusb` VID table (only `0x6001` FT232R and `0x6010` FT2232 are supported).
- **HGLRC `M100-5883` / `M100 Mini`** — FPV drone modules lacking onboard Flash + backup battery and using tiny `15×15 mm` patch antennas (poor cabin lock under acoustic/IR windshields).

---

## 6. Option E (Wireless Fallback): DIY Wi-Fi NMEA Bridge (`:10110`)

Use this only if your AMI port is unavailable (e.g., occupied by an audio/CarPlay box). Streams plain-text NMEA-0183 (`$GNRMC`/`$GNGGA`/`$GNVTG`) over **UDP or TCP port `10110`** to the MMI's Wi-Fi AP (`192.168.1.1:10110`).

### Exact Parts List (`~$58–$75`)
| Component | Recommended Part | Est. Price | Notes |
| :--- | :--- | :--- | :--- |
| **GNSS Receiver (`10 Hz`)** | **7Semi `MAX-M10S` Breakout (SMA + U.FL)** or **SparkFun `GPS-18037`** | `$28` / `$46` | Both have RTC backup cell + **direct edge SMA jack** (no U.FL pigtail needed). |
| **Wi-Fi MCU** | **Seeed Studio `XIAO ESP32C3`** *(unsoldered!)* | `~$5.50` | Includes stick-on `2.4 GHz` U.FL Wi-Fi antenna (avoid `-1U` devkits that omit it). |
| **Active GNSS Antenna** | **`1559–1610 MHz` Magnetic SMA Puck (`3 m` coax)** (e.g., **Pulse `GNSSMMSMA`**) | `$10–$18` | Multi-constellation GPS+Galileo+GLONASS (avoid GPS-only `1575 MHz` antennas). |
| **Power** | `12V→5V` USB-C Dashcam Hardwire Kit (`2A–3A`, Add-a-Fuse) | `$10–$13` | Wired to switched ACC fuse. |
| **Hardware** | `4× M3×10 mm` SHCS + `4× M3×5×4 mm` brass heat-set inserts + `24–28 AWG` wire | `$5–$8` | Vibration-proof automotive box. |

**4-Wire Pinout (`3.3V` ONLY — never wire `5V` to `3V3`):**
- `XIAO 3V3` → `MAX-M10S 3V3 / VCC`
- `XIAO GND` → `MAX-M10S GND`
- `XIAO D6 / TX (GPIO 21)` → `MAX-M10S RX`
- `XIAO D7 / RX (GPIO 20)` → `MAX-M10S TX`

**3D-Printable Enclosure (`wifi-max-m10s-xiao`):**
![Wi-Fi Enclosure Views](./images/audi_mmi_gps_enclosure_assembly_views.png)
- Files: [`hardware/gps-enclosures/wifi-max-m10s-xiao/`](../hardware/gps-enclosures/wifi-max-m10s-xiao/) (`82 × 54 × 22 mm`, ASA/ABS, zero supports).

*Commercial Wi-Fi alternative:* **SparkFun RTK Postcard** or **Digital Yacht `GPS160` + `YDWN-02`**. Note that the cheaper `WLN10SM` defaults to UDP port `2000` (not `10110`).

---

## 7. One-Time Battery-Sleep Verification Test (AMI USB)

The Audi A8 D4 `J794` MMI unit cuts `5V` to the AMI port roughly **10–15 minutes** after locking the car (`~60 mA` @ `5V` during standby — negligible on the AGM battery). Do this quick test once after installing:

1. Plug your USB GPS into the AMI port where you can see the LED view holes through a window.
2. **Lock the car** and walk away with the key fob (so KESSY doesn't wake the bus).
3. Return in **15–20 minutes** *without* the key fob and look at the LEDs:
   - **LEDs completely OFF:** AMI `5V` cut cleanly and the MMI went to sleep — safe to leave plugged in permanently.
   - **LEDs still ON/flashing past 20 min:** Unplug when parked and check whether serial activity is keeping `J794` awake.

*(Because `BE-880` / `M9N` settings live in **onboard Flash**, daily power cuts never wipe your `10 Hz` config.)*

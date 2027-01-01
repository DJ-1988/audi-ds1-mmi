"""
Parametric 2-piece tool-less snap-fit automotive FDM enclosure (ABS/ASA, zero supports) for:
  - Beitian BE-880 GNSS module (28.0 x 28.0 x 11.0 mm, M10050 + Flash, 6-pin 1.25 mm connector)
  - DSD TECH SH-U09C FTDI FT232RL USB-to-TTL adapter WITH CLEAR PLASTIC SHELL ON
    (verified from DSD TECH dimensioned photos: 55.9-57.0 x 22.9 x 10.2 mm shell body,
     ~12.5-13.3 mm protruding male USB-A plug, ~7.0 mm rear 6-pin header pins,
     horizontal side-exit J3 voltage jumper 13.3-23.8 mm behind shell front face)
Compact centered Option 1 layout: 113.0 x 45.0 x 19.0 mm (fits stock 14 mm female Dupont plugs).
Zero screws, zero heat-set inserts, 100% metal-free around the ceramic patch antenna.
"""
from pathlib import Path
from build123d import (
    Align,
    Box,
    BuildPart,
    BuildSketch,
    Compound,
    Cylinder,
    Location,
    Locations,
    Mode,
    Plane,
    Polygon,
    Rot,
    add,
    chamfer,
    export_step,
    export_stl,
    extrude,
    fillet,
)

# --- Compact Centered Automotive Dash-Pod Envelope (mm) ---
OUTER_L = 113.0       # X: -56.5 .. +56.5
OUTER_W = 45.0        # Y: -22.5 .. +22.5
BASE_H = 14.5         # Z: 0.0 .. 14.5
LID_H = 4.5           # Z: 14.5 .. 19.0 (Total height = 19.0 mm)
WALL = 2.6            # ~6 perimeters at 0.4 mm nozzle
FLOOR = 2.4           # Flat un-chamfered underside for bed adhesion & 3M VHB / Velcro
ROOF = 1.6            # Thin RF-transparent ABS/ASA ceiling (underside Z = 17.4 mm)
OUTER_FILLET_R = 3.5
INNER_FILLET_R = 1.5
TOP_CHAMFER = 0.7

# --- 4 Cantilever Snap-Fit Tabs & Recessed Side Catch Windows ---
# Clears J3 jumper notch (X = +26.5 .. +44.5) and diamond vents (X = -10.0, +2.0)
SNAP_XS = (-28.0, 20.0)
SNAP_TAB_W = 10.0         # Along X
SNAP_WIN_W = 11.2         # 0.6 mm clearance per side in base catch window
SNAP_WIN_MIN_Z = 6.60
SNAP_WIN_MAX_Z = 9.35     # 2.75 mm tall (5.15 mm solid top bridge below BASE_H = 14.5)
SNAP_ARM_THICK = 1.50     # Y = +-17.95 .. +-19.45 (0.45 mm air gap inside Y = +-19.90 wall)
SNAP_ARM_IN_Y = 17.95
SNAP_ARM_OUT_Y = 19.45
SNAP_BARB_TIP_Y = 20.50   # Protrudes 0.60 mm past inner wall, recessed 2.00 mm inside exterior
SNAP_RELIEF_W = 13.6      # 1.8 mm relief gap flanking each arm through dust lip & shoulder bridge

# --- Stepped Perimeter Dust Lip (concentric rounded, solidly bridged into lid skirt wall) ---
LIP_GAP = 0.25        # Radial clearance inside base inner wall
LIP_THICK = 1.4       # >= 1.2 mm FDM wall min
LIP_DROP = 1.6        # Engages Z = 12.9 .. 14.5
LIP_BRIDGE_H = 1.6    # Internal shoulder ring anchoring lip at Z = 14.5 .. 16.1

# --- Beitian BE-880 Bay (flush against flat -X inner wall X=-53.9; 28.6 x 28.6 mm clear) ---
BN_CX = -39.6
BN_LEDGE_Z = 6.0      # 3.6 mm underside clearance; 11.4 mm above ledges to ceiling Z = 17.4
BN_WALL_TOP_Z = 10.6

# --- DSD TECH SH-U09C Bay (Clear Plastic Shell ON, CENTERED at Y = 0.0) ---
# Clear pocket: X = -3.1 .. +53.9 (57.0 mm), Y = -12.3 .. +12.3 (24.6 mm)
SH_CY = 0.0
SH_PAD_TOP_Z = 4.2    # Lifts 10.2 mm tall clear shell to Z = 4.2 .. 14.4
SH_WALL_TOP_Z = 11.2
SH_STOP_TOP_Z = 11.8  # Rear (-X) plastic-shell axial backstop posts

# --- Centered +X Male USB-A Drop-In U-Slot + Exterior Female-Shroud Pocket ---
USBA_SLOT_W = 13.2        # 0.6 mm/side clearance for 12.0 mm metal USB-A plug
USBA_SLOT_MIN_Z = 6.2
USBA_SLOT_MAX_Z = 15.5    # Open through top of base (14.5) for drop-in assembly
USBA_FLANGE_THICK = 1.4   # Retaining flange at X = +53.9 .. +55.3 (>= 1.2 mm FDM min)
USBA_SHROUD_W = 19.6      # Exterior recess accepts molded female USB-A boots (1.2 mm deep)
USBA_SHROUD_MIN_Z = 3.5
USBA_SHROUD_LID_MAX_Z = 15.3  # 11.8 mm total shroud pocket height (Z = 3.5 .. 15.3)
USBA_TONGUE_W = 12.6      # 0.3 mm/side clearance inside base U-slot
USBA_TONGUE_MIN_Z = 13.0  # 6.8 mm vertical plug opening (Z = 6.2 .. 13.0) clears measured 11.8 mm plug top

# --- Status LED View Ports ---
LED_PORT_R = 1.4      # Ø2.8 mm

OUT_DIR = Path(__file__).resolve().parent


def rounded_rect_prism(length, width, height, radius, align=(Align.CENTER, Align.CENTER, Align.MIN)):
    with BuildPart() as bp:
        Box(length, width, height, align=align)
        v_edges = [e for e in bp.edges() if abs(e.length - height) < 0.05]
        if radius > 0.05 and v_edges:
            fillet(v_edges, radius)
    return bp.part


def make_snap_barb(side_y):
    """45°-printable self-supporting snap barb centered at X=0, width SNAP_TAB_W."""
    sy = 1.0 if side_y > 0 else -1.0
    pts = [
        (sy * (SNAP_ARM_OUT_Y - 0.05), 6.60),  # embedded 0.05 mm into arm outer face
        (sy * SNAP_ARM_OUT_Y, 6.60),           # bottom of lead-in
        (sy * SNAP_BARB_TIP_Y, 7.80),          # 41.2° push-to-snap entry ramp
        (sy * SNAP_BARB_TIP_Y, 8.60),          # 0.80 mm flat seating nose
        (sy * SNAP_ARM_OUT_Y, 9.70),           # 43.7° self-supporting catch ramp (<45° flipped)
        (sy * (SNAP_ARM_OUT_Y - 0.05), 9.70),  # embedded 0.05 mm into arm outer face
    ]
    with BuildPart() as bp:
        with BuildSketch(Plane.YZ):
            Polygon(pts, align=None)
        extrude(amount=SNAP_TAB_W * 0.5, both=True)
    part = bp.part
    bb = part.bounding_box()
    assert abs(bb.size.X - SNAP_TAB_W) < 0.05, f"Barb X width mismatch: {bb.size.X}"
    assert abs(bb.min.Z - 6.60) < 0.05 and abs(bb.max.Z - 9.70) < 0.05, f"Barb Z mismatch: {bb.min.Z}..{bb.max.Z}"
    return part


def build_base():
    inner_l = OUTER_L - 2.0 * WALL   # 107.8 mm (X: -53.9 .. +53.9)
    inner_w = OUTER_W - 2.0 * WALL   # 39.8 mm (Y: -19.9 .. +19.9)
    flange_x = OUTER_L * 0.5 - WALL + USBA_FLANGE_THICK  # +55.3 mm

    with BuildPart() as base:
        # 1. Outer tray shell (Z = 0.0 .. 14.5), flat un-chamfered bottom for 3M VHB / bed adhesion
        Box(OUTER_L, OUTER_W, BASE_H, align=(Align.CENTER, Align.CENTER, Align.MIN))
        v_edges = [e for e in base.edges() if abs(e.length - BASE_H) < 0.05]
        fillet(v_edges, OUTER_FILLET_R)

        # 2. Subtract interior cavity
        cav_shape = Location((0.0, 0.0, FLOOR)) * rounded_rect_prism(
            inner_l, inner_w, BASE_H - FLOOR + 1.0, INNER_FILLET_R
        )
        add(cav_shape, mode=Mode.SUBTRACT)

        # 3. Beitian BE-880 Bay (X: -53.9 .. -25.3, Y: -14.3 .. +14.3; butts directly against -X inner wall)
        # Four corner PCB support ledges (4.0 x 4.0 mm, Z = 2.4 .. 6.0)
        for lx in (-51.9, -27.3):
            for ly in (-12.3, 12.3):
                with Locations((lx, ly, FLOOR)):
                    Box(4.0, 4.0, BN_LEDGE_Z - FLOOR, align=(Align.CENTER, Align.CENTER, Align.MIN))

        # +-Y retention walls: X = -48.6 .. -30.6, Y = +-14.3 .. +-16.1, Z = 2.4 .. 10.6
        for sy in (-1.0, 1.0):
            with Locations((BN_CX, sy * 15.2, FLOOR)):
                Box(18.0, 1.8, BN_WALL_TOP_Z - FLOOR, align=(Align.CENTER, Align.CENTER, Align.MIN))

        # +X retention tabs flanking 18.6 mm open JST-SH cable channel: X = -25.3 .. -23.7, Y = +-9.3 .. +-14.3
        for sy in (-1.0, 1.0):
            with Locations((-24.5, sy * 11.8, FLOOR)):
                Box(1.6, 5.0, BN_WALL_TOP_Z - FLOOR, align=(Align.CENTER, Align.CENTER, Align.MIN))

        # 4. Open wire & Dupont bay: X = -23.7 .. -3.1 (20.6 mm clear to backstop posts; 22.2 mm straight to BE-880)

        # 5. DSD TECH SH-U09C Bay (Clear Plastic Shell ON, CENTERED at Y = 0.0; X = -3.1 .. +53.9)
        # Two longitudinal floor support pads (Z = 2.4 .. 4.2, lifts 10.2 mm shell to Z = 4.2 .. 14.4)
        for sy in (-1.0, 1.0):
            with Locations((25.4, sy * 10.8, FLOOR)):
                Box(57.0, 3.0, SH_PAD_TOP_Z - FLOOR, align=(Align.CENTER, Align.CENTER, Align.MIN))

        # +Y outer cradle wall (X = -3.3 .. +52.5, Y = +12.3 .. +14.1, Z = 2.4 .. 11.2; fused into +Y stop)
        with Locations((24.6, 13.2, FLOOR)):
            Box(55.8, 1.8, SH_WALL_TOP_Z - FLOOR, align=(Align.CENTER, Align.CENTER, Align.MIN))

        # -Y outer cradle wall split around J3 jumper cutout (X = +26.5 .. +44.5 open 18.0 mm notch)
        with Locations((11.6, -13.2, FLOOR)):
            Box(29.8, 1.8, SH_WALL_TOP_Z - FLOOR, align=(Align.CENTER, Align.CENTER, Align.MIN))
        with Locations((48.5, -13.2, FLOOR)):
            Box(8.0, 1.8, SH_WALL_TOP_Z - FLOOR, align=(Align.CENTER, Align.CENTER, Align.MIN))

        # Two solid rear (-X) plastic-shell axial backstop posts (X = -4.9 .. -3.1, Z = 2.4 .. 11.8)
        # Flank 16.6 mm open center channel (Y = -8.3 .. +8.3) for 13.3 mm 6-pin header + Dupont plugs
        for sy in (-1.0, 1.0):
            with Locations((-4.0, sy * 10.7, FLOOR)):
                Box(1.8, 4.8, SH_STOP_TOP_Z - FLOOR, align=(Align.CENTER, Align.CENTER, Align.MIN))

        # 6. Four recessed through-wall snap catch windows (X = -28.0, +20.0 on +-Y walls, Z = 6.60 .. 9.35)
        for sx in SNAP_XS:
            for sy in (-1.0, 1.0):
                with Locations((sx, sy * (OUTER_W * 0.5 - WALL * 0.5), SNAP_WIN_MIN_Z)):
                    Box(
                        SNAP_WIN_W,
                        WALL + 2.0,
                        SNAP_WIN_MAX_Z - SNAP_WIN_MIN_Z,
                        align=(Align.CENTER, Align.CENTER, Align.MIN),
                        mode=Mode.SUBTRACT,
                    )

        # 7. Subtract centered +X male USB-A drop-in U-slot (X = +53.0 .. +57.0, W = 13.2, Z = 6.2 .. 15.5)
        with Locations((55.0, SH_CY, USBA_SLOT_MIN_Z)):
            Box(
                4.0,
                USBA_SLOT_W,
                USBA_SLOT_MAX_Z - USBA_SLOT_MIN_Z,
                align=(Align.CENTER, Align.CENTER, Align.MIN),
                mode=Mode.SUBTRACT,
            )

        # 8. Subtract +X exterior female-shroud pocket (1.2 mm deep: X = +55.3 .. +57.0, W = 19.6, Z = 3.5 .. 15.5)
        # Leaves 1.4 mm retaining flange at X = +53.9 .. +55.3 so female USB-A boots seat all the way in
        recess_len = (OUTER_L * 0.5 + 0.5) - flange_x
        with Locations((flange_x + recess_len * 0.5, SH_CY, USBA_SHROUD_MIN_Z)):
            Box(
                recess_len,
                USBA_SHROUD_W,
                USBA_SLOT_MAX_Z - USBA_SHROUD_MIN_Z,
                align=(Align.CENTER, Align.CENTER, Align.MIN),
                mode=Mode.SUBTRACT,
            )

        # 9. Self-supporting 45-degree diamond vent slots on +-Y side walls (X = -10.0, +2.0, Z = 9.0)
        for vx in (-10.0, 2.0):
            for sy in (-1.0, 1.0):
                with Locations((vx, sy * (OUTER_W * 0.5 - WALL * 0.5), 9.0)):
                    Box(
                        2.4,
                        WALL + 3.0,
                        2.4,
                        rotation=(0, 45, 0),
                        align=(Align.CENTER, Align.CENTER, Align.CENTER),
                        mode=Mode.SUBTRACT,
                    )

    p = base.part
    p.label = "Base_Tray"
    p.color = (0.16, 0.17, 0.19, 1.0)
    return p


def build_lid():
    inner_l = OUTER_L - 2.0 * WALL   # 107.8 mm (X: -53.9 .. +53.9)
    inner_w = OUTER_W - 2.0 * WALL   # 39.8 mm (Y: -19.9 .. +19.9)
    ceiling_z = BASE_H + LID_H - ROOF   # 17.4 mm
    flange_x = OUTER_L * 0.5 - WALL + USBA_FLANGE_THICK  # +55.3 mm

    lip_outer_l = inner_l - 2.0 * LIP_GAP
    lip_outer_w = inner_w - 2.0 * LIP_GAP
    lip_inner_l = lip_outer_l - 2.0 * LIP_THICK
    lip_inner_w = lip_outer_w - 2.0 * LIP_THICK
    bridge_outer_l = inner_l + 1.0
    bridge_outer_w = inner_w + 1.0

    with BuildPart() as lid:
        # 1. Outer lid cap (Z = 14.5 .. 19.0)
        with Locations((0.0, 0.0, BASE_H)):
            Box(OUTER_L, OUTER_W, LID_H, align=(Align.CENTER, Align.CENTER, Align.MIN))
        v_edges = [e for e in lid.edges() if abs(e.length - LID_H) < 0.05]
        fillet(v_edges, OUTER_FILLET_R)

        # Top perimeter chamfer (0.7 mm at Z = 19.0)
        top_z = BASE_H + LID_H
        top_edges = [e for e in lid.edges() if abs(e.center().Z - top_z) < 0.05]
        if top_edges:
            chamfer(top_edges, TOP_CHAMFER)

        # 2. Hollow lid interior underside (leaves WALL = 2.6 mm skirt, ROOF = 1.6 mm ceiling)
        cav_shape = Location((0.0, 0.0, BASE_H - 0.5)) * rounded_rect_prism(
            inner_l, inner_w, (LID_H - ROOF) + 0.5, INNER_FILLET_R
        )
        add(cav_shape, mode=Mode.SUBTRACT)

        # 3. Bridged horizontal shoulder ring anchoring dust lip into lid skirt wall (Z = 14.5 .. 16.1)
        with Locations((0.0, 0.0, BASE_H)):
            Box(bridge_outer_l, bridge_outer_w, LIP_BRIDGE_H, align=(Align.CENTER, Align.CENTER, Align.MIN))
            add(
                Location((0.0, 0.0, -0.2))
                * rounded_rect_prism(lip_inner_l, lip_inner_w, LIP_BRIDGE_H + 0.4, 0.3),
                mode=Mode.SUBTRACT,
            )

        # 4. Vertical stepped perimeter dust lip descending to Z = BASE_H - LIP_DROP (12.9 .. 15.3)
        # Outer radius = INNER_FILLET_R - LIP_GAP (1.25 mm) -> concentric 0.25 mm clearance in base corners
        lip_outer_r = max(0.3, INNER_FILLET_R - LIP_GAP)
        add(
            Location((0.0, 0.0, BASE_H - LIP_DROP))
            * rounded_rect_prism(lip_outer_l, lip_outer_w, LIP_DROP + LIP_BRIDGE_H * 0.5, lip_outer_r),
        )
        add(
            Location((0.0, 0.0, BASE_H - LIP_DROP - 0.1))
            * rounded_rect_prism(lip_inner_l, lip_inner_w, LIP_DROP + LIP_BRIDGE_H + 0.5, 0.3),
            mode=Mode.SUBTRACT,
        )

        # 5. Flex relief notches through dust lip & shoulder bridge around all 4 snap arms
        # Flush with inner wall face Y = +-19.90 (leaves 2.6 mm outer lid skirt wall intact, zero razor slivers)
        for sx in SNAP_XS:
            for sy in (-1.0, 1.0):
                with Locations((sx, sy * 18.35, 12.5)):
                    Box(
                        SNAP_RELIEF_W,
                        3.10,   # spans 16.80 .. 19.90
                        ceiling_z - 12.5,
                        align=(Align.CENTER, Align.CENTER, Align.MIN),
                        mode=Mode.SUBTRACT,
                    )

        # 6. Notch +X dust lip & shoulder bridge clear to ceiling (W = 26.0 mm > 24.6 mm SH-U09C clear shell bay)
        # Flush with +X inner wall X = +53.9 (zero slivers); subtracted strictly BEFORE adding closure tongue!
        with Locations((52.2, SH_CY, 12.5)):
            Box(3.4, 26.0, ceiling_z - 12.5, align=(Align.CENTER, Align.CENTER, Align.MIN), mode=Mode.SUBTRACT)

        # 6b. Notch -X dust lip & shoulder bridge clear to ceiling around BE-880 bay (W = 30.4 mm > 28.6 mm bay)
        # Flush with -X inner wall X = -53.9 (zero slivers) and 3.2 mm clear of inner corner fillets (Y = +-18.4)
        with Locations((-52.2, 0.0, 12.5)):
            Box(3.4, 30.4, ceiling_z - 12.5, align=(Align.CENTER, Align.CENTER, Align.MIN), mode=Mode.SUBTRACT)

        # 7. Subtract +X exterior female-shroud pocket in lid skirt (X = +55.3 .. +57.0, W = 19.6, Z = 14.0 .. 15.3)
        recess_len = (OUTER_L * 0.5 + 0.5) - flange_x
        with Locations((flange_x + recess_len * 0.5, SH_CY, 14.0)):
            Box(
                recess_len,
                USBA_SHROUD_W,
                USBA_SHROUD_LID_MAX_Z - 14.0,
                align=(Align.CENTER, Align.CENTER, Align.MIN),
                mode=Mode.SUBTRACT,
            )

        # 8. Add +X upper closure tongue (X = +53.9 .. +55.3, 1.4 mm thick, W = 12.6, Z = 12.4 .. 16.0)
        # Fuses cleanly into +X lid skirt wall above shroud recess; NO inner hanging tab behind USB-A!
        with Locations((inner_l * 0.5 + USBA_FLANGE_THICK * 0.5, SH_CY, USBA_TONGUE_MIN_Z)):
            Box(
                USBA_FLANGE_THICK,
                USBA_TONGUE_W,
                16.0 - USBA_TONGUE_MIN_Z,
                align=(Align.CENTER, Align.CENTER, Align.MIN),
            )

        # 9. Four cantilever snap-fit arms descending from roof Z = 17.4 (0.4 mm overlap into roof) + 45° barbs
        arm_cy = (SNAP_ARM_IN_Y + SNAP_ARM_OUT_Y) * 0.5
        for sx in SNAP_XS:
            for sy in (-1.0, 1.0):
                with Locations((sx, sy * arm_cy, 6.60)):
                    Box(
                        SNAP_TAB_W,
                        SNAP_ARM_THICK,
                        (ceiling_z - 6.60) + 0.40,
                        align=(Align.CENTER, Align.CENTER, Align.MIN),
                    )
                barb = make_snap_barb(sy)
                add(Location((sx, 0.0, 0.0)) * barb)

        # 10. BE-880 bay ceiling left completely clear (no hanging retention ribs; full 11.4 mm headroom above corner ledges)

        # 11. SH-U09C bay ceiling left completely clear (no hanging hold-down ribs; full 13.2 mm headroom above base pads)

        # 12. Two Ø2.8 mm status LED view ports (BE-880 PPS/TX LEDs @ Y=-10.0 | SH-U09C TXD/RXD LEDs @ X=+10.5, Y=0.0)
        for lx, ly in ((-28.8, -10.0), (10.5, SH_CY)):
            with Locations((lx, ly, ceiling_z - 0.5)):
                Cylinder(LED_PORT_R, ROOF + 1.0, align=(Align.CENTER, Align.CENTER, Align.MIN), mode=Mode.SUBTRACT)

    p = lid.part
    p.label = "Lid_Cap"
    p.color = (0.78, 0.14, 0.12, 1.0)
    return p


base_part = build_base()
lid_part = build_lid()

assert len(base_part.solids()) == 1, f"Base expected 1 solid, got {len(base_part.solids())}"
assert len(lid_part.solids()) == 1, f"Lid expected 1 solid, got {len(lid_part.solids())}"

result = Compound(children=[base_part, lid_part], label="Beitian_BE880_SHU09C_Compact_Enclosure")

base_stl_path = OUT_DIR / "beitian_be880_shu09c_base.stl"
lid_stl_path = OUT_DIR / "beitian_be880_shu09c_lid.stl"
plate_stl_path = OUT_DIR / "beitian_be880_shu09c_print_plate.stl"
step_path = OUT_DIR / "beitian_be880_shu09c_enclosure_assembly.step"

# Orient lid upside-down (flat outer roof at Z=0) for zero-support FDM printing
lid_flipped = Rot(180.0, 0.0, 0.0) * lid_part
lid_bb = lid_flipped.bounding_box()
lid_print = Location((0.0, 0.0, -lid_bb.min.Z)) * lid_flipped

# Front-to-back build plate (Base at Y=-28.5, Flipped Lid at Y=+28.5) -> 113.0 x 102.0 mm footprint
base_plate = Location((0.0, -28.5, 0.0)) * base_part
lid_plate = Location((0.0, 28.5, 0.0)) * lid_print
plate_compound = Compound(children=[base_plate, lid_plate], label="Print_Plate")

export_step(result, str(step_path))
export_stl(base_part, str(base_stl_path), tolerance=0.05, angular_tolerance=0.1)
export_stl(lid_print, str(lid_stl_path), tolerance=0.05, angular_tolerance=0.1)
export_stl(plate_compound, str(plate_stl_path), tolerance=0.05, angular_tolerance=0.1)

import trimesh
for p_stl in (base_stl_path, lid_stl_path, plate_stl_path):
    m = trimesh.load(str(p_stl), force="mesh")
    print(f"STL_CHECK {p_stl.name}: watertight={m.is_watertight} vol={m.volume:.1f} bbox={m.extents.round(1).tolist()}")
print(
    "EXPORTED_STEP:",
    step_path.name,
    "solids:",
    len(result.solids()),
    "base_vol:",
    round(base_part.volume, 1),
    "lid_vol:",
    round(lid_part.volume, 1),
)

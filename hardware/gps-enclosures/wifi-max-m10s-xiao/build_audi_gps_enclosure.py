"""
Parametric 2-piece automotive FDM enclosure (ABS/ASA) for:
  - u-blox MAX-M10S GNSS breakout w/ SMA (SparkFun GPS-18037 or 7Semi MAX-M10S)
  - Seeed Studio XIAO ESP32C3 + included internal U.FL stick-on Wi-Fi antenna
Designed in Build123d (OpenCASCADE B-Rep), exporting assembled STEP + print-ready STLs.
"""
from pathlib import Path
from build123d import (
    Align,
    Box,
    BuildPart,
    Compound,
    Cylinder,
    Location,
    Locations,
    Mode,
    Rot,
    add,
    chamfer,
    export_step,
    export_stl,
    fillet,
)

# --- Parametric Automotive Enclosure Dimensions (mm) ---
OUTER_L = 82.0        # X: -41.0 .. +41.0
OUTER_W = 54.0        # Y: -27.0 .. +27.0
BASE_H = 16.0         # Z: 0.0 .. 16.0
LID_H = 6.0           # Z: 16.0 .. 22.0 (Total height = 22.0 mm)
WALL = 2.4            # Robust automotive wall thickness (6 perimeters at 0.4mm)
FLOOR = 2.4
ROOF = 2.4
OUTER_FILLET_R = 3.0

# Corner M3 heat-set insert bosses (M3x5x4mm brass inserts in base, M3x10 SHCS in lid)
BOSS_X = 34.5         # Clear inner span X: +-30.6
BOSS_Y = 20.5         # Clear inner span Y: +-16.6 (33.2mm > 30.5mm SparkFun / 26.1mm 7Semi)
BOSS_R = 3.9          # OD = 7.8 mm
INSERT_HOLE_R = 2.1   # Ø4.2 mm hole for M3 heat-set insert
INSERT_DEPTH = 7.0
SHCS_CLR_R = 1.7      # Ø3.4 mm clearance through lid
SHCS_CB_R = 3.1       # Ø6.2 mm counterbore for M3 SHCS head
SHCS_CB_DEPTH = 3.2

# Stepped perimeter dust lip on lid underside (1.3mm >= 1.2mm FDM wall min, 0.25mm clearance)
LIP_GAP = 0.25
LIP_THICK = 1.3
LIP_DROP = 1.8
LIP_BRIDGE_H = 1.6    # Internal flange overlap height anchoring lip solidly into lid skirt

# SMA U-collar (-X wall) & USB-C slot (+X wall)
SMA_SLOT_W = 6.8      # Base U-slot width for SMA neck (Ø6.35mm + clearance)
SMA_CENTER_Z = 7.0    # Rests on 3.6mm standoffs (Z=2.4..6.0) + half of 1.6mm PCB
LID_TONGUE_W = 6.4
LID_TONGUE_MIN_Z = 11.0
USBC_W = 12.2         # USB-C plug boot clearance
USBC_H = 7.4
USBC_CENTER_Z = 9.2

OUT_DIR = Path(__file__).resolve().parent


def rounded_rect_prism(length, width, height, radius, align=(Align.CENTER, Align.CENTER, Align.MIN)):
    with BuildPart() as bp:
        Box(length, width, height, align=align)
        v_edges = [e for e in bp.edges() if abs(e.length - height) < 0.05]
        if radius > 0.05 and v_edges:
            fillet(v_edges, radius)
    return bp.part


def build_base():
    inner_l = OUTER_L - 2.0 * WALL
    inner_w = OUTER_W - 2.0 * WALL
    boss_xy = [(-BOSS_X, -BOSS_Y), (-BOSS_X, BOSS_Y), (BOSS_X, -BOSS_Y), (BOSS_X, BOSS_Y)]

    with BuildPart() as base:
        # Main outer body shell (Z=0..16)
        Box(OUTER_L, OUTER_W, BASE_H, align=(Align.CENTER, Align.CENTER, Align.MIN))
        v_edges = [e for e in base.edges() if abs(e.length - BASE_H) < 0.05]
        fillet(v_edges, OUTER_FILLET_R)

        # Two integrated bottom mounting ears at Y = +-OUTER_W/2, flush on Z=0
        ear_w = 20.0
        ear_ext = 9.5
        ear_h = 3.2
        ear_prism = rounded_rect_prism(ear_w, ear_ext + 2.0, ear_h, 2.5)
        for sy in (-1.0, 1.0):
            ear_cy = sy * (OUTER_W * 0.5 + ear_ext * 0.5 - 1.0)
            add(Location((0.0, ear_cy, 0.0)) * ear_prism)

        # Subtract rounded zip-tie / M4 screw slots in ears
        for sy in (-1.0, 1.0):
            slot_cy = sy * (OUTER_W * 0.5 + ear_ext * 0.52)
            with Locations((0.0, slot_cy, -0.5)):
                Box(8.0, 4.2, ear_h + 1.0, align=(Align.CENTER, Align.CENTER, Align.MIN), mode=Mode.SUBTRACT)
            for sx in (-4.0, 4.0):
                with Locations((sx, slot_cy, -0.5)):
                    Cylinder(2.1, ear_h + 1.0, align=(Align.CENTER, Align.CENTER, Align.MIN), mode=Mode.SUBTRACT)

        # Subtract interior cavity (rounded inner corners)
        cav_shape = Location((0.0, 0.0, FLOOR)) * rounded_rect_prism(inner_l, inner_w, BASE_H - FLOOR + 1.0, 1.4)
        add(cav_shape, mode=Mode.SUBTRACT)

        # Interior corner M3 bosses
        for bx, by in boss_xy:
            with Locations((bx, by, FLOOR)):
                Cylinder(BOSS_R, BASE_H - FLOOR, align=(Align.CENTER, Align.CENTER, Align.MIN))

        # GPS bay standoffs (Z=FLOOR..6.0 = 3.6mm clearance below PCB for pins/battery)
        for gx in (-31.0, -7.0):
            for gy in (-11.0, 11.0):
                with Locations((gx, gy, FLOOR)):
                    Cylinder(3.0, 3.6, align=(Align.CENTER, Align.CENTER, Align.MIN))

        # Y guide rails cradling 30.5mm SparkFun PCB (+-15.6mm clear -> 31.2mm span)
        for gx in (-28.0, -10.0):
            for sy in (-1.0, 1.0):
                with Locations((gx, sy * 16.6, FLOOR)):
                    Box(8.0, 1.8, 5.2, align=(Align.CENTER, Align.CENTER, Align.MIN))

        # Center bay divider wall with wire routing notch (X=-1..+1)
        with Locations((0.0, 0.0, FLOOR)):
            Box(2.0, inner_w - 14.0, 8.5, align=(Align.CENTER, Align.CENTER, Align.MIN))
        with Locations((0.0, 0.0, 5.8)):
            Box(2.8, 9.0, 6.0, align=(Align.CENTER, Align.CENTER, Align.MIN), mode=Mode.SUBTRACT)

        # Seeed XIAO ESP32C3 support rails (Z=FLOOR..6.0) + rear USB-C insertion stop block at X=+16.5
        for sy in (-1.0, 1.0):
            with Locations((28.0, sy * 6.8, FLOOR)):
                Box(19.5, 2.6, 3.6, align=(Align.CENTER, Align.CENTER, Align.MIN))
            with Locations((28.0, sy * 9.8, FLOOR)):
                Box(18.0, 1.6, 5.4, align=(Align.CENTER, Align.CENTER, Align.MIN))
        with Locations((16.5, 0.0, FLOOR)):
            Box(2.0, 14.0, 5.2, align=(Align.CENTER, Align.CENTER, Align.MIN))

        # Cut corner heat-set insert blind bores (from top Z=BASE_H downward)
        for bx, by in boss_xy:
            with Locations((bx, by, BASE_H - INSERT_DEPTH)):
                Cylinder(INSERT_HOLE_R, INSERT_DEPTH + 0.5, align=(Align.CENTER, Align.CENTER, Align.MIN), mode=Mode.SUBTRACT)

        # Cut USB-C obround port in +X end wall
        with Locations((OUTER_L * 0.5 - WALL * 0.5, 0.0, USBC_CENTER_Z)):
            Box(WALL + 4.0, USBC_W - USBC_H + 0.1, USBC_H, align=(Align.CENTER, Align.CENTER, Align.CENTER), mode=Mode.SUBTRACT)
        for sy in (-1.0, 1.0):
            cy = sy * (USBC_W - USBC_H) * 0.5
            with Locations((OUTER_L * 0.5 - WALL * 0.5, cy, USBC_CENTER_Z)):
                Cylinder(USBC_H * 0.5, WALL + 4.0, rotation=(0, 90, 0), align=(Align.CENTER, Align.CENTER, Align.CENTER), mode=Mode.SUBTRACT)

        # Cut SMA U-collar pass-through in -X end wall (open to top Z=BASE_H so board drops in!)
        with Locations((-OUTER_L * 0.5 + WALL * 0.5, 0.0, SMA_CENTER_Z)):
            Box(WALL + 4.0, SMA_SLOT_W, BASE_H - SMA_CENTER_Z + 1.0, align=(Align.CENTER, Align.CENTER, Align.MIN), mode=Mode.SUBTRACT)
            Cylinder(SMA_SLOT_W * 0.5, WALL + 4.0, rotation=(0, 90, 0), align=(Align.CENTER, Align.CENTER, Align.CENTER), mode=Mode.SUBTRACT)

        # Self-supporting 45-degree diamond vent slots on +-Y side walls (zero overhang > 45 deg)
        for vx in (-20.0, 0.0, 20.0):
            for sy in (-1.0, 1.0):
                with Locations((vx, sy * (OUTER_W * 0.5 - WALL * 0.5), 10.6)):
                    Box(2.4, WALL + 3.0, 2.4, rotation=(0, 45, 0), align=(Align.CENTER, Align.CENTER, Align.CENTER), mode=Mode.SUBTRACT)

    p = base.part
    p.label = "Base_Tray"
    p.color = (0.16, 0.17, 0.19, 1.0)
    return p


def build_lid():
    inner_l = OUTER_L - 2.0 * WALL
    inner_w = OUTER_W - 2.0 * WALL
    boss_xy = [(-BOSS_X, -BOSS_Y), (-BOSS_X, BOSS_Y), (BOSS_X, -BOSS_Y), (BOSS_X, BOSS_Y)]

    # Dust lip outer boundary sits 0.25mm inside base inner wall; bridged solidly into lid wall above BASE_H
    lip_outer_l = inner_l - 2.0 * LIP_GAP
    lip_outer_w = inner_w - 2.0 * LIP_GAP
    lip_inner_l = lip_outer_l - 2.0 * LIP_THICK
    lip_inner_w = lip_outer_w - 2.0 * LIP_THICK
    bridge_outer_l = inner_l + 1.0   # embeds 0.5mm into lid WALL above Z=BASE_H
    bridge_outer_w = inner_w + 1.0

    with BuildPart() as lid:
        # 1. Outer lid cap (Z = BASE_H .. BASE_H + LID_H = 16.0 .. 22.0)
        with Locations((0.0, 0.0, BASE_H)):
            Box(OUTER_L, OUTER_W, LID_H, align=(Align.CENTER, Align.CENTER, Align.MIN))
        v_edges = [e for e in lid.edges() if abs(e.length - LID_H) < 0.05]
        fillet(v_edges, OUTER_FILLET_R)

        # Subtle 0.7mm top perimeter bevel
        top_z = BASE_H + LID_H
        top_edges = [e for e in lid.edges() if abs(e.center().Z - top_z) < 0.05]
        if top_edges:
            chamfer(top_edges, 0.7)

        # Hollow lid interior underside (leaving WALL side walls and ROOF top thickness = 2.4 mm)
        cav_shape = Location((0.0, 0.0, BASE_H - 0.5)) * rounded_rect_prism(inner_l, inner_w, (LID_H - ROOF) + 0.5, 1.4)
        add(cav_shape, mode=Mode.SUBTRACT)

        # Stepped horizontal shoulder ring at Z = BASE_H .. BASE_H + LIP_BRIDGE_H anchoring dust lip to lid wall
        with Locations((0.0, 0.0, BASE_H)):
            Box(bridge_outer_l, bridge_outer_w, LIP_BRIDGE_H, align=(Align.CENTER, Align.CENTER, Align.MIN))
            Box(lip_inner_l, lip_inner_w, LIP_BRIDGE_H + 0.4, align=(Align.CENTER, Align.CENTER, Align.MIN), mode=Mode.SUBTRACT)

        # Stepped vertical dust lip descending to Z = BASE_H - LIP_DROP (fused continuously to shoulder above!)
        with Locations((0.0, 0.0, BASE_H - LIP_DROP)):
            Box(lip_outer_l, lip_outer_w, LIP_DROP + LIP_BRIDGE_H * 0.5, align=(Align.CENTER, Align.CENTER, Align.MIN))
            Box(lip_inner_l, lip_inner_w, LIP_DROP + LIP_BRIDGE_H + 0.5, align=(Align.CENTER, Align.CENTER, Align.MIN), mode=Mode.SUBTRACT)

        # Notch dust lip STRICTLY below BASE_H (top = BASE_H = 16.0!) clear of bosses, SMA, and USB-C
        for bx, by in boss_xy:
            sx = 1.0 if bx > 0 else -1.0
            sy = 1.0 if by > 0 else -1.0
            with Locations((bx - sx * 1.0, by - sy * 1.0, BASE_H - LIP_DROP - 0.5)):
                Box(11.0, 11.0, LIP_DROP + 0.5, align=(Align.CENTER, Align.CENTER, Align.MIN), mode=Mode.SUBTRACT)

        with Locations((-OUTER_L * 0.5 + WALL + 1.0, 0.0, BASE_H - LIP_DROP - 0.5)):
            Box(6.0, 14.0, LIP_DROP + 0.5, align=(Align.CENTER, Align.CENTER, Align.MIN), mode=Mode.SUBTRACT)
        with Locations((OUTER_L * 0.5 - WALL - 1.0, 0.0, BASE_H - LIP_DROP - 0.5)):
            Box(6.0, 18.0, LIP_DROP + 0.5, align=(Align.CENTER, Align.CENTER, Align.MIN), mode=Mode.SUBTRACT)

        # Corner M3 screw pillars descending cleanly to Z = BASE_H (mates flush onto base bosses)
        for bx, by in boss_xy:
            with Locations((bx, by, BASE_H)):
                Cylinder(BOSS_R, LID_H - 0.5, align=(Align.CENTER, Align.CENTER, Align.MIN))

        # SMA upper retention tongue on -X wall (clamps down over SMA barrel with 0.2mm side clearance)
        with Locations((-OUTER_L * 0.5 + WALL * 0.5, 0.0, LID_TONGUE_MIN_Z)):
            Box(WALL, LID_TONGUE_W, (BASE_H - LID_TONGUE_MIN_Z) + 0.8, align=(Align.CENTER, Align.CENTER, Align.MIN))

        # Recessed adhesive Wi-Fi U.FL PCB antenna pocket in roof underside (Y=+10.5 keeps roof = 1.4mm)
        with Locations((-2.0, 10.5, BASE_H + LID_H - ROOF)):
            Box(42.0, 12.5, 1.0, align=(Align.CENTER, Align.CENTER, Align.MIN), mode=Mode.SUBTRACT)

        # Drill M3 clearance holes and top flush counterbores
        for bx, by in boss_xy:
            with Locations((bx, by, BASE_H - 0.5)):
                Cylinder(SHCS_CLR_R, LID_H + 1.0, align=(Align.CENTER, Align.CENTER, Align.MIN), mode=Mode.SUBTRACT)
            with Locations((bx, by, BASE_H + LID_H - SHCS_CB_DEPTH)):
                Cylinder(SHCS_CB_R, SHCS_CB_DEPTH + 0.5, align=(Align.CENTER, Align.CENTER, Align.MIN), mode=Mode.SUBTRACT)

        # Two status LED view ports (X=-18, Y=-11 GNSS Fix/PPS | X=+28, Y=0 XIAO power)
        for lx, ly in ((-18.0, -11.0), (28.0, 0.0)):
            with Locations((lx, ly, BASE_H + LID_H - ROOF - 0.5)):
                Cylinder(1.3, ROOF + 1.0, align=(Align.CENTER, Align.CENTER, Align.MIN), mode=Mode.SUBTRACT)

    p = lid.part
    p.label = "Lid_Cap"
    p.color = (0.78, 0.14, 0.12, 1.0)
    return p


base_part = build_base()
lid_part = build_lid()

assert len(base_part.solids()) == 1, f"Base expected 1 solid, got {len(base_part.solids())}"
assert len(lid_part.solids()) == 1, f"Lid expected 1 solid, got {len(lid_part.solids())}"

result = Compound(children=[base_part, lid_part], label="Audi_MMI_GPS_Enclosure")

base_stl_path = OUT_DIR / "audi_mmi_gps_base.stl"
lid_stl_path = OUT_DIR / "audi_mmi_gps_lid.stl"
plate_stl_path = OUT_DIR / "audi_mmi_gps_print_plate.stl"
step_path = OUT_DIR / "audi_mmi_gps_enclosure_assembly.step"

# Orient lid upside-down (outer flat top at Z=0) for zero-support FDM printing
lid_flipped = Rot(180.0, 0.0, 0.0) * lid_part
lid_bb = lid_flipped.bounding_box()
lid_print = Location((0.0, 0.0, -lid_bb.min.Z)) * lid_flipped

# Side-by-side build plate (Base at X=-48, Flipped Lid at X=+48)
base_plate = Location((-48.0, 0.0, 0.0)) * base_part
lid_plate = Location((48.0, 0.0, 0.0)) * lid_print
plate_compound = Compound(children=[base_plate, lid_plate], label="Print_Plate")

export_step(result, str(step_path))
export_stl(base_part, str(base_stl_path), tolerance=0.05, angular_tolerance=0.1)
export_stl(lid_print, str(lid_stl_path), tolerance=0.05, angular_tolerance=0.1)
export_stl(plate_compound, str(plate_stl_path), tolerance=0.05, angular_tolerance=0.1)

import trimesh
for p_stl in (base_stl_path, lid_stl_path, plate_stl_path):
    m = trimesh.load(str(p_stl), force="mesh")
    print(f"STL_CHECK {p_stl.name}: watertight={m.is_watertight} vol={m.volume:.1f}")
print("EXPORTED_STEP:", step_path.name, "solids:", len(result.solids()), "base_vol:", round(base_part.volume, 1), "lid_vol:", round(lid_part.volume, 1))

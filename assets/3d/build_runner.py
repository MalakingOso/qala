"""The runner on the run map, rendered in Blender.

    blender -b -P assets/3d/build_runner.py -- --out /tmp/qala-runner [--outfits ember,dune] \
        [--gaits run,walk,stand] [--frames 0,3] [--view body|shoe|hat|hand] [--tones deep:4E2E1E,...]

The body is `runner_body.npz` (build_body.py: MakeHuman's CC0 mesh, weighted to bones). The run is
`runner_motion.json` (capture_run.py: one stride fitted to video of real runners). Clothes are cut from the
body's own surface, so they carry its weights and move with it. Each frame renders as two transparent layers
that add up to the finished picture: `base` with the skin cut out, and `skin` alone in neutral grey.
`--treadmill` renders the indoor start screen instead (treadmill_scene.py).
`pack_runner.py` turns those into sprite sheets and fits one tint per skin tone, so a new tone costs no
renders. `--tones` renders true-colour frames for that fit. Outfits and shoes are original, with no logos.
"""

import functools
import json
import math
import os
import sys

import bmesh
import bpy
import numpy as np
from mathutils import Matrix, Vector, noise
from mathutils.bvhtree import BVHTree

HERE = os.path.dirname(os.path.abspath(__file__))
argv = sys.argv[sys.argv.index("--") + 1:]


def opt(name, default):
    return argv[argv.index("--" + name) + 1] if "--" + name in argv else default


OUT = opt("out", "/tmp/qala-runner")
OUTFITS = opt("outfits", "ember,dune,night,tide").split(",")
GAITS = opt("gaits", "run,walk,stand").split(",")
FRAMES = opt("frames", "")
VIEW = opt("view", "body")
TONES = [t.split(":") for t in opt("tones", "").split(",") if t]
NEUTRAL = "9A9A9A"
N = {"run": 40, "walk": 66, "stand": 48}  # 60 a second while moving


# --------------------------------------------------------------- materials
def lin(h):
    c = [int(h[i:i + 2], 16) / 255 for i in (0, 2, 4)]
    return [x / 12.92 if x <= 0.04045 else ((x + 0.055) / 1.055) ** 2.4 for x in c] + [1]


MATS = {}


def mat(hexc, rough=0.7, metal=0.0, coat=0.0, sheen=0.0, glow=0.0, bump=0.0):
    k = (hexc, rough, metal, coat, sheen, glow, bump)
    if k not in MATS:
        m = bpy.data.materials.new(hexc)
        m.use_nodes = True
        nt = m.node_tree
        b = next(n for n in nt.nodes if n.type == "BSDF_PRINCIPLED")
        for name, v in (("Base Color", lin(hexc)), ("Roughness", rough), ("Metallic", metal), ("Coat Weight", coat),
                        ("Sheen Weight", sheen), ("Emission Color", lin(hexc)), ("Emission Strength", glow)):
            b.inputs[name].default_value = v
        if bump:  # knit and suede grain
            tc, nz, bp = (nt.nodes.new(t) for t in ("ShaderNodeTexCoord", "ShaderNodeTexNoise", "ShaderNodeBump"))
            nz.inputs["Scale"].default_value = 260
            bp.inputs["Strength"].default_value, bp.inputs["Distance"].default_value = bump, 0.004
            nt.links.new(tc.outputs["Object"], nz.inputs["Vector"])
            nt.links.new(nz.outputs["Fac"], bp.inputs["Height"])
            nt.links.new(bp.outputs["Normal"], b.inputs["Normal"])
        MATS[k] = m
    return MATS[k]


def paint_on(o, rules, other, rough=0.78, sheen=0.25, bump=0.0):
    """Colour a mesh from ordered (values, colour) rules: where values > 0 that colour wins.

    The values ride on the vertices and the shader makes the cut per pixel, so colour
    edges stay razor smooth and hold still from one frame to the next."""
    for i, (values, _) in enumerate(rules):
        o.data.attributes.new(f"g{i}", "FLOAT", "POINT").data.foreach_set("value", values.astype(np.float32))
    colours = tuple(c for _, c in rules)
    k = (colours, other, rough, sheen, bump)
    if k not in MATS:
        m = mat(other, rough, sheen=sheen, bump=bump).copy()
        nt = m.node_tree
        last = None
        for i in reversed(range(len(colours))):
            at, cut, mix = (nt.nodes.new(t) for t in ("ShaderNodeAttribute", "ShaderNodeMath", "ShaderNodeMix"))
            at.attribute_name, cut.operation, mix.data_type = f"g{i}", "GREATER_THAN", "RGBA"
            cut.inputs[1].default_value = 0
            nt.links.new(at.outputs["Fac"], cut.inputs[0])
            sock = {s.identifier: s for s in mix.inputs}
            nt.links.new(cut.outputs[0], sock["Factor_Float"])
            sock["A_Color"].default_value, sock["B_Color"].default_value = lin(other), lin(colours[i])
            if last:
                nt.links.new(last, sock["A_Color"])
            last = next(s for s in mix.outputs if s.identifier == "Result_Color")
        nt.links.new(last, next(n for n in nt.nodes if n.type == "BSDF_PRINCIPLED").inputs["Base Color"])
        MATS[k] = m
    o.data.materials.clear()
    o.data.materials.append(MATS[k])


def both(*values):
    return np.minimum.reduce(values)


def either(*values):
    return np.maximum.reduce(values)


def cloth(h, rough=0.78, sheen=0.25):
    return mat(h, rough, sheen=sheen)


def skin():
    if "skin" not in MATS:
        m = MATS["skin"] = mat(NEUTRAL, 0.50).copy()
        nt = m.node_tree
        at, ramp, mix = (nt.nodes.new(t) for t in ("ShaderNodeAttribute", "ShaderNodeMapRange", "ShaderNodeVectorMath"))
        at.attribute_name = "relief"  # hollows a little darker, so muscle still reads at map size
        for name, v in (("From Min", -3.0), ("From Max", 3.0), ("To Min", .55), ("To Max", 1.25)):
            ramp.inputs[name].default_value = v
        mix.operation, mix.inputs[0].default_value = "MULTIPLY", lin(NEUTRAL)[:3]
        nt.links.new(at.outputs["Fac"], ramp.inputs["Value"])
        nt.links.new(ramp.outputs["Result"], mix.inputs[1])
        nt.links.new(mix.outputs["Vector"], next(n for n in nt.nodes if n.type == "BSDF_PRINCIPLED").inputs["Base Color"])
    return MATS["skin"]


# --------------------------------------------------------------- mesh helpers
def link(bm, m, name="part"):
    me = bpy.data.meshes.new(name)
    bm.to_mesh(me)
    bm.free()
    for p in me.polygons:
        p.use_smooth = True
    o = bpy.data.objects.new(name, me)
    bpy.context.collection.objects.link(o)
    for x in (m if isinstance(m, list) else [m]):
        me.materials.append(x)
    if not isinstance(m, list) and m == skin():
        o["skin"] = 1
    return o


def loft(rings, m, caps=True, pick=None, closed=True):
    """Skin a list of equal-length point rings. `pick(i, j)` chooses a face's material slot."""
    bm = bmesh.new()
    vs = [[bm.verts.new(p) for p in r] for r in rings]
    n = len(rings[0])
    for i, (a, b) in enumerate(zip(vs, vs[1:])):
        for j in range(n if closed else n - 1):
            f = bm.faces.new((a[j], a[(j + 1) % n], b[(j + 1) % n], b[j]))
            if pick:
                f.material_index = pick(i, j)
    if caps:
        bm.faces.new(vs[0][::-1])
        bm.faces.new(vs[-1])
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    return link(bm, m)


def tube(pts, radii, m, n=28, squash=1.0, caps=("round", "round")):
    """A limb or cord through `pts`. `squash` scales the sideways axis."""
    P, R = [Vector(p) for p in pts], list(radii)
    for end, kind in zip((0, -1), caps):
        d = (P[end] - P[1 if end == 0 else -2]).normalized()
        if kind == "round":
            extra = [(P[end] + d * R[end] * f, R[end] * g) for f, g in ((0.4, 0.82), (0.7, 0.35))]
            for p, r in extra:
                if end == 0:
                    P.insert(0, p)
                    R.insert(0, r)
                else:
                    P.append(p)
                    R.append(r)
    rings, side = [], None
    for i, p in enumerate(P):
        d = (P[min(i + 1, len(P) - 1)] - P[max(i - 1, 0)]).normalized()
        if side is None:  # after the first ring, carry the frame along so the tube never twists
            side = Vector((0, 1, 0)) if abs(d.y) < 0.95 else Vector((1, 0, 0))
        side = (side - d * side.dot(d)).normalized()
        up = d.cross(side)
        rings.append([p + side * math.cos(t) * R[i] * squash + up * math.sin(t) * R[i]
                      for t in (2 * math.pi * k / n for k in range(n))])
    return loft(rings, m)


def ball(c, r, m, scale=(1, 1, 1), rot=None):
    bm = bmesh.new()
    bmesh.ops.create_uvsphere(bm, u_segments=36, v_segments=24, radius=r)
    for v in bm.verts:
        w = Vector((v.co.x * scale[0], v.co.y * scale[1], v.co.z * scale[2]))
        v.co = (rot @ w if rot else w) + Vector(c)
    return link(bm, m)


def catmull(p0, p1, p2, p3, t):
    return 0.5 * ((2 * p1) + (-p0 + p2) * t + (2 * p0 - 5 * p1 + 4 * p2 - p3) * t * t + (-p0 + 3 * p1 - 3 * p2 + p3) * t ** 3)


def table(rows, x):
    """Smooth lookup in rows of (x, a, b, ...)."""
    x = min(max(x, rows[0][0]), rows[-1][0])
    i = next(i for i in range(len(rows) - 1) if x <= rows[i + 1][0])
    t = (x - rows[i][0]) / (rows[i + 1][0] - rows[i][0])
    q = [rows[max(i - 1, 0)], rows[i], rows[i + 1], rows[min(i + 2, len(rows) - 1)]]
    return [catmull(*(r[k] for r in q), t) for k in range(1, len(rows[0]))]


# --------------------------------------------------------------- motion
def key(ks, ph):
    """A smooth loop through evenly spaced keys (a short Fourier series, so nothing kinks)."""
    n = len(ks)
    return sum(ks) / n + sum(
        2 / n * sum(k * math.cos(2 * math.pi * h * (i / n - ph)) for i, k in enumerate(ks)) for h in (1, 2, 3))


# Angles in degrees over one stride, from the right foot landing. The left side is the same half a stride later.
# th, sh, ft: thigh, shin and foot, 0 hanging down and 90 pointing forward; ua, fa: upper arm and forearm, the same;
# uaf, faf: how far each leans out to the side; pyaw, pobl and tyaw, tobl: turn and tilt of hips and chest.
RUN = json.load(open(os.path.join(HERE, "runner_motion.json")))
WALK = dict(th=[29, 21, 8, -6, -14, -2, 22, 31], sh=[25, 4, 0, -10, -28, -46, -42, 3], ft=[108, 90, 90, 88, 68, 50, 78, 101],
            ua=[-22, -16, 0, 14, 21, 14, 0, -16], uaf=[9] * 8, fa=[-4, 4, 24, 44, 54, 42, 24, 6], faf=[2, 1, -4, -10, -14, -10, -4, 1],
            pyaw=[4, 3, 0, -3, -4, -3, 0, 3], pobl=[-1, -4, -2, 0, 1, 4, 2, 0], tyaw=[-6, -4, 0, 4, 6, 4, 0, -4],
            tobl=[0] * 8, lean=[4] * 8, sway=[0, -1, -1.5, -1, 0, 1, 1.5, 1])
STAND = dict(th=(4, -3), sh=(0, -6), ft=(90, 90), ua=(-2, 1), uaf=(9, 9), fa=(17, 21), faf=(-1, -1),
             pyaw=(0,), pobl=(1.5,), tyaw=(0,), tobl=(-1,), lean=(2,), sway=(0,))
BOUNCE = {"run": (.032, .19), "walk": (.016, .04)}  # how far the hips rise and fall, and when they are lowest
PLANTED = {"run": (.08, .30), "walk": (.06, .48)}  # when the right foot is flat or rolling on the ground


def ch(gait, c, ph, side=-1):
    if gait == "stand":
        return STAND[c][-1 if side > 0 else 0]
    ph += .5 if side > 0 else 0
    if gait == "walk":
        return key(WALK[c], ph)
    m, *hs = RUN[c]
    return m + sum(a * math.cos(2 * math.pi * k * ph) + b * math.sin(2 * math.pi * k * ph) for k, (a, b) in enumerate(hs, 1))


def D(a, f=0, side=1):
    """A unit vector `a` degrees forward of straight down, leaning `f` degrees out to its own side."""
    a, f = math.radians(a), math.radians(f)
    return np.array((math.sin(a) * math.cos(f), side * math.sin(f), -math.cos(a) * math.cos(f)))


# --------------------------------------------------------------- the body
SKIN = np.load(os.path.join(HERE, "runner_body.npz"))
BONES, UP_FROM = [str(b) for b in SKIN["bones"]], SKIN["parent"]
B = {b: i for i, b in enumerate(BONES)}
J0 = {b: SKIN["head"][i] for b, i in B.items()}  # where each bone starts, at rest
TAIL = {b: SKIN["tail"][i] for b, i in B.items()}
V0, W0 = SKIN["v"].astype(float), np.zeros((len(SKIN["v"]), len(BONES)))
np.put_along_axis(W0, SKIN["wi"].astype(int), SKIN["w"] / 65535, 1)
S = {-1: ".R", 1: ".L"}
HIP, KNEE, ANKLE, SHO, ELB, WRI = ({s: J0[b + S[s]] for s in S} for b in (
    "upperleg01", "lowerleg01", "foot", "upperarm01", "lowerarm01", "wrist"))
HIPS = (HIP[1] + HIP[-1]) / 2
L_TH, L_SH = np.linalg.norm(KNEE[1] - HIP[1]), np.linalg.norm(ANKLE[1] - KNEE[1])
ANK, SHOE = 0.095, 1.05
SOLE_LINE = ((-0.082, -0.090), (-0.05, -0.095), (0.06, -0.095), (0.12, -0.095), (0.17, -0.086), (0.20, -0.070))
LEFT = np.array((0, 1.0, 0))
unit = lambda v: v / np.linalg.norm(v)


def axes(d, side_axis):
    """A rotation whose columns are the hinge, the bone and what is square to both."""
    d = unit(d)
    h = unit(side_axis - d * (side_axis @ d))
    return np.stack((h, d, np.cross(h, d)), 1)


def spin(axis, deg):
    return np.array(Matrix.Rotation(math.radians(deg), 3, Vector(axis)))


def part_way(a, b, t):
    return np.array(Matrix(a).to_quaternion().slerp(Matrix(b).to_quaternion(), t).to_matrix())


def shortest(a, b):
    return np.array(Vector(a).rotation_difference(Vector(b)).to_matrix())


def foot_matrix(ank, pitch, yaw=0):
    return (Matrix.Translation(ank) @ Matrix.Rotation(-math.radians(pitch), 4, "Y") @ Matrix.Rotation(yaw, 4, "Z")
            @ Matrix.Translation((0, 0, -ANK)) @ Matrix.Scale(SHOE, 4) @ Matrix.Translation((0, 0, ANK)))


def toe_bend(x, z, bend):
    """Curl a shoe up at the ball of the foot. Works on arrays."""
    t = np.clip((np.asarray(x) - .085) / .045, 0, 1)
    a = np.radians(bend) * t * t * (3 - 2 * t)
    dx, dz = x - .10, z + .080
    return np.where(t > 0, .10 + dx * np.cos(a) - dz * np.sin(a), x), np.where(t > 0, -.080 + dx * np.sin(a) + dz * np.cos(a), z)


def sole_depth(pitch):
    """How far the sole reaches below the ankle with the foot at this pitch and the toes giving way."""
    x, z = toe_bend(*np.array(SOLE_LINE).T, min(32, max(0, -pitch)))
    depth = np.array([-(foot_matrix((0, 0, 0), pitch) @ Vector((a, 0, b))).z for a, b in zip(x, z)])
    return float(depth.max() + 0.004 * math.log(np.exp((depth - depth.max()) / 0.004).sum()))


def hips_turn(gait, ph):
    y, o, lean = (ch(gait, c, ph) for c in ("pyaw", "pobl", "lean"))
    return spin((0, 0, 1), y) @ spin((1, 0, 0), o) @ spin((0, 1, 0), lean * .4)


def leg_reach(gait, ph, side):
    """Where the video puts the ankle, seen from between the hips."""
    return (hips_turn(gait, ph) @ (HIP[side] - HIPS) + D(ch(gait, "th", ph, side)) * L_TH + D(ch(gait, "sh", ph, side)) * L_SH)


@functools.cache
def hip_height(gait):
    """The middle of the hips' rise and fall, set so the planted foot meets the ground."""
    rise, low = BOUNCE[gait]
    return float(np.mean([sole_depth(ch(gait, "ft", p) - 90) - leg_reach(gait, p, -1)[2] + rise * math.cos(4 * math.pi * (p - low))
                          for p in np.arange(*PLANTED[gait], .01)]))


# How far each joint of the index to little finger has turned, and which way the thumb's bones point (fingers, thumb side, palm).
HAND = {"fist": (((50, 122, 160), (58, 132, 170), (63, 138, 175), (66, 140, 176)), ((.72, .42, .55), (.80, .02, .60), (.74, -.30, .60))),
        "loose": (((18, 40, 54), (22, 48, 66), (27, 56, 76), (33, 62, 84)), ((.80, .42, .42), (.90, .16, .40), (.92, .02, .38)))}


FOOT_FIX = lambda ph: 0.0  # the treadmill locks the planted foot to its belt


def pose(gait, ph):
    """Every bone's move from rest as a 4x4, then each foot as (ankle, pitch, toe bend)."""
    R, feet = {}, {}
    low = BOUNCE.get(gait, (0, 0))[1]
    hips = hips_turn(gait, ph)
    if gait == "stand":
        z = max(sole_depth(0) - leg_reach(gait, 0, s)[2] for s in S) - .004
        at = np.array((0, 0, z))
    else:
        at = np.array((0, -.012 * math.cos(2 * math.pi * (ph - low)),
                       hip_height(gait) - .006 - BOUNCE[gait][0] * math.cos(4 * math.pi * (ph - low))))
    R["root"] = hips
    for side, e in S.items():
        hip, ank = at + hips @ (HIP[side] - HIPS), at + leg_reach(gait, ph, side)
        pitch = ch(gait, "ft", ph, side) - 90
        if gait == "run":
            ank[0] += FOOT_FIX(ph + .5 * (side > 0))
        floor = sole_depth(pitch)
        lift = ank[2] - floor - .010  # pressed flat onto the ground while planted
        lift = .006 * math.log1p(math.exp(lift / .006))
        ank[1:] = side * (.062 if gait == "run" else .085 if gait == "walk" else .125), floor + lift
        v, l1, l2 = ank - hip, L_TH, L_SH
        d, most = np.linalg.norm(v), (L_TH + L_SH) * .998
        if d > most - .04:  # ease into a straight leg, never a locked one
            d = most - .04 + .04 * math.tanh((d - most + .04) / .04)
        ank = hip + unit(v) * d
        bend = math.acos((l1 * l1 + d * d - l2 * l2) / (2 * l1 * d))
        fwd = unit(np.cross(unit(v), LEFT))
        knee = hip + (unit(v) * math.cos(bend) + fwd * math.sin(bend)) * l1
        thigh = axes(knee - hip, LEFT) @ axes(KNEE[side] - HIP[side], LEFT).T
        shin = axes(ank - knee, LEFT) @ axes(ANKLE[side] - KNEE[side], LEFT).T
        R["upperleg01" + e], R["upperleg02" + e] = part_way(hips, thigh, .75), thigh
        R["lowerleg01" + e] = R["lowerleg02" + e] = shin
        R["foot" + e] = spin((0, 1, 0), -pitch)
        t = min(1, lift / .05)
        feet[side] = ank, pitch, min(32, max(0, -pitch)) * (1 - t * t * (3 - 2 * t))
    ty, to, lean, sway = (ch(gait, c, ph) for c in ("tyaw", "tobl", "lean", "sway"))
    chest = spin((0, 0, 1), ty) @ spin((1, 0, 0), to - sway) @ spin((0, 1, 0), lean - 1)
    for b, t in (("spine05", .1), ("spine04", .3), ("spine03", .55), ("spine02", .8), ("spine01", 1)):
        R[b] = part_way(hips, chest, t)
    look = spin((0, 0, 1), ty * .12) @ spin((0, 1, 0), 2 + lean * .25)  # the head stays level and faces ahead
    for b, t in (("neck01", .3), ("neck02", .5), ("neck03", .75), ("head", 1)):
        R[b] = part_way(chest, look, t)
    for side, e in S.items():
        ua, uaf, fa, faf = (ch(gait, c, ph, side) for c in ("ua", "uaf", "fa", "faf"))
        R["clavicle" + e] = clav = chest @ spin((0, 0, 1), -side * max(-9, min(9, ua * .2)))
        upper, lower = D(ua, uaf + 3, side), D(fa, faf, side)
        rest_u, rest_l = ELB[side] - SHO[side], WRI[side] - ELB[side]
        hinge0, hinge = np.cross(rest_u, rest_l), np.cross(upper, lower)
        turned = axes(upper, hinge) @ axes(rest_u, hinge0).T
        swung = shortest(clav @ rest_u, upper) @ clav
        R["shoulder01" + e] = part_way(clav, swung, .35)
        R["upperarm01" + e], R["upperarm02" + e] = part_way(swung, turned, .4), turned
        R["lowerarm01" + e] = fore = axes(lower, hinge) @ axes(rest_l, hinge0).T
        dir0 = unit(J0["finger3-1" + e] - WRI[side])
        thumb0 = J0["finger2-1" + e] - J0["finger5-1" + e]
        thumb = np.cross(lower, LEFT) * math.cos(.5) - LEFT * side * math.sin(.5)
        hand = axes(lower, thumb) @ axes(dir0, thumb0).T
        R["lowerarm02" + e], R["wrist" + e] = part_way(fore, hand, .5), hand
        t0 = unit(thumb0 - dir0 * (thumb0 @ dir0))
        palm = np.cross(dir0, t0) * side  # out of the palm
        curl = np.cross(dir0, palm)
        bends, thumb_way = HAND["loose" if gait != "run" else "fist"]
        for f, (close, bend) in enumerate(zip((-8, -1, 5, 11) if gait == "run" else (-11, -1, 6, 13), bends), 2):  # neighbours touch, and curl more towards the little finger
            along = dir0 * math.cos(math.radians(close)) + t0 * math.sin(math.radians(close))
            shut = shortest(J0[f"finger{f}-2{e}"] - J0[f"finger{f}-1{e}"], along)
            for k, a in enumerate(bend, 1):
                R[f"finger{f}-{k}{e}"] = hand @ spin(curl, a) @ shut
        for k, way in enumerate(thumb_way, 1):  # folds across the palm, on its own hinge
            tip = J0[f"finger1-{k + 1}{e}"] if k < 3 else TAIL[f"finger1-3{e}"]
            R[f"finger1-{k}{e}"] = hand @ shortest(tip - J0[f"finger1-{k}{e}"], dir0 * way[0] + t0 * way[1] + palm * way[2])
    M = np.tile(np.eye(4), (len(BONES), 1, 1))
    for i, b in enumerate(BONES):
        p = UP_FROM[i]
        r, joint = R.get(b, M[p, :3, :3]), HIPS if p < 0 else J0[b]
        M[i, :3, :3] = r
        M[i, :3, 3] = (at if p < 0 else M[p, :3, :3] @ joint + M[p, :3, 3]) - r @ joint
    return M, feet


def bend_to(V, W, M):
    """Skin points to posed bones. Mostly dual quaternions, which keep a bent or twisted limb's volume."""
    flat = np.einsum("nij,nj->ni", (W @ M.reshape(-1, 16)).reshape(-1, 4, 4)[:, :3, :3], V) + (W @ M[:, :3, 3])
    q = np.array([Matrix(m[:3, :3]).to_quaternion() for m in M])
    t = M[:, :3, 3]
    qd = .5 * np.concatenate((-(t * q[:, 1:]).sum(1, keepdims=True), t * q[:, :1] + np.cross(t, q[:, 1:])), 1)
    w = W * np.where((q @ q.T)[W.argmax(1)] < 0, -1, 1)
    r, d = w @ q, w @ qd
    n = np.linalg.norm(r, axis=1, keepdims=True)
    r, d = r / n, d / n
    r0, rv, d0, dv = r[:, :1], r[:, 1:], d[:, :1], d[:, 1:]
    dual = V + 2 * np.cross(rv, np.cross(rv, V) + r0 * V) + 2 * (r0 * dv - d0 * rv + np.cross(rv, dv))
    return flat * .3 + dual * .7


# --------------------------------------------------------------- clothes
UNIT = (SHO[1][2] - HIPS[2]) / .418  # the outfits were drawn on a torso .418 from hip to shoulder


class At:
    """Where points sit on the resting body, in the terms a tailor would use."""

    def __init__(self, P, W, N=None):
        self.P, self.W, self.N = P, W, N
        self.h, self.f, self.s = (P[:, 2] - HIPS[2]) / UNIT, (P[:, 0] - HIPS[0]) / UNIT, P[:, 1] / UNIT
        self.arm, self.leg = (sum(W[:, i] for b, i in B.items() if b.startswith(names)) for names in (
            ("upperarm", "lowerarm", "wrist", "finger", "metacarpal"), ("upperleg", "lowerleg", "foot")))
        self.arm_t, self.leg_t = self.along(SHO, ELB, WRI), self.along(HIP, KNEE, ANKLE)

    def along(self, *joints):
        """0 at the shoulder or hip, 1 at the elbow or knee, 2 at the wrist or ankle."""
        side = np.where(self.P[:, 1] > 0, 1, -1)
        a, b, c = (np.stack([j[-1], j[1]])[(side > 0).astype(int)] for j in joints)
        out, near = np.zeros(len(side)), np.full(len(side), 9.0)
        for first, p, q in ((0, a, b), (1, b, c)):
            d = q - p
            u = np.clip(((self.P - p) * d).sum(1) / (d * d).sum(1), 0, 1)
            gap = np.linalg.norm(self.P - p - u[:, None] * d, axis=1)
            out, near = np.where(gap < near, first + u, out), np.minimum(gap, near)
        return out


def on_limb(joints, side, t):
    a, b, c = (j[side] for j in joints)
    return (a + (b - a) * t, unit(b - a)) if t < 1 else (b + (c - b) * (t - 1), unit(c - b))


def across(joints, t, reach):
    """Cuts square through both limbs at `t`."""
    return [(p, d, lambda P, p=p: np.linalg.norm(P - p, axis=1) < reach) for p, d in (on_limb(joints, s, t) for s in S)]


ARM, LEG = (SHO, ELB, WRI), (HIP, KNEE, ANKLE)
NECK, NECK_N = J0["neck01"] + np.array((0, 0, -.004)), unit(np.array((.42, 0, 1.0)))
above_neck = lambda P, up=0.0: (P - NECK) @ NECK_N - up
level = lambda h: [((0, 0, HIPS[2] + h * UNIT), (0, 0, 1), lambda P: (np.abs(P[:, 1]) < .24) & (np.abs(P[:, 2] - HIPS[2] - h * UNIT) < .06))]
round_neck = lambda up: [(NECK + NECK_N * up, NECK_N, lambda P: np.linalg.norm(P - NECK, axis=1) < .16)]
HANG = []  # the loose ones: (object, how tightly each point is held to the body, 0 to 1)
PARTS = []  # everything that bends with the body: (object, rest points, weights)


def body_mesh():
    bm = bmesh.new()
    dl = bm.verts.layers.deform.new()
    vs = [bm.verts.new(v) for v in V0]
    for v, ii, ww in zip(vs, SKIN["wi"], SKIN["w"]):
        for i, w in zip(ii, ww):
            if w:
                v[dl][int(i)] = w / 65535
    for f in SKIN["f"]:
        bm.faces.new([vs[i] for i in f])
    bm.normal_update()
    return bm


@functools.cache
def whole():
    bm = body_mesh()
    return bm, BVHTree.FromBMesh(bm)


def carve(cuts, keep):
    """The part of the body's surface where `keep(At)` holds, cut cleanly along planes."""
    bm = whole()[0].copy()
    dl = bm.verts.layers.deform.active
    for co, no, near in cuts:
        fs = np.array(bm.faces[:], object)
        fs = fs[near(np.array([f.calc_center_median() for f in bm.faces]))]
        bmesh.ops.bisect_plane(bm, geom=[*fs, *{e for f in fs for e in f.edges}, *{v for f in fs for v in f.verts}],
                               dist=1e-5, plane_co=co, plane_no=no)
    bm.verts.index_update()
    P = np.array([v.co for v in bm.verts])
    W = np.zeros((len(P), len(BONES)))
    for v in bm.verts:
        for i, w in v[dl].items():
            W[v.index, i] = w
    W /= W.sum(1, keepdims=True)
    faces = [[v.index for v in f.verts] for f in bm.faces]
    bm.free()
    ok = keep(At(np.array([P[f].mean(0) for f in faces]), np.array([W[f].mean(0) for f in faces])))
    faces = [f for f, k in zip(faces, ok) if k]
    used = np.unique(np.concatenate(faces))
    new = np.zeros(len(P), int)
    new[used] = np.arange(len(used))
    return P[used], W[used], [[int(new[i]) for i in f] for f in faces]


def mesh(P, faces, m, name="part"):
    me = bpy.data.meshes.new(name)
    me.from_pydata(P.tolist(), [], faces)
    me.polygons.foreach_set("use_smooth", np.ones(len(me.polygons), bool))
    o = bpy.data.objects.new(name, me)
    bpy.context.collection.objects.link(o)
    me.materials.append(m)
    return o


def garment(cuts, keep, m, ease, smooth=6, thick=.0022, shape=None):
    """Cloth cut from the body: lifted off the skin by `ease`, then relaxed so it spans hollows as fabric does."""
    P, W, faces = carve(cuts, keep)
    o = mesh(P, faces, m)
    me = o.data
    N = np.empty(len(P) * 3)
    me.vertices.foreach_get("normal", N)
    N = N.reshape(-1, 3)
    at = At(P, W, N)
    E = np.array([e.vertices[:] for e in me.edges])
    count = np.zeros(len(E), int)
    ids = {tuple(sorted(e)): i for i, e in enumerate(E.tolist())}
    for f in faces:
        for a, b in zip(f, f[1:] + f[:1]):
            count[ids[tuple(sorted((a, b)))]] += 1
    rim = np.zeros(len(P), bool)
    rim[E[count == 1].ravel()] = True
    link_ = E[(count == 1) | ~(rim[E[:, 0]] | rim[E[:, 1]])]  # an edge moves along itself, never inwards
    inner = E[(count > 1) & (rim[E[:, 0]] != rim[E[:, 1]])]
    loose = P + N * ease
    if shape is not None:
        loose = loose + shape(at)
    tree = whole()[1]
    for step in range(3 if smooth else 0):
        for _ in range(smooth):
            total, n = np.zeros_like(P), np.zeros((len(P), 1))
            for a, b in ((0, 1), (1, 0)):
                np.add.at(total, link_[:, a], loose[link_[:, b]])
                np.add.at(n, link_[:, a], 1)
                hit = ~rim[inner[:, a]]
                np.add.at(total, inner[hit, a], loose[inner[hit, b]])
                np.add.at(n, inner[hit, a], 1)
            loose = np.where(n > 0, loose * .4 + total / np.maximum(n, 1) * .6, loose)
        for i, p in enumerate(loose):  # never inside the skin
            q, nn, *_ = tree.find_nearest(p)
            gap = (Vector(p) - q).dot(nn)
            if gap < ease:
                loose[i] += np.array(nn) * (ease - gap)
    if thick:
        s = o.modifiers.new("t", "SOLIDIFY")
        s.thickness, s.offset = thick, 1
    PARTS.append((o, loose, W))
    return o, at


def pipe(path, m, r, off):
    """A cord laid on the body: each step is a point inside a limb and the way out to the skin."""
    tree, pts = whole()[1], []
    for p, out in path:
        q, nn, *_ = tree.ray_cast(Vector(p) + Vector(out).normalized() * .16, -Vector(out))
        pts.append(q + nn * off)
    pts = [sum(pts[max(0, i - 2):i + 3], Vector()) / len(pts[max(0, i - 2):i + 3]) for i in range(len(pts))]
    o = tube(pts, [r] * len(pts), m, 8)
    P = np.array([v.co for v in o.data.vertices])
    PARTS.append((o, P, W0[[np.argmin(((V0 - p) ** 2).sum(1)) for p in P]]))


def stick(o, bone):
    """Fix a small part to one bone."""
    P = np.empty(len(o.data.vertices) * 3)
    o.data.vertices.foreach_get("co", P)
    W = np.zeros((len(P) // 3, len(BONES)))
    W[:, B[bone]] = 1
    PARTS.append((o, P.reshape(-1, 3), W))


# --------------------------------------------------------------- outfits
REFLECT = lambda: mat("2DD4BF", 0.25, 0.3, glow=0.22)
OUTFIT = {
    "ember": dict(ease=.004, sleeve=.60, tight=.62, flare=0, sock=("FFF4E2", "0F766E"), shades=("5B2E14", "33200F"),
                  hat=("FFF4E2", "C2410C", "C2410C"), shoe="glide", top="E8641C", pants="2A1A10"),
    "dune": dict(ease=.013, sleeve=1.42, tight=.60, flare=.022, sock=("E8DDC7", "B79A76"), shades=("7A4A22", "26332A"),
                 hat=("8C9A7B", "8C9A7B", "E8DDC7"), shoe="foam", top="CDB89A", pants="8C9A7B"),
    "night": dict(ease=.006, sleeve=1.93, tight=1.86, flare=0, sock=("2A1D17", "2DD4BF"), shades=("15100D", "0F5A54"),
                  hat=("3A2A22", "3A2A22", "2DD4BF"), shoe="retro_night", top="3A2A22", pants="2A1D17"),
    "tide": dict(ease=.007, sleeve=.50, tight=.40, flare=.020, sock=("FFF4E2", "0F766E"), shades=("15100D", "1C2B25"),
                 hat=None, shoe="retro_tide", top="0F766E", pants="FFF4E2"),
}


def top_paint(name, a, sleeve_end):
    """Which colour each part of the top is."""
    arm = either(a.arm - .5, np.abs(a.P[:, 1]) - .21)  # past the armhole seam
    sleeve = both(np.abs(a.P[:, 1]) - .15, arm)
    body, t, h, side = -arm, a.arm_t, a.h, np.abs(a.N[:, 1])
    line = lambda w, lo, hi: both(w - np.abs(a.P[:, 1]), a.f, h - lo, hi - h)
    if name == "ember":
        return [(both(sleeve, t - sleeve_end + .09), "2A1A10"), (line(.0032, .06, .50), "FFF4E2"), (both(sleeve, t - .24), "E8641C"),
                (h - (.40 - .30 * a.f - .9 * np.maximum(0, np.abs(a.s) - .16)), "F59E4B"), (both(body, .21 + .45 * a.f - h), "B8430F")]
    if name == "dune":
        return [(line(.0035, .28, .56), "5B4A38"), (either(both(body, .088 - h), both(sleeve, t - 1.32)), "B7A17F")]
    if name == "night":
        return [(line(.0032, .05, .56), "2DD4BF"),
                (either(both(sleeve, t - 1.84), both(body, .09 - h)), "241813"), (both(body, side - .80, .40 - h), "2A1D17")]
    return [(either(both(sleeve, t - sleeve_end + .06), h - .60), "0B5A54"),
            (either(both(sleeve, t - sleeve_end + .16, sleeve_end - .10 - t), both(body, h - .330, .368 - h)), "FFF4E2"),
            (both(body, h - .305, .322 - h), "E8641C")]


def pants_paint(name, a, end):
    band = {"ember": "1B0E05", "dune": "7D8B6D", "night": "1B0E05", "tide": "0F766E"}[name]
    rules = [(a.h - .064, band)]
    if name in ("ember", "tide"):
        rules.append((both(a.leg_t - end + .05, a.leg - .3), "E8641C" if name == "ember" else "0F766E"))
    if name == "tide":  # a stripe down each side
        rules.append((both(.011 - np.abs(a.P[:, 0] - HIPS[0] + .004), np.abs(a.N[:, 1]) - .5), "0F766E"))
    return rules


@functools.cache
def relief():
    """How far each point of the skin stands out from its surroundings, in millimetres."""
    E = np.concatenate([SKIN["f"][:, [i, (i + 1) % 4]] for i in range(4)]).astype(int)
    deg, X = np.maximum(1, np.bincount(E.ravel(), minlength=len(V0)))[:, None], V0
    for _ in range(60):
        X = X * .4 + np.stack([np.bincount(E[:, 0], X[E[:, 1], i], len(X)) + np.bincount(E[:, 1], X[E[:, 0], i], len(X))
                               for i in range(3)], 1) / deg * .6
    n = np.empty(len(V0) * 3)
    whole_body = mesh(V0, SKIN["f"].tolist(), skin())
    whole_body.data.vertices.foreach_get("normal", n)
    bpy.data.objects.remove(whole_body)
    r = ((V0 - X) * n.reshape(-1, 3)).sum(1) * 1000
    for _ in range(5):
        r = r * .4 + (np.bincount(E[:, 0], r[E[:, 1]], len(r)) + np.bincount(E[:, 1], r[E[:, 0]], len(r))) / deg[:, 0] * .6
    return r


def dress(name):
    """Build the outfit on the resting body, and the skin it leaves bare."""
    o = OUTFIT[name]
    ease, end, hem = o["ease"], o["sleeve"], o["tight"]
    no_arm = lambda a: a.arm < .5
    part, a = garment(across(ARM, end, .10) + level(.055) + round_neck(0),
                      lambda a: (above_neck(a.P) < 0) & np.where(no_arm(a), a.h > .055, a.arm_t < end),
                      cloth(o["top"]), ease, 22 if ease > .008 else 9,
                      shape=lambda a: a.N * (np.array((1, 1, 0)) * np.clip((.20 - a.h) / .06, 0, 1)[:, None] * .013 * no_arm(a)[:, None]))
    paint_on(part, top_paint(name, a, end), o["top"], rough=.9 if name == "dune" else .6 if name == "night" else .78,
             sheen=.5 if name == "dune" else .25)
    if ease > .01:  # hangs from the shoulders
        HANG.append((part, np.clip(np.where(no_arm(a), (a.h - .10) / .28, 1.2 - .7 * a.arm_t), .02, 1) ** 2))
    tall = {"dune": .040, "night": .036}.get(name, .011)
    garment(round_neck(-.004) + round_neck(tall), lambda a: (above_neck(a.P) > -.004) & (above_neck(a.P) < tall) & no_arm(a),
            cloth({"ember": "9A3412", "dune": "B7A17F", "night": "241813", "tide": "0B5A54"}[name]), ease + .002, 3, .003)

    def flare(a):  # loose legs stand off the thigh, more towards the hem
        side = np.where(a.P[:, 1] > 0, 1, -1)
        axis = np.stack([HIP[s] + (KNEE[s] - HIP[s]) * np.clip(a.leg_t, 0, 1)[:, None] for s in S])[(side > 0).astype(int), np.arange(len(side))]
        out = a.P - axis
        out[:, 2] = 0
        return out / np.linalg.norm(out, axis=1, keepdims=True) * (o["flare"] * np.clip(a.leg_t / hem, 0, 1) ** 1.5 * (a.leg > .3))[:, None]
    snug = o["flare"] == 0
    part, a = garment(across(LEG, hem, .17 if hem < 1 else .10) + level(.080), lambda a: no_arm(a) & (a.h < .080) & (a.leg_t < hem),
                      cloth(o["pants"]), .0032 if snug else .007, 4 if snug else 16, shape=flare)
    paint_on(part, pants_paint(name, a, hem), o["pants"])
    if not snug:  # hangs from the waistband
        HANG.append((part, np.where(a.h > .06, 1, np.clip(.30 - a.leg_t / hem * .30, .012, .3))))
    sock, band = o["sock"]
    garment(across(LEG, 1.74, .12), lambda a: (a.leg_t > 1.74) & (a.P[:, 2] > .072), cloth(sock), .0030, 2)
    if hem < 1.74:
        garment(across(LEG, 1.775, .12) + across(LEG, 1.82, .12), lambda a: (a.leg_t > 1.775) & (a.leg_t < 1.82) & (a.leg > .5), cloth(band),
                .0040, 2)
    if name == "night":  # reflective piping down the outside of each arm and leg
        for side in S:
            for joints, t0, t1, out in ((ARM, .12, 1.80, (0, side * .7, .7)), (LEG, .02, 1.78, (0, side, 0))):
                pipe([(on_limb(joints, side, t)[0], out) for t in np.linspace(t0, t1, 44)], REFLECT(), .0034, ease + .003)

    garment(across(ARM, 1.80, .08) + across(ARM, 1.88, .08), lambda a: (a.P[:, 1] < 0) & (a.arm_t > 1.80) & (a.arm_t < 1.88) & (a.arm > .5),
            mat("1B0E05", .45), .0035, 4, .003)
    p, along = on_limb(ARM, -1, 1.84)
    back = unit(np.cross(along, J0["finger2-1.R"] - J0["finger5-1.R"]))  # the back of the hand
    stick(ball(p + back * .031, .017, mat("FFB45A", .15, .8, 1), (1, 1, .55), Vector((0, 0, 1)).rotation_difference(Vector(back)).to_matrix()),
          "lowerarm02.R")

    bare = At(np.array([V0[f].mean(0) for f in SKIN["f"]]), np.array([W0[f].mean(0) for f in SKIN["f"]]))
    under = (np.where(no_arm(bare), (bare.h > .09) & (above_neck(bare.P) < -.025), bare.arm_t < end - .10)
             | (no_arm(bare) & (bare.h < .10) & (bare.leg_t < hem - .14)) | (bare.leg_t > 1.80))
    part = mesh(V0, SKIN["f"][~under].tolist(), skin())
    part.data.attributes.new("relief", "FLOAT", "POINT").data.foreach_set("value", relief().astype(np.float32))
    part["skin"] = 1
    PARTS.append((part, V0, W0))


def struts(V, E, reach=4):
    """Links straight across a few rows of the weave, which stop a hem from curling."""
    near = [[] for _ in V]
    for a, b in E:
        near[a].append(b)
        near[b].append(a)
    out = set()
    for v, first in enumerate(near):
        for at in first:
            was = v
            for _ in range(reach - 1):
                d = V[at] - V[was]
                on = max(near[at], key=lambda n: (V[n] - V[at]) @ d / (np.linalg.norm(V[n] - V[at]) + 1e-9))
                if (V[on] - V[at]) @ d <= 0:
                    break
                was, at = at, on
            else:
                out.add((min(v, at), max(v, at)))
    return np.array(sorted(out))


def drape(gait):
    """Let the loose clothes swing: a small cloth solver, run for three strides so the last one loops."""
    held = {o.name: (V, W) for o, V, W in PARTS}
    if not HANG:
        return {}
    n, sub, strides = (N[gait], 3, 3) if gait != "stand" else (1, 60, 1)
    a = At(V0, W0)
    solid = (a.arm < .4) & (a.h < .52) & (a.leg_t < 1.25)
    F = SKIN["f"][solid[SKIN["f"]].all(1)]
    used = np.unique(F)
    new = np.zeros(len(V0), int)
    new[used] = np.arange(len(used))
    F, BV, BW = new[F].tolist(), V0[used], W0[used]
    cloths = []
    for o, hold in HANG:
        V, W = held[o.name]
        E = np.array([e.vertices[:] for e in o.data.edges])
        stiff = struts(V, E)
        soft = np.concatenate((np.full(len(E), .22), np.full(len(stiff), .5)))
        E = np.concatenate((E, stiff))
        cloths.append(dict(name=o.name, V=V, W=W, E=E, soft=soft, gap=.013 if o.name == HANG[0][0].name and len(HANG) > 1 else .005, L=np.linalg.norm(V[E[:, 0]] - V[E[:, 1]], axis=1), hold=hold[:, None], free=np.where(hold < .5)[0],
                           deg=np.maximum(1, np.bincount(E.ravel(), minlength=len(V)))[:, None], frames=[]))
    dt = {"run": .667, "walk": 1.1, "stand": 1}[gait] / (n * sub)
    push = np.array((-5.5 if gait == "run" else -1.5 if gait == "walk" else 0, 0, -9.8)) * dt * dt  # headwind and gravity
    for step in range(n * sub * strides + 1):
        M, _ = pose(gait, 0 if gait == "stand" else step / (n * sub) % 1)
        tree = BVHTree.FromPolygons(bend_to(BV, BW, M).tolist(), F)
        for c in cloths:
            home = bend_to(c["V"], c["W"], M)
            if step == 0:
                c["x"] = c["was"] = home
            x, was, E = c["x"], c["was"], c["E"]
            nx = x + (x - was) * .965 + push
            nx += (home - nx) * c["hold"]
            for _ in range(10):
                d = nx[E[:, 1]] - nx[E[:, 0]]
                long = np.linalg.norm(d, axis=1)
                k = (long - c["L"]) / np.maximum(long, 1e-6)
                d *= (np.where(k > 0, .5, c["soft"]) * k)[:, None]  # cloth resists stretching more than folding
                fix = np.stack([np.bincount(E[:, 0], d[:, i], len(x)) - np.bincount(E[:, 1], d[:, i], len(x)) for i in range(3)], 1)
                nx += fix / c["deg"] * 1.6 * (1 - c["hold"])
            mean = np.stack([np.bincount(E[:, 0], nx[E[:, 1], i], len(x)) + np.bincount(E[:, 1], nx[E[:, 0], i], len(x)) for i in range(3)], 1)
            nx += (mean / c["deg"] - nx) * .10 * (1 - c["hold"])  # stiff enough that folds stay broad
            for i in c["free"]:
                p = nx[i]
                q, nn, *_ = tree.find_nearest(p, .06)
                if q is not None:
                    gap = (Vector(p) - q).dot(nn)
                    if gap < c["gap"]:
                        nx[i] += np.array(nn) * (c["gap"] - gap)
            c["was"], c["x"] = x, nx
            if step % sub == 0:
                c["frames"].append(nx)
    out = {}
    for c in cloths:
        if gait == "stand":
            out[c["name"]] = [c["frames"][-1]] * N[gait]
            continue
        two, three = c["frames"][n:2 * n], c["frames"][2 * n:3 * n]
        k = n // 4  # the end of the stride leans into the one before it, so the last frame meets the first
        out[c["name"]] = [three[i] + (two[i] - three[i]) * max(0, (i - n + k + 1) / (k + 1)) for i in range(n)]
    return out


def build_body(name, gait, f):
    M, feet = pose(gait, f / N[gait])
    for o, V, W in PARTS:
        P = DRAPED[o.name][f] if o.name in DRAPED else bend_to(V, W, M)
        o.data.vertices.foreach_set("co", P.astype(np.float32).ravel())
        o.data.update()
    H = Matrix(M[B["head"]])
    for p in HEAD:
        p.matrix_world = H
    for side, shoe in zip(S, SHOES):
        ank, pitch, bend = feet[side]
        for p, rest in shoe:
            p.matrix_world = foot_matrix(ank, pitch)
            x, z = toe_bend(rest[:, 0], rest[:, 2], bend)
            p.data.vertices.foreach_set("co", np.stack((x, rest[:, 1], z), 1).astype(np.float32).ravel())
            p.data.update()


# --------------------------------------------------------------- head, hair, hats


# The hats and glasses were made for a rounder head: where they sit on this one, and how much they shrink.
CROWN = Vector((.0525, 0, 1.718))  # the middle of the skull: hats, bands and hair are measured out from here


def out(th, ph):
    return Vector((math.cos(ph) * math.cos(th), math.cos(ph) * math.sin(th), math.sin(ph)))


def scalp(u):
    """How far the skin is from the middle of the skull, that way."""
    return .2 - whole()[1].ray_cast(CROWN + u * .2, -u)[3]


def around(z, slope):
    """The line where a tilted plane meets the head, as an elevation for each way round."""
    line = []
    for j in range(121):
        th, lo, hi = 2 * math.pi * j / 120, -1.2, 1.5
        for _ in range(18):
            ph = (lo + hi) / 2
            p = CROWN + out(th, ph) * scalp(out(th, ph))
            lo, hi = (lo, ph) if p.z > z + slope * (p.x - CROWN.x) else (ph, hi)
        line.append(ph)

    def at(th):
        t = th % (2 * math.pi) / math.pi * 60
        return line[int(t)] + (line[int(t) + 1] - line[int(t)]) * (t - int(t))
    return at


def wrap(lo, hi, lift, m, thick=.0018, n=160, pick=None):
    """Something worn on the head, from the line `lo` up to `hi`, `lift` clear of the skin."""
    rings = []
    for i in range(49):
        ring = []
        for j in range(n):
            th = 2 * math.pi * j / n
            ph = lo(th) + (hi(th) - lo(th)) * i / 48
            ring.append(CROWN + out(th, ph) * (scalp(out(th, ph)) + lift(th, ph)))
        rings.append(ring)
    o = loft(rings, m, caps=False, pick=pick)
    if thick:
        s = o.modifiers.new("t", "SOLIDIFY")
        s.thickness, s.offset = thick, 1
    return o


def cap(main, visor, trim):
    """A six-panel cap: a rounded crown down to the tops of the ears and a curved visor."""
    rim = around(1.733, .24)

    def lift(th, ph):
        u = out(th, ph)
        dome = ((math.hypot(u.x / .102, u.y / .0800)) ** 2.35 + abs(u.z / .110) ** 2.35) ** (-1 / 2.35)
        gap = dome - scalp(u) - .0045
        return .0045 + (gap + math.sqrt(gap * gap + 1.6e-5)) / 2  # whichever is further out, blended
    on = lambda th, ph, more=0.0: CROWN + out(th, ph) * (scalp(out(th, ph)) + lift(th, ph) + more)
    wrap(rim, lambda th: math.pi / 2, lift, cloth(main, .82))
    seam = cloth(main, .9)
    for k in range(6):
        th = k * math.pi / 3
        tube([on(th, rim(th) + (math.pi / 2 - rim(th)) * i / 40, .0018) for i in range(41)], [.0009] * 41, seam, 6)
        ball(on(th + math.pi / 6, 1.02, .0006), .0019, seam)
    ball(on(0, math.pi / 2, .002), .0062, cloth(trim), scale=(1, 1, .55))
    rows = []
    for i in range(61):
        s = -1 + i / 30
        a, th = s * math.pi / 2, s * 1.22
        inner = on(th, rim(th) + .012, .0005)
        y = .0755 * math.sin(a) + .0085 * math.sin(2 * a)
        tip = Vector((.093 + .133 * math.cos(a) ** .72 if abs(s) < 1 else .093, y, inner.z - .006 - .013 * (y / .08) ** 2))
        tip = inner.lerp(tip, min(1, 2.2 * math.cos(a)) if abs(s) < 1 else 0)  # the corners run out into the crown
        row = [inner.lerp(tip, t) + Vector((0, 0, .004 * math.sin(math.pi * t) * math.cos(a))) for t in (k / 10 for k in range(11))]
        half = Vector((0, 0, .0004 + .0012 * min(1, 3 * math.cos(a))))
        rows.append([p + half for p in row] + [p - half for p in reversed(row)])
    loft(rows, [cloth(visor, .8), cloth(trim, .8)], pick=lambda i, j: 1 if 11 <= j < 21 else 0)


HAIRLINE = [(0, 1.7720), (.55, 1.7680), (.80, 1.7560), (.98, 1.7400), (1.06, 1.7060), (1.24, 1.7060), (1.36, 1.7160), (1.80, 1.7160),
            (2.05, 1.6900), (2.40, 1.6640), (math.pi, 1.6560)]  # way round from the front, and how low the hair comes


def hair(volume):
    """Cropped hair grown from the scalp: shaved close at the edges, `volume` deep on top."""
    def line(th):
        z = table(HAIRLINE, abs(math.atan2(math.sin(th), math.cos(th))))[0]
        lo, hi = -1.0, 1.4
        for _ in range(18):
            ph = (lo + hi) / 2
            lo, hi = (lo, ph) if CROWN.z + math.sin(ph) * scalp(out(th, ph)) > z else (ph, hi)
        return ph

    def lift(th, ph):
        u = out(th, ph)
        p = CROWN + u * scalp(u)
        top = min(1, max(0, (p.z - 1.752 - .24 * (p.x - CROWN.x)) / .028))
        edge = min(1, max(0, (ph - line(th)) / .10))
        return .0003 + .0019 * edge + volume * top * top * (3 - 2 * top) * (1 + .22 * noise.noise(p * 260))
    wrap(line, lambda th: math.pi / 2, lift, mat("2B1A12", .72, bump=.35), thick=0)




def glasses(frame, lens):
    """Classic acetate sunglasses: softly squared lenses, a heavier brow, a saddle bridge and flat temples."""
    fit = Vector
    front = lambda y: .1675 - 4.0 * y * y  # the front curves back around the face
    acetate, tint = mat(frame, .22, coat=1.0), mat(lens, .05, .35, 1.0)
    turns = [2 * math.pi * i / 48 for i in range(48)]

    def edge(side, t, size=1.0):
        c, s = math.cos(t), math.sin(t)
        out, up = (math.copysign(abs(v) ** (2 / 3.1), v) * size for v in (c, s))
        y = .0350 + .0282 * out * (1 + .10 * up)
        return fit((front(y), side * y, 1.6910 + .0222 * up + .0030 * out * (up > 0) * up))
    for side in (-1, 1):
        rim = [edge(side, t) for t in turns]
        tube([*rim, rim[0]], [.0028 + .0016 * max(0, math.sin(t)) for t in (*turns, 0)], acetate, 12, caps=("flat", "flat"))
        rings = [[edge(side, t, r) + Vector((.0022 * (1 - r * r), 0, 0)) for t in turns] for r in (1, .85, .65, .4, .15, .02)]
        loft(rings, tint, caps=False)
        hinge = edge(side, math.radians(28))
        tube([hinge, fit((.146, side * .0672, 1.7045)), fit((.128, side * .0715, 1.7055)), fit((.085, side * .0765, 1.7075)),
              fit((.050, side * .0800, 1.7085)), fit((.030, side * .0800, 1.7020)), fit((.018, side * .0775, 1.6860))],
             [.0040, .0044, .0042, .0036, .0034, .0034, .0030], acetate, 12, squash=.55)
    tube([edge(-1, math.radians(158)), fit((.1705, -.0045, 1.7005)), fit((.1705, .0045, 1.7005)), edge(1, math.radians(158))],
         [.0030, .0034, .0034, .0030], acetate, 12)


def face():
    """Eyeballs in the body's empty sockets, and brows. Outdoors the sunglasses cover both."""
    white, iris, pupil = mat("D9CFC6", .18), mat("3A2415", .12), mat("0B0806", .08)
    turns = [2 * math.pi * i / 32 for i in range(32)]
    for side in (-1, 1):
        at, r = Vector((.1335, side * .0330, 1.6968)), .0121
        polar = [math.radians(a) for a in (.5, 5, 10, 15, 21, 27, 35, 48, 65, 90, 120, 150, 179)]  # from the pupil back
        loft([[at + Vector((math.cos(a), math.sin(a) * math.cos(t), math.sin(a) * math.sin(t))) * r for t in turns] for a in polar],
             [white, iris, pupil], caps=False, pick=lambda i, j: 2 if i < 2 else 1 if i < 5 else 0)
        brow = []
        for y, z in ((.015, 1.7100), (.025, 1.7130), (.036, 1.7142), (.046, 1.7130), (.054, 1.7100)):
            x = whole()[1].ray_cast(Vector((.4, side * y, z)), Vector((-1, 0, 0)))[0].x
            brow.append((x + .0004, side * y, z))
        tube(brow, [.0021, .0025, .0023, .0019, .0010], mat("2B1A12", .72, bump=.35), 12, squash=.4)


def make_head(name, indoors=False):
    """Hair, and what the outfit wears on it. Indoors there is no sun: no cap, no glasses."""
    o = OUTFIT[name]
    if indoors:
        face()
    else:
        glasses(*o["shades"])
    hair(.010 if indoors or not o["hat"] else 0)
    if o["hat"]:
        if not indoors:
            cap(*o["hat"])
    else:  # a fat towelling sweatband in three colours
        lo, hi = around(1.722, .24), around(1.757, .24)

        def terry(th, ph):
            t = 2 * (ph - lo(th)) / (hi(th) - lo(th)) - 1
            loops = noise.noise(out(th, ph) * 95) * .0011 + noise.noise(out(th, ph) * 40) * .0004
            seam = min(1, abs(abs(t) - 1 / 3) / .05)  # each colour is knitted as its own roll
            return .0024 + .0056 * max(0, 1 - t ** 4) ** .5 - .0012 * (1 - seam) + loops
        wrap(lo, hi, terry, [mat(c, .95, sheen=.6, bump=.5) for c in ("0F766E", "FFF4E2", "E8641C")], .002, 560, lambda i, j: i // 16)
# --------------------------------------------------------------- shoes
class Last:
    """The shape of an upper: rows of (x, half-width, bottom, top)."""

    def __init__(self, rows, p=2.4):
        self.rows, self.p = rows, p

    def pt(self, x, t, g=0.0):
        w, zb, zt = table(self.rows, x)
        cz, hz = (zb + zt) / 2, (zt - zb) / 2
        c, s = math.cos(t), math.sin(t)
        return Vector((x, math.copysign(abs(c) ** (2 / self.p), c) * (w + g),
                       cz + math.copysign(abs(s) ** (2 / self.p), s) * (hz + g)))

    def mesh(self, choose, rough=.8, bump=0.0, nx=180, nt=192):
        """The upper as one surface; `choose(x, angle)` over arrays returns (rules, other colour)."""
        x0, x1 = self.rows[0][0], self.rows[-1][0]
        xs = [x0 + (x1 - x0) * i / nx for i in range(nx + 1)]
        ts = [2 * math.pi * j / nt for j in range(nt)]
        o = loft([[self.pt(x, t) for t in ts] for x in xs], mat("808080"))
        x, t = np.meshgrid(np.array(xs), np.array(ts), indexing="ij")
        paint_on(o, *choose(x.ravel(), t.ravel()), rough=rough, sheen=.2, bump=bump)
        return o


UPPER = [(-.086, .016, -.046, -.008), (-.076, .040, -.056, .026), (-.052, .050, -.060, .040), (-.010, .050, -.060, .028),
         (.035, .053, -.060, .012), (.085, .056, -.062, -.008), (.130, .053, -.062, -.020), (.172, .042, -.060, -.028),
         (.198, .022, -.056, -.038), (.206, .006, -.052, -.046)]


def side_t(t):
    """0 at the sole, 1 along the top of the foot, the same on both sides."""
    return (np.sin(t) + 1) / 2


def laces(L, m, xs=(.012, .034, .056, .078), bow=True):
    top = math.pi / 2
    for i, x in enumerate(xs):
        for a, b in ((-.55, .55), (.55, -.55)):
            tube([L.pt(x + .000, top + a, .0035), L.pt(x + .011, top, .0075), L.pt(x + .022, top + b, .0035)],
                 [.0036] * 3, m, 8)
    if bow:
        c = L.pt(xs[0], top, .012)
        for s in (-1, 1):
            axis, across = Vector((.006, s * .017, .002)), Vector((.008, -s * .002, .006))
            loop = [c + axis * (1 - math.cos(a)) + across * math.sin(a) * .8 for a in (2 * math.pi * i / 20 for i in range(21))]
            tube(loop, [.0031] * 21, m, 8)
            tube([c, c + Vector((.018, s * .012, -.006)), c + Vector((.026, s * .030, -.024))], [.0033] * 3, m, 8)


def collar(m, r=.0080, z=.026):
    loop = [(-.028 + .040 * math.cos(a), .038 * math.sin(a), z - .009 * math.cos(a) + .006 * math.cos(2 * a))
            for a in (2 * math.pi * i / 36 for i in range(37))]
    tube(loop, [r] * 37, m, 14)


def seam_line(L, pts, m, r=.0024):
    """A raised stitch or cord through (x, angle) points on an upper."""
    path = []
    for (x0, t0), (x1, t1) in zip(pts, pts[1:]):
        path += [L.pt(x0 + (x1 - x0) * i / 8, t0 + (t1 - t0) * i / 8, .0016) for i in range(8)]
    path.append(L.pt(*pts[-1], .0016))
    tube(path, [r] * len(path), m, 8)


def both_sides(L, pts, m, r=.0024):
    seam_line(L, [(x, math.pi + a) for x, a in pts], m, r)
    seam_line(L, [(x, -a) for x, a in pts], m, r)


def slab(rows, m, p=3.2, wave=None, n=64, nx=70):
    """A sole layer from rows of (x, half-width, bottom, top)."""
    L = Last(rows, p)
    x0, x1 = rows[0][0], rows[-1][0]
    rings = []
    for i in range(nx + 1):
        x = x0 + (x1 - x0) * i / nx
        ring = [L.pt(x, 2 * math.pi * j / n) for j in range(n)]
        if wave:
            ring = [wave(v) for v in ring]
        rings.append(ring)
    return loft(rings, m)


def shoe_glide():
    deep, cream, ink = cloth("7C2D12", .6), mat("FFF4E2", .5), mat("1B0E05", .55)
    L = Last([(x, w, max(zb, -.052), zt) for x, w, zb, zt in UPPER])

    def panels(x, t):
        v = side_t(t)
        return [(-.052 + .10 * (v - .35) ** 2 - x, "7C2D12"),  # heel counter
                (both(.18 + .30 * np.clip((.07 - x) / .12, 0, 1) - v, x + .06), "9A3412"),  # low swept overlay
                (both(x - .165, .52 - v), "7C2D12")], "D9520F"
    L.mesh(panels, rough=.7, bump=.25)

    def split(x):  # the colour break, high at the heel and running out under the forefoot
        return np.interp(x, [-.10, -.05, 0, .045, .085], [-.057, -.064, -.078, -.090, -.102])

    def carve(v):  # the lower wedge sits a step in, which gives the break a sharp lit edge
        d = min(1, max(0, (float(split(v.x)) - v.z) / .003))
        return Vector((v.x, v.y - math.copysign(.0045 * d, v.y) * min(1, abs(v.y) / .025), v.z))
    sole = slab([(-.100, .016, -.074, -.052), (-.088, .050, -.087, -.048), (-.060, .061, -.095, -.047),
                 (-.010, .056, -.095, -.049), (.055, .060, -.095, -.050), (.110, .063, -.093, -.050),
                 (.150, .057, -.087, -.051), (.184, .045, -.079, -.052), (.202, .030, -.072, -.053),
                 (.209, .012, -.067, -.056)], cream, 3.6, carve, n=200, nx=190)
    co = np.empty(len(sole.data.vertices) * 3, np.float32)
    sole.data.vertices.foreach_get("co", co)
    x, _, z = co.reshape(-1, 3).T
    paint_on(sole, [(split(x) - z, "7C2D12"), (.0042 - np.abs(z - split(x) - .0072), "F97316")], "FFF4E2", rough=.5, sheen=0)
    for x0, x1 in ((-.072, -.012), (.040, .160)):  # thin rubber underfoot
        slab([(x0, .020, -.0955, -.091), (x0 + .012, .048, -.0968, -.091), (x1 - .012, .048, -.0968, -.091),
              (x1, .020, -.0940, -.089)], ink, 4.0)
    collar(deep)
    laces(L, cream)


def shoe_foam():
    bone = mat("E9DFCB", .85, bump=.55)
    foam, gum = mat("B4946F", .62), mat("8A6844", .6)
    L = Last([(x, w, zb + .006, zt + (.008 if x < 0 else .004)) for x, w, zb, zt in UPPER], 2.2)
    L.mesh(lambda x, t: ([(both(np.sin((x + .035 * side_t(t)) * 190) - .55, .15 - x), "C9BBA0")], "E9DFCB"),
           rough=.85, bump=.55)

    def carve(v):  # flowing grooves pressed into the sidewall
        for z0, amp, k, phase, depth in ((-.062, .009, 26, 0.6, .010), (-.079, .006, 34, 2.4, .008)):
            d = math.exp(-((v.z - z0 - amp * math.sin(v.x * k + phase)) / .0038) ** 2)
            v = Vector((v.x, v.y - math.copysign(depth * d, v.y) * min(1, abs(v.y) / .02), v.z))
        return v
    slab([(-.096, .014, -.072, -.050), (-.086, .050, -.090, -.040), (-.060, .064, -.095, -.036), (-.005, .058, -.095, -.046),
          (.060, .063, -.095, -.048), (.120, .068, -.095, -.044), (.165, .058, -.090, -.042), (.198, .036, -.076, -.040),
          (.214, .010, -.062, -.046)], foam, 2.8, carve)
    for x in [-.072 + .026 * i for i in range(10)]:  # rounded lugs
        z = table([(a, b) for a, b in SOLE_LINE], x)[0]
        ball((x, 0, z + .006), .006, gum, (1.5, 8.5, 1.0))
    collar(bone, .0125, .030)
    laces(L, mat("A8926F", .8), bow=False)
    tube([(-.078, -.012, .022), (-.098, -.004, .058), (-.086, .006, .062), (-.072, .012, .028)], [.006] * 4,
         cloth("3B2416"), 10, squash=.5)
    both_sides(L, [(.130, -.30), (.150, .25), (.175, .60), (.190, 1.2)], mat("A8926F", .8), .0030)


def shoe_retro(mesh, suede, deep, mid, out, lace, line):
    mesh_m, suede_m = mat(mesh, .9, bump=.45), mat(suede, .95, sheen=.4, bump=.3)
    deep_m, lace_m = mat(deep, .8, bump=.3), mat(lace, .7)
    L = Last(UPPER)

    def panels(x, t):
        v = side_t(t)
        return [
            (-.048 + .09 * (v - .4) ** 2 - x, deep),  # heel counter
            (either(x - .128 - .045 * np.maximum(0, v - .45), both(.30 - v, x - .085)), suede),  # toe mudguard
            (both(v - .62 - .14 * ((x - .046) / .06) ** 2, .90 - v, x + .014, .108 - x), suede),  # eyestay
            (.24 + .24 * np.exp(-((x - .020) / .034) ** 2) - v, deep),
        ], mesh
    L.mesh(panels, rough=.9, bump=.4)
    # layered midsole with a heel wedge, then the rubber under it
    slab([(-.094, .016, -.070, -.046), (-.082, .054, -.082, -.040), (-.050, .060, -.084, -.042), (.010, .055, -.084, -.054),
          (.080, .061, -.084, -.056), (.140, .058, -.084, -.052), (.180, .044, -.078, -.050), (.210, .010, -.064, -.052)],
         mat(mid, .6), 3.6)
    slab([(-.090, .020, -.084, -.074), (-.070, .056, -.095, -.078), (-.020, .052, -.095, -.080), (.060, .061, -.095, -.080),
          (.130, .060, -.095, -.080), (.170, .048, -.087, -.074), (.204, .020, -.072, -.062)], mat(out, .75), 4.0)
    for s in (-1, 1):  # a groove line along the midsole
        pts = [(x, s * (w + .0005), z) for x, w, z in ((-.070, .056, -.060), (-.030, .059, -.064), (.030, .056, -.071),
                                                        (.090, .061, -.070), (.145, .057, -.068))]
        tube(pts, [.0022] * 5, mat(out, .7), 8)
    collar(deep_m, .0095)
    ball((.000, 0, .030), .024, mesh_m, (1.3, 1.15, .45), Matrix.Rotation(-.4, 3, "Y"))  # tongue
    ball((.002, 0, .041), .010, deep_m, (1.5, 1.4, .35), Matrix.Rotation(-.4, 3, "Y"))
    laces(L, lace_m)
    reflect = mat(line, .25, .4, glow=.25)
    both_sides(L, [(.180, .55), (.140, .02), (.108, -.22), (.085, -.45)], reflect)
    both_sides(L, [(-.048, -.20), (-.038, .25), (-.052, .80), (-.072, 1.0)], reflect)
    both_sides(L, [(-.012, 1.05), (.030, .68), (.072, .62), (.104, .72)], lace_m, .0018)


SHOE_KIND = {
    "glide": shoe_glide,
    "foam": shoe_foam,
    "retro_night": lambda: shoe_retro("AEB2B7", "70757C", "3F444B", "E4E3DE", "2B2E33", "EDEDE8", "7FEBDD"),
    "retro_tide": lambda: shoe_retro("F1E6D0", "0F766E", "0B4F4A", "FFF7EA", "C58A5A", "FFF4E2", "E8641C"),
}


def group(fn):
    before = set(bpy.data.objects)
    fn()
    return [o for o in bpy.data.objects if o not in before]


# --------------------------------------------------------------- scene
bpy.ops.wm.read_factory_settings(use_empty=True)
sc = bpy.context.scene
prefs = bpy.context.preferences.addons["cycles"].preferences
prefs.compute_device_type = "ONEAPI"
prefs.get_devices()
for d in prefs.devices:
    d.use = d.type == "ONEAPI" and opt("device", "") in d.name
sc.render.engine = "CYCLES"
sc.cycles.device = "GPU"
sc.cycles.samples = int(opt("samples", "64"))
sc.cycles.seed, sc.cycles.use_animated_seed = 7, False
sc.cycles.use_denoising = True
sc.cycles.denoising_use_gpu = True
sc.render.use_persistent_data = True
sc.render.resolution_x, sc.render.resolution_y = (int(a) for a in opt("res", "900x1080").split("x"))
sc.render.film_transparent = True
sc.render.image_settings.file_format = "PNG"
sc.render.image_settings.color_mode = "RGBA"
sc.view_settings.view_transform = "Standard"
w = bpy.data.worlds.new("w")
sc.world = w
w.use_nodes = True
bg = next(n for n in w.node_tree.nodes if n.type == "BACKGROUND")
bg.inputs["Color"].default_value = lin("FFE9D0")
bg.inputs["Strength"].default_value = 0.45


def aim(o, at):
    o.rotation_euler = (Vector(at) - o.location).to_track_quat("-Z", "Y").to_euler()


def sun(frm, hexc, e, angle):
    light = bpy.data.lights.new("s", "SUN")
    light.energy, light.color, light.angle = e * 0.82, lin(hexc)[:3], math.radians(angle)
    o = bpy.data.objects.new("s", light)
    sc.collection.objects.link(o)
    o.location = Vector(frm) * 5
    aim(o, (0, 0, 0))


sun((0.7, -0.6, 0.8), "FFF1DC", 2.4, 25)
sun((-0.8, 0.5, 0.5), "FF9A45", 3.0, 8)
sun((0.2, -1, 0.1), "DCEBFF", 0.45, 60)
cam = bpy.data.cameras.new("c")
cam.lens = 135
co = bpy.data.objects.new("c", cam)
sc.collection.objects.link(co)
sc.camera = co


def camera(target, dist, yaw, lift=0.07):
    target = Vector(target)
    a = math.radians(yaw)
    co.location = target + Vector((math.sin(a), -math.cos(a), lift)).normalized() * dist
    aim(co, target)


def render(path):
    sc.render.filepath = path
    bpy.ops.render.render(write_still=True)


def clear(keep):
    for o in list(bpy.data.objects):
        if o not in keep:
            me = o.data
            bpy.data.objects.remove(o)
            if isinstance(me, bpy.types.Mesh) and not me.users:
                bpy.data.meshes.remove(me)


def points(o):
    P = np.empty(len(o.data.vertices) * 3, np.float32)
    o.data.vertices.foreach_get("co", P)
    return P.reshape(-1, 3)


def suit_up(name):
    """Clear the last runner and dress the next; returns the meshes that are them."""
    global HEAD, SHOES
    clear(rig)
    PARTS.clear()
    HANG.clear()
    dress(name)
    HEAD = group(lambda: make_head(name, "--treadmill" in argv))
    shoe = group(SHOE_KIND[OUTFIT[name]["shoe"]])
    SHOES = [[(o, points(o)) for o in shoe], []]
    for o in shoe:
        c = o.copy()
        c.data = o.data.copy()
        bpy.context.scene.collection.objects.link(c)
        SHOES[1].append((c, points(o)))
    return [o for o in bpy.data.objects if o.type == "MESH" and o not in rig]


if "--treadmill" in argv:
    sys.dont_write_bytecode = True
    sys.path.insert(0, HERE)
    import treadmill_scene
    treadmill_scene.run(globals())
    sys.exit()

rig = set(bpy.data.objects)
for name in OUTFITS:
    if VIEW == "shoe":
        clear(rig)
        SHOE_KIND[OUTFIT[name]["shoe"]]()
        camera((.055, 0, -.035), 1.62, float(opt("yaw", "24")), 0.20)
        render(f"{OUT}/{name}_shoe.png")
        continue
    camera((0.0, 0, 0.92), float(opt("dist", "7.6")), float(opt("yaw", "28")))
    objs = suit_up(name)
    grey = next(n for n in skin().node_tree.nodes if n.type == "VECT_MATH").inputs[0]
    for gait in GAITS:
        DRAPED = drape(gait)
        for f in ([int(a) for a in FRAMES.split(",")] if FRAMES else range(N[gait])):
            build_body(name, gait, f)
            stem = f"{OUT}/{name}_{gait}_{f:02d}"
            if VIEW == "hat":
                camera(HEAD[0].matrix_world @ CROWN, 1.75, float(opt("yaw", "42")), 0.10)
            if VIEW == "hand":  # the right one
                P = pose(gait, f / N[gait])[0][B["wrist.R"]]
                camera(P[:3, :3] @ J0["finger3-1.R"] + P[:3, 3], 1.1, float(opt("yaw", "28")), 0.07)
            if VIEW != "body":
                stem += "_" + VIEW
            if TONES:
                for tone, hexc in TONES:
                    grey.default_value = lin(hexc)[:3]
                    render(f"{stem}_true_{tone}.png")
                grey.default_value = lin(NEUTRAL)[:3]
                continue
            for layer in ("base", "skin"):
                for o in objs:
                    o.is_holdout = bool(o.get("skin")) == (layer == "base")
                render(f"{stem}_{layer}.png")
            for o in objs:
                o.is_holdout = False
print("done")

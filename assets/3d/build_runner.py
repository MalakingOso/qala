"""The runner on the run map, rendered in Blender.

    blender -b -P assets/3d/build_runner.py -- --out /tmp/qala-runner [--outfits ember,dune] \
        [--gaits run,walk,stand] [--frames 0,3] [--view body|shoe|hat] [--tones deep:4E2E1E,...]

Every frame is built from joint angles (no rig) and rendered as two transparent
layers that add up to the finished picture: `base` with the skin cut out, and
`skin` alone in neutral grey. `pack_runner.py` turns those into sprite sheets and
fits one tint per skin tone, so a new tone costs no renders. `--tones` renders
true-colour frames for that fit. Outfits and shoes are original, with no logos.
"""

import functools
import math
import sys

import bmesh
import bpy
import numpy as np
from mathutils import Matrix, Vector, noise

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
N = {"run": 42, "walk": 66, "stand": 48}  # 60 a second while moving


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
    return mat(NEUTRAL, 0.55)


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


def fuse(objs, voxel=0.006, smooth=6, paint=None, **finish):
    """Melt overlapping parts into one seamless form; `paint(points)` returns (rules, other colour)."""
    bpy.ops.object.select_all(action="DESELECT")
    for o in objs:
        o.select_set(True)
    bpy.context.view_layer.objects.active = objs[0]
    if len(objs) > 1:
        bpy.ops.object.join()
    o = bpy.context.view_layer.objects.active
    first = o.data.materials[0]
    r = o.modifiers.new("r", "REMESH")
    r.mode, r.voxel_size = "VOXEL", voxel
    s = o.modifiers.new("s", "SMOOTH")
    s.factor, s.iterations = 0.6, smooth
    me = bpy.data.meshes.new_from_object(o.evaluated_get(bpy.context.evaluated_depsgraph_get()))
    old = o.data
    o.modifiers.clear()
    o.data = me
    bpy.data.meshes.remove(old)
    me.materials.clear()
    me.materials.append(first)
    me.polygons.foreach_set("use_smooth", np.ones(len(me.polygons), bool))
    if paint:
        points = np.empty(len(me.vertices) * 3, np.float32)
        me.vertices.foreach_get("co", points)
        paint_on(o, *paint(points.reshape(-1, 3)), **finish)
    return o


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


G = {
    "run": dict(thigh=[32, 16, -6, -24, -14, 24, 62, 54], knee=[22, 42, 32, 22, 72, 122, 100, 42],
                foot=[12, 0, 0, -28, -62, -52, -12, 14], arm=[-48, -30, 0, 30, 46, 30, 0, -30],
                elbow=[78, 86, 95, 104, 106, 100, 92, 82], lean=11),
    "walk": dict(thigh=[29, 21, 8, -6, -14, -2, 22, 31], knee=[4, 17, 8, 4, 14, 44, 64, 28],
                 foot=[18, 0, 0, 0, -18, -38, -12, 9], arm=[-22, -16, 0, 16, 26, 16, 0, -16],
                 elbow=[18, 20, 24, 32, 38, 32, 24, 20], lean=4),
}
L_TH, L_SH, ANK, SHOE = 0.45, 0.43, 0.095, 1.14
SOLE_LINE = ((-0.082, -0.090), (-0.05, -0.095), (0.06, -0.095), (0.12, -0.095), (0.17, -0.086), (0.20, -0.070))


def D(a, l):
    a = math.radians(a)
    return Vector((math.sin(a) * l, 0, -math.cos(a) * l))


def foot_matrix(ank, pitch, yaw):
    return (Matrix.Translation(ank) @ Matrix.Rotation(-math.radians(pitch), 4, "Y") @ Matrix.Rotation(yaw, 4, "Z")
            @ Matrix.Translation((0, 0, -ANK)) @ Matrix.Scale(SHOE, 4) @ Matrix.Translation((0, 0, ANK)))


def smooth_loop(values, harmonics):
    """The low-frequency part of one cycle of samples, as a function of phase."""
    spectrum = np.fft.rfft(values) / len(values)
    terms = [(h, spectrum[h] * (1 if h == 0 else 2)) for h in harmonics]
    return lambda ph: float(sum((c * np.exp(2j * math.pi * h * ph)).real for h, c in terms))


def sole_depth(pitch):
    """How far the sole reaches below the ankle with the foot at this pitch."""
    z = np.array([-(foot_matrix(Vector((0, 0, 0)), pitch, 0) @ Vector((x, 0, z))).z for x, z in SOLE_LINE])
    return float(z.max() + 0.004 * math.log(np.exp((z - z.max()) / 0.004).sum()))


@functools.cache
def curves(gait):
    """Hip height, and one foot's place and pitch, over a cycle."""
    g, n = G[gait], 120
    hip_z, foot_x, foot_z, pitch = [], [], [], []
    for i in range(n):
        feet = []
        for ph in (i / n, i / n + .5):
            th, kn, ft = (key(g[k], ph) for k in ("thigh", "knee", "foot"))
            a = D(th, L_TH) + D(th - kn, L_SH)
            feet.append((a.x, a.z, ft))
        z = max(sole_depth(f) - az for _, az, f in feet)
        if gait == "run":
            z += 0.075 * max(0, math.sin(4 * math.pi * (i / n - .27)))
        hip_z.append(z)
        foot_x.append(feet[0][0])
        foot_z.append(feet[0][1] + z)
        pitch.append(feet[0][2])
    bounce = smooth_loop(hip_z, (0, 2))  # one clean rise and fall each step
    return bounce, smooth_loop(foot_x, range(6)), smooth_loop(foot_z, range(7)), smooth_loop(pitch, range(5))


def knee_for(hip, ankle):
    """Two-bone reach: the knee bends forward, and the leg never snaps straight."""
    v = ankle - hip
    d, most = v.length, (L_TH + L_SH) * .997
    if d > .83:
        d = .83 + (most - .83) * math.tanh((d - .83) / (most - .83))
    ankle = hip + v.normalized() * d
    bend = math.degrees(math.acos((L_TH ** 2 + d * d - L_SH ** 2) / (2 * L_TH * d)))
    return hip + D(math.degrees(math.atan2(v.x, -v.z)) + bend, L_TH), ankle


def pose(gait, ph):
    legs = []
    if gait == "stand":
        for side in (-1, 1):
            hip = Vector((0, side * 0.103, 0))
            th, kn = (4, 5) if side < 0 else (-4, 2)
            knee = hip + D(th, L_TH) + Vector((0, side * 0.022, 0))
            ank = knee + D(th - kn, L_SH) + Vector((0, side * 0.02, 0))
            legs.append((side, hip, knee, ank, 0, side * 0.14))
        return legs, -min((foot_matrix(a, f, y) @ Vector((x, 0, z))).z for _, _, _, a, f, y in legs for x, z in SOLE_LINE)
    bounce, fx, fz, fp = curves(gait)
    z = bounce(ph) - (.024 if gait == "run" else .016)  # soft knees, so the leg can reach
    for side, off in ((-1, 0.0), (1, 0.5)):
        hip = Vector((0, side * 0.103, 0))
        pitch = fp(ph + off)
        floor = sole_depth(pitch)
        lift = fz(ph + off) - floor - .014  # the smoothed stance ripple, pressed flat onto the ground
        lift = lift if lift > .05 else .005 * math.log1p(math.exp(lift / .005))
        knee, ank = knee_for(hip, Vector((fx(ph + off), side * 0.103, floor + lift - z)))
        legs.append((side, hip, knee, ank, pitch, 0))
    return legs, z


def bent(A, J, B, t, w=0.18):
    """A point along the two-bone limb A-J-B, t in 0..2, with the joint rounded off."""
    at = lambda u: A.lerp(J, u) if u <= 1 else J.lerp(B, u - 1)
    if 1 - w < t < 1 + w:
        u = (t - (1 - w)) / (2 * w)
        return at(1 - w) * (1 - u) ** 2 + J * 2 * (1 - u) * u + at(1 + w) * u ** 2
    return at(t)


def limb(point, radius, t0, t1, m, ease=0.0, flare=0.0, caps=("round", "round"), squash=1.0, slim_top=False):
    ts = sorted({t0, t1, *[t0 + (t1 - t0) * k / 22 for k in range(23)]})
    rs = [(radius(t) + ease) * (.78 + .22 * min(1, t / .4) if slim_top else 1) + flare * ((t - t0) / (t1 - t0)) ** 2
          for t in ts]
    return tube([point(t) for t in ts], rs, m, caps=caps, squash=squash)


def joint(point, J, r, m):
    """Fills out the corner of a knee or elbow. `r` is the limb's radius there; only a hint stands proud of it."""
    p = point(1.0)
    return ball((J + p) / 2, max(r * .6, r + .0015 - (J - p).length / 2), m)


def front_of(a, b):
    """The forward normal of a bone from a down to b."""
    d = (b - a).normalized()
    return Vector((-d.z, 0, d.x))


def radius_of(rows):
    return lambda t: table(rows, t)[0]


# thigh, knee and calf, then ankle: t runs 0 hip, 1 knee, 2 ankle
LEG_R = radius_of([(0, .094), (.3, .087), (.6, .072), (.86, .057), (1.0, .058), (1.14, .055), (1.34, .064),
                   (1.54, .056), (1.78, .041), (2.0, .039)])
# bicep, elbow, forearm, wrist
ARM_ROWS = [(0, .058), (.35, .055), (.62, .050), (.87, .042), (1.0, .042), (1.22, .046), (1.48, .040), (1.78, .032),
            (2.0, .029)]
ARM_R = radius_of(ARM_ROWS)

# --------------------------------------------------------------- outfits
OUTFIT = {
    "ember": dict(ease=.004, sleeve=.66, tight=.80, flare=0, sock=("FFF4E2", "0F766E"), lens="FFB45A",
                  hat=("FFF4E2", "F6DFC0", "C2410C"), shoe="glide"),
    "dune": dict(ease=.019, sleeve=1.42, tight=.64, flare=.020, sock=("E8DDC7", "B79A76"), lens="C98B55",
                 hat=("8C9A7B", "7D8B6D", "E8DDC7"), shoe="foam"),
    "night": dict(ease=.012, sleeve=1.93, tight=1.86, flare=0, sock=("2A1D17", "2DD4BF"), lens="5FE3D0",
                  hat=("3A2A22", "2F211A", "2DD4BF"), shoe="retro_night"),
    "tide": dict(ease=.010, sleeve=.56, tight=.42, flare=.016, sock=("FFF4E2", "0F766E"), lens="FFB45A",
                 hat=None, shoe="retro_tide"),
}
TORSO = [(-.01, .100, .134, -.008), (.08, .098, .128, -.006), (.17, .093, .120, -.004), (.27, .111, .147, .004),
         (.37, .128, .179, .012), (.45, .114, .188, .006), (.51, .086, .144, 0), (.55, .055, .072, 0)]
REFLECT = lambda: mat("2DD4BF", 0.25, 0.3, glow=0.22)


class Frame:
    """The body's local axes for one moment."""

    def __init__(self, hz, lean):
        self.O = Vector((0, 0, hz))
        a = math.radians(lean)
        self.up, self.fw = Vector((math.sin(a), 0, math.cos(a))), Vector((math.cos(a), 0, -math.sin(a)))

    def spine(self, h, f=0):
        return self.O + self.up * h + self.fw * f

    def local(self, p):
        v = p - self.O
        return v.dot(self.up), v.dot(self.fw), v.y

    def torso(self, h, t, g, ease, breathe=0.0):
        dx, wy, off = table(TORSO, h)
        s = 1 + 0.018 * breathe if .2 < h < .46 else 1
        e = ease * (1 if h < .47 else max(0, (.55 - h) / .08))
        return (self.spine(h, off) + self.fw * math.cos(t) * (dx * s + e + g) + Vector((0, math.sin(t) * (wy * s + e + g), 0)))


def local_arrays(F, P):
    v = P - np.array(F.O, np.float32)
    return v @ np.array(F.up, np.float32), v @ np.array(F.fw, np.float32), v[:, 1]


def jersey_paint(name, F, ease, arms):
    """Which colour each part of the top is."""
    def on_arms(P):
        """Distance to the nearer arm, and how far along it (0 shoulder, 1 elbow, 2 wrist)."""
        dist, along = np.full(len(P), 9.0), np.zeros(len(P))
        for _, S, E, W in arms:
            for first, a, b in ((0, S, E), (1, E, W)):
                a, ab = np.array(a), np.array(b) - np.array(a)
                u = np.clip((P - a) @ ab / (ab @ ab), 0, 1)
                d = np.linalg.norm(P - a - u[:, None] * ab, axis=1)
                nearer = d < dist
                dist, along = np.where(nearer, d, dist), np.where(nearer, first + u, along)
        return dist, along

    def paint(P):
        d, t = on_arms(P)
        h, f, s = local_arrays(F, P)
        rows = np.array(TORSO)
        wy, off = np.interp(h, rows[:, 0], rows[:, 2]), np.interp(h, rows[:, 0], rows[:, 3])
        sleeve = both(np.interp(t, *np.array(ARM_ROWS).T) + ease + .014 - d, np.abs(s) - wy * .86)
        body = -sleeve
        if name == "ember":
            return [(both(sleeve, t - .56), "2A1A10"), (both(sleeve, .22 - t), "F59E4B"), (sleeve, "E8641C"),
                    (h - (.42 - .18 * f), "F59E4B"), (both(np.abs(s) - wy * .80, .40 - h), "9A3412"),
                    (.22 + .55 * (f - off) - h, "B8430F")], "E8641C"
        if name == "dune":
            return [(either(both(body, .088 - h), both(sleeve, t - 1.30), h - .505), "B7A17F")], "CDB89A"
        if name == "night":
            return [(either(both(sleeve, t - 1.82), both(body, .09 - h)), "241813"),
                    (both(body, np.abs(s) - wy * .78, .42 - h), "2A1D17")], "3A2A22"
        return [(either(both(sleeve, t - .50), h - .525), "0B5A54"),
                (either(both(sleeve, t - .37, .45 - t), both(body, h - .352, .384 - h)), "FFF4E2"),
                (both(body, h - .328, .343 - h), "E8641C")], "0F766E"
    return paint


def build_body(name, gait, ph):
    o = OUTFIT[name]
    ease = o["ease"]
    legs, hz = pose(gait, ph)
    breathe = math.sin(2 * math.pi * ph) if gait == "stand" else 0
    lean = G[gait]["lean"] if gait in G else 0
    F = Frame(hz, lean)
    O = F.O

    # arms first: the top needs to know where they are
    arms = []
    for side, off in ((-1, 0.0), (1, 0.5)):
        if gait == "stand":
            sh, el, splay = 3, 14, 0.052
        else:
            g = G[gait]
            sh, el, splay = key(g["arm"], ph + off), key(g["elbow"], ph + off), 0.03
        S = F.spine(0.418 + 0.004 * breathe) + Vector((0, side * (0.177 + ease * .4), 0))
        E = S + D(sh, 0.285) + Vector((0, side * (splay + ease * .6), 0))
        W = E + D(sh + el, 0.250) + Vector((0, side * (-0.02 if gait == "run" else 0.008), 0))
        arms.append((side, S, E, W))

    # the top: torso and sleeves melted together, then painted
    rings = []
    for i in range(29):
        h = .055 + .495 * i / 28
        hem = .008 * min(1, max(0, (.17 - h) / .08))
        rings.append([F.torso(h, 2 * math.pi * k / 56, hem, ease, breathe) for k in range(56)])
    base = cloth({"ember": "E8641C", "dune": "CDB89A", "night": "3A2A22", "tide": "0F766E"}[name])
    top = [loft(rings, base)]
    for side, S, E, W in arms:
        pt = lambda t: bent(S, E, W, t)
        top.append(tube([S.lerp(F.spine(.43), .40), S, pt(.30)], [.051 + ease * .5, .056 + ease * .5, .052 + ease * .5], base))
        top.append(tube([F.spine(.525, -.006) + Vector((0, side * .030, 0)), S + Vector((0, 0, .012))],
                        [.040 + ease * .4, .042 + ease * .4], base))  # the slope from neck to shoulder
        top.append(limb(pt, ARM_R, .22, o["sleeve"], base, ease * .7 + .005, flare=.006 if name in ("tide", "dune") else 0,
                        caps=("round", "flat")))
        if o["sleeve"] > 1.1:
            top.append(joint(pt, E, ARM_R(1) + ease * .7 + .004, base))
    fuse(top, 0.0028, 11, jersey_paint(name, F, ease, arms),
         rough=.9 if name == "dune" else .6 if name == "night" else .78, sheen=.5 if name == "dune" else .25)

    # shorts or tights
    pants = {"ember": "2A1A10", "dune": "8C9A7B", "night": "2A1D17", "tide": "FFF4E2"}[name]
    bottom = [ball(F.spine(0.012), 0.107, cloth(pants), (1.02 + ease * 3, 1.34, 0.95)),
              tube([F.spine(-0.02), F.spine(0.10)], [0.106, 0.095], cloth(pants), squash=1.24, caps=("round", "flat"))]
    for side, hip, knee, ank, ft, yaw in legs:
        h, k, a = hip + O, knee + O, ank + O

        def pt(t, h=h, k=k, a=a):
            p = bent(h, k, a, t)
            if .1 < t < .9:  # quads in front
                p += front_of(h, k) * 0.007 * math.sin(math.pi * (t - .1) / .8)
            if 1.02 < t < 1.82:  # the calf sits behind the shin
                p -= front_of(k, a) * 0.008 * math.sin(math.pi * (t - 1.02) / .8)
            return p
        o_ease = .005 if o["flare"] == 0 else .012
        lag = 0 if gait == "stand" else (key(G[gait]["thigh"], ph + (0 if side < 0 else .5) + .04)
                                          - key(G[gait]["thigh"], ph + (0 if side < 0 else .5) - .04))
        swing = lambda t, pt=pt: pt(t) + Vector((-lag * 0.0011 * o["flare"] / .02 * max(0, t / o["tight"]) ** 2, 0, 0))
        bottom.append(limb(swing, LEG_R, .04, o["tight"], cloth(pants), o_ease, o["flare"], caps=("round", "flat"),
                           slim_top=True))
        # bare leg, from just inside the hem
        if o["tight"] < 1.6:
            fuse([limb(pt, LEG_R, o["tight"] - .16, 2.0, skin()), joint(pt, k, LEG_R(1), skin())],
                 0.0032, 9)
        else:
            bottom.append(joint(pt, k, LEG_R(1) + o_ease, cloth(pants)))
        sock, band = o["sock"]
        limb(pt, LEG_R, 1.74, 1.99, cloth(sock), .0065)
        limb(pt, LEG_R, 1.775, 1.815, cloth(band), .0078, caps=("flat", "flat"))
        if name in ("ember", "tide"):
            hem = o["tight"]
            limb(swing, LEG_R, hem - .045, hem + .006, cloth("E8641C" if name == "ember" else "0F766E"),
                 o_ease + .0022 + o["flare"] * .92, caps=("flat", "flat"))
        if name == "night":  # reflective piping down the outside of each leg
            ts = [.1 + 1.6 * i / 24 for i in range(25)]
            tube([pt(t) + Vector((0, side * (LEG_R(t) + o_ease + .0015), 0)) for t in ts], [.0042] * 25, REFLECT(), 10)

    def pants_paint(P):
        h, f, s = local_arrays(F, P)
        rules = [(h - .078, {"ember": "1B0E05", "dune": "7D8B6D", "night": "1B0E05", "tide": "0F766E"}[name])]
        if name == "ember":
            rules.append((both(-.10 - h, np.abs(s) - .15), "3B2416"))
        return rules, pants
    fuse(bottom, 0.0028, 11, pants_paint)

    # trim on the top
    front = lambda h0, h1, g=.004: [F.torso(h0 + (h1 - h0) * i / 8, 0, g, ease, breathe) for i in range(9)]
    seam = lambda pts, m, r=.0038: tube(pts, [r] * len(pts), m, 10)
    if name == "ember":
        seam(front(.06, .50), mat("FFF4E2", .4))
        tube([F.spine(.515), F.spine(.562)], [.072, .062], cloth("9A3412"), caps=("flat", "flat"))
    elif name == "dune":
        seam(front(.30, .535), mat("5B4A38", .5))
        ball(F.torso(.33, 0, .008, ease), .008, mat("5B4A38", .4), (1, 1, 2.2))
        tube([F.spine(.505), F.spine(.585)], [.074, .068], cloth("B7A17F", .9), caps=("flat", "flat"))
        for s in (-1, 1):  # front pocket seam
            seam([F.torso(h, s * t, .003, ease) for h, t in ((.07, 1.15), (.12, .75), (.17, .50), (.19, .2))],
                 cloth("A8926F"), .0035)
    elif name == "night":
        seam(front(.05, .53), REFLECT())
        tube([F.spine(.505), F.spine(.585)], [.073, .064], cloth("241813"), caps=("flat", "flat"))
        for s in (-1, 1):
            seam([F.torso(h, s * t, .004, ease) for h, t in ((.50, .55), (.45, .95), (.37, 1.2), (.30, 1.3))], REFLECT())
        for side, S, E, W in arms:
            ts = [.25 + 1.55 * i / 20 for i in range(21)]
            seam([bent(S, E, W, t) + Vector((0, side * (ARM_R(t) + ease + .0075), 0)) for t in ts], REFLECT(), .0036)
    else:
        tube([F.spine(.522), F.spine(.548)], [.070, .064], cloth("0B5A54"), caps=("flat", "flat"))

    # bare arms, wrists and hands
    for side, S, E, W in arms:
        pt = lambda t: bent(S, E, W, t)
        d = (W - E).normalized()
        if o["sleeve"] < 1.85:
            fuse([limb(pt, ARM_R, max(.2, o["sleeve"] - .2), 2.0, skin()), joint(pt, E, ARM_R(1), skin())], 0.0032, 7)
        place_hand(side, W, d)
        if side < 0:
            tube([pt(1.80), pt(1.90)], [ARM_R(1.85) + .006] * 2, mat("1B0E05", .45), caps=("flat", "flat"))
            ball(pt(1.85) + Vector((0, side * (ARM_R(1.85) + .006), 0)), .017, mat("FFB45A", .15, .8, 1), (1, .5, 1))

    # neck and the rigid parts
    head = F.spine(.678, .016)
    fuse([tube([F.spine(.50), F.spine(.60, .006), head + Vector((0, 0, -.04))], [.062, .054, .052], skin())], 0.0032, 6)
    M = Matrix.Translation(head) @ Matrix.Rotation(math.radians(lean * .35), 4, "Y")
    for p in HEAD:
        p.matrix_world = M
    for (side, hip, knee, ank, ft, yaw), shoe in zip(legs, SHOES):
        M = foot_matrix(ank + O, ft, yaw)
        for p in shoe:
            p.matrix_world = M


# --------------------------------------------------------------- hands
HANDS = {}


def make_hand(side):
    """Loosely closed, wrist at the origin, pointing along +x with the thumb up."""
    n = -side
    parts = [tube([(-.004, 0, 0), (.028, 0, .001), (.050, 0, .001)], [.022, .027, .025], skin(), squash=.62)]
    for z, r, reach in ((.019, .0114, .082), (.004, .0118, .086), (-.011, .0112, .082), (-.024, .0102, .074)):
        parts.append(tube([(.046, 0, z), (reach, n * .004, z), (reach - .004, n * .022, z), (reach - .024, n * .024, z)],
                          [r, r, r * .95, r * .85], skin(), 14))
    parts.append(tube([(.016, n * .006, .020), (.042, n * .014, .034), (.064, n * .026, .026)],
                      [.015, .012, .0095], skin(), 14))
    return fuse(parts, 0.0026, 5)


def place_hand(side, wrist, d):
    ref = Vector((1, 0, 1)).normalized()
    u = (ref - d * ref.dot(d)).normalized()
    y = u.cross(d)
    M = Matrix((d, y, u)).transposed().to_4x4()
    M.translation = wrist
    HANDS[side].matrix_world = M @ Matrix.Scale(1.16, 4)


# --------------------------------------------------------------- head, hair, hats
def shell(radii, rim, mats, pick=None, keep=None, noise_amp=0.0, thick=.004, top=math.pi / 2, bump=None, grain=11):
    """A head-hugging surface from elevation rim(theta) up to `top`."""
    nt, nph = 160, 44
    bm = bmesh.new()
    grid = []
    for i in range(nph + 1):
        row = []
        for j in range(nt):
            th = 2 * math.pi * j / nt
            lo = rim(th)
            hi = top(th) if callable(top) else top
            ph = lo + (hi - lo) * i / nph
            u = Vector((math.cos(ph) * math.cos(th), math.cos(ph) * math.sin(th), math.sin(ph)))
            p = Vector((u.x * radii[0], u.y * radii[1], u.z * radii[2]))
            # the noise fades out at the edge, so a hairline never dips into the scalp
            k = 1 + (noise_amp * min(1, i / 7) * noise.noise(u * grain) if noise_amp else 0) + (bump(th, ph) if bump else 0)
            row.append((bm.verts.new(p * k), th, ph))
        grid.append(row)
    for a, b in zip(grid, grid[1:]):
        for j in range(nt):
            q = (a[j], a[(j + 1) % nt], b[(j + 1) % nt], b[j])
            th = 2 * math.pi * (j + .5) / nt
            ph = (a[j][2] + b[j][2]) / 2
            if keep and not keep(th, ph):
                continue
            try:
                f = bm.faces.new([v[0] for v in q])
            except ValueError:
                continue
            if pick:
                f.material_index = pick(Vector((math.cos(ph) * math.cos(th), math.cos(ph) * math.sin(th), math.sin(ph))))
    bmesh.ops.remove_doubles(bm, verts=bm.verts, dist=1e-4)
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    o = link(bm, mats if isinstance(mats, list) else [mats])
    s = o.modifiers.new("t", "SOLIDIFY")
    s.thickness, s.offset = thick, 1
    return o


def on_head(th, ph, radii):
    return Vector((math.cos(ph) * math.cos(th) * radii[0], math.cos(ph) * math.sin(th) * radii[1], math.sin(ph) * radii[2]))


def cap(colors):
    """Low-profile five-panel running cap with a curved brim and a back strap."""
    main, side, accent = colors
    R = (.117, .111, .127)

    def rim(th):
        c = math.cos(th)
        return .27 + .15 * c if c >= 0 else .27 + .36 * c ** 3

    def opening(th, ph):
        x = (th - math.pi) / .55
        return abs(x) >= 1 or ph > rim(th) + .30 * math.sqrt(1 - x * x)

    crown = lambda th, ph: (.050 * max(0, math.cos(th)) ** 2 * max(0, math.sin((ph - rim(th)) * 2.6))
                            - .055 * max(0, math.sin(ph)) ** 6)
    shell(R, rim, [cloth(main, .8), cloth(side, .85)], keep=opening, bump=crown,
          pick=lambda u: 0 if abs(u.y) < .50 or (u.x > .72 and u.z < .55) else 1)
    seam = cloth(accent)
    for s in (-1, 1):  # the two seams that frame the top panel
        pts = []
        for i in range(30):
            a = .50 + 2.05 * i / 29  # front to back over the crown
            u = Vector((math.cos(a) * math.sqrt(1 - .25), s * .50, math.sin(a) * math.sqrt(1 - .25)))
            th, ph = math.atan2(u.y, u.x), math.asin(u.z)
            if ph > rim(th) + .05:
                pts.append(on_head(th, ph, R) * (1.028 + crown(th, ph)))
        tube(pts, [.0014] * len(pts), seam, 8)
        for i in range(3):  # eyelets
            ball(on_head(s * (1.35 + .2 * i), .62, R) * 1.035, .0025, mat("1B0E05", .4))
        a = s * 2.15
        phs = [rim(a) + (.94 - rim(a)) * i / 10 for i in range(11)]  # up to where it meets the top panel
        pts = [on_head(a, ph, R) * (1.026 + crown(a, ph)) for ph in phs]
        tube(pts, [.0013] * 11, seam, 8)
    pts = [on_head(t, rim(math.pi) + .10, R) * 1.02 for t in (math.pi - .62 + 1.24 * i / 14 for i in range(15))]
    tube(pts, [.0075] * 15, cloth(accent, .6), 10, squash=.5)
    around = [math.pi + .58 + (2 * math.pi - 1.16) * i / 64 for i in range(65)]
    tube([on_head(t, rim(t) + .012, R) * 1.03 for t in around], [.0034] * 65, cloth(side), 8)
    brim = []
    edge = []
    for k in range(33):
        s = -1 + 2 * k / 32
        t = s * .92
        inner = on_head(t, rim(t) + .01, R) * 1.02
        L = .084 * max(0, 1 - abs(s) ** 2.2) ** .75 + .001
        outer = inner + Vector((L, math.sin(t) * L * .25, -.014 * L / .085 - .010 * s * s))
        dz = Vector((0, 0, .0070 * (1 - abs(s) ** 3) + .0004))
        brim.append([inner + dz, outer + dz * .7, outer, inner])
        edge.append(outer + dz * .35)
    o = loft(brim, [cloth(main, .7), cloth(accent, .7)], pick=lambda i, j: 1 if j >= 1 else 0)
    b = o.modifiers.new("b", "BEVEL")
    b.width, b.segments = .002, 2
    tube(edge, [.0036] * len(edge), cloth(accent), 8)


def hair(headband):
    R = (.108, .102, .121)
    col = mat("2B1A12", .66, bump=.35)
    edge = [(0, .55), (1.0, .45), (1.3, .25), (1.6, .24), (1.95, -.06), (2.4, -.28), (math.pi, -.34)]
    rim = lambda th: table(edge, abs(math.atan2(math.sin(th), math.cos(th))))[0]
    full = lambda ph: min(1, max(0, (ph - .70) / .45))  # volume only well above any band
    shell(R, rim, col, noise_amp=.028, thick=.004, grain=24, top=math.pi / 2 if headband else .60,
          bump=(lambda th, ph: .085 * full(ph) * (1 + .3 * math.cos(th))) if headband else None)
    if headband:
        band = lambda th: (.19 + .20 * math.cos(th)) if math.cos(th) >= 0 else .19 + .22 * math.cos(th) ** 3
        shell((.116, .110, .129), band, cloth("FFF4E2", .85), top=lambda th: band(th) + .26, thick=.004)
        shell((.1175, .1115, .1305), lambda th: band(th) + .095, cloth("0F766E"), top=lambda th: band(th) + .155,
              thick=.003)


def glasses(lens):
    """A shield lens with a thin brow line and slim arms, all kept under the cap rim and headband."""
    R, span = (.106, .100), 1.18
    top = lambda u: .037 - .014 * u * u

    def at(u, z, grow):
        r = math.sqrt(max(.2, 1 - (z / .119) ** 2))
        return Vector((math.cos(u * span) * (R[0] * r + grow), math.sin(u * span) * (R[1] * r + grow), z))
    us = [-1 + 2 * k / 56 for k in range(57)]
    rings = []
    for u in us:
        bot = -.022 + .022 * u ** 4 + .019 * math.exp(-(u / .15) ** 2)
        rings.append([at(u, z, g) for z, g in ((bot, .015), ((bot + top(u)) / 2, .019), (top(u), .015),
                                               (top(u), .007), (bot, .007))])
    loft(rings, mat(lens, .08, .9, 1.0))
    ink = mat("1B0E05", .35)
    tube([at(u, top(u), .0165) for u in us], [.0023] * len(us), ink, 10)
    for s in (-1, 1):  # from the lens corner, over the ear, hooking down behind it
        tube([at(s, .019, .0165), (.018, s * .111, .019), (-.008, s * .1115, .019), (-.024, s * .110, .013),
              (-.034, s * .105, -.001)], [.0027, .0025, .0024, .0024, .0023], ink, 10)


def make_head(name):
    o = OUTFIT[name]
    parts = [ball((0, 0, 0), .108, skin(), (.98, .92, 1.10)),
             ball((.028, 0, -.052), .068, skin(), (1.0, .95, .85)),
             tube([(.092, 0, .002), (.112, 0, -.022), (.115, 0, -.029)], [.0085, .0100, .0095], skin(), 16)]
    for s in (-1, 1):
        ear = [(-.012 + math.cos(a) * .016, s * .101, -.004 + math.sin(a) * .026)
               for a in (2 * math.pi * i / 20 for i in range(21))]
        parts += [tube(ear, [.0065] * 21, skin(), 12), ball((-.010, s * .097, -.004), .017, skin(), (.8, .35, 1.3))]
    fuse(parts, 0.003, 4)
    glasses(o["lens"])
    hair(o["hat"] is None)
    if o["hat"]:
        cap(o["hat"])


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


rig = set(bpy.data.objects)
for name in OUTFITS:
    clear(rig)
    if VIEW == "shoe":
        SHOE_KIND[OUTFIT[name]["shoe"]]()
        camera((.055, 0, -.035), 1.62, float(opt("yaw", "24")), 0.20)
        render(f"{OUT}/{name}_shoe.png")
        continue
    if VIEW == "hat":
        make_head(name)
        next(n for n in skin().node_tree.nodes if n.type == "BSDF_PRINCIPLED").inputs["Base Color"].default_value = lin("8C93AD")
        camera((.02, 0, .025), 1.75, float(opt("yaw", "42")), 0.16)
        render(f"{OUT}/{name}_hat.png")
        continue
    camera((0.02, 0, 0.90), 7.6, float(opt("yaw", "28")))
    HEAD = group(lambda: make_head(name))
    shoe = group(SHOE_KIND[OUTFIT[name]["shoe"]])
    other = []
    for o in shoe:
        c = o.copy()
        sc.collection.objects.link(c)
        other.append(c)
    SHOES = [shoe, other]
    HANDS.update({s: make_hand(s) for s in (-1, 1)})
    static = set(bpy.data.objects)
    for gait in GAITS:
        for f in ([int(a) for a in FRAMES.split(",")] if FRAMES else range(N[gait])):
            clear(static)
            build_body(name, gait, f / N[gait])
            stem = f"{OUT}/{name}_{gait}_{f:02d}"
            objs = [o for o in bpy.data.objects if o.type == "MESH"]
            if TONES:
                b = next(n for n in skin().node_tree.nodes if n.type == "BSDF_PRINCIPLED")
                for tone, hexc in TONES:
                    b.inputs["Base Color"].default_value = lin(hexc)
                    render(f"{stem}_true_{tone}.png")
                b.inputs["Base Color"].default_value = lin(NEUTRAL)
                continue
            for layer in ("base", "skin"):
                for o in objs:
                    o.is_holdout = bool(o.get("skin")) == (layer == "base")
                render(f"{stem}_{layer}.png")
            for o in objs:
                o.is_holdout = False
print("done")

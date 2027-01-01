"""Qala lifting gear: the barbell, the EZ curl bar, the trap bar and a pair of dumbbells.

    blender -b -P assets/3d/build_bars.py -- --out /tmp/qala-bars [--only barbell,ezbar,trapbar,dumbbells,bar_back,sleeve,ez_back,...]
                                             [--samples 256] [--size 1400]

Each bar is modelled once (1 Blender unit = 1 inch) and rendered two ways:

    barbell, ezbar, dumbbells...   the whole thing in a dark product studio, for a lift's picture; pack_gear.py takes these
    bar_back, ez_back, trap_back   what stands behind the collar, from the plates' own camera (build_sprites.py), so the app can load
    sleeve, trap_sleeve            plates onto it; `pack_sprites.py OUT/parts ... --merge=bar_,sleeve,ez_,trap_` takes these. The EZ bar
                                   uses the barbell's sleeve

Shapes and proportions follow the owner's photos (2026-12-31) and the makers' published sizes. The makers' names are left off: the
Q or QALA stands in their place. Every bar comes in two finishes: black, for a light ground, and `NAME_silver`, for a dark one, where
black would sink; the app picks by the ground (`onDark` in the design module). The knurling, the weld beads and the moulded labels are geometry, so they catch the light.
"""

import json
import math
import os
import sys

import bmesh
import bpy
import numpy as np
import openvdb
from bpy_extras.object_utils import world_to_camera_view
from mathutils import Matrix, Vector

args = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []


def arg(name, default):
    return args[args.index(name) + 1] if name in args else default


OUT = arg("--out", "/tmp/qala-bars")
ONLY = set(arg("--only", "").split(",")) - {""}
SAMPLES, SIZE = int(arg("--samples", 256)), int(arg("--size", 1400))
FONT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "Montserrat-ExtraBold.ttf")
os.makedirs(os.path.join(OUT, "parts"), exist_ok=True)

bpy.ops.wm.read_factory_settings(use_empty=True)
sc = bpy.context.scene
sc.unit_settings.system = "NONE"
sc.render.engine = "CYCLES"
sc.cycles.device = "CPU"
if "--gpu" in args:                                                     # an Intel card by name, B60 or B570: for a long set like the dumbbell rack
    prefs = bpy.context.preferences.addons["cycles"].preferences
    prefs.compute_device_type = "ONEAPI"
    prefs.get_devices()
    for d in prefs.devices:
        d.use = d.type == "ONEAPI" and arg("--gpu", "") in d.name
    sc.cycles.device = "GPU"
sc.cycles.samples = SAMPLES
sc.cycles.use_denoising = True
sc.render.film_transparent = True
sc.render.image_settings.file_format = "PNG"
sc.render.image_settings.color_mode = "RGBA"
sc.render.resolution_percentage = 100
sc.world = bpy.data.worlds.new("Studio")


# ---------------------------------------------------------------------------
# materials
def lin(c):
    return [(v / 12.92) if v <= 0.04045 else ((v + 0.055) / 1.055) ** 2.4 for v in c]


class Nodes:
    """A Principled material and short ways to wire textures into it."""

    def __init__(self, name, base, rough, metallic=0.0):
        self.mat = bpy.data.materials.new(name)
        if not self.mat.node_tree:
            self.mat.use_nodes = True
        self.nt = self.mat.node_tree
        self.b = next(n for n in self.nt.nodes if n.type == "BSDF_PRINCIPLED")
        self.set("Base Color", (*lin(base), 1))
        self.set("Roughness", rough)
        self.set("Metallic", metallic)
        self.at = self.node("ShaderNodeTexCoord").outputs["Object"]
        self.normal = None

    def node(self, kind, **props):
        n = self.nt.nodes.new(kind)
        for k, v in props.items():
            setattr(n, k, v)
        return n

    def put(self, socket, v):
        if isinstance(v, bpy.types.NodeSocket):
            self.nt.links.new(v, socket)
        else:
            socket.default_value = v

    def set(self, name, v):
        self.put(self.b.inputs[name], v)

    def math(self, op, *ins):
        n = self.node("ShaderNodeMath", operation=op)
        for i, v in enumerate(ins):
            self.put(n.inputs[i], v)
        return n.outputs[0]

    def noise(self, scale, detail=3.0, at=None):
        n = self.node("ShaderNodeTexNoise")
        self.put(n.inputs["Scale"], scale)
        self.put(n.inputs["Detail"], detail)
        self.put(n.inputs["Vector"], at or self.at)
        return n.outputs[0]

    def cells(self, scale):
        n = self.node("ShaderNodeTexVoronoi", feature="SMOOTH_F1")
        self.put(n.inputs["Scale"], scale)
        self.put(n.inputs["Vector"], self.at)
        return n.outputs["Distance"]

    def spread(self, v, lo, hi, a=0.3, b=0.7):
        """`v` between a and b carried to lo and hi."""
        n = self.node("ShaderNodeMapRange")
        for i, x in enumerate((v, a, b, lo, hi)):
            self.put(n.inputs[i], x)
        return n.outputs[0]

    def bump(self, height, strength, distance):
        n = self.node("ShaderNodeBump")
        self.put(n.inputs["Strength"], strength)
        self.put(n.inputs["Distance"], distance)
        self.put(n.inputs["Height"], height)
        if self.normal:
            self.put(n.inputs["Normal"], self.normal)
        self.normal = n.outputs["Normal"]
        self.set("Normal", self.normal)

    def edges(self, radius, lo=0.02, hi=0.22):
        """1 along an outer or inner edge, 0 on a flat."""
        bev = self.node("ShaderNodeBevel", samples=8)
        self.put(bev.inputs["Radius"], radius)
        dot = self.node("ShaderNodeVectorMath", operation="DOT_PRODUCT")
        self.put(dot.inputs[0], bev.outputs[0])
        self.put(dot.inputs[1], self.node("ShaderNodeNewGeometry").outputs["Normal"])
        return self.spread(self.math("SUBTRACT", 1.0, dot.outputs["Value"]), 0.0, 1.0, lo, hi)

    def blend(self, t, a, b):
        """The base colour from sRGB a to b by t."""
        n = self.node("ShaderNodeMix", data_type="RGBA")
        self.put(n.inputs[0], t)
        n.inputs[6].default_value, n.inputs[7].default_value = (*lin(a), 1), (*lin(b), 1)
        self.set("Base Color", n.outputs[2])


def powder(name, base, rough=0.40, worn=0.55):
    """Black powder coat: a fine orange peel, a sheen that breaks up, and edges rubbed a little lighter."""
    m = Nodes(name, base, rough)
    m.set("Roughness", m.spread(m.noise(1.3, 5), rough - 0.07, rough + 0.10))
    m.set("Specular IOR Level", 0.62)
    m.bump(m.noise(17, 5), 0.30, 0.03)
    rub = m.math("MULTIPLY", m.edges(0.10), m.spread(m.noise(2.6, 6), 0.25, 1.0))
    m.blend(m.math("MULTIPLY", rub, worn), base, (0.47, 0.48, 0.50))
    return m.mat


def coated(name, silver, rough, worn=0.0, knurled=False):
    """What a bar's frame or shaft is finished in: black powder coat, or satin chrome for a dark ground, darker where it
    is knurled, as the points send every light back at the camera."""
    if not silver:
        return powder(name, (0.066, 0.067, 0.073), rough, worn)
    m = Nodes(name, (0.56, 0.58, 0.62) if knurled else (0.79, 0.81, 0.85), 0.24, 1.0)
    m.set("Roughness", m.spread(m.noise(1.3, 5), 0.20, 0.28))
    m.bump(m.noise(22, 4), 0.10, 0.012)
    return m.mat


def machined(name, base, rough, aniso=0.6, lines=0.10):
    """Metal off a lathe: hairlines round the part's own Z, and faint smudges in the polish."""
    m = Nodes(name, base, rough, 1.0)
    tangent = m.node("ShaderNodeTangent", direction_type="RADIAL", axis="Z")
    m.set("Anisotropic", aniso)
    m.set("Tangent", tangent.outputs[0])
    xyz = m.node("ShaderNodeSeparateXYZ")
    m.put(xyz.inputs[0], m.at)
    radius = m.math("SQRT", m.math("ADD", m.math("POWER", xyz.outputs[0], 2.0), m.math("POWER", xyz.outputs[1], 2.0)))
    ring = m.node("ShaderNodeCombineXYZ")
    m.put(ring.inputs[0], radius)
    m.put(ring.inputs[1], xyz.outputs[2])
    m.set("Roughness", m.math("ADD", m.spread(m.noise(1.1, 4), rough - 0.03, rough + 0.05), m.spread(m.noise(26, 2, ring.outputs[0]), -0.03, 0.05)))
    m.bump(m.noise(34, 2, ring.outputs[0]), lines, 0.012)
    return m.mat


def rubber(name, base):
    """Moulded rubber: a tight leather pebble, duller in the hollows."""
    m = Nodes(name, base, 0.5)
    pebble = m.math("ADD", m.cells(15), m.math("MULTIPLY", m.noise(30, 3), 0.5))
    m.set("Roughness", m.spread(m.noise(0.9, 5), 0.40, 0.56))
    m.set("Specular IOR Level", 0.55)
    m.bump(pebble, 0.34, 0.026)
    m.blend(m.math("MULTIPLY", m.edges(0.16, 0.01, 0.16), 0.35), base, (0.24, 0.24, 0.25))
    return m.mat


def plain(name, base, rough, metallic=0.0):
    return Nodes(name, base, rough, metallic).mat


# ---------------------------------------------------------------------------
# geometry
def root(name):
    e = bpy.data.objects.new(name, None)
    sc.collection.objects.link(e)
    return e


def link(ob, mat, parent, at=None):
    sc.collection.objects.link(ob)
    if mat:
        ob.data.materials.append(mat)
    ob.parent, ob.matrix_parent_inverse = parent, Matrix.Identity(4)
    if at is not None:
        ob.matrix_basis = at
    return ob


def mesh(name, verts, faces, mat, parent, at=None, angle=38):
    me = bpy.data.meshes.new(name)
    me.from_pydata(np.asarray(verts).tolist(), [], faces.tolist() if isinstance(faces, np.ndarray) else faces)
    me.update()
    ob = link(bpy.data.objects.new(name, me), mat, parent, at)
    if angle is None:
        me.shade_smooth()
    else:
        bpy.context.view_layer.objects.active = ob
        ob.select_set(True)
        bpy.ops.object.shade_smooth_by_angle(angle=math.radians(angle))
        ob.select_set(False)
    return ob


def fillet(pts, r, n=10):
    """Round the corners of a 2D polyline, by one radius or one each; a corner with short sides takes what fits."""
    pts = [Vector(p) for p in pts]
    rs = r if isinstance(r, (list, tuple)) else [r] * (len(pts) - 2)
    out = [pts[0]]
    for p0, p1, p2, want in zip(pts, pts[1:], pts[2:], rs):
        v1, v2 = (p0 - p1), (p2 - p1)
        l1, l2 = v1.length, v2.length
        v1.normalize()
        v2.normalize()
        ang = v1.angle(v2)
        if want <= 0 or ang > math.pi - 1e-3:
            out.append(p1)
            continue
        d = min(want / math.tan(ang / 2), l1 * 0.49, l2 * 0.49)
        rad = d * math.tan(ang / 2)
        c = p1 + (v1 + v2).normalized() * (rad / math.sin(ang / 2))
        a, b = p1 + v1 * d - c, p1 + v2 * d - c
        a0 = math.atan2(a.y, a.x)
        da = (math.atan2(b.y, b.x) - a0 + math.pi) % math.tau - math.pi
        out += [Vector((c.x + rad * math.cos(a0 + da * k / n), c.y + rad * math.sin(a0 + da * k / n))) for k in range(n + 1)]
    return out + [pts[-1]]


def ring_faces(rows, around, closed=False):
    i, j = np.meshgrid(np.arange(rows if closed else rows - 1), np.arange(around), indexing="ij")
    k, l = (i + 1) % rows, (j + 1) % around
    return np.stack([i * around + j, i * around + l, k * around + l, k * around + j], -1).reshape(-1, 4)


def lathe(name, prof, mat, parent, at=None, soft=0.03, around=224):
    """Spin a (radius, z) profile round local Z, its corners softened so every edge takes a highlight."""
    p = np.array([tuple(v) for v in fillet(prof, soft, 4)])
    a = np.arange(around) * math.tau / around
    v = np.stack([p[:, 0, None] * np.cos(a), p[:, 0, None] * np.sin(a), np.broadcast_to(p[:, 1, None], (len(p), around))], -1).reshape(-1, 3)
    f = ring_faces(len(p), around)
    ob = mesh(name, v, f, mat, parent, at)
    me = ob.data
    bm = bmesh.new()
    bm.from_mesh(me)
    bmesh.ops.remove_doubles(bm, verts=bm.verts, dist=1e-5)
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    bm.to_mesh(me)
    bm.free()
    return ob


def knurl(around, pitch, depth, lo, hi, fade=0.25):
    """Diamond pyramids between lo and hi along the bar: `around` of them round it, one every `pitch`."""
    def f(a, s):
        def saw(x):
            return 2 * np.abs(x - np.floor(x + 0.5))
        turn, run = a * around / math.tau, s / pitch
        on = np.clip((s - lo) / fade, 0, 1) * np.clip((hi - s) / fade, 0, 1)
        return depth * (np.minimum(saw(turn + run), saw(turn - run)) * 1.5 - 0.5) * np.minimum(on * 4, 1)
    return f


def sweep(name, pts, r, mat, parent, at=None, around=72, step=0.06, disp=None, caps=True):
    """A round bar along a 3D path. r is a radius or a function of the length along it; disp(angle, length) adds to it."""
    p = np.array([tuple(v) for v in pts], float)
    run = np.concatenate([[0], np.cumsum(np.linalg.norm(np.diff(p, axis=0), axis=1))])
    keep = np.concatenate([[True], np.diff(run) > 1e-7])
    p, run = p[keep], run[keep]
    s = np.linspace(0, run[-1], max(2, int(run[-1] / step)))
    c = np.stack([np.interp(s, run, p[:, i]) for i in range(3)], -1)
    t = np.gradient(c, s, axis=0)
    t /= np.linalg.norm(t, axis=1)[:, None]
    n = np.zeros_like(t)
    n[0] = np.cross(t[0], [0, 1, 0] if abs(t[0][1]) < 0.9 else [1, 0, 0])
    n[0] /= np.linalg.norm(n[0])
    for i in range(1, len(t)):                                          # carry the frame along without letting it twist
        n[i] = n[i - 1] - t[i] * (n[i - 1] @ t[i])
        n[i] /= np.linalg.norm(n[i])
    b = np.cross(t, n)
    a = np.arange(around) * math.tau / around
    rad = np.broadcast_to((r(s) if callable(r) else np.full(len(s), r))[:, None], (len(s), around)).copy()
    if disp:
        rad += disp(a[None, :], s[:, None])
    v = c[:, None] + rad[..., None] * (np.cos(a)[None, :, None] * n[:, None] + np.sin(a)[None, :, None] * b[:, None])
    f = ring_faces(len(s), around)[:, ::-1].tolist()
    if caps:
        f += [list(range(around)), list(range((len(s) - 1) * around, len(s) * around))[::-1]]
    return mesh(name, v.reshape(-1, 3), f, mat, parent, at, None if disp else 38)


def box(name, size, at, mat, parent, bevel=0.2, seg=4):
    """A rounded box placed by a matrix or a point."""
    x, y, z = (v / 2 for v in size)
    v = [(i * x, j * y, k * z) for i in (-1, 1) for j in (-1, 1) for k in (-1, 1)]
    ob = mesh(name, v, [(0, 1, 3, 2), (4, 6, 7, 5), (0, 4, 5, 1), (2, 3, 7, 6), (0, 2, 6, 4), (1, 5, 7, 3)], mat, parent,
              at if isinstance(at, Matrix) else Matrix.Translation(at))
    m = ob.modifiers.new("Bevel", "BEVEL")
    m.width, m.segments = bevel, seg
    return ob


def plate(name, outline, z0, z1, mat, parent, at=None, bevel=0.06):
    """A flat piece from an (x, y) outline."""
    n = len(outline)
    v = [(x, y, z) for z in (z0, z1) for x, y in outline]
    f = [list(range(n))[::-1], list(range(n, 2 * n))] + [(i, (i + 1) % n, n + (i + 1) % n, n + i) for i in range(n)]
    ob = mesh(name, v, f, mat, parent, at)
    m = ob.modifiers.new("Bevel", "BEVEL")
    m.width, m.segments = bevel, 3
    return ob


def weld(path, r, mat, parent, at=None, seed=1):
    """A weld bead: overlapping dimples laid along a path."""
    p = np.array([tuple(v) for v in path], float)
    run = np.concatenate([[0], np.cumsum(np.linalg.norm(np.diff(p, axis=0), axis=1))])
    s = np.arange(0, run[-1], r * 0.8)
    c = np.stack([np.interp(s, run, p[:, i]) for i in range(3)], -1)
    rng = np.random.default_rng(seed)
    th, ph = np.meshgrid(np.linspace(0, math.pi, 9), np.arange(14) * math.tau / 14, indexing="ij")
    ball = np.stack([np.sin(th) * np.cos(ph), np.sin(th) * np.sin(ph), np.cos(th)], -1).reshape(-1, 3)
    size = r * rng.uniform(0.88, 1.12, len(c))
    v = (c + rng.normal(0, r * 0.05, c.shape))[:, None] + ball[None] * size[:, None, None]
    f = ring_faces(9, 14)
    faces = (f[None] + np.arange(len(c))[:, None, None] * len(ball)).reshape(-1, 4)
    return mesh("Weld", v.reshape(-1, 3), faces, mat, parent, at, None)


def glyph(body, size, at, mat, parent, extrude=0.03, bevel=0.012):
    """Raised lettering centred on a matrix: x along the line, z out of the surface."""
    cu = bpy.data.curves.new("Glyph", "FONT")
    cu.body, cu.size, cu.extrude, cu.bevel_depth, cu.bevel_resolution = body, size, extrude, bevel, 3
    cu.font = bpy.data.fonts.load(FONT, check_existing=True)
    cu.align_x = "CENTER"
    ob = link(bpy.data.objects.new("Glyph", cu), mat, parent)
    bpy.context.view_layer.update()
    ys = [c[1] for c in ob.bound_box]
    ob.matrix_basis = at @ Matrix.Translation((0, -(max(ys) + min(ys)) / 2, 0))
    return ob


def solid(name, fn, lo, hi, res, mat, parent, at=None):
    """Mesh the zero surface of a distance function."""
    X, Y, Z = np.meshgrid(*(np.arange(a, b + res, res) for a, b in zip(lo, hi)), indexing="ij", sparse=True)
    grid = openvdb.FloatGrid(99.0)
    grid.copyFromArray(np.broadcast_to(fn(X, Y, Z), np.broadcast_shapes(X.shape, Y.shape, Z.shape)).astype(np.float32))
    pts, quads = grid.convertToQuads()
    pts = pts * res + np.array(lo)
    a, b, c = (pts[quads[:, i]] for i in range(3))
    if np.einsum("ij,ij->", a - pts.mean(0), np.cross(b - a, c - a)) < 0:
        quads = quads[:, ::-1]
    return mesh(name, pts, quads, mat, parent, at, None)


def frame(x, y, z, at=(0, 0, 0)):
    """The matrix whose axes are these three directions."""
    m = Matrix((x, y, z)).transposed().to_4x4()
    m.translation = Vector(at)
    return m


Q_WHITE = (0.99, 0.98, 0.95)
END = {1: frame((0, 1, 0), (0, 0, 1), (1, 0, 0)), -1: frame((0, -1, 0), (0, 0, 1), (-1, 0, 0))}      # local Z out along the bar's end; y stays up


# ---------------------------------------------------------------------------
# the barbell along X: 51.5 inches of knurled shaft between the collars and 16.25 of sleeve on each end
BAR_HALF, BAR_SLEEVE = 25.75, 16.25


def bright():
    """The sleeve's chrome, the collar's coarser turning and the bronze of the bushing, which the barbell and the EZ bar share."""
    return (machined("Sleeve", (0.84, 0.87, 0.92), 0.13, 0.45), machined("Flange", (0.80, 0.83, 0.88), 0.24, 0.75, 0.22),
            machined("Bushing", (0.80, 0.56, 0.27), 0.22, 0.5))


def build_sleeve(fr, at, L, chrome):
    """A sleeve from its collar's face out to a snap ring round a black cap with the Q."""
    lathe("Sleeve", [(0.985, -0.1), (0.985, L - 0.12), (0.90, L), (0.845, L), (0.845, L - 0.16)], chrome, fr, at, 0.02)
    lathe("SnapRing", [(0.85, L - 0.15), (0.85, L - 0.07), (0.775, L - 0.07), (0.775, L - 0.15)], plain("SnapRing", (0.35, 0.36, 0.38), 0.3, 1.0), fr, at, 0.012)
    lathe("Cap", [(0.80, L - 0.14), (0.78, L - 0.11), (0.0, L - 0.11)], plain("Cap", (0.06, 0.06, 0.065), 0.32), fr, at, 0.01)
    glyph("Q", 1.42, at @ Matrix.Translation((0, 0, L - 0.105)), plain("CapInk", Q_WHITE, 0.45), fr, 0.006, 0.003)


def build_barbell(silver, sleeves=True):
    """The whole bar, or without its sleeves for the plate drawing."""
    fr = root("barbell")
    chrome, face, bronze = bright()
    steel = coated("Shaft", silver, 0.30, knurled=True)
    H = BAR_HALF
    # out from the middle: the centre knurl, a smooth stretch, then the grip with the powerlifting and weightlifting ring marks cut in it
    grip = [(-24.7, -18.12), (-17.88, -16.12), (-15.88, -8.2), (-2.4, 2.4), (8.2, 15.88), (16.12, 17.88), (18.12, 24.7)]
    cuts = [knurl(44, 0.085, 0.022, lo + H + 0.3, hi + H + 0.3, 0.12) for lo, hi in grip]
    sweep("Shaft", [(-H - 0.3, 0, 0), (H + 0.3, 0, 0)], 0.56, steel, fr, around=352, step=0.0142, disp=lambda a, s: sum(f(a, s) for f in cuts))
    for sx in (1, -1):
        at = Matrix.Translation((sx * H, 0, 0)) @ END[sx]
        lathe("Bushing", [(0.575, -1.30), (0.575, -1.42), (0.80, -1.42), (0.86, -1.34), (0.86, -1.1)], bronze, fr, at)
        lathe("Flange", [(0.86, -1.1), (0.86, -1.24), (0.96, -1.30), (1.40, -1.30), (1.54, -1.18), (1.54, -0.74), (1.46, -0.66), (1.46, -0.58), (1.54, -0.50),
                         (1.54, -0.12), (1.42, 0.0), (1.12, 0.0), (1.06, -0.05), (0.98, -0.05)], face, fr, at, 0.035)
        if sleeves:
            build_sleeve(fr, at, BAR_SLEEVE, chrome)
    return fr


# ---------------------------------------------------------------------------
# the EZ curl bar along X, its bends in the X-Z plane, the near end at +X
EZ_HALF, EZ_SLEEVE = 14.6, 7.4                                          # middle to the collar's outer face, sleeve past it


def build_ezbar(silver, half=None):
    """The whole bar, or with `half` only what is on the +X side of that x, for the plate drawing."""
    fr = root("ezbar")
    steel = coated("Shaft", silver, 0.30, knurled=True)
    chrome, face, bronze = bright()
    p = 1.6
    zig = [(-EZ_HALF - 0.4, 0), (-EZ_HALF + 0.9, 0.1), (-9.9, p), (-5.0, -p), (0, p), (5.0, -p), (9.9, p), (EZ_HALF - 0.9, 0.1), (EZ_HALF + 0.4, 0)]
    line = [(x, 0, z) for x, z in fillet(zig, [1.6] + [1.75] * 5 + [1.6], 16)]
    if half is not None:
        line = [q for q in line if q[0] > half]
    length = sum((Vector(a) - Vector(b)).length for a, b in zip(line, line[1:]))
    sweep("Shaft", line, 0.66, steel, fr, around=360, step=0.014, disp=knurl(34, 0.125, 0.026, 1.9 if half is None else -9, length - 1.9))
    for sx in (1,) if half is not None else (1, -1):
        at = Matrix.Translation((sx * EZ_HALF, 0, 0)) @ END[sx]
        lathe("Bushing", [(0.68, -1.02), (0.68, -1.17), (0.90, -1.17), (0.94, -1.10), (0.94, -0.9)], bronze, fr, at)
        lathe("Flange", [(0.94, -0.9), (0.94, -1.06), (1.02, -1.10), (1.62, -1.10), (1.78, -0.96), (1.78, -0.16), (1.64, 0.0), (1.12, 0.0), (1.06, -0.05), (0.98, -0.05)],
              face, fr, at, 0.05)
        if half is None:
            build_sleeve(fr, at, EZ_SLEEVE, chrome)
    return fr


# ---------------------------------------------------------------------------
# the trap bar along X, the lifter facing -Y: a hexagon of 1.5 inch square tube with a rail front and back, the sleeves let into
# its two points behind a drilled cross plate, gussets welded over the corners, and a raised and a flat pair of handles
TRAP_RING, TRAP_END = 28.4, 44.25                                       # the stop ring's outer face, the sleeve's end


def build_trapbar(silver, near_only=False):
    fr = root("trapbar")
    coat = coated("Coat", silver, 0.33, 0.55)
    pipe = coated("Pipe", silver, 0.30, 0.35)
    grip = coated("Grip", silver, 0.36, knurled=True)
    dark, ink = plain("Hole", (0.02, 0.02, 0.02), 0.8), plain("Decal", Q_WHITE, 0.5)
    CX, CY, AX = 8.0, 13.5, 22.6                                        # a corner of the hexagon, and its point on the axis
    HX = 12.5                                                           # handles 25 inches apart
    T, H = 1.5, 1.75                                                    # tube, across and deep
    z_top = H / 2
    for sy in (-1, 1):
        box("Rail", (2 * CX + 0.4, T, H), (0, sy * CY, 0), coat, fr)
    if not near_only:
        face = frame((1, 0, 0), (0, 0, 1), (0, -1, 0), (0, -CY - T / 2 - 0.004, 0))
        glyph("QALA", 1.52, face, ink, fr, 0.004, 0.002)
    for sx in (1, -1):
        for sy in (-1, 1):
            a, b = Vector((sx * CX, sy * CY, 0)), Vector((sx * AX, 0, 0))
            u = (b - a).normalized()
            n = Vector((-u.y, u.x, 0))
            n = n if n.y * sy > 0 else -n                               # out of the hexagon
            run = (b - a).length - 0.7
            box("Diagonal", (run, T, H), frame(u, Vector((0, 0, 1)).cross(u), (0, 0, 1), a + u * run / 2), coat, fr)
            # the gusset lies over the corner, top and bottom, welded round its edge
            back = Vector((-sx, 0, 0))
            up = Vector((0, sy, 0))
            corner = a + up * 0.62 + (n - up) * 0.25
            poly = [a + back * 3.3 + up * 0.55, corner, a + u * 3.3 + n * 0.55, a + u * 3.0 - n * 0.80, a + (u + back) * 0.55 - (n + up) * 0.72, a + back * 3.0 - up * 0.80]
            pts = [(q.x, q.y) for q in poly]
            for s in (1, -1):
                plate("Gusset", pts if sx * sy > 0 else pts[::-1], min(s * z_top, s * (z_top + 0.22)), max(s * z_top, s * (z_top + 0.22)), coat, fr)
            weld([(x, y, z_top + 0.05) for x, y in pts + pts[:1]], 0.13, coat, fr, seed=sx * 3 + sy + 9)
            weld([a + back * 0.1 + up * 0.76 + Vector((0, 0, z)) for z in (-0.8, 0.8)], 0.14, coat, fr)
            # where the tube meets the pipe
            foot = b - u * 1.75
            weld([foot + n * 0.5 + Vector((0, 0, z_top)), foot - n * 0.7 + u * 1.0 + Vector((0, 0, z_top * 0.95))], 0.15, coat, fr, seed=5)
        # handles between the diagonals, the raised one a hoop and the flat one straight, both knurled where the hand goes
        y = CY * (AX - HX) / (AX - CX)
        hoop = fillet([(-y, 0.5), (-y, 7.6), (y, 7.6), (y, 0.5)], 2.9, 24)
        length = sum((q - p).length for p, q in zip(hoop, hoop[1:]))
        for name, line, size in (("Hoop", [(sx * HX, q.x, q.y) for q in hoop], length), ("Flat", [(sx * HX, -y, 0), (sx * HX, y, 0)], 2 * y)):
            sweep(name, line, 0.67, grip, fr, around=300, step=0.022, disp=knurl(26, 0.17, 0.030, size / 2 - 4.2, size / 2 + 4.2, 0.1))
        for sy in (-1, 1):
            weld([(sx * HX + 0.72 * math.cos(k * math.tau / 24), sy * y + 0.72 * math.sin(k * math.tau / 24), z_top + 0.03) for k in range(25)], 0.13, coat, fr, seed=7)
        # the cross plate, drilled, with the pipe let into it
        X = 17.6
        w = CY * (AX - X) / (AX - CX) - 0.2
        half = [(-w, -0.72), (-1.7, -0.72), (-1.2, -1.15), (1.2, -1.15), (1.7, -0.72), (w, -0.72), (w, 0.72), (1.7, 0.72), (1.2, 1.15), (-1.2, 1.15), (-1.7, 0.72), (-w, 0.72)]
        plate("Cross", half, -0.13, 0.13, coat, fr, Matrix.Translation((sx * X, 0, 0)) @ END[1])
        for sy in (-1, 1):
            for s in (-1, 1):
                lathe("Hole", [(0.0, 0.135), (0.22, 0.135)], dark, fr, Matrix.Translation((sx * X, sy * (w - 1.6), 0)) @ END[s], 0, 32)
        end = Matrix.Translation((0, 0, 0)) @ END[sx]
        stop = TRAP_RING + 0.2 if near_only else TRAP_END
        lathe("Pipe", [(0.0, X), (0.975, X), (0.975, stop - 0.14), (0.86, stop), (0.0, stop)], pipe, fr, end, 0.05)
        lathe("Ring", [(0.96, TRAP_RING - 0.42), (1.50, TRAP_RING - 0.42), (1.50, TRAP_RING), (0.96, TRAP_RING)], pipe, fr, end, 0.07)
        weld([end @ Vector((1.02 * math.cos(k * math.tau / 40), 1.02 * math.sin(k * math.tau / 40), TRAP_RING - 0.46)) for k in range(41)], 0.10, coat, fr, seed=11)
        weld([end @ Vector((1.0 * math.cos(k * math.tau / 40), 1.0 * math.sin(k * math.tau / 40), X + 0.18)) for k in range(41)], 0.12, coat, fr, seed=12)
    return fr


def build_trap_sleeve(silver):
    """The sleeve on its own, its collar face at the origin's x, long enough to cut tiles and an end from."""
    fr = root("trap_sleeve")
    pipe = coated("Pipe", silver, 0.30, 0.35)
    lathe("Pipe", [(0.985, 0), (0.985, 16.25 - 0.14), (0.87, 16.25), (0.0, 16.25)], pipe, fr, END[1], 0.05)
    return fr


# ---------------------------------------------------------------------------
# a pair of dumbbells: one stood on end, one lying behind it
def heft(weight):
    """How a dumbbell of `weight` lb differs from the 45 the shapes below are drawn for: its heads grow with the cube root of the
    weight, as solid iron does, its handle hardly at all."""
    by = weight / 45
    k, q = by ** (1 / 3), by ** 0.07
    return k, q, by ** 0.12, 3.9 * k, 4.7 * q, 2.66 * k                 # ..., head length, handle between the heads, half across the flats


def dumbbell(marks, fr, at, weight):
    """One dumbbell along local Z, a flat of its hex toward -Y; marks are the (lower, upper) heads' labels, "" for a blank one."""
    k, q, thick, LONG, GRIP, FLAT = heft(weight)
    skin = rubber("Rubber", (0.10, 0.10, 0.105))
    label, ink = plain("Label", (0.055, 0.057, 0.065), 0.24), plain("Ink", Q_WHITE, 0.42)
    rule = plain("Rule", (0.75, 0.75, 0.74), 0.3, 1.0)
    chrome = machined("Chrome", (0.88, 0.89, 0.91), 0.10, 0.4)
    grip = machined("GripSteel", (0.74, 0.75, 0.77), 0.20, 0.0, 0.0)
    band = plain("Band", (0.05, 0.05, 0.053), 0.30)
    W, H = 1.12 * k, 0.90 * k                                           # the label's half sides

    for up, mark in zip((-1, 1), marks):
        mid = up * (GRIP + LONG) / 2

        def head(x, y, z):
            w = z - mid
            soft = 0.70 * k
            r_in = FLAT - 0.10 * k * (w / (LONG / 2)) ** 2 - soft           # each side a little proud in the middle
            c, side = math.cos(math.pi / 6), r_in / math.cos(math.pi / 6)
            ax, ay = np.abs(x), np.abs(y)
            hexa = np.maximum(ay, ax * c + ay / 2) - r_in                # inside the hexagon (a flat toward -Y): how far to the nearest side
            t = np.clip((ax - side / 2) / 2 + (r_in - ay) * c, 0, side)      # outside it: the nearest point, so the corners come out round
            slope = np.hypot(ax - side / 2 - t / 2, ay - r_in + t * c)
            d2 = np.where(hexa > 0, np.where(ax <= side / 2, ay - r_in, slope), hexa) - soft
            e = 0.58 * k
            a, b = d2 + e, np.abs(w) - LONG / 2 + e
            d = np.minimum(np.maximum(a, b), 0) + np.hypot(np.maximum(a, 0), np.maximum(b, 0)) - e
            d = d + 0.030 * np.exp(-((w - up * (LONG / 2 - 0.80 * k)) / 0.028) ** 2)          # the mould's parting line
            qx, qz = np.abs(x) - W + 0.12 * k, np.abs(w) - H + 0.12 * k
            rr = np.minimum(np.maximum(qx, qz), 0) + np.hypot(np.maximum(qx, 0), np.maximum(qz, 0)) - 0.12 * k
            front = y < 0
            d = d - np.where(front, 0.045 * np.exp(-((rr - 0.07) / 0.055) ** 2), 0)      # a raised lip round the label
            cut = np.maximum(rr, y + FLAT - 0.10)                       # and the label sunk inside it
            return np.maximum(d, np.where(front, -cut, -9.0))

        solid("Head", head, (-3.3 * k, -2.95 * k, mid - 2.15 * k), (3.3 * k, 2.95 * k, mid + 2.15 * k), 0.026 * k, skin, fr, at)
        box("Label", (2 * W - 0.01, 0.04, 2 * H - 0.01), at @ Matrix.Translation((0, -FLAT + 0.10, mid)), label, fr, 0.01, 2)
        face = at @ frame((1, 0, 0), (0, 0, 1), (0, -1, 0), (0, -FLAT + 0.085, mid))
        if mark:                                                        # its top points at the handle, as on the real ones
            glyph(mark, {1: 1.75, 2: 1.5, 3: 1.12}[max(len(mark), 1 + mark.isdigit())] * k, face @ Matrix.Translation((0, 0.09 * k, 0)) @ Matrix.Rotation(math.pi if up > 0 else 0.0, 4, "Z"), ink, fr, 0.045, 0.016)
        box("Rule", (2.0 * k, 0.05, 0.05 * k), at @ Matrix.Translation((0, -FLAT + 0.065, mid - 0.76 * k)), rule, fr, 0.012, 2)

    h = GRIP / 2
    for name, mat, z1, z0, r1, r0 in (("Neck", band, -0.12, 0.34, 0.78, 0.74), ("Flare", chrome, 0.34, 0.80, 0.735, 0.62),
                                      ("BandA", band, 0.80, 1.02, 0.65, 0.65), ("Ring", chrome, 1.02, 1.32, 0.63, 0.645),
                                      ("BandB", band, 1.32, 1.54, 0.675, 0.68)):
        z1, z0, r1, r0 = h - z1 * q, h - z0 * q, r1 * thick, r0 * thick
        for s in (-1, 1):
            lathe(name, [(r1 - 0.10, s * z1), (r1, s * z1), (r0, s * z0), (r0 - 0.10, s * z0)], mat, fr, at, 0.035, 160)
    g = h - 1.52 * q
    sweep("Grip", [(0, 0, -g), (0, 0, g)], lambda s: thick * (0.665 + 0.075 * np.sin(math.pi * s / (2 * g))), grip, fr, at, 336, 0.013, knurl(30, 0.135, 0.034, 0.06, 2 * g - 0.06, 0.05))


def build_dumbbells(weight, mark):
    """A pair of `weight` lb with `mark` on the near head: one on end, and one lying on a flat behind it, its axis from back left to
    front right and its labelled side up and toward the viewer."""
    fr = root("dumbbells")
    k, _, _, long, handle, flat = heft(weight)
    turn = math.radians(-33)
    along, clear = 0.173 * (2 * long + handle), 2.41 * flat             # how far the lying one's middle is past the other, and behind it
    dumbbell((mark, "Q"), fr, Matrix.Translation((0, 0, long + handle / 2)) @ Matrix.Rotation(math.radians(-4), 4, "Z"), weight)
    lie = Matrix.Rotation(turn, 4, "Z") @ Matrix.Rotation(math.radians(90), 4, "Y") @ Matrix.Rotation(math.radians(-30), 4, "Z")
    x, y = along * math.cos(turn) - clear * math.sin(turn), along * math.sin(turn) + clear * math.cos(turn)
    dumbbell(("", "Q"), fr, Matrix.Translation((x, y, flat)) @ lie, weight)
    fr.location = (-x / 2, -y / 3, 0)
    return fr


# ---------------------------------------------------------------------------
# light
def world(low, high):
    """An even sky from `low` underfoot to `high` overhead."""
    sc.world.use_nodes = True
    nt = sc.world.node_tree
    nt.nodes.clear()
    tc, sp, mr, em, out = (nt.nodes.new(k) for k in ("ShaderNodeTexCoord", "ShaderNodeSeparateXYZ", "ShaderNodeMapRange", "ShaderNodeBackground", "ShaderNodeOutputWorld"))
    nt.links.new(tc.outputs["Generated"], sp.inputs[0])
    nt.links.new(sp.outputs[2], mr.inputs[0])
    for i, v in enumerate((-1.0, 1.0, low, high)):
        mr.inputs[i + 1].default_value = v
    nt.links.new(mr.outputs[0], em.inputs["Strength"])
    em.inputs["Color"].default_value = (0.92, 0.95, 1.0, 1)
    nt.links.new(em.outputs[0], out.inputs[0])


COOL = (0.86, 0.93, 1.0)


def softbox(loc, size, power, tint=(1, 1, 1), along=0):
    """A glowing panel, bright in the middle and falling off to its edges, which is what a polished part reflects. It faces the
    middle, or for a long one the bar square on; `along` is the axis the bar lies on (0 for X, 1 for Y)."""
    target = [0, 0, 0]
    if size[0] > 60:
        target[along] = loc[along]
    w, h = size[0] / 2, size[1] / 2
    me = bpy.data.meshes.new("Softbox")
    me.from_pydata([(-w, -h, 0), (w, -h, 0), (w, h, 0), (-w, h, 0)], [], [(0, 1, 2, 3)])
    for loop, uv in zip(me.uv_layers.new().data, ((0, 0), (1, 0), (1, 1), (0, 1))):
        loop.uv = uv
    m = bpy.data.materials.new("Softbox")
    m.use_nodes = True
    nt = m.node_tree
    nt.nodes.clear()
    new = nt.nodes.new
    uv, sp, em, out, geo = new("ShaderNodeUVMap"), new("ShaderNodeSeparateXYZ"), new("ShaderNodeEmission"), new("ShaderNodeOutputMaterial"), new("ShaderNodeNewGeometry")
    nt.links.new(uv.outputs[0], sp.inputs[0])

    def calc(op, a, b=None):
        n = new("ShaderNodeMath")
        n.operation = op
        for i, v in enumerate((a, b)):
            if isinstance(v, bpy.types.NodeSocket):
                nt.links.new(v, n.inputs[i])
            elif v is not None:
                n.inputs[i].default_value = v
        return n.outputs[0]

    def fall(v):
        edge = calc("MULTIPLY", calc("MULTIPLY", v, calc("SUBTRACT", 1.0, v)), 4.0)
        return calc("POWER", edge, 0.55)

    glow = calc("MULTIPLY", calc("MULTIPLY", fall(sp.outputs[0]), fall(sp.outputs[1])), power)
    nt.links.new(calc("MULTIPLY", glow, calc("SUBTRACT", 1.0, geo.outputs["Backfacing"])), em.inputs["Strength"])
    em.inputs["Color"].default_value = (*tint, 1)
    nt.links.new(em.outputs[0], out.inputs[0])
    me.materials.append(m)
    ob = bpy.data.objects.new("Softbox", me)
    sc.collection.objects.link(ob)
    ob.location = loc
    ob.rotation_euler = (Vector(target) - Vector(loc)).to_track_quat("Z", "Y").to_euler()
    ob.visible_camera = False
    ob["light"] = True
    return ob


def clear():
    for ob in list(bpy.data.objects):
        bpy.data.objects.remove(ob, do_unlink=True)
    bpy.ops.outliner.orphans_purge(do_recursive=True)


# ---------------------------------------------------------------------------
# the pictures
meta, parts = {}, {}


def wanted(name):
    return not ONLY or name in ONLY


def hero(name, fr, az, el, dist, scale, boxes, exposure=0.0, across=None):
    """One object in the dark studio, its camera `dist` away and fitted round it, or with `across` at that many inches to SIZE px, so
    a set of pictures keeps one scale. `boxes` are the softboxes, in units of `scale`."""
    world(0.02, 0.16)
    for loc, size, power, *tint in boxes:
        softbox(tuple(v * scale for v in loc), (size[0] * scale, size[1] * scale), power, *tint)
    a, e = math.radians(az), math.radians(el)
    cd = bpy.data.cameras.new("Hero")
    cam = bpy.data.objects.new("Hero", cd)
    sc.collection.objects.link(cam)
    cam.location = Vector((-math.sin(a) * math.cos(e), -math.cos(a) * math.cos(e), math.sin(e))) * dist
    cam.rotation_euler = (-cam.location).to_track_quat("-Z", "Y").to_euler()
    sc.camera = cam
    bpy.context.view_layer.update()
    dg, inv = bpy.context.evaluated_depsgraph_get(), cam.matrix_world.inverted()
    pts = []
    for ob in fr.children:
        if ob.type == "MESH":
            co = np.empty(len(ob.data.vertices) * 3, np.float32)
            ob.data.vertices.foreach_get("co", co)
            m = np.array(inv @ ob.matrix_world)
            p = np.c_[co.reshape(-1, 3), np.ones(len(co) // 3)] @ m.T
            pts.append(np.stack([p[:, 0] / -p[:, 2], p[:, 1] / -p[:, 2]], -1))
    p = np.concatenate(pts)
    lo, hi = p.min(0), p.max(0)
    w, h = (hi - lo) * 1.03
    ext = max(w, h)
    px = SIZE * dist / across if across else SIZE / ext
    cd.lens = cd.sensor_width / ext
    cd.shift_x, cd.shift_y = (lo + hi) / 2 / ext
    sc.render.resolution_x, sc.render.resolution_y = max(8, round(px * w)), max(8, round(px * h))
    sc.view_settings.view_transform = "AgX"
    for look in ("AgX - Medium High Contrast", "Medium High Contrast"):
        try:
            sc.view_settings.look = look
            break
        except TypeError:
            pass
    sc.view_settings.exposure = exposure
    sc.render.filepath = os.path.join(OUT, name + ".png")
    bpy.ops.render.render(write_still=True)
    meta[name] = {"file": name + ".png", "size": SIZE}
    print("rendered", name)
    clear()


# the plates' camera (build_sprites.py): 24 px to the inch, square on to nothing, 52 degrees round from the plate's face and 12 up
PX_PER_IN, AZ, EL = 24, math.radians(52), math.radians(12)


def part(name, fr, origin, size, at, k=1.0):
    """A piece of a bar as the plate drawing sees it: the axis point `origin` (x along the bar) lands on pixel `at` of a `size` image.
    `k` dims the lights."""
    fr.matrix_basis = Matrix.Rotation(math.radians(-90), 4, "Z") @ Matrix.Translation((-origin, 0, 0))        # +X out toward the viewer
    world(0.04, 0.26)
    # long panels that lie along the bar and run on past its far end, which is what the camera sees mirrored in it
    for loc, dims, power, *tint in (((-32, 26, 26), (150, 9), 12.0), ((-38, 26, 1), (150, 5), 6.0), ((12, 26, 36), (150, 12), 16.0),
                                    ((10, 26, -34), (150, 8), 4.0, COOL), ((-26, -34, 22), (26, 20), 7.0)):
        softbox(loc, dims, power * k, *tint, along=1)
    cd = bpy.data.cameras.new("Part")
    cd.type, cd.ortho_scale = "ORTHO", max(size) / PX_PER_IN
    cd.clip_end = 400
    cam = bpy.data.objects.new("Part", cd)
    sc.collection.objects.link(cam)
    cam.location = Vector((-math.sin(AZ) * math.cos(EL), -math.cos(AZ) * math.cos(EL), math.sin(EL))) * 120
    cam.rotation_euler = (-cam.location).to_track_quat("-Z", "Y").to_euler()
    cd.shift_x, cd.shift_y = (size[0] / 2 - at[0]) / max(size), (at[1] - size[1] / 2) / max(size)
    sc.camera = cam
    sc.render.resolution_x, sc.render.resolution_y = size
    sc.view_settings.view_transform, sc.view_settings.look, sc.view_settings.exposure = "Standard", "None", 0.0
    bpy.context.view_layer.update()
    sc.render.filepath = os.path.join(OUT, "parts", name + ".png")
    bpy.ops.render.render(write_still=True)
    o, u = (world_to_camera_view(sc, cam, Vector(v)) for v in ((0, 0, 0), (0, -1, 0)))
    parts[name] = {"file": name + ".png", "size": size[0], "ox": o.x * size[0], "oy": (1 - o.y) * size[1],
                   "axis": [(u.x - o.x) * size[0], (o.y - u.y) * size[1]]}
    print("rendered", name)
    clear()


for silver, fin in ((False, ""), (True, "_silver")):
    k = 0.6 if silver else 1.0
    # a polished bar mirrors what lies past its far end, so the long panels run on that way
    if wanted("barbell" + fin):
        hero("barbell" + fin, build_barbell(silver), -74, 17, 66, 1.0, (
            ((-16, -26, 26), (30, 14), 6.0), ((-60, 6, 30), (180, 10), 11.0), ((-60, -30, 14), (180, 9), 6.0),
            ((-60, 32, 12), (180, 9), 14.0, COOL), ((60, 16, 12), (9, 24), 9.0, COOL)), 0.35)
    if wanted("ezbar" + fin):
        fr = build_ezbar(silver)
        fr.rotation_euler = (math.radians(-14), 0, 0)
        hero("ezbar" + fin, fr, -62, 27, 56, 1.0, (
            ((-16, -26, 26), (30, 14), 6.0), ((-40, 6, 30), (130, 10), 11.0), ((-40, -30, 14), (130, 9), 6.0),
            ((-40, 32, 12), (130, 9), 14.0, COOL), ((34, 16, 12), (9, 24), 9.0, COOL)), 0.35)
    if wanted("trapbar" + fin):
        hero("trapbar" + fin, build_trapbar(silver), -38, 25, 92, 2.0, (
            ((-16, -30, 26), (40, 20), 16.0 * k), ((-20, 6, 34), (110, 14), 18.0 * k), ((30, -26, 10), (10, 30), 14.0 * k),
            ((-20, 34, 12), (110, 10), 24.0 * k, COOL), ((44, 14, 12), (9, 30), 18.0 * k, COOL), ((-44, 0, 12), (9, 30), 16.0 * k, COOL)), 0.6)
    if wanted("bar_back" + fin):
        part("bar_back" + fin, build_barbell(silver, False), BAR_HALF, (1100, 480), (1040, 300), k)
    if wanted("ez_back" + fin):
        part("ez_back" + fin, build_ezbar(silver, -EZ_HALF - 0.4), EZ_HALF, (760, 420), (660, 300), k)
    if wanted("trap_back" + fin):
        part("trap_back" + fin, build_trapbar(silver, True), TRAP_RING, (1300, 640), (1200, 420), k)
    if wanted("trap_sleeve" + fin):
        part("trap_sleeve" + fin, build_trap_sleeve(silver), 0.0, (480, 480), (60, 200), k)
if wanted("sleeve"):
    fr = root("sleeve")
    build_sleeve(fr, END[1], BAR_SLEEVE, bright()[0])
    part("sleeve", fr, 0.0, (480, 480), (60, 200))
# the rack, all to one scale: a pair of each weight with its number on it, six with only the Q for the weights between, and the
# picture of dumbbells in general
for name, weight, mark in [("dumbbells", 45, "Q")] + [(f"dumbbells_{n}", n, str(n)) for n in range(5, 151, 5)] + [(f"dumbbells_q{n}", n, "Q") for n in (10, 25, 45, 70, 100, 140)]:
    if wanted(name):
        hero(name, build_dumbbells(weight, mark), 0, 9, 60, 0.9, (
            ((-20, -30, 16), (22, 22), 12.0), ((4, -4, 34), (34, 20), 10.0), ((28, -22, 8), (8, 28), 9.0),
            ((-26, 18, 14), (10, 34), 9.0, COOL), ((26, 22, 16), (10, 34), 10.0, COOL)), 0.45, None if name == "dumbbells" else 24)

for folder, index in ((OUT, meta), (os.path.join(OUT, "parts"), {"px_per_in": PX_PER_IN, "sprites": parts})):
    with open(os.path.join(folder, "meta_raw.json"), "w") as f:
        json.dump(index, f, indent=1)
print("done", len(meta) + len(parts), "renders")

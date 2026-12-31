"""Qala equipment renders: the foam roller, the Theragun, the bike, the rower and the treadmill.

Run headless:

    blender -b -P assets/3d/build_gear.py -- --out /tmp/qala-gear [--only roller,theragun,bike,rower,treadmill] [--samples 96] [--size 768]

Each object is built from scratch in code (1 Blender unit = 1 inch), from product
photos the owner picked, and rendered once from a three-quarter view into a
transparent PNG with its own camera fitted to its bounding box.
`pack_gear.py` trims and shrinks them into `apps/web/public/gear/`.

These are looks-like models: the shape, proportions, colours and the features
that make each one read as itself (the roller's pillowed ribs and lime tube, the
Theragun's triangle body and blue disc, the bike's drive cover and big screen, the
rower's long rail and round fan, the treadmill's V-shaped maple and bronze
stands). Brand names and logos are left off, as the QALA plates did with the bar
maker's.

The studio is the plates' (bright sky, hard horizon, dark floor), copied rather
than shared so that touching this file can never change a plate render.
"""

import json
import math
import os
import sys

import bmesh
import bpy
import numpy as np
import openvdb
from mathutils import Euler, Matrix, Vector

args = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
OUT = args[args.index("--out") + 1] if "--out" in args else "/tmp/qala-gear"
ONLY = set(args[args.index("--only") + 1].split(",")) if "--only" in args else None
SAMPLES = int(args[args.index("--samples") + 1]) if "--samples" in args else 96
SIZE = int(args[args.index("--size") + 1]) if "--size" in args else 768
os.makedirs(OUT, exist_ok=True)


def lin(c):
    return [(v / 12.92) if v <= 0.04045 else ((v + 0.055) / 1.055) ** 2.4 for v in c]


# ---------------------------------------------------------------------------
# scene
bpy.ops.wm.read_factory_settings(use_empty=True)
sc = bpy.context.scene
sc.unit_settings.system = "NONE"
sc.render.engine = "CYCLES"
sc.cycles.device = "CPU"
sc.cycles.samples = SAMPLES
sc.cycles.use_denoising = True
sc.render.film_transparent = True
sc.render.image_settings.file_format = "PNG"
sc.render.image_settings.color_mode = "RGBA"
sc.render.resolution_x = sc.render.resolution_y = SIZE
sc.render.resolution_percentage = 100
sc.view_settings.view_transform = "Standard"

w = bpy.data.worlds.new("Studio")
sc.world = w
w.use_nodes = True
nt = w.node_tree
nt.nodes.clear()
N = nt.nodes.new
tc, sp, mp, cr = N("ShaderNodeTexCoord"), N("ShaderNodeSeparateXYZ"), N("ShaderNodeMapRange"), N("ShaderNodeValToRGB")
bg, out = N("ShaderNodeBackground"), N("ShaderNodeOutputWorld")
nt.links.new(tc.outputs["Object"], sp.inputs["Vector"])
nt.links.new(sp.outputs["Z"], mp.inputs["Value"])
mp.inputs["From Min"].default_value, mp.inputs["From Max"].default_value = -1.0, 1.0
nt.links.new(mp.outputs["Result"], cr.inputs["Fac"])
els = cr.color_ramp.elements
els[0].position, els[0].color = 0.20, (0.10, 0.10, 0.12, 1)
els[1].position, els[1].color = 0.95, (0.92, 0.94, 0.98, 1)
els.new(0.47).color = (0.10, 0.10, 0.12, 1)
els.new(0.55).color = (0.42, 0.44, 0.50, 1)
els.new(0.72).color = (0.78, 0.80, 0.86, 1)
bg.inputs["Strength"].default_value = 0.95
nt.links.new(cr.outputs["Color"], bg.inputs["Color"])
nt.links.new(bg.outputs["Background"], out.inputs["Surface"])


def lights(scale, side=1):
    """The plates' key, fill, rim and rake lights, moved out and scaled up with the object; side -1 mirrors them."""
    for o in [o for o in bpy.data.objects if o.type == "LIGHT"]:
        bpy.data.objects.remove(o, do_unlink=True)
    for name, loc, size, energy in (
        ("Key", (-18, -22, 20), 16, 3800),
        ("Fill", (22, -20, 6), 14, 1800),
        ("Rim", (0, 14, 16), 10, 2200),
        ("RimL", (-22, 12, 12), 9, 2600),       # edge light behind the object, so black reads on the dark theme
        ("Rake", (-40, -14, 2), 6, 5200),
    ):
        d = bpy.data.lights.new(name, "AREA")
        d.energy, d.size = energy * scale * scale, size * scale
        o = bpy.data.objects.new(name, d)
        sc.collection.objects.link(o)
        o.location = Vector((loc[0] * side, loc[1], loc[2])) * scale
        o.rotation_euler = (Vector((0, 0, 0)) - o.location).to_track_quat("-Z", "Y").to_euler()


def principled(name, base, rough, metallic=0.0, emit=None):
    m = bpy.data.materials.new(name)
    m.use_nodes = True
    b = next(n for n in m.node_tree.nodes if n.type == "BSDF_PRINCIPLED")
    b.inputs["Base Color"].default_value = (*lin(base), 1)
    b.inputs["Roughness"].default_value = rough
    b.inputs["Metallic"].default_value = metallic
    if emit:
        b.inputs["Emission Color"].default_value = (*lin(emit[0]), 1)
        b.inputs["Emission Strength"].default_value = emit[1]
    return m


def link(ob, mat, parent):
    sc.collection.objects.link(ob)
    if mat:
        ob.data.materials.append(mat)
    ob.parent, ob.matrix_parent_inverse = parent, Matrix.Identity(4)
    return ob


def smooth(ob, angle=32):
    bpy.context.view_layer.objects.active = ob
    ob.select_set(True)
    bpy.ops.object.shade_smooth_by_angle(angle=math.radians(angle))
    ob.select_set(False)


def root(name, rot=(0, 0, 0)):
    e = bpy.data.objects.new(name, None)
    sc.collection.objects.link(e)
    e.rotation_euler = rot
    return e


def delete_tree(fr):
    for ch in list(fr.children):
        data = ch.data.name if ch.data is not None else None
        kind = bpy.data.meshes if ch.type == "MESH" else bpy.data.curves
        bpy.data.objects.remove(ch, do_unlink=True)
        if data is not None and data in kind and kind[data].users == 0:
            kind.remove(kind[data])
    bpy.data.objects.remove(fr, do_unlink=True)


def revolve(name, prof, mat, parent, steps=128, ang=32):
    """Spin a (radius, z) profile round local Z."""
    me = bpy.data.meshes.new(name)
    bm = bmesh.new()
    vs = [bm.verts.new((r, 0, z)) for r, z in prof]
    for a, c in zip(vs, vs[1:]):
        bm.edges.new((a, c))
    bmesh.ops.spin(bm, geom=list(bm.verts) + list(bm.edges), cent=(0, 0, 0), axis=(0, 0, 1),
                   angle=math.tau, steps=steps, use_merge=True)
    bmesh.ops.remove_doubles(bm, verts=bm.verts, dist=1e-5)
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    bm.to_mesh(me)
    bm.free()
    ob = link(bpy.data.objects.new(name, me), mat, parent)
    smooth(ob, ang)
    return ob


def box(name, size, loc, mat, parent, rot=(0, 0, 0), bevel=0.3, seg=3):
    """A rounded box; the size goes into the vertices so the bevel is in true inches."""
    me = bpy.data.meshes.new(name)
    bm = bmesh.new()
    bmesh.ops.create_cube(bm, size=1.0)
    bmesh.ops.scale(bm, vec=Vector(size), verts=bm.verts)
    bm.to_mesh(me)
    bm.free()
    ob = link(bpy.data.objects.new(name, me), mat, parent)
    ob.location, ob.rotation_euler = loc, [math.radians(a) for a in rot]
    m = ob.modifiers.new("Bevel", "BEVEL")
    m.width, m.segments, m.limit_method = bevel, seg, "ANGLE"
    smooth(ob, 40)
    return ob


def arc_block(name, z0, z1, r0, r1, a0, a1, mat, parent, bevel=0.07):
    """A solid section of a ring, from angle a0 to a1 round local Z, soft-edged."""
    n = max(2, int((a1 - a0) / 0.1))
    corners = ((r0, z0), (r1, z0), (r1, z1), (r0, z1))
    me = bpy.data.meshes.new(name)
    bm = bmesh.new()
    rings = []
    for k in range(n + 1):
        a = a0 + (a1 - a0) * k / n
        rings.append([bm.verts.new((r * math.cos(a), r * math.sin(a), z)) for r, z in corners])
    for k in range(n):
        for j in range(4):
            bm.faces.new((rings[k][j], rings[k][(j + 1) % 4], rings[k + 1][(j + 1) % 4], rings[k + 1][j]))
    bm.faces.new(rings[0])
    bm.faces.new(rings[-1][::-1])
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    bm.to_mesh(me)
    bm.free()
    ob = link(bpy.data.objects.new(name, me), mat, parent)
    m = ob.modifiers.new("Bevel", "BEVEL")
    m.width, m.segments = bevel, 2
    smooth(ob, 50)
    return ob


def fillet(pts, rs, n=12):
    """Round the corners of a 2D polyline, one radius per interior corner."""
    out = [pts[0]]
    for (p0, p1, p2), r in zip(zip(pts, pts[1:], pts[2:]), rs):
        v1 = Vector((p0[0] - p1[0], p0[1] - p1[1])).normalized()
        v2 = Vector((p2[0] - p1[0], p2[1] - p1[1])).normalized()
        ang = v1.angle(v2)
        d = r / math.tan(ang / 2)
        c = Vector(p1) + (v1 + v2).normalized() * (r / math.sin(ang / 2))
        a, b = Vector(p1) + v1 * d - c, Vector(p1) + v2 * d - c
        a0 = math.atan2(a.y, a.x)
        da = (math.atan2(b.y, b.x) - a0 + math.pi) % math.tau - math.pi
        out += [(c.x + r * math.cos(a0 + da * k / n), c.y + r * math.sin(a0 + da * k / n)) for k in range(n + 1)]
    out.append(pts[-1])
    return out


def camera(az, el, objs, dist=None):
    """A camera at (az, el), its frame fitted round the objects' bounding boxes: orthographic, or in perspective from `dist`."""
    for o in [o for o in bpy.data.objects if o.type == "CAMERA"]:
        bpy.data.objects.remove(o, do_unlink=True)
    a, e = math.radians(az), math.radians(el)
    cd = bpy.data.cameras.new("Gear")
    cd.type = "PERSP" if dist else "ORTHO"
    cam = bpy.data.objects.new("Gear", cd)
    sc.collection.objects.link(cam)
    cam.location = Vector((-math.sin(a) * math.cos(e), -math.cos(a) * math.cos(e), math.sin(e))) * (dist or 400)
    cam.rotation_euler = (Vector((0, 0, 0)) - cam.location).to_track_quat("-Z", "Y").to_euler()
    sc.camera = cam
    bpy.context.view_layer.update()
    dg = bpy.context.evaluated_depsgraph_get()
    inv = cam.matrix_world.inverted()
    xs, ys = [], []
    for ob in objs:
        ev = ob.evaluated_get(dg)
        for c in ev.bound_box:
            p = inv @ (ob.matrix_world @ Vector(c))
            k = -1 / p.z if dist else 1
            xs.append(p.x * k)
            ys.append(p.y * k)
    ext = max(max(xs) - min(xs), max(ys) - min(ys)) * 1.06
    if dist:
        cd.lens = cd.sensor_width / ext
    else:
        cd.ortho_scale = ext
    cd.shift_x, cd.shift_y = (max(xs) + min(xs)) / 2 / ext, (max(ys) + min(ys)) / 2 / ext
    return cam


meta = {}


def render(name, fr, az, el, scale, side=1, dist=None):
    lights(scale, side)
    camera(az, el, [c for c in fr.children if c.type in {"MESH", "CURVE"}], dist)
    sc.render.filepath = os.path.join(OUT, name + ".png")
    bpy.ops.render.render(write_still=True)
    meta[name] = {"file": name + ".png", "size": SIZE}
    print("rendered", name)


def wanted(name):
    return not ONLY or name in ONLY


def prism(name, pts, x0, x1, mat, parent, bevel=0.3, seg=4, long=None):
    """A side profile, (y, z) points, extruded across from x0 to x1 and soft-edged; `long` softens only the edges longer than that."""
    me = bpy.data.meshes.new(name)
    bm = bmesh.new()
    a, b = ([bm.verts.new((x, y, z)) for y, z in pts] for x in (x0, x1))
    n = len(pts)
    bm.faces.new(a)
    bm.faces.new(b)
    for i in range(n):
        bm.faces.new((a[i], a[(i + 1) % n], b[(i + 1) % n], b[i]))
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    if long:
        weight = bm.edges.layers.float.new("bevel_weight_edge")
        for e in bm.edges:
            e[weight] = float(e.calc_length() > long)
    bm.to_mesh(me)
    bm.free()
    ob = link(bpy.data.objects.new(name, me), mat, parent)
    m = ob.modifiers.new("Bevel", "BEVEL")
    m.width, m.segments, m.angle_limit = bevel, seg, math.radians(25)
    m.limit_method = "WEIGHT" if long else "ANGLE"
    smooth(ob, 40)
    return ob


def tube(name, pts, r, mat, parent):
    """A round bar through 3D points."""
    cu = bpy.data.curves.new(name, "CURVE")
    cu.dimensions, cu.bevel_depth, cu.bevel_resolution, cu.use_fill_caps = "3D", r, 8, True
    s = cu.splines.new("POLY")
    s.points.add(len(pts) - 1)
    for p, co in zip(s.points, pts):
        p.co = (*co, 1.0)
    return link(bpy.data.objects.new(name, cu), mat, parent)


def scenery(w=640, h=370):
    """The screen's picture, drawn here so it needs no file: a lake and ridges at sunset."""
    x, y = np.meshgrid(np.linspace(0, 1, w), np.linspace(0, 1, h))      # y runs up, as Blender's pixels do

    def mixc(a, b, t):
        return np.array(a) * (1 - t[..., None]) + np.array(b) * t[..., None]

    img = mixc((1.0, 0.72, 0.42), (0.13, 0.33, 0.52), np.clip((y - 0.45) / 0.5, 0, 1) ** 0.75)
    glow = np.exp(-(((x - 0.66) / 0.20) ** 2 + ((y - 0.56) / 0.16) ** 2))
    img = mixc((0, 0, 0), (1.0, 0.90, 0.66), glow) + img * (1 - glow[..., None])
    for base, amp, f, ph, col in ((0.56, 0.085, 7, 0.4, (0.47, 0.42, 0.50)), (0.47, 0.10, 5, 2.1, (0.24, 0.29, 0.38)),
                                  (0.38, 0.07, 9, 4.0, (0.09, 0.19, 0.20))):
        ridge = base + amp * (np.sin(f * x + ph) + 0.45 * np.sin(2.7 * f * x + 2 * ph) + 0.18 * np.sin(7.1 * f * x))
        img[y < ridge] = col
    lake = mixc((0.05, 0.16, 0.22), (0.85, 0.55, 0.34), np.exp(-((x - 0.66) / 0.13) ** 2) * (0.55 + 0.45 * np.sin(y * 170)))
    img[y < 0.27] = lake[y < 0.27]
    out = bpy.data.images.new("Scenery", w, h)
    out.pixels.foreach_set(np.dstack([np.clip(img, 0, 1), np.ones((h, w))]).astype(np.float32).ravel())
    out.update()
    return out


def picture(w, h, at, turn, parent):
    """The lit picture on a screen, w by h, facing -Y before it is turned."""
    m = principled("Screen", (0.01, 0.01, 0.012), 0.12)
    nt = m.node_tree
    b, tex = next(n for n in nt.nodes if n.type == "BSDF_PRINCIPLED"), nt.nodes.new("ShaderNodeTexImage")
    tex.image = scenery()
    nt.links.new(tex.outputs["Color"], b.inputs["Emission Color"])
    b.inputs["Emission Strength"].default_value = 0.95
    me = bpy.data.meshes.new("Picture")
    me.from_pydata([(-w / 2, 0, -h / 2), (w / 2, 0, -h / 2), (w / 2, 0, h / 2), (-w / 2, 0, h / 2)], [], [(0, 1, 2, 3)])
    for loop, uv in zip(me.uv_layers.new().data, ((0, 0), (1, 0), (1, 1), (0, 1))):
        loop.uv = uv
    pic = link(bpy.data.objects.new("Picture", me), m, parent)
    pic.location, pic.rotation_euler = at, [math.radians(a) for a in turn]
    return pic


def bar(name, p0, p1, size, x, mat, parent, bevel=0.3, seg=3):
    """A box section, `size` across and deep, between two (y, z) points."""
    (y0, z0), (y1, z1) = p0, p1
    return box(name, (*size, math.hypot(y1 - y0, z1 - z0)), (x, (y0 + y1) / 2, (z0 + z1) / 2), mat, parent,
               rot=(-math.degrees(math.atan2(y1 - y0, z1 - z0)), 0, 0), bevel=bevel, seg=seg)


def bend(pts, r, n=10):
    """Round the corners of a 3D polyline, cutting each at most `r` back from the corner."""
    pts = [Vector(p) for p in pts]
    out = [pts[0]]
    for a, b, c in zip(pts, pts[1:], pts[2:]):
        k = min(r, (a - b).length / 2, (c - b).length / 2)
        p, q = b + (a - b).normalized() * k, b + (c - b).normalized() * k
        out += [p.lerp(b, t).lerp(b.lerp(q, t), t) for t in (i / n for i in range(n + 1))]
    return out + [pts[-1]]


def turned(name, base, rough=0.42, aniso=0.7):
    """Metal turned on a lathe: the grain runs round the part's own Z, which throws wedges of light across a flat face."""
    m = principled(name, base, rough, 1.0)
    nt = m.node_tree
    b, tg = next(n for n in nt.nodes if n.type == "BSDF_PRINCIPLED"), nt.nodes.new("ShaderNodeTangent")
    tg.direction_type, tg.axis = "RADIAL", "Z"
    b.inputs["Anisotropic"].default_value = aniso
    nt.links.new(tg.outputs["Tangent"], b.inputs["Tangent"])
    return m


def grain(mat, scale, strength, distance=0.02):
    """A fine surface texture on a material."""
    nt = mat.node_tree
    b = next(n for n in nt.nodes if n.type == "BSDF_PRINCIPLED")
    tc, tex, bump = (nt.nodes.new(t) for t in ("ShaderNodeTexCoord", "ShaderNodeTexNoise", "ShaderNodeBump"))
    tex.inputs["Scale"].default_value = scale
    bump.inputs["Strength"].default_value, bump.inputs["Distance"].default_value = strength, distance
    nt.links.new(tc.outputs["Object"], tex.inputs["Vector"])
    nt.links.new(tex.outputs[0], bump.inputs["Height"])
    nt.links.new(bump.outputs["Normal"], b.inputs["Normal"])
    return mat


# Soft moulded parts are signed distance functions: negative inside, in inches, meshed on a grid.
def smin(a, b, k):
    """The union of two distances, blended over k inches."""
    h = np.maximum(k - np.abs(a - b), 0) / k
    return np.minimum(a, b) - h * h * k / 4


def seg2(u, v, a, b, ra, rb=None):
    """A 2D bar with round ends from a to b, its radius running from ra to rb."""
    rb = ra if rb is None else rb
    du, dv = b[0] - a[0], b[1] - a[1]
    t = np.clip(((u - a[0]) * du + (v - a[1]) * dv) / (du * du + dv * dv), 0, 1)
    return np.hypot(u - a[0] - t * du, v - a[1] - t * dv) - (ra + (rb - ra) * t)


def poly2(u, v, pts):
    """Distance to a 2D polygon."""
    d, inside = np.inf, False
    for a, b in zip(pts, pts[1:] + pts[:1]):
        d = np.minimum(d, seg2(u, v, a, b, 0.0))
        inside = inside ^ (((a[1] > v) != (b[1] > v)) & (u < (b[0] - a[0]) * (v - a[1]) / ((b[1] - a[1]) or 1e-9) + a[0]))
    return np.where(inside, -d, d)


def hull2(u, v, circles):
    """The soft outline round (x, y, radius) circles taken in order."""
    pts = [c[:2] for c in circles]
    d = poly2(u, v, pts)
    for a, b in zip(circles, circles[1:] + circles[:1]):
        d = np.minimum(d, seg2(u, v, a[:2], b[:2], a[2], b[2]))
    return d


def extrude(d2, w, half, r):
    """A 2D distance carried `half` either way along w, its edges rounded by r."""
    a, b = d2 + r, np.abs(w) - half + r
    return np.minimum(np.maximum(a, b), 0) + np.hypot(np.maximum(a, 0), np.maximum(b, 0)) - r


def solid(name, fn, lo, hi, res, mat, parent, mask=None):
    """Mesh the zero surface of fn(x, y, z); `mask` is a second function stored on the points for the material to read."""
    X, Y, Z = np.meshgrid(*(np.arange(a, b + res, res) for a, b in zip(lo, hi)), indexing="ij", sparse=True)
    grid = openvdb.FloatGrid(99.0)
    grid.copyFromArray(fn(X, Y, Z).astype(np.float32))
    pts, quads = grid.convertToQuads()
    pts = pts * res + np.array(lo)
    a, b, c = (pts[quads[:, i]] for i in range(3))
    if np.einsum("ij,ij->", a, np.cross(b - a, c - a)) < 0:         # face outward
        quads = quads[:, ::-1]
    me = bpy.data.meshes.new(name)
    me.from_pydata(pts.tolist(), [], quads.tolist())
    me.shade_smooth()
    if mask:
        me.attributes.new("mask", "FLOAT", "POINT").data.foreach_set("value", mask(*pts.T).astype(np.float32))
    return link(bpy.data.objects.new(name, me), mat, parent)


# ---------------------------------------------------------------------------
# foam roller: 13 x 5.5 inches of satin black foam on an open lime tube, the lime end toward the viewer.
# Grooves run round it and along it, so the foam is one broad strip and four narrow ones on each half,
# and each strip is ribs, a long pad, ribs, a long pad and ribs. Built along local Z, then turned so Z is world X.
def build_roller():
    fr = root("roller", (0, math.radians(90), 0))
    L, RB, RT, soft = 6.5, 2.49, 2.75, 0.32                      # half length, groove floor, crown, how far the edges round over
    foam = grain(principled("Foam", (0.085, 0.085, 0.092), 0.36), 28, 0.22)
    lime = principled("Tube", (0.82, 0.87, 0.02), 0.36, emit=((0.80, 0.86, 0.02), 0.20))

    rib, pad = 0.76, (2 * L - 8 * 0.76) / 2
    cuts = np.cumsum([-L, rib, rib, pad, rib, rib, rib, rib, pad, rib, rib])
    strips = np.radians(np.cumsum([-95, 108, 18, 18, 18, 18, 108, 18, 18, 18, 18]))

    def crown(x, edges):
        """0 in a groove, 1 on the flat, rounding over between."""
        t = np.clip(np.abs(x[:, None] - edges[None]).min(axis=1) / soft, 0, 1)
        return np.sqrt(1 - (1 - t) ** 2)

    # points bunch up at the grooves, where the surface turns fastest
    z = np.unique(np.concatenate([np.linspace(-L, L, 500), *(np.clip(c + np.linspace(-0.1, 0.1, 17), -L, L) for c in cuts)]))
    a = np.unique(np.concatenate([np.linspace(strips[0], strips[-1], 1200), *(c + np.linspace(-0.035, 0.035, 17) for c in strips)]))
    a = a[(a >= strips[0]) & (a < strips[-1] - 1e-6)]
    # the end ribs run a little past the end, so they meet it still rounding; a last ring at the floor closes them
    cuts[0], cuts[-1] = -L - 0.12, L + 0.12
    z = np.concatenate([[-L], z, [L]])
    r = RB + (RT - RB) * np.minimum(crown(z, cuts)[:, None], crown(a * RT, strips * RT)[None])
    r[0], r[-1] = RB - 0.02, RB - 0.02
    A, Z = np.meshgrid(a, z)
    pts = np.stack([r * np.cos(A), r * np.sin(A), Z], axis=-1).reshape(-1, 3)
    i, j = np.meshgrid(np.arange(len(z) - 1), np.arange(len(a)), indexing="ij")
    k, n = (j + 1) % len(a), len(a)
    quads = np.stack([i * n + j, i * n + k, (i + 1) * n + k, (i + 1) * n + j], axis=-1).reshape(-1, 4)
    me = bpy.data.meshes.new("Foam")
    me.from_pydata(pts.tolist(), [], quads.tolist())
    me.shade_smooth()
    link(bpy.data.objects.new("Foam", me), foam, fr)

    for e in (-1, 1):
        revolve("End", [(RB - 0.01, e * L), (2.12, e * L), (2.10, e * (L - 0.1))], foam, fr)
        revolve("Lip", [(2.13, e * (L - 0.1)), (2.13, e * (L + 0.03)), (2.09, e * (L + 0.08)), (2.02, e * (L + 0.08)), (1.96, e * (L + 0.02)),
                        (1.95, e * (L - 0.2))], lime, fr)
    revolve("Tube", [(1.95, -L + 0.1), (1.95, L - 0.1)], lime, fr)
    return fr


# ---------------------------------------------------------------------------
# Theragun: a rounded-triangle handle, a flat arm across the front of it running up to a round motor, a bright
# blue turned disc on the motor, and a gloss arm, a rod and a cone-and-dome head below. Measured off the photo
# at 100 px to the inch; X right, Z up, the face toward -Y.
def build_theragun():
    fr = root("theragun", (0, math.radians(-13), 0))

    def pt(px, py):
        return ((px - 700) / 100, (600 - py) / 100)

    motor, foot = pt(992, 464), pt(558, 789)
    swing = math.radians(24)                                        # the head's arm, swung forward on its pivot
    outer = [(*pt(377, 412), 1.16), (*pt(985, 452), 1.56), (*pt(556, 786), 0.90)]
    hole = [(*pt(527, 456), 0.46), (*pt(772, 442), 0.30), (*pt(594, 590), 0.40)]
    along = Vector((motor[0] - foot[0], motor[1] - foot[1])).normalized()
    pad = [pt(772, 300), pt(795, 284), pt(1006, 290), pt(1024, 318), pt(1000, 360), pt(790, 360)]

    def arm2(x, z):
        return smin(seg2(x, z, foot, motor, 0.88), np.hypot(x - motor[0], z - motor[1]) - 1.46, 0.9)

    def body(x, y, z):
        under = (x - foot[0]) * along.y - (z - foot[1]) * along.x - 0.80            # the handle stops short of the arm's lower edge
        handle = extrude(np.maximum(np.maximum(hull2(x, z, outer), under), -hull2(x, z, hole)), y, 0.86, 0.58)
        d = smin(handle, extrude(poly2(x, z, pad), y, 0.52, 0.10), 0.12)
        d = smin(d, extrude(arm2(x, z), y, 1.22, 0.30), 0.10)
        rho = np.hypot(x - motor[0], z - motor[1])
        # the slot the head swings in, with the swinging arm inside it
        slot = np.maximum(np.maximum(np.abs(y) - 0.50, 1.0 - rho), 0.35 - ((x - motor[0]) * 0.94 - (z - motor[1]) * 0.34))
        d = -smin(-d, slot, 0.08)
        d = smin(d, extrude(rho - 1.22, y, 0.44, 0.10), 0.04)
        across = (x - motor[0]) * math.cos(swing) + (z - motor[1]) * math.sin(swing)
        down = (x - motor[0]) * math.sin(swing) - (z - motor[1]) * math.cos(swing)
        neck = np.maximum(np.hypot(across, y) - 0.575, np.maximum(-down, down - 1.88))
        d = smin(d, neck, 0.16)
        return np.maximum(d, -np.maximum(rho - 1.20, y + 1.13))     # the seat for the disc

    def cloth(x, y, z):
        """Above zero on the grippy band: round the outside of the triangle and along the underside of the arm."""
        arm = arm2(x, z)
        return np.maximum(np.minimum(0.25 - np.abs(hull2(x, z, outer) + 0.17), arm - 0.02), np.minimum(np.minimum(0.66 - np.abs(y), 0.10 - np.abs(arm)), np.hypot(x - motor[0], z - motor[1]) - 2.0))

    shell = principled("Shell", (0.15, 0.146, 0.146), 0.40)
    nt = shell.node_tree
    b = next(n for n in nt.nodes if n.type == "BSDF_PRINCIPLED")
    at, cut, tc, tex, bump, mix, rough = (nt.nodes.new(t) for t in (
        "ShaderNodeAttribute", "ShaderNodeMath", "ShaderNodeTexCoord", "ShaderNodeTexNoise", "ShaderNodeBump",
        "ShaderNodeMix", "ShaderNodeMapRange"))
    at.attribute_name = "mask"
    cut.operation = "GREATER_THAN"
    cut.inputs[1].default_value = 0.0
    nt.links.new(at.outputs["Fac"], cut.inputs[0])
    mix.data_type = "RGBA"
    colours = [s for s in mix.inputs if s.type == "RGBA"]
    colours[0].default_value, colours[1].default_value = (*lin((0.15, 0.146, 0.146)), 1), (*lin((0.12, 0.118, 0.12)), 1)
    nt.links.new(cut.outputs[0], mix.inputs[0])
    nt.links.new(next(s for s in mix.outputs if s.type == "RGBA"), b.inputs["Base Color"])
    rough.inputs["To Min"].default_value, rough.inputs["To Max"].default_value = 0.40, 0.72
    nt.links.new(cut.outputs[0], rough.inputs["Value"])
    nt.links.new(rough.outputs[0], b.inputs["Roughness"])
    tex.inputs["Scale"].default_value = 26
    bump.inputs["Distance"].default_value = 0.03
    nt.links.new(tc.outputs["Object"], tex.inputs["Vector"])
    nt.links.new(tex.outputs[0], bump.inputs["Height"])
    nt.links.new(cut.outputs[0], bump.inputs["Strength"])
    nt.links.new(bump.outputs["Normal"], b.inputs["Normal"])
    solid("Body", body, (-4.6, -1.35, -3.0), (4.6, 1.35, 3.4), 0.022, shell, fr, cloth)

    gloss = principled("Gloss", (0.03, 0.03, 0.034), 0.10)
    foam = principled("Head", (0.165, 0.16, 0.16), 0.50)
    blue = turned("Blue", (0.10, 0.56, 0.77), 0.36, 0.85)
    disc = revolve("Disc", [(0, 1.21), (1.10, 1.21), (1.16, 1.18), (1.18, 1.10), (1.18, 0.9)], blue, fr)
    disc.location, disc.rotation_euler = (motor[0], 0, motor[1]), (math.radians(90), 0, 0)
    for t in (1.55, 3.35):                                          # the two buttons on the underside of the arm
        p = Vector(foot) + along * t + Vector((along.y, -along.x)) * 0.88
        btn = revolve("Button", [(0, 0.10), (0.36, 0.10), (0.42, 0.04), (0.42, -0.1)], foam, fr, steps=64)
        btn.location = (p.x, 0, p.y)
        btn.rotation_euler = Vector((along.y, 0, -along.x)).to_track_quat("Z", "Y").to_euler()

    def turning(name, prof, mat):
        """A turned part on the head's arm: (radius, inches down the arm) points."""
        ob = revolve(name, [(r, -d) for r, d in prof], mat, fr)
        ob.location, ob.rotation_euler = (motor[0], 0, motor[1]), (0, -swing, 0)

    turning("Arm", fillet([(0.50, 1.80), (0.60, 1.90), (0.60, 3.62), (0, 3.62)], [0.05, 0.20]), gloss)
    turning("Rod", [(0.17, 3.5), (0.17, 3.95)], gloss)
    turning("Head", fillet([(0, 3.80), (0.58, 3.80), (0.93, 4.42), (0.93, 4.88), (0.60, 5.19), (0, 5.32)], [0.08, 0.15, 0.20, 0.55]), foam)
    return fr


# ---------------------------------------------------------------------------
# bike: a charcoal frame on two floor bars, a raked seat post and saddle, a smoked cover over the drive, a
# silver-rimmed flywheel between the fork legs, bullhorn bars and a large screen. X across, +X the drive side;
# Y along it, the front +Y; Z up.
def build_bike():
    fr = root("bike")
    fr.location = (0, 0, -31)
    paint = principled("Paint", (0.235, 0.24, 0.257), 0.36, 0.35)
    black = principled("Black", (0.13, 0.13, 0.138), 0.42)
    soft = grain(principled("Soft", (0.125, 0.125, 0.135), 0.52), 9, 0.12)
    smoke = principled("Smoke", (0.37, 0.35, 0.385), 0.24)
    dark = principled("Hub", (0.05, 0.05, 0.055), 0.35)
    mark = principled("Mark", (0.62, 0.62, 0.64), 0.5)
    red = principled("Red", (0.86, 0.26, 0.20), 0.35)
    steel = turned("Rim", (0.72, 0.73, 0.75), 0.34, 0.5)

    # floor: two bars, the beam between them, feet and the two wheels it rolls on
    for y in (-22.0, 21.5):
        box("FloorBar", (22, 3.6, 2.7), (0, y, 2.5), paint, fr, bevel=1.1, seg=6)
        for sx in (-1, 1):
            revolve("Foot", [(0, 0), (1.1, 0), (1.1, 0.5), (0.5, 0.6), (0.5, 1.4)], black, fr, steps=48).location = (sx * 8.8, y, 0)
    box("Beam", (2.4, 43, 1.7), (0, 0, 2.6), paint, fr, bevel=0.35)
    for sx in (-1, 1):
        wheel = revolve("Wheel", [(0, -0.75), (1.6, -0.75), (1.8, -0.5), (1.8, 0.5), (1.6, 0.75), (0, 0.75)], black, fr, steps=64)
        wheel.location, wheel.rotation_euler = (sx * 9.6, 23.9, 3.2), (0, math.radians(90), 0)

    # the frame: rear leg, seat tube, down tube and a filled head, with the fork straddling the flywheel
    joint, head = (-12.5, 13.0), (5.8, 28.8)

    def frame(x, y, z):
        leg = seg2(y, z, (-18.8, 3.0), joint, 1.9)
        tubes = smin(smin(leg, seg2(y, z, joint, head, 2.0), 1.6), seg2(y, z, joint, (-17.0, 24.2), 1.6), 1.6)
        web = poly2(y, z, [(-1.0, 21.0), head, (10.6, 29.6), (14.0, 22.2), (4.8, 18.6)]) - 0.4
        core = extrude(smin(tubes, smin(web, seg2(y, z, (8.6, 27.0), (7.2, 32.2), 1.9), 1.5), 1.0), x, 1.75, 0.75)
        apart = np.clip(1.2 + (29.5 - z) * 0.3, 1.2, 3.3)               # the fork legs spread from the head to clear the wheel
        fork = extrude(seg2(y, z, (10.0, 28.6), (20.6, 3.4), 1.85, 1.25), np.abs(x) - apart, 0.95, 0.5)
        return smin(core, fork, 1.0)

    solid("Frame", frame, (-4.6, -21.4, 0.8), (4.6, 22.4, 34.6), 0.11, paint, fr)

    # flywheel
    for name, prof, mat in (
        ("Wheel", [(0, -0.6), (6.5, -0.6), (6.5, 0.6), (0, 0.6)], dark),
        ("Rim", [(6.4, -0.6), (6.5, -0.85), (8.1, -0.85), (8.3, -0.65), (8.3, 0.65), (8.1, 0.85), (6.5, 0.85), (6.4, 0.6)], steel),
    ):
        ob = revolve(name, prof, mat, fr)
        ob.location, ob.rotation_euler = (0, 13.6, 12.3), (0, math.radians(90), 0)

    # the drive cover: a tapering shell with a window through it, the crank in its big end
    crank = (-6.2, 12.0)

    def cover(x, y, z):
        d2 = np.maximum(seg2(y, z, crank, (13.2, 12.6), 5.5, 2.7),
                        -(poly2(y, z, [(0.7, 14.1), (6.0, 13.8), (5.0, 11.8), (1.0, 10.4)]) - 0.45))
        rho = np.hypot(y - crank[0], z - crank[1])
        d = extrude(d2, x - 3.9, 1.35, 0.55)
        d = np.maximum(d, -np.maximum(rho - 2.7, 4.3 - x))
        d = np.maximum(d, -(np.hypot(rho - 4.1, x - 5.32) - 0.22))
        trim = poly2(y, z, [(-0.6, 15.6), (7.6, 15.0), (6.4, 10.7), (0.0, 8.8)]) - 0.3
        return np.maximum(d, -(np.hypot(trim, x - 5.28) - 0.13))

    solid("Cover", cover, (2.2, -12.2, 6.0), (5.6, 16.4, 18.2), 0.07, smoke, fr)
    cap = revolve("AxleCap", [(0, 5.9), (2.0, 5.9), (2.45, 5.5), (2.45, 4.0)], black, fr)
    cap.location, cap.rotation_euler = (0, 13.4, 12.6), (0, math.radians(90), 0)
    ring = revolve("Chainring", [(0, 4.9), (1.0, 4.9), (1.1, 4.6), (2.0, 4.6), (2.1, 4.8), (2.5, 4.8), (2.5, 4.2)], dark, fr)
    ring.location, ring.rotation_euler = (0, *crank), (0, math.radians(90), 0)

    for sx, dy, dz in ((1, 4.7, -4.9), (-1, -4.7, 4.9)):
        end = (crank[0] + dy, crank[1] + dz)
        bar("Crank", crank, end, (0.75, 1.25), sx * 6.0, black, fr, bevel=0.3)
        tube("Spindle", [(sx * 3.5, *crank), (sx * 6.5, *crank)], 0.75, black, fr)
        tube("Axle", [(sx * 6.0, *end), (sx * 10.2, *end)], 0.4, steel, fr)
        box("Pedal", (3.6, 3.6, 1.0), (sx * 8.6, *end), black, fr, rot=(-8, 0, 0), bevel=0.3)
        cage = bend([(sx * 7.1, end[0] + 1.5, end[1]), (sx * 7.1, end[0] + 4.6, end[1] + 1.0), (sx * 7.6, end[0] + 3.6, end[1] + 3.0),
                     (sx * 9.6, end[0] + 3.6, end[1] + 3.0), (sx * 10.1, end[0] + 4.6, end[1] + 1.0), (sx * 10.1, end[0] + 1.5, end[1])], 1.2)
        tube("Cage", cage, 0.24, black, fr)

    # seat post, its height marks and lever, then the saddle
    top = (-20.2, 35.4)
    bar("SeatPost", (-16.6, 23.0), top, (2.5, 2.3), 0, paint, fr, bevel=0.4)
    bar("Collar", (-16.7, 23.6), (-17.4, 25.8), (3.7, 3.4), 0, black, fr, bevel=0.4)
    for i in range(7):
        t = 0.30 + i * 0.095
        box("Tick", (0.06, 0.9, 0.14), (1.27, -16.6 + (top[0] + 16.6) * t, 23.0 + (top[1] - 23.0) * t), mark, fr, rot=(16, 0, 0), bevel=0.01, seg=1)
    box("Slider", (2.9, 9.0, 2.3), (0, -21.6, 36.2), black, fr, bevel=0.6)
    box("Clamp", (2.0, 2.6, 2.2), (0, -20.4, 38.0), black, fr, bevel=0.4)
    for sx in (-1, 1):
        tube("SeatRail", bend([(sx * 1.6, -24.8, 40.0), (sx * 1.0, -23.0, 38.5), (sx * 1.0, -18.6, 38.5), (sx * 0.4, -16.4, 40.0)], 1.0), 0.2, steel, fr)

    def saddle(x, y, z):
        plan = smin(np.minimum(seg2(x, y, (-1.75, -24.3), (1.75, -24.3), 2.1), seg2(x, y, (0, -24), (0, -18), 2.9, 1.5)),
                    seg2(x, y, (0, -20), (0, -14.6), 1.35, 1.05), 1.5)
        lift = 0.010 * (y + 19.0) ** 2 - 0.05 * x * x - 0.28 * np.exp(-(x / 0.55) ** 2) * np.clip((y + 25) / 3, 0, 1) * np.clip((-15 - y) / 3, 0, 1)
        return extrude(plan, z - 40.6 - lift, 1.05, 0.95) * 0.85

    solid("Saddle", saddle, (-4.4, -27.2, 38.2), (4.4, -13.0, 43.0), 0.07, soft, fr)

    # head post, handlebars, resistance knob, levers and the carry handle
    bar("HeadPost", (7.4, 31.0), (6.4, 38.0), (2.3, 2.6), 0, paint, fr, bevel=0.4)
    bar("HeadCollar", (7.4, 31.4), (7.0, 33.8), (3.7, 3.8), 0, black, fr, bevel=0.4)
    box("Stem", (3.6, 7.6, 1.5), (0, 5.4, 38.2), paint, fr, bevel=0.55)
    bars = bend([(-7.9, 17.5, 43.0), (-8.6, 14.0, 39.2), (-8.0, 8.0, 38.4), (-5.6, 1.6, 38.4), (5.6, 1.6, 38.4), (8.0, 8.0, 38.4), (8.6, 14.0, 39.2),
                 (7.9, 17.5, 43.0)], 2.6)
    tube("Bars", bars, 0.88, soft, fr)
    tube("Cross", bend([(-8.0, 9.5, 38.5), (-3.0, 7.5, 38.3), (3.0, 7.5, 38.3), (8.0, 9.5, 38.5)], 2.0), 0.75, soft, fr)
    tube("KnobStem", [(0, 3.9, 27.4), (0, 2.5, 31.4)], 0.62, black, fr)
    knob = revolve("Knob", [(0, 0.95), (1.2, 0.95), (1.55, 0.75), (1.7, 0.45), (1.6, 0.1)], red, fr, steps=64)
    cup = revolve("KnobCup", [(1.6, 0.12), (1.15, -0.9), (0.7, -1.1)], black, fr, steps=64)
    for ob in (knob, cup):
        ob.location, ob.rotation_euler = (0, 2.4, 31.8), (math.radians(19), 0, 0)
    for y, z in ((-15.2, 24.8), (9.0, 32.6)):
        tube("Lever", bend([(0, y, z), (0, y + 3.0, z + 0.7), (0, y + 3.9, z - 2.9)], 0.8), 0.5, black, fr)
    tube("Carry", bend([(0, -2.0, 22.4), (0, -5.6, 25.0), (0, -10.4, 20.4), (0, -7.6, 17.6)], 1.6), 0.6, black, fr)

    # the screen on its curved post, tilted back and turned a little to the viewer
    tube("ScreenPost", bend([(0, 8.0, 38.4), (0, 16.6, 38.8), (0, 17.9, 50.0)], 3.4), 1.05, paint, fr)
    turn = (-7, 0, 8)
    tilt = Euler([math.radians(a) for a in turn]).to_matrix()
    at = Vector((0, 16.4, 54.0))
    box("Case", (24.0, 1.5, 17.0), at, black, fr, rot=turn, bevel=0.3)
    box("Speaker", (23.2, 0.3, 3.3), at + tilt @ Vector((0, -0.72, -6.5)), grain(principled("Cloth", (0.17, 0.17, 0.18), 0.85), 12, 0.5), fr, rot=turn, bevel=0.1)
    picture(23.0, 12.6, at + tilt @ Vector((0, -0.77, 1.75)), turn, fr)
    return fr


# ---------------------------------------------------------------------------
# rower: a long rail with a polished top and a grey seat on it, footrests at the knee, the rail climbing to a
# round fan housing with a ring grille, a monitor on an arm over it. X across; Y along it, the fan end +Y; Z up.
def build_rower():
    fr = root("rower", (0, 0, math.radians(-73)))                # turned so the fan end comes toward the viewer
    fr.location = (0, 0, -18)
    paint = principled("Paint", (0.225, 0.23, 0.242), 0.34, 0.25)
    black = principled("Black", (0.16, 0.162, 0.17), 0.34)
    slate = principled("Slate", (0.245, 0.255, 0.27), 0.44)
    grey = principled("Seat", (0.42, 0.44, 0.465), 0.48)
    navy = principled("Navy", (0.09, 0.20, 0.32), 0.42)
    steel = principled("Steel", (0.80, 0.81, 0.83), 0.22, 1.0)
    white = principled("Roller", (0.86, 0.87, 0.88), 0.4)
    void = principled("Void", (0.012, 0.012, 0.014), 0.8)
    mesh = grain(principled("Mesh", (0.62, 0.635, 0.66), 0.45, 0.3), 5, 0.6, 0.05)

    # the rail, its back leg and foot
    box("Rail", (2.9, 55, 4.7), (0, -25.0, 11.1), paint, fr, bevel=0.22)
    box("Track", (2.6, 54, 0.3), (0, -25.2, 13.5), steel, fr, bevel=0.1, seg=2)
    box("EndCap", (3.4, 1.8, 5.2), (0, -52.4, 11.2), black, fr, bevel=0.35)
    box("BackLeg", (2.6, 2.6, 8.4), (0, -51.0, 5.4), paint, fr, bevel=0.2)
    bar("Brace", (-49.6, 2.0), (-44.8, 9.4), (2.4, 1.8), 0, paint, fr, bevel=0.2)
    box("BackFoot", (18, 2.4, 1.9), (0, -50.6, 1.3), paint, fr, bevel=0.25)
    for sx in (-1, 1):
        box("FootEnd", (3.0, 2.8, 2.4), (sx * 9.0, -50.6, 1.3), black, fr, bevel=0.35)

    def seat(x, y, z):
        u, v = x / 6.2, (y + 28) / 4.6
        plan = extrude(np.maximum(np.abs(x) - 6.2, np.abs(y + 28) - 4.6 + 0.55 * np.clip(1 - (u * 1.7) ** 2, 0, 1) * (v > 0)), 0 * z, 9, 1.3)
        lift = 0.95 * np.abs(u) ** 2.4 + 0.55 * np.exp(-(u / 0.26) ** 2) * np.clip(-v, 0, 1) + 0.28 * v * v - 0.35
        t = z - 16.1
        return np.hypot(np.maximum(plan + 0.5, 0), np.maximum(np.maximum(t - lift - 0.45, -t - 1.0), 0)) - 0.5 + np.minimum(np.maximum(plan + 0.5, np.maximum(t - lift - 0.45, -t - 1.0)), 0)

    solid("Seat", seat, (-7.0, -33.4, 14.0), (7.0, -22.6, 18.6), 0.07, grey, fr)
    box("Carriage", (4.4, 5.0, 1.6), (0, -28, 13.0), black, fr, bevel=0.3)
    for y in (-30.6, -25.4):
        tube("SeatRoller", [(-2.6, y, 14.1), (2.6, y, 14.1)], 0.62, white, fr)

    # the knee: the climbing rail, and a footrest each side with its heel cup and strap
    lo, hi = (1.0, 10.4), (29.0, 19.6)
    bar("Climb", lo, hi, (2.9, 4.7), 0, paint, fr, bevel=0.22)
    for sx in (-1, 1):
        x0, x1 = sorted((sx * 6.5, sx * 7.3))
        prism("Side", [(-9.0, 2.8), (4.6, 15.2), (6.2, 10.0), (4.0, 5.4)], x0, x1, slate, fr, bevel=0.35)
        bar("Plate", (-8.2, 3.7), (4.4, 15.0), (5.4, 0.8), sx * 4.3, slate, fr, bevel=0.25)
        bar("Heel", (-8.0, 3.4), (-10.4, 6.6), (4.8, 0.7), sx * 4.3, slate, fr, bevel=0.3)
        strap = arc_block("Strap", -0.9, 0.9, 2.35, 2.65, math.pi, math.tau, black, fr, bevel=0.1)
        strap.location, strap.rotation_euler = (sx * 4.3, 0.6, 11.6), (math.radians(-48), 0, 0)
    prism("Under", [(-3.0, 7.0), (3.4, 12.6), (5.8, 9.8), (3.8, 5.8)], -6.4, 6.4, black, fr, bevel=0.3)

    # the handle on its hook, and the chain up to the fan
    tube("Grip", bend([(-9.0, 6.6, 17.4), (-4.0, 7.6, 17.7), (4.0, 7.6, 17.7), (9.0, 6.6, 17.4)], 2.0), 0.72, navy, fr)
    tube("GripMid", [(-3.4, 7.6, 17.7), (3.4, 7.6, 17.7)], 0.82, black, fr)
    box("Hook", (3.6, 2.4, 3.4), (0, 8.4, 16.2), black, fr, rot=(18, 0, 0), bevel=0.4)
    tube("Chain", [(0, 8.0, 17.8), (0, 27.0, 22.6)], 0.2, steel, fr)

    # the fan: two shells with a mesh band between them, clips across the band, and the ring grille
    hub = (36.0, 22.0)

    def spun(name, prof, mat, steps=160):
        ob = revolve(name, prof, mat, fr, steps=steps)
        ob.location, ob.rotation_euler = (0, *hub), (0, math.radians(90), 0)
        return ob

    shell = [(9.7, 1.3), (10.15, 1.35), (10.3, 1.6), (10.3, 2.6), (10.15, 3.3), (9.6, 3.9), (8.9, 4.1), (8.2, 4.12), (8.05, 3.95), (7.9, 3.95), (7.75, 4.15), (7.5, 4.2),
             (6.4, 3.65), (6.2, 3.5), (6.2, 2.0)]
    spun("Near", shell, black)
    spun("Far", [(r, -x) for r, x in shell] + [(0, -2.0)], black)
    spun("Band", [(10.15, -1.4), (10.15, 1.4)], mesh)
    spun("Inside", [(0, 1.6), (6.3, 1.6)], void)
    for i in range(12):
        r = 1.25 + i * 0.42
        spun("Ring", [(r - 0.10, 3.1), (r + 0.10, 3.1), (r + 0.10, 3.5), (r - 0.10, 3.5), (r - 0.10, 3.1)], black, steps=96)
    for k in range(4):
        box("Spoke", (0.2, 12.4, 0.16), (3.2, *hub), black, fr, rot=(22 + 45 * k, 0, 0), bevel=0.04, seg=1)
    spun("Boss", [(0, 3.75), (0.85, 3.75), (1.0, 3.6), (1.0, 3.0)], slate, steps=64)
    for deg in (48, -32, 112, 172, 250):
        a = math.radians(deg + 90)
        clip = arc_block("Clip", -2.2, 2.5, 9.9, 10.85, a - 0.13, a + 0.13, black, fr, bevel=0.2)
        clip.location, clip.rotation_euler = (0, *hub), (0, math.radians(90), 0)

    # the front legs and foot, with its wheels
    box("Shoulder", (6.4, 4.6, 5.4), (0, 47.2, 25.0), black, fr, rot=(-24, 0, 0), bevel=0.5)
    bar("FrontLeg", (46.8, 24.0), (44.4, 2.2), (2.8, 1.7), 0, paint, fr, bevel=0.2)
    bar("MidLeg", (37.0, 13.0), (43.2, 2.2), (2.8, 1.7), 0, paint, fr, bevel=0.2)
    box("FrontFoot", (20, 2.6, 2.2), (0, 44.0, 1.7), paint, fr, bevel=0.25)
    for sx in (-1, 1):
        box("FrontEnd", (3.4, 3.2, 2.7), (sx * 10.4, 44.0, 1.8), black, fr, bevel=0.4)
        wheel = revolve("Wheel", [(0, -0.6), (1.4, -0.6), (1.6, -0.4), (1.6, 0.4), (1.4, 0.6), (0, 0.6)], black, fr, steps=64)
        wheel.location, wheel.rotation_euler = (sx * 8.0, 46.2, 1.9), (0, math.radians(90), 0)

    # the monitor, its back to the viewer, on an arm from the top of the fan
    bar("Neck", (28.6, 29.0), (25.2, 33.0), (2.2, 2.2), 0, black, fr, bevel=0.3)
    bar("Mast", (27.4, 30.6), (20.6, 40.6), (2.0, 1.9), 0, paint, fr, bevel=0.25)
    tube("Pin", [(-1.9, 20.6, 40.8), (1.9, 20.6, 40.8)], 0.9, black, fr)
    tube("Tray", bend([(-3.2, 24.2, 35.2), (-3.2, 19.8, 34.2), (3.2, 19.8, 34.2), (3.2, 24.2, 35.2)], 0.8), 0.4, black, fr)
    box("Monitor", (8.4, 1.5, 6.6), (0, 19.6, 44.8), black, fr, rot=(6, 0, 0), bevel=0.35)
    box("Battery", (5.0, 1.4, 4.0), (0, 20.9, 44.0), slate, fr, rot=(6, 0, 0), bevel=0.35)
    return fr


# ---------------------------------------------------------------------------
# treadmill: a low fluted deck between two V-shaped stands, the rear leg of each V maple and the
# front one dark bronze, handrails across their tops, a bronze control hoop and a thin screen on an
# arm. Looks like a NordicTrack Ultra 1. Inches; X across, Y along the belt (front +Y), Z up.
def wood(name, light, dark, lean):
    """Straight-grained timber, the grain running up a leg that leans `lean` degrees from upright."""
    m = principled(name, light, 0.42)
    nt = m.node_tree
    b = next(n for n in nt.nodes if n.type == "BSDF_PRINCIPLED")
    tc, turn, fine, broad, mix, ramp = (nt.nodes.new(t) for t in (
        "ShaderNodeTexCoord", "ShaderNodeVectorRotate", "ShaderNodeTexNoise", "ShaderNodeTexNoise",
        "ShaderNodeMath", "ShaderNodeValToRGB"))
    turn.rotation_type = "X_AXIS"
    turn.inputs["Angle"].default_value = math.radians(-lean)
    nt.links.new(tc.outputs["Object"], turn.inputs["Vector"])
    for tex, scale, detail in ((fine, (5.0, 5.0, 0.12), 4), (broad, (0.7, 0.7, 0.035), 2)):
        mp = nt.nodes.new("ShaderNodeMapping")
        mp.inputs["Scale"].default_value = scale
        nt.links.new(turn.outputs["Vector"], mp.inputs["Vector"])
        nt.links.new(mp.outputs["Vector"], tex.inputs["Vector"])
        tex.inputs["Scale"].default_value, tex.inputs["Detail"].default_value = 1.0, detail
    mix.operation = "MULTIPLY_ADD"
    mix.inputs[1].default_value = 0.4
    scaled = nt.nodes.new("ShaderNodeMath")
    scaled.operation = "MULTIPLY"
    scaled.inputs[1].default_value = 0.6
    nt.links.new(broad.outputs[0], scaled.inputs[0])
    nt.links.new(fine.outputs[0], mix.inputs[0])
    nt.links.new(scaled.outputs[0], mix.inputs[2])
    nt.links.new(mix.outputs[0], ramp.inputs["Fac"])
    els = ramp.color_ramp.elements
    els[0].position, els[0].color = 0.36, (*lin(dark), 1)
    els[1].position, els[1].color = 0.60, (*lin(light), 1)
    nt.links.new(ramp.outputs["Color"], b.inputs["Base Color"])
    return m


def build_treadmill():
    fr = root("treadmill")
    bronze = principled("DarkBronze", (0.27, 0.245, 0.23), 0.38, 0.55)
    black = principled("Black", (0.09, 0.085, 0.085), 0.42)
    core = principled("Core", (0.035, 0.035, 0.038), 0.7)
    flute = principled("Flute", (0.17, 0.16, 0.155), 0.34, 0.5)
    belt = principled("Belt", (0.115, 0.115, 0.125), 0.72)
    brass = principled("Brass", (0.66, 0.50, 0.36), 0.30, 0.9)
    glow = principled("Glow", (1.0, 0.66, 0.34), 0.5, emit=((1.0, 0.56, 0.24), 0.85))
    maple = wood("Maple", (0.90, 0.70, 0.47), (0.76, 0.53, 0.31), 23)
    slat = wood("Slat", (0.74, 0.55, 0.37), (0.56, 0.38, 0.24), -21)

    # the deck: the belt round its rear roller, then the flush motor cover
    wrap = [(-35.0 - 1.7 * math.sin(math.pi * k / 16), 8.4 + 1.7 * math.cos(math.pi * k / 16)) for k in range(17)]
    prism("Belt", [(17.5, 10.1), *wrap, (17.5, 6.7)], -11, 11, belt, fr, bevel=0.05, seg=1)
    box("Cover", (22.2, 18.4, 3.6), (0, 27.0, 8.7), black, fr, bevel=0.5)
    box("Seam", (22.2, 0.35, 0.3), (0, 17.6, 10.2), brass, fr, bevel=0.1)
    box("RearBeam", (23, 2.4, 2.6), (0, -35.2, 4.6), flute, fr, bevel=0.6)
    box("Under", (22, 66, 2.0), (0, 0, 5.4), core, fr)
    for sx in (-1, 1):
        # each side: a dark core, fluted on top and in two bands down the side, a warm light in the gap
        box("Side", (4.0, 71, 6.8), (sx * 13.2, 0, 6.8), core, fr, bevel=0.2)
        for i in range(5):
            box("TopFlute", (0.62, 71, 0.5), (sx * (11.6 + i * 0.80), 0, 10.3), flute, fr, bevel=0.16)
        for z in (9.75, 9.0, 8.25, 7.5, 5.3, 4.55, 3.8):
            box("SideFlute", (0.6, 71, 0.56), (sx * 15.25, 0, z), flute, fr, bevel=0.17)
        box("Glow", (0.2, 69, 0.26), (sx * 15.22, 0, 6.4), glow, fr, bevel=0.05, seg=1)
        # the end blocks lean out toward the floor
        x0, x1 = sorted((sx * 11.2, sx * 15.9))
        prism("RearCap", [(-36.4, 11.0), (-33.0, 11.0), (-35.0, 2.8), (-38.6, 2.8)], x0, x1, black, fr, bevel=0.55)
        prism("FrontCap", [(34.6, 10.9), (36.2, 10.9), (37.4, 3.0), (35.6, 3.0)], x0, x1, black, fr, bevel=0.4)
        wheel = revolve("Wheel", [(0, -0.6), (1.2, -0.6), (1.3, -0.4), (1.3, 0.4), (1.2, 0.6), (0, 0.6)], core, fr, steps=48)
        wheel.location, wheel.rotation_euler = (sx * 14.2, -26, 1.5), (0, math.radians(90), 0)
        prism("Fork", [(-27.2, 1.0), (-24.8, 1.0), (-19, 3.6), (-29, 3.6)], *sorted((sx * 12.0, sx * 13.7)), core, fr, bevel=0.2)
    box("FrontPanel", (22, 1.2, 7), (0, 36.0, 7.0), black, fr, bevel=0.4)
    box("Plinth", (27, 11, 2.6), (0, 28, 1.7), core, fr, bevel=0.5)

    for sx in (-1, 1):
        x0, x1 = sorted((sx * 16.1, sx * 19.7))
        # the V: a maple leg leaning to the rear, a bronze one to the front, both widest at the floor
        prism("RearLeg", [(-5.2, 40.8), (0.2, 40.8), (17.6, 0), (6.6, 0)], x0, x1, maple, fr, bevel=1.3, seg=8, long=30)
        prism("FrontLeg", [(14.1, 9.0), (25.6, 41), (31.4, 41), (24.2, 0), (17.9, 0)], x0, x1, bronze, fr, bevel=0.6, seg=5, long=30)
        # reeded timber down the inside of the front leg
        p0, p1 = Vector((14.4, 10.2)), Vector((25.2, 40.3))
        mid, run = (p0 + p1) / 2, p1 - p0
        for i in range(5):
            box("Reed", (0.52, 0.9, run.length), (sx * 17.9 + (i - 2) * 0.64, mid.x, mid.y), slat, fr,
                rot=(-math.degrees(math.atan2(run.x, run.y)), 0, 0), bevel=0.2)
        prism("Handrail", [(-5.5, 40.3), (-5.6, 42.5), (32.0, 43.2), (31.6, 40.7)], x0 - 0.1, x1 + 0.1, black, fr, bevel=0.75, seg=6)

    # between the handrails: a crossbar and tray, the brass hoop, and the lever standing on it
    box("Crossbar", (33, 3.4, 1.9), (0, 29.2, 42.0), black, fr, bevel=0.7)
    box("Tray", (24, 6.5, 1.0), (0, 25.4, 41.9), bronze, fr, bevel=0.4)
    for sx in (-1, 1):
        cup = revolve("Cup", [(1.5, 0), (2.1, 0), (2.1, 0.5), (1.5, 0.5), (1.5, 0)], maple, fr, steps=64)
        cup.location = (sx * 8.4, 25.4, 42.3)
    hoop = fillet([(-16.2, 27.5), (-12.0, 17.0), (12.0, 17.0), (16.2, 27.5)], [4.5, 4.5])
    tube("Hoop", [(x, y, 42.6) for x, y in hoop], 0.85, brass, fr)
    for sx in (-1, 1):
        tube("LeverArm", [(sx * 1.3, 17.0, 42.8), (sx * 1.3, 18.8, 46.6)], 0.5, brass, fr)
    arc = [(0.8 * math.cos(a), 5.0 + 0.8 * math.sin(a)) for a in (math.radians(9 * k) for k in range(11))]
    lever = revolve("Lever", [(r, z) for r, z in reversed(arc)] + [(r, -z) for r, z in arc], brass, fr, steps=48)
    lever.location, lever.rotation_euler = (0, 18.8, 46.8), (0, math.radians(90), 0)

    # the screen, tilted back and turned a little to the viewer
    box("Arm", (3.0, 1.1, 13), (0, 27.6, 47.6), bronze, fr, rot=(20, 0, 0), bevel=0.35)
    turn = (-10, 0, 14)
    out = Euler([math.radians(a) for a in turn]).to_matrix() @ Vector((0, -1, 0))
    at = Vector((0, 24.6, 57.2))
    box("Bezel", (22.4, 1.1, 13.2), at, black, fr, rot=turn, bevel=0.4)
    picture(21.4, 12.2, at + out * 0.57, turn, fr)
    return fr


# ---------------------------------------------------------------------------
if wanted("roller"):
    fr = build_roller()
    render("roller", fr, -36.0, -2.0, 1.0, dist=34)
    delete_tree(fr)
if wanted("theragun"):
    fr = build_theragun()
    render("theragun", fr, -36.0, -10.0, 1.0, dist=44)
    delete_tree(fr)
if wanted("bike"):
    fr = build_bike()
    render("bike", fr, -42.0, 3.0, 3.0, side=-1, dist=170)
    delete_tree(fr)
if wanted("rower"):
    fr = build_rower()
    render("rower", fr, -52.0, 9.0, 3.8, side=-1, dist=190)
    delete_tree(fr)
if wanted("treadmill"):
    fr = build_treadmill()
    render("treadmill", fr, -52.0, 13.0, 3.4, side=-1, dist=260)
    delete_tree(fr)

with open(os.path.join(OUT, "meta_raw.json"), "w") as f:
    json.dump(meta, f, indent=1)
print("done", len(meta), "renders")

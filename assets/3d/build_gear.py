"""Qala equipment renders: the foam roller, the Theragun and the treadmill.

Run headless:

    blender -b -P assets/3d/build_gear.py -- --out /tmp/qala-gear [--only roller,theragun,treadmill] [--samples 96] [--size 768]

Each object is built from scratch in code (1 Blender unit = 1 inch), from the
owner's own product photos (the treadmill from NordicTrack's Ultra 1), and rendered once from a three-quarter view into a
transparent PNG with its own camera fitted to its bounding box.
`pack_gear.py` trims and shrinks them into `apps/web/public/gear/`.

These are looks-like models: the shape, proportions, colours and the features
that make each one read as itself (the roller's raised grid blocks and lime core,
the Theragun's triangle handle and ball head, the treadmill's V-shaped maple
and bronze stands). Brand names and logos are left off, as the QALA plates did with
the bar maker's.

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


# ---------------------------------------------------------------------------
# foam roller: a 13 x 5.5 inch black grid roller with a lime core, the lime end toward the viewer.
# Built along local Z, then turned so Z is world X.
def build_roller():
    fr = root("roller", (0, math.radians(90), 0))
    L = 6.5
    foam = principled("Foam", (0.085, 0.085, 0.095), 0.62)
    lime = principled("Core", (0.72, 0.89, 0.06), 0.42)
    RB, RT = 2.45, 2.75                                          # groove floor, raised tops

    def ring(z0, z1, c=0.07):
        return [(RB, z0), (RT - c, z0), (RT, z0 + c), (RT, z1 - c), (RT - c, z1), (RB, z1)]

    revolve("Floor", [(0, -L), (RB, -L), (RB, L - 0.5), (0, L - 0.5)], foam, fr)
    revolve("EndLeft", ring(-L, -L + 0.4) + [(0, -L + 0.4)], foam, fr)
    revolve("EndRight", [(2.40, L - 0.4), (RT - 0.07, L - 0.4), (RT, L - 0.33), (RT, L - 0.07), (RT - 0.07, L),
                         (2.38, L), (2.30, L - 0.07), (2.30, L - 0.3)], foam, fr)
    revolve("Core", [(0, L - 0.32), (2.30, L - 0.32)], lime, fr)
    revolve("CoreRim", [(2.30, L - 0.32), (2.30, L - 0.30), (1.95, L - 0.30)], foam, fr)
    # raised rings: the narrow ridges, from the left end to the right
    for z0, z1 in [(-5.9, -5.6), (-5.35, -5.05), (-4.8, -4.5),
                   (-2.7, -2.4), (-2.15, -1.85), (-1.6, -1.3), (-1.05, -0.75), (-0.5, -0.2),
                   (3.15, 3.45), (3.7, 4.0), (4.25, 4.55), (4.8, 5.1), (5.35, 5.65)]:
        revolve("Ridge", ring(z0, z1), foam, fr, steps=96)
    # the big grid blocks, round the circumference with gaps between them
    for z0, z1, count, gap in [(-4.25, -3.0, 8, 0.13), (-0.0, 2.95, 7, 0.14)]:
        span = math.tau / count
        for i in range(count):
            arc_block("Block", z0, z1, RB - 0.02, RT, i * span + gap / 2, (i + 1) * span - gap / 2, foam, fr)
    return fr


# ---------------------------------------------------------------------------
# Theragun: a rounded-triangle handle, a round motor boss at the top right, a stem and a ball head.
# Measured off the photo at 58 px to the inch; X right, Z up, the face toward -Y.
def build_theragun():
    fr = root("theragun")
    body = principled("Body", (0.085, 0.29, 0.42), 0.50)
    dark = principled("Head", (0.075, 0.07, 0.085), 0.50)
    rod = principled("Rod", (0.03, 0.03, 0.035), 0.35, 0.8)

    def pt(px, py):
        return ((px - 225) / 58, -(py - 190) / 58)

    A, B, C = pt(32, 91), pt(146, 299), pt(365, 91)
    tri = fillet([A, B, C, A, B], [0.80, 0.80, 1.05])      # corners B, C, A
    ring = tri[1:-1]
    cu = bpy.data.curves.new("Handle", "CURVE")
    cu.dimensions, cu.bevel_depth, cu.bevel_resolution, cu.use_fill_caps = "3D", 0.50, 10, False
    s = cu.splines.new("POLY")
    s.points.add(len(ring) - 1)
    for p, (x, z) in zip(s.points, ring):
        p.co = (x, 0.0, z, 1.0)
    s.use_cyclic_u = True
    h = link(bpy.data.objects.new("Handle", cu), body, fr)
    h.scale = (1.0, 1.4, 1.0)                              # a deeper section than it is wide
    # the motor boss: a short cylinder facing the viewer, a hair proud of the handle
    cx, cz = pt(338, 138)
    boss = revolve("Boss", [(0, 0.88), (0.80, 0.88), (0.86, 0.83), (0.89, 0.83), (0.95, 0.76), (0.95, -0.60), (0, -0.60)], body, fr)
    boss.location, boss.rotation_euler = (cx, 0, cz), (math.radians(90), 0, 0)
    # stem
    sx, _ = pt(362, 0)
    stem = revolve("Stem", [(0, 1.2), (0.47, 1.2), (0.47, -1.18), (0.40, -1.30), (0, -1.33)], body, fr)
    stem.location = (sx, 0, pt(0, 215)[1])
    # rod and ball head
    top = pt(0, 288)[1]
    revolve("Rod", [(0, top + 0.1), (0.13, top + 0.1), (0.13, top - 0.45), (0, top - 0.45)], rod, fr).location = (sx, 0, 0)
    ball = revolve("Ball", [(0, -2.16), (0.62, -2.16), (0.70, -2.20), (0.78, -2.50), (0.76, -2.75), (0.62, -3.10), (0.35, -3.30), (0, -3.34)],
                   dark, fr)
    ball.location = (sx, 0, 0)
    return fr


# ---------------------------------------------------------------------------
# treadmill: a low fluted deck between two V-shaped stands, the rear leg of each V maple and the
# front one dark bronze, handrails across their tops, a bronze control hoop and a thin screen on an
# arm. Looks like a NordicTrack Ultra 1. Inches; X across, Y along the belt (front +Y), Z up.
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
    screen = principled("Screen", (0.01, 0.01, 0.012), 0.12)
    nt = screen.node_tree
    b, tex = next(n for n in nt.nodes if n.type == "BSDF_PRINCIPLED"), nt.nodes.new("ShaderNodeTexImage")
    tex.image = scenery()
    nt.links.new(tex.outputs["Color"], b.inputs["Emission Color"])
    b.inputs["Emission Strength"].default_value = 0.95
    me = bpy.data.meshes.new("Picture")
    me.from_pydata([(-10.7, 0, -6.1), (10.7, 0, -6.1), (10.7, 0, 6.1), (-10.7, 0, 6.1)], [], [(0, 1, 2, 3)])
    for loop, uv in zip(me.uv_layers.new().data, ((0, 0), (1, 0), (1, 1), (0, 1))):
        loop.uv = uv
    pic = link(bpy.data.objects.new("Picture", me), screen, fr)
    pic.location, pic.rotation_euler = at + out * 0.57, [math.radians(a) for a in turn]
    return fr


# ---------------------------------------------------------------------------
if wanted("roller"):
    fr = build_roller()
    render("roller", fr, -35.0, 15.0, 1.0)
    delete_tree(fr)
if wanted("theragun"):
    fr = build_theragun()
    render("theragun", fr, -12.0, 9.0, 1.0)
    delete_tree(fr)
if wanted("treadmill"):
    fr = build_treadmill()
    render("treadmill", fr, -52.0, 13.0, 3.4, side=-1, dist=260)
    delete_tree(fr)

with open(os.path.join(OUT, "meta_raw.json"), "w") as f:
    json.dump(meta, f, indent=1)
print("done", len(meta), "renders")

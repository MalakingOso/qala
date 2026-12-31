"""The runner's body, `runner_body.npz`: a lean, muscular man from MPFB, whose MakeHuman assets are CC0.

    blender -b --factory-startup -P assets/3d/build_body.py -- /tmp/body.blend

Needs the MPFB extension (2.0.18). Writes /tmp/body.blend to look at and /tmp/body.npz, which goes to
`assets/3d/runner_body.npz`: points, faces, bone weights and resting joints, facing +x.
"""
import bpy, sys, os, re
import numpy as np
bpy.ops.preferences.addon_enable(module="bl_ext.user_default.mpfb")
from bl_ext.user_default.mpfb.services.humanservice import HumanService
from bl_ext.user_default.mpfb.services.targetservice import TargetService
from bl_ext.user_default.mpfb.services.locationservice import LocationService
for o in list(bpy.data.objects): bpy.data.objects.remove(o)
b = HumanService.create_human(detailed_helpers=True, extra_vertex_groups=True, macro_detail_dict=dict(
    gender=1., age=.52, muscle=.90, weight=.28, proportions=.95, height=.57, cupsize=.5, firmness=.5,
    race=dict(asian=.33, caucasian=.33, african=.34)))
T = LocationService.get_mpfb_data("targets")
for n, w in {"torso/torso-vshape-incr": .30, "torso/torso-muscle-pectoral-incr": .25, "torso/torso-muscle-dorsi-incr": .10,
             "stomach/stomach-tone-incr": .8, "buttocks/buttocks-volume-incr": .10, "pelvis/pelvis-tone-incr": .5,
             "torso/measure-waist-circ-decr": .0, "neck/neck-scale-horiz-incr": .25,
             **{f"{p}/{s}-{t}": w for s in "lr" for p, t, w in (
                 ("arms", "upperarm-shoulder-muscle-incr", .20), ("arms", "upperarm-muscle-incr", .15), ("arms", "lowerarm-muscle-incr", .20),
                 ("legs", "upperleg-muscle-incr", .20), ("legs", "lowerleg-muscle-incr", .22), ("legs", "upperleg-fat-decr", .15))}}.items():
    TargetService.load_target(b, os.path.join(T, n + ".target.gz"), weight=w)
rig = HumanService.add_builtin_rig(b, "default")
TargetService.bake_targets(b)

# drop the helper geometry
import bmesh
gi = b.vertex_groups["body"].index
bm = bmesh.new(); bm.from_mesh(b.data); dl = bm.verts.layers.deform.active
bmesh.ops.delete(bm, geom=[v for v in bm.verts if gi not in v[dl]], context="VERTS"); bm.to_mesh(b.data); bm.free()
for m in list(b.modifiers):
    if m.type == "MASK": b.modifiers.remove(m)

# deepen the muscle relief: push each point away from a smoothed copy of the body
me = b.data; n = len(me.vertices)
V = np.empty(n * 3); me.vertices.foreach_get("co", V); V = V.reshape(-1, 3)
E = np.array([e.vertices[:] for e in me.edges]); deg = np.bincount(E.ravel(), minlength=n)[:, None]
def smooth(X, k):
    for _ in range(k):
        S = np.zeros_like(X); np.add.at(S, E[:, 0], X[E[:, 1]]); np.add.at(S, E[:, 1], X[E[:, 0]]); X = X * .5 + S / deg * .5
    return X
W = np.zeros((n, 1)); names = [g.name for g in b.vertex_groups]
amount = dict(upperleg=1.7, lowerleg=1.7, spine=1., clavicle=.8, shoulder01=1.2, upperarm=1.6, lowerarm=1.4, wrist=1.4, metacarpal=1.5, finger=1.2, breast=.6, pelvis=.3, neck=.3)
for v in me.vertices:
    W[v.index] = min(1.7, sum(g.weight * next((a for k, a in amount.items() if names[g.group].startswith(k)), 0) for g in v.groups))
W = smooth(W, 6)
V = V + W * (.9 * (V - smooth(V, 8)) + .24 * (smooth(V, 8) - smooth(V, 40)) * np.array([1, 1, .3]))
me.vertices.foreach_set("co", V.ravel()); me.update()
print("DIM", b.dimensions[:], n)
bpy.ops.wm.save_as_mainfile(filepath=sys.argv[-1])

# export: facing +x, one level of subdivision, weights on the bones that matter
bpy.ops.wm.open_mainfile(filepath=sys.argv[-1])
rig = next(o for o in bpy.data.objects if o.type == 'ARMATURE'); b = next(o for o in bpy.data.objects if o.type == 'MESH')
keep = lambda n: "head" if re.match(r"jaw|special|oris|tongue|levator|eye|orbic|temporalis|oculi|risorius", n) else "foot" + n[-2:] if n.startswith("toe") else "spine02" if n.startswith("breast") else n
bones = [x for x in rig.data.bones if keep(x.name) == x.name]; bi = {x.name: i for i, x in enumerate(bones)}
turn = lambda P: np.stack([-P[:, 1], P[:, 0], P[:, 2]], 1)
M = np.array(rig.matrix_world)
place = lambda q: (M[:3, :3] @ np.array(q)) + M[:3, 3]
s = b.modifiers.new("s", "SUBSURF"); s.levels = 1; s.subdivision_type = "CATMULL_CLARK"
for m in b.modifiers: m.show_viewport = m.type == "SUBSURF"
if b.data.shape_keys: b.shape_key_clear()
for o in bpy.data.objects: o.hide_viewport = False; o.hide_set(False)
bpy.context.view_layer.update()
dg = bpy.context.evaluated_depsgraph_get(); dg.update()
me = bpy.data.meshes.new_from_object(b.evaluated_get(dg), preserve_all_data_layers=True, depsgraph=dg)
n = len(me.vertices); V = np.empty(n * 3); me.vertices.foreach_get("co", V)
mw = np.array(b.matrix_world); V = V.reshape(-1, 3) @ mw[:3, :3].T + mw[:3, 3]
F = [p.vertices[:] for p in me.polygons]; F = np.array(F)
W = np.zeros((n, len(bones)), np.float32); gb = [bi.get(keep(g.name)) if g.name in rig.data.bones else None for g in b.vertex_groups]
for v in me.vertices:
    for g in v.groups:
        if gb[g.group] is not None: W[v.index, gb[g.group]] += g.weight
W /= W.sum(1, keepdims=True); top = np.argsort(-W, 1)[:, :5]; tw = np.take_along_axis(W, top, 1); tw /= tw.sum(1, keepdims=True)
np.savez_compressed(os.path.splitext(sys.argv[-1])[0] + ".npz", v=turn(V).astype(np.float32), f=F.astype(np.uint16 if n < 65536 else np.uint32),
    wi=top.astype(np.uint8), w=(tw * 65535).astype(np.uint16), bones=[x.name for x in bones],
    parent=[bi[x.parent.name] if x.parent and x.parent.name in bi else -1 for x in bones],
    head=turn(np.array([place(x.head_local) for x in bones])), tail=turn(np.array([place(x.tail_local) for x in bones])))
print("EXPORT", n, len(F), len(bones), os.path.getsize(os.path.splitext(sys.argv[-1])[0] + ".npz") // 1024, "KB")

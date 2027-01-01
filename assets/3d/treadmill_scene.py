"""The indoor start screen: build_runner.py's runner on build_gear.py's treadmill, as one scene.

    blender -b -P assets/3d/build_runner.py -- --treadmill --out DIR [--az -52] [--size 1000] [--outfits ember,...]
    ... the same again with --tones deep:4E2E1E,... for the skin tint fit

One camera and the treadmill's own studio lights. The app stacks three layers: `still` (the treadmill), `belt_NN`
(the moving belt with the runner's shadow, shared by all outfits) and `{outfit}_run_NN_{base|skin}` (the runner,
with whatever the frame hides cut out). `pack_runner.py --treadmill` packs them. Scene units are metres, the
runner's, so the treadmill and its lights come down from inches.
"""

import math
import os

import bpy
import numpy as np
from mathutils import Matrix, Vector

INCH = .0254
DECK = 10.1                  # the top of the belt, in the treadmill's inches
HIPS_AT = -8.0               # where along the belt the runner's hips are
SPACING = .375               # metres between belt ridges, wide enough that they never seem to run backwards


def gear(here):
    """build_gear.py's studio and builders, without its renders. That file is only read."""
    path = os.path.join(here, "build_gear.py")
    ns = {"__file__": path, "__name__": "gear"}
    exec(compile(open(path).read().split("\nif wanted(")[0], path, "exec"), ns)
    return ns


def planted(R):
    """The right foot over one stride: the phases sampled, whether it is down, and how fast its contact point moves back."""
    line = np.array(R["SOLE_LINE"]).T
    h = .005
    phases = np.arange(0, 1, h)

    def sole(ph):
        ank, pitch, bend = R["pose"]("run", ph % 1)[1][-1]
        at = R["foot_matrix"](ank, pitch)
        pts = [at @ Vector((x, 0, z)) for x, z in zip(*R["toe_bend"](*line, bend))]
        return np.array([p.x for p in pts]), np.array([p.z for p in pts])

    down, speed = [], []
    for ph in phases:
        (x0, z0), (x1, z1) = sole(ph - h / 2), sole(ph + h / 2)
        z = (z0 + z1) / 2
        w = np.exp(-(z - z.min()) / .004)
        down.append(z.min() < .012)
        speed.append(float((w * (x0 - x1)).sum() / w.sum() / h))
    return phases, np.array(down), np.array(speed)


def foot_lock(R):
    """Nudge the ankles while planted so the foot moves at one speed. Returns that speed, metres per stride."""
    phases, down, speed = planted(R)
    v = float(speed[down].mean())
    shift = np.zeros(len(phases))
    for _ in range(3):  # the leg's reach eases the first nudge, so go again
        ran = np.cumsum(np.where(down, speed - v, 0)) * (phases[1] - phases[0])
        shift += np.where(down, ran - ran[down].mean(), 0) + np.where(down, 0, ran[~down].mean() - ran[down].mean())
        R["FOOT_FIX"] = lambda ph, s=shift.copy(): float(np.interp(ph % 1, phases, s, period=1))
        _, _, speed = planted(R)
        print(f"foot lock: {v:.2f} m a stride, off by {np.abs(speed[down] - v).mean() / v:.0%}, nudge up to {np.abs(shift).max() * 100:.1f} cm")
    return v


def ridges(pitch):
    """Thin cross ridges on the belt, `pitch` inches apart. Returns the socket that slides them toward the back."""
    nt = bpy.data.materials["Belt"].node_tree
    b = next(n for n in nt.nodes if n.type == "BSDF_PRINCIPLED")

    def math_(op, a, c=None):
        n = nt.nodes.new("ShaderNodeMath")
        n.operation = op
        for i, value in enumerate((a, c)):
            if isinstance(value, (int, float)):
                n.inputs[i].default_value = value
            elif value is not None:
                nt.links.new(value, n.inputs[i])
        return n.outputs[0]

    tc, xyz, shift = (nt.nodes.new(t) for t in ("ShaderNodeTexCoord", "ShaderNodeSeparateXYZ", "ShaderNodeValue"))
    nt.links.new(tc.outputs["Object"], xyz.inputs["Vector"])
    along = math_("DIVIDE", math_("ADD", xyz.outputs["Y"], shift.outputs[0]), pitch)
    off = math_("MULTIPLY", math_("ABSOLUTE", math_("SUBTRACT", math_("FRACT", along), .5)), pitch)  # inches from a ridge
    ridge = nt.nodes.new("ShaderNodeMapRange")
    ridge.interpolation_type = "SMOOTHSTEP"
    for name, value in (("From Min", .75), ("From Max", .25)):
        ridge.inputs[name].default_value = value
    nt.links.new(off, ridge.inputs["Value"])
    mix = nt.nodes.new("ShaderNodeMix")
    mix.data_type = "RGBA"
    sock = {s.identifier: s for s in mix.inputs}
    nt.links.new(ridge.outputs["Result"], sock["Factor_Float"])
    sock["A_Color"].default_value = b.inputs["Base Color"].default_value
    sock["B_Color"].default_value = (.10, .10, .11, 1)
    nt.links.new(next(s for s in mix.outputs if s.identifier == "Result_Color"), b.inputs["Base Color"])
    bump = nt.nodes.new("ShaderNodeBump")
    bump.inputs["Distance"].default_value = .004
    nt.links.new(ridge.outputs["Result"], bump.inputs["Height"])
    nt.links.new(bump.outputs["Normal"], b.inputs["Normal"])
    return shift.outputs[0]


def blacked_out(path):
    """This card now and then renders a whole material black. Nothing on the runner is that dark over that much of him."""
    img = bpy.data.images.load(path)
    px = np.empty(img.size[0] * img.size[1] * 4, np.float32)
    img.pixels.foreach_get(px)
    bpy.data.images.remove(img)
    px = px.reshape(-1, 4)
    on = px[:, 3] > .98
    return ((px[:, :3].max(1) < .025) & on).sum() > .08 * max(1, on.sum())


def run(R):
    """Build the scene and render the layers. `R` is build_runner.py's globals."""
    opt = R["opt"]
    G = gear(R["HERE"])  # starts an empty scene with the studio sky
    sc = bpy.context.scene
    prefs = bpy.context.preferences.addons["cycles"].preferences
    prefs.compute_device_type = "ONEAPI"
    prefs.get_devices()
    for d in prefs.devices:
        d.use = d.type == "ONEAPI" and opt("device", "") in d.name
    sc.cycles.device = "GPU"
    sc.cycles.samples = int(opt("samples", "96"))
    sc.cycles.seed, sc.cycles.use_animated_seed = 7, False
    sc.cycles.denoising_use_gpu = True
    sc.render.use_persistent_data = False  # nothing carried between renders, so a bad one is not carried either
    sc.render.resolution_x = sc.render.resolution_y = int(opt("size", "1000"))
    R["MATS"].clear()
    R["sc"] = sc

    deck = G["build_treadmill"]()
    G["lights"](3.4, -1)
    travel = foot_lock(R)
    count = max(1, round(travel / SPACING))
    slide = ridges(travel / count / INCH)
    print(f"belt: {count} ridges a stride, {travel / count * 100:.0f} cm apart")

    # the camera is fitted in inches round the treadmill and the room the runner takes, then everything comes to metres
    T = Matrix.Translation((-HIPS_AT * INCH, 0, -DECK * INCH)) @ Matrix.Rotation(-math.pi / 2, 4, "Z") @ Matrix.Scale(INCH, 4)
    me = bpy.data.meshes.new("Room")
    me.from_pydata([tuple(T.inverted() @ Vector((x, y, z))) for x in (-.9, .6) for y in (-.35, .35) for z in (0, 1.85)], [], [])
    room = bpy.data.objects.new("Room", me)
    sc.collection.objects.link(room)
    solid = [c for c in deck.children if c.type in {"MESH", "CURVE"}]
    cam = G["camera"](float(opt("az", "-52")), 13.0, [*solid, room], dist=260)
    bpy.data.objects.remove(room)
    bpy.context.view_layer.update()
    loc, rot, _ = (T @ cam.matrix_world).decompose()
    cam.location, cam.rotation_euler = loc, rot.to_euler()
    for o in [o for o in bpy.data.objects if o.type == "LIGHT"]:
        o.matrix_world = T @ o.matrix_world
        o.data.energy *= INCH * INCH  # the same light on things this much nearer
    deck.matrix_world = T

    belt = next(c for c in solid if c.name.startswith("Belt"))
    R["rig"] = set(bpy.data.objects)
    frames = [int(a) for a in R["FRAMES"].split(",")] if R["FRAMES"] else range(R["N"]["run"])
    tones, out = R["TONES"], R["OUT"]

    def render(name, holdout, runner):
        layer = name.rsplit("_", 1)[-1]
        for o in solid:
            o.is_holdout = o in holdout
        for o in runner:  # `base` is the runner with the skin cut out, `skin` the rest, a tone's name all of it
            o.is_holdout = layer == ("base" if o.get("skin") else "skin")
        path = f"{out}/{name}.png"
        for _ in range(3):
            R["render"](path)
            if not runner or not blacked_out(path):
                return
            print("black frame, rendering it again:", name)
        raise RuntimeError(f"{name} stays black")

    for i, outfit in enumerate(R["OUTFITS"]):
        objs = R["suit_up"](outfit)
        grey = next(n for n in R["skin"]().node_tree.nodes if n.type == "VECT_MATH").inputs[0]
        R["DRAPED"] = R["drape"]("run")
        deck_too = i == 0 and "--nodeck" not in R["argv"]
        if deck_too:
            for o in objs:
                o.hide_render = True
            render("still", [], [])
            for o in objs:
                o.hide_render = False
        for f in frames:
            R["build_body"](outfit, "run", f)
            slide.default_value = travel / R["N"]["run"] * f / INCH
            stem = f"{outfit}_run_{f:02d}"
            if deck_too:
                for o in objs:
                    o.visible_camera = False  # unseen, but it still casts its shadow
                render(f"belt_{f:02d}", [o for o in solid if o is not belt], [])
                for o in objs:
                    o.visible_camera, o.hide_render = True, True
                render(f"bare_{f:02d}", [o for o in solid if o is not belt], [])  # the packer deepens the shadow from this
                for o in objs:
                    o.hide_render = False
            if tones:
                for tone, hexc in tones:
                    grey.default_value = R["lin"](hexc)[:3]
                    render(f"{stem}_true_{tone}", solid, objs)
                grey.default_value = R["lin"](R["NEUTRAL"])[:3]
                continue
            for layer in ("base", "skin"):
                render(f"{stem}_{layer}", solid, objs)
    print("done")

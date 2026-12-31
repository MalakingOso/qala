"""One running stride, `runner_motion.json`, measured from video of real runners.

    python capture_run.py track VIDEO.mp4 track.npy              # 26 points per person per frame (RTMPose, on the CPU)
    python capture_run.py fit track.npy PERSON FIRST LAST PERIOD YAW PITCH out.json
    python capture_run.py blend out.json WEIGHT [out2.json WEIGHT ...] assets/3d/runner_motion.json

Needs rtmlib, onnxruntime, opencv-python-headless, scipy and jax. `fit` explains every frame at once as one
3D stride seen by a slowly moving camera: the stride repeats, the left side does what the right did half a
stride earlier, and each frame finds its own moment in it, so old film with dropped and doubled frames still
works. PERSON is a neck position "x,y@frame" to follow. PERIOD is frames per stride, YAW and PITCH a first guess
at the camera in degrees (0 is square on to the runner's right side, more yaw sees more of the front). `blend`
lines strides up on the legs and averages them; the arms lean on the first.
"""
import json, os, subprocess, sys
os.environ["XLA_FLAGS"] = "--xla_cpu_multi_thread_eigen=false intra_op_parallelism_threads=2"
os.environ["OPENBLAS_NUM_THREADS"] = "4"
import numpy as np


def track(video, out):
    import cv2
    from rtmlib import BodyWithFeet
    model, c, seen, moved, last = BodyWithFeet(mode="performance", backend="onnxruntime", device="cpu"), cv2.VideoCapture(video), [], [], None
    while True:
        ok, f = c.read()
        if not ok: break
        small = f.astype(float).mean(2)[::4, ::4]
        moved.append(last is None or abs(small - last).mean() > 2.5)   # False for a doubled film frame
        last = small
        seen.append(model(f))
    K = np.full((len(seen), max(len(k) for k, _ in seen), 26, 3), np.nan)
    for i, (k, s) in enumerate(seen):
        K[i, :len(k), :, :2], K[i, :len(k), :, 2] = k, s
    np.savez(out, k=K, moved=moved)


def follow(K, person):
    """One person's points through the clip, matched on head and trunk so that runners crossing do not swap."""
    xy, start = person.split("@"); start = int(start); xy = np.array(xy.split(","), float)
    out, core = np.full((len(K), 26, 3), np.nan), [17, 18, 19, 11, 12]
    first = K[start, np.nanargmin(np.linalg.norm(K[start, :, 18, :2] - xy, axis=1))]
    tall = np.linalg.norm(first[18, :2] - first[19, :2])   # neck to hip: how far is too far depends on their size
    for step in (1, -1):
        prev, vel, miss, i = first, np.zeros(2), 0, start
        while 0 <= i < len(K):
            d = np.linalg.norm(K[i][:, core, :2] - (prev[None, core, :2] + vel), axis=2).mean(1)
            d = np.where(np.isfinite(d), d, 1e9); j = d.argmin()
            if d[j] < tall * (.38 + .19 * miss):
                out[i] = K[i, j]; vel = .5 * vel + .5 * (K[i, j, 19, :2] - prev[19, :2]) / (1 + miss); prev = K[i, j]; miss = 0
            else: miss += 1
            i += step
    return out


def blend(args):
    pairs = [(json.load(open(a)), float(w)) for a, w in zip(args[:-1:2], args[1:-1:2])]
    C = [{c: np.array(v) for c, v in d.items()} for d, _ in pairs]; W = [w for _, w in pairs]
    out = []
    for d in C:
        s = min(range(120), key=lambda k: sum(((np.roll(d[c], k) - C[0][c]) ** 2).sum() for c in ("th", "sh")))
        out.append({c: np.roll(v, s) for c, v in d.items()})
    lead = [W[0] + (1 - W[0]) * .625] + [w * .375 for w in W[1:]]
    H = {}
    for c in C[0]:
        F = np.fft.rfft(sum(w * d[c] for w, d in zip(lead if c in ("ua", "uaf", "fa", "faf") else W, out))) / 120
        H[c] = [round(float(F[0].real), 1)] + [[round(float(2 * F[k].real), 1), round(float(-2 * F[k].imag), 1)]
                                               for k in range(1, 5 if c in ("th", "sh", "ft") else 4)]
    json.dump(H, open(args[-1], "w"))


if sys.argv[1] != "fit":
    {"track": lambda a: track(*a), "blend": blend}[sys.argv[1]](sys.argv[2:]); sys.exit()

# ---------------------------------------------------------------- fit
import jax, jax.numpy as jnp
from scipy.optimize import least_squares
jax.config.update("jax_enable_x64", True)
npy, person, f0, f1, period, YAW0, PIT0, out = sys.argv[2:10]
f0, f1, period, YAW0, PIT0 = int(f0), int(f1), float(period), float(YAW0), float(PIT0)
z = np.load(npy); FR = np.arange(len(z["k"]))[f0:f1][z["moved"][f0:f1]]
K = follow(z["k"], person)[FR]
T = len(K); SPAN = FR[-1] - FR[0]; t = (FR - FR[0]) / SPAN * 2 - 1
IDX = np.array([18, 17, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 24, 25, 20, 21])   # neck top, then L,R pairs
P2, C = K[:, IDX, :2], K[:, IDX, 2]
bad = ~np.isfinite(C) | (C < .25); C = np.where(bad, 0, C); P2 = np.where(bad[..., None], 0, P2)
size = np.nanmedian(np.linalg.norm(P2[:, 0] - (P2[:, 8] + P2[:, 9]) / 2, axis=1)) / .52   # pixels per metre-ish
W = np.array([1, .6, 1, 1, 1, 1, .9, .9, .8, .8, 1.2, 1.2, 1.2, 1.2, .8, .8, .8, .8])

# channel: (harmonics, mean prior deg, prior sigma deg). legs/arms for the right side; left is half a cycle later
CH = dict(th=((0,1,2,3,4), 10, 60), thf=((0,1,2), 0, 5), sh=((0,1,2,3,4), -45, 80), shf=((0,1,2), 0, 5), ft=((0,1,2,3,4), 60, 80),
          ua=((0,1,2,3), -15, 60), uaf=((0,1,2), 14, 8), fa=((0,1,2,3), 70, 60), faf=((0,1,2), -12, 12),
          pyaw=((1,3), 0, 5), pobl=((1,3), 0, 4), tyaw=((1,3), 0, 9), tobl=((1,3), 0, 4),
          lean=((0,2), 8, 8), sway=((1,), 0, 3), head=((0,2), 5, 10))
LEN0 = np.array([.45, .44, .055, .17, .50, .26, .29, .26, .095, .185])  # thigh shank heel toe spine headtop uarm farm hipw shw
sl, n = {}, 0
for c, (h, *_ ) in CH.items():
    m = sum(1 if k == 0 else 2 for k in h); sl[c] = slice(n, n + m); n += m
nm = n
sl['len'] = slice(n, n + 10); n += 10
sl['yaw'] = slice(n, n + 4); n += 4
sl['pit'] = slice(n, n + 2); n += 2
sl['rol'] = slice(n, n + 2); n += 2
sl['sca'] = slice(n, n + 5); n += 5
sl['pha'] = slice(n, n + 4); n += 4

sl['jit'] = slice(n, n + T); n += T
def chan(x, c, ph):
    v, i, o = x[sl[c]], 0, 0.
    for k in CH[c][0]:
        if k == 0: o = o + v[i]; i += 1
        else: o = o + v[i] * jnp.cos(2 * jnp.pi * k * ph) + v[i + 1] * jnp.sin(2 * jnp.pi * k * ph); i += 2
    return jnp.deg2rad(o)
def d(a, f, s):
    f = f + 0. * a
    return jnp.stack([jnp.sin(a) * jnp.cos(f), s * jnp.sin(f), -jnp.cos(a) * jnp.cos(f)], -1)
def lat(y, o): return jnp.stack([-jnp.sin(y), jnp.cos(y) * jnp.cos(o), jnp.sin(o)], -1)   # points to the runner's left
def joints(x, ph):
    L = x[sl['len']]
    hips = lat(chan(x, 'pyaw', ph), chan(x, 'pobl', ph)) * L[8]
    up = lambda a, f: jnp.stack([jnp.sin(a) * jnp.cos(f), jnp.sin(f), jnp.cos(a) * jnp.cos(f)], -1)
    neck = up(chan(x, 'lean', ph), chan(x, 'sway', ph)) * L[4]
    sho = lat(chan(x, 'tyaw', ph), chan(x, 'tobl', ph)) * L[9]
    top = neck + up(chan(x, 'head', ph), 0. * ph) * L[5]
    out = {'neck': neck, 'top': top}
    for s, off, nme in ((1., .5, 'l'), (-1., 0., 'r')):
        p = ph + off
        hip = s * hips
        kn = hip + d(chan(x, 'th', p), chan(x, 'thf', p), s) * L[0]
        an = kn + d(chan(x, 'sh', p), chan(x, 'shf', p), s) * L[1]
        fa = chan(x, 'ft', p)
        dn, fw = d(fa - jnp.pi / 2, 0., s), d(fa, 0., s)
        heel = an + dn * .075 - fw * L[2]; toe = an + dn * .075 + fw * L[3]
        S = neck + s * sho - (neck / L[4]) * .045
        el = S + d(chan(x, 'ua', p), chan(x, 'uaf', p), s) * L[6]
        wr = el + d(chan(x, 'fa', p), chan(x, 'faf', p), s) * L[7]
        out.update({nme + k: v for k, v in dict(hip=hip, kn=kn, an=an, heel=heel, toe=toe, sho=S, el=el, wr=wr).items()})
    return out
ORDER = ['neck', 'top', 'lsho', 'rsho', 'lel', 'rel', 'lwr', 'rwr', 'lhip', 'rhip', 'lkn', 'rkn', 'lan', 'ran', 'lheel', 'rheel', 'ltoe', 'rtoe']
tj = jnp.array(t)
GR = jnp.arange(48) / 48
def phase(x): q = x[sl['pha']]; return q[0] + q[1] * tj + q[2] * (tj ** 2 - 1/3) + q[3] * (tj ** 3 - .6 * tj) + x[sl['jit']]
def poly(v): return sum(v[i] * tj ** i for i in range(v.shape[0]))
def project(x):
    J = joints(x, phase(x)); P = jnp.stack([J[k] for k in ORDER], 1)
    y, p, r = jnp.deg2rad(poly(x[sl['yaw']])), jnp.deg2rad(poly(x[sl['pit']])), jnp.deg2rad(poly(x[sl['rol']]))
    # yaw 0 = pure side view from the runner's right; positive = seen a little from the front
    rx, ry, rz = P[..., 0], P[..., 1], P[..., 2]
    y, p, r = y[:, None], p[:, None], r[:, None]
    u = rx * jnp.cos(y) + ry * jnp.sin(y); dep = -rx * jnp.sin(y) + ry * jnp.cos(y)
    v = rz * jnp.cos(p) + dep * jnp.sin(p)
    u, v = u * jnp.cos(r) - v * jnp.sin(r), u * jnp.sin(r) + v * jnp.cos(r)
    s = size * jnp.exp(poly(x[sl['sca']]))[:, None]
    return jnp.stack([u * s, -v * s], -1), s
def place(q, s, P, c):                          # best 2D shift per frame, ignoring outliers
    w = c
    for _ in range(4):
        tr = (w[..., None] * (P - q)).sum(1) / (w.sum(1)[:, None] + 1e-6)
        r2 = ((q + tr[:, None] - P) ** 2).sum(-1) / s ** 2 / .05 ** 2
        w = c / (1 + r2)
    return q + tr[:, None]
swap = np.zeros((T, 2), bool)   # arms, legs swapped by the tracker?
def data():
    P, c = P2.copy(), C.copy()
    for g, ix in ((0, range(2, 8, 2)), (1, range(8, 18, 2))):
        for i in ix:
            m = swap[:, g]; P[m, i], P[m, i + 1] = P2[m, i + 1], P2[m, i]; c[m, i], c[m, i + 1] = C[m, i + 1], C[m, i]
    return P, c
def make(P, c, k=4., ysg=8.):
    P, c = jnp.array(P), jnp.array(c * W)
    pri_mu, pri_sg = [], []
    for ch, (h, mu, sg) in CH.items():
        for kk in h:
            if kk == 0: pri_mu.append(mu); pri_sg.append(sg)
            else: pri_mu += [0, 0]; pri_sg += [sg / kk] * 2
    pri_mu, pri_sg = jnp.array(pri_mu, float), jnp.array(pri_sg, float)
    grid = jnp.arange(48) / 48
    def res(x):
        q, s = project(x); q = place(q, s, P, c)
        e = (q - P) / s[..., None] / .02        # in units of 2 cm
        r2 = (e ** 2).sum(-1); w = jnp.sqrt(jnp.log1p(r2 / k ** 2) * k ** 2 / (r2 + 1e-9))     # robust (Cauchy)
        r = (e * (w * c)[..., None]).ravel()
        pr = (x[:nm] - pri_mu) / pri_sg * 2.
        ln = (x[sl['len']] / LEN0 - 1) / .05 * 3
        cam = jnp.concatenate([x[sl['jit']] / .04, (x[sl['yaw']] - jnp.array([YAW0, 0, 0, 0])) / jnp.array([ysg, 15., 15., 15.]) * 3, x[sl['rol']] / 1.5, (x[sl['pit']] - jnp.array([PIT0, 0])) / jnp.array([3., 3.]) * 2, x[sl['pha']][2:] / .5, x[sl['sca']][1:] / .3])
        kf = jnp.rad2deg(chan(x, 'th', grid) - chan(x, 'sh', grid)); ef = jnp.rad2deg(chan(x, 'fa', grid) - chan(x, 'ua', grid))
        return jnp.concatenate([r, pr, ln, cam, jax.nn.relu(6 - kf) * .5, jax.nn.relu(kf - 140) * .5, jax.nn.relu(35 - ef) * .3, jax.nn.relu(ef - 145) * .3])
    return jax.jit(res), jax.jit(jax.jacfwd(res))
def start(ph0):
    x = np.zeros(n)
    init = dict(th=[15, 40*np.cos(0), 0], sh=[-45, 0, 45], ft=[60, 0, 40], ua=[-15, -40, 0], fa=[75, -40, 0], lean=[8], head=[5], uaf=[14], faf=[-12])
    for c, v in init.items(): x[sl[c]][:len(v)] = v
    x[sl['len']] = LEN0; x[sl['yaw']][0] = YAW0; x[sl['pit']][0] = PIT0
    x[sl['pha']] = [ph0, SPAN / 2 / period, 0, 0]
    return x
if "--start" in sys.argv:
    x = start(float(sys.argv[-1]))
    for k in (60., 15., 4.):   # forgiving at first, then deaf to outliers
        res, jac = make(*data(), k, 3. if k > 20 else 8.)
        r = least_squares(res, x, jac, method="trf", max_nfev=40, x_scale="jac"); x = r.x
    np.savez(f"{out}_{sys.argv[-1]}.npz", x=r.x, cost=r.cost); sys.exit()
ps = [f"{k / 6:.2f}" for k in range(6)]
for p in [subprocess.Popen([sys.executable, *sys.argv, "--start", a]) for a in ps]: p.wait()
R = [dict(np.load(f"{out}_{a}.npz")) for a in ps]
for a in ps: os.remove(f"{out}_{a}.npz")
x = min(R, key=lambda r: r["cost"])["x"]
for it in range(5):
    q, s = map(np.array, project(x)); P, c = data(); q = np.array(place(q, s, P, c)); chg = 0
    for g, ix in ((0, range(2, 8, 2)), (1, range(8, 18, 2))):
        a = b = 0
        for i in ix:
            cc = np.minimum(C[:, i], C[:, i + 1])
            f = lambda A, B: np.log1p((np.linalg.norm(A - B, axis=1) / s[:, 0] / .06) ** 2)
            a = a + cc * (f(q[:, i], P2[:, i]) + f(q[:, i + 1], P2[:, i + 1])); b = b + cc * (f(q[:, i], P2[:, i + 1]) + f(q[:, i + 1], P2[:, i]))
        new = b < a - .15; chg += (new != swap[:, g]).sum(); swap[:, g] = new
    res, jac = make(*data()); r = least_squares(res, x, jac, method='trf', max_nfev=60, x_scale='jac'); x = r.x
    print(f'swaps {swap.sum(0)} changed {chg} cost {r.cost:.0f}', flush=True)
    if not chg and it: break
q, s = map(np.array, project(x)); P, c = data(); q = np.array(place(q, s, P, c))
e = np.linalg.norm(q - P, axis=-1) / s; ok = c > 0
print('median error cm', {k: round(float(np.median(e[:, i][ok[:, i]]) * 100), 1) for i, k in enumerate(ORDER)})
print('lengths', x[sl['len']].round(3)); print('stride frames', SPAN / 2 / x[sl['pha']][1]); print('yaw', x[sl['yaw']].round(1), 'pitch', x[sl['pit']].round(1), 'roll', x[sl['rol']].round(1))
g = jnp.arange(120) / 120
json.dump({c: np.rad2deg(np.array(chan(x, c, g))).round(2).tolist() for c in CH}, open(out, "w"))

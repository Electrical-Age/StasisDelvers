#!/usr/bin/env python3
"""The tower core's model (#180, Baughn: "a modelled cube with handholds and a lot of fiddly bits").

Writes the three block models (stasis_tower = a loose block, stasis_tower_lower / _upper = the two cells of a formed
core), their textures, the blockstate and the item definition. Every side of a cell is one 16x16 picture
(textures/block/stasis_tower_<cell>.png) drawn here; the model's boxes use default UVs, so a box's outward face shows
the part of the picture it stands in front of, whatever its depth. Faces that look along the side use flat material
textures.

  gen_tower_core.py                 write the recommended variant's assets into src/main/resources
  gen_tower_core.py --preview DIR   render preview PNGs of every variant into DIR (no assets written)

Needs pillow and numpy:  nix-shell -p 'python3.withPackages(p: [p.pillow p.numpy])' --run 'python3 script/gen_tower_core.py'
"""
import json, os, random, sys
from PIL import Image

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'src', 'main', 'resources', 'assets', 'stasisdelvers')
NS = 'stasisdelvers:block/'

# palette: the old core's gunmetal, brass edge and cyan band
PLATE = (56, 60, 68)
PLATE_L = (70, 74, 82)
STEEL = (104, 108, 118)
STEEL_H = (136, 140, 150)
STEEL_D = (78, 81, 90)
BRASS = (170, 140, 76)
BRASS_H = (218, 188, 108)
BRASS_D = (120, 98, 54)
COPPER = (184, 106, 62)
COPPER_H = (226, 152, 100)
CYAN = (110, 232, 244)
CYAN_M = (70, 170, 190)
CYAN_D = (40, 104, 122)
DARK = (28, 30, 36)
# the slit shows the tower's state (blockstate glow): 0 dark (off, or a loose block), 1 running, 2 the shield failing
SLIT = {0: ((44, 78, 90), (36, 64, 76), (30, 44, 54)), 1: (CYAN, CYAN_M, CYAN_D), 2: ((255, 184, 72), (214, 132, 44), (120, 72, 26))}
GLOW_NAME = {0: '_dark', 1: '', 2: '_amber'}

# the cells: name -> y bands (plinth top, flange/cap rows) and rung heights
CELLS = {
    'lower': dict(plinth=2, flange_top=True, flange_bottom=False, cap=None, rungs=[4, 8, 12]),
    'upper': dict(plinth=0, flange_top=False, flange_bottom=True, cap=13, rungs=[3, 7, 11]),
    'loose': dict(plinth=2, flange_top=False, flange_bottom=False, cap=13, rungs=[5, 9]),
}
# variants: A rungs on all four sides over a glowing slit; B rungs on two sides, the others a vent wall; C no slit,
# corner grab rails
VARIANTS = {
    'A': dict(slit=True, rung_sides='nsew', title='A: rungs on every side over the glowing slit'),
    'B': dict(slit=False, rung_sides='ns', title='B: rungs north/south, machine sides east/west'),
    'C': dict(slit=True, rung_sides='', corner=True, title='C: grab rails round the corners'),
}
RUNG = (5, 11)       # a rung's span along the side
PIPE = (3, 5)
BOX = (2, 6, 6, 10)  # the junction box on the upper cell: s0, s1, y0, y1
VENT = (11, 14)


def jitter(c, rng, k=0.06):
    f = 1 + rng.uniform(-k, k)
    return tuple(max(0, min(255, int(v * f))) for v in c)


def mid_range(cell):
    c = CELLS[cell]
    y0 = c['plinth'] if c['plinth'] else (1 if c['flange_bottom'] else 0)
    y1 = c['cap'] if c['cap'] is not None else (15 if c['flange_top'] else 16)
    return y0, y1


def picture(cell, kind, variant, glow=1, seed=7):
    """One side of a cell as seen from outside: kind 'rung' (rungs, pipe, hatch) or 'machine' (vents, terminal)."""
    c, v = CELLS[cell], VARIANTS[variant]
    rng = random.Random(seed * 31 + len(cell) + (kind == 'machine'))
    px = {}
    y0, y1 = mid_range(cell)

    def put(s, y, col, k=0.05):
        if 0 <= s < 16 and 0 <= y < 16:
            px[(s, y)] = jitter(col, rng, k)

    for y in range(16):
        for s in range(16):
            put(s, y, PLATE)
    # plate seams
    for y in range(y0, y1):
        put(2, y, DARK, 0.02)
        put(13, y, DARK, 0.02)
    if kind == 'rung':
        if v.get('slit'):
            for y in range(y0, y1):
                bright, mid, edge = SLIT[glow]
                put(6, y, edge, 0.03)
                put(9, y, edge, 0.03)
                put(7, y, bright if (y + (cell == 'upper')) % 4 else mid, 0.03)
                put(8, y, bright if (y + (cell == 'upper')) % 4 else mid, 0.03)
        else:
            for y in range(y0, y1):
                for s in range(6, 10):
                    put(s, y, PLATE_L)
        # the shadow under each rung
        for r in c['rungs']:
            for s in range(RUNG[0], RUNG[1]):
                if (s, r - 1) in px and not (v.get('slit') and s in (7, 8)):
                    put(s, r - 1, DARK, 0.02)
        # the hatch (lower) on the right
        if cell != 'upper':
            for y in range(y0 + 2, min(y1 - 1, y0 + 9)):
                for s in range(11, 13):
                    put(s, y, PLATE_L)
            put(11, y0 + 2, BRASS, 0.02)
            put(12, min(y1 - 2, y0 + 8), BRASS, 0.02)
            put(12, y0 + 5, STEEL_H, 0.02)
    else:
        # a machine side: a wide louvre bank and a terminal plate
        for y in range(y0 + 1, y1 - 1):
            for s in range(4, 12):
                put(s, y, DARK if y % 2 else PLATE_L, 0.03)
        for y in range(y0 + 1, y1 - 1):
            put(3, y, STEEL_D)
            put(12, y, STEEL_D)
        if cell != 'upper':
            for s in range(6, 10):
                put(s, y0 + 1, CYAN_D, 0.02)
            put(7, y0 + 1, CYAN, 0.02)
            put(8, y0 + 1, CYAN, 0.02)
    # vents on the upper right of a rung side
    if kind == 'rung' and cell == 'upper':
        for y in range(4, 11):
            for s in range(VENT[0], VENT[1] - 1):
                put(s, y, STEEL if y % 2 == 0 else DARK, 0.03)
    # corner posts
    for y in range(16):
        for s in (0, 1, 14, 15):
            put(s, y, STEEL_H if s in (0, 15) else STEEL)
    for y in range(y0 + 1, y1, 4):
        put(1, y, BRASS, 0.02)
        put(14, y, BRASS, 0.02)
    # plinth, flange, cap
    for y in range(c['plinth']):
        for s in range(16):
            put(s, y, STEEL_D if y == 0 else STEEL)
        for s in (1, 5, 10, 14):
            put(s, 1, BRASS_D if y == 0 else BRASS, 0.02)
    flange = ([15] if c['flange_top'] else []) + ([0] if c['flange_bottom'] else [])
    for y in flange:
        for s in range(16):
            put(s, y, BRASS if y == 15 else BRASS_D, 0.04)
        for s in (2, 7, 8, 13):
            put(s, y, STEEL_H if y == 15 else STEEL_D, 0.02)
    if c['cap'] is not None:
        for y in range(c['cap'], 16):
            for s in range(16):
                put(s, y, STEEL_H if y == 15 else STEEL)
        for s in range(16):
            put(s, c['cap'], BRASS if s % 4 else BRASS_H, 0.03)
    if kind == 'rung':
        # the pipe up the left; on the upper cell it ends in the junction box
        top = BOX[2] if cell == 'upper' else y1
        if cell != 'loose':
            for y in range(y0, top):
                put(PIPE[0], y, COPPER_H, 0.03)
                put(PIPE[0] + 1, y, COPPER, 0.03)
            for y in range(y0 + 2, top, 5):
                put(PIPE[0], y, BRASS_H, 0.02)
                put(PIPE[0] + 1, y, BRASS, 0.02)
        if cell == 'upper':
            for y in range(BOX[2], BOX[3]):
                for s in range(BOX[0], BOX[1]):
                    edge = s in (BOX[0], BOX[1] - 1) or y in (BOX[2], BOX[3] - 1)
                    put(s, y, STEEL if edge else STEEL_D)
            put(BOX[0] + 1, BOX[3] - 2, CYAN, 0.0)
            put(BOX[0] + 2, BOX[3] - 2, BRASS_H, 0.0)
        if 's' in v['rung_sides'] or v.get('corner'):
            pass
        for r in c['rungs']:
            for s in range(RUNG[0], RUNG[1]):
                put(s, r, BRASS_H if s not in (RUNG[0], RUNG[1] - 1) else BRASS, 0.03)
    if v.get('corner'):
        # grab rails wrap the corners: a brass bar across each post at rung height
        for r in c['rungs']:
            for s in (0, 1, 2, 13, 14, 15):
                put(s, r, BRASS_H if s in (0, 15) else BRASS, 0.03)
    im = Image.new('RGBA', (16, 16))
    for (s, y), col in px.items():
        im.putpixel((s, 15 - y), col + (255,))
    return im


def flat(col, seed, spots=()):
    rng = random.Random(seed)
    im = Image.new('RGBA', (16, 16))
    for y in range(16):
        for x in range(16):
            im.putpixel((x, y), jitter(col, rng, 0.07) + (255,))
    for x, y, c in spots:
        im.putpixel((x, y), c + (255,))
    return im


def top_picture():
    """The core's top: a plate with the mast's socket ring and bolts."""
    rng = random.Random(3)
    im = Image.new('RGBA', (16, 16))
    for y in range(16):
        for x in range(16):
            d = max(abs(x - 7.5), abs(y - 7.5))
            col = STEEL
            if d > 7:
                col = STEEL_H
            elif 4 < d < 6:
                col = BRASS
            elif d < 2:
                col = CYAN_M
            elif d < 4:
                col = PLATE
            im.putpixel((x, y), jitter(col, rng, 0.05) + (255,))
    for x, y in ((1, 1), (14, 1), (1, 14), (14, 14)):
        im.putpixel((x, y), BRASS_H + (255,))
    return im


# ---- geometry ----

def world(side, s0, s1, y0, y1, d0, d1):
    """A box given along a side (s from the left as seen from outside, d the depth in from the cube's face)."""
    if side == 'n':
        return [16 - s1, y0, d0], [16 - s0, y1, d1]
    if side == 's':
        return [s0, y0, 16 - d1], [s1, y1, 16 - d0]
    if side == 'w':
        return [d0, y0, s0], [d1, y1, s1]
    return [16 - d1, y0, 16 - s1], [16 - d0, y1, 16 - s0]


FACE = {'n': 'north', 's': 'south', 'w': 'west', 'e': 'east'}
SIDEWAYS = {'n': ('east', 'west'), 's': ('east', 'west'), 'w': ('north', 'south'), 'e': ('north', 'south')}


def model(cell, variant, glow=1):
    c, v = CELLS[cell], VARIANTS[variant]
    els = []
    y0, y1 = mid_range(cell)

    def pic(side):
        return '#rung' if side in v['rung_sides'] or not v['rung_sides'] else '#machine'

    def slab(a, b, up, down):
        faces = {FACE[s]: {'texture': pic(s)} for s in 'nsew'}
        if up:
            faces['up'] = {'texture': up}
        if down:
            faces['down'] = {'texture': down}
        els.append({'from': [0, a, 0], 'to': [16, b, 16], 'faces': faces})

    def proud(side, s0, s1, a, b, d0, d1, mat, front=True, emit=False):
        """A part standing out of a side: the picture on its front, a flat material round it."""
        f, t = world(side, s0, s1, a, b, d0, d1)
        faces = {}
        if front:
            faces[FACE[side]] = {'texture': pic(side)}
        if mat:
            for k in SIDEWAYS[side] + ('up', 'down'):
                faces[k] = {'texture': mat}
        e = {'from': f, 'to': t, 'faces': faces}
        if emit:
            e['shade'] = False
            e['light_emission'] = 12
        els.append(e)

    if c['plinth']:
        slab(0, c['plinth'], '#steel', '#steel')
    if c['flange_bottom']:
        slab(0, 1, '#brass', '#brass')
    if c['flange_top']:
        slab(15, 16, '#brass', '#brass')
    if c['cap'] is not None:
        slab(c['cap'], 16, '#top', '#steel')
    # the body, 2 in from the cube's faces
    els.append({'from': [2, y0, 2], 'to': [14, y1, 14], 'faces': {FACE[s]: {'texture': pic(s)} for s in 'nsew'}})
    # corner posts: each shows two sides' pictures
    for x in (0, 14):
        for z in (0, 14):
            faces = {FACE[s]: {'texture': pic(s) if (s == 'w') == (x == 0) and s in 'we' or (s == 'n') == (z == 0) and s in 'ns' else '#steel'}
                     for s in 'nsew'}
            els.append({'from': [x, y0, z], 'to': [x + 2, y1, z + 2], 'faces': faces})
    for side in 'nsew':
        rung_side = side in v['rung_sides']
        if rung_side:
            for r in c['rungs']:
                proud(side, RUNG[0], RUNG[1], r, r + 1, 0, 1, '#brass')                    # the bar
                proud(side, RUNG[0], RUNG[0] + 1, r, r + 1, 1, 2, '#brass', front=False)   # its two stand-offs
                proud(side, RUNG[1] - 1, RUNG[1], r, r + 1, 1, 2, '#brass', front=False)
            if cell != 'loose':
                top = BOX[2] if cell == 'upper' else y1
                proud(side, PIPE[0], PIPE[1], y0, top, 0.5, 2, '#copper')
            if cell == 'upper':
                proud(side, BOX[0], BOX[1], BOX[2], BOX[3], 0, 2, '#steel')
                for y in range(4, 11, 2):
                    proud(side, VENT[0], VENT[1] - 1, y, y + 1, 1, 2, '#steel')
            if v.get('slit'):
                proud(side, 7, 9, y0, y1, 1.9, 2, None, emit=glow > 0)
        elif v['rung_sides']:
            # a machine side: louvre slats and a frame
            for y in range(y0 + 2, y1 - 1, 2):
                proud(side, 4, 12, y, y + 1, 1, 2, '#steel')
            proud(side, 3, 4, y0 + 1, y1 - 1, 0.5, 2, '#steel')
            proud(side, 12, 13, y0 + 1, y1 - 1, 0.5, 2, '#steel')
        if v.get('corner'):
            for r in c['rungs']:
                proud(side, RUNG[0], RUNG[1], r, r + 1, 0, 1, '#brass')
                proud(side, RUNG[0], RUNG[0] + 1, r, r + 1, 1, 2, '#brass', front=False)
                proud(side, RUNG[1] - 1, RUNG[1], r, r + 1, 1, 2, '#brass', front=False)
                if v.get('slit') and False:
                    pass
            if v.get('slit'):
                proud(side, 7, 9, y0, y1, 1.9, 2, None, emit=glow > 0)
    name = 'stasis_tower' if cell == 'loose' else 'stasis_tower_' + cell + GLOW_NAME[glow]
    tex = {'particle': NS + 'stasis_tower_steel', 'rung': NS + name + '_side', 'machine': NS + name + '_machine',
           'steel': NS + 'stasis_tower_steel', 'brass': NS + 'stasis_tower_brass', 'copper': NS + 'stasis_tower_copper',
           'top': NS + 'stasis_tower_top'}
    used = {f['texture'][1:] for e in els for f in e['faces'].values()}
    return name, {'parent': 'minecraft:block/block', 'textures': {k: t for k, t in tex.items() if k in used or k == 'particle'}, 'elements': els}


def build(variant):
    """(models: name -> json, textures: name -> image) for a variant."""
    models, textures = {}, {}
    for cell in CELLS:
        for glow in ((0,) if cell == 'loose' else (0, 1, 2)):
            name, m = model(cell, variant, glow)
            models[name] = m
            textures[name + '_side'] = picture(cell, 'rung', variant, glow)
            if 'machine' in m['textures']:
                textures[name + '_machine'] = picture(cell, 'machine', variant, glow)
    textures['stasis_tower_steel'] = flat(STEEL, 1)
    textures['stasis_tower_brass'] = flat(BRASS, 2)
    textures['stasis_tower_copper'] = flat(COPPER, 4)
    textures['stasis_tower_top'] = top_picture()
    return models, textures


def write(variant='A'):
    models, textures = build(variant)
    for name, m in models.items():
        with open(os.path.join(ROOT, 'models', 'block', name + '.json'), 'w') as f:
            json.dump(m, f, separators=(',', ':'))
            f.write('\n')
    for name, im in textures.items():
        im.save(os.path.join(ROOT, 'textures', 'block', name + '.png'))
    state = {'multipart': [{'when': {'cell': str(c), 'glow': str(g)}, 'apply': {'model': NS + 'stasis_tower_' + cell + GLOW_NAME[g]}}
                           for c, cell in ((0, 'lower'), (1, 'upper')) for g in (0, 1, 2)]
             + [{'when': {'cell': '2'}, 'apply': {'model': NS + 'stasis_tower'}}]}
    with open(os.path.join(ROOT, 'blockstates', 'stasis_tower.json'), 'w') as f:
        json.dump(state, f, indent=2)
        f.write('\n')
    print('wrote', sorted(models), sorted(textures))


# ---- preview: a small z-buffer rasteriser of block models (orthographic, Minecraft's face shades) ----

SHADE = {'up': 1.0, 'down': 0.5, 'north': 0.8, 'south': 0.8, 'east': 0.6, 'west': 0.6}


def quads(m, textures, offset):
    """(corner, edge u, edge v, texture array, uv rect, shade) per face; default UVs as the game derives them."""
    import numpy as np
    out = []
    for e in m['elements']:
        (x1, y1, z1), (x2, y2, z2) = e['from'], e['to']
        for d, f in e['faces'].items():
            key = f['texture'][1:]
            ref = m['textures'][key].split('/')[-1]
            tex = textures[ref]
            if d == 'up':
                p, eu, ev, uv = (x1, y2, z1), (x2 - x1, 0, 0), (0, 0, z2 - z1), (x1, z1, x2, z2)
            elif d == 'down':
                p, eu, ev, uv = (x1, y1, z2), (x2 - x1, 0, 0), (0, 0, z1 - z2), (x1, 16 - z2, x2, 16 - z1)
            elif d == 'north':
                p, eu, ev, uv = (x2, y2, z1), (x1 - x2, 0, 0), (0, y1 - y2, 0), (16 - x2, 16 - y2, 16 - x1, 16 - y1)
            elif d == 'south':
                p, eu, ev, uv = (x1, y2, z2), (x2 - x1, 0, 0), (0, y1 - y2, 0), (x1, 16 - y2, x2, 16 - y1)
            elif d == 'west':
                p, eu, ev, uv = (x1, y2, z1), (0, 0, z2 - z1), (0, y1 - y2, 0), (z1, 16 - y2, z2, 16 - y1)
            else:
                p, eu, ev, uv = (x2, y2, z2), (0, 0, z1 - z2), (0, y1 - y2, 0), (16 - z2, 16 - y2, 16 - z1, 16 - y1)
            shade = 1.0 if e.get('shade') is False else SHADE[d]
            out.append((np.array(p, float) + offset, np.array(eu, float), np.array(ev, float), tex, uv, shade, d))
    return out


def render(parts, yaw, pitch, scale=14, size=(560, 760), bg=(196, 206, 214), centre=(8, 16, 8)):
    """parts: [(model json, textures: name -> RGBA array, offset)]"""
    import numpy as np
    w, h = size
    cy, sy = np.cos(np.radians(yaw)), np.sin(np.radians(yaw))
    cp, sp = np.cos(np.radians(pitch)), np.sin(np.radians(pitch))
    # camera axes: right, up, forward (towards the scene)
    right = np.array([cy, 0, -sy])
    fwd = np.array([-sy * cp, -sp, -cy * cp])
    up = np.cross(right, fwd)
    up = up if up[1] > 0 else -up
    img = np.zeros((h, w, 3), np.uint8)
    img[:] = bg
    zbuf = np.full((h, w), 1e9)
    c = np.array(centre, float)
    normals = {'up': (0, 1, 0), 'down': (0, -1, 0), 'north': (0, 0, -1), 'south': (0, 0, 1), 'west': (-1, 0, 0), 'east': (1, 0, 0)}
    for m, textures, offset in parts:
        for p, eu, ev, tex, uv, shade, d in quads(m, textures, np.array(offset, float)):
            if np.dot(normals[d], fwd) >= 0:
                continue

            def proj(v, origin=True):
                q = v - c if origin else v
                return np.array([np.dot(q, right) * scale, -np.dot(q, up) * scale]), np.dot(q, fwd)
            s0, d0 = proj(p)
            s0 = s0 + np.array([w / 2, h / 2])
            su, du = proj(eu, False)
            sv, dv = proj(ev, False)
            det = su[0] * sv[1] - su[1] * sv[0]
            if abs(det) < 1e-9:
                continue
            corners = np.array([s0, s0 + su, s0 + sv, s0 + su + sv])
            xa, ya = np.floor(corners.min(0)).astype(int), np.ceil(corners.max(0)).astype(int)
            xa0, xa1 = max(0, xa[0]), min(w, ya[0] + 1)
            ya0, ya1 = max(0, xa[1]), min(h, ya[1] + 1)
            if xa0 >= xa1 or ya0 >= ya1:
                continue
            gx, gy = np.meshgrid(np.arange(xa0, xa1) + 0.5, np.arange(ya0, ya1) + 0.5)
            rx, ry = gx - s0[0], gy - s0[1]
            a = (rx * sv[1] - ry * sv[0]) / det
            b = (ry * su[0] - rx * su[1]) / det
            inside = (a >= 0) & (a < 1) & (b >= 0) & (b < 1)
            depth = d0 + a * du + b * dv
            sub = zbuf[ya0:ya1, xa0:xa1]
            ok = inside & (depth < sub - 1e-6)
            if not ok.any():
                continue
            th, tw = tex.shape[:2]
            tu = np.clip(((uv[0] + a * (uv[2] - uv[0])) / 16 * tw).astype(int), 0, tw - 1)
            tv = np.clip(((uv[1] + b * (uv[3] - uv[1])) / 16 * th).astype(int), 0, th - 1)
            col = (tex[tv, tu, :3] * shade).astype(np.uint8)
            img[ya0:ya1, xa0:xa1][ok] = col[ok]
            sub[ok] = depth[ok]
    return img


def preview(out):
    import numpy as np
    from PIL import ImageDraw
    os.makedirs(out, exist_ok=True)
    arr = lambda im: np.array(im.convert('RGBA'))
    # context: the ladder pole that stands on the core, and a player-sized block for scale
    with open(os.path.join(ROOT, 'models', 'block', 'stasis_tower_ladder.json')) as f:
        ladder = json.load(f)
    seg = {'stasis_tower_segment': arr(Image.open(os.path.join(ROOT, 'textures', 'block', 'stasis_tower_segment.png')))}
    skin = {'skin': np.full((16, 16, 4), (150, 120, 100, 255), np.uint8)}
    player = {'textures': {'s': 'x/skin'}, 'elements': [
        {'from': [3.2, 0, 3.2], 'to': [12.8, 28.8, 12.8], 'faces': {k: {'texture': '#s'} for k in SHADE}}]}
    ground_tex = {'g': np.full((16, 16, 4), (112, 120, 104, 255), np.uint8)}
    ground = {'textures': {'g': 'x/g'}, 'elements': [{'from': [-200, -1, -200], 'to': [216, 0, 216], 'faces': {'up': {'texture': '#g'}}}]}
    old = {'textures': {'a': 'x/stasis_tower'}, 'elements': [{'from': [0, 0, 0], 'to': [16, 16, 16], 'faces': {k: {'texture': '#a'} for k in SHADE}}]}
    old_tex = {'stasis_tower': arr(Image.open(os.path.join(ROOT, 'textures', 'block', 'stasis_tower.png')))} if not os.environ.get('OLD_TEX') \
        else {'stasis_tower': arr(Image.open(os.environ['OLD_TEX']))}

    def scene(models, tex, glow=1):
        g = GLOW_NAME[glow]
        return [(ground, ground_tex, (0, 0, 0)), (models['stasis_tower_lower' + g], tex, (0, 0, 0)), (models['stasis_tower_upper' + g], tex, (0, 16, 0)),
                (ladder, seg, (0, 32, 0)), (player, skin, (-20, 0, 0))]

    views = [('front', 0, 8), ('three-quarter', 35, 22), ('above', 35, 50)]
    for variant in VARIANTS:
        models, textures = build(variant)
        tex = {k: arr(v) for k, v in textures.items()}
        shots = [render(scene(models, tex), yaw, pitch, centre=(2, 22, 8)) for _, yaw, pitch in views]
        sheet = Image.fromarray(np.concatenate(shots, axis=1))
        ImageDraw.Draw(sheet).text((8, sheet.height - 16), VARIANTS[variant]['title'] + '   (core 1x1x2, the ladder pole on top, a player-sized block for scale)', fill=(20, 20, 20))
        sheet.save(os.path.join(out, f'core-{variant}.png'))
        # the slit's three states: off, running, failing
        states = [render(scene(models, tex, g), 35, 22, centre=(2, 22, 8)) for g in (0, 1, 2)]
        sheet = Image.fromarray(np.concatenate(states, axis=1))
        ImageDraw.Draw(sheet).text((8, sheet.height - 16), 'the slit shows the state: off (and loose blocks) / running / the shield failing or collapsing', fill=(20, 20, 20))
        sheet.save(os.path.join(out, f'core-{variant}-states.png'))
        # the block in hand / loose, and the two flat sides at texture scale
        loose = render([(models['stasis_tower'], tex, (0, 0, 0))], 35, 25, scale=20, size=(420, 420), centre=(8, 8, 8))
        Image.fromarray(loose).save(os.path.join(out, f'core-{variant}-loose.png'))
        flat_im = Image.new('RGBA', (16 * 2 + 2, 32), (0, 0, 0, 0))
        flat_im.paste(textures['stasis_tower_upper_side'], (0, 0))
        flat_im.paste(textures['stasis_tower_lower_side'], (0, 16))
        if 'stasis_tower_upper_machine' in textures:
            flat_im.paste(textures['stasis_tower_upper_machine'], (18, 0))
            flat_im.paste(textures['stasis_tower_lower_machine'], (18, 16))
        flat_im.resize((flat_im.width * 12, flat_im.height * 12), Image.NEAREST).save(os.path.join(out, f'core-{variant}-sides.png'))
    # the core as it was
    shots = [render([(ground, ground_tex, (0, 0, 0)), (old, old_tex, (0, 0, 0)), (old, old_tex, (0, 16, 0)), (ladder, seg, (0, 32, 0)),
                     (player, skin, (-20, 0, 0))], yaw, pitch, centre=(2, 22, 8)) for _, yaw, pitch in views]
    Image.fromarray(np.concatenate(shots, axis=1)).save(os.path.join(out, 'core-old.png'))
    print('previews in', out)


if __name__ == '__main__':
    if len(sys.argv) > 2 and sys.argv[1] == '--preview':
        preview(sys.argv[2])
    else:
        write(sys.argv[1] if len(sys.argv) > 1 else 'A')

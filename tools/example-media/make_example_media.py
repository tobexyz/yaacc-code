#!/usr/bin/env python3
"""Example media for the D-pad test of the local server and for the screenshots of a release: music with tags and an embedded album cover, pictures that look like photos (a sky, ranges of hills, water, trees, grain).
Everything is made here (synthesised music, drawn covers and landscapes), so there is nothing to license and nothing big in the repository.

usage: make_example_media.py <target dir> [--seconds 40]      needs ffmpeg (with libmp3lame), Pillow, numpy
Makes <dir>/Music/<artist>/<album>/NN Title.mp3 (tags + 800x800 cover inside + folder.jpg) and <dir>/Pictures/<folder>/<name>.jpg (1600x1067, file dates spread over
the last months, so a media scanner and the date folders of the app have something to show). A file that exists is not made again."""
import math, os, subprocess, sys, tempfile, time, wave
import numpy as np
from PIL import Image, ImageDraw, ImageFont, ImageFilter

RATE = 44100
# (artist, album, year, genre, hue, tracks[(title, root MIDI note, scale, beats per minute)])
ALBUMS = [
    ('Nova Lines', 'Glass Harbor', 2024, 'Ambient', 205, [('Morning Tide', 57, 'major', 72), ('Lantern Walk', 60, 'minor', 66), ('Paper Boats', 55, 'major', 84), ('Slow Lights', 62, 'minor', 60)]),
    ('The Quiet Orchard', 'Field Notes', 2023, 'Folk', 28, [('Apple Gate', 52, 'major', 96), ('Summer Rain', 57, 'minor', 78), ('Clover Road', 59, 'major', 104), ('Last Bus Home', 50, 'minor', 70)]),
    ('Kite & Compass', 'Northbound', 2025, 'Electronic', 285, [('Cold Start', 48, 'minor', 120), ('Neon Fields', 55, 'major', 112), ('Static Bloom', 53, 'minor', 126), ('Horizon Line', 60, 'major', 100)]),
]
PICTURES = [('Mountains', 'mountains', 212), ('Lake', 'lake', 200), ('Coast', 'coast', 205)]     # (folder, kind of landscape, sky hue)
SCALES = {'major': (0, 2, 4, 5, 7, 9, 11), 'minor': (0, 2, 3, 5, 7, 8, 10)}

def hsv(h, s, v):
    import colorsys
    r, g, b = colorsys.hsv_to_rgb((h % 360) / 360.0, s, v)
    return int(r * 255), int(g * 255), int(b * 255)

def midi_hz(n): return 440.0 * 2 ** ((n - 69) / 12.0)

def synth(root, scale, bpm, seconds, seed):
    """an arpeggio over a slow chord progression with a soft pad underneath: plucked notes (a few harmonics, an exponential decay), stereo by a small delay"""
    rng = np.random.default_rng(seed); n = int(RATE * seconds); mono = np.zeros(n + RATE)
    degrees = SCALES[scale]; step = 60.0 / bpm / 2                      # eighth notes
    chords = [0, 3, 4, 0] if scale == 'major' else [0, 5, 3, 4]
    t_note = 0.0; i = 0
    while t_note < seconds:
        chord = chords[int(t_note / (step * 8)) % 4]
        deg = [0, 2, 4, 2, 4, 6, 4, 2][i % 8] + chord
        note = root + degrees[deg % 7] + 12 * (deg // 7)
        start = int(t_note * RATE); length = int(RATE * 1.2); t = np.arange(length) / RATE
        f = midi_hz(note); env = np.exp(-t * 3.2) * np.minimum(1, t * 200)
        tone = (np.sin(2 * math.pi * f * t) + 0.4 * np.sin(2 * math.pi * 2 * f * t) + 0.15 * np.sin(2 * math.pi * 3 * f * t)) * env * (0.55 + 0.25 * rng.random())
        mono[start:start + length] += tone[:max(0, min(length, mono.size - start))]
        if i % 8 == 0:                                                    # the pad: the chord root, two octaves down, a slow swell
            pl = int(RATE * step * 8); tp = np.arange(pl) / RATE
            pad = np.sin(2 * math.pi * midi_hz(root + degrees[chord % 7] - 12) * tp) * np.sin(math.pi * tp / (pl / RATE)) ** 2 * 0.35
            mono[start:start + pl] += pad[:max(0, min(pl, mono.size - start))]
        t_note += step; i += 1
    mono = mono[:n]
    fade = np.minimum(1, np.minimum(np.arange(n) / (RATE * 0.05), (n - np.arange(n)) / (RATE * 0.5)))
    mono *= fade; mono /= max(1e-9, np.abs(mono).max()) / 0.8
    delay = int(RATE * 0.012); left = mono; right = np.concatenate([np.zeros(delay), mono[:-delay]]) * 0.95
    return (np.stack([left, right], 1) * 32767).astype('<i2')

def write_wav(path, data):
    with wave.open(path, 'wb') as w:
        w.setnchannels(2); w.setsampwidth(2); w.setframerate(RATE); w.writeframes(data.tobytes())

def font(size):
    try:
        return ImageFont.load_default(size=size)
    except TypeError:
        return ImageFont.load_default()

def cover(hue, title, artist, seed, size=800):
    """an album cover: a gradient, big soft circles, thin rings, the title and the artist"""
    rng = np.random.default_rng(seed)
    top, bottom = hsv(hue, 0.55, 0.95), hsv(hue + 40, 0.75, 0.35)
    g = np.linspace(0, 1, size)[:, None, None]
    im = Image.fromarray((np.array(top) * (1 - g) + np.array(bottom) * g).repeat(size, 1).astype('uint8'))
    layer = Image.new('RGBA', (size, size), (0, 0, 0, 0)); d = ImageDraw.Draw(layer)
    for _ in range(6):
        r = int(rng.integers(size // 8, size // 3)); x, y = int(rng.integers(0, size)), int(rng.integers(0, size))
        d.ellipse([x - r, y - r, x + r, y + r], fill=hsv(hue + int(rng.integers(-50, 60)), 0.5, 0.95) + (int(rng.integers(50, 110)),))
    for k in range(5):
        r = size // 5 + k * 34; d.ellipse([size // 2 - r, size // 2 - r - 60, size // 2 + r, size // 2 + r - 60], outline=(255, 255, 255, 120 - k * 18), width=3)
    im = Image.alpha_composite(im.convert('RGBA'), layer.filter(ImageFilter.GaussianBlur(6)))
    band = Image.new('RGBA', (size, size), (0, 0, 0, 0)); ImageDraw.Draw(band).rectangle([0, size - 210, size, size], fill=(0, 0, 0, 110))
    im = Image.alpha_composite(im, band); d = ImageDraw.Draw(im)
    d.text((48, size - 190), title, font=font(78), fill=(255, 255, 255)); d.text((50, size - 90), artist, font=font(44), fill=(235, 235, 235))
    return im.convert('RGB')

def fbm(h, w, rng, base=4, octaves=6, gain=0.5, aspect=1.0):
    """smooth noise between 0 and 1: random grids of more and more detail, each up-sampled (bicubic) to the picture and summed; aspect > 1 makes the features wide and flat"""
    total = np.zeros((h, w), np.float32); amp = 1.0; norm = 0.0
    for o in range(octaves):
        gw = max(2, int(base * 2 ** o)); gh = max(2, int(base * 2 ** o * h / w * aspect))
        grid = rng.random((gh, gw)).astype(np.float32)
        total += np.asarray(Image.fromarray(grid).resize((w, h), Image.BICUBIC)) * amp; norm += amp; amp *= gain
    total /= norm
    lo, hi = float(total.min()), float(total.max())
    return (total - lo) / max(1e-6, hi - lo)

def ridge(w, rng, base=3, octaves=7, gain=0.55):
    """a mountain line: 1-D noise of growing detail, between 0 and 1"""
    xs = np.arange(w); total = np.zeros(w); amp = 1.0; norm = 0.0
    for o in range(octaves):
        n = base * 2 ** o
        total += np.interp(xs, np.linspace(0, w - 1, n + 1), rng.random(n + 1)) * amp; norm += amp; amp *= gain
    total /= norm
    return (total - total.min()) / max(1e-9, total.max() - total.min())

def rgb(h, s, v): return np.array(hsv(h, s, v), np.float32)

def conifers(im, rng, xs, ground_y, height, color):
    """a row of fir trees standing on the line ground_y(x): tiers of ragged branches, lighter on the sun side, drawn over the picture"""
    d = ImageDraw.Draw(im)
    for x in xs:
        th = float(height * (0.55 + 0.9 * rng.random())); y = ground_y(x); tiers = 12
        shade = 0.7 + 0.45 * rng.random(); lean = (rng.random() - 0.5) * th * 0.04
        d.rectangle([x - 2, y - th * 0.12, x + 2, y + 3], fill=(34, 24, 18))
        for k in range(tiers):
            f = (k + 1) / tiers; ty = y - th + th * 0.92 * k / tiers; half = th * (0.02 + 0.115 * f); by = ty + th * 0.15
            col = tuple(int(min(255, c * shade * (0.8 + 0.4 * rng.random()))) for c in color)
            cx = x + lean * (1 - f)
            pts = [(cx, ty)]
            for j in range(1, 5):
                pts.append((cx + half * j / 4.0 * (0.8 + 0.4 * rng.random()), ty + (by - ty) * (0.55 + 0.45 * (j % 2 == 0)) * (0.9 + 0.2 * rng.random())))
            for j in range(4, 0, -1):
                pts.append((cx - half * j / 4.0 * (0.8 + 0.4 * rng.random()), ty + (by - ty) * (0.55 + 0.45 * (j % 2 == 0)) * (0.9 + 0.2 * rng.random())))
            d.polygon(pts, fill=col)

SCENES = {'mountains': 0.60, 'lake': 0.56, 'coast': 0.50}      # where the horizon is (part of the height)

def landscape(kind, sky_hue, seed, size=(1600, 1067)):
    """a landscape that looks like a photo: a sky with clouds and a low sun, ranges of mountains that get paler and hazier with the distance (snow on the high ones, forest on
    the near ones), water that mirrors them (lake) or waves and a beach with foam (coast), fir trees in front, then grain, a vignette and a soft contrast curve"""
    rng = np.random.default_rng(seed); w, h = size
    horizon = int(h * SCENES[kind] + rng.integers(-18, 18)); ys = np.arange(h, dtype=np.float32)[:, None]; xs = np.arange(w)
    sky_top, sky_low = rgb(sky_hue, 0.70, 0.74), rgb(sky_hue + 6, 0.16, 1.0)
    t = np.clip(ys / horizon, 0, 1) ** 0.85
    img = (sky_top[None, :] * (1 - t) + sky_low[None, :] * t)[:, None, :].repeat(w, 1).astype(np.float32)
    n = fbm(h, w, rng, base=3, octaves=6, aspect=2.6)
    cloud = np.clip((n - 0.50) * 3.2, 0, 1) * (1 - 0.55 * t)
    shade = 0.78 + 0.22 * fbm(h, w, rng, base=5, octaves=5, aspect=2.0)
    img = img * (1 - cloud[..., None]) + (np.array([255, 251, 245], np.float32) * shade[..., None]) * cloud[..., None]
    sx, sy = int(w * (0.2 + 0.6 * rng.random())), int(horizon * (0.35 + 0.35 * rng.random()))
    d2 = ((xs[None, :] - sx) ** 2 + (ys - sy) ** 2).astype(np.float32)
    img += (np.exp(-d2 / (2 * 140.0 ** 2))[..., None] * np.array([105, 70, 28], np.float32)) * (1 - cloud[..., None] * 0.6)
    img += np.exp(-d2 / (2 * 22.0 ** 2))[..., None] * np.array([90, 85, 70], np.float32)
    img = np.clip(img, 0, 255)
    haze = img[horizon - 2, w // 2].copy()                                       # the colour of the sky at the horizon: the far hills fade into it
    tex = fbm(h, w, rng, base=24, octaves=5, gain=0.6); fine = fbm(h, w, rng, base=120, octaves=3, gain=0.7)
    crag = 1 - np.abs(2 * fbm(h, w, rng, base=22, octaves=6, gain=0.62) - 1)        # ridged noise: the faces and gullies of rock
    layers = {'mountains': 5, 'lake': 4, 'coast': 2}[kind]; amp0 = {'mountains': 380, 'lake': 250, 'coast': 120}[kind]
    side = 1.0 if sx < w / 2 else -1.0                                           # the sun side: slopes that face it are lit
    for i in range(layers):
        depth = i / max(1, layers - 1)
        amp = amp0 * (1 - 0.5 * depth); base = horizon - amp * 0.15 + depth * h * (0.075 if kind == 'mountains' else 0.03)
        r = ridge(w, rng, base=2 + i, octaves=7); top = base - amp * r
        mask = ys >= top[None, :]
        slope = np.convolve(np.gradient(top), np.ones(61) / 61.0, mode='same'); lit = 0.92 - 0.16 * np.tanh(slope * 0.5) * side      # smooth: a slope per column would show as stripes
        below = np.clip((ys - top[None, :]) / (amp * 1.4), 0, 1)
        rock = {'mountains': (96, 94, 100), 'lake': (118, 126, 140), 'coast': (150, 138, 112)}[kind]
        forest = (44, 78, 42) if kind != 'coast' else (96, 104, 60)
        f = float(np.clip((depth - 0.45) / 0.30, 0, 1)); f = f * f * (3 - 2 * f)
        if kind == 'coast': f = 1.0                                                  # low hills with scrub, no bare rock
        col = np.array(rock, np.float32) * (1 - f) + np.array(forest, np.float32) * f
        hz = (0.60 if kind != 'coast' else 0.30) * (1 - depth) ** 1.3
        col = col * (1 - hz) + haze * hz
        surface = (0.62 + 0.75 * crag) if f < 0.5 else (1 + 0.9 * (tex - 0.5))                     # rock faces and gullies, or the soft canopy of the forest
        k = (lit[None, :] * (1 + (surface - 1) * (1 - 0.45 * hz)) * (1.12 - 0.55 * below))[..., None]
        layer = col[None, None, :] * k
        if f > 0.5:                                                              # forest on the near ones: dark speckle, a little green
            speck = np.clip((fine - 0.46) * 3.5, 0, 1)[..., None]
            layer = layer * (1 - 0.45 * speck) + np.array([14, 30, 14], np.float32) * 0.2 * speck
        if kind == 'mountains' and f < 0.5:                                      # snow on the high ones, rock below it
            hgt = (base - ys) / amp
            snow = np.clip((hgt - 0.56 - 0.30 * (crag - 0.5)) * 11, 0, 1)[..., None] * (1 - 0.25 * hz)
            layer = layer * (1 - snow) + np.array([238, 243, 252], np.float32) * (0.78 + 0.30 * lit[None, :, None]) * (0.92 + 0.12 * fine[..., None]) * snow
        img = np.where(mask[..., None], layer, img)
    if kind in ('lake', 'coast'):
        wy = np.arange(horizon, h); dw = ((wy - horizon) / max(1, h - horizon)).astype(np.float32)[:, None]
        streak = fbm(h, w, rng, base=7, octaves=5, aspect=16.0)[horizon:] - 0.5
        deep = rgb(sky_hue + (8 if kind == 'lake' else 0), 0.60, 0.30 if kind == 'lake' else 0.42)
        water = (haze[None, None, :] * (1 - dw ** 0.6)[..., None] + deep[None, None, :] * (dw ** 0.6)[..., None]).repeat(w, 1).astype(np.float32)
        if kind == 'lake':
            src = np.clip(2 * horizon - 1 - wy, 0, h - 1)
            refl = img[src]
            shift = ((streak * 2) * (4 + 26 * dw)).astype(int)
            xi = np.clip(xs[None, :] + shift, 0, w - 1)
            refl = np.take_along_axis(refl, xi[..., None].repeat(3, 2), 1)
            kk = (0.86 * (1 - dw) ** 0.6 + 0.12)[..., None]
            water = water * (1 - kk) + refl * 0.92 * kk
        water += streak[..., None] * (70 + 90 * dw[..., None]) * (0.5 if kind == 'lake' else 1.0)
        glare = np.exp(-((xs[None, :] - sx) ** 2) / (2 * 100.0 ** 2) - (dw * 3.5) ** 2)[..., None]
        water += glare * (0.4 + streak[..., None] * 2.5) * np.array([150, 120, 70], np.float32)
        if kind == 'coast':
            shore = h * 0.80 + 38 * (ridge(w, rng, base=2, octaves=5) - 0.5) * 2
            foam_zone = np.clip(1 - (shore[None, :] - ys[horizon:]) / 26.0, 0, 1) * (ys[horizon:] < shore[None, :])
            caps = np.clip((streak - 0.12) * 6, 0, 1) * dw
            water += (foam_zone * (0.5 + 0.5 * fine[horizon:]))[..., None] * 200 + caps[..., None] * 90
            sand_col = rgb(36, 0.30, 0.86)
            ripple = 0.5 + 0.5 * np.sin(ys[horizon:] * 0.55 + 6 * tex[horizon:])
            sand = sand_col[None, None, :] * (0.78 + 0.30 * fine[horizon:, :, None]) * (0.90 + 0.14 * tex[horizon:, :, None]) * (0.94 + 0.08 * ripple[..., None]) * (1.0 - 0.30 * dw[..., None] ** 2)
            wet = np.clip(1 - (ys[horizon:] - shore[None, :]) / 60.0, 0, 1)[..., None]
            sand = sand * (1 - 0.30 * wet) + haze * 0.25 * wet
            water = np.where((ys[horizon:] >= shore[None, :])[..., None], sand, water)
        img[horizon:] = np.clip(water, 0, 255)
    if kind == 'mountains':                                                      # a meadow in front
        gy = h * 0.88 + 30 * (ridge(w, rng, base=3, octaves=5) - 0.5) * 2
        gm = ys >= gy[None, :]
        grass = rgb(95, 0.50, 0.46)[None, None, :] * (0.65 + 0.7 * fine[..., None]) * (0.85 + 0.3 * tex[..., None])
        flowers = (rng.random((h, w)) > 0.9985)[..., None]
        grass = np.where(flowers, np.array([245, 230, 120], np.float32), grass)
        img = np.where(gm[..., None], grass, img)
    img = np.clip(img, 0, 255)
    im = Image.fromarray(img.astype('uint8'))
    if kind in ('mountains', 'lake'):
        ln = (lambda x: h * 0.90 + 22 * math.sin(x / 90.0)) if kind == 'mountains' else (lambda x: h * 0.86 + 40 * math.sin(x / 140.0))
        sides = list(rng.integers(0, w // 4, 14)) + list(rng.integers(3 * w // 4, w, 14)) if kind == 'lake' else list(rng.integers(0, w, 9))
        conifers(im, rng, sorted(int(x) for x in sides), ln, 190 if kind == 'lake' else 230, (18, 40, 24))
    im = im.filter(ImageFilter.GaussianBlur(0.9))
    a = np.asarray(im, np.float32) / 255.0
    a = a + 0.25 * (a * a * (3 - 2 * a) - a)                                     # a soft contrast curve
    yn = (np.arange(h, dtype=np.float32)[:, None] / h - 0.5) * 2; xn = (np.arange(w, dtype=np.float32)[None, :] / w - 0.5) * 2
    a *= (1 - 0.20 * (xn ** 2 * 0.8 + yn ** 2 * 0.6))[..., None]                 # a vignette
    a += (rng.normal(0, 0.011, (h, w, 1)) + rng.normal(0, 0.006, (h, w, 3))).astype(np.float32)   # sensor grain
    return Image.fromarray((np.clip(a, 0, 1) * 255).astype('uint8'))

def run(cmd):
    p = subprocess.run(cmd, capture_output=True, text=True)
    if p.returncode != 0:
        raise RuntimeError('%s failed: %s' % (cmd[0], p.stderr.strip()[-400:]))

def make(out, seconds=40):
    """makes the media in `out`; returns {'tracks': n, 'pictures': n, 'albums': n}"""
    tracks = 0; pictures = 0
    for ai, (artist, album, year, genre, hue, items) in enumerate(ALBUMS):
        folder = os.path.join(out, 'Music', artist, album); os.makedirs(folder, exist_ok=True)
        art = os.path.join(folder, 'folder.jpg')
        if not os.path.exists(art):
            cover(hue, album, artist, seed=ai).save(art, quality=92)
        for ti, (title, root, scale, bpm) in enumerate(items):
            tracks += 1
            target = os.path.join(folder, '%02d %s.mp3' % (ti + 1, title))
            if os.path.exists(target):
                continue
            with tempfile.TemporaryDirectory() as tmp:
                wav = os.path.join(tmp, 't.wav'); write_wav(wav, synth(root, scale, bpm, seconds, seed=ai * 10 + ti))
                run(['ffmpeg', '-loglevel', 'error', '-y', '-i', wav, '-i', art, '-map', '0:a', '-map', '1:v', '-c:a', 'libmp3lame', '-b:a', '128k', '-c:v', 'mjpeg',
                     '-id3v2_version', '3', '-metadata:s:v', 'title=Album cover', '-metadata:s:v', 'comment=Cover (front)',
                     '-metadata', 'title=' + title, '-metadata', 'artist=' + artist, '-metadata', 'album=' + album, '-metadata', 'album_artist=' + artist,
                     '-metadata', 'track=%d/%d' % (ti + 1, len(items)), '-metadata', 'date=%d' % year, '-metadata', 'genre=' + genre, target])
    now = time.time(); month = 30 * 86400
    for fi, (folder_name, kind, hue) in enumerate(PICTURES):
        folder = os.path.join(out, 'Pictures', folder_name); os.makedirs(folder, exist_ok=True)
        for i in range(4):
            pictures += 1
            target = os.path.join(folder, '%s %d.jpg' % (folder_name, i + 1))
            if os.path.exists(target):
                continue
            landscape(kind, hue, seed=fi * 10 + i).save(target, quality=90)
            stamp = now - (fi * 2 + i % 2 + 1) * month - i * 86400 * 3      # spread over the last months: the app's date folders have more than one entry
            os.utime(target, (stamp, stamp))
    return {'tracks': tracks, 'pictures': pictures, 'albums': len(ALBUMS)}

if __name__ == '__main__':
    args = [a for a in sys.argv[1:] if not a.startswith('--')]
    seconds = int(sys.argv[sys.argv.index('--seconds') + 1]) if '--seconds' in sys.argv else 40
    if '--seconds' in sys.argv: args = [a for a in args if a != str(seconds)]
    if not args:
        print(__doc__); sys.exit(2)
    print(make(args[0], seconds))

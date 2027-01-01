#!/usr/bin/env python3
"""Test of make_example_media.py (run: python3 test_make_example_media.py; needs ffmpeg, ffprobe, Pillow, numpy). Makes the media in a short version and checks what a media scanner needs:
tags, an embedded cover in every track, pictures of the size of a camera, dates spread over months, and that a second run changes nothing."""
import json, os, subprocess, sys, tempfile, time
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import make_example_media as mm
from PIL import Image

failed = []
def ok(name, cond, detail=''):
    print('%s  %s %s' % ('PASS' if cond else 'FAIL', name, ('| ' + str(detail)) if detail else '')); 
    if not cond: failed.append(name)

def probe(path):
    out = subprocess.run(['ffprobe', '-v', 'error', '-show_format', '-show_streams', '-of', 'json', path], capture_output=True, text=True).stdout
    return json.loads(out)

with tempfile.TemporaryDirectory() as d:
    t0 = time.time(); summary = mm.make(d, seconds=3); took = time.time() - t0
    music = sorted(os.path.join(r, f) for r, _, fs in os.walk(os.path.join(d, 'Music')) for f in fs if f.endswith('.mp3'))
    pics = sorted(os.path.join(r, f) for r, _, fs in os.walk(os.path.join(d, 'Pictures')) for f in fs if f.endswith('.jpg'))
    ok('tracks: 3 albums of 4 tracks', len(music) == 12, len(music))
    ok('pictures: 3 folders of 4', len(pics) == 12 and len({os.path.dirname(p) for p in pics}) == 3, len(pics))
    ok('summary names the counts', summary == {'tracks': 12, 'pictures': 12, 'albums': 3}, summary)
    albums = {os.path.dirname(p) for p in music}
    ok('tracks: one folder per album under the artist', len(albums) == 3 and all(os.path.relpath(a, d).count(os.sep) == 2 for a in albums), sorted(albums))
    bad = []
    for p in music:
        info = probe(p); tags = {k.lower(): v for k, v in info['format'].get('tags', {}).items()}
        streams = info['streams']; kinds = [s['codec_type'] for s in streams]
        if not all(tags.get(k) for k in ('title', 'artist', 'album', 'album_artist', 'track', 'date', 'genre')): bad.append((p, 'tags', tags))
        if kinds != ['audio', 'video'] or streams[1].get('disposition', {}).get('attached_pic') != 1: bad.append((p, 'cover', kinds))
        elif (streams[1]['width'], streams[1]['height']) != (800, 800): bad.append((p, 'cover size', streams[1]['width']))
        if abs(float(info['format']['duration']) - 3) > 0.3: bad.append((p, 'duration', info['format']['duration']))
    ok('tracks: all tags, an embedded 800x800 cover, the duration asked for', not bad, bad[:2])
    titles = [os.path.basename(p) for p in music]
    ok('tracks: file names are track number and title, titles differ', len(set(titles)) == 12 and all(t[:2].isdigit() for t in titles), titles[:3])
    ok('tracks: the albums differ in cover', len({Image.open(os.path.join(a, 'folder.jpg')).resize((8, 8)).tobytes() for a in albums}) == 3)
    ok('tracks: the cover is also the file folder.jpg of the album', all(os.path.exists(os.path.join(a, 'folder.jpg')) for a in albums))
    sizes = {Image.open(p).size for p in pics}
    ok('pictures: 1600x1067 like a camera', sizes == {(1600, 1067)}, sizes)
    ok('pictures: they differ', len({Image.open(p).resize((16, 16)).tobytes() for p in pics}) == 12)
    import numpy as np
    colours = [len(set(Image.open(p).convert('RGB').resize((400, 267)).getdata())) for p in pics]
    ok('pictures: photo-like, not flat colours: thousands of different colours in each (a drawing has a few hundred)', min(colours) > 20000, min(colours))
    def grain(p):
        g = np.asarray(Image.open(p).convert('L'), np.float32)[20:120, 20:220]        # the sky corner
        return float(np.abs(g - (g + np.roll(g, 1, 0) + np.roll(g, -1, 0) + np.roll(g, 1, 1) + np.roll(g, -1, 1)) / 5).mean())
    ok('pictures: sensor grain (the sky is not perfectly smooth), but not noise', all(0.35 < grain(p) < 4 for p in pics), [round(grain(p), 2) for p in pics[:3]])
    def blue_top(p):
        a = np.asarray(Image.open(p).convert('RGB'), np.float32)[:120]
        return float(a[..., 2].mean() - a[..., 0].mean())
    ok('pictures: a sky at the top (bluer than red)', all(blue_top(p) > 15 for p in pics), [round(blue_top(p)) for p in pics[:3]])
    ok('pictures: the same seed gives the same picture, another seed another one', mm.landscape('lake', 200, 1, (320, 213)).tobytes() == mm.landscape('lake', 200, 1, (320, 213)).tobytes() and mm.landscape('lake', 200, 1, (320, 213)).tobytes() != mm.landscape('lake', 200, 2, (320, 213)).tobytes())
    months = {time.strftime('%Y-%m', time.localtime(os.path.getmtime(p))) for p in pics}
    ok('pictures: file dates spread over at least 3 months (folders by date)', len(months) >= 3, sorted(months))
    ok('pictures: the dates are in the past', all(os.path.getmtime(p) < time.time() for p in pics))
    snapshot = {p: os.path.getmtime(p) for p in music + pics}
    time.sleep(1.1); mm.make(d, seconds=3)
    ok('second run: nothing is made again', {p: os.path.getmtime(p) for p in music + pics} == snapshot)
    ok('quick: three seconds of track make the whole set in under a minute', took < 60, '%.1f s' % took)
    a = open(music[0], 'rb').read()
with tempfile.TemporaryDirectory() as d2:
    mm.make(d2, seconds=3)
    m2 = sorted(os.path.join(r, f) for r, _, fs in os.walk(os.path.join(d2, 'Music')) for f in fs if f.endswith('.mp3'))
    ok('same output every time (a seed, no clock)', open(m2[0], 'rb').read()[10:2000] == a[10:2000])
print('\n==== %d failed' % len(failed)); sys.exit(len(failed))

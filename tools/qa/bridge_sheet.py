"""Contact sheet: one tile per bridge (colour map + road centre lines + deck outline + water mask)."""
import json, sys, math, numpy as np
from PIL import Image, ImageDraw, ImageFont
Image.MAX_IMAGE_PIXELS = None
A, OUT = sys.argv[1], sys.argv[2]
only = [int(x) for x in sys.argv[3].split(",")] if len(sys.argv) > 3 else None
L = json.load(open(A + "/bharat_layout.json"))
col = Image.open(A + "/bharat_color.jpg"); K = col.size[0] / L["size"]
raw = open(A + "/bharat_h.bin", "rb").read()
N = int(np.frombuffer(raw[:8], np.uint32)[1]); CELL, mn, mx = np.frombuffer(raw[8:20], np.float32)
Hm = np.frombuffer(raw[20:20 + N * N * 2], np.uint16).reshape(N, N).astype(np.float32) / 65535 * (mx - mn) + mn
T, R = 300, 80.0   # tile px, half-extent m
B = L["bridges"] if only is None else [L["bridges"][i] for i in only]
ids = list(range(len(L["bridges"]))) if only is None else only
cols = 6; rows = math.ceil(len(B) / cols)
sheet = Image.new("RGB", (cols * T, rows * T), (0, 0, 0))
for n, (bi, b) in enumerate(zip(ids, B)):
    P = np.array(b["pts"]); cx, cz = P[:, 0].mean(), P[:, 1].mean()
    r = max(R, 0.6 * np.ptp(P[:, 0]) + 30, 0.6 * np.ptp(P[:, 1]) + 30)
    tile = col.crop((int((cx - r) * K), int((cz - r) * K), int((cx + r) * K), int((cz + r) * K))).resize((T, T))
    # water tint
    xs = np.linspace(cx - r, cx + r, T); zs = np.linspace(cz - r, cz + r, T)
    ii = np.clip((xs / CELL).astype(int), 0, N - 1); jj = np.clip((zs / CELL).astype(int), 0, N - 1)
    wet = Hm[jj][:, ii] < 0.75
    arr = np.array(tile); arr[wet] = (arr[wet] * 0.4 + np.array([20, 80, 220]) * 0.6).astype(np.uint8)
    tile = Image.fromarray(arr); d = ImageDraw.Draw(tile)
    f = lambda x, z: ((x - cx + r) / (2 * r) * T, (z - cz + r) / (2 * r) * T)
    for rd in L["roads"]:
        q = rd["pts"]
        if min(abs(p[0] - cx) + abs(p[1] - cz) for p in q) > 3 * r: continue
        d.line([f(*p) for p in q], fill=(255, 220, 0) if rd["kind"] == 0 else (240, 240, 240), width=max(1, int(rd["w"] / (2 * r) * T * 0.35)))
    for bb in L["bridges"]:
        Q = np.array(bb["pts"]); hw = bb["w"] / 2
        for i in range(len(Q) - 1):
            a, c = Q[i, :2], Q[i + 1, :2]; t = (c - a) / (np.linalg.norm(c - a) + 1e-9); nrm = np.array([-t[1], t[0]]) * hw
            d.polygon([f(*(a + nrm)), f(*(c + nrm)), f(*(c - nrm)), f(*(a - nrm))], outline=(255, 0, 255))
    d.rectangle((0, 0, T, 16), fill=(0, 0, 0))
    d.text((3, 2), f"#{bi} r{b['road']} k{b['kind']} L{b['len']} y{P[0,2]:.1f}->{P[:,2].max():.1f}->{P[-1,2]:.1f}", fill=(255, 255, 255))
    sheet.paste(tile, ((n % cols) * T, (n // cols) * T))
sheet.save(OUT, quality=88)

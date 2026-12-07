#!/usr/bin/env python3
"""
Bharat Battle Royale v8 - "BHARAT" 2x2 km India-shaped battle royale map generator.

The whole map is India (official outline incl. J&K / Ladakh), surrounded by the Arabian Sea,
the Bay of Bengal and the Indian Ocean, plus an Andaman island. Real-ish geography:
Himalayas (snow), Kashmir valley + Dal Lake, Thar desert dunes, Rann of Kutch salt flat,
Aravalli / Vindhya / Satpura / Western + Eastern Ghats, Deccan plateau (red soil), lush
Gangetic plains with mustard fields, Kerala / Konkan palms, NE hills, Sundarbans, and 8 rivers
(Ganga, Yamuna, Brahmaputra, Narmada, Godavari, Krishna, Kaveri, Mahanadi) with real bridges.

33 Indian cities (POIs) each with its famous food stall, plus landmarks (Taj Mahal, India Gate,
Qutub Minar, Gateway of India, Charminar, Golden Temple, Hawa Mahal, Statue of Unity,
ISRO rocket, Meenakshi gopuram, Shanti stupa, Jagannath temple, Victoria Memorial,
Bhoot Bangla at Bhangarh, GX Victory Statue at Zero Mile).

Outputs (into OUT/map):
  bharat_h.bin        'GXHM' u32, N u32, cell f32, minH f32, maxH f32, N*N uint16 heights
  bharat_color.jpg    CN x CN macro colour map
  bharat_mini.jpg     1024 x 1024 minimap
  bharat_layout.json  POIs (+state/food), buildings, walls, roads, bridges, trees, rocks, vehicles,
                      landmarks, labels
World: x east 0..2000, z south 0..2000 (north = z 0). Sea level y = 0.
Usage: gen_bharat.py OUT [preview]
"""
import json, math, os, sys, time
import numpy as np
from scipy import ndimage
from scipy.spatial import cKDTree
from PIL import Image, ImageDraw, ImageFilter

T0 = time.time()
OUT = sys.argv[1] if len(sys.argv) > 1 else "/workspaces/v8bake/assets"
PREVIEW = len(sys.argv) > 2 and sys.argv[2] == "preview"
os.makedirs(OUT + "/map", exist_ok=True)
rng = np.random.default_rng(20261207)

S = 2000.0
N = 769                         # 768 cells -> 12x12 chunks of 64 cells (166.7 m), 2.6 m spacing
CELL = S / (N - 1)
CN = 1024 if PREVIEW else 4096  # colour map resolution
xs = np.linspace(0, S, N, dtype=np.float32)
X, Z = np.meshgrid(xs, xs)      # X[j,i] = x, Z[j,i] = z

def log(*a):
    print(f"[{time.time()-T0:6.1f}s]", *a, flush=True)

# ------------------------------------------------------------------ projection (lon/lat -> metres)
LON0, LAT0 = 68.0, 37.2
KZ = 59.0                        # metres per degree latitude
KX = KZ * 0.93                   # cos(~21.5 deg)
X0, Z0 = 190.0, 90.0
def ll(lon, lat):
    return (X0 + (lon - LON0) * KX, Z0 + (LAT0 - lat) * KZ)
LON = LON0 + (X - X0) / KX
LAT = LAT0 - (Z - Z0) / KZ

def noise(res, n=N, order=3, seed=None):
    r = np.random.default_rng(seed) if seed is not None else rng
    g = r.random((res + 3, res + 3)).astype(np.float32)
    z = ndimage.zoom(g, (n + (n * 3) / res) / (res + 3), order=order)
    return z[:n, :n]

def fbm(octs, base, n=N, gain=0.5, seed0=0):
    acc = np.zeros((n, n), np.float32); amp = 1.0; tot = 0.0
    for o in range(octs):
        acc += amp * (noise(base * (2 ** o), n, seed=seed0 + o) - 0.5)
        tot += amp; amp *= gain
    return acc / tot

def smoothstep(e0, e1, x):
    t = np.clip((x - e0) / (e1 - e0), 0, 1)
    return t * t * (3 - 2 * t)

def boxmask(lon0, lon1, lat0, lat1, soft=0.35):
    return (smoothstep(lon0 - soft, lon0 + soft, LON) * (1 - smoothstep(lon1 - soft, lon1 + soft, LON)) *
            smoothstep(lat0 - soft, lat0 + soft, LAT) * (1 - smoothstep(lat1 - soft, lat1 + soft, LAT)))

# ------------------------------------------------------------------ India outline (official map, simplified)
INDIA = [
    (68.75, 24.30), (68.20, 23.65), (68.45, 23.05), (69.70, 22.80), (70.20, 22.95), (70.45, 22.75),
    (70.05, 22.50), (69.10, 22.40), (68.95, 22.20), (69.60, 21.60), (70.40, 20.90), (71.00, 20.70),
    (71.60, 20.95), (72.15, 21.75), (72.55, 22.25), (72.75, 21.70), (72.80, 21.15), (72.85, 20.40),
    (72.80, 19.70), (72.82, 18.95), (73.00, 18.20), (73.30, 17.00), (73.55, 16.10), (73.75, 15.50),
    (74.10, 14.80), (74.50, 13.80), (74.80, 12.90), (75.20, 12.10), (75.75, 11.30), (76.05, 10.50),
    (76.25, 9.90), (76.40, 9.20), (76.85, 8.55), (77.55, 8.08), (78.10, 8.70), (78.60, 9.20),
    (79.30, 9.30), (79.20, 9.70), (79.85, 10.30), (79.85, 10.90), (79.82, 11.90), (80.25, 13.05),
    (80.15, 14.00), (80.10, 15.20), (80.60, 15.80), (81.15, 16.20), (82.25, 16.60), (82.35, 17.05),
    (83.30, 17.65), (84.10, 18.30), (84.90, 19.25), (85.85, 19.78), (86.65, 20.25), (86.95, 21.00),
    (87.05, 21.55), (87.60, 21.65), (88.20, 21.60), (88.90, 21.60), (89.10, 21.85),
    # West Bengal / Bangladesh border
    (88.95, 22.80), (88.80, 23.30), (88.60, 24.20), (88.10, 24.50), (88.45, 25.10), (88.95, 25.20),
    (88.45, 26.00), (88.47, 26.60), (89.10, 26.30), (89.85, 26.00), (89.85, 25.30), (90.60, 25.15),
    (92.00, 25.10), (92.40, 24.85), (92.25, 24.20), (91.85, 24.20),
    # Tripura / Mizoram
    (91.35, 24.10), (91.15, 23.50), (91.30, 23.00), (91.65, 22.95), (91.95, 23.55), (92.25, 23.40),
    (92.30, 22.50), (92.55, 21.95), (92.95, 22.40),
    # Myanmar border / Arunachal
    (93.20, 22.80), (93.40, 23.90), (94.15, 23.85), (94.65, 25.40), (95.20, 26.50), (95.95, 27.20),
    (96.90, 27.30), (97.35, 27.90), (96.95, 28.40), (96.40, 29.20), (95.50, 29.30), (94.60, 29.25),
    (93.60, 28.65), (92.60, 27.95), (91.65, 27.85),
    # Bhutan / Sikkim
    (92.05, 26.85), (90.50, 26.80), (89.00, 26.85), (88.90, 27.10), (88.85, 27.90), (88.60, 28.10),
    (88.00, 27.95), (88.15, 27.10), (88.15, 26.45),
    # Nepal border
    (87.00, 26.40), (86.00, 26.60), (85.10, 26.85), (84.20, 27.40), (83.35, 27.35), (82.70, 27.50),
    (81.80, 27.95), (81.10, 28.40), (80.40, 28.70), (80.05, 28.90), (80.25, 29.50), (80.95, 30.20),
    # China border (Uttarakhand, Himachal, Ladakh incl. Aksai Chin)
    (80.20, 30.75), (79.40, 31.00), (78.75, 31.30), (78.70, 31.95), (78.40, 32.55), (79.50, 32.70),
    (80.25, 33.60), (80.30, 35.20), (79.80, 35.60), (78.20, 35.80), (77.80, 35.60), (76.80, 35.85),
    (75.50, 36.80), (74.80, 37.05), (73.80, 36.90), (72.55, 36.80),
    # J&K west / Punjab / Rajasthan / Gujarat border
    (73.10, 35.90), (73.60, 35.10), (73.40, 34.30), (73.70, 33.50), (74.40, 32.85), (74.70, 32.45),
    (74.55, 31.70), (74.55, 31.05), (74.00, 30.70), (73.40, 29.95), (72.90, 29.00), (72.20, 28.35),
    (71.60, 28.05), (70.80, 27.75), (70.05, 27.25), (69.55, 26.75), (70.10, 26.05), (70.65, 25.70),
    (70.65, 25.00), (70.00, 24.40), (69.40, 24.30),
]
ANDAMAN = [(92.70, 13.65), (93.05, 13.30), (93.00, 12.50), (92.85, 12.00), (92.75, 11.60), (92.70, 11.20),
           (92.60, 10.55), (92.45, 10.70), (92.55, 11.40), (92.60, 12.20), (92.70, 13.00)]
ANDAMAN = [(92.75 + (lo - 92.75) * 4.0, la) for lo, la in ANDAMAN]   # widened so it is playable

RES = N * 2
def to_px(x, z):
    return (x / S * RES, z / S * RES)
land_img = Image.new("L", (RES, RES), 0)
ld = ImageDraw.Draw(land_img)
ld.polygon([to_px(*ll(lo, la)) for lo, la in INDIA], fill=255)
ld.polygon([to_px(*ll(lo, la)) for lo, la in ANDAMAN], fill=255)
# Siliguri "chicken's neck" corridor widened so the North-East stays connected
for seg in [((88.15, 25.6), (88.32, 26.55)), ((88.32, 26.55), (89.2, 26.62)), ((89.2, 26.62), (90.2, 26.3))]:
    a, b = to_px(*ll(*seg[0])), to_px(*ll(*seg[1]))
    ld.line([a, b], fill=255, width=int(46 / S * RES))
inside = np.array(land_img) > 127
px_m = S / RES
sdf_hi = (ndimage.distance_transform_edt(inside) - ndimage.distance_transform_edt(~inside)) * px_m
# natural coastline: small domain warp so the outline stays recognisable
warp_x = fbm(4, 7, seed0=10) * 22 + fbm(3, 30, seed0=11) * 6
warp_z = fbm(4, 7, seed0=20) * 22 + fbm(3, 30, seed0=21) * 6
WX, WZ = X + warp_x, Z + warp_z
SD = ndimage.map_coordinates(sdf_hi, [WZ / S * RES, WX / S * RES], order=1, mode="nearest").astype(np.float32)
SD += fbm(4, 16, seed0=12) * 6.0
edge2 = np.minimum(np.minimum(X, S - X), np.minimum(Z, S - Z))
SD = np.minimum(SD, edge2 - 45.0)
log("outline sdf", float(SD.min()), float(SD.max()), "land %:", float((SD > 0).mean() * 100))

def polyline_dist(pts_ll, width_px=1):
    img = Image.new("L", (RES, RES), 0)
    dd = ImageDraw.Draw(img)
    dd.line([to_px(*ll(lo, la)) for lo, la in pts_ll], fill=255, width=width_px)
    m = np.array(img) > 0
    d = ndimage.distance_transform_edt(~m) * px_m
    return ndimage.zoom(d, N / RES, order=1)[:N, :N].astype(np.float32)

# ------------------------------------------------------------------ base relief
log("relief...")
low = fbm(5, 5, seed0=40)
ridge = (1.0 - np.abs(fbm(6, 6, seed0=50) * 2.0)) ** 3
ridge2 = (1.0 - np.abs(fbm(5, 11, seed0=51) * 2.0)) ** 2
H = 4.0 + 5.0 * (low + 0.5)
# Deccan plateau + central highlands + Chota Nagpur plateau
deccan = (1 - smoothstep(21.8, 23.6, LAT)) * smoothstep(25, 120, SD)
H += 13.0 * deccan * (0.8 + 0.4 * (low + 0.5))
central = smoothstep(21.0, 22.0, LAT) * (1 - smoothstep(24.6, 25.8, LAT)) * boxmask(73.5, 83.5, 20, 27, 0.6)
H += 7.0 * central
chota = boxmask(83.2, 87.4, 22.2, 24.4, 0.5)
H += 10.0 * chota
# mountain ranges as ridges along polylines
RANGES = [
    ([(73.6, 21.0), (73.7, 19.5), (73.75, 18.0), (74.0, 16.5), (74.3, 15.0), (74.9, 13.5), (75.6, 12.0), (76.7, 11.0), (77.0, 10.0), (77.3, 9.0)], 30.0, 34.0),   # Western Ghats
    ([(78.6, 12.6), (79.0, 14.0), (79.4, 15.4), (80.6, 16.8), (81.8, 17.8), (83.0, 18.7), (84.4, 19.9)], 15.0, 30.0),  # Eastern Ghats
    ([(74.3, 24.0), (76.5, 24.2), (79.0, 24.4), (81.2, 24.6)], 11.0, 26.0),                                           # Vindhya
    ([(74.2, 21.6), (76.5, 21.8), (78.5, 22.0), (80.6, 22.3)], 13.0, 26.0),                                           # Satpura
    ([(72.6, 24.5), (73.8, 25.4), (75.0, 26.5), (76.2, 27.5), (77.0, 28.3)], 17.0, 26.0),                             # Aravalli
]
for pts, amp, wid in RANGES:
    d = polyline_dist(pts, 2)
    H += amp * np.exp(-(d / wid) ** 2) * (0.65 + 0.7 * ridge2)
# Thar desert dunes
thar = boxmask(69.4, 73.4, 24.7, 30.0, 0.5) * smoothstep(10, 60, SD)
dunes = (np.sin(X * 0.055 + Z * 0.018 + fbm(3, 6, seed0=60) * 9.0) * 0.5 + 0.5) ** 2
H = H * (1 - thar * 0.35) + thar * (2.0 + 4.5 * dunes + 2.0 * (low + 0.5))
# Himalaya: Ladakh / J&K / Himachal / Uttarakhand, Sikkim, Arunachal
north = smoothstep(29.7, 31.2, LAT) * (1 - smoothstep(80.9, 81.6, LON))
sikkim = boxmask(88.1, 88.95, 26.95, 28.2, 0.25)
aruna = smoothstep(27.0, 27.7, LAT) * smoothstep(91.5, 92.1, LON)
himal = np.maximum(np.maximum(north, sikkim), aruna)
# Kashmir valley (Srinagar) stays a green bowl
kv = ll(74.85, 34.05)
kval = np.exp(-(((X - kv[0]) / 62.0) ** 2 + ((Z - kv[1]) / 34.0) ** 2))
himal = himal * (1 - kval * 0.92)
# Punjab plains (Amritsar) - the Himalayan foothills only start near Pathankot
punj = (1 - smoothstep(75.25, 76.15, LON)) * (1 - smoothstep(32.15, 32.85, LAT))
himal = himal * (1 - punj * 0.97)
H += himal * (40.0 + 78.0 * ridge + 18.0 * (low + 0.5))
# North-East hills (Meghalaya, Nagaland, Manipur, Mizoram, Tripura) with the Assam valley cut out
ne = boxmask(89.9, 97.5, 21.8, 27.5, 0.3) * (1 - aruna)
H += ne * (14.0 + 24.0 * ridge2)
# Rann of Kutch: dead-flat white salt desert
rk = ll(70.4, 23.95)
rann = np.exp(-(((X - rk[0]) / 75.0) ** 4 + ((Z - rk[1]) / 20.0) ** 4))
H = H * (1 - rann) + 1.7 * rann
# coasts: gentle beaches, open sea outside
coastal = smoothstep(0.0, 40.0, SD)
H = H * coastal + (SD * 0.075 + 0.6) * (1 - coastal)
H = np.where(SD < 0, np.maximum(-14.0, SD * 0.09 - 0.8), H)
H = ndimage.gaussian_filter(H, 0.8)
log("base terrain", float(H.min()), float(H.max()))

# ------------------------------------------------------------------ rivers
RIVERS = [
    ("Ganga", [(78.17, 30.05), (78.5, 29.0), (79.4, 27.6), (80.35, 26.45), (81.85, 25.43), (83.0, 25.32), (84.0, 25.55),
               (85.15, 25.62), (86.4, 25.40), (87.3, 25.25), (87.92, 24.80), (88.25, 24.0), (88.42, 23.2), (88.35, 22.57),
               (88.15, 22.0), (88.05, 21.3)], 7.0),
    ("Yamuna", [(77.6, 30.45), (77.3, 29.4), (77.25, 28.6), (77.7, 27.6), (78.02, 27.18), (79.0, 26.75), (80.2, 25.95), (81.85, 25.43)], 5.5),
    ("Brahmaputra", [(95.5, 28.0), (94.9, 27.48), (94.2, 26.95), (93.3, 26.68), (92.6, 26.45), (91.75, 26.18), (90.6, 26.12), (89.7, 25.9)], 8.0),
    ("Narmada", [(81.65, 22.68), (80.3, 23.0), (79.95, 23.15), (78.6, 22.85), (77.4, 22.75), (76.1, 22.25), (74.9, 22.15), (73.75, 21.85), (73.0, 21.7), (72.3, 21.65)], 5.5),
    ("Godavari", [(73.8, 19.95), (74.8, 19.6), (75.9, 19.2), (77.3, 18.95), (78.6, 18.85), (79.9, 18.8), (80.7, 18.1), (81.2, 17.4), (81.78, 17.0), (82.0, 16.75), (82.4, 16.35)], 5.5),
    ("Krishna", [(73.8, 17.95), (74.6, 16.8), (75.6, 16.4), (76.8, 16.25), (78.1, 16.1), (79.3, 16.6), (80.62, 16.52), (81.1, 15.75)], 5.5),
    ("Kaveri", [(75.6, 12.45), (76.5, 12.45), (77.3, 12.25), (77.8, 11.7), (78.4, 11.0), (79.1, 10.85), (80.1, 11.1)], 5.0),
    ("Mahanadi", [(81.9, 20.3), (82.6, 21.2), (83.9, 21.5), (85.0, 20.6), (85.88, 20.46), (86.95, 20.2)], 5.0),
]
log("rivers...")
river_core = np.full_like(H, 1e9)    # distance minus half width (<0 inside the channel)
river_lines = []
for name, pts, hw in RIVERS:
    d = polyline_dist(pts, 1)
    noise_w = 1.0 + 0.25 * fbm(3, 9, seed0=80 + len(name))
    river_core = np.minimum(river_core, d - hw * noise_w)
    river_lines.append((name, [ll(lo, la) for lo, la in pts], hw))
# Dal Lake (Srinagar)
dl = ll(75.25, 34.15)
dal = np.sqrt(((X - dl[0]) / 1.5) ** 2 + (Z - dl[1]) ** 2) - 16.0
river_core = np.minimum(river_core, dal)
def river_target(core):
    bed = -2.6 + 1.3 * np.clip(1 + core / 8.0, 0, 1) ** 2
    bank = np.where(core < 4.0, 0.2 + core * 0.25, 1.2 + (core - 4.0) * 0.05)
    return np.where(core < 0, bed, bank)
valley_w = 55.0 + 35.0 * deccan
rt = river_target(river_core)
vk = smoothstep(4.0, 4.0 + valley_w, river_core)
H = np.where(river_core < 4.0 + valley_w, np.minimum(H, rt * (1 - vk) + H * vk), H)

def sample(A, x, z):
    fx = np.clip(x / CELL, 0, N - 1.001); fz = np.clip(z / CELL, 0, N - 1.001)
    i = int(fx); j = int(fz); tx = fx - i; tz = fz - j
    a = A[j, i] * (1 - tx) + A[j, i + 1] * tx
    b = A[j + 1, i] * (1 - tx) + A[j + 1, i + 1] * tx
    return float(a * (1 - tz) + b * tz)

def h_at(x, z, HH=None):
    return sample(H if HH is None else HH, x, z)

# ------------------------------------------------------------------ cities (POIs) with famous food
# buff: 1 SPEED, 2 SHIELD (less damage), 3 REGEN, 4 SUPER JUMP
CITIES = [
    # name, lon, lat, r, kind, state, food, food (Hindi), hp, buff
    ("Delhi", 77.20, 28.62, 71, "city", "DELHI", "CHOLE BHATURE", "छोले भटूरे", 50, 2),
    ("Agra", 78.02, 27.18, 37, "village", "UTTAR PRADESH", "AGRA PETHA", "आगरा का पेठा", 25, 3),
    ("Jaipur", 75.80, 26.90, 52, "town", "RAJASTHAN", "DAL BAATI CHURMA", "दाल बाटी चूरमा", 50, 2),
    ("Kota", 75.83, 25.18, 62, "school", "RAJASTHAN", "KOTA KACHORI", "कोटा कचौरी", 35, 1),
    ("Jaisalmer", 70.90, 26.92, 48, "village", "RAJASTHAN", "KER SANGRI", "केर सांगरी", 30, 3),
    ("Pokhran", 72.10, 27.95, 85, "military", "RAJASTHAN", "ARMY CHAI", "आर्मी चाय", 25, 1),
    ("Amritsar", 74.87, 31.63, 50, "town", "PUNJAB", "AMRITSARI KULCHA & LASSI", "अमृतसरी कुलचा लस्सी", 45, 2),
    ("Srinagar", 74.80, 34.08, 42, "town", "JAMMU & KASHMIR", "KASHMIRI KAHWA", "कश्मीरी कहवा", 25, 3),
    ("Leh", 77.58, 34.15, 43, "hilltop", "LADAKH", "MOMOS & THUKPA", "मोमोज़ थुकपा", 35, 3),
    ("Manali", 77.19, 32.24, 39, "village", "HIMACHAL PRADESH", "MAGGI POINT", "मैगी पॉइंट", 30, 4),
    ("Lucknow", 80.95, 26.85, 51, "town", "UTTAR PRADESH", "TUNDAY KEBAB", "टुंडे कबाब", 45, 2),
    ("Varanasi", 83.00, 25.32, 46, "town", "UTTAR PRADESH", "BANARASI PAAN", "बनारसी पान", 20, 1),
    ("Patna", 85.14, 25.60, 51, "town", "BIHAR", "LITTI CHOKHA", "लिट्टी चोखा", 45, 2),
    ("Kolkata", 88.36, 22.57, 66, "city", "WEST BENGAL", "ROSOGOLLA & PUCHKA", "रसगुल्ला पुचका", 35, 3),
    ("Guwahati", 91.75, 26.15, 46, "town", "ASSAM", "ASSAM TEA & PITHA", "असम चाय पीठा", 25, 1),
    ("Imphal", 93.94, 24.80, 41, "village", "MANIPUR", "CHAK-HAO KHEER", "चक-हाओ खीर", 30, 3),
    ("Ahmedabad", 72.57, 23.02, 63, "city", "GUJARAT", "JALEBI FAFDA", "जलेबी फाफड़ा", 30, 3),
    ("Kevadia", 73.72, 21.84, 35, "village", "GUJARAT", "KHAMAN DHOKLA", "खमण ढोकला", 30, 4),
    ("Kandla Port", 70.20, 23.03, 50, "containers", "GUJARAT", "THEPLA", "थेपला", 30, 3),
    ("Mumbai", 72.88, 19.08, 69, "city", "MAHARASHTRA", "VADA PAV", "वड़ा पाव", 35, 1),
    ("Nagpur", 79.09, 21.15, 46, "town", "MAHARASHTRA", "NAGPUR SANTRA", "नागपुरी संतरा", 25, 1),
    ("Indore", 75.86, 22.72, 47, "town", "MADHYA PRADESH", "POHA JALEBI", "पोहा जलेबी", 30, 3),
    ("Hyderabad", 78.48, 17.38, 65, "city", "TELANGANA", "HYDERABADI BIRYANI", "हैदराबादी बिरयानी", 60, 2),
    ("Goa", 73.85, 15.45, 45, "village", "GOA", "GOAN FISH CURRY", "गोअन फिश करी", 40, 3),
    ("Bengaluru", 77.59, 12.97, 63, "city", "KARNATAKA", "MASALA DOSA", "मसाला डोसा", 40, 1),
    ("Chennai", 80.24, 13.08, 61, "city", "TAMIL NADU", "IDLI SAMBAR & FILTER COFFEE", "इडली सांभर कॉफ़ी", 35, 1),
    ("Kochi", 76.30, 9.95, 42, "town", "KERALA", "KERALA SADHYA", "केरल सद्या", 55, 3),
    ("Madurai", 78.12, 9.93, 39, "village", "TAMIL NADU", "JIGARTHANDA", "जिगरठंडा", 25, 1),
    ("Kanyakumari", 77.54, 8.25, 33, "village", "TAMIL NADU", "MURUKKU", "मुरुक्कु", 20, 4),
    ("Puri", 85.83, 19.85, 44, "town", "ODISHA", "CHHENA PODA", "छेना पोड़ा", 30, 3),
    ("Vizag", 83.22, 17.75, 41, "town", "ANDHRA PRADESH", "ANDHRA MEALS", "आंध्र मील्स", 50, 2),
    ("Jharia Mines", 86.40, 23.75, 50, "quarry", "JHARKHAND", "DHUSKA", "धुस्का", 30, 2),
    ("Port Blair", 92.73, 11.75, 44, "prison", "ANDAMAN & NICOBAR", "COCONUT WATER", "नारियल पानी", 30, 3),
]
pois = []
for c in CITIES:
    x, z = ll(c[1], c[2])
    pois.append({"name": c[0], "x": x, "z": z, "r": float(c[3]), "kind": c[4], "state": c[5], "food": c[6],
                 "foodHi": c[7], "hp": c[8], "buff": c[9], "fixed": c[0] == "Port Blair", "x0": x, "z0": z})

log("relaxing cities...")
gz_sd, gx_sd = np.gradient(SD, CELL)
gz_rv, gx_rv = np.gradient(np.minimum(river_core, 300.0), CELL)
for it in range(400):
    moved = 0.0
    for a in range(len(pois)):
        for b in range(a + 1, len(pois)):
            A, B = pois[a], pois[b]
            dx, dz = B["x"] - A["x"], B["z"] - A["z"]
            d = math.hypot(dx, dz) + 1e-3
            need = A["r"] + B["r"] + 20.0
            if d < need:
                push = (need - d) * 0.5
                ux, uz = dx / d, dz / d
                if not A["fixed"]: A["x"] -= ux * push * (0.5 if B["fixed"] else 0.5); A["z"] -= uz * push * 0.5
                if not B["fixed"]: B["x"] += ux * push * 0.5; B["z"] += uz * push * 0.5
                moved += push
    for P in pois:
        if P["fixed"]:
            continue
        sd = sample(SD, P["x"], P["z"])
        want = P["r"] * 0.75 + 10.0
        if sd < want:
            gx, gz = sample(gx_sd, P["x"], P["z"]), sample(gz_sd, P["x"], P["z"])
            gl = math.hypot(gx, gz) + 1e-6
            P["x"] += gx / gl * min(12.0, want - sd); P["z"] += gz / gl * min(12.0, want - sd)
            moved += 1
        rc = sample(river_core, P["x"], P["z"])
        wantr = P["r"] * 0.9 + 6.0
        if rc < wantr:
            gx, gz = sample(gx_rv, P["x"], P["z"]), sample(gz_rv, P["x"], P["z"])
            gl = math.hypot(gx, gz) + 1e-6
            P["x"] += gx / gl * min(5.0, wantr - rc); P["z"] += gz / gl * min(5.0, wantr - rc)
            moved += 1
        # gentle pull back to the real location
        P["x"] += (P["x0"] - P["x"]) * 0.004; P["z"] += (P["z0"] - P["z"]) * 0.004
    if moved < 0.5:
        break
for P in pois:
    P["x"] = round(P["x"], 1); P["z"] = round(P["z"], 1)
    log(f"  {P['name']:13s} drift {math.hypot(P['x']-P['x0'], P['z']-P['z0']):5.1f} m  sd {sample(SD, P['x'], P['z']):6.1f}  river {sample(river_core, P['x'], P['z']):7.1f}")
P = {p["name"]: p for p in pois}

# ------------------------------------------------------------------ roads (Golden Quadrilateral + national highways)
EDGES = [
    # Golden Quadrilateral (kind 0 = highway)
    ("Delhi", "Jaipur", 0), ("Jaipur", "Ahmedabad", 0), ("Ahmedabad", "Mumbai", 0), ("Mumbai", "Bengaluru", 0),
    ("Bengaluru", "Chennai", 0), ("Chennai", "Vizag", 0), ("Vizag", "Puri", 0), ("Puri", "Kolkata", 0),
    ("Kolkata", "Jharia Mines", 0), ("Jharia Mines", "Varanasi", 0), ("Varanasi", "Lucknow", 0), ("Lucknow", "Agra", 0),
    ("Agra", "Delhi", 0),
    # national highways
    ("Delhi", "Amritsar", 0), ("Amritsar", "Srinagar", 1), ("Srinagar", "Leh", 1), ("Manali", "Leh", 1),
    ("Amritsar", "Manali", 1), ("Jaipur", "Kota", 0), ("Kota", "Indore", 0), ("Indore", "Ahmedabad", 1),
    ("Indore", "Nagpur", 0), ("Nagpur", "Hyderabad", 0), ("Hyderabad", "Bengaluru", 0), ("Hyderabad", "Mumbai", 1),
    ("Hyderabad", "Vizag", 1), ("Patna", "Varanasi", 0), ("Patna", "Jharia Mines", 1), ("Patna", "Guwahati", 0),
    ("Guwahati", "Imphal", 1), ("Goa", "Mumbai", 1), ("Goa", "Bengaluru", 1), ("Bengaluru", "Kochi", 1),
    ("Kochi", "Kanyakumari", 1), ("Madurai", "Kanyakumari", 1), ("Madurai", "Chennai", 0), ("Madurai", "Kochi", 1),
    ("Jaisalmer", "Pokhran", 1), ("Pokhran", "Jaipur", 1), ("Kandla Port", "Ahmedabad", 1), ("Ahmedabad", "Kevadia", 1),
    ("Kevadia", "Indore", 1), ("Nagpur", "Jharia Mines", 1), ("Delhi", "Lucknow", 1), ("Jaisalmer", "Kandla Port", 1),
]

def catmull(pts, step=5.0):
    pts = [pts[0]] + pts + [pts[-1]]
    out = []
    for k in range(1, len(pts) - 2):
        p0, p1, p2, p3 = [np.array(p, np.float64) for p in pts[k - 1:k + 3]]
        seg = np.linalg.norm(p2 - p1); n = max(2, int(seg / step))
        for t in np.linspace(0, 1, n, endpoint=False):
            t2, t3 = t * t, t * t * t
            out.append(0.5 * ((2 * p1) + (-p0 + p2) * t + (2 * p0 - 5 * p1 + 4 * p2 - p3) * t2 + (-p0 + 3 * p1 - 3 * p2 + p3) * t3))
    out.append(np.array(pts[-2], np.float64))
    return np.array(out)

def route_ok(A, B, rr):
    """Pick two bend points that keep the road on land (avoid long sea crossings)."""
    d = B - A; L = np.linalg.norm(d); perp = np.array([-d[1], d[0]]) / L
    best, best_cost = None, 1e18
    for k in range(40):
        o1, o2 = rr.uniform(-0.22, 0.22), rr.uniform(-0.22, 0.22)
        if k == 0: o1 = o2 = 0.0
        m1 = A + d * 0.33 + perp * o1 * L; m2 = A + d * 0.66 + perp * o2 * L
        pts = catmull([tuple(A), tuple(m1), tuple(m2), tuple(B)], step=12.0)
        sea = sum(1 for p in pts if sample(SD, p[0], p[1]) < 6.0)
        steep = sum(abs(sample(H, pts[i][0], pts[i][1]) - sample(H, pts[i + 1][0], pts[i + 1][1])) for i in range(len(pts) - 1))
        cost = sea * 1000 + steep + abs(o1) * 30 + abs(o2) * 30
        if cost < best_cost:
            best, best_cost = (m1, m2), cost
    return best

roads = []
rr = np.random.default_rng(7)
VIA = {("Patna", "Guwahati"): [(87.3, 25.9), (88.32, 26.4), (89.3, 26.58), (90.6, 26.4)]}
for a, b, kind in EDGES:
    A = np.array([P[a]["x"], P[a]["z"]], float); B = np.array([P[b]["x"], P[b]["z"]], float)
    if (a, b) in VIA:
        roads.append((catmull([tuple(A)] + [ll(*v) for v in VIA[(a, b)]] + [tuple(B)]), kind))
        continue
    m1, m2 = route_ok(A, B, rr)
    roads.append((catmull([tuple(A), tuple(m1), tuple(m2), tuple(B)]), kind))

TOWN_KINDS = {"city", "town", "village", "containers_town", "hilltop"}
streets = []
for p in pois:
    name, px, pz, r, kind = p["name"], p["x"], p["z"], p["r"], p["kind"]
    if kind not in TOWN_KINDS:
        continue
    streets.append((px - r, pz, px + r, pz))
    streets.append((px, pz - r, px, pz + r))
    if kind == "city":
        streets.append((px - r * 0.85, pz - r * 0.5, px + r * 0.85, pz - r * 0.5))
        streets.append((px - r * 0.85, pz + r * 0.5, px + r * 0.85, pz + r * 0.5))
        streets.append((px - r * 0.5, pz - r * 0.85, px - r * 0.5, pz + r * 0.85))
        streets.append((px + r * 0.5, pz - r * 0.85, px + r * 0.5, pz + r * 0.85))
for (x0, z0, x1, z1) in streets:
    L = max(abs(x1 - x0), abs(z1 - z0)); n = max(2, int(L / 5))
    roads.append((np.stack([np.linspace(x0, x1, n), np.linspace(z0, z1, n)], 1), 2))
# v10: ring road around every town joins all street ends (streets no longer stop dead in the grass);
# the ring is split wherever it would run into the sea.
rings = 0
for p in pois:
    if p["kind"] not in TOWN_KINDS:
        continue
    px, pz, r = p["x"], p["z"], p["r"] + 9.0      # just outside the outer frontage houses
    n = max(24, int(2 * math.pi * r / 5.0))
    ang = np.linspace(0, 2 * math.pi, n + 1)
    ring = np.stack([px + r * np.cos(ang), pz + r * np.sin(ang)], 1)
    ok = np.array([sample(SD, x, z) >= 6.0 and 4 < x < S - 4 and 4 < z < S - 4 for x, z in ring])
    if ok.all():
        roads.append((ring, 2)); rings += 1
        continue
    # rotate so the run starts at a gap, then emit each land arc
    k0 = int(np.argmin(ok)); ring = np.roll(ring[:-1], -k0, 0); ok = np.roll(ok[:-1], -k0)
    run = []
    for q, good in zip(ring, ok):
        if good: run.append(q)
        else:
            if len(run) >= 4: roads.append((np.array(run), 2)); rings += 1
            run = []
    if len(run) >= 4: roads.append((np.array(run), 2)); rings += 1
log("town ring roads:", rings)
# v10: close junction gaps - a road end that stops short of another road is extended onto it
def _snap_ends():
    fixed = 0
    for ri in range(len(roads)):
        pts, kind = roads[ri]
        for end in (0, -1):
            e = pts[end]
            best, bq = 15.0, None
            for rj, (q, kj) in enumerate(roads):
                if rj == ri: continue
                a = q[:-1]; b = q[1:]; ab = b - a
                t = np.clip(((e - a) * ab).sum(1) / ((ab * ab).sum(1) + 1e-9), 0, 1)
                pr = a + ab * t[:, None]
                dd = np.hypot(*(pr - e).T)
                k = int(dd.argmin())
                if dd[k] < best: best, bq = float(dd[k]), pr[k]
            hw = 4.6 if kind == 0 else (3.3 if kind == 1 else 3.8)
            if bq is not None and best > 0.5:
                n = max(2, int(best / 2.5) + 1)
                ext = np.stack([np.linspace(e[0], bq[0], n), np.linspace(e[1], bq[1], n)], 1)[1:]
                pts = np.concatenate([pts, ext], 0) if end == -1 else np.concatenate([ext[::-1], pts], 0)
                fixed += 1
        roads[ri] = (pts, kind)
    log("road ends snapped onto junctions:", fixed)
_snap_ends()
road_tree = cKDTree(np.concatenate([p for p, k in roads], 0))
# dense road samples (1.5 m) with half-widths for exact footprint tests
_rs, _rw = [], []
for pts_, k_ in roads:
    hw_ = 4.6 if k_ == 0 else (3.3 if k_ == 1 else 3.8)
    for i in range(len(pts_) - 1):
        a, b = pts_[i], pts_[i + 1]
        n = max(1, int(np.hypot(*(b - a)) / 1.5))
        for t in np.arange(n) / n:
            _rs.append(a + (b - a) * t); _rw.append(hw_)
    _rs.append(pts_[-1]); _rw.append(hw_)
ROAD_PTS = np.array(_rs); ROAD_HW = np.array(_rw); road_dense = cKDTree(ROAD_PTS)

def road_clear(x0, z0, x1, z1, margin=1.5):
    """True when no road (incl. its half-width + margin) touches the rectangle."""
    cx, cz = (x0 + x1) / 2, (z0 + z1) / 2
    rad = math.hypot(x1 - x0, z1 - z0) / 2 + 4.6 + margin
    idx = road_dense.query_ball_point([cx, cz], r=rad)
    if not idx: return True
    P = ROAD_PTS[idx]; hw = ROAD_HW[idx] + margin
    dx = np.maximum(np.maximum(x0 - P[:, 0], P[:, 0] - x1), 0)
    dz = np.maximum(np.maximum(z0 - P[:, 1], P[:, 1] - z1), 0)
    return bool((np.hypot(dx, dz) >= hw).all())

# ------------------------------------------------------------------ landmarks (placed beside their city)
LM_FOOT = {"taj": (46, 58), "india_gate": (18, 12), "qutub": (12, 12), "gateway": (22, 14), "charminar": (18, 18),
           "golden_temple": (34, 34), "hawa_mahal": (28, 12), "statue_unity": (24, 24), "isro_rocket": (24, 24),
           "gopuram": (20, 20), "stupa": (20, 20), "jagannath": (20, 20), "victoria": (38, 26), "haunted": (52, 56),
           "gx_statue": (13, 13)}
LM_LABEL = {"taj": "TAJ MAHAL", "india_gate": "INDIA GATE", "qutub": "QUTUB MINAR", "gateway": "GATEWAY OF INDIA",
            "charminar": "CHARMINAR", "golden_temple": "GOLDEN TEMPLE", "hawa_mahal": "HAWA MAHAL",
            "statue_unity": "STATUE OF UNITY", "isro_rocket": "ISRO LAUNCH PAD", "gopuram": "MEENAKSHI TEMPLE",
            "stupa": "SHANTI STUPA", "jagannath": "JAGANNATH TEMPLE", "victoria": "VICTORIA MEMORIAL",
            "haunted": "BHOOT BANGLA (BHANGARH)", "gx_statue": "GX VICTORY STATUE"}
LANDMARKS = [("taj", "Agra", False), ("india_gate", "Delhi", False), ("qutub", "Delhi", False), ("gateway", "Mumbai", True),
             ("charminar", "Hyderabad", False), ("golden_temple", "Amritsar", False), ("hawa_mahal", "Jaipur", False),
             ("statue_unity", "Kevadia", False), ("isro_rocket", "Chennai", True), ("gopuram", "Madurai", False),
             ("stupa", "Leh", False), ("jagannath", "Puri", True), ("victoria", "Kolkata", False),
             ("haunted", None, False), ("gx_statue", "Nagpur", False)]
landmarks = []
occupied = []   # (x0,z0,x1,z1)

def lm_fits(x, z, w, d, others_r=4.0, slope_tol=9.0, skip_road=False, host=None):
    if x - w / 2 < 50 or z - d / 2 < 50 or x + w / 2 > S - 50 or z + d / 2 > S - 50:
        return False
    for cx, cz in ((x, z), (x - w / 2, z - d / 2), (x + w / 2, z - d / 2), (x - w / 2, z + d / 2), (x + w / 2, z + d / 2)):
        if sample(SD, cx, cz) < 8.0 or sample(river_core, cx, cz) < 6.0:
            return False
    if not skip_road and (road_tree.query_ball_point([x, z], r=max(w, d) * 0.62 + 5.0)
                          or not road_clear(x - w / 2, z - d / 2, x + w / 2, z + d / 2, 2.0)):
        return False
    for o in occupied:
        if x - w / 2 - 6 < o[2] and x + w / 2 + 6 > o[0] and z - d / 2 - 6 < o[3] and z + d / 2 + 6 > o[1]:
            return False
    for p in pois:
        if p is host:
            continue
        if math.hypot(p["x"] - x, p["z"] - z) < p["r"] + max(w, d) * 0.5 + others_r:
            return False
    hs = [sample(H, x + ox, z + oz) for ox in (-w / 2, 0, w / 2) for oz in (-d / 2, 0, d / 2)]
    return max(hs) - min(hs) < slope_tol

lr = np.random.default_rng(31)
INNER_LM = {"golden_temple"}
for typ, city, coastal in LANDMARKS:
    w, d = LM_FOOT[typ]
    best = None
    if city is None:   # Bhangarh: Rajasthan countryside between Jaipur and Delhi
        cx, cz = ll(76.3, 27.4)
        cand = [(cx + lr.uniform(-260, 260), cz + lr.uniform(-260, 260)) for _ in range(4000)]
        cand.sort(key=lambda c: math.hypot(c[0] - cx, c[1] - cz))
        for x, z in cand:
            if lm_fits(x, z, w, d, 12.0, 12.0):
                best = (x, z, 0); break
    elif typ in INNER_LM:   # sits in the heart of its city (the town is built around it)
        p = P[city]
        for rr in (0.0, 0.18, 0.32, 0.45):
            for k in range(16 if rr > 0 else 1):
                a = k * 2 * math.pi / 16
                x, z = p["x"] + math.sin(a) * p["r"] * rr, p["z"] + math.cos(a) * p["r"] * rr
                if lm_fits(x, z, w, d, 4.0, 14.0, skip_road=True, host=p):
                    best = (x, z, 0); break
            if best:
                break
    else:
        p = P[city]
        scores = []
        for k in range(72):
            a = k * 2 * math.pi / 72
            for ring in (-30, -15, 0, 6, 14, 24, 36, 50, 66, 85, 105):
                dist = p["r"] + max(w, d) * 0.5 + ring
                x, z = p["x"] + math.sin(a) * dist, p["z"] + math.cos(a) * dist
                if not lm_fits(x, z, w, d, -max(0.0, -ring) - 4.0 if ring < 0 else 4.0, 26.0 if typ == "stupa" else 12.0):
                    continue
                s = abs(ring) + (sample(SD, x, z) * 0.6 if coastal else 0.0)
                scores.append((s, x, z, a))
                break
        if not scores:   # fallback: search further out with a softer slope limit
            for k in range(96):
                a = k * 2 * math.pi / 96
                for ring in (130, 160, 195, 235):
                    dist = p["r"] + max(w, d) * 0.5 + ring
                    x, z = p["x"] + math.sin(a) * dist, p["z"] + math.cos(a) * dist
                    if not lm_fits(x, z, w, d, 4.0, 20.0):
                        continue
                    scores.append((ring + sample(H, x, z) * 0.5, x, z, a))
                    break
        if scores:
            scores.sort()
            s, x, z, a = scores[0]
            # face the city: rotation step (0..3) whose +Z front points at the centre
            ang = math.atan2(p["x"] - x, p["z"] - z)
            best = (x, z, int(round(ang / (math.pi / 2))) % 4)
    if best is None:
        log("  !! landmark not placed:", typ)
        continue
    x, z, rot = best
    ww, dd = (d, w) if rot % 2 == 1 else (w, d)
    occupied.append((x - ww / 2, z - dd / 2, x + ww / 2, z + dd / 2))
    landmarks.append({"type": typ, "x": round(x, 1), "z": round(z, 1), "rot": rot, "w": ww, "d": dd, "label": LM_LABEL[typ]})
    log(f"  landmark {typ:14s} at {x:7.1f},{z:7.1f} rot {rot}")

# ------------------------------------------------------------------ flatten pads (towns / landmarks)
log("pads...")
pad_w = np.zeros_like(H); pad_h = np.zeros_like(H)
for p in pois:
    px, pz, r, kind = p["x"], p["z"], p["r"], p["kind"]
    target = max(3.0, h_at(px, pz))
    d = np.sqrt((X - px) ** 2 + (Z - pz) ** 2)
    w = 1.0 - smoothstep(r * 0.95, r * 1.55, d)
    if kind == "quarry":
        w = 1.0 - smoothstep(r * 0.6, r * 1.1, d)
        target = max(1.8, target - 12.0)
    upd = w > pad_w
    pad_h = np.where(upd, target, pad_h)
    pad_w = np.maximum(pad_w, w)
for lm in landmarks:
    x, z, w2, d2 = lm["x"], lm["z"], lm["w"] / 2, lm["d"] / 2
    target = max(2.5, np.mean([h_at(x + ox, z + oz) for ox in (-w2, 0, w2) for oz in (-d2, 0, d2)]))
    dx = np.maximum(np.abs(X - x) - w2, 0); dz = np.maximum(np.abs(Z - z) - d2, 0)
    w = 1.0 - smoothstep(1.0, 16.0, np.sqrt(dx * dx + dz * dz))
    upd = w > pad_w
    pad_h = np.where(upd, target, pad_h)
    pad_w = np.maximum(pad_w, w)
    lm["y"] = round(float(target), 2)
pad_w *= smoothstep(2.0, 14.0, river_core) * smoothstep(-2.0, 14.0, SD)   # never fill rivers or the sea
H = H * (1 - pad_w) + pad_h * pad_w
H = np.where((pad_w > 0.5) & (H < 1.5) & (SD > 8), 1.5, H)

# ------------------------------------------------------------------ road profiles + bridges
log("roads...")
road_data = []
bridges = []
road_mask_main = np.zeros_like(H)
road_prof = np.zeros_like(H)
for pts, kind in roads:
    hs = np.array([h_at(p[0], p[1]) for p in pts])
    water = hs < 0.8
    prof = ndimage.uniform_filter1d(np.maximum(hs, 2.2), size=17 if kind < 2 else 3, mode="nearest")
    # inside town pads the road simply follows the flattened pad (no cuts / trenches through cities)
    pin = np.zeros(len(pts))
    for q in pois:
        dq = np.hypot(pts[:, 0] - q["x"], pts[:, 1] - q["z"])
        pin = np.maximum(pin, 1.0 - np.clip((dq - q["r"] * 1.0) / (q["r"] * 0.45 + 1e-3), 0.0, 1.0))
    prof = prof * (1 - pin) + np.maximum(hs, 2.2) * pin
    if water.any():
        idx = np.where(water)[0]
        groups = np.split(idx, np.where(np.diff(idx) > 1)[0] + 1)
        for g in groups:
            if len(g) < 2:
                water[g] = False
                prof[max(0, g[0] - 2):g[-1] + 3] = np.maximum(prof[max(0, g[0] - 2):g[-1] + 3], 2.2)
                continue
            a = max(0, g[0] - 4); b = min(len(pts) - 1, g[-1] + 4)
            deck = max(prof[a], prof[b], 3.2)
            prof[a:b + 1] = deck
            water[a:b + 1] = True
            bridges.append({"x0": float(pts[a][0]), "z0": float(pts[a][1]), "x1": float(pts[b][0]),
                            "z1": float(pts[b][1]), "y": float(deck), "w": 9.0 if kind == 0 else 7.0})
    hw = 4.6 if kind == 0 else (3.3 if kind == 1 else 3.8)
    road_data.append({"kind": kind, "w": hw * 2, "pts": [[round(float(p[0]), 1), round(float(p[1]), 1), round(float(y), 2)]
                                                         for p, y in ((pts[i_], prof[i_]) for i_ in
                                                             (list(range(0, len(pts) - 1, 2)) + [len(pts) - 1]))],
                      "water": bool(water.any())})   # v10: always keep the true end point (no gap at junctions)
    for p, y, wtr in zip(pts, prof, water):
        if wtr:
            continue
        i0 = int((p[0] - hw - 10) / CELL); i1 = int((p[0] + hw + 10) / CELL) + 2
        j0 = int((p[1] - hw - 10) / CELL); j1 = int((p[1] + hw + 10) / CELL) + 2
        i0, j0 = max(i0, 0), max(j0, 0); i1, j1 = min(i1, N), min(j1, N)
        sx = X[j0:j1, i0:i1]; sz = Z[j0:j1, i0:i1]
        d = np.sqrt((sx - p[0]) ** 2 + (sz - p[1]) ** 2)
        w = 1.0 - smoothstep(hw, hw + 10, d)
        cur = road_mask_main[j0:j1, i0:i1]
        upd = w > cur
        road_prof[j0:j1, i0:i1] = np.where(upd, y, road_prof[j0:j1, i0:i1])
        road_mask_main[j0:j1, i0:i1] = np.maximum(cur, w)
road_mask_main *= smoothstep(-1.0, 6.0, river_core)    # bridges span the water, roads never dam a river
H = H * (1 - road_mask_main) + road_prof * road_mask_main
log("bridges:", len(bridges))

# ------------------------------------------------------------------ buildings
log("buildings...")
buildings = []   # [type, x, z, rot(0..3), baseY, w, d, variant]
def free(x0, z0, x1, z1):
    for o in occupied:
        if x0 < o[2] and x1 > o[0] and z0 < o[3] and z1 > o[1]:
            return False
    return True

FOOT = {0: (10.5, 9.0), 1: (8.5, 7.5), 2: (6.5, 5.5), 3: (18, 12), 4: (12, 10), 5: (40, 22), 6: (12.5, 2.6),
        7: (26, 16), 8: (3.6, 3.6), 9: (20, 8), 11: (34, 24)}

def place(t, x, z, rot, variant=0, pad=1.5, check_road=True):
    w, d = FOOT[t]
    if rot % 2 == 1:
        w, d = d, w
    if not road_clear(x - w / 2, z - d / 2, x + w / 2, z + d / 2, 1.2):
        if check_road:
            return False
        # v10: special compounds are nudged off the road (never built on the asphalt)
        for r_ in (4, 8, 12, 16):
            ok = False
            for ox, oz in ((r_, 0), (-r_, 0), (0, r_), (0, -r_), (r_, r_), (-r_, -r_), (r_, -r_), (-r_, r_)):
                if road_clear(x + ox - w / 2, z + oz - d / 2, x + ox + w / 2, z + oz + d / 2, 1.2):
                    x, z, ok = x + ox, z + oz, True
                    break
            if ok: break
        else:
            return False
    x0, z0, x1, z1 = x - w / 2 - pad, z - d / 2 - pad, x + w / 2 + pad, z + d / 2 + pad
    if x0 < 40 or z0 < 40 or x1 > S - 40 or z1 > S - 40:
        return False
    if not free(x0, z0, x1, z1):
        return False
    if check_road and road_tree.query_ball_point([x, z], r=max(w, d) * 0.5 + 3.5):
        return False
    for cx, cz in ((x0, z0), (x1, z0), (x0, z1), (x1, z1)):
        if sample(river_core, cx, cz) < 3.0:
            return False
    corners = [h_at(x0, z0), h_at(x1, z0), h_at(x0, z1), h_at(x1, z1), h_at(x, z)]
    if min(corners) < 1.0 or max(corners) - min(corners) > 3.5:
        return False
    occupied.append((x0, z0, x1, z1))
    buildings.append([t, round(x, 2), round(z, 2), rot, 0.0, w, d, variant])
    return True

br = np.random.default_rng(99)
walls = []
for p in pois:
    name, px, pz, r, kind = p["name"], p["x"], p["z"], p["r"], p["kind"]
    if kind in TOWN_KINDS:
        spacing = 14.5 if kind == "city" else 16.0
        segs = [s for s in streets if (abs((s[0] + s[2]) / 2 - px) < r + 1 and abs((s[1] + s[3]) / 2 - pz) < r + 1)]
        for (x0, z0, x1, z1) in segs:
            horiz = abs(z1 - z0) < 1
            L = abs(x1 - x0) if horiz else abs(z1 - z0)
            n = int(L / spacing)
            for k in range(n):
                t0 = (k + 0.5) / n
                cx = x0 + (x1 - x0) * t0 + br.uniform(-2, 2); cz = z0 + (z1 - z0) * t0 + br.uniform(-2, 2)
                for side in (-1, 1):
                    roll = br.random()
                    if kind == "city":
                        t = 4 if roll < 0.26 else (0 if roll < 0.64 else (1 if roll < 0.84 else (3 if roll < 0.9 else 2)))
                    elif kind in ("village", "hilltop"):
                        t = 2 if roll < 0.35 else (1 if roll < 0.65 else 0)
                    else:
                        t = 0 if roll < 0.45 else (1 if roll < 0.7 else (2 if roll < 0.85 else 4))
                    off = 15.0 if t in (0, 1, 2) else (18.0 if t == 4 else 21.0)
                    if horiz:
                        bx, bz, rot = cx + br.uniform(-2, 2), cz + side * off, (0 if side < 0 else 2)
                    else:
                        bx, bz, rot = cx + side * off, cz + br.uniform(-2, 2), (1 if side < 0 else 3)
                    if br.random() < (0.05 if kind == "city" else 0.12):
                        continue
                    place(t, bx, bz, rot, variant=int(br.integers(0, 4)))
                    # back row (old-city lanes) behind the street frontage
                    if kind in ("city", "town") and br.random() < 0.8:
                        t2 = 2 if br.random() < 0.5 else 1
                        if horiz:
                            place(t2, bx + br.uniform(-3, 3), cz + side * (off + 13.0), rot, int(br.integers(0, 4)), pad=1.0, check_road=False)
                        else:
                            place(t2, cx + side * (off + 13.0), bz + br.uniform(-3, 3), rot, int(br.integers(0, 4)), pad=1.0, check_road=False)
    elif kind == "containers":
        for gx in range(-3, 4):
            for gz in range(-3, 4):
                if br.random() < 0.72:
                    place(6, px + gx * 15 + br.uniform(-1, 1), pz + gz * 7.5, 0, int(br.integers(0, 4)), pad=0.6, check_road=False)
        place(3, px - r * 0.8, pz - r * 0.7, 0); place(3, px + r * 0.75, pz - r * 0.72, 1)
        place(8, px - r, pz - r, 0, check_road=False); place(8, px + r, pz + r * 0.8, 0, check_road=False)
    elif kind == "school":      # Kota coaching campus
        place(5, px, pz, 0, check_road=False)
        for dx, dz in ((-0.78, -0.55), (0.78, -0.55), (-0.78, 0.6), (0.78, 0.6), (0, 0.82)):
            place(4, px + dx * r, pz + dz * r, 0 if dz < 0 else 2, check_road=False)
        for dx, dz in ((-0.4, -0.85), (0.4, -0.85)):
            place(0, px + dx * r, pz + dz * r, 0, check_road=False)
    elif kind == "military":    # Pokhran range
        k = r / 170.0
        for gx in (-150, -95, -40):
            place(7, px + gx * k, pz - 70 * k, 0, check_road=False)
        for gx in (40, 90, 140):
            place(9, px + gx * k, pz - 80 * k, 0, check_road=False)
            place(9, px + gx * k, pz - 40 * k, 0, check_road=False)
        for gx in (-120, -60, 0, 60, 120):
            place(4, px + gx * k, pz + 45 * k, 2, check_road=False)
        for cx_, cz_ in ((-0.9, -0.6), (0.9, -0.6), (-0.9, 0.6), (0.9, 0.6)):
            place(8, px + cx_ * r, pz + cz_ * r, 0, check_road=False)
        hx, hz = r * 0.98, r * 0.68
        for (ax, az, bx, bz) in ((-hx, -hz, hx, -hz), (hx, -hz, hx, hz), (hx, hz, 14, hz), (-14, hz, -hx, hz), (-hx, hz, -hx, -hz)):
            walls.append([round(px + ax, 1), round(pz + az, 1), round(px + bx, 1), round(pz + bz, 1), round(h_at(px, pz), 2), 3.2])
    elif kind == "prison":      # Cellular Jail
        place(11, px, pz, 0, check_road=False)
        for cx_, cz_ in ((-26, -20), (26, -20), (-26, 20), (26, 20)):
            place(8, px + cx_, pz + cz_, 0, pad=0.2, check_road=False)
        for (ax, az, bx, bz) in ((-30, -24, 30, -24), (30, -24, 30, 24), (30, 24, 5, 24), (-5, 24, -30, 24), (-30, 24, -30, -24)):
            walls.append([round(px + ax, 1), round(pz + az, 1), round(px + bx, 1), round(pz + bz, 1), round(h_at(px, pz), 2), 5.0])
        for k in range(5):
            place(2, px + br.uniform(-40, 40), pz + br.uniform(30, 45), int(br.integers(0, 4)))
    elif kind == "quarry":      # Jharia coal mines
        for k in range(6):
            place(2, px + br.uniform(-r, r) * 0.8, pz + br.uniform(-r, r) * 0.5, int(br.integers(0, 4)))
        place(3, px + r * 0.95, pz - r * 0.85, 0); place(9, px - r * 0.9, pz + r * 0.9, 0)

# v10 infill: houses that used to sit on the asphalt are re-built in free blocks, facing the nearest road
fill_rng = np.random.default_rng(1010)
infill = 0
for p in pois:
    if p["kind"] not in ("city", "town"):
        continue
    px, pz, r = p["x"], p["z"], p["r"]
    target = int((0.0046 if p["kind"] == "city" else 0.0034) * math.pi * r * r)
    have = sum(1 for b in buildings if (b[1] - px) ** 2 + (b[2] - pz) ** 2 < (r + 12) ** 2)
    for k in range(3000):
        if have >= target:
            break
        a = fill_rng.uniform(0, 2 * math.pi); rr = r * math.sqrt(fill_rng.uniform(0.04, 1.0))
        x, z = px + math.cos(a) * rr, pz + math.sin(a) * rr
        dd, qi = road_dense.query([x, z])
        if dd > 34:            # keep the infill on the street grid (no houses floating in fields)
            continue
        qx, qz = ROAD_PTS[qi]
        if abs(qx - x) > abs(qz - z): rot = 1 if qx > x else 3
        else: rot = 0 if qz > z else 2
        roll = fill_rng.random()
        t = (0 if roll < 0.5 else (1 if roll < 0.8 else 2)) if p["kind"] == "city" else (1 if roll < 0.5 else 2)
        if place(t, x, z, rot, int(fill_rng.integers(0, 4)), pad=1.2):
            have += 1; infill += 1
log("v10 infill buildings:", infill)

# scattered farmhouses / dhabas in the countryside
far = 0
for k in range(5000):
    x, z = br.uniform(80, S - 80), br.uniform(80, S - 80)
    if sample(SD, x, z) < 15 or sample(river_core, x, z) < 12:
        continue
    if min((x - p["x"]) ** 2 + (z - p["z"]) ** 2 - (p["r"] + 45) ** 2 for p in pois) < 0:
        continue
    if h_at(x, z) < 2.5 or h_at(x, z) > 55:
        continue
    t = 0 if br.random() < 0.45 else (1 if br.random() < 0.6 else 2)
    if place(t, x, z, int(br.integers(0, 4)), int(br.integers(0, 4))):
        far += 1
        if br.random() < 0.6:
            place(2, x + br.uniform(13, 18) * (1 if br.random() < 0.5 else -1), z + br.uniform(-5, 5), int(br.integers(0, 4)))
    if far > 190:
        break
log("buildings placed:", len(buildings), "farm", far)

for b in buildings:
    t, x, z, rot, _, w, d, var = b
    hb = max(1.2, np.mean([h_at(x - w / 2, z - d / 2), h_at(x + w / 2, z - d / 2), h_at(x - w / 2, z + d / 2),
                           h_at(x + w / 2, z + d / 2), h_at(x, z)]))
    b[4] = round(float(hb), 3)
    i0 = int((x - w / 2 - 9) / CELL); i1 = int((x + w / 2 + 9) / CELL) + 2
    j0 = int((z - d / 2 - 9) / CELL); j1 = int((z + d / 2 + 9) / CELL) + 2
    i0, j0, i1, j1 = max(i0, 0), max(j0, 0), min(i1, N), min(j1, N)
    sx = X[j0:j1, i0:i1]; sz = Z[j0:j1, i0:i1]
    dx = np.maximum(np.abs(sx - x) - w / 2, 0); dz = np.maximum(np.abs(sz - z) - d / 2, 0)
    wgt = 1.0 - smoothstep(0.5, 8.0, np.sqrt(dx * dx + dz * dz))
    H[j0:j1, i0:i1] = H[j0:j1, i0:i1] * (1 - wgt) + (hb - 0.06) * wgt
# rivers always win in their channel (keeps them continuous for boats)
H = np.where(river_core < 2.0, np.minimum(H, river_target(river_core)), H)

# ------------------------------------------------------------------ vegetation, rocks, vehicles
log("vegetation...")
slope_x = ndimage.sobel(H, 1) / (8 * CELL); slope_z = ndimage.sobel(H, 0) / (8 * CELL)
slope = np.sqrt(slope_x ** 2 + slope_z ** 2)
forest = fbm(5, 6, seed0=70) + 0.12 * fbm(3, 24, seed0=71)
dist_bld = np.ones_like(H)
for b in buildings:
    t, x, z, rot, hb, w, d, var = b
    i0 = int((x - w / 2 - 5) / CELL); i1 = int((x + w / 2 + 5) / CELL) + 2
    j0 = int((z - d / 2 - 5) / CELL); j1 = int((z + d / 2 + 5) / CELL) + 2
    dist_bld[max(j0, 0):min(j1, N), max(i0, 0):min(i1, N)] = 0
for o in occupied:
    i0 = int((o[0] - 4) / CELL); i1 = int((o[2] + 4) / CELL) + 2
    j0 = int((o[1] - 4) / CELL); j1 = int((o[3] + 4) / CELL) + 2
    dist_bld[max(j0, 0):min(j1, N), max(i0, 0):min(i1, N)] = 0
town_mask = np.zeros_like(H)
for p in pois:
    town_mask = np.maximum(town_mask, 1.0 - smoothstep(p["r"] * 0.7, p["r"] * 1.05, np.sqrt((X - p["x"]) ** 2 + (Z - p["z"]) ** 2)))

# regional tree style: 0 broadleaf, 1 pine (mountains / NE), 2 coconut palm (south coasts, Andaman)
palm_zone = ((LAT < 21.5) & (SD < 140)) | ((LAT < 13.8) & (LON > 92.0)) | ((LAT < 13.0) & (LON < 78.0))
pine_zone = (himal > 0.35) | (ne > 0.5)
desert = thar > 0.4
lush = boxmask(74.5, 89.0, 24.0, 30.5, 0.5) * (1 - thar) + boxmask(89.5, 97.5, 21.8, 28.5, 0.4) + (palm_zone * 0.8)
trees = []
cand = rng.random((N, N)) < 0.16
ok = cand & (H > 2.0) & (H < 95) & (slope < 0.6) & (road_mask_main < 0.05) & (dist_bld > 0.5) & (river_core > 4.0)
dens = np.clip((forest + 0.14) * 4.0 + lush * 0.35, 0.05, 1) * (1 - town_mask * 0.9) * np.where(desert, 0.04, 1.0)
dens *= np.where(rann > 0.3, 0.0, 1.0)
ok &= rng.random((N, N)) < dens
for j, i in zip(*np.where(ok)):
    x = i * CELL + rng.uniform(-1.2, 1.2); z = j * CELL + rng.uniform(-1.2, 1.2)
    if palm_zone[j, i] and rng.random() < 0.85:
        kind = 2
    elif pine_zone[j, i] or H[j, i] > 45:
        kind = 1
    else:
        kind = 1 if (forest[j, i] > 0.06 and rng.random() < 0.3) else 0
    trees.append([round(x, 1), round(z, 1), int(kind), round(float(rng.uniform(0.8, 1.3)), 2)])
lone = (rng.random((N, N)) < 0.0012) & (H > 2.2) & (H < 60) & (slope < 0.5) & (road_mask_main < 0.05) & (dist_bld > 0.5) & (river_core > 5)
for j, i in zip(*np.where(lone)):
    kind = 2 if palm_zone[j, i] else int(rng.integers(0, 2))
    trees.append([round(i * CELL, 1), round(j * CELL, 1), kind, round(float(rng.uniform(0.9, 1.35)), 2)])
log("trees:", len(trees), "palms", sum(1 for t in trees if t[2] == 2))

rocks = []
rk_ = (rng.random((N, N)) < 0.003) & (H > 1.0) & (road_mask_main < 0.05) & (dist_bld > 0.5) & (river_core > 3)
rk_ |= (rng.random((N, N)) < 0.03) & (slope > 0.45) & (H > 2) & (road_mask_main < 0.05) & (dist_bld > 0.5)
rk_ |= (rng.random((N, N)) < 0.006) & desert & (H > 1.5) & (dist_bld > 0.5) & (road_mask_main < 0.05)
for j, i in zip(*np.where(rk_)):
    rocks.append([round(i * CELL + rng.uniform(-1, 1), 1), round(j * CELL + rng.uniform(-1, 1), 1), round(float(rng.uniform(0.7, 2.2)), 2)])
log("rocks:", len(rocks))

vehicles = []
main_roads = [r for r in road_data if r["kind"] == 0 and len(r["pts"]) > 8]
for k in range(40):
    rd = main_roads[int(rng.integers(0, len(main_roads)))]
    pts = rd["pts"]
    q = int(rng.integers(2, len(pts) - 2))
    a, b = pts[q], pts[q + 1]
    if h_at(a[0], a[1]) < 1.0:
        continue
    yaw = math.atan2(b[0] - a[0], b[1] - a[1])
    nx, nz = math.cos(yaw), -math.sin(yaw)
    vehicles.append([round(a[0] + nx * 7.0, 1), round(a[1] + nz * 7.0, 1), round(yaw, 3), int(rng.integers(0, 2))])

# ------------------------------------------------------------------ export height
H = H.astype(np.float32)
minH, maxH = float(H.min()), float(H.max())
q = np.round((H - minH) / (maxH - minH) * 65535).astype(np.uint16)
with open(OUT + "/map/bharat_h.bin", "wb") as f:
    f.write(np.array([0x4D485847, N], np.uint32).tobytes())
    f.write(np.array([CELL, minH, maxH], np.float32).tobytes())
    f.write(q.tobytes())
log("height exported", minH, maxH)

# ------------------------------------------------------------------ colour map
log("colour map...", CN)
up = CN / N
def Z_(A): return ndimage.zoom(A.astype(np.float32), up, order=1)[:CN, :CN]
Hc, Sc, Fc, Tc = Z_(H), Z_(slope), Z_(forest), Z_(town_mask)
LONc, LATc, SDc = Z_(LON), Z_(LAT), Z_(SD)
THc, HIc, RNc, NEc, DCc = Z_(thar), Z_(himal), Z_(rann), Z_(ne), Z_(deccan)
RCc = Z_(np.minimum(river_core, 200.0))

def cnoise(res, seed):
    return noise(res, CN, seed=seed)
n1 = cnoise(48, 101); n2 = cnoise(260, 102); n3 = cnoise(900 if not PREVIEW else 300, 103); fld = cnoise(14, 104)
n4 = cnoise(2048 if not PREVIEW else 512, 105)
grassA = np.array([0.34, 0.50, 0.19]); grassB = np.array([0.48, 0.58, 0.25]); grassC = np.array([0.28, 0.42, 0.16])
dryA = np.array([0.58, 0.54, 0.32]); redsoil = np.array([0.62, 0.38, 0.24]); dirt = np.array([0.47, 0.39, 0.28])
rock = np.array([0.50, 0.48, 0.45]); snow = np.array([0.93, 0.95, 0.98]); sand = np.array([0.86, 0.77, 0.56])
desert_c = np.array([0.87, 0.72, 0.48]); salt = np.array([0.94, 0.93, 0.89]); wet = np.array([0.55, 0.50, 0.38])
forestC = np.array([0.18, 0.32, 0.12]); lushC = np.array([0.20, 0.42, 0.14]); mustard = np.array([0.88, 0.78, 0.16])
mangrove = np.array([0.14, 0.28, 0.12]); townG = np.array([0.55, 0.50, 0.42])
t = n1[..., None]
img = grassA * (1 - t) + grassB * t
img = img * (1 - (n2[..., None] * 0.35)) + grassC * (n2[..., None] * 0.35)
# Deccan: drier with red-soil patches in the south interior
dw = (DCc * 0.75)[..., None]
img = img * (1 - dw) + (dryA * (1 - n2[..., None]) + redsoil * n2[..., None] * 0.6 + dryA * n2[..., None] * 0.4) * dw
# patchwork farm fields across the plains, bright mustard (sarson) in Punjab / Haryana / UP
gx = (np.arange(CN) * S / CN)
FX, FZ = np.meshgrid(gx, gx)
cellf = ((FX // 46).astype(np.int32) * 73856093 ^ (FZ // 36).astype(np.int32) * 19349663) & 1023
plains = (Sc < 0.22) & (Tc < 0.2) & (THc < 0.3) & (HIc < 0.3) & (Hc > 1.5)
f1 = (cellf % 5 == 0) & (fld > 0.42) & plains
img[f1] = img[f1] * 0.35 + dryA * 0.65
north_pl = (LATc > 26.0) & (LONc < 84.5)
f2 = (cellf % 4 == 1) & plains & north_pl
img[f2] = img[f2] * 0.25 + mustard * 0.75
f3 = (cellf % 7 == 3) & plains
stripe = (np.sin(FX * 1.6 + FZ * 0.08) > 0)[..., None]
img[f3] = (img * 0.45 + np.where(stripe, grassB * 1.1, grassC * 1.1) * 0.55)[f3]
# lush green: Kerala / Konkan coast, North-East, Bengal
lushw = np.clip(((SDc < 150) & (LATc < 21.5) & (LONc < 78)) * 0.7 + NEc * 0.6 + ((LONc > 86.5) & (LATc < 26.5) & (LONc < 89.3)) * 0.4, 0, 0.8)[..., None]
img = img * (1 - lushw) + lushC * lushw
fw = np.clip((Fc + 0.08) * 5.5, 0, 1)[..., None] * (1 - Tc[..., None]) * (1 - THc[..., None])
img = img * (1 - fw * 0.75) + forestC * (fw * 0.75)
# Thar desert sand with dune shading
dune_shade = np.clip(0.9 + (Z_(slope_x) * -1.2), 0.7, 1.15)[..., None]
tw = np.clip(THc * 1.2, 0, 1)[..., None]
img = img * (1 - tw) + desert_c * dune_shade * tw
# Sundarbans mangrove
mg = ((LONc > 88.0) & (LONc < 89.2) & (LATc < 22.3) & (Hc < 3.5)).astype(np.float32)[..., None] * 0.8
img = img * (1 - mg) + mangrove * mg
# Rann of Kutch salt
rw2 = np.clip(RNc * 1.4, 0, 1)[..., None]
img = img * (1 - rw2) + salt * rw2
# rock on steep slopes, snow on the Himalaya
rw = np.clip((Sc - 0.38) * 3.5, 0, 1)[..., None]
img = img * (1 - rw) + rock * rw
sw_ = (smoothstep(58.0, 74.0, Hc) * (1 - smoothstep(0.9, 1.6, Sc)))[..., None]
img = img * (1 - sw_) + snow * sw_
img = img * (1 - Tc[..., None] * 0.55) + (townG * 0.6 + dirt * 0.4) * (Tc[..., None] * 0.55)
bw = ((1 - smoothstep(1.2, 2.8, Hc)) * (SDc < 40))[..., None]
img = img * (1 - bw) + sand * bw
ww = (1 - smoothstep(-0.6, 0.6, Hc))[..., None]
img = img * (1 - ww) + wet * ww
img *= (0.9 + 0.2 * n3[..., None]) * (0.94 + 0.12 * n4[..., None])
img *= (0.95 + 0.08 * np.clip(Hc / 40.0, 0, 1))[..., None]

im = Image.fromarray((np.clip(img, 0, 1) * 255).astype(np.uint8))
dr = ImageDraw.Draw(im, "RGBA")
sc = CN / S
for kind in (1, 2, 0):
    for rdd in road_data:
        if rdd["kind"] != kind:
            continue
        pts = [(p[0] * sc, p[1] * sc) for p in rdd["pts"]]
        w = rdd["w"] * sc
        if kind == 0:
            dr.line(pts, fill=(96, 92, 84, 255), width=int(w + 5 * sc), joint="curve")
            dr.line(pts, fill=(58, 58, 60, 255), width=int(w), joint="curve")
        elif kind == 2:
            dr.line(pts, fill=(84, 80, 72, 255), width=int(w + 3 * sc), joint="curve")
            dr.line(pts, fill=(70, 68, 66, 255), width=int(w), joint="curve")
        else:
            dr.line(pts, fill=(122, 98, 70, 255), width=int(w), joint="curve")
for rdd in road_data:
    if rdd["kind"] == 0:
        pts = [(p[0] * sc, p[1] * sc) for p in rdd["pts"]]
        for k in range(0, len(pts) - 1, 2):
            dr.line([pts[k], pts[k + 1]], fill=(232, 212, 120, 230), width=max(1, int(0.3 * sc * 2)))
for b in buildings:
    t_, x, z, rot, hb, w, d, var = b
    m = 2.2
    dr.rectangle([(x - w / 2 - m) * sc, (z - d / 2 - m) * sc, (x + w / 2 + m) * sc, (z + d / 2 + m) * sc], fill=(112, 106, 96, 200))
LM_GROUND = {"taj": (236, 232, 222, 255), "golden_temple": (238, 236, 230, 255), "india_gate": (190, 170, 140, 255),
             "gateway": (180, 170, 150, 255), "victoria": (210, 210, 200, 255), "haunted": (70, 62, 54, 255)}
for lm in landmarks:
    col = LM_GROUND.get(lm["type"], (160, 150, 135, 255))
    x, z, w2, d2 = lm["x"], lm["z"], lm["w"] / 2, lm["d"] / 2
    dr.rectangle([(x - w2) * sc, (z - d2) * sc, (x + w2) * sc, (z + d2) * sc], fill=col)
for wl in walls:
    dr.line([(wl[0] * sc, wl[1] * sc), (wl[2] * sc, wl[3] * sc)], fill=(100, 100, 96, 255), width=int(2.5 * sc))
im = im.filter(ImageFilter.GaussianBlur(0.45 if not PREVIEW else 0.2))
im.save(OUT + "/map/bharat_color.jpg", quality=96, subsampling=0)
log("colour map saved", os.path.getsize(OUT + "/map/bharat_color.jpg"))

# minimap: colour map + water + landmark marks
mini = im.resize((1024, 1024), Image.LANCZOS)
Hm = ndimage.zoom(H, 1024 / N, order=1)[:1024, :1024]
ma = np.array(mini).astype(np.float32)
water = (Hm < 0.0)[..., None]
deep = np.clip(-Hm / 12.0, 0, 1)[..., None]
wc = np.array([66, 146, 178]) * (1 - deep) + np.array([22, 70, 120]) * deep
ma = np.where(water, wc, ma)
mi = Image.fromarray(ma.astype(np.uint8))
md = ImageDraw.Draw(mi, "RGBA")
s2 = 1024 / S
for b in buildings:
    t_, x, z, rot, hb, w, d, var = b
    md.rectangle([(x - w / 2) * s2, (z - d / 2) * s2, (x + w / 2) * s2, (z + d / 2) * s2], fill=(180, 170, 160, 255), outline=(70, 60, 55, 255))
# coastline = India's border, drawn in saffron like an atlas
coast = (ndimage.zoom(SD, 1024 / N, order=1)[:1024, :1024] > 0)
edge = coast ^ ndimage.binary_erosion(coast, iterations=2)
mia = np.array(mi)
mia[edge] = (mia[edge] * 0.3 + np.array([255, 153, 51]) * 0.7).astype(np.uint8)
Image.fromarray(mia).save(OUT + "/map/bharat_mini.jpg", quality=92)

LABELS = [("BHARAT", 79.0, 23.4, 3), ("ARABIAN SEA", 66.9, 15.5, 2), ("BAY OF BENGAL", 87.8, 15.6, 2),
          ("INDIAN OCEAN", 79.5, 6.6, 2), ("HIMALAYAS", 79.8, 32.8, 1), ("THAR DESERT", 71.2, 27.2, 1),
          ("DECCAN PLATEAU", 76.6, 18.3, 1), ("ANDAMAN", 93.9, 13.2, 1)]
labels = []
for txt, lo, la, sz in LABELS:
    x, z = ll(lo, la)
    labels.append({"text": txt, "x": round(min(max(x, 70), S - 70), 1), "z": round(min(max(z, 40), S - 30), 1), "size": sz})

layout = {
    "name": "BHARAT", "size": S, "N": N, "cell": CELL, "sea": 0.0,
    "pois": [{"name": p["name"], "x": p["x"], "z": p["z"], "r": p["r"], "kind": p["kind"], "y": round(h_at(p["x"], p["z"]), 2),
              "state": p["state"], "food": p["food"], "foodHi": p["foodHi"], "hp": p["hp"], "buff": p["buff"]} for p in pois],
    "buildings": buildings,
    "walls": walls,
    "roads": [{"kind": r["kind"], "w": r["w"], "pts": [[p[0], p[1]] for p in (r["pts"][::2] + ([r["pts"][-1]] if (len(r["pts"]) - 1) % 2 else []))]}
              for r in road_data],   # v10.1: keep the true end point (junction) when down-sampling
    "bridges": bridges,
    "trees": trees,
    "rocks": rocks,
    "vehicles": vehicles,
    "landmarks": landmarks,
    "labels": labels,
    "rivers": [{"name": n, "pts": [[round(x, 1), round(z, 1)] for x, z in pts]} for n, pts, hw in river_lines],
}
with open(OUT + "/map/bharat_layout.json", "w", encoding="utf-8") as f:
    json.dump(layout, f, separators=(",", ":"), ensure_ascii=False)
log("layout saved", os.path.getsize(OUT + "/map/bharat_layout.json"), "buildings", len(buildings), "trees", len(trees),
    "rocks", len(rocks), "bridges", len(bridges), "landmarks", len(landmarks))
# v10.1: repair pass - dead ends, road-following bridges, steep banks; then sync the colour maps
import shutil, subprocess
_here = os.path.dirname(os.path.abspath(__file__))
shutil.copy(OUT + "/map/bharat_layout.json", OUT + "/map/_layout_prefix.json")
subprocess.check_call([sys.executable, _here + "/fix_roads.py", OUT])
for _img in ("bharat_color.jpg", "bharat_mini.jpg"):
    subprocess.check_call([sys.executable, _here + "/repaint_roads.py", OUT + "/map/_layout_prefix.json",
                           OUT + "/map/bharat_layout.json", OUT + "/map/" + _img])
os.remove(OUT + "/map/_layout_prefix.json")
print("BHARAT_DONE")

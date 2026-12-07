"""v10.1: keep the baked terrain colour map in sync with the repaired road network.
Road stubs that fix_roads.py removed are in-painted with the surrounding ground; new connector roads are painted
with the same asphalt + gravel shoulder look as the baker's roads.  Usage: repaint_roads.py old.json new.json img"""
import json, sys, numpy as np, cv2
old, new, img = sys.argv[1:4]
Lo = json.load(open(old)); Ln = json.load(open(new))
im = cv2.imread(img); Hh, Ww = im.shape[:2]; K = Ww / Lo["size"]
def mask(L, extra, scale=1.0):
    m = np.zeros((Hh, Ww), np.uint8)
    for r in L["roads"]:
        hw = (4.6 if r["kind"] == 0 else (3.3 if r["kind"] == 1 else 3.8)) * scale + extra
        pts = (np.array(r["pts"])[:, :2] * K * 8).astype(np.int32)
        cv2.polylines(m, [pts], False, 255, max(1, int(2 * hw * K)), cv2.LINE_AA, shift=3)
    return m
mo = mask(Lo, 2.5); mn = mask(Ln, 3.5)
removed = cv2.bitwise_and(mo, cv2.bitwise_not(mn))
removed = cv2.dilate((removed > 40).astype(np.uint8) * 255, np.ones((3, 3), np.uint8))
print("pixels in-painted:", int((removed > 0).sum()))
if removed.any():
    im = cv2.inpaint(im, removed, 9, cv2.INPAINT_TELEA)
# the baker's street asphalt: darkest third of the samples on old street centre lines (skips paint / sand)
smp = []
for r in Lo["roads"]:
    if r["kind"] != 2: continue
    for x, z in np.array(r["pts"])[::3, :2]:
        px, pz = int(x * K), int(z * K)
        if 0 <= px < Ww and 0 <= pz < Hh and mo[pz, px] > 200: smp.append(im[pz, px])
smp = np.array(smp, float); lum = smp.sum(1)
asph = np.median(smp[lum <= np.percentile(lum, 33)], 0) if len(smp) else np.array([72, 72, 74])
print("asphalt BGR", asph.round())
oldset = {tuple(map(tuple, r["pts"][:2])) for r in Lo["roads"]}
added = 0
mo_core = mask(Lo, 0.0)
for r in Ln["roads"]:
    pts = np.array(r["pts"])[:, :2]
    # paint only parts not already painted by the baker
    q = (pts * K).astype(int)
    inside = [mo_core[min(Hh - 1, max(0, z)), min(Ww - 1, max(0, x))] > 128 for x, z in q]
    if all(inside): continue
    hw = 4.6 if r["kind"] == 0 else (3.3 if r["kind"] == 1 else 3.8)
    p8 = (pts * K * 8).astype(np.int32)
    cv2.polylines(im, [p8], False, (120, 128, 132), max(1, int(2 * (hw + 1.6) * K)), cv2.LINE_AA, shift=3)
    cv2.polylines(im, [p8], False, tuple(int(c) for c in asph), max(1, int(2 * hw * K)), cv2.LINE_AA, shift=3)
    added += 1
print("roads painted:", added)
cv2.imwrite(img, im, [cv2.IMWRITE_JPEG_QUALITY, 92])

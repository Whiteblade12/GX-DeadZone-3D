import struct, numpy as np, math, pygltflib
from PIL import Image, ImageDraw
A="/workspaces/GX-DeadZone-3D/assets"
raw=open(A+"/models/soldier.gxm","rb").read()
mg,nv,ni=struct.unpack("<III",raw[:12])
V=np.frombuffer(raw[12:12+nv*64],dtype="<f4").reshape(nv,16)
I=np.frombuffer(raw[12+nv*64:12+nv*64+ni*2],dtype="<u2").reshape(-1,3)
pos,nrm,uv,jn,wg=V[:,0:3],V[:,3:6],V[:,6:8],V[:,8:12].astype(int),V[:,12:16]
ra=open(A+"/models/soldier_anims.gxa","rb").read()
_,NC,NF,NB=struct.unpack("<IIII",ra[:16])
bones=np.frombuffer(ra[16:16+NC*NF*NB*48],dtype="<f4").reshape(NC,NF,NB,3,4)
guns=np.frombuffer(ra[16+NC*NF*NB*48:],dtype="<f4").reshape(NC,NF,4,4)
tex=np.asarray(Image.open(A+"/textures/char_1.jpg").convert("RGB"),dtype=np.float32)/255.
TH,TW,_=tex.shape
def lg(p):
    r=open(p,"rb").read(); _,n=struct.unpack("<II",r[:8]); a=np.frombuffer(r[8:],dtype="<f4").reshape(n,11); return a
W,H=1500,620
cv=np.full((H,W,3),[0.13,0.17,0.23],np.float32); zb=np.full((H,W),1e9,np.float32)
L=np.array([-0.42,0.78,0.52]);L/=np.linalg.norm(L)
def raster(sx,sy,sz,cols,tris,uvs=None,lit=None):
    for t,f in enumerate(tris):
        i0,i1,i2=f
        x0,y0,x1,y1,x2,y2=sx[i0],sy[i0],sx[i1],sy[i1],sx[i2],sy[i2]
        xmin=max(0,int(min(x0,x1,x2)));xmax=min(W-1,int(max(x0,x1,x2)));ymin=max(0,int(min(y0,y1,y2)));ymax=min(H-1,int(max(y0,y1,y2)))
        if xmin>xmax or ymin>ymax: continue
        ar=(x1-x0)*(y2-y0)-(x2-x0)*(y1-y0)
        if abs(ar)<1e-9: continue
        ys,xs=np.mgrid[ymin:ymax+1,xmin:xmax+1]
        w0=((x1-xs)*(y2-ys)-(x2-xs)*(y1-ys))/ar; w1=((x2-xs)*(y0-ys)-(x0-xs)*(y2-ys))/ar; w2=1-w0-w1
        m=(w0>=0)&(w1>=0)&(w2>=0)
        if not m.any(): continue
        z=w0*sz[i0]+w1*sz[i1]+w2*sz[i2]
        sub=zb[ymin:ymax+1,xmin:xmax+1]; m&=z<sub
        if not m.any(): continue
        sub[m]=z[m]
        if uvs is not None:
            u=(w0*uvs[i0,0]+w1*uvs[i1,0]+w2*uvs[i2,0])%1; v=(w0*uvs[i0,1]+w1*uvs[i1,1]+w2*uvs[i2,1])%1
            l=w0*lit[i0]+w1*lit[i1]+w2*lit[i2]
            c=tex[(v*(TH-1)).astype(int),(u*(TW-1)).astype(int)]*l[...,None]
        else:
            c=np.broadcast_to(cols[t],(ymax-ymin+1,xmax-xmin+1,3))
        cv[ymin:ymax+1,xmin:xmax+1][m]=np.clip(c[m],0,1)
p4=np.column_stack([pos,np.ones(nv)])
for gi in range(5):
    cid,fi,yaw=((8 if gi==0 else 0),4,62) if gi!=4 else (3,2,62)
    SM=np.zeros((22,4,4),np.float32); SM[:,:3,:]=bones[cid,fi]; SM[:,3,3]=1
    M=sum(SM[jn[:,k]]*wg[:,k,None,None] for k in range(4))
    sp=np.einsum("vij,vj->vi",M,p4)[:,:3]; sn=np.einsum("vij,vj->vi",M[:,:3,:3],nrm)
    sn/=np.linalg.norm(sn,axis=1,keepdims=True)+1e-8
    a=math.radians(yaw); R=np.array([[math.cos(a),0,math.sin(a)],[0,1,0],[-math.sin(a),0,math.cos(a)]])
    pr=sp@R.T; nr=sn@R.T
    cx=150+gi*300; cy=600; sc=320.
    lit=np.clip(0.38+0.72*np.maximum(0,nr@L),0.3,1.2)
    raster(cx+pr[:,0]*sc, cy-pr[:,1]*sc, -pr[:,2], None, I, uv, lit)
    g=lg(f"{A}/models/gun_{gi}.gxm"); gp=g[:,0:3]; gn=g[:,3:6]; gc=g[:,6:9]
    GM=guns[cid,fi].T
    gw=(gp@GM[:3,:3].T+GM[:3,3])@R.T; gnw=(gn@GM[:3,:3].T)@R.T
    tris=np.arange(len(gp)).reshape(-1,3)
    cols=np.clip(gc[0::3]*(0.5+0.7*np.abs(gnw[0::3]@L))[:,None]*1.3+0.05,0,1)
    raster(cx+gw[:,0]*sc, cy-gw[:,1]*sc, -gw[:,2], cols, tris)
im=Image.fromarray((cv*255).astype(np.uint8)); d=ImageDraw.Draw(im)
for i,n in enumerate(["G18 PISTOL","M1887 SHOTGUN","MP40 SMG","SCAR-L + OPTIC","AWM (ADS)"]): d.text((40+i*300,15),n,fill=(255,214,58))
im.save("/tmp/qa_guns_hands.png")
print("ok")

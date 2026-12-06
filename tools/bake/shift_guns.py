import struct, numpy as np
A="/workspaces/GX-DeadZone-3D/assets/models"
SH={0:(0.02,-0.025),1:(0.0,-0.045),2:(-0.10,-0.035),3:(-0.05,-0.06),4:(-0.02,-0.035)}
for gi,(dz,dy) in SH.items():
    r=open(f"{A}/gun_{gi}.gxm","rb").read(); mg,n=struct.unpack("<II",r[:8])
    a=np.frombuffer(r[8:],dtype="<f4").reshape(n,11).copy()
    a[:,1]+=dy; a[:,2]+=dz
    open(f"{A}/gun_{gi}.gxm","wb").write(struct.pack("<II",mg,n)+a.astype("<f4").tobytes())
    print(gi,"muzzle z=%.3f"%a[:,2].max())

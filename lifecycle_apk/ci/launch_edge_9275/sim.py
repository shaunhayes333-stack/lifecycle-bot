import numpy as np,pickle
def sim(O,H,L,C,V,sl,arm,give,holdBars,tp1=None,frac1=0.0,cost=3.2,dead=None):
    n,T=O.shape; e=O[:,0].copy()
    rem=np.ones(n); real=np.zeros(n); peak=e.copy(); alive=np.ones(n,bool); taken=np.zeros(n,bool); lastc=e.copy()
    for j in range(T):
        if not alive.any(): break
        valid=V[:,j]&~np.isnan(O[:,j])
        end=alive&((~valid)|(j>=holdBars))
        if end.any():
            real[end]+=rem[end]*(lastc[end]/e[end]-1); alive&=~end
        a=alive
        armed=(peak/e-1)>=arm
        line=np.where(armed,peak*(1-give),e*(1-sl))
        hit=a&(L[:,j]<=line)
        if hit.any():
            if j+1<T:
                nx=np.where(V[:,j+1]&~np.isnan(O[:,j+1]),O[:,j+1],C[:,j])
            else: nx=C[:,j]
            fill=np.minimum(nx,line)
            real[hit]+=rem[hit]*(fill[hit]/e[hit]-1); alive&=~hit
        if tp1 is not None:
            tp=alive&~taken&(H[:,j]>=e*(1+tp1))
            if tp.any():
                f=min(frac1,1.0)
                real[tp]+=f*tp1*rem[tp]/rem[tp]*1.0 if False else f*tp1
                rem[tp]-=f; taken|=tp
                if f>=1.0: alive&=~tp
        if dead is not None and j==dead[0]:
            d=alive&((C[:,j]/e-1)<dead[1])
            real[d]+=rem[d]*(C[d,j]/e[d]-1); alive&=~d
        upd=alive&valid
        peak=np.where(upd,np.maximum(peak,H[:,j]),peak)
        lastc=np.where(valid,C[:,j],lastc)
    if alive.any(): real[alive]+=rem[alive]*(lastc[alive]/e[alive]-1)
    return real*100-cost

import numpy as np
def sim2(O,H,L,C,V,sl,armMult,lineFn,holdBars,rungs=(),cost=3.2):
    """armMult: peak multiple at which the profit line arms; lineFn(peakMult array)->line multiple; rungs: [(mult, fraction of remaining)]"""
    n,T=O.shape; e=O[:,0].copy()
    rem=np.ones(n); real=np.zeros(n); peak=e.copy(); alive=np.ones(n,bool); lastc=e.copy(); took=np.zeros((n,len(rungs)),bool)
    for j in range(T):
        if not alive.any(): break
        valid=V[:,j]&~np.isnan(O[:,j])
        end=alive&((~valid)|(j>=holdBars))
        # once armed, the time limit does not close a runner (the trail does)
        end&=~((peak/e)>=armMult)|(~valid)
        if end.any(): real[end]+=rem[end]*(lastc[end]/e[end]-1); alive&=~end
        pm=peak/e; armed=pm>=armMult
        line=np.where(armed,e*lineFn(pm),e*(1-sl))
        hit=alive&(L[:,j]<=line)
        if hit.any():
            nx=np.where(V[:,j+1]&~np.isnan(O[:,j+1]),O[:,j+1],C[:,j]) if j+1<T else C[:,j]
            fill=np.minimum(nx,line); real[hit]+=rem[hit]*(fill[hit]/e[hit]-1); alive&=~hit
        for k,(m,f) in enumerate(rungs):
            tp=alive&~took[:,k]&(H[:,j]>=e*m)
            if tp.any(): q=rem[tp]*f; real[tp]+=q*(m-1); rem[tp]-=q; took[tp,k]=True
        upd=alive&valid; peak=np.where(upd,np.maximum(peak,H[:,j]),peak); lastc=np.where(valid,C[:,j],lastc)
    if alive.any(): real[alive]+=rem[alive]*(lastc[alive]/e[alive]-1)
    return real*100-cost

import pickle,numpy as np
from sklearn.ensemble import HistGradientBoostingRegressor,HistGradientBoostingClassifier
names,X,y,t,pa,idx=pickle.load(open('run17/feat.pkl','rb'))
o=np.argsort(t); X,y,t,pa=X[o],y[o],t[o],pa[o]
n=len(y); cut=int(n*0.6); tr=np.arange(n)<cut; te=~tr
print('train mean %+.2f n%d  test mean %+.2f n%d'%(y[tr].mean(),tr.sum(),y[te].mean(),te.sum()))
yc=np.clip(y,-60,300)
reg=HistGradientBoostingRegressor(max_iter=300,learning_rate=0.03,max_leaf_nodes=15,min_samples_leaf=80,l2_regularization=1.0,random_state=1).fit(X[tr],yc[tr])
clf=HistGradientBoostingClassifier(max_iter=300,learning_rate=0.03,max_leaf_nodes=15,min_samples_leaf=80,l2_regularization=1.0,random_state=1).fit(X[tr],(y[tr]>50).astype(int))
for nm,s in [('reg',reg.predict(X[te])),('runnerProb',clf.predict_proba(X[te])[:,1])]:
    q=np.quantile(s,[.5,.7,.8,.9,.95])
    print(nm,' '.join('top%2d%%: n%4d mean %+6.2f se %.2f win %.2f'%(int(round((1-p)*100)),(s>=v).sum(),y[te][s>=v].mean(),y[te][s>=v].std()/np.sqrt((s>=v).sum()),(y[te][s>=v]>0).mean()) for p,v in zip([.5,.7,.8,.9,.95],q)))
    dec=np.digitize(s,np.quantile(s,np.linspace(0,1,11)[1:-1]))
    print('  deciles',' '.join('%+.1f'%y[te][dec==d].mean() for d in range(10)))
from sklearn.inspection import permutation_importance
pi=permutation_importance(clf,X[te],(y[te]>50).astype(int),n_repeats=3,random_state=0,scoring='roc_auc')
print(sorted(zip(pi.importances_mean.round(4),names),reverse=True)[:15])
from sklearn.metrics import roc_auc_score
print('AUC runner>+50 test',roc_auc_score((y[te]>50).astype(int),clf.predict_proba(X[te])[:,1]))

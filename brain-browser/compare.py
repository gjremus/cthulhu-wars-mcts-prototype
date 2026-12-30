import sys
# compare two parity outputs number by number
a,b=[open(f).read().split('\n') for f in sys.argv[1:3]]
def p(l):
    h=l.split(' v=')
    if len(h)<2: return l,[]
    v,q=h[1].split(' p='); return h[0],[float(v)]+[float(x) for x in q.split(',')]
worst=0; bad=[]
for x,y in zip(a,b):
    (h,u),(k,w)=p(x),p(y)
    if h!=k or len(u)!=len(w): bad.append((x[:80],y[:80])); continue
    d=max([abs(i-j) for i,j in zip(u,w)] or [0]); worst=max(worst,d)
    if d>2e-6: bad.append((h,d))
print(len(a),len(b),'lines; worst difference',worst,'; lines that differ',len(bad),bad[:4])

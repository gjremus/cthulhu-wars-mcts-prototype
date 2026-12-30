python3 - <<'P'
import glob,os,collections as C
D=os.path.expanduser('~/cwo/bot-corpus-v2741/'); R=C.defaultdict(lambda:[0,0]); ends=C.Counter(); lowds=0; nw=C.Counter()
for f in glob.glob(D+'stats/*.tsv'):
    opts=None
    for l in open(f):
        t=l.rstrip('\n').split('\t')
        if t[0]=='G':
            h=open(D+'games/'+t[1]+'.log').readlines()[2]; opts=set(h.split()[1:]); win=t[2]; pc=t[6]; turn=int(t[3])
            if win=='': nw[pc]+=1
        elif t[0]=='F':
            if t[1]=='DS' and t[2]=='true' and int(t[5])<6: lowds+=1
            if t[1]=='AN':
                s=int(t[5])==6
                for k,b in (('all',1),('5 players',pc=='5'),('4 players',pc=='4'),('3 players',pc=='3'),('neutral monsters','UseGhast' in opts),('no neutral monsters','UseGhast' not in opts),('iGOOs','UseByatis' in opts),('no iGOOs','UseByatis' not in opts),('High Priests','HighPriests' in opts),('no High Priests','HighPriests' not in opts),('neither',not opts&{'UseGhast','UseByatis','HighPriests'})):
                    if b: R[k][0]+=1;R[k][1]+=s
for k,(n,s) in R.items(): print(f'AN {k}: {100*s/n:.0f}% of {n}')
print('DS wins under 6 books',lowds,'no-winner by players',dict(nw))
P

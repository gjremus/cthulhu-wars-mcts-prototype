import sys,glob,collections as C
PC=sys.argv[2] if len(sys.argv)>2 else None
FS='GC CC BG YS SL WW OW AN FB TS DS'.split()
SUM={'GC':4.4,'CC':9.3,'BG':10.9,'YS':3.6,'SL':5.3,'WW':4.0,'OW':7.1,'AN':7.8,'FB':6.2,'TS':4.1,'DS':7.3}
SIX={'GC':96,'CC':64,'BG':60,'YS':85,'SL':80,'WW':79,'OW':16,'AN':79,'FB':74,'TS':59,'DS':91}
n=C.Counter();w=C.Counter();six=C.Counter();s=C.Counter();z=C.Counter();g=C.Counter();G=E=none=0;pcs=C.Counter();steps=0
for f in glob.glob(sys.argv[1]+'/stats/*.tsv'):
    cur=None;ok=False;c=C.Counter();seats=[]
    def close():
        for x in seats: s[x]+=c[x]; z[x]+=c[x]==0
    for l in open(f):
        t=l.rstrip('\n').split('\t')
        if t[0] in 'GE':
            if ok: close()
            c=C.Counter();seats=[];ok=t[0]=='G' and (PC is None or t[6]==PC)
            if ok: G+=1;none+=t[2]=='';pcs[t[6]]+=1;steps+=int(t[4])
            elif t[0]=='E': E+=1
        elif not ok: continue
        elif t[0]=='F': seats.append(t[1]);n[t[1]]+=1;w[t[1]]+=t[2]=='true';six[t[1]]+=int(t[5])==6;g[t[1]]+=int(t[6])
        elif t[0]=='C' and t[2].startswith('Summon') and 'Main' not in t[2]: c[t[1]]+=int(t[3])
    if ok: close()
print(f'games {G} errors {E} no winner {none} players {dict(pcs)} steps/game {steps/max(G,1):.0f}')
print('fac  games win%  summons(healthy) never%  all6%(healthy) endgates')
for x in FS:
    k=max(n[x],1);a=s[x]/k;flag=' <-- LOW' if a<SUM[x]*.6 or 100*six[x]/k<SIX[x]*.6 else ''
    print(f'{x} {n[x]:5} {100*w[x]/k:5.1f} {a:5.1f} ({SUM[x]}) {100*z[x]/k:4.0f} {100*six[x]/k:4.0f} ({SIX[x]}) {g[x]/k:.1f}{flag}')

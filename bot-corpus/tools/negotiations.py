import glob,re,collections as C
A=C.defaultdict(lambda:C.defaultdict(C.Counter));un=C.Counter();un_n=0;tot=C.Counter();who=C.Counter()
for f in glob.glob('games/*.log'):
    L=open(f).read().split('\n'); seats=[x.split(':')[0] for x in L[2].split()[0].split('/')]
    az=[i for i,l in enumerate(L) if l.startswith('AzathothSynthesisRollAction')]
    for i in az:
        k=tuple(x for x in ('BG','FB','TS') if x in seats); j=i+1
        while j<len(L) and L[j].startswith('AzathothSynthesis'): j+=1
        lost=not ''.join(L[j:]).strip(); g='has BG/FB/TS' if k else 'none of them'
        tot[g]+=1;un[g]+=lost
        for x in k: tot[x]+=1;un[x]+=lost
    for l in L:
        m=re.match(r'(ThousandFormsAskAction|GhrothAskAction|AzathothSynthesisPowerAskAction)\(.*, (\w+), (-?\d+)\)$',l)
        if m: A[m[1]][m[2]]['refuse' if int(m[3])<0 else 'zero' if m[3]=='0' else 'pay']+=1
for k in tot: print(k,'demands',tot[k],'unpaid',un[k])
for a in A: print(a,{f:dict(c) for f,c in A[a].items()})

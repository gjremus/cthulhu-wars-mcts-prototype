# rep.sh <gamesDir> <out> [workers] : replay each game on the brain's engine
CP=$(cat ~/cwo/brain-cp-v2744-botpay.txt); ls $1/*.log | split -n r/${3:-4} - /tmp/rep.; cd /tmp
for x in /tmp/rep.??; do nice -n 5 /usr/lib/jvm/zulu21/bin/java -Xmx1300m -Xss32m -XX:+UseSerialGC -cp "$CP" cws.GameLog $(cat $x) 2>/dev/null | grep -a "performed\|dec=" > $x.out & done; wait; cat /tmp/rep.??.out > $2; rm -f /tmp/rep.??*
python3 - $2 <<'P'
import re,sys
n=ok=over=0;d=m=0;bad=[]
for l in open(sys.argv[1],errors='replace'):
    t=l.rstrip('\n').split('\t'); a=re.search(r'\t(\d+)/(\d+)\t',l); x=re.search(r'dec=(\d+)',l); y=re.search(r'legal=\D*(\d+)',l)
    n+=1; full=a and a[1]==a[2]; o='OVER:' in l; ok+=bool(full and o); d+=int(x[1]); m+=int(y[1])
    if not(full and o): bad.append(l[:300])
print(f'replayed {n}: complete to the end {ok}; decisions {m}/{d} legal'); [print('BAD',b) for b in bad[:5]]
P

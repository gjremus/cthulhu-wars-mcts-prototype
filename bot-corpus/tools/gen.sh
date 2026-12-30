# gen.sh <games per worker> <workers> <outDir> <tag prefix>
B=~/cwo/bot-compare/b-hb3; mkdir -p $3; cd $3
for w in $(seq 1 $2); do nice -n 5 /usr/lib/jvm/zulu21/bin/java -Xmx1100m -Xss32m -XX:+UseSerialGC -cp "$(cat $B/cp.txt)" cws.CorpusGen $1 GC,CC,BG,YS,SL,WW,OW,AN,FB,TS,DS $3 $4$w > /dev/null 2> $3/$4$w.err & done; wait

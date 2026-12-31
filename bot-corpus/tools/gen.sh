# gen.sh <games per worker> <workers> <outDir> <tag prefix> [classpath file]
mkdir -p $3; CP=$(cat ${5:-~/cwo/brain-cp-corpusgen-v2744-settings.txt})
for w in $(seq 1 $2); do nice -n 5 java -Xmx1100m -Xss32m -XX:+UseSerialGC -cp "$CP" cws.CorpusGen $1 GC,CC,BG,YS,SL,WW,OW,AN,FB,TS,DS $3 $4$w > /dev/null 2> $3/$4$w.err & done; wait; echo "DONE $(date)" >> $3/done.txt

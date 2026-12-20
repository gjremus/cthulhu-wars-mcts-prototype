#!/bin/bash
S=${S:-./work}
out=$S/replay-merged.tsv; : > $out
jobs=$S/jobs.txt; : > $jobs
for E in /home/user/engines/*/; do [ -s $E/cp.txt ] || continue
  for g in $(awk -F'\t' '$3>=300{print $1}' $S/gamecommit.tsv); do echo "$(basename $E) $g" >> $jobs; done; done
run() { h=$1; g=$2; timeout 300 java -Xss64m -Xmx1500m -cp "$(cat /home/user/engines/$h/cp.txt)" cws.Replay $S/logs/$g.log 2>/dev/null | grep -P "^\d+\t" | sed "s/^/$h\t/"; }
export -f run; export S
xargs -P 4 -L 1 bash -c 'run $0 $1' < $jobs >> $out
echo DONE $(wc -l < $out)

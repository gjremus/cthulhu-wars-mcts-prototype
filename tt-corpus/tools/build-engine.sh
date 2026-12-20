#!/bin/bash
# usage: build-engine.sh <commit>  -> /home/user/engines/<sha9>/cp.txt
set -e
h=$1; s=${h:0:9}; E=/home/user/engines/$s
[ -s $E/cp.txt ] && exit 0
rm -rf $E; mkdir -p $E/solo $E/proj/src $E/proj/project
cd /home/user/gjremus/cthulhu-wars
for f in $(git ls-tree --name-only $h solo/ | grep -E '\.scala$'); do git show $h:$f > $E/solo/$(basename $f); done
cp /home/user/tt-replay/project/build.properties $E/proj/project/
sed "s#sys.env.getOrElse(\"SOLO_DIR\",\"/home/user/cw-homebrew/solo\")#\"$E/solo\"#" /home/user/tt-replay/build.sbt > $E/proj/build.sbt
sed -i "s/val jsSpecific = Set(/val jsSpecific = Set(\"Host.scala\",/" $E/proj/build.sbt
cp /home/user/tt-replay/src/Replay.scala $E/proj/src/
grep -lq "scala.scalajs.js" $E/solo/*.scala 2>/dev/null && echo 'package scala.scalajs { object js }' > $E/proj/src/JsStub.scala || true
grep -lq "object Overlays" $E/solo/overlay.scala 2>/dev/null && ! grep -q "^object Overlays" $E/solo/[A-Z]*.scala && cp /home/user/engines/JvmStubs.scala $E/proj/src/ || cp /home/user/engines/JvmStubs.scala $E/proj/src/
[ -f $E/solo/LiveValues.scala ] && cp /home/user/tt-replay/src/LiveValuesStub.scala $E/proj/src/ || true
cd $E/proj
SBT_OPTS="-Xmx6g -Xss16m" /opt/tools/sbt/bin/sbt -batch compile > $E/build.log 2>&1 || { grep -m5 "\[error\]" $E/build.log; exit 1; }
SBT_OPTS="-Xmx2g" /opt/tools/sbt/bin/sbt -batch -error "export Runtime/fullClasspath" 2>/dev/null | tail -1 > $E/cp.txt

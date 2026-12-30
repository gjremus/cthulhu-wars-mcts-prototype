package cws

import hrf.colmat._
import scala.scalajs.js

/** Copies a position in memory, in place of the JVM's reflection-based cloner (mcts-src/Cloning.scala)
 *  and of the old browser port's replay of the whole game. Same rules: board-game constants,
 *  singletons and functions are shared, everything else is copied once and keeps its links.
 *  A plain work list, so long lists cannot overflow the browser's small stack. */
object Cloning {
    var copies = 0L
    var objects : Double = 0

    private def shared(o : Any) : Boolean = o match {
        case _ : Faction | _ : Region | _ : Spellbook | _ : UnitClass | _ : GameOption | _ : Board => true
        case _ =>
            val n = o.asInstanceOf[AnyRef].getClass.getName
            n.endsWith("$") || n.contains("AnonFunction") || n.startsWith("java.lang.")
    }

    // One small copy function is generated per class, so the engine sees fixed object shapes.
    private lazy val copier : js.Function1[js.Any, js.Any] = {
        val sh : js.Function1[Any, Boolean] = shared _
        js.Dynamic.newInstance(js.Dynamic.global.Function)("shared", "stats", """
            const kinds = new Map();
            const isObj = v => 'typeof ' + v + ' === "object" && ' + v + ' !== null';
            function kindOf(o) {
                const p = Object.getPrototypeOf(o);
                let k = kinds.get(p);
                if (k === undefined) {
                    if (p === null || p === Object.prototype) throw new Error('copy: plain JS object in the game state');
                    if (shared(o)) k = null;
                    else {
                        const q = Object.keys(o).map(x => '[' + JSON.stringify(x) + ']');
                        k = { make: new Function('o', q.map(x => 'this' + x + ' = o' + x + ';').join('\n')),
                              fill: new Function('n', 'ref', 'let v;' + q.map(x => 'v = n' + x + '; if (' + isObj('v') + ') n' + x + ' = ref(v);').join('\n')) };
                        k.make.prototype = p;
                    }
                    kinds.set(p, k);
                }
                return k;
            }
            // Shallow-copy on first sight, then swap the links from a work list (handles cycles).
            return function(root) {
                const seen = new Map(), todo = [], fills = [];
                function ref(v) {
                    let n = seen.get(v);
                    if (n !== undefined) return n;
                    if (Array.isArray(v)) { n = v.slice(); seen.set(v, n); todo.push(n); fills.push(null); return n; }
                    if (ArrayBuffer.isView(v)) { n = v.slice(); seen.set(v, n); return n; }
                    const k = kindOf(v);
                    if (k === null) return v;
                    n = new k.make(v); seen.set(v, n); todo.push(n); fills.push(k.fill);
                    return n;
                }
                const out = ref(root);
                while (todo.length > 0) {
                    const n = todo.pop(), f = fills.pop();
                    if (f !== null) f(n, ref);
                    else for (let i = 0; i < n.length; i++) { const v = n[i]; if (typeof v === 'object' && v !== null) n[i] = ref(v); }
                }
                stats(seen.size);
                return out;
            };""")(sh, ((n : Int) => { copies += 1; objects += n }) : js.Function1[Int, Unit]).asInstanceOf[js.Function1[js.Any, js.Any]]
    }

    def copy(g : Game, c : Continue) : (Game, Continue) = copier((g, c).asInstanceOf[js.Any]).asInstanceOf[(Game, Continue)]
}

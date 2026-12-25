# Fast engine patch

Two patches to the BC26 engine jar (`battlecode26-java-1.2.6.jar`) for faster local games. Neither changes a game:
replays come out byte-for-byte identical to the official jar.

1. **Cat path tables on demand.** At game start the engine runs a BFS from every tile for both orientations of the
   cats' 2x2 body (7,200 searches and about 100 MB on a 60x60 map, 9 to 13 s per game), but the table is read
   only by `getBfsDir(from, to, mode)` when a cat moves. `tool/PatchGW.java` rewrites `GameWorld.class` so the
   tables are left empty and `getBfsDir` asks `FastBfs`. `src/battlecode/world/FastBfs.java` computes one column
   at a time (one BFS from the target gives the direction from every start) and caches it, with the original's
   queue order, neighbour order, 2x2 body rule and walls.
2. **Sensing without exceptions.** `tool/PatchRCI.java` rewrites `RobotControllerImpl.canSenseLocation` to run the
   same two checks as before and return false, instead of building and catching a `GameActionException` (whose
   stack trace took about 17% of the CPU in long games). The bytecode cost a bot is charged does not change.

Both tools use the ASM library that ships inside the engine jar. Build (Linux; `ENG` is the path of the engine jar,
use `;` instead of `:` on Windows):

```
javac -cp $ENG -d build/tool tool/PatchGW.java tool/PatchRCI.java tool/VerifyBfs.java
java -cp build/tool:$ENG PatchGW $ENG out
java -cp build/tool:$ENG PatchRCI $ENG out
javac -cp out:$ENG -d out src/battlecode/world/FastBfs.java
```

`out/` now holds `battlecode/world/GameWorld.class`, `RobotControllerImpl.class`, `FastBfs.class` and
`FastBfs$Ctx.class`, byte for byte the classes the tests ran with. Put it ahead of the jar on the class path, or
copy it to `../arena/fasteng/` for the test bench.
The bench also adds `-XX:+UnlockDiagnosticVMOptions -XX:-BytecodeVerificationRemote` (the JVM stops re-verifying
each robot's copy of the bot classes, 22 to 25% on small maps) and `-Xms256m`.

Check: `java -cp build/tool VerifyBfs $ENG out <maps folder> MAP [MAP ...]` loads the official jar and the patched
classes in two class loaders and compares every entry of the cat path tables, both orientations, on each map named
(a map is read from the folder if it is there, from the jar otherwise);
`verify_all.txt` is its output for the 62 maps (`ALL MAPS IDENTICAL`). `../arena/fastcheck.py` compares the
replays of two batches.

Speed on the test machine (24 games): against 6th place 199 s went to 55 s (3.6 times), against the champion 843 s
to 426 s (2.0 times). On a laptop, plug it in and use the performance power mode: in balanced mode, 8 games at once
ran 11% slower than 4.

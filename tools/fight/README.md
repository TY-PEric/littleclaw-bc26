# Team-fight analysis

Scripts that take apart team fights turn by turn from replays: who grabbed whom and why that was legal, where
throws went, what each rat faced, traps, rescues, first damage, deaths. They were written to study how the BC26
champion's bot wins its fights against ours. They read replays only; they play no games, and the other team's
source code was not read.

1. Dump a replay: `javac -cp battlecode26-java-1.2.6.jar -d build java/ReplayDump2.java`, then
   `java -cp battlecode26-java-1.2.6.jar:build ReplayDump2 GAME.bc26 > dumps/GAME.log` (`;` instead of `:` on
   Windows).
2. Numbers: `FF_DUMPS=dumps python3 grabs.py`; each script starts with a note on what it counts.
3. Turn by turn: `python3 show.py dumps/GAME.log 8 17 4 2 16 16` prints rounds 8 to 17 (the last four numbers are an
   optional board window). `gameline.py NAME_PART` lists each turn's grabs, throws, bites, traps and deaths.
4. `lib.py` parses dumps, `turns.py` rebuilds each turn with a damage account, `common.py` tells the sides apart:
   our team is the one whose package name contains `littleclaw`, labelled `L`; the other team is labelled `C`.

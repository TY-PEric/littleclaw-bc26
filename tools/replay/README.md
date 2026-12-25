# Replay and map readers

Java programs that read `.bc26` replays (gzip-compressed flatbuffers) and `.map26` maps with the classes inside the
engine jar. They only read files; they play no games. Build once (`;` instead of `:` on Windows):

```
javac -cp battlecode26-java-1.2.6.jar -d build *.java
java -cp battlecode26-java-1.2.6.jar:build <Program> <arguments>
```

| program | arguments | what it prints |
|---|---|---|
| `ReplayDump` | `replay.bc26 [matchIndex]` | a line-based log of the whole game: the map, every unit every round (position, health, cheese, cooldowns, facing), every action, team totals per round, the result. `../autopsy/` and `../arena/war23.py` read this format; the header of the file lists the line types |
| `ReplaySummary` | `OURS out.md replay.bc26 [...]` | a Markdown summary of a set of games: wins, why games were lost, the games worth watching, and a table per game (backstab round and who bit first, peak rats, cheese, cat damage, what happened to our kings) |
| `ReplaySummary` | `--timeline replay.bc26 OURS matchIndex step` | the timeline of one game: start positions, kings' health, new kings, deaths, and both teams' numbers every `step` rounds |
| `ExtractMap` | `outDir replay.bc26 [...]` | writes the maps embedded in replays as `.map26` files |
| `MapView` | `MAP mapsFolder` | the map as text: walls, dirt, mines, cheese |
| `MapStats` | `mapsFolder` | one CSV line per map: size, symmetry, mines, cats, king spawns and their distance, nearest mines, dirt, walls |

`OURS` is our package name in the replays, for example `littleclaw_v23sm17`.

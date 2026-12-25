# Autopsy of a batch

`autopsy23.py` cuts every game of a batch into segments of 50 rounds and counts, per segment and team: cheese
delivered and picked up, rats alive, lost and spawned, kings and king health lost, the cheese pool, map coverage,
mines reached, idle turns, turns over the bytecode limit, grabs, bites, throws, damage to cats and rat traps. For
each game it finds the worst segment: the biggest swing against us in value (cheese delivered + 40 per baby rat +
300 per king, ours minus theirs). With `--ref` it lines up a reference team's games against the same opponent, map
by map and side by side, and flags every number that is 1.5 times worse than the reference.

It reads `ReplayDump` logs (see `../replay/`). Give it folders of `.bc26` replays and it dumps them first, into
`dumps/` next to the replays; for that it needs the engine jar and the folder holding the compiled `ReplayDump`:

```
python -I autopsy23.py OURS PATH [PATH ...] [--ref PATH ...] [--refname awubot] [--seg 50] [--to 600] [--top 20]
       [--maps a,b] [--game SUBSTR] [--csv FILE] [-j N] [--jar ENGINE_JAR] [--tools DIR]
```

`OURS` is our package name (a trailing `*` matches a prefix). `--game SUBSTR` prints every segment of the matching
games. The `--deep` option runs further scripts that are not in this repository.

`autopsy_four.py OURS OUR_DUMPS_DIR REF_DUMPS_DIR [--refname awubot] [--segs 8]` prints a four-way table per
segment on the maps where both runs exist: us, the opponent against us, the reference team, the opponent against
the reference.

This is how v23 started: on v22's 124 games against 6th place, the games were lost in the first 150 rounds (behind
in value at round 100 in 111 of 124 games), and the champion's edge was rats at work: more cheese picked up, more of
the map seen and fewer idle rats in rounds 51 to 150.

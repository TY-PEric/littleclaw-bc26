# Test bench

`arena.py` plays Battlecode 2026 games headless with the engine jar (no gradle), several at once, and keeps one
folder of results per batch. It needs Python 3 and Java 21. Run it from its own folder; `python arena.py` with no
arguments prints every command.

## Layout it expects

```
engine/battlecode26-java-1.2.6.jar   the engine jar from the official scaffold
src/<package>/RobotPlayer.java       bots: ours and the opponents' (copy them in)
classes/<package>/                   filled by `arena.py build`
maps/<map>.map26                     pool maps that are not inside the engine jar (see below)
sets/<set>.txt                       map lists; f62.txt is the list of the final tests
out/<batch>/                         replays, logs and results.txt of each batch
fasteng/                             optional: the patched engine classes from ../fast-engine
```

The BC26 pool used here has 62 maps. 43 ship inside the engine jar; the other 19 go in `maps/`: 17 maps of the
final tournament, which `../replay/ExtractMap.java` can take out of the tournament's replays, plus `Hike` and
`sunandmoon`. These map files are not included.

With `fasteng/battlecode/world/FastBfs.class` present the bench runs the fast engine; `ARENA_STOCK=1` runs the
official jar alone. `python arena.py check` says which one is on. Parallel games: without `-j` it counts free
memory before every batch and keeps 2 GB and 4 cores free.

## Files

| file | what it is |
|---|---|
| `arena.py` | the bench: `check`, `build`, `match`, `batch`, `queue`, `draw`, `save`, `sets`, `compare`, `summary` |
| `fastcheck.py` | compares two batches replay by replay (md5, winner, round), to check the fast engine against the official one |
| `maptype.txt` | terrain of each of the 62 maps: open, wall (maze) or dig (dirt to dig through) |
| `maptags.txt` | size, terrain and tags of each map, used by `draw ... small` |
| `MapInfo.java`, `mapinfo_62.txt` | prints one line of facts per map (size, symmetry, walls, dirt, mines, kings, cats), and its output for the pool |
| `side62.py` | from two-sided results, how noisy one-sided tests are and how many wins a gap needs |
| `war23.py` | from replay dumps, whether a game left cooperation, when, and who bit first |
| `sets/f62.txt` | the final test list: all 62 maps, one side each |

`maptags.txt` tags:

| tag | rule | maps in the pool | quota in 24 |
|---|---|---|---|
| size S / M / L | up to 1000 tiles / up to 2100 / more | 17 / 22 / 23 | 7 / 8 / 9 |
| terrain open / wall / dig | open, maze, or dig-through | 28 / 16 / 18 | 11 / 6 / 7 |
| cat | a cat route passes within 6 tiles of a king spawn | 15 | 6 |
| duel | the two kings spawn within 8 tiles | 4 | 2 |

## The test rules that were used

- Tiers: a targeted test on a few maps picked for the change (12 games is often enough); the small regular test,
  24 maps one side each (`draw NAME small`); the large regular test, all 62 maps one side each (`draw NAME big`),
  which is also the final test of a version.
- One side per map: on v22 against 6th place, 69% of the maps gave the same result on both sides, and a change
  that flips a map often flips both sides together, so more maps tell more than the second side of a map.
- Before a batch, write down what it has to answer, which mechanism counts to read, and how many games that takes.
- Judge by mechanism counts first (cheese delivered, kings alive, idle rats, time to the first mine and so on). A
  change passes when its counts improve and its wins do not drop.
- Compare versions on the same maps and sides (`compare`). On 62 one-sided games, a gap under about 8 wins is noise.

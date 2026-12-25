# Little Claw: a Battlecode 2026 bot

Little Claw is a bot for [MIT Battlecode 2026](https://battlecode.org/) ("Uneasy Alliances", engine 1.2.6),
written in Java. In this game, baby rats gather cheese from mines and carry it to rat kings, kings spend cheese
on new rats and new kings, cats roam the map, and the two teams start fighting once the cooperation phase ends.

This repository has every released version of the bot (v1 to v23), the results of the final tests, and the tools
used to test and measure it: a headless test bench, an engine patch that makes local games 2 to 3.6 times faster
with byte-identical replays, replay readers, and analysis scripts. The work was done in December 2026, after the
BC26 season, against bots from that season's tournament. Development stopped after v23.

## Results

Wins against two strong BC26 bots: `v52_ThisGuy` (6th place) and `awubot` (the champion).

| version | test | vs 6th place | vs champion |
|---|---|---|---|
| v22 | 62 maps, both sides (124 games) | 55/124 | |
| v22.1 | 62 maps, one side each | 25/62 | 7/62 |
| v23 final (`littleclaw_v23sm17`) | 62 maps, one side each | 28/62 | 7/62 |

"62 maps, one side each" plays every map of the BC26 pool once (the list is `tools/arena/sets/f62.txt`). v22.1
and v23 played exactly the same 62 games (same map, same side) against each opponent. The engine is
deterministic, so a version's result on a map and side does not change between runs. The bench's `compare`
command lists the games that flipped between two versions and runs a sign test on them; on a 62-game one-sided
test a gap of about 8 wins is needed before it means anything. v23 did not beat v22.1 by a margin that counts
against either opponent: against the champion, 10 games flipped, 5 each way. The game-by-game results are in
`results/`.

## Layout

| path | what it holds |
|---|---|
| `bots/<version>/<package>/RobotPlayer.java` | each released version of the bot; the folder name is its Java package |
| `results/` | the two final tests of v23, game by game |
| `tools/arena/` | the test bench: plays batches of games headless and compares versions |
| `tools/fast-engine/` | the engine patch for faster local games |
| `tools/replay/` | replay and map readers |
| `tools/autopsy/` | per-segment numbers for a batch of games, to find where games are lost |
| `tools/fight/` | turn-by-turn analysis of team fights from replays |

Each folder under `tools/` has a README.

## The bots

Each bot is one file. Most features sit behind switches (static fields at the top of the file); the defaults are
the released settings. Versions 6 and 9 to 12 were experiments that were never released.

| version | package | what changed |
|---|---|---|
| v1 | `littleclaw_v1` | first bot, economy only: the king stays put and builds rats; rats bring cheese home, dodge cats and drop cat traps near them; never attacks |
| v2 | `littleclaw` | bigger economy and home defence: never starts the backstab, but fights back once attacked or when enemies mass near the king |
| v3 | `littleclaw_v3` | a shared map of cheese mines: rats report mines, the king posts them |
| v4 | `littleclaw_v4` | rewrite: each rat walks with its own wall map and LRTA* (learning real-time A*), explores 8x8 sectors nobody has seen, takes a mine slot from the king; facts hop rat to rat by squeaks; the king picks economy, defend, attack or finish |
| v5 | `littleclaw_v5` | cat hunters wait until three are near the cat, extra rats leave a busy mine, cat traps only where the cat has walked |
| v7 | `littleclaw_v7` | a second king near home; a rat hurt by something it cannot see turns around |
| v8 | `littleclaw_v8` | grab weaker or unaware enemy rats and throw them; at the door the king faces the enemy and builds rats next to it |
| v13 | `littleclaw_v13` | a mechanics review's draft folded into switches, plus four additions, among them: rats bite enemies touching our king, and the king walks to a safe mine on its own half |
| v14 | `littleclaw_v14` | no more bytecode overruns, a walled-in king digs itself out, the king does not block the door, defend first when the kings start close |
| v15 | `littleclaw_v15` | rats carrying 10 or more cheese go home first once the war starts; a bitten king calls nearby rats onto the biter |
| v16 | `littleclaw_v16` | eight switches: the king moves to a far safe mine, a second king when income allows, take front mines, path search when stuck, rat count paced by income |
| v17 | `littleclaw_v17` | fixes a shared-array exception that had been there since v8, plus six switches (scouts start at round 40, no cat hunting through dirt, ...) |
| v18 | `littleclaw_v18` | the king picks up the cheese next to it, one worker slot at the king's own mine, path search near walls |
| v19 | `littleclaw_v19` | six blocks: population and traffic, leaving home and choosing mines, kings built far away, fighting, spreading out, cats |
| v20 | `littleclaw_v20f` | rats stuck on walls or standing still, idle rats and mine choice, king safety, kings and cats, path finding |
| v21 | `littleclaw_v21` | the third king from round 500 (was 900); a grabbed enemy rat is thrown toward the best landing spot |
| v22 | `littleclaw_v22` | ten fighting switches tuned on small scenario maps: grab rules, rat traps in fights, turning to look, rescuing carried rats, throws, safe spawn tiles |
| v22.1 | `littleclaw_v22_1` | rats within 10 tiles bite a cat that is clawing our king, if its health is under 1000 |
| v23 | `littleclaw_v23sm17` | built on v22.1: job dispatch, money rules, path finding with a whole-map step table, king safety, king-building teams, cat hunting, a new exploration module |

The comments were edited for this release; the code is the code that was tested. Each file here compiles to the
same class files as the tested source.

### Building a bot

You need Java 21 and the BC26 engine jar `battlecode26-java-1.2.6.jar` (from the official scaffold; not included).

```
javac -nowarn -encoding UTF-8 -cp battlecode26-java-1.2.6.jar -d classes bots/v23/littleclaw_v23sm17/RobotPlayer.java
```

To play a bot in the official scaffold, copy its package folder (for example `bots/v23/littleclaw_v23sm17`) into
the scaffold's `src/` folder and pick it by its package name.

## The test bench

`tools/arena/arena.py` plays batches of games headless with the engine jar (no gradle), several at once, and keeps
one results folder per batch. `python arena.py` with no arguments prints the usage; the main commands are:

```
python arena.py check                                # engine, java, fast engine on or off
python arena.py build <package>                      # compile src/<package>
python arena.py draw <set> small|big [--seed N]      # draw a map list into sets/<set>.txt
python arena.py batch <ours> <opponent> <out> <set>  # play every map of the set, on the side the list gives
python arena.py compare <outA> <pkgA> <outB> <pkgB>  # paired comparison on the same maps and sides
python arena.py summary <out> <package>
```

`draw <set> small` picks 24 maps so that each kind of map (size, terrain, cats near the king, duel distance) shows
up in its real share of the pool; `big` takes all 62. `tools/arena/README.md` has the folder layout the bench
expects and the test rules that were used.

### The fast engine patch

At game start the BC26 engine builds a path table for the cats over every tile, and a robot's failed sensing check
builds and catches an exception. The patch in `tools/fast-engine/` computes a cat's path table only when a cat
needs it and makes the sensing check return false directly. Replays come out byte-for-byte identical to the
official jar (checked game by game on 48-game batches against both opponents, and the cat path tables entry by
entry on all 62 maps), and batches run 2 to 3.6 times faster. The patch is applied to your own copy of the engine
jar; no engine code is in this repository.

## How v23 is built

v23 is one `RobotPlayer.java` of about 9,000 lines. Its parts:

- **Map memory**: walls, dirt, mines and cheese seen so far, and which symmetry the map has (mirror or rotation),
  which gives the enemy start and the mines not seen yet.
- **Communication**: the shared array is a board that the kings write (mines and who works each one, alarms,
  jobs, enemy kings); rats report to kings by squeaks.
- **Kings**: where to stand, when and how many rats to build, when and where to build a new king, when to call an
  alarm or an attack.
- **Job dispatch**: the first king posts jobs (scout, cat hunter, king builder, explorer, a quota of miners per
  mine) and rats claim them by value against distance, with a lease so they do not switch back and forth.
- **Rat behaviour**: each turn a rat goes down a fixed order: rush the enemy king when kings are close, answer an
  alarm, join an attack wave, scout, then cheese, carrying and exploring.
- **Fighting**: bite, grab and throw, turning to face, stepping away when surrounded.
- **Path finding**: a bug-walker with a small local search, plus a whole-map step table for far mines; in
  one-lane corridors rats give way to rats carrying cheese home.

## What we learned

- **A weak base limits everything built on it.** v23 spent three days adding systems to v22.1 (job dispatch,
  money rules, path finding, king safety, king building, cat hunting, scouting). Many did what they were meant to
  do in the numbers they targeted, but the wins stayed near v22.1, because the bot kept losing the fights in the
  middle of the map, and those fights ate the cheese, rats and kings the new systems saved.
- **Test a module as a group, not one switch at a time.** With 16 to 40 games per test, the noise between two
  versions is larger than the effect of one small switch. Change one module as a group, test the group, and use
  mechanism counts to see which part did what.
- **Count whether a feature fired before looking at wins.** Several features never triggered in their first
  version: a scout duty with no target because the bot never knew an enemy mine, scouts that alarms and attack
  waves pulled away every turn.
- **One authority for behaviour.** The rat's fixed order put alarms and attack waves ahead of jobs, so a rat with
  a job was still pulled into the middle. Alarms, attacks, guarding a mine and scouting should all be jobs handed
  out by one dispatcher.
- **Generators that patch generators get hard to follow.** The later versions were generated by scripts that
  switch features on in a base file, and v23 ended with twelve such layers; an edit in one layer could collide
  with a text replacement in another. Fold accepted switches into clean source after each stage.
- **Check each measurement script by hand on one game first.** A throw shows up as two records in a replay turn,
  trap owners are ambiguous when both teams trapped the same tile, and debug strings can look like states.

## Not included

- Other teams' bots, including the two opponents above.
- The BC26 engine, the official specs and the scaffold: get them from Battlecode.
- The generators and working notes behind each version, replays and test logs.

## License

GNU Affero General Public License v3.0, the same license as the official Battlecode 2026 scaffold. See `LICENSE`.

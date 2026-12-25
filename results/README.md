# Final tests of v23

Both files play the map list `../tools/arena/sets/f62.txt` (all 62 maps of the BC26 pool, one side each) with two
versions on exactly the same games:

- `sm17` is the v23 final, `bots/v23/littleclaw_v23sm17`.
- `v221` is v22.1, `bots/v22.1/littleclaw_v22_1`. The tests ran the same code under the package name
  `littleclaw_v221c`.

| file | opponent | where it ran |
|---|---|---|
| `v23_final_vs_6th_place.txt` | `v52_ThisGuy`, 6th place | a cloud copy of the test bench, stock engine |
| `v23_final_vs_champion.txt` | `awubot`, the champion | the test machine, fast engine on, 8 games at once |

Each file starts with the setup and the totals, then the output of `arena.py compare`: wins by terrain, every
game that flipped between the two versions (`GAIN` = only v23 won it, `LOSS` = only v22.1 won it) and the sign
test. The last table lists every game: `W` or `L` and the round it ended. In the flip lines, `kill` means a team
lost all its kings, `pts` means the game was decided on points (round 2000 is the time limit).

# Random event challenges

Plan for section 3 of the 8 Dec 2026 feature request. Other sections (`/flyspeed`, `/hideplayers`, AFK Pool) are out of scope and are being built on `feature/afk-pool`.

Reference behaviour comes from the RandomChallenge plugin's public description only. That plugin is CC-BY-NC-ND-4.0, so this is a new implementation: no code, text, or assets copied from it.

## Goal

One challenge runs at a time. It starts on its own, the objective is announced, and the first eligible player to finish it wins. Everyone hears who won and what they received, or that it ended with no winner. A reward for that event can be paid only once.

## Where it lives

New module id `challenges`, package `com.phuwmc.core.challenges`, file `challenges.yml`. Player-facing text is only in `messages.yml`. Wiring stays additive: one id on `CoreSettings.MODULE_IDS`, one `modules.challenges` line, one `add(...)` in `PHUWMCCore`, one command registration, and two permission nodes.

No new plugin, no new hard dependency, no schema change. The once-only claim uses the existing `reward_flags` table so this branch does not take the next migration number.

## Timing (no second scheduler)

`AnnouncementsModule` already runs one task once a second. Challenges register a rider on that task. The rider is skipped when the announcements module is off, because the task is not running. Turning announcements back on resumes the same rider. `/phuwmc reload` order constructs announcements first, then challenges.

The rider does not send a rotating announcement and does not move `data/announcements.yml`. Challenge lines are rendered with the announcements style, header, footer, spacing, and sound, and logged as `[Announcements] 'challenge'`. They do not wait for `min-gap`, so a winner is announced in the same second they finish. That is a deliberate split: same announcer, not the same rotation queue.

Clock, after the module starts:

1. Wait `start-delay`.
2. When that moment has passed and at least `min-players` eligible players are online, start one challenge. If nobody eligible is online, stay due and check again next second. Do not roll a new long wait.
3. The challenge stays open for `duration`.
4. On a win, a timeout, or `/challenge stop`, wait `cooldown` plus a random delay from `min-interval` to `max-interval` (inclusive), then go back to step 2.

Only the `RUNNING` phase can start a challenge, so two cannot overlap. `enabled: false` in `challenges.yml` stops the automatic clock. `/challenge start` can still run one for staff.

Defaults (change in `challenges.yml`): start delay 3m, interval 10m–18m, cooldown 2m, duration 5m, minimum players 1. A solo server still sees challenges. Raise `min-players` if a challenge should wait for an audience.

## One listener

`ChallengeListener` is registered once for the life of the module. Every handler returns immediately unless that type is the one open now, and the move handler returns unless the active type is `travel`. Events are `MONITOR` and ignore cancelled events, so WorldGuard (and spawn protection) still decide whether the action happened. The craft handler is `HIGHEST` so the grid still has ingredients, and it still ignores a cancelled craft.

## Types

A definition in `challenges.yml` names a type. Adding another objective of an existing type is config only. Adding a type means: accept the id in the registry, emit a `Signal` from the one listener, and add an objective line in `messages.yml`.

| id | type | Default | What counts |
|---|---|---|---|
| `jump` | `jump` | 20 | Paper's jump event, or the vanilla JUMP statistic going up by 1. The two signals for one jump are collapsed. Flight, elytra, a vehicle, a ladder, water, and lava do not count. A statistic increase of more than 1 is ignored. |
| `oak-logs` | `break` | 10 `oak_log` | Breaking that block. Stripped logs are not included. |
| `hunt` | `kill` | 1 `hostile` | The player's kill of an `Enemy` (zombie, skeleton, creeper, and the other hostile mobs). A named entity type can replace `hostile`. |
| `diamond-pickaxe` | `craft` | 1 `diamond_pickaxe` | Taking that recipe's result. A shift-click counts the crafts the grid could make; if the grid is already empty, it counts one. |
| `cobblestone` | `collect` | 16 `cobblestone` | Picking up an item that spawned after this challenge started. The block's own drop counts; anything that block was storing does not (any inventory holder, plus campfires and brushable blocks). A mob's loot-table drop counts; equipment, inventory, item frames, armor stands, chest boats and chest minecarts do not. Thrown items, dispensed items, `/give`, and taking a stack from a chest do not count. The allow-list and progress are cleared when the challenge starts and when it ends. |
| `fish` | `fish` | 1 of cod, salmon, pufferfish, tropical fish | A successful catch of one of those items. Junk does not count. `any` counts every successful catch. |
| `travel` | `travel` | 100 | Horizontal distance, on foot or swimming or elytra. One move longer than `travel-max-step` (16 blocks) is a teleport and does not count. Vehicles do not count (`travel-vehicles: false`). |

`count` is fixed. Optional `min` and `max` roll the number when the challenge starts. Optional `weight` (default 1) biases which enabled challenge is picked. Eligible players are in `modes` (default survival and adventure) and, if `worlds` is not empty, in one of those worlds. Spectators never compete. Progress is per player and starts at zero when the challenge starts; joining late is allowed. Disconnecting keeps progress for a rejoin during the same challenge.

A jump is Paper's player-jump event, with the vanilla JUMP statistic (an increase of exactly 1) as a second signal. Both paths use the same checks, and the two are the same jump only on the same server tick or the next one. Flight, elytra, vehicles, ladders and liquids are ignored on both. A larger statistic jump is ignored, because that is a stat sync rather than many jumps.

## Rewards

Always `guaranteed-xp` (default 50), plus one roll from `reward-pool`. Each entry has `weight`, `min`, `max`, and a type: `coins`, `bonus-xp`, or `command`. A command entry runs once, as console, after the database commit, with `%player%`, `%uuid%`, `%amount%`, `%challenge%`, and `%objective%`. The default pool is coins (20–60, weight 55) and bonus XP (30–80, weight 45). A command entry is documented in the file and not enabled, so the server does not run a surprise command.

Payment goes through `Progression.reward` on the single database thread, inside one transaction:

1. `reward_flags` insert for a fixed event uuid and reward `challenge:<eventId>`. The event id is a new random id per challenge. Insert-or-ignore means the second attempt changes nothing.
2. The same transaction writes the winner's own flag (history only) and pays coins and XP.
3. If the transaction rolls back, nothing was paid. The in-memory challenge is already closed, so a second player cannot win that event either. A failed payout is logged and not retried. That prefers "paid at most once" over "retry until it sticks".

The winner message uses the amounts actually paid. Coin amounts use `Currency.display`, then each player is parsed with whether they have the resource pack: the pack glyph, or `currency.fallback` (empty means the glyphs.yml symbol). `/coins` uses the same per-player symbol. A private-use character is never sent to a player without the pack. The objective and the reward sentence are spliced into the message before it is parsed, so `:name:` glyphs in either one, and in the boss bar, action bar, status line and join reminder, resolve the same way announcements do, per player. Optional `text` on a reward entry replaces the reward sentence. If the economy or levels module is off, that half is skipped by `Progression` and the text does not claim it was given. The economy cache and level delivery use the same path as community rewards.

## Commands and permissions

| Command | Permission | Default |
|---|---|---|
| `/challenge`, `/challenge status` (alias `/challenges`) | `phuwmc.challenge` | everyone |
| `/challenge start [id]`, `stop`, `reload` | `phuwmc.challenge.admin` | op, and a child of `phuwmc.admin` |

`/challenge start` with no id picks a weighted enabled challenge. With an id, it starts that one. A second start while one is open is refused. `stop` ends it and announces that nobody wins. Placeholders `%challenge%` and `%challenge_time%` are empty when nothing is running, including when the module is off.

There is no separate ranks upgrade. The Admin rank already has `phuwmc.admin`, and Bukkit grants new children of that node.

## Defaults on an existing server

`challenges.yml` is created only when missing. New `messages.yml` keys fall back to the jar when absent, so an edited messages file is not rewritten. `modules.challenges` falls back to the bundled `true` when the key is missing. No `DefaultsUpgrade` entry, because no old default string changes.

## Tests

- Unit: clock (one at a time, cooldown, not enough players), first-to-finish progress, type matching, travel filters, weighted rewards and amount bounds, shift-click craft counts, bundled `challenges.yml` parses with no warnings, and two database claims of one event pay once.
- `server-test.sh`: file created, module starts, `/challenge` status, start, second start refused, stop, unknown id, reload, and the announcements log line.
- `bot-test.sh`: a seeded long delay so other bot scenes are not interrupted, then a bot in creative sees the announcement and breaking a log does not win, then the same bot in survival breaks one oak log outside spawn protection and wins. The bot is refused `/challenge start` as a Guest, sees the coin glyph on the winner line, then (after a reload) sees a challenge start on its own and time out with no winner, then wins a command reward. A jumping client is kicked for invalid movement on this test server, so water, ladder and minecart jumps stay for an in-game check. Fish, craft, travel and kill stay for an in-game check too.

## Still needs a person in game

Chat and boss bar layout, jump feel (stairs, slime blocks, knockback), fishing and crafting on a real client, travel while flying or swimming, a command reward the owner adds, and WorldGuard regions that cancel the action the challenge needs. Those regions are respected, not bypassed.

## Decisions to weigh

- Quiet time is `cooldown` plus a random `min-interval`–`max-interval`, measured from the end, not from the start. RandomChallenge used one fixed interval instead.
- Minimum players defaults to 1, not 5.
- Creative and spectator see the announcement, the boss bar and the end message, and they cannot make progress or win. Survival and adventure can.
- Vehicles do not count for travel. Elytra does. Teleports do not.
- Challenge lines use the announcement style but do not wait for `min-gap`.
- A database error during payout ends the event unpaid and does not retry.
- The challenge boss bar is separate from the HUD boss bars and can show at the same time.

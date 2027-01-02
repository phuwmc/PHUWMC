# PHUWMC Core patch notes

Newest version first. Each version says what was added, changed and fixed.
When updating, delete the old `phuwmc-core-*.jar` before putting in the new one.

## 4.0.0 (2027-01-02)

### Added
- 27 hats of our own, in the Nano Games resource pack: a propeller that spins, a top hat with somebody in it, sunnies, a rainbow sheep, a goldfish bowl, a UFO, a storm cloud, a crown and more. Many of them move. They sit on the head itself, so they turn and nod with it.
- 8 pets with moving legs, heads, tails and wings: three Gaspys and the Mushroom Calf (made by a friend), a duckling, a capybara, a baby dragon and the Nano Bot. They follow you, look at you, and hop when they are happy.
- The wardrobe works by walking in. A doll stands in it and shows another hat every few seconds; walk up to it and you see yourself there. SHIFT takes you out. Players see well in it, however dark the room is. `wardrobe:` in `cosmetics.yml` (`walk-in`, `doll`, `doll-text`, `bright`). Set the place once with `/wardrobe setstand`.
- Hats and pets look like themselves in the `/cosmetics` menus.

### Changed
- Hats and pets are on (they were "Coming soon.."). The old pets, which were Minecraft's own mobs, are gone; one you changed yourself stays.
- You see your own hat in F5 (`see-own-hat`). Players without the resource pack don't see these hats and pets, as they would be purple and black blocks (`only-with-pack`).

## 3.113.0 (2027-01-02)

### Added
- Who wins a Nano Games session is announced in the Discord chat channel, with their score, by your bot. Nobody is pinged. Off: `scoring: winner-on-discord: false` in `party.yml`.

## 3.112.0 (2027-01-02)

### Added
- The build display in the lobby is a real area now. Select its floor with the WorldEdit wand, as big as your plots, and run `/showcase set` once. It stays that area for good: every winning build goes there by itself, in the middle. Nothing in the area is ever in the way (it is saved, and comes back), and only admins can build in it. While it is empty it says what it is for.
- `/showcase` also tells which build won last, on any server. Admins in the lobby are told when a build couldn't be put up, and why. A build that wins a `/game test` is shown too, so you can try it.
- A big countdown on the screen of everyone waiting, at 10 seconds and from 5 down to 1, before the games start (`session`, `starting` in `moments.yml`).
- Hunters vs Runners: a match with fewer than 5 players needs 2 gold blocks, and not 3 (`small-match` in `games/hunters.yml`).

### Fixed
- Launch pads did nothing in a world that has an arena in it, and in a waiting lobby. Now only players in a match are left alone; `skip-in-minigames: false` in `launchpads.yml` makes them work in matches too.

## 3.111.1 (2027-01-02)

### Fixed
- Trivia and Try To Death: while no question or challenge is running, the sidebar's timer shows `0s`. It would have shown `-s`.

## 3.111.0 (2027-01-02)

### Changed
- Sabotage: the jobs are the whole team's. There is one list for everyone, anyone can do any of them, and what one player has done is done for all. The Saboteurs see the same list, but what they do doesn't take anything off it. Each player their own jobs, as before: `tasks: shared: false` in `games/sabotage.yml`.
- Sabotage: a meltdown takes two players who press the two panels at the same time, within a second (it was 3). One player can never stop it alone, also not on a map with only one panel marked.
- Sabotage: after each generator you are told which one is next.
- Players who are out or only watch a game stay in the tab list, grey and slanted like Minecraft's spectators. They vanished from it, as if they had left. (In Sabotage their line stays as it was, so the tab list doesn't give away who is out.)
- Hunters vs Runners: everyone who is out or only watches has night vision (`spectators-night-vision` in `games/hunters.yml`).

## 3.110.0 (2027-01-02)

### Added
- Sabotage can be tried on your own: `/game test sabotage <arena>` with one or two players goes on instead of ending at once. You have the Saboteur's tools and work to do, and one player can hold the reactor.

### Fixed
- Sabotage: the bars of a locked door are joined up. There were gaps between them to walk through.
- The sidebar shows the sabotage that is running (or None), and not `%mg_sabotage%`. The same for a value in Territory, Trivia, Try To Death and Colour Run.
- Sabotage: nobody has a sword in the first minute. The Saboteur started with it in their hand, so everyone saw who it was. Now it comes after 60 seconds, in their first slot, and only they are told (`shiv: first-after-seconds` in `games/sabotage.yml`). The sword and the panel are also put away during a meeting.

## 3.109.0 (2027-01-02)

### Added
- `/minigames setup <arena> <kind>` goes straight to one step of the arena guide, for example `/minigames setup Facility vent` to add a vent later.
- `/minigames setup stick` gives the setup stick again when you lost it.

### Changed
- A doorway in Sabotage can be up to 9 wide and 9 high (it was 5 by 5), and the guide says so at once when one is too big.
- Sabotage's arena guide asks for the keypad's nine buttons right after the keypad, and for the valve wheels right after the valve console.

### Fixed
- An arena that was not finished is carried on with where it was left. The guide went straight to the end, so the steps after the break were missed (Sabotage's jobs, for example).

## 3.108.0 (2027-01-02)

### Added
- Sabotage: the map's lamps work by themselves. Every redstone lamp and copper bulb in the arena is on during a match, without any redstone, and as it was again after it. Lights near players flicker now and then, and they all go out during a Power Failure, while every redstone torch flickers. Invisible light blocks, sea lanterns and glowstone flicker too. Settings: `lights` in `games/sabotage.yml`.

## 3.107.0 (2027-01-02)

### Added
- A picture (item frame) can hang on a console, a button's block or a vent: in a match, clicking the picture is clicking the block behind it. A picture can lie under a button too: the whole picture presses it. The same with the setup stick of `/minigames setup`.

### Fixed
- Sabotage: a vent in a wall or a ceiling lets the Saboteur out on the floor in front of it or under it. They came out inside the wall.

## 3.106.0 (2027-01-02)

### Added
- `moments.yml`: what players see and hear at about 200 moments (a countdown, GO!, a win, a checkpoint, a prize...): the title, how long it stays, its sounds and particles. They were fixed in the plugin. Easiest in the Network Studio: Appearance, Moments.
- Timers can have a sound of their own for a second, play only at the seconds you choose, and go up in pitch towards the end. Also the countdown of the waiting lobby: `sounds: countdown-last-pitch` and `countdown-by-second` in `minigames.yml`.
- Commands as you like them (`manage:` in `commands.yml`, or the Network Studio: Communication, Commands). Switch one off, give it more names, or make your own that shows a message, opens a menu or runs another command. No restart needed. `/phuwmc` and `/leave` always stay on.
- How long titles stay whose words are in another file (level up, daily streak, first join, `/hud title`, messages shown as a title): `titles:` in `moments.yml`.
- Item frames, paintings, armour stands, displays and holograms in an arena stay there. They were deleted after every match. Nobody in a match can break, turn or empty them; what players place in Build Battle still goes.

### Changed
- Taking back a friend request says "Friend request to <name> cancelled."
- The last seconds of building in Build Battle go up in pitch.

### Fixed
- A friend request that was cancelled is really gone: the old [Yes] in chat no longer sends a new request back. And a double click on "Add as a friend" no longer cancels it straight away.
- Staff sometimes missed their own commands (`/kick`, `/mute`, `/tp`...) in the suggestions after joining. The list is now sent once more a second later.

## 3.105.2 (2027-01-02)

### Changed
- The spawn pad is 3x3 instead of 2x2: players land on a random one of nine blocks. A `spawn.yml` that still has the old 2 is changed by itself. Stand on the middle block and run `/setspawn`, or the pad is half a block off. The size is `teleport: pad-size` in `spawn.yml`.

### Fixed
- On the game server, the "Leave" bed, `/leave` and `/lobby` take players straight to the lobby server. They were put at the game server's own hub first, so they saw its spawn for a moment, and got "You can't go to ..." when that world was closed to them. If the lobby server can't be reached, they still go to the game server's hub after 10 seconds.
- "You can't go to ..." on joining names the world the player may not be in. It named the world they were sent to instead.

## 3.105.1 (2027-01-02)

### Added
- The Stalker's own sounds are in the resource pack: `nanogames:stalker.step`, `.twitch`, `.creak`, `.scream`, `.growl` and `.far`. Name them in `games/hunters.yml` under `sounds:` and `far-away-sounds:`.

### Fixed
- Server list: hovering over the player count names everyone on the network. Players on the game server were counted but their names were missing, and "online" in the list was only the lobby's own number.

## 3.105.0 (2027-01-01)

### Added
- Hunters vs Runners: a viewing area over the maze. Build it (dark glass as its floor), stand in it and use `/minigames setpoint <arena> view 1` (more points: 2, 3...). Players who are out, and those who only watch, then stand there on foot instead of flying through the maze. They see each other, the Runners don't see or hear them, and whoever gets out of it is put back. Without such a point they fly as before.
- The Stalker's own model is in the resource pack now (no second pack). Needs BetterModel on the game server with `hunter.bbmodel` in `plugins/BetterModel/models`, and `stalker: model: hunter` in `games/hunters.yml`.
- Hunters vs Runners: the Stalker can be outrun and lost. It runs a little slower than a sprinting player (`speed: 0.85`, was 1.15), hears and sees less far, runs to where it last noticed you instead of knowing where you are, and gives up after 4 seconds. When the Runners glow it walks over to look; it used to chase from any distance. Numbers you changed yourself in `games/hunters.yml` are kept.
- On the game server, the "Leave" bed and `/leave` take players back to the lobby server, from the waiting lobby, a game or watching one. They used to end up at that server's own spawn. Off with `return-after-session: false` in `config.yml`. `/game test` keeps an admin where they are.
- Hunters vs Runners: the gold blocks of a match are still random, but never close to each other: at least 25 blocks apart, or as far as the maze allows (`gold-places: blocks-apart` in `games/hunters.yml`).

## 3.104.0 (2027-01-01)

### Added
- Lobby parkour: a red bed in the last slot of the hotbar. Clicking it leaves the parkour and goes to spawn. It is there from the start until the player leaves, also after the finish or a fall, and comes back when it goes missing, so nobody gets stuck. It takes the place of the "Stop" item. `/parkour leave` does the same.

## 3.103.2 (2027-01-01)

### Fixed
- `/phuwmc resetdata` works on a network with a shared MySQL database: it always failed at making its copy, so nothing was wiped. Stop **every** server, then start the one where you typed it before the others. While another server still runs nothing is wiped, and the reset stays waiting.
- The copy from before is `data/backups/phuwmc-before-reset-<date>.jsonl.gz`, and `/phuwmc resetdata` tells how the last reset went.
- Tags you gave by hand in the Studio stay when cosmetics are reset. A bet that was still running is not paid back afterwards.

## 3.103.1 (2027-01-01)

### Changed
- Going from one server to the other is not a join any more: no "Welcome back", no join line, no join sounds, and friends are not told that you came online. They are only for somebody who joins the network.

### Fixed
- Right-clicking a player opens their profile in every world. It did nothing in a world with a minigame map in it, even when nobody was playing. In a game it stays off.
- Logging out and coming back within a few seconds is a join again: friends are told that you are online.
- The [Yes] and [No] buttons of a friend request in chat work: they said "Nobody called <name> has ever played here".
- The link in `/apply` opens the Discord server, and [Bring it here] for an arena that was saved on the other server brings that arena.

## 3.103.0 (2027-01-01)

Put it on both servers, so that both stop sending the pack again.

### Changed
- Going to the other server fades to black before the player leaves, and fades in again once they can see the world there (and, for a game, once they are in its waiting lobby). Minecraft's own short loading screen stays in between.

- There is one resource pack now, `pack/nano-games-pack.zip`, and it has the round corners. Both links give this same file, so a link that is already in the Studio can stay.

### Fixed
- In the resource pack (no new jar needed): the tab list's corners were square with a few stray dots, and with some mods everything stayed square. The corners no longer depend on what else the game or a mod draws.
- The resource pack is loaded once, when a player joins the network. It was taken away and loaded again at every change between the lobby and the games server; now they keep it. This also works for a pack given as a link: the server works out its fingerprint by itself.

## 3.102.0 (2027-01-01)

Needs the newest resource pack for the fade.

### Added
- The teleport fade is back: the screen goes black when a player is teleported and fades in where they arrive. `/spawn` fades out first, and so does going to the other server. Times and which teleports are in `teleport-fade.yml`; `transitions: false` under `modules` in `config.yml` switches it off. Short hops of less than 24 blocks have no fade.
- A second resource pack with round corners on the scoreboard and the tab list: `pack/nano-games-pack-rounded.zip`. It works on Minecraft 26.3; any other version shows the square boxes.

### Changed
- Chat colours in `/cosmetics` are for Patrons (and the staff ranks, which have everything a Patron has). Others are told so; a colour they bought before is kept and works again once they are a Patron. The permission is `phuwmc.cosmetics.chatcolours` (`chat-color-permission` in `cosmetics.yml`, "" = everyone).
- The level stands right against the tags after it in chat, the tab list and over heads, like the other tags (`<gap>` in `levels.yml`, `%level_gap%` in the other files). Players without the pack still have a space there.

### Fixed
- In the resource pack (no new jar needed): the Build Team tag threw the rest of the chat line off the left of the screen, and the rank picture was missing in the tab list. Nexo's own pack uses the same hidden characters; the pictures have others now.

## 3.101.0 (2027-01-01)

Needs the new resource pack for the pictures (`pack/nano-games-pack.zip`); players without it read words. Put this version on both servers together.

### Added
- New scoreboards for the lobby and all 19 games, made of pictures: a gold title with the cube, grey labels and the values on the right. Coins are on every one. In team games red numbers are the red team's and blue ones the blue team's.
- Teams and roles on the scoreboard are coloured tags (Red, Blue, Hunter, Runner, Murderer, Detective, Innocent, Seeker, Hider, Saboteur, Personnel). You only see your own role.
- A new tab list: the cube, NANOGAMES, how many players are online on both servers and the game now playing. During a game there is one more line with three of its numbers (`game-lines` in `tab.yml`). Under the names stand /menu, /discord and /rewards, and your server's address once you fill in `server-address` in `tab.yml` (also in the Studio: Appearance, Tab list). `%server_address%` works in any text.
- With the resource pack, the signal bars in the tab list are blue.
- Levels go to 500. Every level has its own picture, from grey to blue to purple, and 500 is gold. About 5 hours of play for level 10, 31 for level 50, 75 for level 100 and 875 for level 500. Nobody loses XP: players move up to their new level by themselves.
- Rewards for level 100, 150, 200, 250, 300, 350, 400, 450 and 500 (600 to 5,000 coins, `level-rewards.yml`).
- Players who jump past levels get those rewards the next time they join, each once, with one line in chat (`catch-up-message` in `levels.yml`).
- In any text of the config files: `<pic:name:'Words'>` is a picture of the resource pack, `<role:'Hunter'>` a team or role tag, and on a sidebar what stands after `<right>` is on the right. New placeholders: `%level_small%`, `%rank_icon%` and `%rank_tag_only%`.

### Changed
- The tab list shows the level, the rank's picture and the name; over a head it is the level and the rank, with the name below. Extra tags are in chat only. (`tab.yml`, `afk.yml`, `nametags.yml`; `%rank_prefix%` still has the extra tags.)
- Gone from the tab list: "Welcome back", the tips, the ping number and the line that counted players in three games.
- A level-up is one line in chat and a sound. The big title and the message to everyone come every 50 levels (`title-every` and `broadcast-levels` in `levels.yml`).
- During a session the scoreboard no longer has the lines with the game number, your place and the session's coins (`game-header` in `party.yml` brings them back). A bet stands over the coins.
- `/phuwmc level curve` lists every tenth level, and `/phuwmc level curve 120` twenty levels from there.
- Changed once in your own files, and only where you still had what the plugin came with: the scoreboards in `hud.yml`, `party.yml`, `minigames.yml` and `games/`, the formats in `tab.yml` (and its header and footer), `afk.yml` and `nametags.yml`, and the levels in `levels.yml` and `level-rewards.yml`. The console says what was changed and what is your own and stayed.

### Fixed
- "Now playing" in the lobby names the game that is played on the games server. It only looked at its own server.
- Stored levels are worked out again when the server starts, so the list of top levels is right after the curve was changed in the file.
- A player can't get a picture or a head into a text by naming something after it.

## 3.100.0 (2027-01-01)

### Added
- Playtime rewards: `/playtimerewards`, also a button in `/rewards`. 21 levels from 1 to 300 hours, each with coins and XP to claim once. Locked ones show how long is left, and "Claim all" takes everything that waits. Time on both servers counts, time AFK doesn't, and what players have played already counts too. Players are told in chat when they reach one. Change, add or remove levels under `playtime-rewards` in `quests.yml`.

## 3.99.0 (2027-01-01)

### Added
- The first time someone comes online each day, "Day 3 streak" appears in the middle of the screen with a high ping, and under it the coins they can claim with `/rewards`. Once a day on the whole network, so not again when changing server. The words and the sound are `title`, `subtitle` and `sound` under `streak` in `quests.yml`, and are added to your file by themselves.

## 3.98.0 (2027-01-01)

### Changed
- Changing server is smoother: the resource pack is loaded back on the loading screen, so the pictures are there from the first moment and nothing reloads once you are in the world. It is the same when someone joins. Minecraft itself drops the pack on every change of server, which a server can't stop. If a pack does not load within 40 seconds, the player goes in anyway and is asked again there.

## 3.97.0 (2026-12-31)

### Changed
- The spawn is a 2x2: players land in the middle of one of four blocks instead of a 3x3. Stand where the four blocks meet and run `/setspawn`. The size is `teleport: pad-size` in `spawn.yml` (3 = 3x3 as before), and it is added to your file by itself. It also counts for the first-time spawn.

## 3.96.1 (2026-12-31)

### Fixed
- The resource pack did not come back after going from one server to the other: Minecraft drops it on the way, but Velocity thought the player still had it and kept it back. Now every server sends it again.
- Empty boxes instead of the rank and tag pictures over a player's head (and in holograms) after going from one server to the other. Minecraft drops the resource pack on the way and kept showing texts it drew before the pack was back. They are now drawn again as soon as the pack has loaded.
- A resource pack that fails to download is tried once more. If that fails too, the server's log says for whom, and the player sees words instead of boxes.

## 3.96.0 (2026-12-29)

### Changed
- There is one Champion at a time: the player at the top of the leaderboard, with the most wins in all games together. Before, the best player of each game had the tag. When someone passes them, the tag moves within a minute, also between the servers. It still takes at least 5 wins (`champion-wins` in `cosmetics.yml`), and whoever is banned can't be it.
- The Discord leaderboard puts who needed fewer games first when two players have the same wins, like the one in the game.

## 3.95.0 (2026-12-29)

Your own player card in the hotbar, chat colours with one click, and applications for staff and the Build Team on Discord.
Stop both servers, put this version on both, then start them. The Studio needs its newest version for the Discord parts.

### Added
- Your own head is in the lobby hotbar (`profile` in `hub-items.yml`). A click opens your profile. It is added to your file once, in a slot that is free.
- `/apply` in the game says how to apply on Discord, and how to link your account first if you haven't.
- Applications for staff and the Build Team (Studio, Discord, Applications). `/apply` on Discord shows what you still need and gives you your own link to the form, which is on the public site beside the leaderboard. Nobody needs the Studio for it. Staff give each a score from 1 to 10, an admin has the final say, and an average below 5 can't be accepted. After applying you wait 24 hours. Off until you switch it on.
- `/stats` on Discord shows the player card as a picture: skin, rank and tag pictures, level, wins, games and playtime.

### Changed
- Chat colours: click a colour you own and you wear it. For another one you choose 2 days or forever. No descriptions to read.
- Every page of `/cosmetics` has the kinds along the top, so you can go from one to the next without going back.
- The profile shows less at once: level, wins, coins, playtime, quests, mastery, friends and party. All other numbers are one click away under Playtime. A profile menu you changed yourself stays as it is.
- Players on the first rank see `/apply` when they press Tab (`guests-see` in `commands.yml`).

## 3.94.0 (2026-12-28)

Parties across both servers, shorter sessions with fresh games, and a simpler menu. Stop both servers, put this version on
both, then start them.

### Added
- Parties work across both servers. Invite someone who is on the other server, chat messages about the party reach everyone, and when the leader joins Nano Games the members on the other server come too.
- A friend on the other server can be invited to your party from `/friends`.
- `games: avoid-repeats` in `party.yml`: the games of the last three sessions are less likely to come up, in the session and in the vote. Also a switch in the Studio (Minigames).

### Changed
- A session is 6 games in a new order each time (`per-session`, `randomise` in `party.yml`). This changes your `party.yml` once.
- The main menu has 9 buttons instead of 16: your profile, Play, Games, Rewards, Cosmetics, Friends, Party, Leaderboards and Settings. Rules, Help and Server are in Settings now. Homes and teleports are out of the menus; their commands still work. A menu you changed yourself stays as it is.
- The AFK Pool is off: gone from the menus, leaderboards and profiles, with its commands. `pool: enabled: true` in `afk.yml` brings it back. `/afk` still works.
- The BET menu no longer opens by itself. While bets are open, a shining gold ingot called Betting Menu appears in the player's hand with a chime; a right click opens it. Clicking in chat and `/bet` work too. (`betting: open-menu` and `bet-item` in `party.yml`)
- Hats and Pets are not in `/cosmetics` until they are on.
- Fewer repeating chat messages: the Discord one every 30 minutes, no repeating rules one, and the welcome to who hasn't accepted the rules only when they join. Messages you changed yourself stay as they are.

### Fixed
- A party made or changed on one server was not known on the other until it restarted, so its players could be put on different teams there.
- `/parkour setup`: teleporting took the stick away, so far-apart plates could not be chosen.
- A message between the servers (an invite, a rank, something from the Studio) could now and then get lost when two were sent at the same moment.
- Two setting changes published from the Studio within a second or so: a server could miss the second one.
- The descriptions of Build Battle and Capture the Wool named numbers that were no longer true.

## 3.93.0 (2026-12-28)

Lobby parkour, and new players can play straight away. Stop both servers, put this version on both, then start them:
a server with an older version can't use the database any more.

### Added
- Lobby parkour. `/parkour setup` gives you a stick: right-click your pressure plates in order, from the start to the finish, with as many checkpoints as you like. Settings in `parkour.yml`.
- The clock starts when a player leaves the start plate. Every checkpoint shows its time, how long that part took, and how it compares to their best run. Falling brings them back to their last checkpoint.
- `/board create <name> parkour`: a leaderboard with the ten fastest runs. `/parkour` shows them in chat. The first finish pays 50 coins and 100 XP.
- `/parkour reset <player|all>` for staff, to remove times.

### Changed
- Only the casino and the claw need the rules to be accepted now. `/pay` and the daily reward and quests no longer do. This changes `blocked-commands` in your `verification.yml` once.
- Opening the casino or the claw without having accepted the rules opens the rules, and the casino or claw right after accepting.

## 3.92.0 (2026-12-27)

Rewards to claim, and a page with every tag. Put this version on both servers at the same time.

### Added
- `/rewards` (also `/daily`): one menu to claim the daily reward and gifts, with the seven days of the week and what each pays. There is a Rewards button in `/menu`, if you have not changed that menu yourself.
- Welcome back gifts, claimed in the same menu: for who was away for 14 days (75 coins, 150 XP), 30 days (150, 300) or 90 days (300, 500). Change them in `quests.yml` under `welcome-back`.
- `/collection`: every tag, which ones a player has, how to get the others and how many players have each. Also a click away in `/tags` and `/rewards`. A Studio tag that is only given by hand stays hidden from who doesn't have it.

### Changed
- The coins for coming online every day are now claimed in `/rewards` instead of being paid by themselves. The streak still counts by itself. A reward that isn't claimed waits until its week of seven days is over or the streak ends.
- "Rewards" in `/menu` is now called "Ways to earn".

### Fixed
- The Friends and Game Mastery buttons of `/menu profile` now also reach servers that had the menu from 3.82 or 3.84, if you have not changed it yourself.

## 3.91.0 (2026-12-26)

Put this version on both servers, and deploy the latest Network Studio.

### Added
- Network Studio: give a player a tag, take one away, and choose which ones they show: the new "Tags" on a player's page. "Ranks and tags" lists who has a tag, with a box to give it to someone else.
- A player who is online gets a message when they are given a tag (`tags.given` in `messages.yml`).

### Changed
- A tag given by hand stays, even if the player has not earned it, and one taken by hand does not come back by itself. Tags given by hand do not use up the places of tags for the first players, such as OG.

## 3.90.0 (2026-12-26)

Changing how things look is easier in the Network Studio. Put this version on both servers, and deploy the latest Network Studio.

### Added
- "Show me in game": a message, title, sound or menu from the Network Studio is shown to one player only, before it is published. Nothing in it can be clicked, and it changes nothing.
- Holograms and leaderboard texts (`holograms.yml`, `boards.yml`) can be changed from the Network Studio. Each server keeps its own, as before. One made or moved in the game is in the Studio within seconds. Shared settings have to be on.
- Network Studio: every text box for something players read has buttons for colours, fades, styles, symbols, the pictures of the resource pack and values such as a player's coins, with a preview.
- Network Studio: sounds are chosen from a list that can be searched, and played to you in the game.
- Network Studio, "Audit log and undo": every change of a settings file says in words what it changed, and one tap takes back that change and nothing else. A file with changes that are not published yet lists them too.
- Network Studio, "Ranks and tags": make, change and delete tags: on certain days (once, every year or around Easter), for the first players, for a streak, for the most wins, for boosting, or given by staff.
- Network Studio, Communication, "All messages": all of `messages.yml` with how each message looks, by what it belongs to, and a search for words in them.
- Network Studio, Minigames, Settings: one page for each game with what is changed most: players, time, coins, XP, how it plays and its sidebar.
- Network Studio, Appearance: "Colours" (the brand colours), "Holograms" (each server its own) and "Themes": whole looks that are saved, changed aside and switched on with one tap, or by themselves on the days you choose every year. Christmas, Halloween, Summer and Easter colours to start from.
- Network Studio: the search understands what you want to change, such as "coins for winning", and the star at the top of a page keeps it on the Dashboard.
- Network Studio, new page "Ranks and tags" (under Network): every rank and tag with its picture from the resource pack, who it is for, how a tag is earned, whether it can be earned now and how many players have it, and how it all looks in chat and in the tab list, with and without the pack. This part needs only the Studio deployed, not the jar.
- Network Studio: the Configuration centre names the settings files your servers have not sent, and why. (A file that a new version adds is shared by itself, once the server has that version.)
- Network Studio, Discord page: ranks and Discord roles follow each other both ways for linked accounts. A role given or taken on Discord now changes the rank in the game, just as a rank changed in the game changes the role. The highest rank is never given or taken from Discord. A switch under "Roles that match ranks" turns this off.
- Network Studio, Discord page: "Role for new people". Everyone who joins your Discord gets the first role (Guest) by themselves, and so does everyone who is there already without a rank. Linking an account swaps it for the role of their rank. The bot needs "Server Members Intent" switched on at discord.com/developers. Also only the Studio, not the jar.

## 3.89.0 (2026-12-25)

The Booster tag comes by itself. Put this version on both servers, and deploy the latest Network Studio.

### Changed
- Booster is no longer given by staff. Who boosts your Discord server and has linked their account (`/discord link` in the game, then `/link` in Discord) gets the tag within about ten minutes, and it goes when they stop boosting, leave the Discord server or unlink. The bot of the Network Studio looks after it.
- The Booster tag that 3.88.0 put in `ranks.yml` is taken out, unless you gave it permissions.
- Network Studio, Discord page: linked accounts show who is boosting.

## 3.88.0 (2026-12-25)

The whole set of tags. Put this version on both servers, with the new `nano-games-pack.zip` (98 pictures, 44 KB).

### Added
- `/tags`, also in `/cosmetics`: all the tags a player has, and a click shows one or takes it off. At most two show at once, besides the rank, in chat, the tab list and over the head. `tags: most-at-once` in `cosmetics.yml` changes that.
- Tags players earn by themselves and keep for good: OG (the first 150 players), Beta (played before the full release), 2026 and 2027 (played that year), and Christmas, Summer, Easter and Halloween (played in that season, every year). They count for the past too.
- Two that can be lost: Streak (30 days in a row; missing one takes it away) and Champion (the most wins in a game or in whole sessions, at least 5; whoever passes them takes it). Pointing at a Champion tag in chat says in what.
- Event Winner and Booster, given by staff: `/rank tag add <player> event` or `booster`.
- All days and numbers are in `cosmetics.yml` under `tags: earned`, and more tags can be added there.

### Changed
- A mastery tag comes at level 2 and changes with the level: bronze, silver, gold, and diamond at level 5. `tag: tiers` in `mastery.yml`.
- All tags stand in one row now: mastery, earned ones, made in the Studio, given by staff, then the rank. A tag made in the Studio stood between the rank and the name.
- Not showing a tag takes nothing away: what Build Team and other staff tags allow always works. Who never chose anything shows their staff tags, as before.

## 3.87.0 (2026-12-25)

The new rank and tag pictures, with a small resource pack (`nano-games-pack.zip`, 20 KB). Put this version on both servers, then upload the pack in the Network Studio (Resource pack) and switch it on. It does not have to be required: players without it read words, as before.

### Added
- Rank pictures: chat and the tag over a player's head show the icon and the word, the tab list only the icon. Manager, Staff, Patron and Guest are found by themselves by their name; `picture:` in `ranks.yml` chooses another one, or none.
- Icons for the tags Build Team, Beta and Booster. Booster is added to `ranks.yml` if it is not there yet: `/rank tag add <player> booster`.
- Mastery tags are pictures too, in chat and in the tab list, and say which game it is when you point at them in chat.
- The pack's gold coin in front of coins, on the sidebar too, for as long as `economy.yml` has the ⛃ it came with.

### Changed
- Names have the colour of their rank: Manager #EE3F8E, Staff #BD42FF, Patron #F09A08, Guest #7C8494. `ranks.yml` is changed once for this and the old colours are written in the console; you can change them again.

## 3.86.0 (2026-12-25)

One bet on who wins it all, a vote for the next game, and Game Mastery. Put this version on both servers.

### Added
- Vote for the next game: in the pause after each game three games come up, in a menu and in chat, and the one with the most votes is next (level: one at random). A game that was played already does not come up again, and the game of the week always does until it is played. `voting:` in `party.yml` changes or removes it, `/game next` opens the menu.
- Game Mastery: five levels in every game, from playing it (1 point) and winning it (3 more). The last level gives a tag, such as "Sumo Master", to wear from `/cosmetics`. What players did before counts too. `/mastery` shows every game, there is a button on your own profile in `/menu` if you have not changed that menu yourself, and `mastery.yml` has the points, the levels and the look of the tags.
- `modules.mastery` in `config.yml` switches it off.

### Changed
- Betting is now one bet, before the first game, on who wins the whole session. Players bet up to 100 of their real coins and may back themselves. Next to each head stands what that player pays: more for someone who wins less often, and more with more players.
- The bets come back when a session is stopped or ends early, or when the player left without winning.
- The sidebar shows the bet during the whole session: "Current Bet: 50 on Alex". The line does not take one from the game.
- `betting.type: each-game` in `party.yml` brings back a bet before every game. There is no voting then.

## 3.85.0 (2026-12-24)

The list of game modes on Discord, and your bet on the sidebar.

### Added
- Network Studio, Discord page, "Game modes": one message in a channel of your choice with every game that is switched on, by kind, how it is played, and 🟢 Online with its number of maps or 🔴 Offline when no map is ready. It follows new games and new or changed maps by itself, within about half a minute.
- There you also set the server address and the last line, change what is said about a game or which kind it is, or leave a game out.
- "Current Bet: 0" on the sidebar while players are about to go into a game: in the Nano Games lobby and in the pause before the next game. It goes away when the game starts. `scoreboard.bet-line` in `party.yml` changes or removes it.
- The coin in front of it is the coin symbol of `economy.yml`, so your own coin logo shows there once you set it.

## 3.84.0 (2026-12-24)

Friends, and the winning build in the lobby. Put this version on both servers at the same time (the shared database gets new tables).

### Added
- Friends, across both servers: right-click a player in the lobby and press "Add as a friend", or `/friend add <name>`. They answer in chat or in `/friends`.
- `/friends`: who is online and where, with buttons to go to them, see their profile, invite them to your party, or remove them. A friend who comes online is told in chat. Up to 100 friends.
- A Friends button on your own profile in `/menu`, if you have not changed that menu yourself.
- The showcase: the build that wins a Build Battle stands in the lobby, with its theme, builder and score, until another build wins. Stand in the middle of a free piece of ground in the lobby, as big as your plots, and run `/showcase set` once.
- What was on that ground is saved first and comes back when a build goes. A build that does not fit is not put up, and `/showcase` says what is in the way. Lava, fire, TNT and portals are left out.
- `/showcase remove` takes it away; `/showcase share <corners> <name>` puts any build there.
- `modules.friends` and `modules.showcase` in `config.yml` switch them off.

## 3.83.0 (2026-12-24)

The map manager in the Network Studio.

### Added
- Studio > Gameplay > Maps: every map on the game server, whether it is ready (and what is missing when it is not), how often it was played in the last 30 days, with how many players and for how long.
- A switch on each map: off, it is not played any more; on, it is again. The same as `/minigames enable` and `disable`. A map that is being played is left alone.
- Your own picture and a note for each map. Photos from a phone are made smaller first. Only someone signed in to the Studio sees them.

## 3.82.0 (2026-12-24)

Daily quests, login streaks and achievements. Put this version on both servers at the same time: the shared database gets three new tables, and an older plugin does not start with them.

### Added
- `/quests`: three quests a day, the same for everyone on every server, new at midnight Brisbane time. One easy, one medium, one hard, and a bonus for all three.
- Login streaks: coming online every day pays a little more each day, with a bonus on every seventh day. A missed day starts it again.
- `/achievements`: about the server (every game played, wins, hours, level, streaks) and for each game in three steps. New games get theirs by themselves. What players did before today counts, and is paid when they next come online.
- Everything pays by itself; nothing has to be claimed. A line in chat tells players on their first visit of the day.
- A Quests button on your own profile in `/menu`, if you have not changed that menu yourself.
- `quests.yml` for the quests, amounts and pay; `modules.quests` in `config.yml` switches it all off. Texts are in `messages.yml` under `quests:`.
- Placeholders `%streak%`, `%quests_done%`, `%achievements%` and `%achievements_total%`.
- `/phuwmc resetdata quests` wipes them; `all` does too.

## 3.81.0 (2026-12-24)

The cosmetic maker: make your own cosmetics in the Network Studio, with a moving picture of what they look like.

### Added
- Studio > Appearance > Cosmetic maker: trails, arrow trails, win effects, kill effects and tags. Pick up to three layers of particles, how they move, and their colours, or press "Surprise me".
- They go into `/cosmetics` on every server within seconds. No file to edit and no restart. `cosmetics.yml` is not changed.
- Tags: a short coloured text with a player's name, in chat, over their head, or both. The Tags button shows up in `/cosmetics` once you have made one.
- A cosmetic can be bought with coins, free for everyone, or only given by you (on a player's page in the Studio, under XP and gifts). One that is only given is never sold and never comes out of the claw machine.
- Win effects and kill effects get more pages in `/cosmetics` when there are more than nine.

## 3.80.0 (2026-12-24)

More for the Discord bot. It needs a few more permissions, so add it once more with the link on the Studio's Discord page.

### Added
- Support tickets: players press a button on Discord and get a private chat with staff, who claim or close it from the staff channel or the Studio.
- Player cards: `/stats <player>` on Discord shows their skin, rank, level, wins, place and favourite game. Without a name it shows your own.
- Game nights: planned on the Studio's Events page, they become a Discord event people sign up for, with a reminder there and in the game.
- Game of the week: chosen by itself every Sunday (or by you), it pays more coins and is always in the session. It can be posted on Discord without a ping. New placeholder `%game_of_the_week%`.

## 3.79.0 (2026-12-24)

A Discord bot, run by the Network Studio and set up on its Discord page. It needs a bot token on the Studio's host (`DISCORD_BOT_TOKEN`).

### Added
- One Discord channel for the servers and the chat: starting and restarting with a green cube, stopping, crashes and maintenance with a red one, and what players say with a grey one. What people write there shows up in the game (`chat: from-discord` in `messages.yml`).
- A separate staff channel for reports, kicks, warnings, mutes, freezes and bans (and when they are lifted), servers that crash, and new players. Each can be off, posted, or posted with a ping.
- `/discord link` gives a code to use as `/link` in Discord. Linked players get the role of their rank, and it follows when their rank changes. `/discord unlink` undoes it.
- A live top ten of the most wins, a weekly summary, and `/online` and `/top` in Discord.
- Studio: shared settings can be switched on from the Configuration centre, the lobby first. The lobby's files become the starting point and old copies are put aside. No more editing `config.yml` for it.
- Studio: each settings file shows when it was saved and from which server.

## 3.78.0 (2026-12-24)

Backups, looks, a resource pack and a public leaderboard from the Network Studio.

### Added
- Backups of the network's shared MySQL database. The lobby makes one every day by itself and keeps the newest seven in `plugins/PHUWMC/data/backups` (`backups` in `config.yml`). `/phuwmc backup` or the Studio's Backups page makes one now.
- One player can be put back to how they were in a backup (coins, level, rank, cosmetics, playtime, game statistics) from their page in the Studio. It needs a two-step code, works once they are offline, and makes a fresh backup first.
- Studio: an Appearance page for the tab list, the sidebar, the server list text and the menus, each with a preview.
- Studio: one server can have its own version of a settings file, while the others keep sharing one.
- Studio: a Resource pack page. Upload a .zip (or give a link), choose whether it is required and what players are asked, and both servers offer it.
- Studio: a public leaderboard, as a separate site with no login and no way into the Studio or the database. Banned players are left out.

## 3.77.0 (2026-12-24)

Chat, events, gifts and numbers in the Network Studio.

### Added
- **Live chat** (Communication): public chat from every server in one list, and you can answer. Players see your line with OWNER in front (`chat.from-studio` in `messages.yml`).
- **Events**: plan double coins or XP for a time, once or every day or week. Players are told before it starts, when it starts and when it ends, and when they join during one. The servers keep to the plan by themselves. `%event%` shows the name of the one that is on.
- **A player's timeline**: visits, games, coins, punishments and reports in one list, with private notes.
- **XP and gifts**: add or take XP, or give a cosmetic, also to someone who is offline.
- **Analytics**: players per day, new players and how many come back, the busiest hours, and which games are played.

### Fixed
- In the Studio's plugin list, a plugin no longer counts as needed by one that was taken off already.

## 3.76.0 (2026-12-24)

Updates, restarts and plugins from the Network Studio. Put this version in by hand one last time; the next ones can come from the Studio.

### Added
- **PHUWMC updates** (Servers): one button, and every server downloads the new version from PHUWMC's own releases, checks it and keeps it ready. It is installed the next time you restart. Needs a code from your authenticator app.
- **Get ready for a restart** (Servers): players are warned, a Nano Games session is played to its end, no new one starts, and the worlds are saved. Then press Restart in your host's panel. It can be cancelled.
- **Plugins** (on a server's page): see what is installed, take a plugin off, or put it back. Its jar moves to `plugins/removed`; nothing is deleted. A plugin that another one needs is not removed.

## 3.75.0 (2026-12-23)

Minigames and the economy in the Network Studio.

### Added
- **Minigames page** in the Studio: the Nano Games session as it happens, with Start now, Skip game, Restart game, Restart session and Stop. Below it, which games a session plays and in what order (`party.yml`), which ones have no arena ready, and the latest matches.
- **Economy page** in the Studio: coins in circulation, who has the most, where coins came from and went this week, and the latest movements.

### Fixed
- An announcement sent from the Studio without "Also to players in the middle of a game" still reached them when `calm.yml` was switched off.

## 3.74.0 (2026-12-23)

Chat and reports work as one network.

### Added
- **Staff chat**: `/sc <message>` (or `/staffchat`) reaches staff on every server. Staff are the ranks that can open `/mod`, so there is nothing to set up. The look is `moderation.staff-chat` in `messages.yml`.

### Changed
- Chat from another server no longer has the server's name in front. If you wrote your own `network.chat-tag` in `config.yml`, it stays; set it to `""` for none.
- A new `/report` is told to staff on every server, not only the one it was made on.

### Fixed
- With betting on real coins switched on (it is off by default), restarting the lobby gave back the bets of a session still being played on the game server, and the winners were then not paid. Only the game server gives bets back now.

## 3.73.0 (2026-12-23)

Announcements and moderation in the Network Studio.

### Added
- **Announcements from the Studio** (Communication): write one with a live preview and send it now, at a set time, or again every hour, day or week, to every server or one. Each server reports how many players saw it. You choose whether players in the middle of a game see it too.
- **Automatic messages** (`announcements.yml`) can be switched, edited, added and deleted in the Studio, with a preview.
- **Moderation page** in the Studio: open player reports, every active ban, mute and freeze with a button to lift it, and the latest punishments.

## 3.72.0 (2026-12-23)

Players in the Network Studio.

### Added
- **Players page** in the Studio: search by name or UUID, and a profile with rank, coins, level, time played, punishments, coin history and game statistics.
- **From a profile:** change a rank, give or take coins, warn, mute, freeze, kick or ban, and lift a punishment. It takes effect on every server within a second or two, is written in the Studio's audit log, and shows as "Studio" in the servers' own history.
- **Coins changed in the Studio show at once** to a player who is online.

## 3.71.1 (2026-12-23)

Only the Network Studio changed; the plugin is the same as 3.71.0.

### Fixed
- Search in the Studio (Ctrl K) could open a settings file when you typed a rank's name and pressed Enter. It now only lists what contains the words you typed, best match first.

## 3.71.0 (2026-12-23)

Nearly every setting can now be changed from the Network Studio, without opening a file. The plugin itself is the same as 3.70.0.

### Added
- **Configuration centre** in the Studio: every settings file the servers share, as a form. Each setting has the description from the file, a fitting control (switch, number, colour, text or list) and its default value. Search finds a setting in any file.
- **Edit as text** for anything the form does not show. A file with a mistake cannot be published.
- **Earlier versions:** the last ten versions of each file can be brought back into the editor and published again.
- **Server pages** in the Studio: players, ticks per second, version, and which settings files a server has not taken yet.
- **Unpublished changes are kept** while you move around the Studio, and shown at the top of every page.

## 3.70.0 (2026-12-23)

The first working part of the Network Studio: a private website that will manage the whole network. It is not ready to use yet; this version proves the foundation.

### Added
- **The Studio's backend** (a separate program, `phuwmc-studio-<version>.jar`, not a plugin). It signs in one owner account, lists the servers that are online, and publishes a settings file to every server. It only talks to the database the servers share; it never connects to a server and cannot run commands.
- **The Studio's first pages** (built into the same program): sign-in, a dashboard of the servers that are online, a rank editor that publishes a rank's name, prefix and colours to every server and shows each server confirming, and the audit log. Sections that are not built yet are marked "Planned".
- **Search in the Studio** (Ctrl K): type a few letters to open a page or a rank.
- **To-do and future projects** in the Studio: your own list of jobs and ideas, each with a status and a note.
- **Files to host the Studio** (`Dockerfile.studio`, `render.yaml`). Passwords are typed in on the host and are not in the files.
- **Two-step login for the Studio** (Administration, Security): a code from an authenticator app on top of the password, with eight single-use recovery codes. Each code works once, and wrong codes pause sign-in.
- **Servers say which version of each shared settings file they run**, and it is remembered (database table `server_files`). The Studio shows a change as applied on a server only when that server has said so, also when it was off and took the change on its next start. A stopped server stays on the Studio's list as offline.

## 3.69.0 (2026-12-23)

Less to do twice on a network: reloads, arenas and WorldEdit clipboards cross servers by themselves.

### Added
- **`/phuwmc reload` reloads the other servers too** (`network: reload-everywhere` in `config.yml`). The other server's console says what it reloaded and why.
- **A saved arena is offered to the other servers.** After `/minigames save <arena>` (or the guide's save), staff on the other servers get a line with a **[Bring it here]** button; `/minigames unpack <arena>` does the same. Nothing is replaced on a server until someone there asks for it (`network: share-arenas`).
- **WorldEdit clipboards follow you.** `//copy` on one server, change server, `//paste` on the other. The clipboard is carried for 30 minutes after you leave the server you copied on, and you are told when it has arrived (`network: share-clipboards`). Works with WorldEdit and FastAsyncWorldEdit; a clipboard over 24 MB is not carried, and the console says so.

### Kept apart, on purpose
- Spawns, worlds, holograms and leaderboard boards stay each server's own, as before.

### To know
- All three are on by default once `network: enabled` is true. Both servers need this version: the database gains a table for the clipboards, and an older jar will refuse a database it doesn't know.
- The clipboard carry has not been run against a real WorldEdit by anyone: the automated servers don't have it. If it can't read or write a clipboard, the console says why and you are told to use `//schem save` instead.

## 3.68.0 (2026-12-23)

Hunters vs Runners: the Stalker can wear its own model, and it growls.

### Added
- **The Stalker's own model**, through the BetterModel plugin. Put `hunter.bbmodel` (in the repository under `models/`) in `plugins/BetterModel/models`, run `/bettermodel reload`, and set `stalker: model: hunter` in `games/hunters.yml`. It then uses the model's animations by name: it rises from a crouch as it appears, walks and runs, looks about when it has lost someone, points when it notices a Runner, swipes for a hit and hunches over afterwards.
- **A moving Stalker only plays the moving animations** (`run_spot`, `run_attack`, `walk_search`), so its legs never stop while it travels.
- **It growls** now and then while it has nobody in its sights, for everyone within 24 blocks (`sounds: stalker-growl`; with the sound pack, `nanogames:stalker.growl`).
- PHUWMC is not built against BetterModel and does not need it. With `model: ""`, without the plugin, or if the model is missing, the Stalker keeps its suit of dark armour and the console says why, once.

### Fixed
- **An error in the console when a Stalker's hit ended the match.** The match still ended correctly, but the Stalkers' thinking for that moment stopped with a `ConcurrentModificationException`. It no longer does.

### Not tested
- The model has not been seen in a game by anyone: the automated servers have no BetterModel and no resource pack. What is tested is that everything else in Hunters vs Runners still works with the new code in place.

## 3.67.0 (2026-12-23)

Sabotage: a post for every player, and work done with real buttons and wheels.

### Added
- **Posts.** With rooms marked, each player is given one of the rooms that has work in it, spread evenly, and told: "Your post: Electrical. Most of your work is there." Where their post has a place for a kind of work, that is the one they are given; a power route and a data drive start there and go on elsewhere. Seeing someone far from their post now means something (`rooms: posts` in `games/sabotage.yml`; `false` deals work across the whole map as before).
- `%mg_post%` for the sidebar: your own room.
- The Studio's Sabotage page has the switch for it.
- **A real keypad.** Mark the nine buttons of a keypad (arena point `code-key`, in order 1 to 9) and Security Verification is done in the world: the console shows the four digits, then the player presses them on the real buttons. A wrong press starts the code again. Anyone's press clicks, so a Saboteur can stand there pressing buttons too.
- **Real valve wheels.** Mark the three wheels of a valve console (`valve-wheel`) and Oxygen Regulation is done in the world: the console sets the gauges, shown above your hotbar, and each click turns a wheel one notch until all three read right. Each turn hisses and puffs where everyone near can see it.
- A console with its buttons or wheels not all marked keeps its menu, so nothing changes on a map until you mark them. The arena guide has a step for each.

## 3.66.0 (2026-12-23)

Sabotage, part six: rooms.

### Added
- **Rooms.** Mark each room of the facility with two corner blocks (arena point `room`; the guide has a step for it) and name them in order under `rooms: names` in `games/sabotage.yml`. The names there start as the ten rooms of the layout: Central Hub, Reactor, Security, Electrical, Laboratory, Oxygen Control, Storage, Medical, Communications, Maintenance.
- **A body report says which room the body is in.** While the body is still warm it also says which room someone went towards: the room that Saboteur was in 4 seconds after the hit (`rooms: trail-seconds`), if it is a different one.
- **Each job in a player's list says its room**, so "why were you in Oxygen Control?" is a fair question.
- `%mg_room%` for the sidebar: the room you are standing in (nothing in a corridor).
- A map with no rooms marked plays exactly as before.
- **A Sabotage page in the Creator Studio** (`studio/sabotage`): every setting of `games/sabotage.yml` in boxes, with a plain summary of how a match will go and warnings for values that can't work together. It opens your own file, keeps anything in it that has no box (the sidebar), and gives you the file back to download.

### Fixed
- **Changing server with Velocity's own `/server` no longer shows a "left" line now and then.** The lobby waited 2.5 seconds to hear that the player had turned up on the other server; a slow join took longer. It now waits 6. Someone who really leaves is announced 6 seconds after they go.
- **`/coinparty` could say "You don't have a coin party" to a player who had just been given one.** It went by a number the plugin remembered, which could be a moment behind. It now asks the database each time, so a coin party that exists is always used.

## 3.65.0 (2026-12-23)

Sabotage, part five: coins for what you did, your own sounds, and the sabotage on the sidebar.

### Added
- **Coins for what each player did**, on top of the game's own rewards and paid with them at the end: 2 to one of the Personnel for each job finished, 5 for each vote given to a player who was a Saboteur, and 5 to a Saboteur for each player their Shiv put out (`coins:` in `games/sabotage.yml`). A Shiv elimination also counts as a kill in the player's statistics.
- **A sound for each event is a setting** (`sounds:` in `games/sabotage.yml`): eliminated, meeting, task done, power failure, power back, the meltdown alarm, reactor safe, doors shutting and opening, and a vent. Each takes a Minecraft sound name or one from your resource pack; `""` is no sound. They start as the sounds the game already made.
- **The sidebar names the sabotage that is running** (a red line under the work, empty when nothing is). On a server with its own `games/sabotage.yml`, add `%mg_sabotage%` to `scoreboard: lines` to have it.

## 3.64.0 (2026-12-23)

Sabotage, part four: the sabotages and the vents.

### Added
- **The Sabotage panel.** Each Saboteur carries a redstone torch in the last hotbar slot. A right click opens three sabotages, one at a time, with a pause between them (`sabotages:` in `games/sabotage.yml`). The other Saboteurs are told which one was started; nobody else is.
- **Power Failure.** The Personnel can't see far (the Saboteurs can) for 40 seconds, or until anyone resets the Electrical panel (arena point `fix-power`).
- **Reactor Meltdown.** A red countdown for everyone, 45 seconds. Two players must press the two reactor panels within 3 seconds of each other (`fix-reactor`, mark two). If nobody does, the Saboteurs win. The emergency button doesn't work while it runs.
- **Door Lockdown.** The doorways within 16 blocks of that Saboteur fill with iron bars for 12 seconds (`door`: two corner blocks per doorway). If none is that close, the nearest one shuts.
- **Vents.** A Saboteur who right-clicks a vent comes out at the one it is paired with (`vent`: 1 leads to 2, 3 to 4). For anyone else it does nothing.
- A meeting stops whatever is running, and the pause before the next sabotage starts when the meeting ends.
- The arena guide (`/minigames setup sabotage <name>`) has a step for each of the four new kinds of place. A map with none marked for a sabotage simply doesn't offer it.
- `%mg_sabotage%` for the sidebar: the sabotage that is running, or nothing.

### Changed
- The comment over `team-balance:` in `minigames.yml` now says party. (Members of the same party were already put on the same side in Turf Wars, Capture the Wool and Sniper Rifles: `keep-parties-together: true`.)

## 3.63.0 (2026-12-23)

The plugin learns this server's name from Velocity, so `this-server` never needs setting.

### Changed
- **`network: this-server` in `config.yml` sets itself.** When a player joins through Velocity, the plugin asks Velocity what it calls this server and uses that name from then on. It is kept in `plugins/PHUWMC/data/proxy-name.yml` and used at every start after that, whatever `config.yml` says.
- The console says so when the name differs from `config.yml` (it used to be an error asking you to edit the file). Restart once after that line, so every part of the plugin starts with the right name.
- It is learned even while `network: enabled` is false, so it is already right the day you switch the network on.
- Still yours to set: `network: enabled: true` and the database under `storage:`, on each server. Those can't be worked out.

## 3.62.0 (2026-12-23)

A simpler hotbar, parties in place of teams, gray menus, and nobody waits on a player who is away.

### Added
- **A Lobby bed in the hotbar**, far right: it does `/lobby`. It is not given on the lobby server itself, or on a server that is on its own (`only-away-from-lobby: true` in `hub-items.yml`).
- **A party goes into Nano Games together.** When a party's leader joins (`/game`), the members on the same server who aren't in a game are put in too, and told why. They can `/leave` as usual (`follow-leader-into-games` in `teams.yml`).
- **A player who goes AFK is taken out of their game or queue**, after the usual AFK time (`auto-afk-minutes` in `afk.yml`, 5 minutes), so a match never waits on them (`remove-afk-players` in `minigames.yml`).
- `%party%`, `%party_members%`, `%party_leader%`, `%party_rank%` and `%topparty_1_name%` and the rest: the team placeholders under their new name. The old `%team...%` ones still work.

### Changed
- **The hotbar is three items:** Cosmetics (the slimeball) far left, the compass in the middle, the Lobby bed far right. The Vote diamond is gone, and so is the emerald Play item wherever the hotbar items are held (the compass does that job).
- **The compass opens `/menu`.**
- **Teams are called parties.** `/party` and `/topparties` are the commands; every text and menu says party. `/team` and `/topteams` still work, so buttons in a menu you have edited don't break. Nothing is lost: the parties are the same ones, with the same members, leaders and scores. The settings file is still `teams.yml` (`party.yml` is Nano Games' own).
- **Menus are filled with gray glass**, not black (`theme: filler` in `menus.yml`; the casino and moderation menus too).
- Your own files are brought in line once at the first start: `hub-items.yml` gets the new layout (names and lore you wrote are kept, and an item of your own in a slot that is needed moves to a free one), `menus.yml` gets the gray filler, and texts that still read as the old default say party. Text you had changed is left as it is.

### Fixed
- **Sabotage: fast clicks in a task menu are no longer lost.** Menus ignore a click that comes within 150 ms of the last one, which is right for browsing but swallowed quick presses on the keypad, the wires, the valves and the reactor panels. Those four menus now count every click.
- A coin party given at the very moment a player's count was being read (just after they joined, or after `/phuwmc reload coinparty`) could show as none until the next reload. The newer number now always stands.

## 3.61.0 (2026-12-22)

/hub is now /lobby, and it reaches the lobby server on any setup behind Velocity.

### Changed
- **/hub is gone; the command is /lobby.** On the lobby server (or a server on its own) it takes you to spawn, as before.
- A `hub` entry in `guests-see` in your `commands.yml` is read as `lobby`, so guests still see it without you editing the file.

### Fixed
- **/lobby sends the player to the lobby server even when `network:` in `config.yml` is off or names this server wrongly.** The proxy is asked what it calls this server; anywhere but the lobby, the player is sent to the server named in `network: lobby` (default `lobby`). Before, such a server treated itself as the lobby and only went to its own spawn.

## 3.60.0 (2026-12-22)

Sabotage, part three: bodies, the emergency button and meetings.

### Added
- **Bodies.** Where a Saboteur's Shiv got someone, their head is left lying on the floor. Anyone alive who right-clicks it reports the body.
- **A body tells less with time.** A report says how long ago it happened: "still warm" within 15 seconds, "a little while ago" within 40, and nothing after that (`bodies:` in `games/sabotage.yml`).
- **The emergency button.** Mark a block as `button` in the arena guide; a living player who clicks it calls a meeting. Once per player, not in the first 20 seconds, and not for 20 seconds after a meeting (`button:`).
- **Meetings.** Everyone alive is brought to the `meeting` points (or the spawn) and held. 5 seconds to take it in, 45 to talk in chat, 20 to vote, 5 for the result (`meeting:`). Work and the Shiv stop while it lasts, and every Shiv takes its full time again afterwards.
- **The vote.** A menu of the heads of everyone alive, and Skip. One vote each; the paper in your hand opens it again if you close it. It ends early when everyone has voted. The player with the most votes is ejected; a tie, or as many skips as the most votes, ejects nobody.
- Whether the result lists who voted for whom, and whether it says which side the ejected player was on, are settings (`meeting: votes-are-shown`, `ejection-shows-the-role`). Both are off.

### Fixed
- In Sabotage, a player who is out can now do their work on a server with `rejoin: ghosts: false` in `minigames.yml`: they are always a ghost in this game, because Minecraft's spectator mode can't use a console's menu.
- A player who is out and clicks a console gets the console, not also the player list or the bed in their hand.

## 3.59.0 (2026-12-22)

Sabotage, part two: the work and the Shiv.

### Added
- **Work for everyone.** Each player is given 5 jobs (`tasks: per-player` in `games/sabotage.yml`), told in chat at the start and shown above the hotbar, with a light over each place. The bar at the top is how far the Personnel's work is. All of it done = the Personnel win.
- **Six kinds of work**, each done at a block you mark:
  - Restore Power: click three generators, in different places, in the order given. A wrong one starts the route again.
  - Data Transfer: take a drive from one terminal and carry it, in your hand, to another.
  - Reactor Calibration: four panels flash in an order that grows each round; repeat it, three rounds.
  - Electrical Repair: join four coloured wires to their other ends.
  - Security Verification: four digits are shown for a moment; type them on the keypad.
  - Oxygen Regulation: turn three valves until each gauge reads what it should.
- **Saboteurs are given work too.** Every console answers them the same, but none of it counts, so standing at one gives nothing away.
- **The Shiv.** A Saboteur's hit with it eliminates one of the Personnel. Nobody is told. It is ready again after 30 seconds, and not for the first 15 of a match (`shiv:` in `games/sabotage.yml`). Nothing else hurts anyone.
- **Out, but still working.** Someone who is out watches as a ghost and can still finish their work at the same places.
- **Marking the places.** The arena guide (`/minigames setup sabotage <name>`) has a step for each kind: right-click the block players will click. The groups are `task-power`, `task-data`, `task-reactor`, `task-wiring`, `task-code` and `task-valve`. A kind with no place marked is not given.

## 3.58.0 (2026-12-22)

Sabotage, part one: the match and the roles.

### Added
- **A new game, Sabotage**, for 5 to 16 players. The players are the Personnel of a facility and some of them are secretly Saboteurs: one up to 6 players, two up to 10, three above that. This first part is the match itself: joining, the countdown, the roles, how it is won, and the reset. Tasks, eliminations, meetings with a vote and sabotages follow in the next versions.
- **Roles told alone.** While everyone is held for the countdown each player sees their role as a title and a line of chat. A Saboteur is also told who the others are. Name tags are hidden for the whole match.
- **How it is won, so far.** The Personnel win when no Saboteur is left. The Saboteurs win when they are level with the Personnel in number, or when the time runs out (10 minutes). The result names the Saboteurs (`result: names-the-saboteurs` in `games/sabotage.yml`).
- **Its talk stays in the match.** Players outside a Sabotage match don't hear it and aren't heard in it, and the living don't hear players who are out (those who are out hear everyone). This is for Sabotage only; the other games are unchanged.
- Settings in `games/sabotage.yml`; the game's entry (name, icon, rewards, `min-players: 5`) is in `minigames.yml`. An arena needs its box and one `spawn` point: `/minigames setup sabotage <name>`.
- It is in the Nano Games order for new installs. On a server with its own `party.yml`, add `sabotage` to `games: order` to have it in a session; a session with fewer than five players leaves it out.

## 3.57.0 (2026-12-22)

The Nano Games cube is the server icon. No PHUWMC logo any more.

### Changed
- **The server icon is the Nano Games cube** (your own picture, on a clear background). A new server gets it in `plugins/PHUWMC/icons/server-icon.png`.
- **Wherever an earlier version put the PHUWMC logo, the cube takes its place.** If `plugins/PHUWMC/icons/` still holds one of the old logos, it is swapped for the cube at startup and the console says so once. A picture of your own in that folder is never touched.
- To use a different picture, put your own file in `plugins/PHUWMC/icons/` and name it in `motd.yml` under `icon:`. `icon: ""` shows the server's own `server-icon.png`.

## 3.56.0 (2026-12-22)

Hunters vs Runners: sounds for being far away and for the gold.

### Added
- **Far-away sounds.** Now and then a Runner with no Stalker within 18 blocks hears one of a list of sounds, picked at random, after a random wait of 20 to 45 seconds. When a Stalker comes close the one that is playing stops and none starts (the heartbeat takes over from there). `games/hunters.yml`: `far-away-sounds:` with `sounds` (a list), `every-seconds` `min` and `max`, `quiet-within-blocks` and `volume`. `sounds: []` turns it off. They are quiet next to the Stalker's own sounds (`volume: 0.3`).
- **A sound near the gold.** A Runner who comes within 5 blocks of a gold block for the first time hears the `near-gold` sound, for them alone. `gold-places: scare-within-blocks` sets the distance (0 = never).
- With the Stalker sound pack in your resource pack: `far-away-sounds: sounds: [nanogames:stalker.far]`, and under `sounds:` `near-gold: nanogames:stalker.gold`, `stalker-step: nanogames:stalker.step`, `stalker-twitch: nanogames:stalker.twitch`, `stalker-creak: nanogames:stalker.creak`.

### Changed
- The `ambience` sound that played to everyone now and then is replaced by the far-away sounds. An `ambience:` line left in your file does nothing.

## 3.55.0 (2026-12-22)

Hunters vs Runners: you hear it coming.

### Added
- **Footsteps.** Each of the Stalker's steps is heard by everyone within 24 blocks, louder while it hunts.
- **Twitches and creaks.** Now and then its joints crack or it creaks, and more often while it stands still after a hit.
- Three more lines under `sounds:` in `games/hunters.yml`: `stalker-step`, `stalker-twitch` and `stalker-creak`. The defaults are Minecraft's own sounds. With the Stalker sound pack in your resource pack, set them to `nanogames:stalker.step`, `nanogames:stalker.twitch` and `nanogames:stalker.creak` (and `stalker-hits` to `nanogames:stalker.thud`).

## 3.54.0 (2026-12-22)

Hunters vs Runners: the gold glows.

### Added
- **The gold glows.** Every 15 seconds the gold blocks still to be found show a gold outline through the walls for 3 seconds, so the Runners know which way to go. `games/hunters.yml`: `gold-glow: every-seconds` and `seconds` (`every-seconds: 0` = never). The bar above the hotbar counts down to it.

### Changed
- **The two sides of the maze.** The Runners start together at the arena's `spawn` point and the Stalker on the far side, at its `hunter` point: set them with the arena guide (`/minigames setup <arena>`), which now says so. An arena with no `hunter` point no longer puts the Stalker among the Runners: it starts at the gold place furthest from them.

## 3.53.0 (2026-12-22)

Hunters vs Runners: walls that move.

### Added
- **Moving walls.** Sections of the maze's walls open for a few seconds and close again, each on its own random timer, so routes appear and disappear. The Stalker uses an open wall too.
- **Marking one.** In the arena guide (`/minigames setup <arena>`) Hunters vs Runners has a new step, "wall": right-click one corner block of a wall section with the setup stick, then the opposite corner block. Every two clicks make one wall; `/minigames setup back` takes the last click away. A section can be up to 5 by 5 blocks and 2 thick.
- `/minigames show <arena>` outlines every marked wall.
- A wall rumbles and drops dust 2 seconds before it closes, and never closes on a player or the Stalker (it waits). After the match every wall is back exactly as it was built.
- Settings in `games/hunters.yml` under `moving-walls:` (how long open, how long shut, the warning), and three more sounds under `sounds:` (`wall-warning`, `wall-opens`, `wall-closes`).

### Changed
- The arena guide's "hunter" step now says it is where the Stalker appears.

## 3.52.0 (2026-12-22)

Hunters vs Runners: everyone runs, the Stalker hunts.

### Added
- **The Stalker.** In Hunters vs Runners no player is the Hunter any more: every player is a Runner, and a mob the plugin controls hunts them. It appears at the arena's `hunter` points after the head start, walks the maze, and chases whoever it hears or sees. Sprinting is heard from 14 blocks, walking from 8, sneaking or standing still from 2; in plain view it sees you from 20. It gives up after 6 seconds without hearing or seeing you.
- **A hit hurts a lot but does not kill outright.** One hit takes 7 hearts and throws the Runner back, then the Stalker stands still for 3 seconds. A second hit too soon puts the Runner out (they watch as a ghost). Health comes back slowly: half a heart every 4 seconds.
- One Stalker for every 8 players (two of them from 16). The last Runner left plays on alone and is told so.
- **A sound for each event**, all in `games/hunters.yml` under `sounds:`: the Stalker appears, it starts chasing you, it hits, a Runner is caught, it gives up, gold is found, you are the last one, and an ambience now and then. The defaults are Minecraft's own sounds; a sound from your resource pack works too (for example `nanogames:stalker.scream`), and `""` is silence.
- It is a suit of dark armour with a skull, its legs walking and its arms out in front when it hunts. It needs no resource pack and works in any world, Peaceful too.

### Changed
- The Runners win together by finding all the gold; the Stalker wins by catching everyone or when the time runs out. Runners are ranked by gold found, then by who was still in, then by who lasted longest. Bets are on "Runners" or "The Stalker".
- All of it is in `games/hunters.yml` (`mode`, `stalker:`, `runners:`, `sounds:`). `mode: players` gives the game as it was, with a player as the Hunter. Your own file keeps working: settings it doesn't have yet use the defaults.

## 3.51.0 (2026-12-22)

Back to Minecraft 26.3.

### Changed
- **Built and tested for Paper 26.3.** The plugin is now compiled against Paper 26.3 and every automatic test (the test server, the bot players, the Velocity network, Multiverse) runs on a Paper 26.3 server instead of 26.4.1. Nothing changes in your settings files.
- A world that was opened on 26.4 cannot be opened on 26.3: start the 26.3 servers with new worlds (or a copy from before the upgrade). Coins, ranks and everything else in the database are not affected.

## 3.50.0 (2026-12-22)

Map building.

### Added
- **Rings.** `/minigames ring <arena> <kind> <count> <radius>` places that many points evenly in a circle round where you stand: spawns, pillars, cages, any kind of point. They face you (the middle); add `out` and they face away. The first one goes the way you are looking. In the arena guide it is `/minigames setup ring <count> <radius>` for the step you are on. `/minigames setup back` (or `/minigames ring <arena> <kind> undo`) takes the whole ring away again.
- **A point on a clicked block.** With the setup stick, right-click a block and the point goes on top of that block, facing the way you are looking, like placing something there (nothing is placed). Right-click the air and it goes where you stand, as before.
- **Which way a point looks.** Every point shows a short line of particles going out the way a player there will look, in the arena guide, in edit mode and with `/minigames show`.
- **The arena's box.** Its edges are drawn while you set it up or edit it, and for five minutes with `/minigames show <arena>`.
- **Changed and not saved.** After every match an arena is put back to its saved blocks, so a change made since the last save used to disappear without a word. Now, when someone breaks or places a block in a saved arena outside a match (or uses a WorldEdit `//` command while standing in it), they are told, with **[Save]** and **[Put it back]**, and the arena is out of the games until one of the two is done. Admins who join are told which arenas are waiting. `/minigames arenas` shows it too.
- **Edit mode.** `/minigames edit <arena>` takes you to the arena in Creative, out of the games, with its box drawn. `/minigames done` saves the blocks and puts it back in the games.
- **Undo a save.** The last 5 saves of each arena are kept. `/minigames undo <arena>` goes back to the save before the last one, in the world too.
- **Arenas as a menu.** `/minigames arenas` in the game opens every arena with its state by colour (ready, not saved, something missing, switched off, being played). Click to edit, right-click to test, shift + click to show its box, shift + right-click to switch it on or off. `/minigames arenas list` is the list in chat.

### Changed
- The arena guide's step for points says that a block can be clicked and that a ring does the whole step.
- `/phuwmc check` is also the list of what a game server still needs: a games hub, a waiting lobby, a results area, the three podium pedestals, an arena for every game in the rotation, and arenas that were changed and not saved. In the game, each line with a command has **[Do it]**, which puts that command in the chat box ready to send.

## 3.49.0 (2026-12-22)

### Added
- Ghost spectating. A player who is out of a game, joined late, or uses `/spectate` now watches as a ghost: they fly as themselves, nobody sees or hears them, nothing can hit them and they can touch nothing. Because they are not in Minecraft's spectator mode, they hold real items:
  - a **compass** in the first slot: a right click lists the players still in the game as heads, and a click on one flies you to them;
  - a **red bed** in the last slot: a right click leaves the game;
  - the **gold bet ingot** in the middle slot while bets are open, exactly as for the players who are still in.
- While someone is a ghost, the other players don't have them in their tab list either (Minecraft takes an unseen player off it); they are back on it the moment they stop being a ghost.
- When the next game of a session starts, a player who was a ghost plays again as normal. Being a ghost is always undone: when they play again, leave, the match ends, or they next join after a crash or restart.
- Arrows, snowballs and other shots fly through a ghost, a ghost standing where a block goes does not stop it being placed, mobs ignore them, and they can't pick anything up, press anything or open anything.
- Switch: `minigames.yml` `rejoin: ghosts` (`false` = Minecraft's spectator mode as before: through walls, no items). Staff who watch a game as staff are still in spectator mode.

## 3.48.0 (2026-12-22)

### Added
- World flag **Advancement messages** in `/worlds` → Flags (and `/worlds flag <world> advancement-messages off`): no "has made the advancement" lines from that world.

### Changed
- A player who is waiting for, playing or watching a minigame never causes a "has made the advancement" line, whatever the world's flag says.
- No `[Nano Games]` prefix on a game's own lines for a player who is in a game: there, everything is from the game. (`calm.yml` `no-prefix-in-games`)
- The waiting lobby is quiet: "joined the game", "left the game" and "every arena is in use" are no longer chat lines (who is here, how many are needed and the countdown are on the scoreboard), and "countdown stopped" shows above the hotbar. (`calm.yml` `hide` and `actionbar`)
- The final results list the first 3 places in chat (it was 10), then your own line and what you were paid. (`party.yml` `scoring: results-shown`)

### Fixed
- The arena guide's last line, "is ready to play" with **[Test it]**, was not shown after the arena was saved and opened (3.44.0 to 3.47.0).

Already the case, so nothing changed: other players' hats, pets and trails are not shown inside a match (`cosmetics.yml` `in-games`, `hats-in-games`, `pets-in-games`).

## 3.47.0 (2026-12-22)

Less going on for players. Everything here is on by itself after the update; each part has a switch, named with it.

### Added
- New file `calm.yml`: one place per message. A moment (GO!, who won, which game is next) is a title in the middle of the screen. Something that matters for a second (who is out, a kill, a bet placed) shows above the hotbar. Chat keeps what a player may want to read back: their points for each game and the final results. The texts stay in `messages.yml`; `calm.yml` only lists which line goes where, and `enabled: false` puts everything back in chat.
- Lines that only repeated the scoreboard are no longer sent: the "Starting in 3... 2... 1...", the arena line before each game, "Next game", "Place your bets" (the gold ingot and the menu say it), the star line after a win, and Build Battle's second-by-second countdown. (`calm.yml` `hide`)
- A game's rule is explained once. The first time a player sees "FIGHT! Bare hands only. Push everyone else off the platform." they get the rule under the big line; after that only "FIGHT!". (`calm.yml` `explain-once`)
- Quiet while in a game: a player who is waiting for, playing or watching a game is not sent announcements, join, leave and welcome lines, or the other server's join lines. (`calm.yml` `quiet-in-games`)
- A Play item: on the game server (or a server on its own), players at the hub who aren't in a game hold an emerald in the middle of their hotbar; a right click puts them in the queue. It is the same slot the gold bet ingot uses. While they wait for a session to start, a red bed in the last slot leaves the queue. Not given in Creative, and a slot that holds something is left alone. (`party.yml` `play-item`)

### Changed
- Guests are shown a short list when they type `/` and press Tab: game, hub, leave, bet, spectate, rules, coins, cosmetics, msg, r, discord and vote. Every other command their rank may use still works when typed. Ranked players and staff see what they saw before. (`commands.yml` `command-visibility: guests-see`; `[]` shows guests everything again)
- First join: the new player gets the welcome title and no welcome lines in chat. (`first-join.yml` `welcome: lines-in-chat`)
- The sidebar during a game has at most 8 lines (it was 15), so only the top of a game's own lines shows. (`party.yml` `scoreboard: max-lines`)

## 3.46.0 (2026-12-22)

### Added
- The placement wand: `/wand` gives it (and `/wand` again puts it away). Right-click a block and pick what goes there: a **hologram** (you are asked for its text), a **leaderboard** (it faces you), a **launch pad**, or a **particle area** (the block is one corner; right-click the opposite corner next).
- Lining things up by hand: a hologram or leaderboard you just placed is "held" by the wand. Left-click another block to move it there, sneak and scroll to nudge it a tenth of a block the way you are looking (look up to nudge it up), and sneak and right-click to turn it 15°.
- Right-click a block next to a hologram or leaderboard that is already there to pick it up again, or shift + right-click it in the menu to remove it.
- Everything the wand places is an ordinary hologram, board, pad or area: the usual commands (`/hologram`, `/board`, `/particlearea`) still change them. New ones are named `holo1`, `board1`, `area1` and so on.
- Permission `phuwmc.wand` (operators, and anyone with `phuwmc.admin`). NPC spots are not on the wand: they belong to FancyNpcs.

## 3.45.0 (2026-12-22)

### Added
- `/phuwmc settings` on the game server has a new button, **After a session**: players go back to the main lobby, or stay on the game server (at `/minigames sethub`). One click changes it and it applies straight away.

### Changed
- `network: return-after-session` in `config.yml` now applies on `/phuwmc reload`. It needed a full restart before.

## 3.44.0 (2026-12-22)

### Added
- The arena guide: `/minigames setup <game> <name>` sets up an arena one step at a time. You get a setup stick, and a bar at the top of the screen says what the current step is. Left-click a block for each of the two corners, then stand in each spot the game needs and right-click. It asks only for what that game needs, in order, and says how many are set and how many are needed.
- When the points a game needs are set, the guide offers **[Next step]** and still takes more (more spawn points, for example). Kinds a game can do without show **[Skip]**.
- The last step saves the arena's blocks and opens it for matches, then offers **[Test it]**, which starts a test game in the new arena.
- `/minigames setup back` undoes the last thing you set, `/minigames setup cancel` stops and keeps what is set, and `/minigames setup <arena>` carries on with an unfinished arena. `/minigames setup here` does the current step where you stand, without the stick.
- While you set an arena up, its corners and points glow for you, so you can see what is placed.
- Build Battle plots are still chosen with the WorldEdit wand; the guide asks for each plot in turn and a right click with the setup stick takes the selection.
- The single commands (`setarena`, `setpoint`, `setplot` ...) all still work, and the guide stores everything exactly as they do.

## 3.43.0 (2026-12-22)

### Changed
- Murder Mystery, Hunters vs Runners and Hide and Seek: the locator bar (the dots above the hotbar that point at other players) no longer gives anyone away. Players of these games are on nobody's bar while they play and are back on it afterwards. The other games keep theirs. Switch per game: `locator-bar` in `games/murder.yml`, `games/hunters.yml` and `games/hide.yml`.
- Nano Games: when a player leaves and only one player of the session is left, the session ends there and then. The game being played goes to the player who stayed, and they are taken straight to the results and the podium. Before, the session waited for someone to come back. Switch: `party.yml` `leaving: end-when-one-left`.
### Fixed
- `/spectate`, and joining a game that is already being played: the player is now always in spectator mode. Coming from another world, that world's own game mode (set by Multiverse or another plugin) could be put back on them a moment after they arrived, leaving them only hidden. It is set again on arrival and checked every second while they watch. The same for staff who watch a game.

## 3.42.0 (2026-12-21)

### Added
- `/tp <player>` works across the network. If the player is on the other server, you are sent there and put next to them. `/tp <who> <player>` works the same way for moving someone else. It uses Minecraft's own `/tp` permission, so it is for staff as before. The teleport button in `/mod` does it too.
- The `/mod` menu's Online list shows everyone on the network, not only the players of the server you are on. Players on another server have an "On: <server>" line, and you can kick, ban, mute, banish or teleport to them from there.
- Betting: while bets are open, every player who can bet holds a gold ingot in the middle of the hotbar. A right click with it opens the BET menu, to place or change a bet. It is taken away when the game starts and can't be dropped or moved. Switch: `party.yml` `betting: bet-item`.
- Join, leave and first-join welcome lines are shown on every server of the network.

### Changed
- Guests can't use `/rank` or any of its extras (`/rank list`, `/rank view` ...): players on the default rank are told they don't have permission. Staff who can set ranks are not affected. Switch: `ranks.yml` `default-rank-can-use-rank-command`.
- A "left" line now shows when someone leaves the network from the game server too (before, only from the lobby). It appears about two seconds after they leave, once it is known they didn't just change server.
- "First join" means new to the network: the welcome and the first-time spawn no longer happen again the first time a player visits the other server.

### Fixed
- Banish now removes the player. On a network, a kicked, banned or banished player on the game server was only dropped back onto the lobby; they are now disconnected with the kick screen. The same for players sent off by maintenance mode.
- Banish reaches a player who is on the other server: their inventory is cleared and they are removed there, straight away.
- Changing server with Velocity's own `/server` no longer shows a "left" line.

## 3.41.0 (2026-12-21)

### Added
- One tab list for the whole network. Everyone on every server shows in the list you see when you hold Tab, with their head and rank tag, sorted as your tab list sorts today. A player in the lobby and a player in a game sit in the same list.
- It needs a second, small jar on the proxy: put `phuwmc-velocity-3.41.0.jar` in **Velocity's** `plugins/` folder and restart Velocity. It has no settings: the look comes from `tab.yml` as before. Keep it the same version as `phuwmc-core` on the servers.
- Vanished staff are in nobody's list, on any server.

## 3.40.0 (2026-12-21)

### Added
- `/phuwmc settings`: a menu for the everyday switches. Every feature (module) is there with what it does: click one to switch it on or off. That changes its line in `config.yml` (and nothing else in the file) and starts or stops the feature at once. An orange one is switched on but did not start.
- The bottom row of that menu: maintenance mode on and off, the setup check, the status screen, shared settings and a reload.

## 3.39.0 (2026-12-21)

### Added
- Discord alerts, through a webhook (no bot). Paste your channel's webhook URL into `config.yml` under `discord:` → `webhook`, then `/phuwmc reload`; `/phuwmc discord` sends a test message. Keep the URL secret. Each alert can be switched off under `discord:` → `alerts`:
  the server is up or stopping; problems the server started with (what `/phuwmc check` calls a problem); scheduled restarts; maintenance mode on and off, and by whom; on a network, another server that stops answering, and when it is back.
- Scheduled restarts: `config.yml` → `restarts:` (`enabled`, `times` such as `["05:00"]`, `timezone`, `warn-minutes`). Everyone is warned, a Nano Games session being played is finished first (for at most `wait-max-minutes`), the game server's players are sent to the lobby, and the server restarts. `/phuwmc restart` shows the next one; `/phuwmc restart now` restarts at once. Your host has to start the server again after it stops (most do).
- An alert never pings anyone, and the webhook URL is never written to the console.

## 3.38.0 (2026-12-21)

### Added
- Maintenance mode: `/maintenance on [message]` and `/maintenance off`. While it is on, only staff can be on the server: everyone else is sent off with your message (or "Down for maintenance"), and the server list shows the `maintenance` MOTD from `motd.yml`. On a network one command covers every server, and it stays on through restarts until you switch it off.
- Who counts as staff: operators, and ranks with the permission `phuwmc.maintenance.join`. `/maintenance` itself needs `phuwmc.maintenance` (operators have both).

## 3.37.0 (2026-12-21)

### Added
- `/phuwmc status`: one screen for the whole network. Each server with its players, TPS, milliseconds per tick and plugin version (and a warning when a server runs a different version, or isn't answering), this server's memory, the Nano Games session, and how many things `/phuwmc check` would list.

## 3.36.0 (2026-12-21)

### Added
- Undo for shared settings: `/phuwmc shared undo <file>` (for example `/phuwmc shared undo ranks`) puts a shared settings file back as it was before its last change, on every server, and reloads it. Running it again brings the change back. The last 10 versions of each file are kept.

## 3.35.0 (2026-12-21)

### Added
- A test-server switch: `test-server: true` in `config.yml`. That server keeps coins, levels, ranks and stats in its own `data/phuwmc.db` and stays out of the network (no shared chat, settings or player data), whatever its `storage:` and `network:` blocks say. Nothing done there reaches real player data.
- A test server says **TEST SERVER** in the tab list, in `/phuwmc info` and in `/phuwmc check`. `%test_server%` is "TEST" there and empty elsewhere.
- Arena packs made on a test server still reach the network when its `storage:` block has the network's MySQL details: build and `/minigames pack` on the test server, `/minigames unpack` on the game server.

## 3.34.0 (2026-12-21)

### Added
- Arena packs: build an arena on one server and put it on another. `/minigames pack <arena>` puts the arena's saved blocks and every point into one file, `plugins/PHUWMC/arena-packs/<arena>.zip`. On a network the pack is also shared through the database, so there is no file to copy.
- `/minigames unpack <pack>` builds the arena on this server, in the same world and place. `/minigames unpack <pack> here` builds it with its lowest corner at the block you stand in (for a server with different worlds). Add `as <name>` to give it another name. An arena that already exists is never overwritten.
- `/minigames packs` lists the packs this server can unpack.

## 3.33.0 (2026-12-21)

### Added
- `/phuwmc check`: reads the whole setup and says in plain words what is wrong and how to fix it, what is still to set up, and what is fine. It covers every settings file (with the line of a mistake), the database, modules that are switched on but not running, the network, the spawn point and the arenas. It changes nothing.
- On a network, each server asks Velocity what it is called and compares that with `network: this-server` in `config.yml`. If they differ, the console says so at once, with the name to use.

### Changed
- When the database can't be opened, the console says why in words you can act on. For example: the MySQL user may not use that database, and `database` must be the full name your host's panel shows. Before, every module said "data/phuwmc.db isn't available", even on MySQL.

## 3.32.0 (2026-12-21)

### Changed
- `/game test <game> [arena]` is now a real test game: it starts after 10 seconds with whoever is in its lobby (one player is enough, or you and an alt who runs the same command), and nothing is counted for it: no coins, statistics, stars or rewards. Before, it waited for the game's usual number of players and counted like a normal game.

## 3.31.0 (2026-12-21)

### Added
- World flags: what a world's blocks may do by themselves. In `/worlds`, right-click a world, then **Flags**: falling blocks, leaf decay, block updates (torches and plants popping off), water and lava flow, fire spread, plant growth, natural changes (ice, snow, coral, concrete powder), explosion damage, mob griefing and trampling. Click one to switch it.
- "Build map: everything off" on that page: a map stays exactly as you place it. "Normal: everything on" puts it back.
- A world made with "+ New world" starts with falling blocks and leaf decay off (`worlds.yml` → `flags:` → `new-worlds`). Existing worlds and arena worlds are unchanged until you set a flag.
- Also as commands: `/worlds flags <world>` and `/worlds flag <world> <flag|all> <on|off>`.

## 3.30.0 (2026-12-21)

### Added
- New settings arrive in your files by themselves. When an update adds a setting, the plugin writes it into your own file at startup, with its comments, next to its neighbours and at its default. No more pasting blocks. Your own lines are never changed, and the file as it was is kept in `backups/settings/`.
- Only settings that are new in the update are added, so an entry you took out (a rank, a hub item) doesn't come back. The first time, whole top-level settings that your files are missing are added (for example `coming-soon` in `cosmetics.yml`).
- The console says what was added: `[Settings] worlds.yml: added 1 new setting(s) ...`.

### Changed
- Trails are back on. Hats and pets stay "Coming soon..". In `cosmetics.yml`: `coming-soon: [hats, pets]`. The wardrobe stays closed while hats and pets are both off.

## 3.29.0 (2026-12-21)

### Added
- Shared settings: one edit, every server. On a network, the settings files are kept the same on all servers. Edit a file on any server and run `/phuwmc reload` there: the other servers get it within seconds and reload it. Switch it on in `config.yml` on every server: `network:` → `shared-settings:` → `enabled: true`.
- Shared: every `.yml` in the PHUWMC folder and in `games/`. Per server (never shared): `config.yml`, and the files listed under `per-server` (`spawn.yml`, `worlds.yml`, `weather-time.yml`, `inventories.yml`, `portals.yml`, `holograms.yml`, `boards.yml`, `particle-areas.yml`), plus arenas, holograms and all player data.
- A file with a YAML mistake, or whose module did not load, is not sent: every server keeps the last working version, and you are told why.
- Whatever a server had before a file is replaced is kept in `backups/settings/`. If two servers edited the same file, the one that was reloaded is used and the other edit is kept there.
- `/phuwmc shared`: which files are the same everywhere, which wait for a reload, and which stay on this server.
- The first time, the lobby's files are the starting point for every server.

## 3.28.0 (2026-12-21)

### Changed
- Trails, hats and pets are off for now. On `/cosmetics` they show as "Coming soon..", can't be opened, bought or won, and none are worn or shown in game. Win effects, kill effects, cages, arrow trails and chat colours work as before. What players already own is kept.
- `/wardrobe` says "Coming soon.." while trails, hats and pets are all off.
- The built-in hat designs are gone: custom models will replace them later.
- New in `cosmetics.yml`: `coming-soon: [trails, hats, pets]` lists the kinds that are off. A file without the line gets this list; `coming-soon: []` switches everything back on.

## 3.27.2 (2026-12-21)

### Fixed
- Network: `/kick` now works on a player who is on the other server. Before, only `/ban`, `/mute`, `/freeze` and `/warn` reached across.
- Network: a warning given to a player on the other server is no longer shown to them a second time when they next join.

## 3.27.1 (2026-12-21)

### Changed
- Network: the player count in the server list is everyone on the network (lobby + game server), not only the server that answers the ping.
- `/phuwmc info` run by a player also shows who the server thinks they are: their UUID, their rank on this server, and their rank and coins in the database. On a network, both servers must show the same.

### Fixed
- Network: a server that started before the lobby had moved its data into the database kept showing players with no rank, and asked them to accept the rules again, until it was restarted. Each login now reads that player's rank, rules tick, ban, mute and freeze from the shared database.

## 3.27.0 (2026-12-21)

### Added
- A network of servers behind Velocity: a lobby and a game server sharing one MySQL/MariaDB database. In `config.yml`, `storage:` (`type: mysql`, host, port, database, user, password) and `network:` (`enabled`, `this-server`, `lobby`, `games`). Without them, nothing changes: one server on SQLite.
- Shared across the network: ranks and tags (moved from `data/players.yml` into the database), coins, levels, cosmetics, stats and leaderboards, bans, mutes and the rest of moderation.
- The first time the lobby starts with an empty MySQL database, it brings its `data/phuwmc.db` and `data/players.yml` across. Both files are kept as a backup.
- Joining Nano Games on the lobby (the NPC, the menus, `/game`) sends players to the game server and straight into the session. If the game server is down, players are told and stay.
- After a session, players go back to the lobby (`network.return-after-session`); `/game` (or Play again in chat) keeps them for the next session.
- `/hub` and `/lobby`: back to the lobby server (or to spawn on the lobby).
- A rank change, ban, mute, freeze or kick on one server reaches the other within about a second.
- Shared chat: chat outside games reaches every server, with the server's name in front (`network.shared-chat`, `network.chat-tag`, `network.names`).
- Placeholders: `%network_online%` (everyone on the network), `%network_server%`, `%network_in_games%`, `%network_in_games_list%`, `%network_<server>_online%`.
- On the lobby, the Nano Games placeholders (`%minigame_party_status%`, `_waiting`, `_players`...) show the session on the game server ("Offline" when it's down). New: `%minigame_party_now%`, `_now_round`, `_now_rounds`, `_starts_in`.

### Changed
- "Joined" and "left" messages show once, on the lobby, not each time a player moves between servers.
- `/phuwmc backup` and the daily backups are for SQLite only: with MySQL, use your host's database backups.
- `/phuwmc info` shows the storage in use and, on a network, the other servers.
- Commands that take a player name (`/ban`, `/rank`, `/givecoins`...) find players who have only ever played on the other server.

## 3.26.0 (2026-12-21)

### Added
- `/phuwmc backup`: a safe copy of the player database (coins, levels, cosmetics, stats) in `plugins/PHUWMC/data/backups/`. It's one complete file, safe to take while the server runs. Copying `data/phuwmc.db` by itself can miss the newest changes, which wait in `phuwmc.db-wal`.
- Automatic database backups: a new copy once the newest is a day old, keeping the last 7. Change it in `config.yml` under `backups:` (`every-hours`, `keep`; `every-hours: 0` = only by command).

### Fixed
- Data files are now saved safely: written to a temporary file first, then swapped in, so a crash or full disk mid-save can no longer leave them empty or cut off. This covers `data/boards.yml` (leaderboard boards), the blockcmd blocks, `worlds.yml`, `music.yml`, particle areas, world time and weather, the wardrobe stand, match tops, the skin cache and the config upgrade records. Player ranks, sessions and arenas were already saved this way.
- A staff member who unvanished became visible to players in the wardrobe.
- Hats no longer resend their position every tick while the wearer stands still (less network traffic).
- Menu click timers and coin party counts are forgotten when a player leaves, instead of being kept for every player who ever joined.

## 3.25.0 (2026-12-21)

### Added
- Hats: 15 hats made from Minecraft blocks and items (Top Hat, Party Hat, Chef Hat, Cowboy Hat, Miner Helmet, Santa Hat, Pumpkin Head, Wizard Hat, Pirate Hat, Viking Helmet, Flower Crown, Bee Antennae, Frog Hat, Halo, Crown), no resource pack. In `/cosmetics` (new Hats button) or `/cosmetics hats`. Left-click buys or wears one, right-click tries it on for 10 seconds. Their shapes, prices and icons are in `cosmetics.yml` under `hats:`.
- Pets: 15 pets that follow you (Woolly the lamb, Chick, Bunny, Cat, Fox, Pup, Turtle, Frog, Panda, Axolotl, Bee, Parrot, Allay, Camel, Goat). In `/cosmetics` (new Pets button) or `/cosmetics pets`. They can't be hurt, pushed, sheared, fed, ridden or leashed, and are never saved with the world. `cosmetics.yml` `pets:` (each has a `mob` and `baby`).
- `cosmetics.yml` `wear-options`: hats and pets are put away inside minigames (they would give away a Hider or the Murderer), how close a pet stays and when it is brought over, and `see-own-hat` (off: your own hat doesn't block the top of your screen; everyone else still sees it).
- The Wardrobe, `/wardrobe`: you stand still and a copy of yourself, with your skin, turns slowly in front of you wearing the hat you pick, with your pet beside it. Everyone else is hidden from you and you from them, for you only. The hotbar opens Hats, Pets, Trails, Arrow Trails, Win effects, Kill effects, Cages and Chat Colours; SHIFT (or the door) leaves. Your items are saved first and come back even after a crash. Options in `cosmetics.yml` `wardrobe:` (distance, spin speed, the action bar text, commands allowed inside).
- `/wardrobe setstand` (staff): stand where players should stand, facing where their copy should be. `/wardrobe removestand` turns it off. Saved in `data/wardrobe.yml`.
- `/wardrobe give <player> <kind> <name>` and `/wardrobe take ...` (staff): give or take any cosmetic, e.g. `/wardrobe give Steve hat crown`. Works with `blockcmd` and other plugins' rewards.
- Permissions: `phuwmc.wardrobe` (everyone) and `phuwmc.wardrobe.admin` (part of `phuwmc.admin`).

### Changed
- The claw can now give hats and pets too (it gives any cosmetic with a price).
- Joining a game from the wardrobe takes you out of it first, with your own items.

## 3.24.0 (2026-12-20)

### Changed
- Built for and tested on Paper 26.4.1 (the newest Paper; players on older Minecraft versions join through ViaVersion/ViaBackwards). It still starts on Paper 26.3 too, so it works on your old server while you move.

### Added
- `/phuwmc economy`: every way coins are earned and spent on your server, with your numbers and the file each one is in (minigame rewards, game bonuses, Nano Games and betting, casino, coin parties, challenges, AFK Pool, playtime, level rewards, first join, rank boosts, cosmetics prices, kits...). Also saved as `plugins/PHUWMC/economy-overview.txt`.

### Changed
- The 18 game files (`sumo.yml`, `murder.yml`, `turfwars.yml`...) are in their own folder, `plugins/PHUWMC/games/`. Yours are moved there on the first start with all your changes. A game file you put in `plugins/PHUWMC/` later (an old copy, or one from the Studio) is moved into `games/` on the next start or `/minigames reload`; the newer copy wins and the other is kept as `games/<name>.old`.
- Every game file has `max-players` (Pillars of Fortune, Sumo, Turf Wars, Build Battle and Capture the Wool read it now too; 16 as before).
- Every game has its own statistics and leaderboard pages now. Clicking one of the 13 newer games in the Statistics menu did nothing; games without their own pages in `menus.yml` get Sumo's, with their own name, icon and numbers. Pages you made yourself are used as they are.
- Time of day and weather: a world's time or weather set in `/worlds` is kept, over `weather-time.yml`'s general time and weather (which used to undo it). A world's own time in `weather-time.yml` `world-times` still wins, and `/worlds` says so on its Time button.
- `/worlds` plot worlds: plot size, road width and height are typed in (no upper limit), and the floor, fill, wall, claimed wall and road blocks are typed too, e.g. `yellow_wool`. PlotSquared mixes like `50%stone,50%andesite` work. A name that isn't a Minecraft block is refused with a message.

## 3.23.0 (2026-12-20)

### Added
- `/worlds` (staff only: `phuwmc.worlds.admin`, so operators and the Manager rank): a menu of the server's worlds. Click one to go there.
- **+ New world**: normal, flat, void, nether, end or a plot world, with name, seed, structures, game mode, PvP, difficulty, time, weather, mobs and who can enter. Worlds are made with Multiverse-Core.
- Plot worlds (PlotSquared): plot size, road width, height, and the floor, fill, wall, claimed wall and road blocks, chosen in the menu. **Plot rules** sets how many plots each rank may own and whether it may claim and merge.
- Right-click a world in `/worlds` for its settings: rename, icon (the item in your hand), set spawn, mode, PvP, difficulty, time, weather, mobs, show in the list, who can enter, load/unload, and delete (type its name to confirm; `world` and `partygames` can't be deleted).
- Who can enter is checked everywhere: `/mv tp`, `/tp`, portals and the menu. `world` and `partygames` are open to every rank; the operator rank (Manager) enters every world. Worlds `worlds.yml` doesn't list (arena worlds) stay open.
- `worlds.yml` holds it all and can be edited by hand; `/worlds reload` reads it again.

### Changed
- King of the Ladder: lava, fire and magma burn players, so lava pits work (`ladder.yml` `fire-damage`; `false` turns it off). Burning to death puts a player out, like a deadly fall.

## 3.22.0 (2026-12-20)

### Added
- Nano Games can play every arena in one session: with `games.every-arena: true` in `party.yml`, each ready arena is played once, so a game with two arenas (two Sumo maps) is played twice, once on each. With `randomise: true` the order is random, and the same game is kept apart where another can go between. `per-session` still limits how many are played.

## 3.21.0 (2026-12-20)

### Added
- Build Battle: `/minigames setplot <arena> <n>` makes plot n exactly the floor you select with the WorldEdit wand (any width and length, even sizes too). Its builder starts in the exact middle, so plots are never off-centre. `setpoint ... plot` with `plot.size` still works for plots already set.
- Murder Mystery and Hunters vs Runners: creepy sounds. Innocents near the armed Murderer, and Runners near a Hunter, hear a heartbeat that gets louder and faster the closer it is, and now and then a cave sound. Only the player who is close hears it (`creepy-sounds` in `murder.yml` and `hunters.yml`).

### Changed
- Music is off for players until they turn it on (`/music on`, or Music in `/settings`). Players who already chose keep their choice. `music.yml` `players-start-with-music-on: true` brings back music for everyone.
- `/music` (on, off, volume) works for everyone in games and lobbies.
- Someone who joins a Nano Games session (or a game) that has already started watches the game being played and plays from the next one, so nobody drops into a round half-way. `minigames.yml` `rejoin.late-join-plays-now: true` brings back joining straight in.
- Turf Wars: no fall damage (`turfwars.yml` `fall-damage: true` turns it back on).

### Fixed
- Players who came back to watch a game (Hunters vs Runners, Murder Mystery and other role games) were put on the roof in the middle of the arena. Watchers now appear at the arena's first spawn point.
- The locator bar showed a pink and black square for some players (an old face style left from the resource pack). Every player's locator dot is reset to Minecraft's own when they join.
- Build Battle: plots with an even size were one block bigger on one side (the size was rounded up to an odd number).

## 3.20.0 (2026-12-20)

### Added
- `/takecoins <player> <amount>`: takes coins away from a player (never below 0).
- `/setcoins <player> <amount>`: sets a player's balance exactly (`0` empties it).
- Both are for staff with the `/givecoins` permission (`phuwmc.coins.give`), work for offline players, tell the player if they're online, and are always written to the console and the coin history.

## 3.19.1 (2026-12-20)

### Fixed
- Murder Mystery: every round has an armed Murderer. If the Murderer's sword goes missing after it is handed out (in a test it never showed), it is given back within a second, and the console says so (another plugin changing inventories in the arena would cause it). The console also names each round's Murderer and Detective, for admins.

## 3.19.0 (2026-12-20)

### Added
- Murder Mystery and Hunters vs Runners are played at night: only the players of that game see it (the world and the lobby keep their time). `night-time` in `murder.yml` and `hunters.yml` (18000 = midnight, -1 = off).

### Fixed
- `/bet` was blocked during a Nano Games session ("/bet doesn't work while you are in a game"). It works in games and between them now, with no config change needed.

## 3.18.0 (2026-12-20)

### Changed
- Build Battle: builders can fly around their plot without being sent back. They can go 10 blocks past its edges and above its build height (`buildbattle.yml` `plot.fly-room`; -1 = never sent back, for arenas walled in with barriers). Building is still only inside the plot.

## 3.17.0 (2026-12-20)

### Added
- `/bet` for every player: opens the BET menu, or `/bet <player or side> <amount|all>` bets straight away (tab completes the names and amounts). `/game bet` still works.

## 3.16.1 (2026-12-20)

### Fixed
- A rank `display-name` written with colour codes (`&#FF1C1C&lᴍᴀɴᴀɢᴇʀ`) showed the codes as text in menus (Players online, profiles), `%rank_name%` and moderation messages. Its colours show now.
- Podium figures didn't appear when a region or world rule blocks mob spawning (WorldGuard `mob-spawning deny`, Multiverse spawning, mob limiters): only their names showed. The figures now always spawn, and the console says if another plugin still stops one.
- Podium figures stand on their pedestal instead of floating when the spot was set a little above it.

## 3.16.0 (2026-12-20)

### Added
- Hunters vs Runners: the Hunters can start somewhere of their own. Stand there and run `/minigames setpoint <arena> hunter 1` (add `hunter 2`... for more). The Runners start at the spawn points; an arena without hunter points starts everyone at spawn as before.

## 3.15.0 (2026-12-20)

### Changed
- Tag: you tag with a punch from an empty hand, and bows are gone. Whoever is IT gets one snowball that tags whoever it hits; it passes to the next IT (`tag.yml`: `it-snowball`, and `bow: true` brings bows back).
- Nano Games pays out at 2 session coins to 1 coin (`coins.pay-out-rate: 0.5`, was 0.25), and someone who leaves before playing a game takes nothing.

## 3.14.0 (2026-12-20)

### Changed
- Party Games is now called **Nano Games** everywhere players see it (menus, messages, scoreboards, the Studio). The `/game` command, `party.yml` and the `%minigame_party_...%` placeholders keep their names.
- Nano Games betting, redone (`party.yml` `betting`, now on by default):
  - Everyone starts a session with 100 session coins to bet (`coins.starting`). What they end with is paid into their balance at 4 session coins to 1 coin (`coins.pay-out-rate: 0.25`), so a normal session pays a little and a lucky run of big bets pays a lot.
  - The BET menu pops up by itself when bets open; the chat link is gone. It offers 5, 15, 50 coins and All in (`betting.amounts`), each paying 2x.
  - Solo games: bet on a player. Team games (Turf Wars, Capture the Wool, Sniper): bet on a team colour. Role games: bet on a side (Murderer, Detective or Innocents; Hunters or Runners; Hiders or Seekers). A draw gives side bets back.
  - Run out of coins and you watch the next game as a spectator, then play on with 20 coins (`betting.broke-coins`).
  - Leave a session and you keep the coins you have at that moment, paid into your balance straight away. Come back and you start again with 20 (`betting.rejoin-coins`).
  - Betting with real balance coins (3.13.0) is still there as `betting.coins: balance`; the default is the session's coins.
- The pause between Party Games games is 15 seconds by default, to leave time to bet.

### Fixed
- Coin party gold no longer glows.

## 3.13.0 (2026-12-19)

### Changed
- Party Games betting now uses players' real coins by default. The stake leaves your balance when you bet, a winning bet pays straight back into it, and bets on a game that isn't played (skipped, stopped, or the server restarting) are refunded. Bets are capped at 500 coins (`party.yml` `betting.max-bet`). Set `betting.coins: session` to bet with the session's coins as before.

### Fixed
- Podium figures set inside a block (the pedestal was built on the spot, or the spot was set standing in front of it) were hidden in it. They now stand on top, and the console says which spot to set again with `/minigames setpodium`.
- Coin party: every player can collect the falling gold, whatever their rank. Before, region rules or another plugin that stop some players picking up items (WorldGuard's `item-pickup`, hub protection) also stopped them collecting it.

## 3.12.0 (2026-12-19)

### Added
- Rank earning boosts: `coin-multiplier` and `xp-multiplier` for each rank in `ranks.yml`. Patron is set to 2.5, so Patrons earn 2.5x the coins and XP of a Guest from minigames, challenges, chat rewards, the AFK Pool and playtime. Welcome gifts, level rewards, the casino and `/coins give` stay the same.

## 3.11.0 (2026-12-19)

### Added
- Server list: hovering over the player count now shows who's online, highest rank first and in their rank colours, under a "Nano Games" header, with "...and 3 more" past 12 names. Vanished staff are hidden. Change it under `players.online-list` in `motd.yml`; fixed `players.hover` lines still win if you set them.

## 3.10.0 (2026-12-19)

### Added
- New game, **Snowdown** (game 18, in Party Games after Slime Walls): everyone for themselves on a pad, snowballs only. Every snowball that hits another player is a point, as often as you like on the same player, and pays 2 coins. Fists, falls and everything else do nothing; nobody is ever out (falling off puts you back on the pad). When time is up (2 minutes), the most hits wins the game and its star; level players are split by who got there first.
- Snowballs never run out: the stack is full again straight after every throw.
- `snowdown.yml`: match length, unlimited snowballs (or a number held and given back each second), coins per hit, a cap on paid hits, knockback, and the sidebar (your hits, your place, the leader, time left).
- An arena: `/minigames createarena snowdown <name>`, the two corners, and `/minigames setpoint <name> spawn <n>` for the pad.

## 3.9.0 (2026-12-19)

### Added
- Music is back, with Note Block Studio songs: put `.nbs` files in `plugins/PHUWMC/music/` and run `/music reload`. They play as Minecraft's own note block sounds, so no resource pack is needed. Every instrument, pitch, layer, volume, stereo position and tempo of the song is kept; the original format and every Open Note Block Studio version (1 to 5) are read, and a broken file is named in the console and in `/music list` with what's wrong.
- `music.yml` says what plays where: the lobby (every song in the folder to start with), the minigame waiting lobby, the results podium, every game (`games: default`) or one game (`games: turfwars`), whole worlds and WorldGuard regions. Each place has a song list, played shuffled or in order, moving on by itself when a song ends.
- Everyone in a place hears the same song at the same moment, and someone who walks in hears it from where it is. Each match has its own music, from the start of the match. Music changes as soon as a player moves to another place.
- `/music` for admins opens the music menu: every song with its title, author and length; left-click plays it here for everyone, right-click previews it just for you, shift-click chooses where it plays (saved in `music.yml`). Pause, resume, stop, skip and reload buttons, and what's playing now.
- `/music play|preview|stop|pause|resume|skip|list|info|reload` for admins (`phuwmc.music.admin`), and `/music on|off|volume <0-100>` for everyone.
- `/settings` has a Music switch and a Music volume button (100, 75, 50, 25%), kept for each player. Minecraft's own "Jukebox/Note Blocks" slider changes it too.
- Placeholders `%music_song%`, `%music_author%` and `%music_volume%`.
- Studio: new **Music** tool (`studio/music/`). Drop in .nbs files, listen to them in the browser, tick which songs play in the lobby, waiting lobby, podium, each game, worlds and regions, choose shuffle or in order, and export `music.yml`.

## 3.8.0 (2026-12-19)

### Added
- Move leaderboards without placing them again: `/board move <name>` (to where you stand), `/board nudge <name> <north|south|east|west|up|down|forward|back|left|right> [blocks]`, `/board up <name> [blocks]` and `/board down <name> [blocks]` (0.5 blocks by default), and `/board rotate <name> [degrees]` (45 by default, negative turns the other way).
- Studio: new **Rank Editor** (`studio/rank-editor/`). Open your `ranks.yml`, build each rank's tag from parts that each have their own colour (for example grey `[ ]` around a gold `VIP`; one click adds brackets), pick name and chat colours from swatches (one colour, gradient or rainbow) with a live chat, tab list and nametag preview, and export the file. Only the look changes; permissions and comments stay as they were.

## 3.7.0 (2026-12-19)

### Added
- Spawn effects: Speed II and Jump Boost II for every player within 200 blocks of the main spawn, with no effect particles. They go when a player walks out, changes world, joins a minigame or logs out; potions a player drank are left alone. Set the radius, effects and particles under `spawn-effects:` in `spawn.yml`.
- `world-times:` in `weather-time.yml` gives a world its own fixed time. The world called `world` now always stays at 179900, like `/time set 179900` (the moon phase included).

## 3.6.0 (2026-12-19)

### Added
- Particle areas: make any box of blocks glow with particles, e.g. the inside of a portal. Select it with the WorldEdit wand (or `/particlearea pos1` and `pos2`), then `/particlearea create <name>`.
- `/particlearea set <name> <particle> [#colour] [density]` changes an area's look; `/particlearea list` and `/particlearea delete <name>`. Operators only (`phuwmc.particleareas.admin`).
- `particle-areas.yml`: the default look (gold dust, #FFAA00), how thick and how often, and how close players must be. Areas are saved in the same file and can be edited by hand. Turn it all off with `particleareas: false` in config.yml.

## 3.5.0 (2026-12-18)

### Added
- `main-menu-icons:` in `cosmetics.yml` sets the icons of the main /cosmetics buttons. The default, `equipped`, shows the cosmetic the player has on, same as before.

## 3.4.0 (18 Dec 2026)

### Added
- New minigame: **Slime Walls** (`slimewalls.yml`, game 17, also in Party Games). Slime walls with holes slide across a flat platform; stand in a hole or get pushed off. Each wall is faster, holes get fewer and narrower, and from wall 6 they come from any side. Every 3 walls a random event: speed boost, slowness, jump boost, blindness, a double wall, a crumbling platform edge, knockback snowballs or a wall from behind (each on/off in `slimewalls.yml`). Last one standing wins; walls survived are your score and your best is your record in `/stats`
- Set it up like the other games: `/minigames createarena slimewalls <name>`, the arena corners on the platform's corners, and a `floor` point standing on it (steps in `slimewalls.yml`)

## 3.3.0 (18 Dec 2026)

### Added
- `%mg_now_game%` and `%mg_now_time%` for the sidebar: the game being played on the server right now and its time left ("Time Left: 3:51"), or "Waiting for players..." when nothing is on. Texts in `minigames.yml` → `now-playing`

### Changed
- Game join and leave announcements look like "NG › [Rank] Phuw joined the game. 5/16" (NG in gold) (`messages.yml` → `minigames.joined` and `minigames.left`; `<rank>` is the player's rank name)
- The default sidebar (`hud.yml` → `sidebars.main`) is wider, with the title NANOGAMES, the game now playing in a ┌ │ └ bracket with its time and /join, then Coins and Stars, and the server address in small caps

## 3.2.0 (18 Dec 2026)

### Added
- Interactive leaderboards (`/board`, `boards.yml`): a Party Games top ten in floating text with each player's face, and a Global / Team button under it. Each player clicks for their own view, so nobody changes the board for anyone else. "Leaderboard will update in 18m" counts down to the next refresh, empty places show -/-, and your own place shows underneath. No resource pack needed
- Place one with `/board create <name>` standing where it goes and looking at where players will stand; `/board list`, `/board remove <name>`, `/board refresh`. Needs `phuwmc.board.admin` (ops)

## 3.1.0 (17 Dec 2026)

### Added
- Chat Colours in `/cosmetics` (or `/cosmetics chat-colors`): a shop of the Minecraft chat colours, one dye each (lime for green, light blue for aqua, a redstone block for dark red...). Hover one to see "Purchase access to the AQUA chatcolor for 2 days", the price, and "You need more coins." when you can't afford it. Left-click: 100 coins for 2 days (again adds 2 more days). Right-click: 950 coins to keep it forever. Click a colour you have to wear it, or No colour to go back; when 2 days run out, messages go back to normal. A chat colour wins over the rank's chat colour. Names, dyes and prices in `cosmetics.yml` → `chat-colors` and `chat-color-rental`

## 3.0.0 (17 Dec 2026)

### Changed
- The server is now called Nano Games: the MOTD, tab list, scoreboards, menus, chat prefix, welcome, rules and ban screens say Nano Games (`config.yml` → `server-name`). Commands, permissions, placeholders and the `plugins/PHUWMC` folder keep their names, so nothing of your setup breaks
- The server colours are the Patron yellow (#FFAA00) instead of red: `branding.yml` → `primary` and the `brand` gradient, so every `<primary>` and `<brand>` text follows
- PHUWMC no longer uses a resource pack. Players join straight away with nothing to download, and nobody is kicked for saying no to a pack
- Every glyph is now a plain symbol Minecraft draws itself: the check mark is a green ✔, the coin a gold ⛃, stars a gold ⭐, the info icon ℹ, deaths ☠ and ⚔, drowning ≈, tips ✦, the online count ●
- Join and leave messages start with a green + and a red - instead of the dots
- Rank tags are plain words for you to style: Admin, Mod, Patron, and Build Team / Beta Tester for the extra tags (`ranks.yml` → `prefix` and `tags`)
- Game scoreboards and the sidebar show PHUWMC in text where the logo picture was; the tab list header no longer has a logo line
- Menus are always the normal chest window with a glass frame and Minecraft items (no PHUWMC window art or icon pictures)
- The level-up sound is Minecraft's own level-up sound (`levels.yml` → `level-up.sound`)
- The results podium always shows plain figures in the winners' skins (the posed figures were BetterModel models, which need a pack)
- On start, PHUWMC turns any old glyph names left in your files (`:check:`, `:coin_gold:`, `:star_gold:`, `:admin:`, `%logo_hud%`...) into the plain symbols, so nothing shows as raw text

### Removed
- The resource pack: `/resourcepack` (`/rp`), `resourcepack.yml`, the pack web server on port 8163 and the pack check
- `/glyphs`, `glyphs.yml` and `:name:` shortcodes (a `:name:` is now just text), the `%phuwmc_glyph_...%` placeholders and the `phuwmc.chat.glyphs` permission
- All music (lobby, waiting, game and podium tracks), `/music`, `music.yml` and the Music button in Settings
- Floating logos (`/logo`, `logos.yml`) and the `%logo%` / `%logo_hud%` placeholders
- The teleport fade (`teleport-fade.yml`): it was drawn with the pack
- The Resource pack button in Settings, and the `icon:` / `glyph:` lines in `menus.yml`, `hub-items.yml`, `moderation-gui.yml` and `minigames.yml`
- The Rank Studio, Glyph Library and Interface Gallery pages of the Creator Studio, and the classic pack generator

## 2.25.0 (17 Dec 2026)

### Added
- Coin parties: the winner of a Party Games session unlocks one. They're told straight away (and each time they join until it's used). `/coinparty` (or `/cp`, or a `/blockcmd` block running it) rains gold ingots round them for 15 seconds; anyone who picks one up gets 30 to 50 coins and a ding, and the ingot is gone. Admins: `/coinparty give|remove <player> [amount]` and `/coinparty start`. Settings in `coinparty.yml`; `%phuwmc_coinparties%` shows how many a player has
- Arrow Trails in `/cosmetics`: 28 particle trails behind the arrows you shoot (`cosmetics.yml` → `arrow-trails`). Right-click one in the menu to shoot a test arrow. `/cosmetics arrow-trails` opens the page
- `/star give|remove|set <player> <amount>` changes a player's stars, online or not (`phuwmc.star.admin`)
- `/mg` for `/minigames`, and `/fs` for `/flyspeed`

## 2.24.0 (17 Dec 2026)

### Added
- A new minigame, TryToDeath: a big title gives everyone a way to "die" and a timer; do it in time or you're out (with a lightning strike). Nobody really gets hurt: the game only notices the right kind of damage, block or action, so being hurt by something else never counts. 17 challenges to start: SPIKES, SNOW, ROSE, CACTUS, LAVA, FIRE, SWEET BERRIES, MAGMA, ANVIL, DROWNING, FALL, CAMPFIRE, POWDER SNOW, BEE, BERRY (the poisonous potato), VOID and LIGHTNING. You build them in the arena; each arena only plays the ones it has. Rounds get shorter as they go. Add your own challenges in `trytodeath.yml`; add `trytodeath` to `order` in your `party.yml`

## 2.23.0 (17 Dec 2026)

### Added
- A new minigame, Trivia: after a slot-machine spin a Minecraft question lands, and everyone gets the same five blocks in the middle of their hotbar, the answer always among them. Right-click the floor with the block that answers it; only you see what you placed, so nobody can copy. A wrong block is out at once (with a lightning strike), and so is anyone who doesn't answer in time and the slowest right answer. Answers get quicker as rounds go by. Last one left wins: 100, 70 and 50 coins. 62 questions to start with, and you can add more in `trivia.yml`; add `trivia` to `order` in your `party.yml`

## 2.22.0 (17 Dec 2026)

### Added
- A new minigame, Territory: everyone paints the white concrete floor they walk on in their own colour, with a speed boost. Only white can be painted. Cut a player's territory off from the open floor (any colours plus the walls) and they're locked in and out, and their pocket goes to whoever made most of the ring. The most blocks after 2 minutes wins: 50, 40 and 25 coins. Setup and settings in `territory.yml`; add `territory` to `order` in your `party.yml`
- Top Territories: every block a player holds at the end of a Territory match adds to their total, on the leaderboard `%top_territories_1_name%`, `_value` and `_head` (1 to 10)

## 2.21.0 (17 Dec 2026)

### Changed
- Build Battle is quicker: 2 minutes to build (`buildbattle.yml` → `build-seconds: 120`) and 10 seconds on each plot when rating (`vote-seconds-per-plot: 10`). Your own build still can't be rated by you, and the winning plot is still shown at the end
- Capture the Wool lasts at most 5 minutes (`ctw.yml` → `max-seconds: 300`) and the first capture wins (`captures-to-win: 1`). When time is up, more captures wins, then more kills; with both level, sudden death: the next capture or kill wins, for at most a minute (`time-up-tie: sudden-death` or `draw`, `sudden-death-seconds`)
- `/minigames quickjoin`, `/minigames queue` and `/minigames top` are for admins only (`phuwmc.minigames.admin`) and the console; everyone else is told they don't have permission. Players join with `/join` and see leaderboards in `/menu`

Your files change by themselves where you still had the old values.

## 2.20.0 (16 Dec 2026)

### Added
- A new minigame, Colour Run: everyone starts on a 6 x 6 platform over the void. After GO and a warning it slides one block at a time, speeding up from 1 to 4 blocks a second, and turns a new way every 2 to 4 seconds without warning. Its colour shows its speed (lime, yellow, orange, red). Fall off and you're out; the last one left wins. Settings and arena setup in `colourrun.yml`; it's in Party Games' `order` in a new `party.yml` (add `colourrun` to yours)

## 2.19.0 (16 Dec 2026)

### Added
- Music at the results area (the podium) after a session: `music.yml` → `places` → `podium` → `tracks`. It plays while a player stays near it, until they go back to the hub or join something

## 2.18.0 (16 Dec 2026)

### Added
- Music for each minigame: `music.yml` → `places` → `game` → `games` → the game's name → its tracks (`sumo: [game_sumo]`). A game without its own plays `places` → `game` → `tracks`. In Party Games each game plays its own music in turn

## 2.17.3 (16 Dec 2026)

### Fixed
- The casino's wait between gambles started over after a server restart. It is kept in `data/casino-cooldowns.yml` now, so a 12-hour wait stays 12 hours

## 2.17.2 (16 Dec 2026)

### Fixed
- The AFK Pool is closed to a player in a minigame's waiting lobby, a game or a Party Games session, admins included: `/afkpool` tells them to `/leave` first, AFK players there are no longer sent to the pool by themselves, and standing in the pool while queued earns nothing (`messages.yml` → `afk-pool` → `in-game`)

## 2.17.1 (16 Dec 2026)

### Fixed
- Minecraft's own background music played over the server's music. While a place in `music.yml` has a track, the resource pack now leaves Minecraft's music with nothing to play (`music.yml` → `silence-minecraft-music: true`). Run `/resourcepack reload` (and upload the combined pack again if your host sends the pack)

## 2.17.0 (16 Dec 2026)

### Added
- Your own music: put `.ogg` files in `plugins/PHUWMC/music/`, name them in the new `music.yml` (`places` → `lobby`, `waiting` or `game` → `tracks`) and run `/resourcepack reload`. PHUWMC adds them to the resource pack and plays them to each player by where they are; a place with several tracks plays them in order. Minecraft only plays `.ogg`, so convert mp3 or wav files first
- A Music switch in `/menu` → Settings, for each player. `/music` opens that page

## 2.16.0 (16 Dec 2026)

### Added
- Leaderboards of the last Party Games session, for holograms: `%top_stars_match_1_name%`, `%top_stars_match_1_value%` and `%top_stars_match_1_head%` (1 to 10), and the same with `top_kills_match_` and `top_coins_match_`. They change when a full session ends and are kept over a restart (`data/last-match.yml`)
- All-time leaderboards: `%top_stars_1_...%` (Party Games stars), `%top_kills_1_...%` (kills in every game) and `%top_wins_1_...%` (Party Games sessions won), refreshed every minute
- A player's kills over a whole Party Games session are saved in their statistics (game `party`)
- `/blockcmd title` takes every placeholder (`%casino_cooldown%`, `%coins%`, `%top_stars_match_1_name%`, PlaceholderAPI's...). A title with one is drawn for each player with their own values and refreshed twice a second
- `/cosmetics` plays a sound to the player who opens it: `cosmetics.yml` → `open-sound` (`[]` = none)
- A game can pay its own place coins in a Party Games session: `minigames.yml` → `games` → the game → `rewards` → `party-coins: [first, second, ...]` (later places 0). Without the line, `party.yml`'s `points` are used
- Murder Mystery and Hide and Seek pay for winning: `murder.yml` → `bonus-coins` → `murderer-wins: 60`, `innocents-win: 30` (each Innocent or Detective left); `hide.yml` → `bonus-coins` → `seekers-win: 60`, `hiders-win: 23` (each Hider left)

### Changed
- Locator heads are removed (players' faces on the locator bar): no `locator.yml`, no faces in the resource pack, and players who had one go back to Minecraft's own dot the next time they join. You can delete `plugins/PHUWMC/locator.yml`
- Everything is in `/menu`: `/profile`, `/stats`, `/settings`, `/options`, `/leaderboards`, `/leaderboard` and `/lb` are gone. `/menu profile [player]` and `/menu minigame-stats [player]` still show another player's, and a click on a name in chat opens their profile as before
- `/claw` without enough stars says how many more you need ("You need 2 more ★..."): `messages.yml` → `claw` → `no-stars`, with `<more>`, `<cost>` and `<have>`
- A Party Games session is won by the most stars (coins break a tie), so the podium shows the players with the most stars. To go back to the most coins: `party.yml` → `scoring` → `rank-by: coins`
- The casino's wait is told in hours and days when it is that long ("11h 59m", not "719m 12s"): `%casino_cooldown%`, the menu and the chat message
- Menus and the hub hotbar items show plain Minecraft items: no more glyph or PHUWMC icons as the items' pictures. Chat, holograms, titles and scoreboards keep theirs. To bring them back: `resourcepack.yml` → `menu-icons: true`
- Coins per kill (`minigames.yml`, changed by itself if you still had the old amount): Turf Wars 11, Pillars 15, Sumo 5, Capture the Wool 5, Sniper 17, Hunters vs Runners 25
- Place coins in a Party Games session: Build Battle 50 / 40 / 30, Tag 20, Block Party 25 and Ladder 25 for the winner. Murder Mystery and Hide and Seek pay only their winning coins

### Fixed
- Capture the Wool: with two or three monument slots set in the same block, the second capture had nowhere to go. `/minigames validate` now says which slot to set again in another block, the arena won't start until it is fixed, and a match never asks for more captures than there are separate slots
- Launch pads and slime pads worked once and then never again in a world whose time stands still (daylight cycle off, as in a lobby): the cooldown was counted in that world's time. It is counted in server ticks now

## 2.15.0 (16 Dec 2026)

### Changed
- The claw costs 3 stars a grab (was 1), so cosmetics aren't won too quickly: `casino.yml` → `claw` → `cost`. `/claw` says how many are needed and how many you have

## 2.14.0 (16 Dec 2026)

### Changed
- One results area, set without naming a game: `/minigames setresults`, `/minigames setpodium <1|2|3>`, `/minigames previewpodium` and `/minigames delresults` are the Party Games podium, where a session ends. Tab no longer lists every game. A results area already set stays as it is; a single game's own (only used by `/game test`) can still be set by adding the game's name

## 2.13.0 (16 Dec 2026)

### Added
- `/cosmetics` works in waiting lobbies (not during a match): `lobby-commands:` in `minigames.yml` lists the commands that work while waiting. Trails switch off while a match is played and come back afterwards, as before

### Changed
- `/minigames setwaiting` on its own sets the Party Games waiting lobby; Tab and the usage only offer Party Games now, not every game. A game tried on its own with `/game test` waits in the Party Games lobby unless it has its own (which can still be set by name)
- `/casino` and `/claw` (and `/claw prizes`) need the rules accepted first, like `/pay`: until then they only say to read `/rules`. This also holds when they're opened from an NPC, a hologram, a menu or a `/blockcmd` block. `verification.yml` → `blocked-commands` now lists `casino` and `claw` (take them out to allow them before the rules)

## 2.12.0 (16 Dec 2026)

### Changed
- Removed the 23 built-in PHUWMC icons nothing on the server uses (checked against the server's own configs, holograms and /blockcmd titles): armor, birthday, chest, christmas, coin_silver, daily, diamond, easter, emerald, farming, fishing, halloween, heart, mining, party, player_settings, pride, sale, shield, shop, staff, valentine, warp. 66 remain. If a config names one of them, it shows the item's normal look (or its glyphs.yml symbol) instead

## 2.11.0 (15 Dec 2026)

### Added
- `/blockcmd sparkles <style>`: each block can have its own particles: sparkles (the original), flame, soul, gold, rainbow, dragon, ender, hearts, notes, enchant, emerald, bubbles, smoke, witch, totem, snow, cherry, lava, rain, crit, magic, electric, firework, or `off`. Tab shows them all. Blocks set with `sparkles on` before keep the original look

## 2.10.0 (15 Dec 2026)

### Added
- `/blockcmd`: any block can run a command when clicked, like a crate. Look at a block and use `/blockcmd set casino` (right-click), `/blockcmd left claw prizes` (left-click, like a crate's preview), `/blockcmd title <line | line>` (a floating title, in small caps), `/blockcmd sparkles on`, `info`, `remove` and `list`. Commands run as the player, or from the console with `console:` in front (`{player}` is their name). The block can't be broken, blown up, burnt or pushed, and a chest or shulker box doesn't open. Saved in `data/block-commands.yml`. Permission `phuwmc.blockcmd` (ops)
- `/claw prizes`: every prize the claw can give, which ones you can still win and which you already have

### Changed
- Every game now takes up to 16 players: Pillars of Fortune (was 8), Sumo (was 10) and Capture the Wool (was 20). An arena still holds only as many as it has spots (pillars, spawns, plots)

## 2.9.0 (15 Dec 2026)

### Added
- `participant-words:` in `minigames.yml`: the words `%minigame_party_waiting_word%` and `%minigame_party_players_word%` show (`one` for 1, `many` for any other number), set in small caps by default: ᴘᴀʀᴛɪᴄɪᴘᴀɴᴛ / ᴘᴀʀᴛɪᴄɪᴘᴀɴᴛꜱ

## 2.8.0 (15 Dec 2026)

### Added
- Particle trails: 30 trails that follow you while you walk, on a new Trails page in `/cosmetics` (28 a page). Common (300 coins): Flame, Hearts, Music notes, Snowfall, Emerald, Sparks, Clouds, Bubbles. Rare (800): Soul fire, Cherry blossom, Enchant runes, Magic crit, Ender, Campfire smoke, Rain drops, Spore blossom, Golden steps. Epic (1,500): Rainbow, Stardust, Electric, Lava drips, Sculk souls, Witch's brew, Fire helix, Angel halo. Legendary (2,500): Totem, Dragon breath, Galaxy, Fireworks, Midas. Bought once and kept; also winnable on `/claw`
- Right-click a trail to try it on for 10 seconds before buying
- "Other players' trails: shown / hidden" on the Trails page, for players who'd rather not see them
- `trails:` and `trail-options:` in `cosmetics.yml`: names, icons, prices; whether trails show inside games (`in-games`, off), how far others see them (`range`, 48) and how often they're drawn (`every-ticks`, 2)

### Changed
- The Cosmetics menu's "Coming later" button is now Trails
- Trails show only while moving, and never for vanished, AFK or spectating players; by default not inside a match, so a trail never gives a Hider or the Murderer away

## 2.7.0 (15 Dec 2026)

### Added
- Join a game while it's being played: a new player gets a free spawn, pillar or plot (Sumo, Pillars of Fortune, Build Battle while themes are chosen or builds go up) or goes on the team with fewer players (Turf Wars, Capture the Wool). Nobody else is moved. When there's no room, or in a round or role game, they watch it and play the next. Party Games: a new player joins the session being played (starting coins, no places in the games already played)
- Leave and come back: a player who leaves a match alive (`/leave`, or disconnecting) keeps their place, and comes back to the same spot with the same items, health, effects, team and kills: with `/join`, or simply by reconnecting
- `/minigames player <name>` (staff): which match a player is in and how they stand in it (playing, away, out, watching), with their team, kills and where they left
- `rejoin:` in `minigames.yml`: on/off, how long a player may be away (`keep-seconds`, 120), how recent a hit makes leaving count as running from a fight (`combat-seconds`, 12), and `late-join`

### Changed
- Leaving never saves a life: a player hit in the last 12 seconds who leaves is out for good and the attacker gets the kill; a player who was already out comes back to watch; a match that is over can't be come back to. Round and role games (Block Party, Tag, Murder Mystery, Hide and Seek, Hunters, Sniper Rifles, King of the Ladder) keep their old rule: leaving puts you out, and you come back to watch
- Rewards count only the time a player actually played (not before they joined late, nor while they were away)
- Build Battle: a player whose build wasn't rated (back after the tour began) places below everyone rated

### Fixed
- The stars line now also reaches a sidebar you've edited in `hud.yml`: it goes right under your coins line, once

## 2.6.0 (15 Dec 2026)

### Added
- A built-in gold star icon (`star_gold`), used by the Stars button when the server pack has no `star_gold` glyph.
- `/claw`: spend a star to grab a random cosmetic you don't have yet. Only players with a star can open it; cosmetics roll past under the claw, slow down and stop on the prize. Wins are announced ("Steve just won ... on the claw!"). Settings under `claw:` in `casino.yml`; admins can give stars with `/claw give <player> <stars>`
- Stars on the sidebar, under the coins (`:star_gold:`), and on the profile's Statistics page in place of "Fish caught"
- `%casino_cooldown%` (and `%casino_cooldown_seconds%`): each player's own wait before their next gamble, for holograms (tick "Each player sees their own copy" in the Hologram Animator)
- Casino effects: the loom pattern sound when the casino opens; a win lifts the player for 3 seconds, glowing in rainbow colours, with celebration shooting into the sky for everyone to see; a loss plays a sad sound everyone nearby hears
- Menu icons can be the resource pack's own glyphs: `icon: coin_gold` shows `:coin_gold:` as your pack draws it, `icon: star_gold` shows `:star_gold:`
- A bow icon
- `%minigame_party_waiting_word%` and `%minigame_party_players_word%`: "participant" when the number of players waiting (or playing) is 1, "participants" otherwise, e.g. `%minigame_party_waiting% %minigame_party_waiting_word%` = "1 participant" / "3 participants"

### Changed
- The casino allows one gamble every 5 minutes per player (`cooldown-seconds: 300`); servers still on the old 1 second get 300
- Every coin button in the menus shows `:coin_gold:` (your pack's coin)
- `/stats` (Minigame stats) and the profile's Minigame stats button use the bow icon

## 2.5.1 (15 Dec 2026)

### Fixed
- Holograms from the Hologram Animator: text everyone sees now uses the server's pack glyphs (coloured icons, coins, stars), as in the Animator and in normal holograms. It showed the plain fallback symbols instead, and pack-only glyphs went missing

## 2.5.0 (15 Dec 2026)

### Added
- Casino (`/casino`, also `/slots`, for everyone): a double-or-nothing slot machine played with coins. Bets of 100, 500 and 1,000 coins; three reels of glinting gold symbols spin, slow down and stop one by one. Three of the same wins double the bet, anything else loses it. Settings in the new `casino.yml` (bets, win chance 45%, symbols, timings, sounds)
- The result is decided by the server and paid before the reels move, so closing the menu or leaving mid-spin changes nothing. One spin at a time; a bet you can't afford is refused before anything is taken
- Wins are announced to the whole server with the total won (`casino.announce` in `messages.yml`); losses are not
- Six new gold icons: stack of coins, stacks of coins, pile of coins, bag of coins, gold bars and jackpot

## 2.4.0 (15 Dec 2026)

### Added
- Posed podium figures: with BetterModel installed, the 1st, 2nd and 3rd place figures wear the players' skins and hold a pose: standing, arms crossed, hands on hips, waving, thinking, pointing, salute, sword salute, sword on shoulder, cheering, dab, flexing or bowing. Without BetterModel they stay plain figures
- Each place picks at random from its own list (`results.poses` in `minigames.yml`; `none` = a plain figure), and no two figures on a podium ever hold the same pose
- `/minigames previewpodium <game>` (admins): three figures in your skin stand on that game's pedestals, as after a match, to try the poses

### Changed
- The animated lobby NPCs are removed: no idle animations, no greetings, no `/npcanim` and no `npc-animations.yml` (that file can be deleted). FancyNpcs NPCs show as FancyNpcs draws them. A `phuwmc_animation` action left on an NPC does nothing and can be removed with `/npc action`
- PHUWMC's model in `plugins/BetterModel/players/` is now `phuwmc_podium.bbmodel`; the old `phuwmc_npc.bbmodel` is deleted by itself

## 2.3.0 (15 Dec 2026)

### Added
- `/phuwmc resetdata`: wipes what players have earned, for every player, for a fresh start. `all` = coins (balances back to 0), levels and XP (back to level 1, level rewards can be earned again), cosmetics bought, Turf Wars kits bought, and minigame/Party Games statistics (wins, kills, stars, leaderboards). `playtime` and `afk` (AFK Pool scores) can be named too. Ranks, punishments, homes, teams, votes and verification are never touched
- How it works: `/phuwmc resetdata all` shows what would go and how many players have some; the same command with `confirm` within a minute sets it up. It is done at the next server start (before anything loads the data), after a copy of the database is saved to `data/backups/`. `/phuwmc resetdata cancel` calls it off until then
- Only ops have it (`phuwmc.resetdata`; not part of `phuwmc.admin`)

### Fixed
- Murder Mystery: on a busy server the Murderer could miss out on the sword (it was given only if the server checked at exactly the right second); Hunters vs Runners had the same problem with letting the Hunter go and with the Runners' glow
- The seven new games: players can no longer drop items or open chests during a match (the Detective could throw the bow away for good, Block Party's block and the Hiders' blocks could be dropped)

## 2.2.0 (15 Dec 2026)

Seven new games for Party Games, all for 2 to 16 players. Each needs an arena before a session plays it: its file says how to make one, and `/game status` shows which games are ready.

### Changed
- Party Games scoring: coins are the score. Each game pays coins for the place you finish (10/7/5/3/2/1, then 1), plus its own bonuses; the most coins after the last game wins, and those coins are paid into the player's balance
- Stars: winning a game outright gives 1 star (team games and games that end level give none). Stars are kept for good, shown on the results, and break a tie on coins (`%phuwmc_minigame_party_stars%`). Buying stars, star costs and the bonus stars are gone
- Betting is off by default (`betting.enabled` in party.yml switches it back on); sessions start with 0 coins (`coins.starting`), and the pause between games is 8 seconds again
- Every game, old and new, can be tried on its own by an admin with `/game test <game>`
- Leaving Party Games is `/leave` (`/game leave` is gone), and the scores so far are `/scores` (was `/game scores`)
- Turf Wars: players have 5 lives (was 3) (`lives` in turfwars.yml); a turfwars.yml still on 3 is moved to 5 once

### Added
- Murder Mystery (`murder.yml`): one secret Murderer with a sword that kills in one hit, one Detective whose arrow kills the Murderer in one hit, everyone else Innocent. Gold appears around the map; 10 gold buys a wooden sword that knocks hard. If the Detective dies their bow drops for an Innocent to pick up, and whoever has the bow and shoots an Innocent dies instead (`detective.shooting-an-innocent-kills-you`). Roles and name tags are hidden. Arena: `spawn` points and `gold` points
- Hide and Seek (`hide.yml`): Hiders are disguised as blocks (picked from the hotbar) and get 30 seconds to hide; standing still turns them into a solid block snapped into place. A Seeker's first hit gives a Hider away; caught Hiders become Seekers. Hiders win if anyone is hidden when the time is up. Arena: `spawn` points for Hiders and `seeker` points
- Hunters vs Runners (`hunters.yml`): everyone starts in the middle of a maze; the Runners get a 10-second head start to find 3 gold blocks. Gold places are marked with yellow concrete in the maze: each match puts gold on top of 3 of them and stone on top of the rest, and a gold block that is found turns to stone (`gold-places`) while the fast, armoured Hunter tries to catch them all. Every 30 seconds the Runners glow. Name tags are hidden
- King of the Ladder (`ladder.yml`): climb the ladder with 3 snowballs to knock the others off; the first to ring the bell at the top wins. Falls hurt. Arena: `spawn` points on the pad and a `bell` point by the bell
- Sniper Rifles (`sniper.yml`): Red against Blue, one arrow kills (the same one-hit arrow as Turf Wars), best of three rounds, with a speed boost in the deciding round. Arena: `red` and `blue` points
- Block Party (`blockparty.yml`): a floor of coloured blocks. Each round one block is put in the middle of everyone's hotbar; stand on it before the rest of the floor disappears. Rounds get faster and players can push each other. Arena: `/minigames createarena blockparty <name>`, its two corners, and `floor` 1 and 2 at opposite corners of the floor (the game paints the floor itself)
- Tag (`tag.yml`): one player is IT, glows and runs faster. They have 30 seconds to tag someone with a punch or an arrow, or they are out and someone else is IT. Last player left wins. Arena: `/minigames createarena tag <name>`, its two corners, one or more `spawn` points

### Fixed
- Hunters vs Runners: with two or more Hunters (big games), catching the last Runner now ends the game at once instead of waiting for the time to run out
- Hunters vs Runners: the Hunter can't catch a Runner during the head start (they start side by side in the middle)
- Hide and Seek: Hiders hold an empty hand, so the block they hold no longer floats in the air next to their invisible body or sticks out of their solid block

## 2.1.0 (15 Dec 2026)

### Added
- Party Games: `games.per-session` in party.yml sets how many games a session plays (0 = all of them)
- `/game restart-game` plays the game being played again from its start (no coins for the first try, bets given back)

### Fixed
- The BET menu now opens in the pause between two games. In 2.0.0 it only opened before the first game; in an arena the game closed it straight away

### Changed
- Party Games: every place after the sixth now pays 1 coin (was 0); a party.yml that still had 0 is moved to 1 once
- The minigames are only played in Party Games now: joining one game on its own is gone for everyone, admins included. `/join` (with or without a game's name), the NPCs and every menu button put the player in the Party Games queue
- The games menu and each game's page say so: their buttons read "Play in Party Games" and join the queue; a game's page still has its leaderboards and your statistics
- `single-games-for-players` is gone from `party.yml`; the line in an older file is ignored and can be deleted
- `/game test <game>` stays, for admins only: it tries one game's arena on its own after building it

## 2.0.0 (14 Dec 2026)

Party Games: the five minigames are now played as one session, back to back, instead of one game at a time.

### Added
- Party Games: one queue and one lobby. `/game` joins it, and a session then plays Turf Wars, Build Battle, Sumo, Capture the Wool and Pillars of Fortune one after another (`party.yml`)
- Players go straight from one game into the next: the winner is shown, then "Next game: ...", with no trip to the hub in between (`between-games.seconds`, 12 by default). The arena they left is put back in the background, and a game never starts in an arena that is in use or still being put back
- Session coins: everyone starts with 10, and each game pays 10/7/5/3/2/1 coins for first to sixth place (`scoring.points`), plus that game's own bonuses (coins for kills, Capture the Wool's bonuses). Tied players share the place. The coins a player ends the session with are paid into their balance, once
- Betting: before each game a BET menu opens with every player's head. Click the player you think will win, choose how much to stake; a right bet comes back doubled (1.5x in a team game), a wrong one is lost (`betting` in party.yml; `/game bet` opens the menu)
- Stars: coins buy stars with `/game star`, each one costing more than the last (10, 15, 20...). The most stars win the session, coins break a tie, and bonus stars go to the player with the most games won, the most bets won and one lucky player (`stars` in party.yml; switch stars off and the most coins win)
- One final leaderboard, one podium and one payout after the last game, with rewards for 1st, 2nd, 3rd and taking part (`rewards` in party.yml). Set the lobby and podium with `/minigames setwaiting party`, `/minigames setresults party` and `/minigames setpodium party 1|2|3`
- A player who leaves or disconnects keeps their coins and stars; coming back (or `/game`) puts them in the session again, watching until the next game starts. Being knocked out of one game never takes a player out of the session
- The sidebar during a session shows the game number, your stars, coins and position above the game's own lines; the Party Games lobby has its own sidebar
- Admin commands: `/game start`, `stop`, `skip`, `restart`, `status`, `enable <game>`, `disable <game>`, `test <game>` (one game on its own) and `reset`. `/game scores` is for everyone
- The order of the games, a shuffled order each session, the players needed, every amount and every timing are in `party.yml`
- A "Play Party Games" button at the top of the games menu, and `%phuwmc_minigame_party_players%`, `_waiting` and `_status` for NPC holograms
- Creator Studio: a Party Games page that edits `party.yml` (game order, players, coins, betting, stars, rewards) and exports it
- Party Games has its own statistics (sessions played and won, most stars): `/minigames top wins party`

### Changed
- `/join <game>`, the NPCs and the menu buttons that joined one game now put players in the Party Games queue. Admins still join a single game to test it; `single-games-for-players: true` in party.yml gives players the old way back
- During a session the games don't pay their own coins and XP or show their own podium: there is one payout and one podium at the end. Every game still counts in the players' statistics and leaderboards (`rewards.per-game: true` pays per game as well)

## 1.7.0 (14 Dec 2026)

### Added
- Capture the Wool: furnaces, chests, crafting tables and every other block with an inventory can be used in a match (`containers` in ctw.yml), and items can be dropped (`drop-items`); the carried wool can't be stored or dropped
- Capture the Wool: containers that are part of the map are emptied when a match starts and ends
- Capture the Wool: TNT and other explosions break blocks (`explosions` in ctw.yml), but never the spawns, the wool and its pad, or the monuments
- Capture the Wool: players also start with 64 oak planks to build with (`kit.items` in ctw.yml)
- Capture the Wool: every player has a speed boost for the whole match (`speed-boost` in ctw.yml, Speed I by default)

## 1.6.0 (14 Dec 2026)

### Added
- Capture the Wool: players also start with a flint and steel (`kit.items` in ctw.yml)
- Capture the Wool: fire can be lit, spreads and burns wood in a match (`fire` in ctw.yml); the spawns, the wool and its pad, and the monuments never burn

## 1.5.0 (14 Dec 2026)

### Added
- Capture the Wool: crafting tables work in a match (`crafting-tables` in ctw.yml), so wood dug from the map can be made into tools
- Capture the Wool: the floor under each wool (`wool.pad-protection-radius`, a 5x5 pad by default) and the blocks of a monument (`monument-protection-radius`) can't be broken

### Changed
- Capture the Wool: the kit is now a wooden axe and 64 steak, plus the team's leather armour (`kit.items` in ctw.yml); a ctw.yml still on the old kit is moved to it once

## 1.4.0 (14 Dec 2026)

### Added
- A whoosh sound on arriving back in the hub after a minigame (`sounds.return` in minigames.yml) and when `/spawn` takes you to spawn (`teleport.sound` in spawn.yml)
- Countdown sounds in every minigame at 30, 10, 5, 4, 3, 2 and 1 seconds: the waiting lobby's countdown and each game's own start countdown (`sounds.countdown` and `sounds.countdown-at` in minigames.yml)

### Changed
- Build Battle: the theme vote papers and the rating items sit in the middle of the hotbar

## 1.3.1 (14 Dec 2026)

### Fixed
- A launch plate placed on a slime block launches forward again (the slime block under it launched straight up instead)
- A launchpads.yml from before 1.3.0 now gets the `slime:` settings added at the end, so they are there to edit

### Changed
- How long a rank tag stops riding its player after a command or menu click is now a setting: `let-go-ticks` in nametags.yml (60 = 3 seconds, 0 = never)

## 1.3.0 (14 Dec 2026)

### Added
- Teleport fade: the screen goes black and fades back in when a player is teleported; `/spawn` fades to black first (`teleport-fade.yml`, needs the resource pack)
- Hub hotbar items: Vote (slot 3), Join a game (slot 5) and Cosmetics (slot 7), with PHUWMC icons; click with one in hand to use it (`hub-items.yml`)
- The "a game is live" message on joining has a clickable **[Join Here]**
- Slime blocks launch players straight up (about 12 blocks by default) and show green particles; height, particles and the block are set under `slime` in `launchpads.yml`
- Multiverse-Core support: `/minigames world create` also registers the world with Multiverse (so `/mv tp` and `/mv list` know it), arena worlds from before Multiverse are registered at the next start, and PHUWMC starts after Multiverse so its worlds are loaded first
- `PHUWMC:void` can be used as a world generator name (Multiverse `-g PHUWMC:void`, bukkit.yml)
- Multiverse and PlotSquared permissions are Admin only: every `multiverse.` and `plots.` permission is given to Admins and denied to everyone below (`restricted-permissions` in ranks.yml)

### Fixed
- `/mv tp` (and other plugins' teleports to another world) no longer fail for players with a rank tag above their head: the tag lets go for a moment when a command is run or a menu is clicked

- Minigames switch PvP on in an arena's world when a match starts, if it was off (with PvP off, arrows fly through players)
- A loud warning (console, and to operators on joining) when an old PHUWMC jar is still in `plugins/` next to the new one
- `/minigames debug` (admins): writes every hit on or by a player in a match to the console and to you, to find out why a hit didn't do what the game says
- With Multiverse installed, its game mode and flight enforcement is switched off once, so `/fly`, `/gmc` and minigames keep what they set (`/mv config enforce-gamemode true` switches it back on)
- The console says when another plugin cancels a hit between two players of a match (for example a WorldGuard region with pvp deny)

### Changed
- With Multiverse installed, players keep the game mode a minigame gives them in arena worlds (Multiverse would reset it)

## 1.2.0 (14 Dec 2026)

### Added
- `/leaderboards` (also `/lb`) opens the leaderboards menu
- Leaderboards: longest bow shot in any minigame (server wide) and most wool captured in Capture the Wool
- `/setspawnfirsttime`: where brand-new players arrive on their first join, once (the intro area)
- `/op <player>` gives the Admin rank, and `/deop` takes it away again (`op-rank` in ranks.yml)
- Every version now gets its own GitHub release with its patch notes and jar

### Changed
- Everyone arrives at spawn every time they join (after logging out, a disconnect or a crash). Admins stay where they logged out, unless they were in a minigame (`teleport.on-every-join` in spawn.yml)
- Shorter game descriptions in the minigames menu (two lines each)

### Fixed
- Turf Wars: an arrow kills in one hit again, also right after another hit, with the faster arrows kept
- Menu descriptions with several lines show as separate lines instead of one long line with boxes

## 1.1.0 (14 Dec 2026)

### Added
- Capture the Wool minigame (`/join ctw`, settings in `ctw.yml`)
- Capture the Wool: the player carrying a wool glows in their team's colour, and stops glowing the moment they capture, die or leave
- Turf Wars: 3 lives per player
- Turf Wars: killstreak XP bonus, bow hit distance, and leaderboards for best killstreak and longest bow hit
- Kill effects in `/cosmetics`, working in every minigame
- Podium for the top 3 players, with name and description labels that can be read from far away
- Rewards for 2nd and 3rd place, plus top-3 and best-score statistics
- `/spectate` to watch live games, and a notice when a game is live
- Build Battle winner plot particles
- Animated lobby NPCs (FancyNpcs + BetterModel, `npc-animations.yml`)
- 3D minigame icons, 3D `/logo` logos and `/logo flip`
- Faster arrows and thrown items in minigames (`arrows.yml`)
- Snowballs and eggs knock players back again, server wide (`arrows.yml` `snowball-hits`)
- `/setweather` and `/settime` (admin only): weather and time stay as set
- `max-arena-blocks` in `minigames.yml`, up to 40,000,000
- `/glyphs` shows 10 lines a page for players

### Changed
- Turf Wars: faster captures (3 lines in round 1, one more each round), a 30 second return-to-turf timer, and a team can also win by eliminating the other team
- Turf Wars: 5 more coins a kill, and the kit a player picks is saved
- Parties stay together on balanced teams
- `/join` joins a game, not a specific map (admins and the console can still pick an arena)
- Build Battle allows up to 16 players
- The cosmetic a player has equipped glows in the menu
- Win effects replay in the results area
- Menu buttons are centred in every row
- Sumo logo letters are green

### Fixed
- Animated NPCs now keep the NPC's size (`/npc scale`)
- NPC greetings are no longer choppy on BetterModel 3.8 (`greetings-for` in `npc-animations.yml`)
- Podium descriptions no longer disappear from a distance
- 3D logos: the back now lines up with the sides
- Weather and time no longer stop working in worlds without a clock (the Nether, the End)
- An arena of over 16,000,000 blocks is put back properly after a match
- Removed the sword slash greeting

## 1.0.1

The version before patch notes were kept.

/* The plugin's own games/sabotage.yml, as data. Made from src/main/resources/games/sabotage.yml; SabotageStudioTest fails when they differ. */
window.SABOTAGE_DEFAULTS = {
 "start-countdown-seconds": 8,
 "max-seconds": 600,
 "max-players": 16,
 "saboteurs": {
  "one-up-to-players": 6,
  "two-up-to-players": 10
 },
 "tasks": {
  "shared": true,
  "per-player": 5
 },
 "shiv": {
  "cooldown-seconds": 30,
  "first-after-seconds": 60
 },
 "bodies": {
  "fresh-for-seconds": 15,
  "recent-for-seconds": 40
 },
 "button": {
  "uses-per-player": 1,
  "first-after-seconds": 20,
  "seconds-between-meetings": 20
 },
 "meeting": {
  "intro-seconds": 5,
  "discussion-seconds": 45,
  "voting-seconds": 20,
  "result-seconds": 5,
  "votes-are-shown": false,
  "ejection-shows-the-role": false
 },
 "sabotages": {
  "enabled": true,
  "first-after-seconds": 25,
  "seconds-between": 30,
  "power-failure": {
   "lasts-seconds": 40
  },
  "reactor-meltdown": {
   "seconds-to-fix": 45,
   "hold-seconds": 1
  },
  "door-lockdown": {
   "lasts-seconds": 12,
   "within-blocks": 16,
   "block": "IRON_BARS"
  }
 },
 "lights": {
  "on-in-a-match": true,
  "flicker": true,
  "seconds-between": 12,
  "within-blocks": 20,
  "out-in-a-power-failure": true,
  "redstone-torches-flicker-in-a-power-failure": true
 },
 "vents": {
  "seconds-between-uses": 3
 },
 "result": {
  "names-the-saboteurs": true
 },
 "rooms": {
  "names": [
   "Central Hub",
   "Reactor",
   "Security",
   "Electrical",
   "Laboratory",
   "Oxygen Control",
   "Storage",
   "Medical",
   "Communications",
   "Maintenance"
  ],
  "posts": true,
  "trail-seconds": 4
 },
 "coins": {
  "per-task": 2,
  "per-right-vote": 5,
  "per-elimination": 5
 },
 "sounds": {
  "eliminated": "entity.player.attack.crit",
  "meeting": "block.bell.use",
  "task-done": "entity.experience_orb.pickup",
  "power-failure": "block.beacon.deactivate",
  "power-back": "block.beacon.activate",
  "meltdown-alarm": "block.note_block.bit",
  "reactor-safe": "block.beacon.activate",
  "doors-shut": "block.iron_door.close",
  "doors-open": "block.iron_door.open",
  "vent": "block.iron_trapdoor.close",
  "light-flicker": "block.copper_bulb.turn_off"
 },
 "scoreboard": {
  "title": "<gold><bold><pic:title_sabotage:'SABOTAGE'>",
  "lines": [
   "",
   "<gray><pic:label_time_left_6f7787:'Time left'><right><white>%mg_time_left%",
   "<gray><pic:label_still_in_646b7b:'Still in'><right><white>%mg_alive%",
   "<gray><pic:label_work_done_59606f:'Work done'><right><white>%mg_tasks%",
   "<gray><pic:label_alert_4e5463:'Alert'><right><white>%mg_sabotage%",
   "<gray><pic:label_role_434956:'Role'><right><role:'%mg_role%'>",
   "<gray><pic:label_coins_393e4a:'Coins'><right><white>%coins%"
  ]
 },
 "night-time": -1,
 "locator-bar": false
};

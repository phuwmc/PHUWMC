#!/usr/bin/env python3
"""Writes settings files for a test server that keep everything in chat, as before 3.47 (calm.yml and
friends), so the bots can read what happens from chat. The calm defaults have their own checks.
usage: classic-settings.py <src/main/resources> <plugins/PHUWMC> [calm-only]"""
import re
import sys

res, out = sys.argv[1], sys.argv[2]
only_calm = len(sys.argv) > 3

calm = open(res + "/calm.yml", encoding="utf-8").read()
open(out + "/calm.yml", "w", encoding="utf-8").write(calm.replace("\nenabled: true", "\nenabled: false", 1))
if not only_calm:
    commands = open(res + "/commands.yml", encoding="utf-8").read()
    commands, n = re.subn(r"\n  guests-see:\n(?:    - .*\n)+", "\n  guests-see: []\n", commands, count=1)
    assert n == 1, "guests-see not found in commands.yml"
    open(out + "/commands.yml", "w", encoding="utf-8").write(commands)
    games = open(res + "/minigames.yml", encoding="utf-8").read()
    assert "\n  ghosts: true" in games
    open(out + "/minigames.yml", "w", encoding="utf-8").write(games.replace("\n  ghosts: true", "\n  ghosts: false", 1))
    # Quests pay coins and XP the other tests don't expect; ctw-bot.js switches them on for its own check.
    config = open(res + "/config.yml", encoding="utf-8").read()
    assert "\n  quests: true" in config
    # Levels in each game add lines and tags; vote-bot.js switches them on for its own check.
    assert "\n  mastery: true" in config
    config = config.replace("\n  mastery: true", "\n  mastery: false", 1)
    open(out + "/config.yml", "w", encoding="utf-8").write(config.replace("\n  quests: true", "\n  quests: false", 1))
    first = open(res + "/first-join.yml", encoding="utf-8").read()
    assert "lines-in-chat: false" in first
    open(out + "/first-join.yml", "w", encoding="utf-8").write(first.replace("lines-in-chat: false", "lines-in-chat: true", 1))

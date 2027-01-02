// One page for one game: what is changed most, from the two files it is spread over. The rest is one tap away.
import { useEffect, useMemo, useState } from "react";
import { parseDocument } from "yaml";
import { Row, shipped } from "./configuration";
import { MiniMessage } from "./lib/minimessage";
import { flatten, nameOf, readSettings, type Setting } from "./lib/settings";
import { useSharedFile, type SharedFile } from "./lib/shared-file";
import { PublishButtons, PublishStatus } from "./publishing";
import { Notice, Panel } from "./ui";

const LABELS: Record<string, string> = {
  enabled: "The game is on", "min-players": "Players needed to start", "max-players": "Most players", "start-countdown-seconds": "Countdown before it starts (seconds)", "max-seconds": "Longest a match lasts (seconds)", "max-minutes": "Longest a match lasts (minutes)",
  "rewards.play.coins": "Coins for playing", "rewards.play.xp": "XP for playing", "rewards.win.coins": "Coins for winning", "rewards.win.xp": "XP for winning", "rewards.kill.coins": "Coins for a kill", "rewards.kill.xp": "XP for a kill",
  "rewards.second.coins": "Coins for second place", "rewards.second.xp": "XP for second place", "rewards.third.coins": "Coins for third place", "rewards.third.xp": "XP for third place", "rewards.capture.coins": "Coins for a capture", "rewards.capture.xp": "XP for a capture",
  "scoreboard.title": "Title of the sidebar", "scoreboard.lines": "Lines of the sidebar",
};
/** What makes each game what it is. A setting that an older or newer version does not have is left out by itself. */
const PLAY: Record<string, string[]> = {
  pillars: ["loot.interval-seconds", "cage.material", "start-effect.type", "start-effect.seconds", "loot.banned"],
  sumo: ["knockback.horizontal", "knockback.vertical", "sudden-death.after-seconds", "sudden-death.every-seconds"],
  turfwars: ["lives", "build.first-seconds", "build.later-seconds", "combat-seconds", "lines-per-kill.first-round", "lines-per-kill.more-each-round", "wool.first-round", "wool.later-rounds", "killstreak.kills", "kits.marksman.price", "kits.infiltrator.price", "kits.shredder.price"],
  buildbattle: ["modes.classic.build-seconds", "modes.classic.theme-vote-seconds", "modes.classic.vote-seconds-per-plot", "modes.classic.theme-choices", "plot.size", "plot.height", "themes"],
  ctw: ["captures-to-win", "time-up-tie", "sudden-death-seconds", "wool.return-seconds", "respawn-protection-seconds", "speed-boost", "rewards.perfect-run.coins", "rewards.first-bow-kill.coins"],
  tag: ["tag-seconds", "speed.everyone", "speed.it-extra", "it-glows", "it-snowball", "bow"],
  blockparty: ["find-seconds.first", "find-seconds.shorter-by", "find-seconds.every-rounds", "find-seconds.least", "gap-seconds", "patch-size", "pvp"],
  ladder: ["snowballs", "pvp", "fall-damage", "bell-reach"],
  sniper: ["rounds-to-win", "round-seconds", "seconds-between-rounds", "shot-cooldown-ticks", "final-round-speed"],
  murder: ["murderer.sword-after-seconds", "detective.reload-ticks", "detective.shooting-an-innocent-kills-you", "gold.every-seconds", "gold.for-a-sword", "bonus-coins.kill-the-murderer", "bonus-coins.murderer-wins", "bonus-coins.innocents-win", "creepy-sounds.enabled"],
  hunters: ["mode", "head-start-seconds", "gold-blocks", "small-match.players-below", "small-match.gold-blocks", "stalker.one-per-players", "stalker.speed", "stalker.damage", "stalker.sees-blocks", "reveal.every-seconds", "gold-glow.every-seconds", "moving-walls.enabled", "far-away-sounds.volume", "bonus-coins.per-gold-block"],
  hide: ["hiding-seconds", "seekers.at-start", "seekers.one-more-per-players", "seekers.damage", "disguise.solid-after-seconds", "disguise.blocks", "bonus-coins.per-hider-caught", "bonus-coins.seekers-win", "bonus-coins.hiders-win"],
  colourrun: ["still-seconds", "warning-seconds", "platform-size", "speed.start", "speed.top", "speed.ramp-seconds", "pvp"],
  territory: ["speed-boost", "lock-in.enabled", "pvp"],
  trivia: ["answer-seconds", "fastest-answer-seconds", "gap-seconds", "wrong-answer-is-out", "slowest-is-out", "lightning"],
  trytodeath: ["gap-seconds", "faster-each-round", "shortest-seconds", "lightning-on-out"],
  slimewalls: ["speed.start", "speed.growth", "speed.top", "walls.pause-seconds", "wall.height", "holes.start", "holes.least", "events.every"],
  sabotage: ["tasks.per-player", "saboteurs.one-up-to-players", "saboteurs.two-up-to-players", "shiv.cooldown-seconds", "meeting.discussion-seconds", "meeting.voting-seconds", "meeting.ejection-shows-the-role", "sabotages.enabled", "sabotages.seconds-between", "button.uses-per-player", "coins.per-task"],
  snowdown: ["snowballs.unlimited", "snowballs.most", "snowballs.per-second", "knockback", "coins-per-hit"],
};

function useFile(path: string) {
  const f = useSharedFile(path);
  const [ship, setShip] = useState("");
  useEffect(() => { shipped(path).then(setShip); }, [path]);
  const bad = useMemo(() => parseDocument(f.text).errors.length > 0, [f.text]);
  const settings = useMemo(() => (bad ? [] : flatten(readSettings(f.text, ship))), [f.text, ship, bad]);
  const defaults = useMemo(() => new Map(flatten(ship ? readSettings(ship) : []).map((s) => [JSON.stringify(s.path), s.value])), [ship]);
  return { f, settings, defaults, bad, path };
}
type File = ReturnType<typeof useFile>;

function Settings({ title, from }: { title: string; from: [File, Setting, string][] }) {
  if (from.length === 0) return null;
  return <Panel title={title}>{from.map(([file, s, key], i) => <Row key={file.path + key} name={LABELS[key] ?? key.split(".").map((k, n) => (n ? nameOf(k).toLowerCase() : nameOf(k))).join(", ")} s={s} first={i === 0} f={file.f} defaults={file.defaults} matches={() => true} filtering={false} depth={0} openRaw={() => { window.location.hash = "/configuration/" + file.path; }} />)}</Panel>;
}

export function GamePage({ id }: { id: string }) {
  const own = useFile(`games/${id}.yml`), all = useFile("minigames.yml");
  const mine = (key: string): [File, Setting, string][] => { const s = own.settings.find((x) => x.path.join(".") === key); return s && s.kind !== "group" ? [[own, s, key]] : []; };
  const base = "games." + id + ".";
  const main = (key: string): [File, Setting, string][] => { const s = all.settings.find((x) => x.path.join(".") === base + key); return s ? [[all, s, key]] : []; };
  const rewards = all.settings.filter((s) => s.kind === "number" && s.path.join(".").startsWith(base + "rewards.") && s.path.length === 5).map((s): [File, Setting, string] => [all, s, s.path.slice(2).join(".")]);
  const title = String(all.settings.find((s) => s.path.join(".") === base + "name")?.value ?? nameOf(id));
  const files = [all, own];
  const loading = files.some((x) => !x.f.file && !x.f.error);
  return (
    <>
      <div className="flex flex-wrap items-center gap-3"><div className="min-w-48 flex-1"><a href="#/minigames" className="text-muted-foreground hover:text-foreground">Minigames</a><h1 className="m-0 mt-0.5 text-xl font-semibold"><MiniMessage text={title.replace(/<[^>]*>/g, "")} /></h1></div><PublishAll fs={files.map((x) => x.f)} /></div>
      {files.map((x) => x.f.error && <Notice key={x.path}>{x.f.error}</Notice>)}
      {files.map((x) => x.bad && <Notice key={x.path}>{x.path} has a mistake in it. <a href={`#/configuration/${x.path}?text`} className="underline">Open it as text</a> to put it right.</Notice>)}
      {loading ? <p className="text-muted-foreground">Loading…</p> : <>
        <div className="grid items-start gap-5 xl:grid-cols-2">
          <div className="flex min-w-0 flex-col gap-5">
            <Settings title="Players and time" from={[...main("enabled"), ...main("min-players"), ...["max-players", "start-countdown-seconds", "max-seconds", "max-minutes"].flatMap(mine)]} />
            <Settings title="Coins and XP" from={rewards} />
          </div>
          <div className="flex min-w-0 flex-col gap-5">
            <Settings title="How it plays" from={(PLAY[id] ?? []).flatMap(mine)} />
            <Settings title="Sidebar during the game" from={["scoreboard.title", "scoreboard.lines"].flatMap(mine)} />
          </div>
        </div>
        <p className="m-0"><a href={`#/configuration/games/${id}.yml`} className="text-sidebar-primary hover:underline">Everything else about this game</a><span className="text-faint"> ({own.settings.filter((s) => s.kind !== "group").length} settings). Its name, picture and description are in <a href="#/configuration/minigames.yml" className="underline">Minigames, all games</a>. A match that is being played keeps its settings until it ends.</span></p>
        {files.filter((x) => x.f.dirty || x.f.result).map((x) => <PublishStatus key={x.path} dirty={x.f.dirty} result={x.f.result} />)}
      </>}
    </>
  );
}

/** One Publish for a page that changes more than one file. */
export function PublishAll({ fs }: { fs: SharedFile[] }) {
  const changed = fs.filter((f) => f.dirty);
  if (changed.length === 1) return <PublishButtons f={changed[0]} />;
  const every = { ...fs[0], dirty: changed.length > 0, busy: fs.some((f) => f.busy), publish: async () => { for (const f of changed) await f.publish(); }, discard: () => changed.forEach((f) => f.discard()) } as SharedFile;
  return <PublishButtons f={every} />;
}

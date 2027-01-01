import { parse } from "yaml";
import { useCallback, useEffect, useState, type FormEvent, type ReactNode } from "react";
import {
  Archive, Boxes, CalendarClock, ChartColumn, ChevronDown, ChevronRight, Gamepad2, LayoutDashboard, ListChecks, LogOut, MessageSquare, Palette,
  PanelLeft, ScrollText, Server, Settings, Shield, SlidersHorizontal, Users, Gavel, Coins,
} from "lucide-react";
import { Bot, Star, Target, Map as MapIcon, Search, Sparkles, Tags, Trophy } from "lucide-react";
import { toast, Toaster } from "sonner";
import { CommandMenu, type CommandEntry } from "@/components/ui/command";
import { Tooltip, TooltipProvider } from "@/components/ui/tooltip";
import { api, ApiError, type ServerRow } from "./api";
import cube from "./cube.png";
import { Button, Field, Notice, Status } from "./ui";
import { ConfigurationPage, everyFile, fileName, ownerOf, plain } from "./configuration";
import { BrandProvider, readBrand, USUAL } from "./lib/brand";
import { goals, GOALS, index, search } from "./lib/finder";
import { CommunicationPage } from "./communication";
import { AppearancePage } from "./appearance";
import { BackupsPage, LeaderboardPage, PackPage } from "./outside";
import { AnalyticsPage } from "./analytics";
import { EventsPage } from "./events";
import { CosmeticsPage } from "./cosmetics";
import { MapsPage } from "./maps";
import { DiscordPage } from "./discord";
import { EconomyPage } from "./economy";
import { MinigamesPage } from "./minigames";
import { ModerationPage } from "./moderation";
import { PlayersPage } from "./players";
import { ServersPage } from "./servers";
import { useDrafts } from "./lib/shared-file";
import { SecurityPage } from "./security";
import { TagsPage } from "./tags";
import { TodoPage } from "./todo";
import { AuditPage, DashboardPage, PlannedPage, RanksPage } from "./pages";

type Item = { id: string; label: string; icon: ReactNode; built?: boolean };
type Group = { label: string; items: Item[] };

// Only sections that do something are links. The rest are shown as planned, so nothing on screen is a dead control.
const GROUPS: Group[] = [
  { label: "Overview", items: [{ id: "dashboard", label: "Dashboard", icon: <LayoutDashboard size={16} />, built: true },
    { id: "analytics", label: "Analytics", icon: <ChartColumn size={16} />, built: true }] },
  { label: "Network", items: [
    { id: "servers", label: "Servers", icon: <Server size={16} />, built: true },
    { id: "players", label: "Players", icon: <Users size={16} />, built: true },
    { id: "ranks", label: "Ranks and permissions", icon: <Shield size={16} />, built: true },
    { id: "tags", label: "Ranks and tags", icon: <Tags size={16} />, built: true },
    { id: "economy", label: "Economy", icon: <Coins size={16} />, built: true },
    { id: "communication", label: "Communication", icon: <MessageSquare size={16} />, built: true },
    { id: "discord", label: "Discord", icon: <Bot size={16} />, built: true },
    { id: "moderation", label: "Moderation", icon: <Gavel size={16} />, built: true },
  ] },
  { label: "Gameplay", items: [{ id: "minigames", label: "Minigames", icon: <Gamepad2 size={16} />, built: true },
    { id: "maps", label: "Maps", icon: <MapIcon size={16} />, built: true },
    { id: "events", label: "Events", icon: <CalendarClock size={16} />, built: true }] },
  { label: "Appearance", items: [{ id: "appearance", label: "Appearance", icon: <Palette size={16} />, built: true }, { id: "cosmetics", label: "Cosmetic maker", icon: <Sparkles size={16} />, built: true }, { id: "resource-pack", label: "Resource pack", icon: <Boxes size={16} />, built: true }, { id: "leaderboard", label: "Public leaderboard", icon: <Trophy size={16} />, built: true }] },
  { label: "Configuration", items: [{ id: "configuration", label: "Configuration centre", icon: <SlidersHorizontal size={16} />, built: true }] },
  { label: "Administration", items: [
    { id: "audit", label: "Audit log and undo", icon: <ScrollText size={16} />, built: true },
    { id: "backups", label: "Backups", icon: <Archive size={16} />, built: true },
    { id: "security", label: "Security", icon: <Settings size={16} />, built: true },
  ] },
];
const ALL = GROUPS.flatMap((g) => g.items.map((i) => ({ ...i, group: g.label })));

/** The page on which a file with unpublished changes is edited. */
function pageOf(path: string): string {
  const file = plain(path), owner = ownerOf(path), look: Record<string, string> = { "tab.yml": "tab", "hud.yml": "sidebar", "motd.yml": "motd", "branding.yml": "colours" };
  if (owner.startsWith("theme-")) return `appearance/@${owner}/${look[file] ?? ""}`;
  return file === "ranks.yml" ? "ranks" : file === "messages.yml" ? "communication/messages" : file === "moments.yml" ? "appearance/moments" : file === "commands.yml" ? "communication/commands" : file === "menus.yml" ? "appearance/menus" : file === "holograms.yml" || file === "boards.yml" ? "appearance/holograms" : "configuration/" + path;
}

/** A favourite as its page is called. */
function pageName(page: string): string {
  const [section, ...rest] = page.split("/"), detail = rest.join("/"), label = section === "todo" ? "To-do and future projects" : ALL.find((i) => i.id === section)?.label ?? section;
  if (!detail) return label;
  const goal = GOALS.find((g) => g.to === page);
  if (section === "configuration") return fileName(detail) + (ownerOf(detail) ? ` on ${ownerOf(detail)}` : "");
  if (section === "minigames") return fileName("games/" + detail + ".yml");
  const part = detail.split("/").pop()!.replace(/-/g, " ");
  return section === "ranks" || section === "servers" ? `${label}: ${part}` : section === "players" ? "A player" : goal && section !== "communication" ? part[0].toUpperCase() + part.slice(1) : part[0].toUpperCase() + part.slice(1);
}

function useRoute(): string {
  const read = () => window.location.hash.replace(/^#\/?/, "") || "dashboard";
  const [route, setRoute] = useState(read);
  useEffect(() => {
    const on = () => setRoute(read());
    window.addEventListener("hashchange", on);
    return () => window.removeEventListener("hashchange", on);
  }, []);
  return route;
}

export function App() {
  const [state, setState] = useState<"loading" | "setup" | "login" | "in" | "down">("loading");
  const refresh = useCallback(() => {
    api.state().then((s) => setState(s.setupNeeded ? "setup" : s.signedIn ? "in" : "login")).catch(() => setState("down"));
  }, []);
  useEffect(refresh, [refresh]);
  const toLogin = useCallback(() => setState("login"), []);

  if (state === "loading") return <Centered><p className="text-muted-foreground">Loading the Studio…</p></Centered>;
  if (state === "down") return <Centered><Notice>The Studio's backend could not be reached.</Notice><Button variant="outline" onClick={refresh}>Try again</Button></Centered>;
  if (state === "setup" || state === "login") return <SignIn setup={state === "setup"} done={refresh} />;
  return (
    <TooltipProvider delayDuration={200}>
      <Shell signedOut={toLogin} />
      <Toaster theme="dark" position="bottom-right" toastOptions={{ style: { background: "var(--popover)", border: "1px solid var(--input)", color: "var(--popover-foreground)", fontFamily: "var(--font-sans)" } }} />
    </TooltipProvider>
  );
}

function Centered({ children }: { children: ReactNode }) {
  return <main className="flex min-h-full items-center justify-center p-6"><div className="flex w-full max-w-sm flex-col gap-4">{children}</div></main>;
}

function SignIn({ setup, done }: { setup: boolean; done: () => void }) {
  const [code, setCode] = useState("");
  const [username, setUsername] = useState("");
  const [password, setPassword] = useState("");
  const [asked, setAsked] = useState(false);
  const [second, setSecond] = useState("");
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const submit = async (e: FormEvent) => {
    e.preventDefault();
    setBusy(true);
    setError("");
    try {
      if (setup) await api.setup(code, username, password);
      const r = await api.login(username, password, second);
      if (r.codeNeeded) setAsked(true); else done();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Something went wrong.");
    } finally {
      setBusy(false);
    }
  };
  return (
    <Centered>
      <div className="flex items-center gap-3">
        <img src={cube} alt="" className="size-9" style={{ imageRendering: "pixelated" }} />
        <h1 className="m-0 text-lg font-semibold">Network Studio</h1>
      </div>
      <p className="m-0 text-muted-foreground">{setup ? "Create the owner account. You need the one-time setup code from the Studio's log." : "Sign in to manage the network."}</p>
      <form onSubmit={submit} className="flex flex-col gap-4">
        {setup && <Field id="code" label="Setup code" value={code} onChange={(e) => setCode(e.target.value)} autoComplete="off" required />}
        <Field id="username" label="Username" value={username} onChange={(e) => setUsername(e.target.value)} autoComplete="username" required />
        <Field id="password" label="Password" type="password" value={password} onChange={(e) => setPassword(e.target.value)}
          autoComplete={setup ? "new-password" : "current-password"} hint={setup ? "At least 12 characters." : undefined} required />
        {asked && <Field id="second" label="Code from your authenticator app" value={second} onChange={(e) => setSecond(e.target.value)}
          autoComplete="one-time-code" hint="Lost your phone? Type a recovery code instead." autoFocus required />}
        {error && <Notice>{error}</Notice>}
        <Button type="submit" disabled={busy} className="h-9">{busy ? "One moment…" : setup ? "Create account and sign in" : "Sign in"}</Button>
      </form>
      <p className="m-0 text-faint">There is no public sign-up. After several wrong tries, sign-in pauses for a while.</p>
    </Centered>
  );
}

function Shell({ signedOut }: { signedOut: () => void }) {
  const route = useRoute();
  const [collapsed, setCollapsed] = useState(false);
  const [menu, setMenu] = useState(false);
  const [searching, setSearching] = useState(false);
  const [ranks, setRanks] = useState<{ id: string; name: string }[]>([]);

  useEffect(() => {
    const on = (e: KeyboardEvent) => { if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === "k") { e.preventDefault(); setSearching((s) => !s); } };
    window.addEventListener("keydown", on);
    return () => window.removeEventListener("keydown", on);
  }, []);
  // The ranks are only fetched once someone searches.
  useEffect(() => {
    if (!searching) return;
    api.file("ranks.yml").then((f) => {
      const map = parse(f.content)?.ranks ?? {};
      setRanks(Object.keys(map).map((id) => ({ id, name: String(map[id]?.["display-name"] ?? id) })));
    }).catch(() => {});
  }, [searching]);
  const drafts = useDrafts();
  const [files, setFiles] = useState<string[]>([]);
  useEffect(() => { if (searching) api.files().then((r) => setFiles(r.files.map((f) => f.path))).catch(() => {}); }, [searching]);
  const go = (to: string) => { window.location.hash = "/" + to; };
  const [settings, setSettings] = useState<ReturnType<typeof index>>([]);
  useEffect(() => { if (searching && settings.length === 0) everyFile().then((all) => setSettings(index(all))); }, [searching, settings.length]);
  const find = useCallback((query: string): CommandEntry[] => [
    ...goals(query).map((g) => ({ id: "goal:" + g.label, label: g.label, group: "Do it", icon: <Target size={16} className="shrink-0" />, run: () => go(g.to) })),
    ...search(settings, query).map((s) => ({ id: "setting:" + s.to, label: s.label, note: s.note, group: "Settings that match", icon: <SlidersHorizontal size={16} className="shrink-0" />, run: () => go(s.to) })),
  ], [settings]);
  const [brand, setBrand] = useState(USUAL);
  useEffect(() => { api.file("branding.yml").then((f) => setBrand(readBrand(f.content))).catch(() => {}); }, []);
  const [pages, setPages] = useState<string[]>([]);
  useEffect(() => { api.favourites().then((r) => setPages(r.pages)).catch(() => {}); }, []);
  const entries: CommandEntry[] = [
    ...ALL.filter((i) => i.built).map((i) => ({ id: i.id, label: i.label, group: "Pages", words: i.group, icon: i.icon, run: () => go(i.id) })),
    { id: "todo", label: "To-do and future projects", group: "Pages", icon: <ListChecks size={16} />, run: () => go("todo") },
    ...files.map((p) => ({ id: "file:" + p, label: fileName(p), group: "Settings", words: p, icon: <SlidersHorizontal size={16} />, run: () => go("configuration/" + p) })),
    ...ranks.map((r) => ({ id: "rank:" + r.id, label: r.name, group: "Ranks", words: "rank colour prefix " + r.id, icon: <Shield size={16} />, run: () => go("ranks/" + r.id) })),
  ];
  const [closed, setClosed] = useState<Record<string, boolean>>({});
  const [servers, setServers] = useState<ServerRow[] | null>(null);
  const [lost, setLost] = useState(false);

  // One place asks for the servers; the top bar and the dashboard both show the same answer.
  useEffect(() => {
    let live = true;
    const load = () => api.servers().then((r) => { if (live) { setServers(r.servers); setLost(false); } })
      .catch((e) => { if (!live) return; if (e instanceof ApiError && e.status === 401) signedOut(); else setLost(true); });
    load();
    const timer = window.setInterval(load, 5000);
    return () => { live = false; window.clearInterval(timer); };
  }, [signedOut]);

  // Only say "signed out" when the backend has ended the session (or says there is none).
  const signOut = () => api.logout().then(signedOut).catch((e) => {
    if (e instanceof ApiError && e.status === 401) signedOut(); else setLost(true);
  });
  const TODO = { id: "todo", label: "To-do and future projects", group: "Overview", icon: null as ReactNode, built: true };
  const [section] = route.split(/[/?]/);
  const detail = route.slice(section.length + 1);
  const here = route.split("?")[0].replace(/\/$/, "");
  const starred = pages.includes(here);
  const star = () => { const next = starred ? pages.filter((p) => p !== here) : [...pages, here]; api.favouritesSave(next).then((r) => setPages(r.pages)).catch((e) => toast.error(e instanceof ApiError ? e.message : "Something went wrong.")); };
  const current = section === "todo" ? TODO : ALL.find((i) => i.id === section) ?? ALL[0];
  const online = servers?.filter((s) => s.online).length ?? 0;
  const total = servers?.length ?? 0;
  const tone = lost ? "bad" : servers === null ? "idle" : total > 0 && online === total ? "good" : online > 0 ? "warn" : "bad";
  const link = lost ? "Studio not connected" : servers === null ? "Connecting…" : total === 0 ? "No servers have reported yet" : `Network connected · ${online} of ${total}`;

  return (
    <BrandProvider brand={brand}>
    <div className="flex min-h-full flex-col md:flex-row">
      <nav aria-label="Sections" className={`flex shrink-0 flex-col gap-0.5 border-b border-border bg-card p-2.5 md:min-h-screen md:border-b-0 md:border-r ${collapsed ? "md:w-14" : "md:w-60"}`}>
        <div className={`flex items-center gap-2.5 pb-3 pt-1 ${collapsed ? "px-2 md:flex-col md:px-0" : "px-2"}`}>
          <img src={cube} alt="" className="size-7 shrink-0" style={{ imageRendering: "pixelated" }} />
          <span className={`flex-1 text-sm font-semibold ${collapsed ? "md:hidden" : ""}`}>Network Studio</span>
          <button aria-label={collapsed ? "Expand the sidebar" : "Collapse the sidebar"} onClick={() => setCollapsed(!collapsed)}
            className="hidden rounded p-1 text-faint hover:bg-accent hover:text-foreground md:block"><PanelLeft size={16} /></button>
          <button aria-label={menu ? "Close the menu" : "Open the menu"} aria-expanded={menu} onClick={() => setMenu(!menu)}
            className="rounded border border-input px-2.5 py-1.5 text-muted-foreground md:hidden">Menu</button>
        </div>
        <div className={`flex-1 flex-col gap-0.5 md:flex ${menu ? "flex" : "hidden"}`} onClick={(e) => { if ((e.target as HTMLElement).closest("a")) setMenu(false); }}>
        {GROUPS.map((group) => {
          const shut = closed[group.label] && !collapsed;
          return (
            <div key={group.label}>
              {!collapsed && (
                <button onClick={() => setClosed({ ...closed, [group.label]: !closed[group.label] })} aria-expanded={!shut}
                  className="flex w-full items-center px-2 pb-1 pt-3 text-left text-[11px] font-semibold text-faint hover:text-muted-foreground">
                  <span className="flex-1">{group.label}</span>{shut ? <ChevronRight size={12} /> : <ChevronDown size={12} />}
                </button>
              )}
              {!shut && group.items.map((item) => item.built ? (
                <Tooltip key={item.id} label={collapsed ? item.label : undefined}><a href={`#/${item.id}`} aria-label={item.label} aria-current={item.id === current.id ? "page" : undefined}
                  className={`flex items-center gap-2.5 rounded-md px-2 py-1.5 no-underline ${item.id === current.id ? "bg-accent font-medium text-white" : "text-muted-foreground hover:bg-accent/60 hover:text-foreground"}`}>
                  <span className={item.id === current.id ? "text-sidebar-primary" : ""}>{item.icon}</span>{!collapsed && item.label}
                </a></Tooltip>
              ) : (
                <Tooltip key={item.id} label={collapsed ? `${item.label} (planned)` : undefined}><a href={`#/${item.id}`} aria-label={`${item.label}, planned`}
                  className={`flex items-center gap-2.5 rounded-md px-2 py-1.5 text-faint no-underline hover:bg-accent/60 ${item.id === current.id ? "bg-accent" : ""}`}>
                  {item.icon}{!collapsed && <><span className="flex-1">{item.label}</span><span className="text-[11px]">Planned</span></>}
                </a></Tooltip>
              ))}
            </div>
          );
        })}
        <Tooltip label={collapsed ? "To-do and future projects" : undefined}><a href="#/todo" aria-label="To-do and future projects" aria-current={current.id === "todo" ? "page" : undefined}
          className={`mt-auto flex items-center gap-2.5 rounded-md px-2 py-1.5 no-underline ${current.id === "todo" ? "bg-accent font-medium text-white" : "text-muted-foreground hover:bg-accent/60 hover:text-foreground"}`}>
          <ListChecks size={16} />{!collapsed && "To-do and future projects"}
        </a></Tooltip>
        <CommandMenu open={searching} onOpenChange={setSearching} entries={entries} find={find} />
        </div>
      </nav>
      <div className="flex min-w-0 flex-1 flex-col">
        <header className="flex flex-wrap items-center gap-3 border-b border-border px-6 py-2.5">
          <div className="min-w-40 flex-1 text-muted-foreground">{current.group} <span className="text-faint">/</span> <span className="text-foreground">{current.label}</span>{here !== "dashboard" && <button type="button" onClick={star} aria-pressed={starred} aria-label={starred ? "Take this page off the Dashboard" : "Keep this page on the Dashboard"} title={starred ? "Take it off the Dashboard" : "Keep it on the Dashboard"} className="ml-1.5 inline-grid size-7 cursor-pointer place-items-center rounded align-middle hover:bg-accent"><Star size={15} className={starred ? "fill-brand text-brand" : "text-faint"} /></button>}</div>
          <button onClick={() => setSearching(true)} className="flex h-8 cursor-pointer items-center gap-2 rounded-md border border-input bg-card px-2.5 text-faint transition-colors hover:text-foreground md:w-72">
            <Search size={14} aria-hidden="true" /><span className="flex-1 text-left">What do you want to change?</span><kbd className="hidden rounded border border-input px-1.5 font-sans text-[11px] md:inline">Ctrl K</kbd>
          </button>
          {drafts.length > 0 && (
            <a href={"#/" + pageOf(drafts[0])} className="flex h-8 items-center rounded-md border border-warn/40 px-3 text-warn no-underline hover:bg-warn/10">
              {drafts.length === 1 ? "1 file not published" : `${drafts.length} files not published`}
            </a>
          )}
          <div className="flex h-8 items-center rounded-md border border-input px-3"><Status tone={tone}>{link}</Status></div>
          <Button variant="outline" onClick={signOut}><LogOut size={14} />Sign out</Button>
        </header>
        <main key={current.id} className="flex w-full max-w-6xl animate-enter flex-col gap-5 p-6">
          {current.id === "dashboard" ? <DashboardPage servers={servers} lost={lost} pages={pages.map((p) => ({ to: p, name: pageName(p) }))} search={() => setSearching(true)} />
            : current.id === "ranks" ? <RanksPage picked={detail} />
            : current.id === "tags" ? <TagsPage servers={servers} />
            : current.id === "servers" ? <ServersPage servers={servers} name={detail} />
            : current.id === "players" ? <PlayersPage uuid={detail} />
            : current.id === "communication" ? <CommunicationPage tab={detail} servers={servers} />
            : current.id === "appearance" ? <AppearancePage tab={detail} />
            : current.id === "resource-pack" ? <PackPage servers={servers} />
            : current.id === "leaderboard" ? <LeaderboardPage />
            : current.id === "backups" ? <BackupsPage servers={servers} />
            : current.id === "analytics" ? <AnalyticsPage />
            : current.id === "discord" ? <DiscordPage />
            : current.id === "events" ? <EventsPage />
            : current.id === "cosmetics" ? <CosmeticsPage />
            : current.id === "maps" ? <MapsPage />
            : current.id === "economy" ? <EconomyPage />
            : current.id === "minigames" ? <MinigamesPage servers={servers} game={detail} />
            : current.id === "moderation" ? <ModerationPage />
            : current.id === "configuration" ? <ConfigurationPage path={detail} />
            : current.id === "audit" ? <AuditPage />
            : current.id === "security" ? <SecurityPage />
            : current.id === "todo" ? <TodoPage />
            : <PlannedPage label={current.label} />}
        </main>
      </div>
    </div>
    </BrandProvider>
  );
}

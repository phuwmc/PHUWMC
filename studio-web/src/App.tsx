import { useCallback, useEffect, useState, type FormEvent, type ReactNode } from "react";
import {
  Boxes, ChevronDown, ChevronRight, Gamepad2, LayoutDashboard, ListChecks, LogOut, MessageSquare, Palette,
  PanelLeft, ScrollText, Server, Settings, Shield, SlidersHorizontal, Users, Gavel, Coins,
} from "lucide-react";
import { api, ApiError, type ServerRow } from "./api";
import { Button, Field, Notice, Status } from "./ui";
import { SecurityPage } from "./security";
import { TodoPage } from "./todo";
import { AuditPage, DashboardPage, PlannedPage, RanksPage } from "./pages";

type Item = { id: string; label: string; icon: ReactNode; built?: boolean };
type Group = { label: string; items: Item[] };

// Only sections that do something are links. The rest are shown as planned, so nothing on screen is a dead control.
const GROUPS: Group[] = [
  { label: "Overview", items: [{ id: "dashboard", label: "Dashboard", icon: <LayoutDashboard size={16} />, built: true }] },
  { label: "Network", items: [
    { id: "servers", label: "Servers", icon: <Server size={16} /> },
    { id: "players", label: "Players", icon: <Users size={16} /> },
    { id: "ranks", label: "Ranks and permissions", icon: <Shield size={16} />, built: true },
    { id: "economy", label: "Economy", icon: <Coins size={16} /> },
    { id: "communication", label: "Communication", icon: <MessageSquare size={16} /> },
    { id: "moderation", label: "Moderation", icon: <Gavel size={16} /> },
  ] },
  { label: "Gameplay", items: [{ id: "minigames", label: "Minigames", icon: <Gamepad2 size={16} /> }] },
  { label: "Appearance", items: [{ id: "appearance", label: "Appearance", icon: <Palette size={16} /> }, { id: "resource-pack", label: "Resource pack", icon: <Boxes size={16} /> }] },
  { label: "Configuration", items: [{ id: "configuration", label: "Configuration centre", icon: <SlidersHorizontal size={16} /> }] },
  { label: "Administration", items: [
    { id: "audit", label: "Audit log", icon: <ScrollText size={16} />, built: true },
    { id: "security", label: "Security", icon: <Settings size={16} />, built: true },
  ] },
];
const ALL = GROUPS.flatMap((g) => g.items.map((i) => ({ ...i, group: g.label })));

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

  if (state === "loading") return <Centered><p className="text-soft">Loading the Studio…</p></Centered>;
  if (state === "down") return <Centered><Notice>The Studio's backend could not be reached.</Notice><Button variant="quiet" onClick={refresh}>Try again</Button></Centered>;
  if (state === "setup" || state === "login") return <SignIn setup={state === "setup"} done={refresh} />;
  return <Shell signedOut={() => setState("login")} />;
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
        <span aria-hidden="true" className="size-8 rounded-lg bg-brand" />
        <h1 className="m-0 text-lg font-semibold">Network Studio</h1>
      </div>
      <p className="m-0 text-soft">{setup ? "Create the owner account. You need the one-time setup code from the Studio's log." : "Sign in to manage the network."}</p>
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
  const current = route === "todo" ? TODO : ALL.find((i) => i.id === route) ?? ALL[0];
  const online = servers?.filter((s) => s.online).length ?? 0;
  const total = servers?.length ?? 0;
  const tone = lost ? "bad" : servers === null ? "idle" : total > 0 && online === total ? "good" : online > 0 ? "warn" : "bad";
  const link = lost ? "Studio not connected" : servers === null ? "Connecting…" : total === 0 ? "No servers have reported yet" : `Network connected · ${online} of ${total}`;

  return (
    <div className="flex min-h-full flex-col md:flex-row">
      <nav aria-label="Sections" className={`flex shrink-0 flex-col gap-0.5 border-b border-surface bg-side p-2.5 md:min-h-screen md:border-b-0 md:border-r ${collapsed ? "md:w-14" : "md:w-60"}`}>
        <div className="flex items-center gap-2.5 px-2 pb-3 pt-1">
          <span aria-hidden="true" className="size-6 shrink-0 rounded-md bg-brand" />
          <span className={`flex-1 text-sm font-semibold ${collapsed ? "md:hidden" : ""}`}>Network Studio</span>
          <button aria-label={collapsed ? "Expand the sidebar" : "Collapse the sidebar"} onClick={() => setCollapsed(!collapsed)}
            className="hidden rounded p-1 text-faint hover:bg-surface hover:text-ink md:block"><PanelLeft size={16} /></button>
          <button aria-label={menu ? "Close the menu" : "Open the menu"} aria-expanded={menu} onClick={() => setMenu(!menu)}
            className="rounded border border-line px-2.5 py-1.5 text-soft md:hidden">Menu</button>
        </div>
        <div className={`flex-1 flex-col gap-0.5 md:flex ${menu ? "flex" : "hidden"}`} onClick={(e) => { if ((e.target as HTMLElement).closest("a")) setMenu(false); }}>
        {GROUPS.map((group) => {
          const shut = closed[group.label] && !collapsed;
          return (
            <div key={group.label}>
              {!collapsed && (
                <button onClick={() => setClosed({ ...closed, [group.label]: !closed[group.label] })} aria-expanded={!shut}
                  className="flex w-full items-center px-2 pb-1 pt-3 text-left text-[11px] font-semibold uppercase tracking-wide text-faint hover:text-soft">
                  <span className="flex-1">{group.label}</span>{shut ? <ChevronRight size={12} /> : <ChevronDown size={12} />}
                </button>
              )}
              {!shut && group.items.map((item) => item.built ? (
                <a key={item.id} href={`#/${item.id}`} title={collapsed ? item.label : undefined} aria-current={item.id === current.id ? "page" : undefined}
                  className={`flex items-center gap-2.5 rounded-md px-2 py-1.5 no-underline ${item.id === current.id ? "bg-surface font-medium text-white" : "text-soft hover:bg-surface/60 hover:text-ink"}`}>
                  <span className={item.id === current.id ? "text-accent-soft" : ""}>{item.icon}</span>{!collapsed && item.label}
                </a>
              ) : (
                <a key={item.id} href={`#/${item.id}`} title={collapsed ? `${item.label} (planned)` : undefined}
                  className={`flex items-center gap-2.5 rounded-md px-2 py-1.5 text-faint no-underline hover:bg-surface/60 ${item.id === current.id ? "bg-surface" : ""}`}>
                  {item.icon}{!collapsed && <><span className="flex-1">{item.label}</span><span className="text-[11px]">Planned</span></>}
                </a>
              ))}
            </div>
          );
        })}
        <a href="#/todo" title={collapsed ? "To-do and future projects" : undefined} aria-current={current.id === "todo" ? "page" : undefined}
          className={`mt-auto flex items-center gap-2.5 rounded-md px-2 py-1.5 no-underline ${current.id === "todo" ? "bg-surface font-medium text-white" : "text-soft hover:bg-surface/60 hover:text-ink"}`}>
          <ListChecks size={16} />{!collapsed && "To-do and future projects"}
        </a>
        </div>
      </nav>
      <div className="flex min-w-0 flex-1 flex-col">
        <header className="flex flex-wrap items-center gap-3 border-b border-surface px-6 py-2.5">
          <div className="min-w-40 flex-1 text-soft">{current.group} <span className="text-faint">/</span> <span className="text-ink">{current.label}</span></div>
          <div className="flex h-8 items-center rounded-md border border-line px-3"><Status tone={tone}>{link}</Status></div>
          <Button variant="quiet" onClick={signOut}><LogOut size={14} />Sign out</Button>
        </header>
        <main className="flex w-full max-w-6xl flex-col gap-5 p-6">
          {current.id === "dashboard" ? <DashboardPage servers={servers} lost={lost} />
            : current.id === "ranks" ? <RanksPage servers={servers} />
            : current.id === "audit" ? <AuditPage />
            : current.id === "security" ? <SecurityPage />
            : current.id === "todo" ? <TodoPage />
            : <PlannedPage label={current.label} />}
        </main>
      </div>
    </div>
  );
}

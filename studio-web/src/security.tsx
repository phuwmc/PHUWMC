import { useCallback, useEffect, useState, type FormEvent } from "react";
import QRCode from "qrcode";
import { api, ApiError, type SecurityState } from "./api";
import { Button, Empty, Field, Notice, Panel, Status } from "./ui";

const say = (e: unknown) => (e instanceof ApiError ? e.message : "Something went wrong.");

/** Two-step login: password, then scan, then a code from the app; it is on only once that code was right. */
export function SecurityPage() {
  const [state, setState] = useState<SecurityState | null>(null);
  const [step, setStep] = useState<"idle" | "password" | "scan" | "codes" | "off">("idle");
  const [password, setPassword] = useState("");
  const [code, setCode] = useState("");
  const [secret, setSecret] = useState("");
  const [qr, setQr] = useState("");
  const [codes, setCodes] = useState<string[]>([]);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);

  const load = useCallback(() => api.security().then(setState).catch((e) => setError(say(e))), []);
  useEffect(() => { load(); }, [load]);

  const go = (next: typeof step) => { setStep(next); setPassword(""); setCode(""); setError(""); };
  const run = (work: () => Promise<void>) => async (e: FormEvent) => {
    e.preventDefault();
    setBusy(true);
    setError("");
    try { await work(); } catch (err) { setError(say(err)); } finally { setBusy(false); }
  };
  const start = run(async () => {
    const r = await api.twoStepStart(password);
    setSecret(r.secret);
    setQr(await QRCode.toDataURL(r.link, { margin: 2, width: 200 }));
    go("scan");
  });
  const confirm = run(async () => {
    const r = await api.twoStepConfirm(code);
    setCodes(r.recoveryCodes);
    setSecret("");
    setQr("");
    go("codes");
    await load();
  });
  const off = run(async () => { await api.twoStepOff(password, code); go("idle"); await load(); });

  return (
    <>
      <h1 className="m-0 text-xl font-semibold">Security</h1>
      <div className="max-w-xl">
        <Panel title="Two-step login" action={state && <Status tone={state.twoStep ? "good" : "warn"}>{state.twoStep ? "On" : "Off"}</Status>}>
          {!state ? <Empty>{error || "Loading…"}</Empty> : (
            <div className="flex flex-col gap-4 p-4">
              {step === "idle" && (state.twoStep ? (
                <>
                  <p className="m-0 text-muted-foreground">Signing in needs your password and a code from your authenticator app. {state.recoveryLeft} of 8 recovery codes left.</p>
                  {state.recoveryLeft <= 2 && <Notice tone="warn">You are running out of recovery codes. Turn two-step login off and on again to get new ones.</Notice>}
                  <div><Button variant="outline" onClick={() => go("off")}>Turn off</Button></div>
                </>
              ) : (
                <>
                  <p className="m-0 text-muted-foreground">This account can change everything on the network. With two-step login on, a stolen password is not enough to get in. You need an authenticator app on your phone.</p>
                  <div><Button onClick={() => go("password")}>Turn on</Button></div>
                </>
              ))}
              {step === "password" && (
                <form onSubmit={start} className="flex flex-col gap-4">
                  <Field id="confirm-password" label="Your password" type="password" autoComplete="current-password" value={password} onChange={(e) => setPassword(e.target.value)} required />
                  {error && <Notice>{error}</Notice>}
                  <div className="flex gap-2"><Button type="submit" disabled={busy}>Continue</Button><Button type="button" variant="outline" onClick={() => go("idle")}>Cancel</Button></div>
                </form>
              )}
              {step === "scan" && (
                <form onSubmit={confirm} className="flex flex-col gap-4">
                  <p className="m-0 text-muted-foreground">Scan this with your authenticator app, then type the code it shows.</p>
                  <img src={qr} width={200} height={200} alt="QR code for your authenticator app" className="rounded-md" />
                  <p className="m-0 text-faint">On this phone already? Type this key into the app instead:<br /><code id="two-step-key" className="break-all text-foreground">{secret.match(/.{1,4}/g)?.join(" ")}</code></p>
                  <Field id="two-step-code" label="Code from the app" inputMode="numeric" autoComplete="one-time-code" value={code} onChange={(e) => setCode(e.target.value)} required />
                  {error && <Notice>{error}</Notice>}
                  <div className="flex gap-2"><Button type="submit" disabled={busy}>Turn on</Button><Button type="button" variant="outline" onClick={() => go("idle")}>Cancel</Button></div>
                </form>
              )}
              {step === "codes" && (
                <>
                  <Notice tone="good">Two-step login is on.</Notice>
                  <p className="m-0 text-muted-foreground">Save these recovery codes somewhere other than your phone. Each one signs you in once if you lose it. They are not shown again.</p>
                  <ul className="m-0 grid list-none grid-cols-1 gap-2 rounded-md border border-input bg-background p-3 font-mono text-sm sm:grid-cols-2">{codes.map((c) => <li key={c}>{c}</li>)}</ul>
                  <div><Button onClick={() => { setCodes([]); go("idle"); }}>I have saved them</Button></div>
                </>
              )}
              {step === "off" && (
                <form onSubmit={off} className="flex flex-col gap-4">
                  <Field id="off-password" label="Your password" type="password" autoComplete="current-password" value={password} onChange={(e) => setPassword(e.target.value)} required />
                  <Field id="off-code" label="Code from the app, or a recovery code" autoComplete="one-time-code" value={code} onChange={(e) => setCode(e.target.value)} required />
                  {error && <Notice>{error}</Notice>}
                  <div className="flex gap-2"><Button type="submit" disabled={busy}>Turn off two-step login</Button><Button type="button" variant="outline" onClick={() => go("idle")}>Cancel</Button></div>
                </form>
              )}
            </div>
          )}
        </Panel>
      </div>
    </>
  );
}

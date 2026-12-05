/* PHUWMC Creator Studio - NPC Studio preview cards.
   Draws an NPC the way players meet it: hologram lines, the name tag, the skin and the pose, and what happens when
   it's clicked or greets someone. MiniMessage goes through the shared parser (shared/mctext.js), so colours,
   gradients and the branding tags look the same as in the other tools.
   Skins come from https://mc-heads.net when the internet is there; otherwise a plain figure stands in. Pictures
   load in the background and never hold anything up. */
(function () {
  "use strict";
  const MC = window.MCText, esc = window.STUDIO.esc, NM = window.NpcModel;

  /** Sample values for placeholders. The first ones can be changed in "Preview values". */
  const SAMPLES = {
    player_name: "Steve", online_players: "24", max_players: "100", server_name: "PHUWMC", tps: "20.0", mc_version: "26.3",
    player_displayname: "Steve", player_name_colored: "<gray>Steve</gray>", player_ping: "38", player_world: "world", rank: "<gray>Member</gray>",
    rank_name: "Member", rank_id: "member", rank_prefix: "", rank_tag: "", rank_tags: "", rank_prefix_only: "", rank_color: "<gray>", afk: "",
    level: "12", coins: "1,250", playtime: "3d 4h", xp: "340", discord_link: "https://discord.gg/CyUtxre6W8",
  };
  const EDITABLE = [["player_name", "Player name"], ["online_players", "Players online"], ["max_players", "Max players"], ["level", "Level"], ["coins", "Coins"]];
  const POSE_LABELS = { standing: "Standing", crouching: "Crouching", swimming: "Swimming", sleeping: "Sleeping", sitting: "Sitting", spin: "Spin attack" };

  /**
   * Fills in %placeholders% for one context: "hologram" (shared by everyone, so player placeholders stay as written),
   * "player" (messages and greetings) or "command" (only %player% is filled in). Returns {text, used: [{key, value}]}.
   */
  function fill(text, samples, ctx) {
    const used = new Map();
    const out = String(text).replace(/%([a-zA-Z0-9_:\-]+)%/g, (m, k) => {
      const key = k.toLowerCase();
      let v;
      if (ctx === "command") v = key === "player" ? (samples.player_name != null ? samples.player_name : SAMPLES.player_name) : null;
      else if (key === "player") v = null;
      else if (ctx === "hologram" && NM.PLAYER_PLACEHOLDERS.includes(key)) v = null;
      else v = samples[key] != null ? samples[key] : SAMPLES[key] != null ? SAMPLES[key] : null;
      used.set(key, v);
      return v == null ? m : v;
    });
    return { text: out, used: [...used].map(([key, value]) => ({ key, value })) };
  }

  const rgb = (h) => [parseInt(h.slice(1, 3), 16), parseInt(h.slice(3, 5), 16), parseInt(h.slice(5, 7), 16)];
  const shadowOf = (h) => "#" + rgb(h).map((v) => Math.floor(v / 4).toString(16).padStart(2, "0")).join("");
  const OBF = "ABCDEFGHJKLMNOPRSTUVWXYZabdeghkmnopqrsuvwxyz0123456789#%&";
  /** MiniMessage -> HTML lines (one div per line). Returns {html, unknownTags}. */
  function toHtml(text, opts) {
    const chars = MC.parse(String(text).replace(/<newline>|<br>/gi, "\n"));
    const lines = [[]];
    for (const c of chars) { if (c.ch === "\n") lines.push([]); else lines[lines.length - 1].push(c); }
    const keyOf = (c) => [c.color, c.bold, c.italic, c.underlined, c.strikethrough, c.obfuscated, !!(c.click || c.hover)].join("|");
    const shadow = !(opts && opts.noShadow);
    const html = lines.map((line) => {
      if (!line.length) return '<div class="mc-line empty">&nbsp;</div>';
      let out = "", i = 0;
      while (i < line.length) {
        const c = line[i], k = keyOf(c);
        let j = i, s = "";
        while (j < line.length && keyOf(line[j]) === k) { s += c.obfuscated && line[j].ch !== " " ? OBF[Math.floor(Math.random() * OBF.length)] : line[j].ch; j++; }
        const deco = [c.underlined || c.click || c.hover ? "underline" : "", c.strikethrough ? "line-through" : ""].filter(Boolean).join(" ");
        const css = `color:${c.color};` + (shadow ? `text-shadow:0.12em 0.12em 0 ${shadowOf(c.color)};` : "") + (c.bold ? "font-weight:700;" : "") + (c.italic ? "font-style:italic;" : "") + (deco ? `text-decoration:${deco};` : "") + (c.click || c.hover ? "text-decoration-style:dotted;" : "");
        out += `<span style="${css}">${esc(s)}</span>`;
        i = j;
      }
      return `<div class="mc-line">${out}</div>`;
    }).join("");
    return { html, unknownTags: chars.unknownTags || [] };
  }

  /* ---------- Skin picture ---------- */
  const SKIN_URL = (name) => "https://mc-heads.net/body/" + encodeURIComponent(name) + "/120";
  /** Names whose picture couldn't load this session (offline, unknown player): not asked for again. */
  const failed = new Set();
  const SILHOUETTE = `<svg class="silhouette" viewBox="0 0 16 32" aria-hidden="true" shape-rendering="crispEdges">
    <rect x="4" y="0" width="8" height="8" fill="#9aa1ad"/><rect x="4" y="8" width="8" height="12" fill="#7d8492"/>
    <rect x="0" y="8" width="4" height="12" fill="#8a909c"/><rect x="12" y="8" width="4" height="12" fill="#8a909c"/>
    <rect x="4" y="20" width="4" height="12" fill="#646b78"/><rect x="8" y="20" width="4" height="12" fill="#5a606c"/>
    <rect x="5" y="3" width="2" height="1" fill="#5a606c"/><rect x="9" y="3" width="2" height="1" fill="#5a606c"/></svg>`;
  /** Shows `name`'s skin in a figure element (made by figure()); keeps the plain figure until a picture has loaded. */
  function setSkin(fig, name) {
    name = String(name || "").trim();
    const valid = NM.SKIN_RE.test(name);
    const want = valid && !failed.has(name.toLowerCase()) ? name : "";
    const host = fig.closest(".npc-card"), cap = host && host.querySelector("[data-skin-caption]");
    const caption = (t, state) => { if (cap) { cap.textContent = t; cap.dataset.state = state || ""; } };
    if (!name) caption("Default skin");
    else if (!valid) caption("Not a player name", "bad");
    else if (!want) caption(name + " · picture not available offline", "offline");
    if (fig.dataset.skin === want && (want || !fig.querySelector("img"))) return;
    fig.dataset.skin = want;
    fig.classList.remove("has-img");
    const old = fig.querySelector("img");
    if (old) old.remove();
    if (!want) return;
    caption(want + " · loading picture…", "loading");
    const img = new Image();
    img.alt = "";
    img.className = "skin-img";
    img.decoding = "async";
    img.referrerPolicy = "no-referrer";
    img.onload = () => {
      if (fig.dataset.skin !== want) return;
      if (img.naturalWidth > 0) { fig.classList.add("has-img"); caption(want); } else img.onerror();
    };
    img.onerror = () => {
      failed.add(want.toLowerCase());
      img.remove();
      if (fig.dataset.skin === want) { fig.dataset.skin = ""; caption(want + " · picture not available offline", "offline"); }
    };
    fig.appendChild(img);
    img.src = SKIN_URL(want);
  }
  const figure = (n) => `<div class="figure" data-skin="" role="img" aria-label="${esc((n.skin ? n.skin + "'s skin" : "Default skin") + ", " + (POSE_LABELS[n.pose] || n.pose))}">${SILHOUETTE}</div>`;

  /* ---------- Card parts ---------- */
  /** Hologram lines and the name tag above the figure. */
  function overhead(n, samples) {
    let html = "";
    const lines = n.hologram || [];
    if (lines.length) {
      const text = fill(lines.join("\n"), samples, "hologram").text;
      const h = Number(n.hologramHeight);
      const gap = Number.isFinite(h) ? Math.max(2, Math.min(70, Math.round((h - 0.5) * 22 + 8))) : 8;
      html += `<div class="holo" style="margin-bottom:${gap}px">${toHtml(text).html}</div>`;
    }
    if (n.showName && String(n.name).trim()) html += `<div class="nametag">${toHtml(n.name, { noShadow: false }).html}</div>`;
    return html;
  }
  /** The scene: overhead text, figure, pose label. The figure element stays put while the rest is redrawn. */
  function scene(n, samples) {
    return `<div class="npc-scene" data-pose="${esc(n.pose)}">
      <div class="overhead" data-overhead>${overhead(n, samples)}</div>
      ${figure(n)}
      <div class="ground" aria-hidden="true"></div>
    </div>`;
  }
  function updateScene(el, n, samples) {
    const sc = el.querySelector(".npc-scene");
    if (!sc) return;
    sc.dataset.pose = n.pose;
    sc.querySelector("[data-overhead]").innerHTML = overhead(n, samples);
    const fig = sc.querySelector(".figure");
    fig.setAttribute("aria-label", (n.skin ? n.skin + "'s skin" : "Default skin") + ", " + (POSE_LABELS[n.pose] || n.pose));
  }
  function chips(n) {
    const L = n.location || {};
    const num = (v) => (typeof v === "number" ? (Math.round(v * 10) / 10).toString() : "?");
    const out = [`<span class="chip pose-chip" data-pose-label>${esc(POSE_LABELS[n.pose] || n.pose + " (not a pose)")}</span>`];
    out.push(`<span class="chip">${n.lookAtPlayers ? `Looks at players · ${esc(num(n.lookRange))} blocks` : "Doesn't turn"}</span>`);
    if (n.greet) out.push(`<span class="chip">Greets</span>`);
    const eq = Object.keys(n.equipment || {}).length;
    if (eq) out.push(`<span class="chip">${eq} item${eq === 1 ? "" : "s"}</span>`);
    out.push(`<span class="chip" title="World and position">${esc(L.world || "?")} · ${num(L.x)}, ${num(L.y)}, ${num(L.z)}</span>`);
    return out.join("");
  }
  /** Chat lines with notes about placeholders and unknown tags. */
  function chat(lines, samples, ctx) {
    const notes = new Map(), unknown = new Set();
    const html = lines.map((t) => {
      const f = fill(t, samples, ctx);
      f.used.forEach((u) => notes.set(u.key, u.value));
      const r = toHtml(f.text);
      r.unknownTags.forEach((x) => unknown.add(x));
      return r.html;
    }).join("");
    return { html, notes, unknown };
  }
  function noteHtml(c, ctx) {
    const out = [];
    if (c.notes.size) out.push("Placeholders: " + [...c.notes].map(([k, v]) => v == null ? `<code>%${esc(k)}%</code> <span class="warn-t">(${ctx === "hologram" ? "not filled in above an NPC" : ctx === "command" ? "only %player% is filled in" : k === "player" ? "use %player_name%" : "the server fills it in"})</span>` : `<code>%${esc(k)}%</code> → ${esc(MC.plain(v))}`).join(" · "));
    if (c.unknown.size) out.push(`<span class="warn-t">Shown as text (not a tag the preview knows): ${[...c.unknown].slice(0, 5).map((t) => `<code>${esc(t)}</code>`).join(" ")}</span>`);
    return out.length ? `<div class="chat-notes">${out.map((x) => `<p>${x}</p>`).join("")}</div>` : "";
  }
  /** What a player gets when they right-click, and when they walk up. */
  function behaviour(n, samples) {
    const parts = [];
    const head = (n.hologram || []).length ? chat(n.hologram, samples, "hologram") : null;
    if (head) { const nt = noteHtml(head, "hologram"); if (nt) parts.push(`<div class="beh"><h4>Hologram</h4>${nt}</div>`); }
    const clicked = [];
    if (n.clickSound) clicked.push(`<p class="beh-line">♪ Plays <code>${esc(n.clickSound)}</code> to them</p>`);
    let msgNotes = "";
    if (n.messages.length) { const c = chat(n.messages, samples, "player"); clicked.push(`<div class="chat">${c.html}</div>`); msgNotes = noteHtml(c, "player"); }
    n.commands.forEach((c) => {
      const f = fill(String(c.command).replace(/^\//, ""), samples, "command");
      clicked.push(`<p class="beh-line"><span class="as as-${c.as === "console" ? "console" : "player"}">${c.as === "console" ? "Console" : "Player"}</span> runs <code>/${esc(f.text)}</code></p>`);
    });
    const cd = Number(n.cooldown);
    parts.push(`<div class="beh"><h4>When clicked${Number.isFinite(cd) ? ` <span class="hint">· once every ${esc(String(Math.max(0.25, Math.min(3600, cd))))} s per player</span>` : ""}</h4>${clicked.length ? clicked.join("") + msgNotes : `<p class="hint">Nothing happens yet. Add a message or a command.</p>`}</div>`);
    if (n.greet || n.greeting.length) {
      const c = chat(n.greeting, samples, "player");
      const range = Number(n.lookRange);
      parts.push(`<div class="beh"><h4>${n.greet ? `When a player comes within ${Number.isFinite(range) ? esc(String(Math.max(1, Math.min(64, range)))) : 8} blocks` : "Greeting (off)"}</h4>${n.greet ? `<p class="beh-line">It waves${n.greeting.length ? " and says:" : "."}</p>` : ""}${n.greeting.length ? `<div class="chat${n.greet ? "" : " off"}">${c.html}</div>${noteHtml(c, "player")}` : ""}</div>`);
    }
    return parts.join("");
  }

  /** A whole card (gallery and editor). */
  function card(n, samples, opts) {
    return `<div class="npc-card${opts && opts.compact ? " compact" : ""}">
      ${scene(n, samples)}
      <div class="skin-caption" data-skin-caption></div>
      <div class="chips" data-chips>${chips(n)}</div>
      ${opts && opts.compact ? "" : `<div class="behaviour" data-behaviour>${behaviour(n, samples)}</div>`}
    </div>`;
  }
  /** Redraws a card made by card() without replacing its figure (so the skin picture doesn't flicker). */
  function update(el, n, samples) {
    updateScene(el, n, samples);
    const c = el.querySelector("[data-chips]"); if (c) c.innerHTML = chips(n);
    const b = el.querySelector("[data-behaviour]"); if (b) b.innerHTML = behaviour(n, samples);
  }

  window.NpcPreview = { card, update, setSkin, fill, toHtml, SAMPLES, EDITABLE, POSE_LABELS, SKIN_URL, _failed: failed };
})();

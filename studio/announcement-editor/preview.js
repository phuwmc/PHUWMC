/* PHUWMC Creator Studio - Announcement Editor chat preview.
   Turns MiniMessage into chat lines as HTML, using the shared parser (shared/mctext.js), so colours, HEX,
   gradients, <bold>/<italic>/<underlined>, branding tags and <brand> look the same as in the other tools.
   <click> and <hover> text is underlined and shows a tooltip; %placeholders% get sample values. */
(function () {
  "use strict";
  const MC = window.MCText, esc = window.STUDIO.esc;

  /** messages.yml defaults: what <prefix>, <prefix:name> and the styles look like on a fresh server. */
  const PREFIX = "<dark_gray>[<brand>PHUWMC</brand>]</dark_gray> ";
  const PREFIXES = { staff: "<dark_gray>[<primary>Staff</primary>]</dark_gray> ", announcement: PREFIX, notify: "<dark_gray>[<accent>!</accent>]</dark_gray> " };
  const STYLES = {
    default: "<prefix><message>", info: "<prefix><gray><message>", success: "<prefix><success><message>", error: "<prefix><error><message>",
    denied: "<prefix><error><message>", notify: "<prefix:notify><white><message>", staff: "<prefix:staff><gray><message>",
    announcement: "<message>", plain: "<message>",
  };
  /** Sample values for placeholders. The first ones can be changed in "Preview values". */
  const SAMPLES = {
    player_name: "Steve", online_players: "24", max_players: "100", discord_link: "https://discord.gg/CyUtxre6W8", level: "12", server_name: "PHUWMC",
    player_displayname: "Steve", player_name_colored: "<gray>Steve</gray>", player_ping: "38", player_world: "world", rank: "<gray>Member</gray>",
    rank_name: "Member", rank_id: "member", rank_prefix: "", rank_tag: "", rank_tags: "", rank_prefix_only: "", rank_color: "<gray>", afk: "",
    tps: "20.0", mc_version: "26.3", coins: "1,250", playtime: "3d 4h", xp: "340", world: "world",
  };
  const EDITABLE = [["player_name", "Player name"], ["online_players", "Players online"], ["max_players", "Max players"], ["level", "Level"], ["coins", "Coins"], ["discord_link", "Discord link"]];

  const rgb = (h) => [parseInt(h.slice(1, 3), 16), parseInt(h.slice(3, 5), 16), parseInt(h.slice(5, 7), 16)];
  const shadowOf = (h) => "#" + rgb(h).map((v) => Math.floor(v / 4).toString(16).padStart(2, "0")).join("");
  const OBF = "ABCDEFGHJKLMNOPRSTUVWXYZabdeghkmnopqrsuvwxyz0123456789#%&";

  /** Fills in %placeholders%. Returns {text, used: [{key, value|null}]}. */
  function fill(text, samples) {
    const used = new Map();
    const out = String(text).replace(/%([a-zA-Z0-9_:\-]+)%/g, (m, k) => {
      const key = k.toLowerCase(), v = samples[key] != null ? samples[key] : SAMPLES[key];
      used.set(key, v == null ? null : v);
      return v == null ? m : v;
    });
    return { text: out, used: [...used].map(([key, value]) => ({ key, value })) };
  }
  function expandPrefixes(text) {
    return text.replace(/<prefix(?::([a-z0-9_-]+))?>/gi, (m, n) => (n ? (PREFIXES[n.toLowerCase()] != null ? PREFIXES[n.toLowerCase()] : PREFIX) : PREFIX));
  }

  /**
   * MiniMessage -> HTML lines. acts collects the click/hover objects; spans point at them with data-act.
   * Returns {html, unknownTags}.
   */
  function toHtml(text, acts) {
    const chars = MC.parse(text);
    const lines = [[]];
    for (const c of chars) { if (c.ch === "\n") lines.push([]); else lines[lines.length - 1].push(c); }
    const keyOf = (c) => [c.color, c.bold, c.italic, c.underlined, c.strikethrough, c.obfuscated].join("|");
    const html = lines.map((line) => {
      if (!line.length) return '<div class="chat-line empty">&nbsp;</div>';
      let out = "", i = 0;
      while (i < line.length) {
        const c = line[i], k = keyOf(c);
        let j = i, s = "";
        while (j < line.length && keyOf(line[j]) === k && line[j].click === c.click && line[j].hover === c.hover) {
          s += c.obfuscated && line[j].ch !== " " ? OBF[Math.floor(Math.random() * OBF.length)] : line[j].ch;
          j++;
        }
        const deco = [c.underlined ? "underline" : "", c.strikethrough ? "line-through" : ""].filter(Boolean).join(" ");
        const css = `color:${c.color};text-shadow:0.12em 0.12em 0 ${shadowOf(c.color)};` + (c.bold ? "font-weight:700;" : "") + (c.italic ? "font-style:italic;" : "") + (deco ? `text-decoration:${deco};` : "");
        if (c.click || c.hover) {
          let n = acts.findIndex((a) => a.click === c.click && a.hover === c.hover);
          if (n < 0) { acts.push({ click: c.click, hover: c.hover }); n = acts.length - 1; }
          out += `<span class="mm-act${c.underlined ? " also-u" : ""}" tabindex="0" data-act="${n}" style="${css}">${esc(s)}</span>`;
        } else out += `<span style="${css}">${esc(s)}</span>`;
        i = j;
      }
      return `<div class="chat-line">${out}</div>`;
    }).join("");
    return { html, unknownTags: chars.unknownTags || [] };
  }

  /** The full text a player receives: spacing, header, the message in its style, footer. Same order as AnnouncementsModule.render. */
  function assemble(message, ann, settings) {
    const D = window.AnnouncementModel.DEFAULTS;
    const spacing = ann && typeof ann.spacing === "boolean" ? ann.spacing : typeof settings.spacing === "boolean" ? settings.spacing : D.spacing;
    const header = settings.header != null ? settings.header : D.header, footer = settings.footer != null ? settings.footer : D.footer;
    const parts = [];
    if (spacing) parts.push("");
    if (header) parts.push(header);
    parts.push(window.AnnouncementModel.clean(message));
    if (footer) parts.push(footer);
    if (spacing) parts.push("");
    let style = (ann && ann.style) || settings.style || D.style;
    if (!STYLES[String(style).toLowerCase()]) style = "announcement";
    const tpl = STYLES[String(style).toLowerCase()];
    return { text: tpl.replace("<message>", () => parts.join("\n")), style };
  }

  /** Draws one message into el as a chat box with notes underneath. */
  function render(el, message, ann, settings, samples) {
    const acts = [];
    const { text, style } = assemble(message, ann, settings);
    const filled = fill(expandPrefixes(text), samples || {});
    const r = toHtml(filled.text, acts);
    const notes = [];
    if (filled.used.length) notes.push("Placeholders: " + filled.used.map((u) => u.value == null ? `<code>%${esc(u.key)}%</code> <span class="warn-t">(no sample value; the plugin fills it in)</span>` : `<code>%${esc(u.key)}%</code> → ${esc(MC.plain(u.value))}`).join(" · "));
    if (r.unknownTags.length) notes.push(`<span class="warn-t">Shown as text (not a tag the preview knows): ${[...new Set(r.unknownTags)].slice(0, 5).map((t) => `<code>${esc(t)}</code>`).join(" ")}</span>`);
    if (/:[a-z0-9_-]+:/i.test(String(message).replace(/<(?:[^<>'"]|'[^']*'|"[^"]*")*>/g, " "))) notes.push("Glyphs like <code>:name:</code> come from your resource pack, so they show as their name here.");
    el.innerHTML = `<div class="chat" data-style="${esc(style)}">${r.html}</div>` + (notes.length ? `<div class="chat-notes">${notes.map((n) => `<p>${n}</p>`).join("")}</div>` : "");
    el._acts = acts;
  }

  /* ---------- Tooltip for <hover> and <click> ---------- */
  function clickText(c) {
    const v = c.value;
    switch (c.action) {
      case "open_url": return "Click: opens " + v;
      case "run_command": return "Click: runs " + v;
      case "suggest_command": return "Click: puts " + v + " in the chat box";
      case "copy_to_clipboard": return "Click: copies “" + v + "”";
      case "change_page": return "Click: turns to page " + v;
      default: return "Click: " + c.action + (v ? " " + v : "");
    }
  }
  function tipHtml(act) {
    let html = "";
    if (act.hover) {
      if (act.hover.action === "show_text") html += toHtml(act.hover.value, []).html;
      else html += `<div class="chat-line"><span style="color:#aaaaaa">${esc("Hover: " + act.hover.action.replace("show_", "shows ") + (act.hover.value ? " " + act.hover.value : ""))}</span></div>`;
    }
    if (act.click) html += `<div class="tip-click">${esc(clickText(act.click))}</div>`;
    return html;
  }
  /** Plain words for screen readers and the title of the element. */
  function tipPlain(act) {
    return [act.hover && act.hover.action === "show_text" ? MC.plain(act.hover.value) : act.hover ? "Hover: " + act.hover.action : "", act.click ? clickText(act.click) : ""].filter(Boolean).join(". ");
  }
  function bindTooltips(root, tip) {
    let current = null;
    const show = (span) => {
      const host = span.closest("[data-preview]");
      const act = host && host._acts && host._acts[Number(span.dataset.act)];
      if (!act) return;
      current = span;
      tip.innerHTML = tipHtml(act);
      tip.hidden = false;
      span.setAttribute("aria-describedby", tip.id);
      const r = span.getBoundingClientRect(), tw = tip.offsetWidth, th = tip.offsetHeight;
      const left = Math.max(8, Math.min(window.innerWidth - tw - 8, r.left));
      const top = r.top - th - 8 >= 8 ? r.top - th - 8 : Math.min(window.innerHeight - th - 8, r.bottom + 8);
      tip.style.left = left + "px"; tip.style.top = top + "px";
    };
    const hide = (span) => { if (span && current !== span) return; if (current) current.removeAttribute("aria-describedby"); current = null; tip.hidden = true; };
    root.addEventListener("mouseover", (e) => { const s = e.target.closest(".mm-act"); if (s) show(s); });
    root.addEventListener("mouseout", (e) => { const s = e.target.closest(".mm-act"); if (s && !s.contains(e.relatedTarget)) hide(s); });
    root.addEventListener("focusin", (e) => { const s = e.target.closest(".mm-act"); if (s) show(s); });
    root.addEventListener("focusout", (e) => { const s = e.target.closest(".mm-act"); if (s) hide(s); });
    document.addEventListener("keydown", (e) => { if (e.key === "Escape") hide(); });
    root.addEventListener("scroll", () => hide(), true);
  }

  window.AnnPreview = { render, toHtml, fill, assemble, bindTooltips, tipPlain, SAMPLES, EDITABLE, STYLES };
})();

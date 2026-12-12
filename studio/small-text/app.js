/* Small Text tool: converts as you type, copies with one click, previews the result in chat. */
(function () {
  "use strict";
  const S = window.STUDIO, T = window.SmallText;
  S.shell({ tool: "small-text" });
  const $ = (id) => document.getElementById(id);
  const input = $("input"), output = $("output");
  const state = { text: "", dir: "to", keep: true, caps: false, nums: false };

  // Colours and styles go on the normal text; the tags are kept when it is converted.
  $("fmtHost").innerHTML = S.Format.html({ label: "Format the input", placeholders: ["player_name", "rank", "level", "coins", "online_players"], newline: true });
  S.Format.bind($("fmtHost").firstElementChild, () => input);
  const save = S.autosaver("small-text:state", () => state);
  const convert = (text) => (state.dir === "to" ? T.toSmall(text, state) : T.toNormal(text));

  function update(persist) {
    state.text = input.value;
    output.value = convert(state.text);
    $("count").textContent = output.value ? [...output.value].length + " characters" : "";
    $("inTitle").textContent = state.dir === "to" ? "Input" : "ꜱᴍᴀʟʟ ᴛᴇxᴛ";
    $("outTitle").textContent = state.dir === "to" ? "ꜱᴍᴀʟʟ ᴛᴇxᴛ" : "Normal text";
    $("optCaps").disabled = $("optNums").disabled = $("optKeep").disabled = state.dir !== "to";
    drawChat();
    if (persist) {
      save();
      if (state.text.trim()) S.store.set("small-text:summary", { name: state.text.trim().slice(0, 24), detail: "Small Text", time: Date.now() });
    }
  }

  // The chat line, drawn with the same MiniMessage renderer and pixel font the other tools use.
  function drawChat() {
    const c = $("chat"), text = output.value.split("\n").filter((l) => l.trim());
    $("chatNone").hidden = text.length > 0;
    c.hidden = !text.length;
    if (!text.length || !window.MCText) return;
    const lines = text.slice(0, 8).map((l) => window.MCText.render(l, { alignment: "left", lineWidth: 320, background: "none", shadow: true }));
    const w = Math.max(...lines.map((l) => l.w)) + 6, h = lines.reduce((a, l) => a + l.h, 0) + 4;
    c.width = w; c.height = h;
    const ctx = c.getContext("2d");
    ctx.imageSmoothingEnabled = false;
    ctx.fillStyle = "rgba(0,0,0,.5)"; ctx.fillRect(0, 0, w, h);
    let y = 2;
    lines.forEach((l) => { ctx.drawImage(l.canvas, 3, y); y += l.h; });
    const scale = Math.max(1, Math.min(3, Math.floor((c.parentElement.clientWidth - 32) / w)));
    c.style.width = w * scale + "px"; c.style.height = h * scale + "px";
  }

  async function copy(text, what) {
    if (!text) return S.toast("Nothing to copy yet.", "bad");
    try { await navigator.clipboard.writeText(text); S.toast(what ? `Copied ${what}` : "Copied!"); }
    catch (e) { output.select(); S.toast("Press Ctrl+C to copy (the browser blocked the button).", "bad"); }
  }

  // Letter grid: each small letter with its normal one, click to copy.
  $("letters").innerHTML = Object.entries(T.SMALL).concat(Object.entries(T.NUMS)).map(([k, v]) =>
    `<button type="button" class="letter" data-ch="${S.esc(v)}" title="Copy ${S.esc(v)}"><b>${S.esc(v)}</b><span>${S.esc(k)}</span></button>`).join("");
  $("letters").addEventListener("click", (e) => { const b = e.target.closest(".letter"); if (b) copy(b.dataset.ch, b.dataset.ch); });

  document.querySelectorAll("[data-dir]").forEach((b) => b.addEventListener("click", () => {
    if (state.dir === b.dataset.dir) return;
    // Swapping direction carries the result over, so a pasted small text can be turned back.
    const result = output.value;
    state.dir = b.dataset.dir;
    document.querySelectorAll("[data-dir]").forEach((x) => { x.classList.toggle("on", x === b); x.setAttribute("aria-pressed", x === b); });
    if (result) input.value = result;
    update(true);
  }));
  [["optKeep", "keep"], ["optCaps", "caps"], ["optNums", "nums"]].forEach(([id, key]) =>
    $(id).addEventListener("change", (e) => { state[key] = e.target.checked; update(true); }));
  input.addEventListener("input", () => update(true));
  $("copy").addEventListener("click", () => copy(output.value));
  output.addEventListener("copy", () => S.toast("Copied!"));
  $("clear").addEventListener("click", () => { input.value = ""; update(true); input.focus(); });
  window.addEventListener("resize", drawChat);

  S.store.get("small-text:state").then((saved) => {
    if (saved) {
      Object.assign(state, saved);
      input.value = state.text || "";
      $("optKeep").checked = state.keep; $("optCaps").checked = state.caps; $("optNums").checked = state.nums;
      document.querySelectorAll("[data-dir]").forEach((x) => { const on = x.dataset.dir === state.dir; x.classList.toggle("on", on); x.setAttribute("aria-pressed", on); });
    }
    update(false);
  });
})();

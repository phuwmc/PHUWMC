// A real browser uses the Studio the way the owner does: signs in on the page, sees both servers online,
// changes the Patron prefix colour in the rank editor, publishes, and waits for each server to show Applied.
// Usage: node studio-browser.js <base url> <result file> <screenshot dir>
const { chromium } = require("playwright");
const fs = require("fs");

(async () => {
  const [base, out, shots] = process.argv.slice(2);
  const checks = {};
  const notes = [];
  const browser = await chromium.launch();
  const page = await browser.newPage({ viewport: { width: 1440, height: 900 } });
  page.on("pageerror", (e) => notes.push("page error: " + e));
  page.on("console", (m) => m.type() === "error" && notes.push("console: " + m.text()));
  const step = async (name, fn) => {
    try {
      checks[name] = (await fn()) !== false;
    } catch (e) {
      checks[name] = false;
      notes.push(name + ": " + String(e).split("\n")[0]);
    }
  };
  try {
    await page.goto(base + "/");
    await step("signInPageShown", () => page.getByRole("button", { name: "Sign in" }).waitFor({ timeout: 15000 }));
    await step("wrongPasswordRefused", async () => {
      await page.locator("#username").fill("owner");
      await page.locator("#password").fill("not-the-password-1");
      await page.getByRole("button", { name: "Sign in" }).click();
      await page.getByRole("alert").filter({ hasText: "not right" }).waitFor({ timeout: 15000 });
    });
    await step("signedIn", async () => {
      await page.locator("#password").fill("quiet-river-lamp-42");
      await page.getByRole("button", { name: "Sign in" }).click();
      await page.getByRole("heading", { name: "Dashboard" }).waitFor({ timeout: 15000 });
    });
    await step("bothServersOnline", async () => {
      for (const name of ["nano1", "nano2"]) {
        await page.locator("tr", { hasText: name }).filter({ hasText: "Online" }).waitFor({ timeout: 20000 });
      }
      await page.getByText(/Network connected · 2 of/).waitFor({ timeout: 10000 });
    });
    await page.screenshot({ path: shots + "/studio-dashboard.png" });
    await step("rankEditorOpens", async () => {
      await page.getByRole("link", { name: "Ranks and permissions" }).click();
      await page.getByRole("button", { name: /Patron/ }).click();
      await page.locator("#prefix-color").waitFor({ timeout: 15000 });
    });
    await step("publishDisabledUntilChanged", async () => page.getByRole("button", { name: "Publish to network" }).isDisabled());
    await step("changeMarkedUnpublished", async () => {
      await page.locator("#prefix-color").fill("#7AD9FF");
      await page.getByText("Unpublished changes").waitFor({ timeout: 5000 });
    });
    await step("publishedAndAppliedOnBoth", async () => {
      await page.getByRole("button", { name: "Publish to network" }).click();
      const status = page.locator("section", { hasText: "Publish status" });
      for (const name of ["nano1", "nano2"]) {
        await status.locator("div", { hasText: name }).filter({ hasText: "Applied" }).first().waitFor({ timeout: 45000 });
      }
    });
    await page.screenshot({ path: shots + "/studio-ranks.png" });
    // Any settings file through the Configuration centre: a number and a switch, published to both servers.
    await step("configurationPublishes", async () => {
      await page.getByRole("link", { name: "Configuration centre" }).first().click();
      await page.locator("#search-settings").fill("afk minutes");
      await page.getByRole("link", { name: /Auto AFK minutes/ }).first().click();
      await page.locator("#filter-settings").fill("");
      await page.locator('[id="s-auto-afk-minutes"]').fill("17");
      await page.keyboard.press("Enter");
      await page.locator('[id="s-skip-sleep-vote"]').click();
      await page.getByRole("button", { name: "Publish to network" }).click();
      const status = page.locator("section", { hasText: "Publish status" });
      for (const name of ["nano1", "nano2"]) {
        await status.locator("div", { hasText: name }).filter({ hasText: "Applied" }).first().waitFor({ timeout: 45000 });
      }
    });
    await page.screenshot({ path: shots + "/studio-configuration.png" });
    await step("earlierVersionComesBack", async () => {
      await page.getByRole("button", { name: "Bring back" }).first().click();
      await page.waitForFunction(() => document.getElementById("s-auto-afk-minutes")?.value !== "17", null, { timeout: 10000 });
      await page.getByRole("button", { name: "Discard" }).click();
      await page.getByRole("button", { name: "Discard changes" }).click();
      await page.waitForFunction(() => document.getElementById("s-auto-afk-minutes")?.value === "17", null, { timeout: 10000 });
    });
    await step("serverPageInStep", async () => {
      await page.getByRole("link", { name: "Servers", exact: true }).first().click();
      await page.getByRole("link", { name: /nano2/ }).click();
      await page.getByText(/All \d+ settings files are the network's version/).waitFor({ timeout: 25000 });
    });
    await page.screenshot({ path: shots + "/studio-server.png" });
    await step("searchOpensARank", async () => {
      await page.keyboard.press("Control+k");
      await page.getByPlaceholder("What do you want to change?").fill("guest");
      await page.getByRole("option", { name: "Guest", exact: true }).click({ timeout: 15000 }); // (results still arrive, so Enter could pick another)
      await page.getByRole("heading", { name: "Guest" }).waitFor({ timeout: 15000 });
    });
    // Announcements: written, confirmed, sent, and counted by both servers. Then an automatic message switched off for the network.
    await step("announcementSentFromThePage", async () => {
      await page.getByRole("link", { name: "Communication" }).first().click();
      await page.getByRole("button", { name: "Show the code" }).first().click(); // (the choice stays for the whole Studio)
      await page.locator("#b-body").fill("<gold>From the page</gold>");
      await page.getByRole("button", { name: "Send", exact: true }).click();
      await page.getByRole("alertdialog").getByRole("button", { name: "Send" }).click();
      for (const name of ["nano1", "nano2"]) await page.getByText(new RegExp(name + ": \\d+ players?")).first().waitFor({ timeout: 20000 });
    });
    await page.screenshot({ path: shots + "/studio-communication.png" });
    await step("automaticMessagePublishes", async () => {
      await page.getByRole("link", { name: "Automatic messages" }).click();
      await page.getByRole("switch").first().click();
      await page.getByRole("button", { name: "Publish to network" }).click();
      const status = page.locator("section", { hasText: "Publish status" });
      for (const name of ["nano1", "nano2"]) await status.locator("div", { hasText: name }).filter({ hasText: "Applied" }).first().waitFor({ timeout: 45000 });
    });
    await step("moderationPageOpens", async () => {
      await page.getByRole("link", { name: "Moderation" }).first().click();
      await page.getByText(/Open reports \(\d+\)/).waitFor({ timeout: 15000 });
      await page.getByText("Cara").first().waitFor({ timeout: 5000 });
    });
    await page.screenshot({ path: shots + "/studio-moderation.png" });
    await step("economyPageOpens", async () => {
      await page.getByRole("link", { name: "Economy" }).first().click();
      await page.getByText("Coins in circulation").waitFor({ timeout: 15000 });
      await page.getByText("Ana").first().waitFor({ timeout: 5000 });
    });
    await page.screenshot({ path: shots + "/studio-economy.png" });
    await step("minigamesPageOpens", async () => {
      await page.getByRole("link", { name: "Minigames" }).first().click();
      await page.getByText("Waiting for players").waitFor({ timeout: 15000 });
      await page.getByRole("switch", { name: "Play pillars" }).waitFor({ timeout: 10000 });
      if (!(await page.getByRole("button", { name: "Stop session" }).isDisabled())) throw new Error("Stop is offered with no session");
    });
    await page.screenshot({ path: shots + "/studio-minigames.png" });
    await step("ranksAndTagsOpen", async () => {
      await page.goto(base + "/#/tags");
      await page.locator('[data-tag="event-og"] img').waitFor({ timeout: 15000 });
      const n = await page.evaluate(() => ({ pictures: document.images.length, broken: [...document.images].filter((i) => !i.naturalWidth).length, games: document.querySelectorAll("[data-game]").length,
        ranks: document.querySelectorAll("[data-rank] img").length, usual: document.body.innerText.includes("usual settings") }));
      await page.getByLabel("Tag 1").selectOption("event-christmas");
      const chosen = await page.locator('[data-look="chat"] > div').first().locator('img[alt="Christmas"]').count();
      await page.getByRole("button", { name: "Without it" }).click();
      const words = await page.locator('[data-look="chat"]').innerText();
      notes.push("ranks and tags: " + JSON.stringify({ ...n, chosen, words }));
      return n.broken === 0 && n.games === 19 && n.ranks === 8 && !n.usual && chosen === 1 && words.includes("Christmas");
    });
    await step("tagGiven", async () => {
      const who = (await page.evaluate(() => fetch("/api/players?q=").then((r) => r.json()))).players[0];
      await page.goto(base + "/#/tags");
      await page.locator('[data-tag="special-bt"]').click();
      await page.locator("#tag-give").fill(who.name);
      await page.getByRole("button", { name: "Give to " + who.name, exact: true }).click();
      await page.getByRole("button", { name: "Take it from " + who.name, exact: true }).waitFor({ timeout: 10000 });
      await page.goto(base + "/#/players/" + who.uuid);
      await page.getByRole("tab", { name: "Tags" }).click();
      const row = page.locator('[data-player-tag="special-bt"]');
      await row.getByText("Shown", { exact: true }).waitFor({ timeout: 15000 });
      await page.screenshot({ path: shots + "/studio-player-tags.png" });
      await row.getByRole("button", { name: "Take away" }).click();
      await page.getByRole("button", { name: "Take it away" }).click();
      await row.getByRole("button", { name: "Give", exact: true }).waitFor({ timeout: 10000 });
      return true;
    });
    // Making things easier: a tag, taking a change back, a game's own page, a message, a theme, the search and the favourites.
    const publish = async (button = "Publish to network") => { await page.getByRole("button", { name: button }).click(); };
    const applied = async () => { for (const name of ["nano1", "nano2"]) await page.locator("section", { hasText: "Publish status" }).locator("div", { hasText: name }).filter({ hasText: "Applied" }).first().waitFor({ timeout: 45000 }); };
    const settings = (path) => page.evaluate((p) => fetch("/api/file?path=" + p).then((r) => r.json()).then((r) => r.content), path);
    await step("tagMade", async () => {
      await page.goto(base + "/#/tags");
      await page.getByRole("button", { name: "New tag" }).click();
      await page.locator("#tag-name").fill("Lunar New Year");
      await page.locator("#tag-from").selectOption("2"); await page.getByLabel("First day, month").selectOption("2");
      await page.locator("#tag-until").selectOption("9"); await page.getByLabel("Last day, month").selectOption("2");
      await page.getByRole("button", { name: "Add the tag" }).click();
      await page.locator('[data-tag="event-lunar-new-year"]').waitFor({ timeout: 5000 });
      await publish(); await applied();
      return /lunar-new-year:[\s\S]*played-from: "02-02"/.test(await settings("cosmetics.yml"));
    });
    await page.screenshot({ path: shots + "/studio-tags.png" });
    await step("changeUndone", async () => {
      await page.goto(base + "/#/audit");
      await page.getByRole("button", { name: /Cosmetics.*What changed/ }).first().click();
      await page.getByText("Lunar New Year").first().waitFor({ timeout: 10000 });
      await page.screenshot({ path: shots + "/studio-undo.png" });
      await page.getByRole("button", { name: "Undo this change" }).click();
      await page.getByRole("alertdialog").getByRole("button", { name: "Undo it now" }).click();
      await page.getByText("undone, and sent to the servers").waitFor({ timeout: 10000 });
      return !/lunar/.test(await settings("cosmetics.yml"));
    });
    await step("gamePagePublishes", async () => {
      await page.goto(base + "/#/minigames/sumo");
      await page.locator('[id="s-games.sumo.rewards.win.coins"]').fill("26"); await page.keyboard.press("Enter");
      await page.locator('[id="s-knockback.horizontal"]').fill("1.05"); await page.keyboard.press("Enter");
      await publish();
      await page.waitForFunction(() => [...document.querySelectorAll("section")].filter((s) => /Publish status/.test(s.innerText) && (s.innerText.match(/Applied/g) || []).length >= 2).length === 2, null, { timeout: 60000 });
      return (await settings("minigames.yml")).includes("win: {coins: 26, xp: 100}") && /horizontal: 1.05/.test(await settings("games/sumo.yml"));
    });
    await page.screenshot({ path: shots + "/studio-game.png" });
    await step("messagePublishes", async () => {
      await page.goto(base + "/#/communication/messages");
      await page.locator("#m-search").fill("not online");
      await page.locator('[data-message="player-not-online"]').click();
      await page.locator("#m-player-not-online").fill("<red><white><input></white> is away.");
      // The same text by clicking on it: other words in gold, then back to the code for the next checks.
      await page.getByRole("button", { name: "Show the code" }).click();
      await page.getByRole("button", { name: "Change is away.", exact: true }).click();
      await page.locator("#m-player-not-online-words").fill(" has left.");
      await page.getByRole("button", { name: "Colour gold" }).click();
      await page.screenshot({ path: shots + "/studio-message.png" });
      await page.getByRole("button", { name: "Show the code" }).click();
      const code = await page.locator("#m-player-not-online").inputValue();
      if (code !== "<red><white><input></white><gold> has left.</gold>") throw new Error("the code is " + code);
      await page.locator('[data-message="player-not-online"]').getByText("changed").waitFor({ timeout: 5000 });
      await publish(); await applied();
    });
    await step("themeSwitches", async () => {
      await page.goto(base + "/#/appearance/themes");
      await page.locator("#t-name").fill("Normal"); await page.getByRole("button", { name: "Save as a theme" }).click();
      await page.locator('section[aria-label="Normal"]').getByText("On now").first().waitFor({ timeout: 10000 });
      await page.getByRole("button", { name: "Christmas", exact: true }).click(); await page.getByRole("button", { name: "Save as a theme" }).click();
      const xmas = page.locator('section[aria-label="Christmas"]');
      await xmas.getByRole("button", { name: "Switch on" }).click();
      await page.getByRole("alertdialog").getByRole("button", { name: "Switch it on" }).click();
      await xmas.getByText("On now").first().waitFor({ timeout: 10000 });
      await page.screenshot({ path: shots + "/studio-themes.png" });
      return /primary: "#E5484D"/.test(await settings("branding.yml"));
    });
    await step("searchFindsBySense", async () => {
      await page.keyboard.press("Control+k");
      await page.getByPlaceholder("What do you want to change?").fill("coins for winning");
      await page.getByRole("option", { name: /Sumo \/ Rewards \/ Win \/ Coins/ }).click({ timeout: 15000 });
      await page.getByRole("heading", { name: "Sumo" }).waitFor({ timeout: 5000 });
      await page.getByRole("button", { name: "Keep this page on the Dashboard" }).click();
      await page.getByRole("button", { name: "Take this page off the Dashboard" }).waitFor({ timeout: 5000 });
      await page.goto(base + "/#/dashboard");
      await page.getByRole("main").getByRole("link", { name: "Sumo" }).waitFor({ timeout: 10000 });
    });
    await step("newPagesOpen", async () => {
      for (const [link, text] of [["Analytics", "Busiest hour"], ["Events", "Game nights on Discord"], ["Servers", "PHUWMC updates"], ["Resource pack", "For players"], ["Public leaderboard", "What everyone can see"], ["Backups", "Copies of the network's database"], ["Discord", "Linked accounts (0)"]]) {
        await page.getByRole("link", { name: link, exact: true }).first().click();
        await page.getByText(text).first().waitFor({ timeout: 15000 });
      }
      await page.getByRole("link", { name: "Communication" }).first().click();
      await page.getByRole("link", { name: "Live chat" }).click();
      await page.getByRole("log").waitFor({ timeout: 10000 });
      await page.waitForTimeout(1500);
      if (await page.getByRole("alert").count()) throw new Error("an error is shown: " + (await page.getByRole("alert").first().textContent()));
    });
    // The game's own letters and items, fetched from Mojang by the Studio.
    await step("minecraftPictures", async () => {
      await page.goto(base + "/#/appearance/menus");
      await page.waitForFunction(() => document.documentElement.hasAttribute("data-minecraft"), null, { timeout: 90000 });
      await page.locator('[aria-label="Menu preview"] img').first().waitFor({ timeout: 15000 });
      await page.waitForTimeout(1500);
      await page.screenshot({ path: shots + "/studio-menus.png" });
    });
    await step("appearancePublishes", async () => {
      await page.getByRole("link", { name: "Appearance", exact: true }).first().click();
      await page.getByRole("button", { name: "A win" }).waitFor({ timeout: 15000 });
      await page.getByRole("navigation", { name: "Appearance" }).getByRole("link", { name: "Tab list" }).click();
      const footer = page.locator("#t-footer");
      await footer.waitFor({ timeout: 15000 });
      await footer.fill((await footer.inputValue()) + "\n<gray>From the Studio");
      await page.getByLabel("Tab list preview").getByText("From the Studio").waitFor({ timeout: 5000 });
      await page.screenshot({ path: shots + "/studio-appearance.png" });
      await page.getByRole("button", { name: "Publish to network" }).click();
      for (const name of ["nano1", "nano2"]) await page.locator("div", { hasText: name }).filter({ hasText: "Applied" }).last().waitFor({ timeout: 45000 });
      for (const tab of ["Sidebar", "Server list", "Colours", "Moments", "Menus"]) { await page.getByRole("navigation", { name: "Appearance" }).getByRole("link", { name: tab }).click(); await page.waitForTimeout(1200); if (await page.getByRole("alert").count()) throw new Error(tab + ": " + (await page.getByRole("alert").first().textContent())); }
      await page.getByLabel("Menu preview").waitFor({ timeout: 5000 });
    });
    // The editor of every settings file: what is typed is published, and a mistake is marked and can't be.
    await step("textEditor", async () => {
      await page.goto(base + "/#/configuration/afk.yml?text");
      const box = page.getByLabel("afk.yml", { exact: true });
      await box.waitFor({ timeout: 15000 });
      await box.focus();
      await page.keyboard.press("Control+Home");
      await page.keyboard.type("bad: [1\n");
      await page.getByText("There is a mistake").waitFor({ timeout: 5000 });
      if (!(await page.getByRole("button", { name: "Publish to network" }).isDisabled())) throw new Error("a file with a mistake can be published");
      for (let i = 0; i < 9; i++) await page.keyboard.press("Backspace");
      await page.keyboard.type("# typed in the editor\n");
      await page.getByText("No mistakes").waitFor({ timeout: 5000 });
      await page.screenshot({ path: shots + "/studio-editor.png" });
      await page.getByRole("button", { name: "Publish to network" }).click();
      for (const name of ["nano1", "nano2"]) await page.locator("div", { hasText: name }).filter({ hasText: "Applied" }).last().waitFor({ timeout: 45000 });
    });
    await step("auditLogShowsThePublish", async () => {
      await page.getByRole("link", { name: "Audit log and undo", exact: true }).first().click();
      await page.getByText("Settings published").first().waitFor({ timeout: 15000 });
    });
    await step("signOutReturnsToSignIn", async () => {
      await page.getByRole("button", { name: "Sign out" }).click();
      await page.getByRole("button", { name: "Sign in" }).waitFor({ timeout: 15000 });
    });
  } finally {
    fs.writeFileSync(out, JSON.stringify({ checks, notes }, null, 2));
    await browser.close();
  }
})();

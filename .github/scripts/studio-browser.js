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
      await page.getByPlaceholder("Go to a page, a rank or a settings file").fill("guest");
      await page.getByRole("option", { name: "Guest" }).waitFor({ timeout: 15000 });
      await page.keyboard.press("Enter");
      await page.getByRole("heading", { name: "Guest" }).waitFor({ timeout: 5000 });
    });
    // Announcements: written, confirmed, sent, and counted by both servers. Then an automatic message switched off for the network.
    await step("announcementSentFromThePage", async () => {
      await page.getByRole("link", { name: "Communication" }).first().click();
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
    await step("appearancePublishes", async () => {
      await page.getByRole("link", { name: "Appearance", exact: true }).first().click();
      const footer = page.locator("#t-footer");
      await footer.waitFor({ timeout: 15000 });
      await footer.fill((await footer.inputValue()) + "\n<gray>From the Studio");
      await page.getByLabel("Tab list preview").getByText("From the Studio").waitFor({ timeout: 5000 });
      await page.screenshot({ path: shots + "/studio-appearance.png" });
      await page.getByRole("button", { name: "Publish to network" }).click();
      for (const name of ["nano1", "nano2"]) await page.locator("div", { hasText: name }).filter({ hasText: "Applied" }).last().waitFor({ timeout: 45000 });
      for (const tab of ["Sidebar", "Server list", "Menus"]) { await page.getByRole("navigation", { name: "Appearance" }).getByRole("link", { name: tab }).click(); await page.waitForTimeout(1200); if (await page.getByRole("alert").count()) throw new Error(tab + ": " + (await page.getByRole("alert").first().textContent())); }
      await page.getByLabel("Menu preview").waitFor({ timeout: 5000 });
    });
    await step("auditLogShowsThePublish", async () => {
      await page.getByRole("link", { name: "Audit log", exact: true }).first().click();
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

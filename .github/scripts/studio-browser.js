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
    await step("searchOpensARank", async () => {
      await page.keyboard.press("Control+k");
      await page.getByPlaceholder("Go to a page or a rank").fill("guest");
      await page.getByRole("option", { name: "Guest" }).waitFor({ timeout: 15000 });
      await page.keyboard.press("Enter");
      await page.getByRole("heading", { name: "Guest" }).waitFor({ timeout: 5000 });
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

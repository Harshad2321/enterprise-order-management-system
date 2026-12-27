import { chromium } from "playwright";
import assert from "node:assert/strict";
const browser = await chromium.launch({ channel: process.env.BROWSER_CHANNEL });
const p = await browser.newPage({ viewport: { width: 1440, height: 1000 } });
const errors = [];
p.on("pageerror", (e) => errors.push(e.message));
p.setDefaultTimeout(6500);
const click = (name) =>
  p.getByRole("button", { name, exact: true }).first().click();
const input = (name, v) => p.locator('[name="' + name + '"]').fill(v);
const confirm = async () => {
  await click("Confirm");
  await p.locator("dialog").waitFor({ state: "hidden" });
};
const step = async (name, qty) => {
  await click(name);
  if (qty) await input("qty", qty);
  await confirm();
};
const capture = async (name) => {
  if (process.env.SCREENSHOTS)
    await p.screenshot({ path: "docs/" + name + ".png", fullPage: true });
};
try {
  await p.goto("http://127.0.0.1:" + process.env.PORT);
  await capture("login");
  await input("email", "admin@meridian.example");
  await input("password", process.env.ADMIN_PASSWORD);
  await click("Sign in");
  await p.locator(".bars").waitFor();
  await capture("overview");
  for (const width of [390, 768, 1024, 1280]) {
    await p.setViewportSize({ width, height: 844 });
    assert(
      await p.evaluate(
        () => document.documentElement.scrollWidth <= innerWidth,
      ),
    );
    if (width === 390) await capture("mobile");
  }
  await p.setViewportSize({ width: 1440, height: 1000 });
  await click("More");
  await click("Exceptions");
  await p.getByRole("heading", { name: "Exceptions" }).waitFor();
  await click("Overview");
  await click("Open queue");
  await p.getByRole("heading", { name: "Fulfillment" }).waitFor();
  await click("Inventory");
  await p.locator("tbody").waitFor();
  await capture("inventory");
  await click("Orders");
  await click("New order");
  await input("address", "Example dispatch desk, Pune");
  await p.locator("[name=sku0]").selectOption("MR-101");
  await input("qty0", "2");
  await confirm();
  await step("Pay");
  await p.getByText("Paid", { exact: true }).first().waitFor();
  await step("Ship", "1");
  await p.getByText("Partial", { exact: true }).first().waitFor();
  await capture("order");
  await step("Ship", "1");
  await step("Exception");
  await step("Resume");
  await step("Deliver");
  await step("Deliver");
  await click("Return");
  await input("qty", "1");
  await input("note", "Test receipt");
  await confirm();
  await step("Approve");
  await step("Receive");
  await p.locator(".badge.REFUNDED").waitFor();
  await p.setViewportSize({ width: 390, height: 844 });
  await click("Menu");
  await click("Payments");
  await p.locator("tbody").waitFor();
  assert(
    await p.evaluate(() => document.documentElement.scrollWidth <= innerWidth),
  );
  await click("Menu");
  await click("Log out");
  await p.getByRole("button", { name: "Sign in", exact: true }).waitFor();
  assert.deepEqual(errors, []);
  console.log(
    "Browser lifecycle, exception, partial refund, mobile navigation and logout passed",
  );
} catch (e) {
  console.log((await p.locator("body").innerText()).slice(-750), errors);
  throw e;
} finally {
  await browser.close();
}

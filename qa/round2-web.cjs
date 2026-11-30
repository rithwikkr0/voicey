const assert = require("node:assert/strict");
const path = require("node:path");
const fs = require("node:fs");
const { chromium } = require(process.env.VOICEY_PLAYWRIGHT || "playwright");
const origin = process.env.VOICEY_URL || "http://localhost:3000";
const sample = path.resolve(process.argv[2] || "");
const output = path.resolve(process.argv[3] || "build/round2/web-qa");
assert(fs.existsSync(sample), "Pass a short, spoken WAV fixture as the first argument.");
fs.mkdirSync(output, { recursive: true });

async function run() {
  const browser = await chromium.launch({
    executablePath: process.env.VOICEY_CHROMIUM || undefined,
    args: ["--use-fake-device-for-media-stream", "--use-file-for-fake-audio-capture=" + sample + "%noloop"],
  });
  try {
    const context = await browser.newContext({ viewport: { width: 428, height: 932 }, permissions: ["microphone"] });
    const page = await context.newPage();
    const errors = [];
    page.on("pageerror", (error) => errors.push(error.message));
    await page.goto(origin);
    await page.getByText("Vosk · English · local server").waitFor();
    await page.screenshot({ path: path.join(output, "01-home.png") });
    console.log("PASS Compose serves the Voicey main screen and ready Vosk status");

    await page.getByRole("button", { name: "Start microphone" }).click();
    await page.getByText("Microphone allowed. Recording", { exact: false }).waitFor();
    await page.screenshot({ path: path.join(output, "02-recording.png") });
    await page.waitForTimeout(5800);
    const recognition = page.waitForResponse((response) => response.url().endsWith("/api/transcribe"));
    await page.getByRole("button", { name: "Stop and transcribe" }).click();
    const reply = await recognition;
    assert.equal(reply.status(), 200);
    const draft = page.getByRole("textbox", { name: "Editable message draft" });
    await page.getByText("Transcribed from microphone with Vosk", { exact: false }).waitFor();
    assert.match(await draft.inputValue(), /will send (?:the )?photos tomorrow/i);
    await page.screenshot({ path: path.join(output, "03-transcript.png") });
    console.log("PASS Browser microphone path transcribed the injected synthetic speech via the live Vosk server");

    await draft.fill("I'm excited! I'll send the edited photos tomorrow.");
    await page.getByRole("button", { name: "Find reminder" }).click();
    assert.equal(await page.getByLabel("Task", { exact: true }).inputValue(), "Send the edited photos");
    assert.equal(await page.getByLabel("Time", { exact: true }).inputValue(), "");
    assert(await page.getByText("No confirmed reminders.").isVisible());
    await page.screenshot({ path: path.join(output, "04-confirmation.png"), fullPage: true });
    await page.getByRole("button", { name: "Dismiss", exact: true }).click();
    assert(await page.getByText("No confirmed reminders.").isVisible());
    await page.getByRole("button", { name: "Find reminder" }).click();
    await page.getByLabel("Time", { exact: true }).fill("15:30");
    await page.getByRole("button", { name: "Confirm reminder", exact: true }).click();
    assert.match(await page.locator("#reminder-log").innerText(), /Send the edited photos/);
    await page.getByRole("button", { name: "Send in demo" }).click();
    assert.match(await page.locator("#chat-log").innerText(), /I'll send the edited photos tomorrow/);
    await page.screenshot({ path: path.join(output, "05-confirmed-and-sent.png"), fullPage: true });
    console.log("PASS Editable draft, dismiss without saving, explicit reminder confirmation, and local demo send");

    await draft.fill("Keep this draft");
    await page.getByRole("button", { name: "Start microphone" }).click();
    await page.getByText("Microphone allowed. Recording", { exact: false }).waitFor();
    await page.getByRole("button", { name: "Cancel", exact: true }).click();
    await page.getByText("Canceled. Microphone off.").waitFor();
    assert.equal(await draft.inputValue(), "Keep this draft");
    console.log("PASS Cancel discards the recording and preserves the draft");

    await context.clearPermissions();
    const direct = await context.newCDPSession(page);
    await direct.send("Browser.setPermission", {
      permission: { name: "microphone" }, setting: "denied", origin,
    });
    await page.getByRole("button", { name: "Start microphone" }).click();
    await page.getByText("Microphone permission was denied or blocked", { exact: false }).waitFor();
    assert.equal(await draft.inputValue(), "Keep this draft");
    await page.screenshot({ path: path.join(output, "06-mic-denial.png") });
    console.log("PASS Denied microphone leaves the existing draft editable");

    const invalid = await context.request.post(origin + "/api/transcribe", {
      headers: { "Content-Type": "audio/wav" }, data: Buffer.from("invalid wav content"),
    });
    assert.equal(invalid.status(), 400);
    assert.match((await invalid.json()).error, /read that audio/);
    assert.deepEqual(errors, []);
    console.log("PASS Invalid audio returns a truthful error and the browser raised no page errors");
  } finally {
    await browser.close();
  }
}

run().catch((error) => {
  console.error(error);
  process.exitCode = 1;
});

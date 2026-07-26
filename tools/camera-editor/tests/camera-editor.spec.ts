import { expect, test } from "@playwright/test";

const definition = `
schema-version: 2
constraints:
  minimum-subject-distance: 1
  maximum-subject-distance: 30
  collision-clearance: 0.4
  maximum-move-per-tick: 10
  maximum-yaw-per-tick: 180
  lock-side: true
shots:
  active:
    beats: [ESTABLISH]
    preferred-ticks: 20
    position: { anchor: FIGHT_MIDPOINT, sampling: SHOT_START, role: PRIMARY }
    look-at: { anchor: FIGHT_MIDPOINT, sampling: LIVE, role: PRIMARY }
    axis-sampling: SHOT_START
    follow: { lag-ticks: 0, smoothing: 1, dead-zone: 0, max-speed: 10, max-acceleration: 10 }
    keyframes:
      - { time: 0, position: { forward: -5, right: 2, up: 2 } }
      - { time: 1, position: { forward: -5, right: 2, up: 2 } }
  editable:
    beats: [EXCHANGE]
    preferred-ticks: 20
    position: { anchor: FIGHT_MIDPOINT, sampling: LIVE, role: PRIMARY }
    look-at: { anchor: FIGHT_MIDPOINT, sampling: LIVE, role: PRIMARY }
    axis-sampling: SHOT_START
    follow: { lag-ticks: 0, smoothing: 1, dead-zone: 0, max-speed: 10, max-acceleration: 10 }
    keyframes:
      - { time: 0, position: { forward: -5, right: 2, up: 2 } }
      - { time: 1, position: { forward: 5, right: -2, up: 2 } }
sequences:
  MELEE: [{ beat: ESTABLISH, candidates: [{ shot: active, weight: 1 }] }]
  RANGED: [{ beat: ESTABLISH, candidates: [{ shot: active, weight: 1 }] }]
  COMBO: [{ beat: ESTABLISH, candidates: [{ shot: active, weight: 1 }] }]
  FINISHER: [{ beat: ESTABLISH, candidates: [{ shot: active, weight: 1 }] }]
`;

const samples = Array.from({ length: 40 }, (_, tick) =>
  [tick, tick * .5, 64 + (tick % 2 === 0 ? -2 : 2), 0, 0, 0]);
const replay = {
  schemaVersion: 1,
  replayId: "moving",
  durationTicks: 40,
  selection: { status: "SELECTED", startTick: 0, endTick: 40, focusTick: 20 },
  roles: { attacker: "a", defender: "b" },
  players: [
    { id: "a", samples },
    { id: "b", samples: samples.map(value => [value[0], value[1] + 6, value[2], value[3] + 2, 0, 0]) }
  ],
  events: [{ tick: 20, type: "HURT", subject: "b", magnitude: 1 }]
};

test.beforeEach(async ({ page }) => {
  await page.route("**/api/definition", route => route.fulfill({
    contentType: "application/json",
    body: JSON.stringify({ text: definition, revision: "test" })
  }));
  await page.route("**/api/replays", route => route.fulfill({
    contentType: "application/json",
    body: JSON.stringify(["moving.json"])
  }));
  await page.route("**/api/replays/moving.json", route => route.fulfill({
    contentType: "application/json",
    body: JSON.stringify(replay)
  }));
  await page.goto("/");
  await expect(page.locator("#cameraPreview")).toHaveAttribute("data-shot", "active");
});

test("selecting a rig switches the Web preview to that shot", async ({ page }) => {
  await page.locator("#shotSelect").selectOption("editable");

  await expect(page.locator("#previewMode")).toHaveValue("shot");
  await expect(page.locator("#cameraPreview")).toHaveAttribute("data-shot", "editable");
  await expect(page.locator("#previewHint")).toContainText("Inspector changes are shown immediately");
});

test("MaxSpeed limits camera movement in the Web preview", async ({ page }) => {
  await page.locator("#shotSelect").selectOption("editable");
  // Test ordinary tracking independently from the group-framing safety constraint.
  await page.locator("#positionAnchor").selectOption("SUBJECT");
  await page.locator("#lookAnchor").selectOption("SUBJECT");

  const displacement = async (speed: string) => {
    await page.locator("#maxSpeed").fill(speed);
    await page.locator("#maxSpeed").blur();
    await page.locator("#timeline").fill("0");
    const start = Number(await page.locator("#cameraPreview").getAttribute("data-x"));
    await page.locator("#timeline").fill("20");
    const end = Number(await page.locator("#cameraPreview").getAttribute("data-x"));
    return Math.abs(end - start);
  };

  const fast = await displacement("10");
  const slow = await displacement("0.01");
  expect(fast).toBeGreaterThan(2);
  expect(slow).toBeLessThan(.21);
  expect(slow).toBeLessThan(fast / 10);
});

test("MaxSpeed also smooths vertical look-at movement", async ({ page }) => {
  await page.locator("#shotSelect").selectOption("editable");
  await page.locator("#maxSpeed").fill("0.01");
  await page.locator("#maxSpeed").blur();

  await page.locator("#timeline").fill("0");
  const start = Number(await page.locator("#cameraPreview").getAttribute("data-look-y"));
  await page.locator("#timeline").fill("20");
  const end = Number(await page.locator("#cameraPreview").getAttribute("data-look-y"));

  expect(Math.abs(end - start)).toBeLessThanOrEqual(.201);
});

test("a midpoint group shot stays wide enough for two separated fighters", async ({ page }) => {
  await page.locator("#shotSelect").selectOption("editable");
  await page.locator("#timeline").fill("20");

  const panel = page.locator("#cameraPreview");
  const camera = await panel.evaluate(element => ({
    x: Number((element as HTMLElement).dataset.x),
    y: Number((element as HTMLElement).dataset.y),
    z: Number((element as HTMLElement).dataset.z),
    lookX: Number((element as HTMLElement).dataset.lookX),
    lookY: Number((element as HTMLElement).dataset.lookY),
    lookZ: Number((element as HTMLElement).dataset.lookZ)
  }));
  const cameraDistance = Math.hypot(
    camera.x-camera.lookX, camera.y-camera.lookY, camera.z-camera.lookZ);

  const tick = 20;
  const centers = replay.players.map(player => {
    const value = player.samples[tick];
    return { x: value[1], y: value[2] + .9, z: value[3] };
  });
  const radius = Math.max(...centers.map(center => Math.hypot(
    center.x-camera.lookX, center.y-camera.lookY, center.z-camera.lookZ))) + 1.05;
  const required = radius / Math.sin(55 * Math.PI / 360) * 1.12;
  expect(cameraDistance).toBeGreaterThanOrEqual(required - .01);
});

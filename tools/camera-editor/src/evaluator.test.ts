import { describe, expect, it } from "vitest";
import { evaluateShot } from "./evaluator";
import type { ReplayPreview, ReplaySample, Shot } from "./types";

const replay: ReplayPreview = {
  schemaVersion: 1,
  replayId: "moving",
  durationTicks: 4,
  selection: { status: "SELECTED", startTick: 0, endTick: 4, focusTick: 2 },
  roles: { attacker: "a", defender: "b" },
  players: [
    { id: "a", samples: [[0,0,64,0,0,0], [1,1,64,0,0,0], [2,2,64,0,0,0], [3,3,64,0,0,0]] },
    { id: "b", samples: [[0,6,64,0,0,0], [1,6,64,1,0,0], [2,6,64,2,0,0], [3,6,64,3,0,0]] }
  ],
  events: [{ tick: 2, type: "HURT", subject: "b", magnitude: 1 }]
};

function shot(positionSampling: "LIVE" | "SHOT_START"): Shot {
  return {
    beats: ["ESTABLISH"],
    "preferred-ticks": 4,
    position: { anchor: "FIGHT_MIDPOINT", sampling: positionSampling, role: "PRIMARY" },
    "look-at": { anchor: "SUBJECT", sampling: "LIVE", role: "DEFENDER" },
    "axis-sampling": "SHOT_START",
    follow: { "lag-ticks": 0, smoothing: 1, "dead-zone": 0, "max-speed": 100, "max-acceleration": 100 },
    keyframes: [
      { time: 0, position: { forward: -5, right: 2, up: 2 }, look: { forward: 0, right: 0, up: 1 } },
      { time: 1, position: { forward: -5, right: 2, up: 2 }, look: { forward: 0, right: 0, up: 1 } }
    ]
  };
}

describe("procedural camera evaluator", () => {
  it("keeps a SHOT_START position fixed while aiming at a moving subject", () => {
    const result = evaluateShot("fixed", "ESTABLISH", shot("SHOT_START"), replay);
    expect(result.samples[0].x).toBeCloseTo(result.samples[3].x);
    expect(result.samples[0].z).toBeCloseTo(result.samples[3].z);
    expect(result.samples[0].yaw).not.toBeCloseTo(result.samples[3].yaw);
  });

  it("moves a LIVE midpoint rig with the fighters", () => {
    const result = evaluateShot("follow", "ESTABLISH", shot("LIVE"), replay);
    expect(result.samples[3].x).toBeGreaterThan(result.samples[0].x);
    expect(result.samples[3].z).toBeGreaterThan(result.samples[0].z);
  });

  it("applies MaxSpeed to the look-at target as well as camera position", () => {
    const bobbing: ReplayPreview = structuredClone(replay);
    bobbing.players[1].samples = [
      [0,6,64,0,0,0], [1,6,70,1,0,0], [2,6,62,2,0,0], [3,6,72,3,0,0]
    ];
    const rig = shot("LIVE");
    rig.follow.smoothing = 1;
    rig.follow["max-speed"] = .01;

    const result = evaluateShot("smooth-look", "ESTABLISH", rig, bobbing);
    for (let index = 1; index < result.samples.length; index++) {
      const before = result.samples[index - 1].lookAt;
      const after = result.samples[index].lookAt;
      expect(Math.hypot(after.x-before.x, after.y-before.y, after.z-before.z)).toBeLessThanOrEqual(.010001);
    }
  });

  it("dollies a midpoint group shot back far enough to frame both fighters", () => {
    const separated: ReplayPreview = structuredClone(replay);
    separated.players[0].samples = separated.players[0].samples.map((value, tick) =>
      [tick, -20, value[2], 0, 0, 0]);
    separated.players[1].samples = separated.players[1].samples.map((value, tick) =>
      [tick, 20, value[2], 0, 0, 0]);
    const rig = shot("LIVE");
    rig["look-at"].anchor = "FIGHT_MIDPOINT";
    rig.follow["max-speed"] = .01;

    const result = evaluateShot("two-shot", "EXCHANGE", rig, separated);
    for (const value of result.samples) {
      const cameraDistance = Math.hypot(
        value.x-value.lookAt.x, value.y-value.lookAt.y, value.z-value.lookAt.z);
      const subjectRadius = Math.max(
        Math.hypot(-20-value.lookAt.x, 64.9-value.lookAt.y, -value.lookAt.z),
        Math.hypot(20-value.lookAt.x, 64.9-value.lookAt.y, -value.lookAt.z)
      ) + 1.05;
      const required = subjectRadius / Math.sin(55 * Math.PI / 360) * 1.12;
      expect(cameraDistance).toBeGreaterThanOrEqual(required - .0001);
    }
  });

  it("limits acceleration when a live target changes speed abruptly", () => {
    const abrupt: ReplayPreview = structuredClone(replay);
    abrupt.durationTicks = 8;
    abrupt.selection.endTick = 8;
    abrupt.players[0].samples = Array.from({ length: 8 }, (_, tick) =>
      [tick, tick < 3 ? 0 : 20, 64, 0, 0, 0]);
    abrupt.players[1].samples = abrupt.players[0].samples.map(value => [...value] as ReplaySample);
    const rig = shot("LIVE");
    rig.position.anchor = "SUBJECT";
    rig["look-at"].anchor = "SUBJECT";
    rig.follow["max-speed"] = 10;
    rig.follow["max-acceleration"] = .05;

    const result = evaluateShot("acceleration", "EXCHANGE", rig, abrupt);
    const velocities = result.samples.slice(1).map((value, index) => ({
      x: value.x-result.samples[index].x,
      y: value.y-result.samples[index].y,
      z: value.z-result.samples[index].z
    }));
    for (let index = 1; index < velocities.length; index++) {
      const before = velocities[index-1], after = velocities[index];
      expect(Math.hypot(after.x-before.x, after.y-before.y, after.z-before.z))
        .toBeLessThanOrEqual(.050001);
    }
  });
});

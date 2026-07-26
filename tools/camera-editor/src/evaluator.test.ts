import { describe, expect, it } from "vitest";
import { evaluateShot } from "./evaluator";
import type { ReplayPreview, Shot } from "./types";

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
    follow: { "lag-ticks": 0, smoothing: 1, "dead-zone": 0, "max-speed": 100 },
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
});

import { readFileSync } from "node:fs";
import path from "node:path";
import yaml from "js-yaml";
import { describe, expect, it } from "vitest";
import { evaluateSequence } from "./evaluator";
import type { CameraDefinition, ReplayPreview, ReplaySample } from "./types";

interface ContractInput {
  schemaVersion: number;
  replayId: string;
  durationTicks: number;
  selection: { startTick: number; endTick: number; focusTick: number };
  roles: { attacker: string; defender: string };
  tracks: Array<{
    id: string;
    origin: [number, number, number];
    velocity: [number, number, number];
    verticalPattern: number[];
  }>;
  events: Array<{ tick: number; type: string; subject: string | null; magnitude: number }>;
}

interface ContractOutput {
  schemaVersion: number;
  shots: Array<{
    id: string;
    beat: string;
    startTick: number;
    endTick: number;
    samples: number[][];
  }>;
}

const projectRoot = path.resolve(import.meta.dirname, "../../..");
const contractRoot = path.join(projectRoot, "src/test/resources/camera-contract");
const input = JSON.parse(readFileSync(path.join(contractRoot, "input.json"), "utf8")) as ContractInput;
const expected = JSON.parse(readFileSync(path.join(contractRoot, "expected.json"), "utf8")) as ContractOutput;
const definition = yaml.load(readFileSync(
  path.join(projectRoot, "src/main/resources/camera-shots.yml"), "utf8")) as CameraDefinition;

function replayFromContract(value: ContractInput): ReplayPreview {
  return {
    schemaVersion: value.schemaVersion,
    replayId: value.replayId,
    durationTicks: value.durationTicks,
    selection: { status: "SELECTED", ...value.selection },
    roles: value.roles,
    players: value.tracks.map(track => ({
      id: track.id,
      samples: Array.from({ length: value.durationTicks }, (_, tick) => [
        tick,
        track.origin[0] + track.velocity[0] * tick,
        track.origin[1] + track.verticalPattern[tick % track.verticalPattern.length],
        track.origin[2] + track.velocity[2] * tick,
        0,
        0
      ] as ReplaySample)
    })),
    events: value.events
  };
}

describe("Java/TypeScript camera evaluator contract", () => {
  it("matches every Java-generated shot and tick", () => {
    const actual = evaluateSequence(definition, replayFromContract(input));
    expect(actual).toHaveLength(expected.shots.length);
    actual.forEach((shot, shotIndex) => {
      const wanted = expected.shots[shotIndex];
      expect({ id: shot.id, beat: shot.beat, startTick: shot.startTick, endTick: shot.endTick })
        .toEqual({ id: wanted.id, beat: wanted.beat, startTick: wanted.startTick, endTick: wanted.endTick });
      expect(shot.samples).toHaveLength(wanted.samples.length);
      shot.samples.forEach((sample, tick) => {
        const values = [sample.x, sample.y, sample.z, sample.yaw, sample.pitch];
        values.forEach((value, component) =>
          expect(Math.abs(value-wanted.samples[tick][component]),
            `${shot.id} tick ${tick} component ${component}`).toBeLessThanOrEqual(1e-4));
      });
    });
  });
});

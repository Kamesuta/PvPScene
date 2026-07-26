export type Scene = "MELEE" | "RANGED" | "COMBO" | "FINISHER";
export type Beat = "ESTABLISH" | "APPROACH" | "EXCHANGE" | "IMPACT" | "AFTERMATH";
export type Anchor = "WORLD" | "SUBJECT" | "FIGHT_MIDPOINT" | "EVENT_POSITION";
export type Sampling = "LIVE" | "SHOT_START" | "BEAT";
export type Role = "ATTACKER" | "DEFENDER" | "PRIMARY" | "SECONDARY";
export type AxisSampling = "LIVE" | "SHOT_START";

export interface Vec3 { forward: number; right: number; up: number }
export interface AnchorSpec { anchor: Anchor; sampling: Sampling; role: Role; offset?: Vec3 }
export interface Follow {
  "lag-ticks": number;
  smoothing: number;
  "dead-zone": number;
  "max-speed": number;
  "max-acceleration": number;
}
export interface Keyframe { time: number; position: Vec3; look?: Vec3 }
export interface Shot {
  beats: Beat[];
  "preferred-ticks": number;
  position: AnchorSpec;
  "look-at": AnchorSpec;
  "axis-sampling": AxisSampling;
  follow: Follow;
  keyframes: Keyframe[];
  fallback?: string;
}
export interface Candidate { shot: string; weight?: number }
export interface SequenceSlot { beat: Beat; candidates: (Candidate | string)[] }
export interface CameraDefinition {
  "schema-version": number;
  constraints: Record<string, number | boolean>;
  shots: Record<string, Shot>;
  sequences: Record<Scene, SequenceSlot[]>;
}

export interface ReplaySample extends Array<number> {
  0: number; 1: number; 2: number; 3: number; 4: number; 5: number;
}
export interface ReplayPlayer { id: string; samples: ReplaySample[] }
export interface ReplayEvent { tick: number; type: string; subject: string | null; magnitude: number }
export interface ReplayPreview {
  schemaVersion: number;
  replayId: string;
  durationTicks: number;
  selection: { status: string; startTick: number; endTick: number; focusTick: number };
  roles: { attacker: string; defender: string };
  players: ReplayPlayer[];
  events: ReplayEvent[];
}

export interface Point { x: number; y: number; z: number }
export interface CameraSample extends Point { yaw: number; pitch: number; lookAt: Point }
export interface EvaluatedShot {
  id: string;
  beat: Beat;
  startTick: number;
  endTick: number;
  samples: CameraSample[];
}

import type {
  AnchorSpec, Beat, CameraDefinition, CameraSample, EvaluatedShot, Point,
  ReplayPlayer, ReplayPreview, Scene, SequenceSlot, Shot, Vec3
} from "./types";

const ZERO: Vec3 = { forward: 0, right: 0, up: 0 };
const PREVIEW_VERTICAL_FOV = 55;
const SUBJECT_BODY_RADIUS = 1.05;
const FRAMING_PADDING = 1.12;

export function classify(replay: ReplayPreview): Scene {
  const events = selectedEvents(replay);
  if (events.some(event => event.type === "DEATH")) return "FINISHER";
  const projectiles = events.filter(event => event.type === "PROJECTILE").length;
  const impacts = events.filter(event => event.type === "HURT" || event.type === "CRITICAL").length;
  const [a, b] = rolePlayers(replay);
  let distance = 0;
  let count = 0;
  if (a && b) {
    for (let tick = replay.selection.startTick; tick < replay.selection.endTick; tick++) {
      distance += length(sub(sample(a, tick), sample(b, tick))); count++;
    }
  }
  if (projectiles >= 2 && distance / Math.max(1, count) >= 6) return "RANGED";
  if (impacts >= 6) return "COMBO";
  return "MELEE";
}

export function evaluateSequence(definition: CameraDefinition, replay: ReplayPreview,
                                 scene: Scene = classify(replay)): EvaluatedShot[] {
  const slots = definition.sequences[scene];
  const chosen = slots.map(slot => ({ slot, id: candidateId(slot) }));
  const total = chosen.reduce((sum, value) => sum + definition.shots[value.id]["preferred-ticks"], 0);
  const duration = replay.selection.endTick - replay.selection.startTick;
  const boundaries = Array(chosen.length + 1).fill(replay.selection.startTick) as number[];
  const impact = chosen.findIndex(value => value.slot.beat === "IMPACT");
  if (impact >= 0) {
    const impactDuration = Math.max(1, Math.round(duration
      * definition.shots[chosen[impact].id]["preferred-ticks"] / total));
    const focus = replay.selection.focusTick - replay.selection.startTick;
    const impactStart = Math.max(impact, Math.min(duration - (chosen.length-impact), focus-Math.floor(impactDuration/2)));
    const impactEnd = Math.max(impactStart+1,
      Math.min(duration-(chosen.length-impact-1), impactStart+impactDuration));
    proportional(boundaries, chosen, definition, 0, impact, 0, impactStart);
    boundaries[impact] = impactStart; boundaries[impact+1] = impactEnd;
    proportional(boundaries, chosen, definition, impact+1, chosen.length, impactEnd, duration);
  } else {
    proportional(boundaries, chosen, definition, 0, chosen.length, 0, duration);
  }
  for (let index=0; index<boundaries.length; index++) boundaries[index] += replay.selection.startTick;
  return chosen.map((value, index) => evaluateShot(value.id, value.slot.beat,
    definition.shots[value.id], replay, boundaries[index], boundaries[index + 1], definition.constraints));
}

function proportional(boundaries: number[], chosen: {slot: SequenceSlot; id: string}[],
                      definition: CameraDefinition, from: number, to: number, start: number, end: number) {
  boundaries[from] = start;
  if (to <= from) return;
  const total = chosen.slice(from, to).reduce((sum, value) => sum + definition.shots[value.id]["preferred-ticks"], 0);
  let cursor = 0;
  for (let index=from+1; index<to; index++) {
    cursor += definition.shots[chosen[index-1].id]["preferred-ticks"];
    boundaries[index] = Math.max(boundaries[index-1]+1,
      Math.min(end-(to-index), start+Math.round((end-start)*cursor/total)));
  }
  boundaries[to] = end;
}

export function evaluateShot(id: string, beat: Beat, shot: Shot, replay: ReplayPreview,
                             startTick = replay.selection.startTick,
                             endTick = replay.selection.endTick,
                             constraints: Record<string, number | boolean> = {}): EvaluatedShot {
  const samples: CameraSample[] = [];
  let previous: Point | undefined;
  let previousLookAt: Point | undefined;
  let cameraVelocity: Point = { x: 0, y: 0, z: 0 };
  let lookVelocity: Point = { x: 0, y: 0, z: 0 };
  let previousFramingDistance: number | undefined;
  let previousYaw: number | undefined;
  const side = sideFor(replay);
  for (let tick = startTick; tick < endTick; tick++) {
    const progress = (tick - startTick) / Math.max(1, endTick - startTick - 1);
    const positionTick = samplingTick(shot.position.sampling, tick, startTick,
      replay.selection.focusTick, shot.follow["lag-ticks"]);
    const lookTick = samplingTick(shot["look-at"].sampling, tick, startTick,
      replay.selection.focusTick, shot.follow["lag-ticks"]);
    const axisTick = shot["axis-sampling"] === "LIVE" ? tick : startTick;
    const basis = fightBasis(replay, axisTick, side);
    const positionAnchor = anchor(shot.position, replay, positionTick);
    const lookAnchor = anchor(shot["look-at"], replay, lookTick);
    const position = offset(positionAnchor, basis, add(shot.position.offset ?? ZERO,
      interpolateFrames(shot, progress, "position")));
    const rawLookAt = offset(lookAnchor, basis, add(shot["look-at"].offset ?? ZERO,
      interpolateFrames(shot, progress, "look")));
    const lookFollow = follow(previousLookAt, lookVelocity, rawLookAt, shot, constraints);
    const lookAt = lookFollow.point;
    const distanceTarget = constrainDistance(position, lookAt, constraints);
    const framing = frameGroupShot(distanceTarget, lookAt, shot, replay, tick, previousFramingDistance);
    const positionFollow = follow(previous, cameraVelocity, framing.camera, shot, constraints);
    const filtered = positionFollow.point;
    previousFramingDistance = framing.distance;
    cameraVelocity = positionFollow.velocity;
    lookVelocity = lookFollow.velocity;
    previous = filtered;
    previousLookAt = lookAt;
    const dx = lookAt.x - filtered.x, dy = lookAt.y - filtered.y, dz = lookAt.z - filtered.z;
    const rawYaw = Math.atan2(-dx, dz) * 180 / Math.PI;
    const yaw = constrainYaw(previousYaw, rawYaw, constraints);
    previousYaw = yaw;
    samples.push({ ...filtered, yaw,
      pitch: -Math.atan2(dy, Math.hypot(dx, dz)) * 180 / Math.PI, lookAt });
  }
  return { id, beat, startTick, endTick, samples };
}

function candidateId(slot: SequenceSlot): string {
  const candidates = slot.candidates.map(value => typeof value === "string"
    ? { shot: value, weight: 1 } : { shot: value.shot, weight: value.weight ?? 1 });
  candidates.sort((a, b) => b.weight - a.weight || a.shot.localeCompare(b.shot));
  return candidates[0].shot;
}

function selectedEvents(replay: ReplayPreview) {
  return replay.events.filter(event => event.tick >= replay.selection.startTick
    && event.tick < replay.selection.endTick);
}

function rolePlayers(replay: ReplayPreview): [ReplayPlayer | undefined, ReplayPlayer | undefined] {
  const attacker = replay.players.find(player => player.id === replay.roles.attacker) ?? replay.players[0];
  const defender = replay.players.find(player => player.id === replay.roles.defender) ?? replay.players[1] ?? attacker;
  return [attacker, defender];
}

function anchor(spec: AnchorSpec, replay: ReplayPreview, tick: number): Point {
  const [attacker, defender] = rolePlayers(replay);
  const primary = attacker ? sample(attacker, tick) : { x: 0, y: 0, z: 0 };
  const secondary = defender ? sample(defender, tick) : primary;
  if (spec.anchor === "WORLD") return { x: 0, y: 0, z: 0 };
  if (spec.anchor === "FIGHT_MIDPOINT") return midpoint(primary, secondary);
  if (spec.anchor === "EVENT_POSITION") {
    return midpoint(attacker ? sample(attacker, replay.selection.focusTick) : primary,
      defender ? sample(defender, replay.selection.focusTick) : secondary);
  }
  return spec.role === "DEFENDER" || spec.role === "SECONDARY" ? secondary : primary;
}

function sample(player: ReplayPlayer, tick: number): Point {
  const raw = player.samples[Math.max(0, Math.min(player.samples.length - 1, tick))];
  return raw ? { x: raw[1], y: raw[2], z: raw[3] } : { x: 0, y: 0, z: 0 };
}

function samplingTick(mode: string, tick: number, start: number, beat: number, lag: number) {
  return Math.max(0, (mode === "LIVE" ? tick : mode === "SHOT_START" ? start : beat) - lag);
}

function fightBasis(replay: ReplayPreview, tick: number, side: number) {
  const [attacker, defender] = rolePlayers(replay);
  const a = attacker ? sample(attacker, tick) : { x: 0, y: 0, z: 0 };
  const b = defender ? sample(defender, tick) : { x: 1, y: 0, z: 0 };
  let dx = b.x - a.x, dz = b.z - a.z;
  const size = Math.hypot(dx, dz) || 1; dx /= size; dz /= size;
  return { fx: dx, fz: dz, rx: -dz * side, rz: dx * side };
}

function sideFor(replay: ReplayPreview) {
  const [a, b] = rolePlayers(replay);
  if (!a || !b) return 1;
  const pa = sample(a, replay.selection.focusTick), pb = sample(b, replay.selection.focusTick);
  const bytes = new ArrayBuffer(8);
  const view = new DataView(bytes);
  view.setFloat64(0, pa.x + pb.z, false);
  return (view.getBigUint64(0, false) & 1n) === 0n ? 1 : -1;
}

function offset(anchor: Point, basis: ReturnType<typeof fightBasis>, value: Vec3): Point {
  return { x: anchor.x + basis.fx * value.forward + basis.rx * value.right,
    y: anchor.y + value.up, z: anchor.z + basis.fz * value.forward + basis.rz * value.right };
}

function interpolateFrames(shot: Shot, progress: number, field: "position" | "look"): Vec3 {
  let before = shot.keyframes[0], after = shot.keyframes.at(-1)!;
  for (let index = 1; index < shot.keyframes.length; index++) {
    if (progress <= shot.keyframes[index].time) {
      before = shot.keyframes[index - 1]; after = shot.keyframes[index]; break;
    }
  }
  let t = (progress - before.time) / Math.max(.00001, after.time - before.time);
  t = Math.max(0, Math.min(1, t)); t = t * t * (3 - 2 * t);
  return lerp((before[field] ?? ZERO) as Vec3, (after[field] ?? ZERO) as Vec3, t);
}

function follow(previous: Point | undefined, velocity: Point, target: Point, shot: Shot,
                constraints: Record<string, number | boolean>): { point: Point; velocity: Point } {
  if (!previous) return { point: target, velocity: { x: 0, y: 0, z: 0 } };
  const error = sub(target, previous);
  const globalMaximum = numericConstraint(constraints, "maximum-move-per-tick", Number.POSITIVE_INFINITY);
  const maximumSpeed = Math.min(shot.follow["max-speed"], globalMaximum);
  const desiredVelocity = length(error) <= shot.follow["dead-zone"]
    ? { x: 0, y: 0, z: 0 }
    : limit(scale(error, shot.follow.smoothing), maximumSpeed);
  const maximumAcceleration = shot.follow["max-acceleration"] ?? shot.follow["max-speed"];
  const acceleration = limit(sub(desiredVelocity, velocity), maximumAcceleration);
  const nextVelocity = limit(addPoint(velocity, acceleration), maximumSpeed);
  return { point: addPoint(previous, nextVelocity), velocity: nextVelocity };
}

function constrainDistance(camera: Point, target: Point,
                           constraints: Record<string, number | boolean>): Point {
  const minimum = numericConstraint(constraints, "minimum-subject-distance", 0);
  const maximum = numericConstraint(constraints, "maximum-subject-distance", Number.POSITIVE_INFINITY);
  let delta = sub(camera, target);
  let distance = length(delta);
  if (distance < .001) {
    delta = { x: 0, y: 0, z: -1 };
    distance = 1;
  }
  const wanted = Math.max(minimum, Math.min(maximum, distance));
  if (Math.abs(wanted-distance) < .001) return camera;
  return addPoint(target, scale(delta, wanted/distance));
}

function constrainYaw(previous: number | undefined, current: number,
                      constraints: Record<string, number | boolean>): number {
  if (previous === undefined) return current;
  const maximum = numericConstraint(constraints, "maximum-yaw-per-tick", Number.POSITIVE_INFINITY);
  let delta = (current-previous) % 360;
  if (delta > 180) delta -= 360;
  if (delta < -180) delta += 360;
  return previous + Math.max(-maximum, Math.min(maximum, delta));
}

function numericConstraint(constraints: Record<string, number | boolean>, name: string, fallback: number) {
  const value = constraints[name];
  return typeof value === "number" && Number.isFinite(value) ? value : fallback;
}

function frameGroupShot(camera: Point, lookAt: Point, shot: Shot, replay: ReplayPreview,
                        tick: number, previousDistance: number | undefined):
                        { camera: Point; distance: number | undefined } {
  if (shot.position.anchor !== "FIGHT_MIDPOINT" || shot["look-at"].anchor !== "FIGHT_MIDPOINT") {
    return { camera, distance: undefined };
  }
  const [primary, secondary] = rolePlayers(replay);
  if (!primary || !secondary) return { camera, distance: undefined };

  const centers = [sample(primary, tick), sample(secondary, tick)]
    .map(point => ({ x: point.x, y: point.y + .9, z: point.z }));
  const radius = Math.max(...centers.map(center => length(sub(center, lookAt)))) + SUBJECT_BODY_RADIUS;
  const required = radius / Math.sin(PREVIEW_VERTICAL_FOV * Math.PI / 360) * FRAMING_PADDING;
  // Grow immediately to preserve composition; return slowly to avoid breathing as players converge.
  const held = previousDistance === undefined ? required : Math.max(required, previousDistance * .985);
  const delta = sub(camera, lookAt);
  const distance = length(delta);
  if (distance >= held) return { camera, distance: held };
  const direction = distance < .0001 ? { x: 0, y: .2, z: -1 } : scale(delta, 1 / distance);
  return { camera: addPoint(lookAt, scale(direction, held)), distance: held };
}

function midpoint(a: Point, b: Point): Point {
  return { x: (a.x + b.x) / 2, y: (a.y + b.y) / 2, z: (a.z + b.z) / 2 };
}
function add(a: Vec3, b: Vec3): Vec3 {
  return { forward: a.forward + b.forward, right: a.right + b.right, up: a.up + b.up };
}
function lerp(a: Vec3, b: Vec3, t: number): Vec3 {
  return { forward: a.forward + (b.forward - a.forward) * t,
    right: a.right + (b.right - a.right) * t, up: a.up + (b.up - a.up) * t };
}
function sub(a: Point, b: Point): Point { return { x: a.x-b.x, y: a.y-b.y, z: a.z-b.z }; }
function addPoint(a: Point, b: Point): Point { return { x: a.x+b.x, y: a.y+b.y, z: a.z+b.z }; }
function scale(a: Point, value: number): Point { return { x: a.x*value, y: a.y*value, z: a.z*value }; }
function length(value: Point) { return Math.hypot(value.x, value.y, value.z); }
function limit(value: Point, maximum: number): Point {
  const size = length(value);
  return size <= maximum || size < 1e-12 ? value : scale(value, maximum/size);
}

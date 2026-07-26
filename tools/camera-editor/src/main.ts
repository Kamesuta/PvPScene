import "./style.css";
import * as THREE from "three";
import { OrbitControls } from "three/addons/controls/OrbitControls.js";
import yaml from "js-yaml";
import { classify, evaluateSequence, evaluateShot } from "./evaluator";
import type {
  Anchor, CameraDefinition, EvaluatedShot, ReplayPreview, Sampling, Shot
} from "./types";

document.querySelector<HTMLElement>("#app")!.innerHTML = `
  <header class="topbar">
    <div class="brand"><span class="eyebrow">PvPScene / DEV TOOL</span><h1>Camera Lab</h1></div>
    <div class="status"><span id="diskState" class="pill">loading</span><button id="undo">↶ Undo</button>
      <button id="redo">↷ Redo</button><button id="save" class="primary">Save definition</button></div>
  </header>
  <section class="workspace">
    <aside class="panel library">
      <label>Replay fixture<select id="replaySelect"></select></label>
      <div class="metricGrid">
        <div><span>SCENE</span><strong id="sceneType">—</strong></div>
        <div><span>FOCUS</span><strong id="focusTick">—</strong></div>
      </div>
      <label>Preview mode<select id="previewMode">
        <option value="sequence">FULL SEQUENCE</option>
        <option value="shot">SELECTED SHOT</option>
      </select></label>
      <label>Shot rig<select id="shotSelect"></select></label>
      <p id="previewHint" class="previewHint">Playing the generated sequence.</p>
      <div id="shotList" class="shotList"></div>
      <h2>Event beats</h2><div id="events" class="events"></div>
    </aside>
    <section class="stage">
      <div id="viewport">
        <section id="cameraPreview" class="cameraPreview" aria-label="Camera point-of-view preview">
          <div class="previewBar">
            <span><i></i> CAMERA POV</span>
            <strong id="previewShot">—</strong>
            <button id="expandPreview" type="button" title="Expand camera preview" aria-label="Expand camera preview">⛶</button>
          </div>
          <div id="previewViewport">
            <div class="safeFrame" aria-hidden="true"><span></span></div>
            <div class="previewVignette" aria-hidden="true"></div>
          </div>
        </section>
      </div>
      <div class="viewportHud">
        <span id="timecode">00:00.00</span><span id="cameraReadout">camera —</span>
      </div>
      <div class="transport">
        <button id="play" class="round">▶</button>
        <input id="timeline" type="range" min="0" max="200" value="0" />
        <select id="speed"><option value=".25">¼×</option><option value=".5">½×</option>
          <option selected value="1">1×</option><option value="2">2×</option></select>
      </div>
      <div id="cutTimeline" class="cutTimeline"></div>
    </section>
    <aside class="panel inspector">
      <div class="tabs"><button class="active" data-tab="rig">RIG</button><button data-tab="yaml">YAML</button></div>
      <div id="rigTab">
        <h2 id="editingShot">Shot</h2>
        <div class="twoCol">
          <label>Position anchor<select id="positionAnchor"></select></label>
          <label>Sampling<select id="positionSampling"></select></label>
          <label>Look-at anchor<select id="lookAnchor"></select></label>
          <label>Sampling<select id="lookSampling"></select></label>
          <label>Fight axis<select id="axisSampling"><option>SHOT_START</option><option>LIVE</option></select></label>
          <label>Preferred ticks<input id="preferredTicks" type="number" min="1" /></label>
        </div>
        <h3>Follow response</h3>
        <div class="fourCol">
          <label>Lag<input id="lag" type="number" min="0" /></label>
          <label>Smoothing<input id="smoothing" type="number" min=".01" max="1" step=".01" /></label>
          <label>Dead zone<input id="deadZone" type="number" min="0" step=".01" /></label>
          <label>Max speed<input id="maxSpeed" type="number" min=".01" step=".05" /></label>
          <label>Max acceleration<input id="maxAcceleration" type="number" min=".001" step=".01" /></label>
        </div>
        <h3>Relative keyframes</h3><div id="keyframes" class="keyframes"></div>
      </div>
      <div id="yamlTab" hidden><textarea id="yamlSource" spellcheck="false"></textarea>
        <div id="yamlError" class="error"></div></div>
    </aside>
  </section>`;

const q = <T extends HTMLElement>(selector: string) => document.querySelector<T>(selector)!;
const anchors: Anchor[] = ["WORLD", "SUBJECT", "FIGHT_MIDPOINT", "EVENT_POSITION"];
const sampling: Sampling[] = ["LIVE", "SHOT_START", "BEAT"];
for (const id of ["positionAnchor", "lookAnchor"]) q<HTMLSelectElement>(`#${id}`).innerHTML =
  anchors.map(value => `<option>${value}</option>`).join("");
for (const id of ["positionSampling", "lookSampling"]) q<HTMLSelectElement>(`#${id}`).innerHTML =
  sampling.map(value => `<option>${value}</option>`).join("");

let definition: CameraDefinition;
let definitionText = "";
let diskRevision = "";
let replay: ReplayPreview;
let evaluated: EvaluatedShot[] = [];
let selectedShotId = "";
let previewMode: "sequence" | "shot" = "sequence";
let currentTick = 0;
let playing = false;
let dirty = false;
let externalConflict = false;
let previousFrame = performance.now();
let accumulator = 0;
const undoStack: string[] = [];
const redoStack: string[] = [];

const scene = new THREE.Scene();
scene.background = new THREE.Color(0x080a0f);
scene.fog = new THREE.FogExp2(0x080a0f, .018);
const renderCamera = new THREE.PerspectiveCamera(52, 1, .1, 1000);
renderCamera.position.set(16, 12, 18);
const renderer = new THREE.WebGLRenderer({ antialias: true });
renderer.setPixelRatio(Math.min(2, devicePixelRatio));
q("#viewport").append(renderer.domElement);
const previewRenderer = new THREE.WebGLRenderer({ antialias: true });
previewRenderer.setPixelRatio(Math.min(2, devicePixelRatio));
q("#previewViewport").prepend(previewRenderer.domElement);
const controls = new OrbitControls(renderCamera, renderer.domElement);
controls.enableDamping = true;
scene.add(new THREE.HemisphereLight(0xbad7ff, 0x12151d, 2.2));
const keyLight = new THREE.DirectionalLight(0xffd7b5, 2.4); keyLight.position.set(8, 18, 10); scene.add(keyLight);
const grid = new THREE.GridHelper(100, 100, 0x263241, 0x151b24); scene.add(grid);
const subjectGroup = new THREE.Group(), pathGroup = new THREE.Group(), cameraGroup = new THREE.Group();
scene.add(subjectGroup, pathGroup, cameraGroup);
const previewCamera = new THREE.PerspectiveCamera(55, 16/9, .1, 1000);
const cameraHelper = new THREE.CameraHelper(previewCamera);
for (const material of Array.isArray(cameraHelper.material) ? cameraHelper.material : [cameraHelper.material]) {
  material.transparent = true;
  material.opacity = .55;
}
cameraGroup.add(previewCamera, cameraHelper);
const lookGeometry = new THREE.BufferGeometry().setFromPoints([new THREE.Vector3(), new THREE.Vector3()]);
const lookLine = new THREE.Line(lookGeometry, new THREE.LineBasicMaterial({ color: 0xffb15a }));
cameraGroup.add(lookLine);
const playerObjects = new Map<string, THREE.Mesh>();
let origin = new THREE.Vector3();

function resize() {
  const target = q("#viewport");
  renderer.setSize(target.clientWidth, target.clientHeight, false);
  renderCamera.aspect = target.clientWidth / Math.max(1, target.clientHeight);
  renderCamera.updateProjectionMatrix();
  const previewTarget = q("#previewViewport");
  previewRenderer.setSize(previewTarget.clientWidth, previewTarget.clientHeight, false);
  previewCamera.aspect = previewTarget.clientWidth / Math.max(1, previewTarget.clientHeight);
  previewCamera.updateProjectionMatrix();
}
new ResizeObserver(resize).observe(q("#viewport"));
new ResizeObserver(resize).observe(q("#previewViewport"));

async function loadDefinition() {
  const result = await fetch("/api/definition").then(response => response.json()) as { text: string; revision: string };
  definitionText = result.text; diskRevision = result.revision;
  definition = yaml.load(definitionText) as CameraDefinition;
  q<HTMLTextAreaElement>("#yamlSource").value = definitionText;
  selectedShotId ||= Object.keys(definition.shots)[0];
  dirty = false; externalConflict = false; undoStack.length = 0; redoStack.length = 0;
  renderDefinition();
}

async function loadReplayList() {
  const files = await fetch("/api/replays").then(response => response.json()) as string[];
  q<HTMLSelectElement>("#replaySelect").innerHTML = files.length
    ? files.map(file => `<option value="${file}">${file.replace(/\\.json$/, "")}</option>`).join("")
    : `<option value="">Import a replay first</option>`;
  if (files.length) await loadReplay(files[0]);
}

async function loadReplay(file: string) {
  replay = await fetch(`/api/replays/${encodeURIComponent(file)}`).then(response => response.json());
  currentTick = replay.selection.startTick;
  q<HTMLInputElement>("#timeline").min = String(replay.selection.startTick);
  q<HTMLInputElement>("#timeline").max = String(Math.max(replay.selection.startTick, replay.selection.endTick - 1));
  q<HTMLInputElement>("#timeline").value = String(currentTick);
  q("#sceneType").textContent = classify(replay);
  q("#focusTick").textContent = `${replay.selection.focusTick}t`;
  buildReplayScene();
  recalculate();
}

function buildReplayScene() {
  subjectGroup.clear(); pathGroup.clear(); playerObjects.clear();
  const first = replay.players[0]?.samples[replay.selection.startTick];
  origin = first ? new THREE.Vector3(first[1], first[2], first[3]) : new THREE.Vector3();
  const colors = [0x63e6be, 0xff6b8a, 0x74c0fc, 0xffd43b];
  replay.players.forEach((player, index) => {
    const material = new THREE.MeshStandardMaterial({ color: colors[index % colors.length], roughness: .42 });
    const mesh = new THREE.Mesh(new THREE.CapsuleGeometry(.36, 1.1, 4, 10), material);
    mesh.userData.label = player.id; subjectGroup.add(mesh); playerObjects.set(player.id, mesh);
    const points = player.samples.slice(replay.selection.startTick, replay.selection.endTick)
      .filter((_, sampleIndex) => sampleIndex % 2 === 0)
      .map(value => local({ x: value[1], y: value[2] + .1, z: value[3] }));
    const geometry = new THREE.BufferGeometry().setFromPoints(points);
    const line = new THREE.Line(geometry, new THREE.LineBasicMaterial({ color: colors[index % colors.length],
      transparent: true, opacity: .25 })); pathGroup.add(line);
  });
  controls.target.set(0, 1, 0); controls.update();
}

function recalculate() {
  if (!definition || !replay) return;
  evaluated = previewMode === "shot"
    ? [evaluateShot(selectedShotId, definition.shots[selectedShotId].beats[0] ?? "EXCHANGE",
        definition.shots[selectedShotId], replay, replay.selection.startTick,
        replay.selection.endTick, definition.constraints)]
    : evaluateSequence(definition, replay);
  renderShotList(); renderCutTimeline(); renderKeyframes(); updateFrame();
}

function renderDefinition() {
  const ids = Object.keys(definition.shots);
  if (!definition.shots[selectedShotId]) selectedShotId = ids[0];
  q<HTMLSelectElement>("#shotSelect").innerHTML = ids.map(id =>
    `<option value="${id}" ${id === selectedShotId ? "selected" : ""}>${id}</option>`).join("");
  q<HTMLTextAreaElement>("#yamlSource").value = yaml.dump(definition, { noRefs: true, lineWidth: 120,
    sortKeys: false, quotingType: '"', forceQuotes: false });
  renderInspector(); recalculate(); updateDiskState();
}

function renderInspector() {
  const shot = definition.shots[selectedShotId];
  if (!shot) return;
  q("#editingShot").textContent = selectedShotId;
  q<HTMLSelectElement>("#positionAnchor").value = shot.position.anchor;
  q<HTMLSelectElement>("#positionSampling").value = shot.position.sampling;
  q<HTMLSelectElement>("#lookAnchor").value = shot["look-at"].anchor;
  q<HTMLSelectElement>("#lookSampling").value = shot["look-at"].sampling;
  q<HTMLSelectElement>("#axisSampling").value = shot["axis-sampling"];
  q<HTMLInputElement>("#preferredTicks").value = String(shot["preferred-ticks"]);
  q<HTMLInputElement>("#lag").value = String(shot.follow["lag-ticks"]);
  q<HTMLInputElement>("#smoothing").value = String(shot.follow.smoothing);
  q<HTMLInputElement>("#deadZone").value = String(shot.follow["dead-zone"]);
  q<HTMLInputElement>("#maxSpeed").value = String(shot.follow["max-speed"]);
  q<HTMLInputElement>("#maxAcceleration").value = String(shot.follow["max-acceleration"]);
  renderKeyframes();
}

function renderShotList() {
  q("#shotList").innerHTML = evaluated.map((shot, index) =>
    `<button data-shot="${shot.id}" class="${shot.id === selectedShotId ? "active" : ""}">
      <span>${String(index + 1).padStart(2, "0")}</span><strong>${shot.id}</strong><em>${shot.beat}</em>
    </button>`).join("");
  q("#shotList").querySelectorAll<HTMLButtonElement>("button").forEach(button =>
    button.onclick = () => selectShot(button.dataset.shot!));
  const events = replay.events.filter(event => event.tick >= replay.selection.startTick
    && event.tick < replay.selection.endTick && event.type !== "ATTACK");
  q("#events").innerHTML = events.slice(0, 18).map(event =>
    `<button data-tick="${event.tick}"><span>${event.tick}t</span>${event.type}</button>`).join("");
  q("#events").querySelectorAll<HTMLButtonElement>("button").forEach(button =>
    button.onclick = () => setTick(Number(button.dataset.tick)));
}

function renderCutTimeline() {
  const total = replay.selection.endTick - replay.selection.startTick;
  q("#cutTimeline").innerHTML = evaluated.map(shot =>
    `<button data-shot="${shot.id}" style="flex:${shot.endTick-shot.startTick}" title="${shot.id}">
      <span>${shot.beat}</span><strong>${shot.id}</strong></button>`).join("");
  q("#cutTimeline").querySelectorAll<HTMLButtonElement>("button").forEach(button =>
    button.onclick = () => selectShot(button.dataset.shot!));
  q("#cutTimeline").style.setProperty("--playhead",
    `${100 * (currentTick - replay.selection.startTick) / Math.max(1, total)}%`);
}

function renderKeyframes() {
  if (!definition?.shots[selectedShotId]) return;
  const shot = definition.shots[selectedShotId];
  q("#keyframes").innerHTML = shot.keyframes.map((frame, index) => `
    <div class="keyframe"><strong>${index === 0 ? "IN" : index === shot.keyframes.length-1 ? "OUT" : `K${index}`}</strong>
      <label>T<input data-k="${index}" data-group="time" value="${frame.time}" type="number" min="0" max="1" step=".05"></label>
      ${["forward", "right", "up"].map(axis =>
        `<label>P·${axis[0].toUpperCase()}<input data-k="${index}" data-group="position" data-axis="${axis}"
          value="${frame.position[axis as keyof typeof frame.position]}" type="number" step=".1"></label>`).join("")}
      ${["forward", "right", "up"].map(axis =>
        `<label>L·${axis[0].toUpperCase()}<input data-k="${index}" data-group="look" data-axis="${axis}"
          value="${(frame.look ?? {forward:0,right:0,up:0})[axis as "forward"]}" type="number" step=".1"></label>`).join("")}
    </div>`).join("");
  q("#keyframes").querySelectorAll<HTMLInputElement>("input").forEach(input => input.onchange = () => {
    mutate(() => {
      const frame = shot.keyframes[Number(input.dataset.k)];
      if (input.dataset.group === "time") frame.time = Number(input.value);
      else {
        const group = input.dataset.group === "position" ? frame.position : (frame.look ??= { forward: 0, right: 0, up: 0 });
        group[input.dataset.axis as keyof typeof group] = Number(input.value);
      }
    });
  });
}

function updateFrame() {
  if (!replay || !evaluated.length) return;
  replay.players.forEach(player => {
    const value = player.samples[Math.max(0, Math.min(player.samples.length - 1, currentTick))];
    const object = playerObjects.get(player.id);
    if (value && object) object.position.copy(local({ x: value[1], y: value[2] + .85, z: value[3] }));
  });
  const shot = evaluated.find(value => currentTick >= value.startTick && currentTick < value.endTick) ?? evaluated[0];
  const sample = shot.samples[Math.max(0, Math.min(shot.samples.length - 1, currentTick - shot.startTick))];
  if (sample) {
    previewCamera.position.copy(local(sample));
    previewCamera.lookAt(local(sample.lookAt));
    previewCamera.updateMatrixWorld(); cameraHelper.update();
    lookGeometry.setFromPoints([local(sample), local(sample.lookAt)]);
    q("#cameraReadout").textContent = `${shot.id} · ${sample.x.toFixed(1)}, ${sample.y.toFixed(1)}, ${sample.z.toFixed(1)}`;
    q("#previewShot").textContent = `${shot.beat} / ${shot.id}`;
    const previewPanel = q("#cameraPreview");
    previewPanel.dataset.shot = shot.id;
    previewPanel.dataset.x = String(sample.x);
    previewPanel.dataset.y = String(sample.y);
    previewPanel.dataset.z = String(sample.z);
    previewPanel.dataset.lookX = String(sample.lookAt.x);
    previewPanel.dataset.lookY = String(sample.lookAt.y);
    previewPanel.dataset.lookZ = String(sample.lookAt.z);
    previewPanel.dataset.pitch = String(sample.pitch);
  }
  q("#timecode").textContent = formatTime(currentTick - replay.selection.startTick);
  q<HTMLInputElement>("#timeline").value = String(currentTick);
  renderCutTimeline();
}

function selectShot(id: string, solo = true) {
  selectedShotId = id; q<HTMLSelectElement>("#shotSelect").value = id;
  if (solo) setPreviewMode("shot");
  const range = evaluated.find(value => value.id === id);
  if (range) setTick(range.startTick);
  renderInspector(); renderShotList();
}

function setPreviewMode(mode: "sequence" | "shot") {
  previewMode = mode;
  q<HTMLSelectElement>("#previewMode").value = mode;
  q("#previewHint").textContent = mode === "shot"
    ? `Solo preview: ${selectedShotId}. Inspector changes are shown immediately.`
    : "Playing the generated sequence.";
  currentTick = replay.selection.startTick;
  recalculate();
}

function mutate(change: () => void) {
  undoStack.push(yaml.dump(definition, { noRefs: true, lineWidth: 120 }));
  if (undoStack.length > 50) undoStack.shift();
  redoStack.length = 0; change(); dirty = true;
  q<HTMLTextAreaElement>("#yamlSource").value = yaml.dump(definition, { noRefs: true, lineWidth: 120 });
  recalculate(); updateDiskState();
}

function restore(text: string, target: string[]) {
  target.push(yaml.dump(definition, { noRefs: true, lineWidth: 120 }));
  definition = yaml.load(text) as CameraDefinition; dirty = true;
  renderDefinition();
}

function setTick(value: number) {
  currentTick = Math.max(replay.selection.startTick, Math.min(replay.selection.endTick - 1, value));
  updateFrame();
}

function updateDiskState(message?: string) {
  const state = q("#diskState");
  state.textContent = message ?? (externalConflict ? "disk conflict" : dirty ? "unsaved" : "saved");
  state.className = `pill ${externalConflict ? "danger" : dirty ? "warn" : "ok"}`;
}

async function save() {
  const text = yaml.dump(definition, { noRefs: true, lineWidth: 120, sortKeys: false });
  const response = await fetch("/api/definition", { method: "PUT", headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ text, revision: diskRevision }) });
  const result = await response.json();
  if (!response.ok) {
    externalConflict = response.status === 409;
    updateDiskState(result.error ?? "save failed"); return;
  }
  diskRevision = result.revision; definitionText = text; dirty = false; externalConflict = false;
  q<HTMLTextAreaElement>("#yamlSource").value = text;
  updateDiskState(result.mirroredTo ? "saved + mirrored" : "saved");
}

function bindControls() {
  q<HTMLSelectElement>("#replaySelect").onchange = event => loadReplay((event.target as HTMLSelectElement).value);
  q<HTMLSelectElement>("#shotSelect").onchange = event => selectShot((event.target as HTMLSelectElement).value);
  q<HTMLSelectElement>("#previewMode").onchange = event =>
    setPreviewMode((event.target as HTMLSelectElement).value as "sequence" | "shot");
  q("#play").onclick = () => { playing = !playing; q("#play").textContent = playing ? "Ⅱ" : "▶"; };
  q<HTMLInputElement>("#timeline").oninput = event => setTick(Number((event.target as HTMLInputElement).value));
  q("#save").onclick = save;
  q("#expandPreview").onclick = () => {
    const panel = q("#cameraPreview");
    const expanded = panel.classList.toggle("expanded");
    q("#expandPreview").textContent = expanded ? "↙" : "⛶";
    q("#expandPreview").setAttribute("aria-label", expanded ? "Restore camera preview" : "Expand camera preview");
    q("#expandPreview").setAttribute("title", expanded ? "Restore camera preview" : "Expand camera preview");
    resize();
  };
  q("#undo").onclick = () => { const value = undoStack.pop(); if (value) restore(value, redoStack); };
  q("#redo").onclick = () => { const value = redoStack.pop(); if (value) restore(value, undoStack); };
  const simpleBindings: [string, (shot: Shot, value: string) => void][] = [
    ["positionAnchor", (shot, value) => shot.position.anchor = value as Anchor],
    ["positionSampling", (shot, value) => shot.position.sampling = value as Sampling],
    ["lookAnchor", (shot, value) => shot["look-at"].anchor = value as Anchor],
    ["lookSampling", (shot, value) => shot["look-at"].sampling = value as Sampling],
    ["axisSampling", (shot, value) => shot["axis-sampling"] = value as "LIVE" | "SHOT_START"],
    ["preferredTicks", (shot, value) => shot["preferred-ticks"] = Number(value)],
    ["lag", (shot, value) => shot.follow["lag-ticks"] = Number(value)],
    ["smoothing", (shot, value) => shot.follow.smoothing = Number(value)],
    ["deadZone", (shot, value) => shot.follow["dead-zone"] = Number(value)],
    ["maxSpeed", (shot, value) => shot.follow["max-speed"] = Number(value)],
    ["maxAcceleration", (shot, value) => shot.follow["max-acceleration"] = Number(value)]
  ];
  simpleBindings.forEach(([id, setter]) => q<HTMLInputElement | HTMLSelectElement>(`#${id}`).onchange =
    event => mutate(() => setter(definition.shots[selectedShotId], (event.target as HTMLInputElement).value)));
  q<HTMLTextAreaElement>("#yamlSource").oninput = event => {
    try {
      const parsed = yaml.load((event.target as HTMLTextAreaElement).value) as CameraDefinition;
      if (parsed?.["schema-version"] !== 2 || !parsed.shots || !parsed.sequences) throw new Error("required sections are missing");
      definition = parsed; dirty = true; q("#yamlError").textContent = ""; recalculate(); updateDiskState();
    } catch (error) { q("#yamlError").textContent = error instanceof Error ? error.message : String(error); }
  };
  document.querySelectorAll<HTMLButtonElement>(".tabs button").forEach(button => button.onclick = () => {
    document.querySelectorAll(".tabs button").forEach(value => value.classList.remove("active"));
    button.classList.add("active");
    q("#rigTab").hidden = button.dataset.tab !== "rig"; q("#yamlTab").hidden = button.dataset.tab !== "yaml";
  });
}

function local(point: { x: number; y: number; z: number }) {
  return new THREE.Vector3(point.x-origin.x, point.y-origin.y, point.z-origin.z);
}
function formatTime(ticks: number) {
  const seconds = ticks / 20; return `00:${Math.floor(seconds).toString().padStart(2, "0")}.${Math.floor(seconds%1*100).toString().padStart(2,"0")}`;
}

function animate(now: number) {
  requestAnimationFrame(animate); controls.update();
  const elapsed = Math.min(.1, (now - previousFrame) / 1000); previousFrame = now;
  if (playing && replay) {
    accumulator += elapsed * 20 * Number(q<HTMLSelectElement>("#speed").value);
    if (accumulator >= 1) {
      setTick(currentTick + Math.floor(accumulator)); accumulator %= 1;
      if (currentTick >= replay.selection.endTick - 1) setTick(replay.selection.startTick);
    }
  }
  renderer.render(scene, renderCamera);
  cameraHelper.visible = false;
  lookLine.visible = false;
  pathGroup.visible = false;
  previewRenderer.render(scene, previewCamera);
  cameraHelper.visible = true;
  lookLine.visible = true;
  pathGroup.visible = true;
}

async function pollDisk() {
  if (!definition) return;
  try {
    const result = await fetch("/api/definition").then(response => response.json()) as { text: string; revision: string };
    if (result.revision !== diskRevision) {
      if (dirty) { externalConflict = true; updateDiskState(); }
      else {
        definitionText = result.text; diskRevision = result.revision;
        definition = yaml.load(result.text) as CameraDefinition; renderDefinition();
      }
    }
  } catch { /* development server may be restarting */ }
}

bindControls();
await Promise.all([loadDefinition(), loadReplayList()]);
setInterval(pollDisk, 1800);
resize();
requestAnimationFrame(animate);

import { createHash } from "node:crypto";
import { existsSync, promises as fs } from "node:fs";
import path from "node:path";
import type { IncomingMessage, ServerResponse } from "node:http";
import { defineConfig, type Plugin } from "vite";
import yaml from "js-yaml";

const projectRoot = path.resolve(import.meta.dirname, "../..");
const definitionPath = path.join(projectRoot, "src/main/resources/camera-shots.yml");
const replayDataPath = path.join(import.meta.dirname, ".data");
const runtimeTarget = process.env.PVPSCENE_DEV_CAMERA_TARGET
  ? path.resolve(projectRoot, process.env.PVPSCENE_DEV_CAMERA_TARGET)
  : undefined;

async function revision(text: string): Promise<string> {
  return createHash("sha256").update(text).digest("hex");
}

function json(response: ServerResponse, status: number, value: unknown) {
  response.statusCode = status;
  response.setHeader("Content-Type", "application/json; charset=utf-8");
  response.end(JSON.stringify(value));
}

async function body(request: IncomingMessage): Promise<string> {
  const chunks: Buffer[] = [];
  for await (const chunk of request) chunks.push(Buffer.from(chunk));
  return Buffer.concat(chunks).toString("utf8");
}

function validateDefinition(text: string): string[] {
  try {
    const value = yaml.load(text) as Record<string, unknown>;
    const errors: string[] = [];
    if (value?.["schema-version"] !== 2) errors.push("schema-version must be 2");
    if (!value?.shots || typeof value.shots !== "object") errors.push("shots is required");
    if (!value?.sequences || typeof value.sequences !== "object") errors.push("sequences is required");
    if (!value?.constraints || typeof value.constraints !== "object") errors.push("constraints is required");
    return errors;
  } catch (error) {
    return [error instanceof Error ? error.message : String(error)];
  }
}

function cameraApi(): Plugin {
  return {
    name: "pvpscene-camera-dev-api",
    configureServer(server) {
      server.middlewares.use(async (request, response, next) => {
        try {
          const url = new URL(request.url ?? "/", "http://camera.local");
          if (url.pathname === "/api/definition" && request.method === "GET") {
            const text = await fs.readFile(definitionPath, "utf8");
            return json(response, 200, { text, revision: await revision(text) });
          }
          if (url.pathname === "/api/definition" && request.method === "PUT") {
            const payload = JSON.parse(await body(request)) as { text?: string; revision?: string };
            const current = await fs.readFile(definitionPath, "utf8");
            if (payload.revision !== await revision(current)) {
              return json(response, 409, { error: "camera-shots.yml changed on disk" });
            }
            const errors = validateDefinition(payload.text ?? "");
            if (errors.length) return json(response, 422, { error: "invalid definition", errors });
            const temporary = `${definitionPath}.camera-editor.tmp`;
            await fs.writeFile(temporary, payload.text!, "utf8");
            await fs.rename(temporary, definitionPath);
            if (runtimeTarget) {
              await fs.mkdir(path.dirname(runtimeTarget), { recursive: true });
              await fs.copyFile(definitionPath, runtimeTarget);
            }
            return json(response, 200, { revision: await revision(payload.text!), mirroredTo: runtimeTarget });
          }
          if (url.pathname === "/api/replays" && request.method === "GET") {
            await fs.mkdir(replayDataPath, { recursive: true });
            const files = (await fs.readdir(replayDataPath)).filter(file => file.endsWith(".json")).sort();
            return json(response, 200, files);
          }
          if (url.pathname.startsWith("/api/replays/") && request.method === "GET") {
            const name = decodeURIComponent(url.pathname.slice("/api/replays/".length));
            if (!/^[A-Za-z0-9._-]+\.json$/.test(name)) return json(response, 400, { error: "invalid replay name" });
            const file = path.join(replayDataPath, name);
            if (!existsSync(file)) return json(response, 404, { error: "replay not found" });
            response.statusCode = 200;
            response.setHeader("Content-Type", "application/json; charset=utf-8");
            response.end(await fs.readFile(file, "utf8"));
            return;
          }
          next();
        } catch (error) {
          json(response, 500, { error: error instanceof Error ? error.message : String(error) });
        }
      });
    }
  };
}

export default defineConfig({
  plugins: [cameraApi()],
  server: { host: "0.0.0.0", port: 4173, strictPort: true, allowedHosts: true },
  preview: { host: "0.0.0.0", port: 4173, strictPort: true, allowedHosts: true }
});

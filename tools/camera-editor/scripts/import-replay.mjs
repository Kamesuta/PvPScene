import { spawnSync } from "node:child_process";
import { mkdirSync, readFileSync, existsSync } from "node:fs";
import path from "node:path";
import process from "node:process";

const input = process.argv[2];
if (!input) {
  console.error("usage: npm run import-replay -- <path/to/replay.replay>");
  process.exit(2);
}
const editorRoot = path.resolve(import.meta.dirname, "..");
const projectRoot = path.resolve(editorRoot, "../..");
const source = path.resolve(process.cwd(), input);
const name = path.basename(source).replace(/\.replay$/i, "");
const outputDir = path.join(editorRoot, ".data");
const output = path.join(outputDir, `${name}.json`);
mkdirSync(outputDir, { recursive: true });
const classpathFile = path.join(outputDir, "maven-classpath.txt");
const compile = spawnSync("mvn", [
  "-q", "-DskipTests", "compile", "dependency:build-classpath",
  "-Dmdep.includeScope=test", `-Dmdep.outputFile=${classpathFile}`
], { cwd: projectRoot, stdio: "inherit" });
if (compile.status !== 0) process.exit(compile.status ?? 1);

const protocolLib = process.env.PVPSCENE_PROTOCOLLIB_JAR
  ? path.resolve(projectRoot, process.env.PVPSCENE_PROTOCOLLIB_JAR)
  : path.join(projectRoot, "run/plugins/ProtocolLib.jar");
if (!existsSync(protocolLib)) {
  console.error(`ProtocolLib jar not found: ${protocolLib}`);
  console.error("Set PVPSCENE_PROTOCOLLIB_JAR to the development server's ProtocolLib.jar.");
  process.exit(2);
}
const dependencyClasspath = readFileSync(classpathFile, "utf8").trim();
const classpath = [path.join(projectRoot, "target/classes"), dependencyClasspath, protocolLib]
  .filter(Boolean).join(path.delimiter);
const mavenVersion = spawnSync("mvn", ["-version"], { cwd: projectRoot, encoding: "utf8" });
const runtimeMatch = `${mavenVersion.stdout ?? ""}\n${mavenVersion.stderr ?? ""}`.match(/runtime:\s*([^\r\n]+)/i);
const javaExecutable = process.env.JAVA_HOME
  ? path.join(process.env.JAVA_HOME, "bin/java")
  : runtimeMatch ? path.join(runtimeMatch[1].trim(), "bin/java") : "java";
const result = spawnSync(javaExecutable, [
  "-cp", classpath, "com.kamesuta.pvpscene.highlight.replay.ReplayPreviewExporter", source, output
], { cwd: projectRoot, stdio: "inherit" });
process.exit(result.status ?? 1);

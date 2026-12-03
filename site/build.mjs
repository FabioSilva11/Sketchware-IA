import { copyFile, mkdir, writeFile } from "node:fs/promises";
import { fileURLToPath } from "node:url";

const output = new URL("./dist/", import.meta.url);
const media = new URL("media/", output);
const root = new URL("../", import.meta.url);

const images = [
  ["assets/sketchware-ia-icon.png", "sketchware-ia-icon.png"],
  ["assets/readme/include-editor.jpg", "include-editor.jpg"],
  ["screenshots_game_engine/02_inspector_physics.png", "02_inspector_physics.png"],
  ["screenshots_game_engine/10_preview_runtime_60fps.png", "10_preview_runtime_60fps.png"]
];

await mkdir(media, { recursive: true });
for (const file of ["index.html", "site.js"]) {
  await copyFile(new URL(file, import.meta.url), new URL(file, output));
}
for (const [source, destination] of images) {
  await copyFile(new URL(source, root), new URL(destination, media));
}
await writeFile(new URL(".nojekyll", output), "");
console.log("Site montado em " + fileURLToPath(output));

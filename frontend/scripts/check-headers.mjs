// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

// Checks that every hand-written source file starts with the license header.
import { readdir, readFile } from "node:fs/promises";
import path from "node:path";

const ROOT = path.resolve(import.meta.dirname, "..");
const SOURCE_DIRS = ["src", "scripts"];
const EXTENSIONS = new Set([".ts", ".tsx", ".mjs", ".js"]);
const SKIP_DIRS = new Set(["node_modules", "dist"]);
const SKIP_FILES = new Set([path.join("src", "api", "schema.d.ts")]);
const HEADER = [
  "// Copyright 2026 Stanislav Makarov and contributors",
  "// SPDX-License-Identifier: AGPL-3.0-only",
];

const isSourceFile = (name) => EXTENSIONS.has(path.extname(name));

async function collect(directory) {
  const files = [];
  for (const entry of await readdir(directory, { withFileTypes: true })) {
    const absolute = path.join(directory, entry.name);
    if (entry.isDirectory()) {
      if (!SKIP_DIRS.has(entry.name)) {
        files.push(...(await collect(absolute)));
      }
    } else if (isSourceFile(entry.name) && !SKIP_FILES.has(path.relative(ROOT, absolute))) {
      files.push(absolute);
    }
  }
  return files;
}

function hasHeader(content) {
  const [first, second] = content.split("\n", 2);
  return first === HEADER[0] && second === HEADER[1];
}

async function main() {
  const rootFiles = (await readdir(ROOT, { withFileTypes: true }))
    .filter((entry) => entry.isFile() && isSourceFile(entry.name))
    .map((entry) => path.join(ROOT, entry.name));

  const files = [...rootFiles];
  for (const directory of SOURCE_DIRS) {
    files.push(...(await collect(path.join(ROOT, directory))));
  }

  const offending = [];
  for (const file of files) {
    if (!hasHeader(await readFile(file, "utf8"))) {
      offending.push(path.relative(ROOT, file));
    }
  }

  if (offending.length > 0) {
    console.error("Missing license header in:");
    for (const file of offending) {
      console.error(`  ${file}`);
    }
    process.exitCode = 1;
    return;
  }

  console.log(`License header OK in ${files.length} files.`);
}

await main();

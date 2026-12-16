#!/usr/bin/env node
/**
 * Deploy the ai-chat Edge Function with its shared helpers.
 *
 * The Supabase CLI bundles the function directory automatically. This project
 * runs on Android without the CLI, so this script posts a flat bundle
 * (index.ts + groq.ts) to the Management API. Run from the repo root:
 *
 *   node scripts/deploy-ai-chat.mjs
 */
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { fileURLToPath } from "node:url";

const root = path.join(path.dirname(fileURLToPath(import.meta.url)), "..");
const slug = "ai-chat";
const ref = "oekunhqzhwwjfrcaiuit";
const token = fs.readFileSync(path.join(os.homedir(), ".supabase_access_token"), "utf8").trim();

const tmp = fs.mkdtempSync(path.join(os.homedir(), ".classhub-ai-chat-"));
try {
  fs.mkdirSync(path.join(tmp, "_shared"));
  fs.copyFileSync(path.join(root, "supabase/functions/ai-chat/index.ts"), path.join(tmp, "index.ts"));
  fs.copyFileSync(path.join(root, "supabase/functions/_shared/groq.ts"), path.join(tmp, "groq.ts"));

  // Flatten the one local import so the deployer sees the helper at ./groq.ts.
  const entry = path.join(tmp, "index.ts");
  const source = fs.readFileSync(entry, "utf8").replace("../_shared/groq.ts", "./groq.ts");
  fs.writeFileSync(entry, source);

  const form = new FormData();
  form.append(
    "metadata",
    new Blob([JSON.stringify({ name: slug, entrypoint_path: "index.ts", verify_jwt: false })], { type: "application/json" })
  );
  for (const file of [entry, path.join(tmp, "groq.ts")]) {
    const name = path.basename(file);
    form.append("file", new Blob([fs.readFileSync(file)], { type: "text/typescript" }), name);
  }

  const res = await fetch(`https://api.supabase.com/v1/projects/${ref}/functions/deploy?slug=${slug}`, {
    method: "POST",
    headers: { Authorization: `Bearer ${token}` },
    body: form
  });
  const text = await res.text();
  console.log(slug, res.status, text.slice(0, 1000));
  if (!res.ok) process.exit(1);
} finally {
  fs.rmSync(tmp, { recursive: true, force: true });
}
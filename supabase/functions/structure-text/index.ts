/**
 * ClassHub structure-text Edge Function.
 *
 * Reads pasted Text-to-PDF source and returns a structured block list that
 * the in-browser layout engine (text-to-pdf.js) positions on the page.
 * The AI only decides structure (headings, sections, questions, options,
 * tables); pdf-lib keeps full control of coordinates and pagination.
 *
 * Request:  POST { text: string }
 * Auth:     a signed-in user's Supabase access token, or the service-role key.
 * Secrets:  OPENROUTER_API_KEY (required)
 *           STRUCTURE_TEXT_MODEL (optional, default z-ai/glm-5.3:free)
 *           STRUCTURE_TEXT_FALLBACK_MODEL (optional, default nvidia/nemotron-3.5-lightning:free)
 */

import { createClient } from "npm:@supabase/supabase-js@2";

const SUPABASE_URL = Deno.env.get("SUPABASE_URL") ?? "";
const SUPABASE_ANON_KEY =
  Deno.env.get("SUPABASE_ANON_KEY")
  ?? Deno.env.get("SUPABASE_PUBLISHABLE_KEY")
  ?? "";
const SUPABASE_SERVICE_ROLE_KEY =
  Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "";
/* DEEPSEEK_API_KEY is the alias the ai-chat function already accepts for an
   OpenRouter-compatible key, so reuse it instead of requiring a new secret. */
const OPENROUTER_API_KEY = Deno.env.get("OPENROUTER_API_KEY") ?? Deno.env.get("DEEPSEEK_API_KEY") ?? "";
const OPENROUTER_BASE = Deno.env.get("OPENROUTER_BASE_URL") || "https://openrouter.ai/api/v1";
const PRIMARY_MODEL = Deno.env.get("STRUCTURE_TEXT_MODEL") || "z-ai/glm-5.3:free";
const FALLBACK_MODEL = Deno.env.get("STRUCTURE_TEXT_FALLBACK_MODEL") || "nvidia/nemotron-3.5-lightning:free";
const AI_TIMEOUT_MS = 60_000;
const MAX_TEXT_CHARS = 80_000;
const MIN_TEXT_CHARS = 10;

const corsHeaders = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers":
    "authorization, x-client-info, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
  "Access-Control-Max-Age": "86400",
};

function json(status: number, body: Record<string, unknown>): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json; charset=utf-8", ...corsHeaders },
  });
}

async function verifyCaller(req: Request): Promise<boolean> {
  const auth = req.headers.get("authorization") || "";
  const token = auth.replace(/^Bearer\s+/i, "").trim();
  if (!token) return false;
  if (SUPABASE_SERVICE_ROLE_KEY && token === SUPABASE_SERVICE_ROLE_KEY) return true;
  const supabase = createClient(SUPABASE_URL, SUPABASE_ANON_KEY);
  const { data, error } = await supabase.auth.getUser(token);
  return !error && !!data?.user;
}

const SYSTEM_PROMPT = `You are the structure reader for ClassHub's Text to PDF tool. You receive raw pasted text (an exam paper, notes, or a chapter) and return it as a structured block list. A separate layout engine positions the blocks on A4 pages, so you only decide WHAT each piece of text is, never coordinates.

Return one JSON object with this shape:
{
  "header": {
    "institutions": ["college or university line"],
    "titles": ["exam or paper title"],
    "subtitles": ["subject, class or other centred subtitle"],
    "meta": [{"text": "Subject: ...", "right": false}]
  },
  "blocks": [
    {"kind": "heading", "text": "...", "level": 1, "align": "center"},
    {"kind": "section", "title": "Section A", "marks": "...", "instruction": "..."},
    {"kind": "question", "label": "1.", "text": "...", "marks": "(5)", "options": [{"label": "A.", "text": "..."}], "extra": [{"kind": "line", "text": "...", "align": "left"}]},
    {"kind": "paragraph", "text": "...", "align": "left"},
    {"kind": "instruction", "text": "..."},
    {"kind": "choice", "text": "OR"},
    {"kind": "marks", "text": "(5)"},
    {"kind": "list", "items": [{"text": "...", "ordered": true, "index": 1, "level": 0}]},
    {"kind": "table", "rows": [["h1", "h2"], ["a", "b"]], "header": true},
    {"kind": "separator"}
  ]
}

Rules:
- Preserve every word, number, Sanskrit term and Devanagari character exactly as pasted. Never summarise, translate, reorder or invent content.
- Keep the document order. Every non-empty source line must end up somewhere in the output.
- Put the institution, exam title, subject/class lines and marks/time pairs in "header" (meta pairs like "Subject: ..." with right:true when printed at the right edge).
- A short standalone line that names the content below it is a heading/section title, not a paragraph.
- Numbered questions ("1.", "Q2", "प्रश्न 3") are "question". Their sub-parts, continuation lines and "OR" alternatives go in "extra" (kind "line"), and multiple-choice answers go in "options" with their printed labels.
- Use "marks" for standalone marks lines like "(5 marks)" or "1x6=6", and section marks in the section's "marks".
- Rows separated by | or tabs, or clearly aligned columns, are a "table".
- If a line is ambiguous, use "paragraph". Never drop it.
- No Markdown, no commentary. Return only the JSON object.`;

const ALLOWED_KINDS = new Set([
  "heading", "section", "question", "paragraph", "instruction",
  "choice", "marks", "list", "table", "separator",
]);

type JsonRecord = Record<string, unknown>;

function safeString(value: unknown, max = 20_000): string {
  if (typeof value !== "string") return "";
  return value.replace(/\u0000/g, "").slice(0, max);
}

function parseJsonObject(text: string): JsonRecord | null {
  let clean = String(text || "").trim();
  clean = clean.replace(/^```(?:json)?\s*/i, "").replace(/```\s*$/i, "").trim();
  const start = clean.indexOf("{");
  const end = clean.lastIndexOf("}");
  if (start === -1 || end === -1 || end <= start) return null;
  try {
    const value = JSON.parse(clean.slice(start, end + 1));
    return value && typeof value === "object" && !Array.isArray(value) ? value : null;
  } catch {
    return null;
  }
}

function blockText(block: JsonRecord): string {
  const parts = [
    safeString(block.text),
    safeString(block.title),
    safeString(block.marks),
    safeString(block.instruction),
  ];
  const options = Array.isArray(block.options) ? block.options : [];
  for (const option of options) {
    if (option && typeof option === "object") {
      const o = option as JsonRecord;
      parts.push(safeString(o.label), safeString(o.text));
    }
  }
  const extra = Array.isArray(block.extra) ? block.extra : [];
  for (const line of extra) {
    if (line && typeof line === "object") parts.push(safeString((line as JsonRecord).text));
  }
  const items = Array.isArray(block.items) ? block.items : [];
  for (const item of items) {
    if (item && typeof item === "object") parts.push(safeString((item as JsonRecord).text));
  }
  const rows = Array.isArray(block.rows) ? block.rows : [];
  for (const row of rows) {
    if (Array.isArray(row)) for (const cell of row) parts.push(safeString(cell));
  }
  return parts.filter(Boolean).join(" ");
}

function headerText(header: JsonRecord | null): string {
  if (!header) return "";
  const parts: string[] = [];
  for (const key of ["institutions", "titles", "subtitles"]) {
    const list = Array.isArray(header[key]) ? header[key] as unknown[] : [];
    for (const item of list) parts.push(safeString(item));
  }
  const meta = Array.isArray(header.meta) ? header.meta : [];
  for (const pair of meta) {
    if (pair && typeof pair === "object") parts.push(safeString((pair as JsonRecord).text));
    else parts.push(safeString(pair));
  }
  return parts.filter(Boolean).join(" ");
}

function wordSet(text: string): Set<string> {
  return new Set(text.toLowerCase().match(/[a-z0-9\u0900-\u097F]{3,}/g) || []);
}

function acceptable(source: string, header: JsonRecord | null, blocks: JsonRecord[]): boolean {
  if (!blocks.length) return false;
  if (blocks.length > 2500) return false;
  for (const block of blocks) {
    const kind = safeString(block.kind);
    if (!ALLOWED_KINDS.has(kind)) return false;
  }
  const produced = headerText(header) + " " + blocks.map(blockText).join(" ");
  if (!produced.trim()) return false;
  const ratio = produced.length / Math.max(1, source.length);
  if (ratio < 0.55 || ratio > 2.2) return false;
  const sourceWords = wordSet(source);
  if (sourceWords.size >= 20) {
    const outWords = wordSet(produced);
    let found = 0;
    for (const word of sourceWords) if (outWords.has(word)) found++;
    if (found / sourceWords.size < 0.6) return false;
  }
  return true;
}

function normalizeResult(parsed: JsonRecord): { header: JsonRecord | null; blocks: JsonRecord[] } {
  const header = parsed.header && typeof parsed.header === "object" && !Array.isArray(parsed.header)
    ? parsed.header as JsonRecord
    : null;
  const rawBlocks = Array.isArray(parsed.blocks) ? parsed.blocks : [];
  const blocks: JsonRecord[] = [];
  for (const raw of rawBlocks) {
    if (raw && typeof raw === "object" && !Array.isArray(raw)) blocks.push(raw as JsonRecord);
  }
  return { header, blocks };
}

async function callModel(model: string, raw: string): Promise<string> {
  const request = (withFormat: boolean): JsonRecord => {
    const body: JsonRecord = {
      model,
      temperature: 0,
      max_tokens: Math.min(16_000, Math.max(2_000, Math.ceil(raw.length / 2))),
      messages: [
        { role: "system", content: SYSTEM_PROMPT },
        { role: "user", content: `Structure this text:\n\n${raw}` },
      ],
    };
    if (withFormat) body.response_format = { type: "json_object" };
    return body;
  };
  const send = async (withFormat: boolean): Promise<Response> => fetch(`${OPENROUTER_BASE}/chat/completions`, {
    method: "POST",
    headers: {
      "Authorization": `Bearer ${OPENROUTER_API_KEY}`,
      "Content-Type": "application/json",
      "HTTP-Referer": "https://sudarshansiddarama-cell.github.io/ClassHub/",
      "X-Title": "ClassHub Text to PDF",
    },
    body: JSON.stringify(request(withFormat)),
    signal: AbortSignal.timeout(AI_TIMEOUT_MS),
  });
  let response = await send(true);
  if (response.status === 400) {
    /* Some free models do not accept response_format; retry without it. */
    const detail = await response.text();
    if (/response_format|structured/i.test(detail)) {
      response = await send(false);
    } else {
      throw new Error(`OpenRouter 400: ${detail.slice(0, 300)}`);
    }
  }
  if (!response.ok) {
    const detail = await response.text();
    throw new Error(`OpenRouter ${response.status}: ${detail.slice(0, 300)}`);
  }
  const data = await response.json();
  return String(data?.choices?.[0]?.message?.content ?? "").trim();
}

async function structureWithModel(model: string, raw: string): Promise<{ header: JsonRecord | null; blocks: JsonRecord[] } | null> {
  const output = await callModel(model, raw);
  const parsed = parseJsonObject(output);
  if (!parsed) return null;
  const result = normalizeResult(parsed);
  return acceptable(raw, result.header, result.blocks) ? result : null;
}

export default async function handler(req: Request): Promise<Response> {
  if (req.method === "OPTIONS") return new Response(null, { status: 204, headers: corsHeaders });
  if (req.method !== "POST") return json(405, { error: "Method not allowed." });
  if (!(await verifyCaller(req))) {
    return json(401, { error: "Please sign in again." });
  }
  if (!OPENROUTER_API_KEY) {
    return json(500, { error: "AI structure reading is not configured." });
  }

  let body: { text?: unknown };
  try {
    body = await req.json();
  } catch {
    return json(400, { error: "Invalid JSON body." });
  }
  const text = safeString(body.text, MAX_TEXT_CHARS + 1);
  if (text.trim().length < MIN_TEXT_CHARS) {
    return json(400, { error: "Paste some text first." });
  }
  if (text.length > MAX_TEXT_CHARS) {
    return json(413, { error: `Text over ${MAX_TEXT_CHARS.toLocaleString()} characters is read by the built-in formatter.` });
  }

  const started = Date.now();
  const models = [PRIMARY_MODEL, FALLBACK_MODEL].filter((m, i, all) => m && all.indexOf(m) === i);
  for (const model of models) {
    try {
      const result = await structureWithModel(model, text);
      if (result) {
        return json(200, {
          header: result.header,
          blocks: result.blocks,
          model,
          ms: Date.now() - started,
        });
      }
      console.warn("structure-text: unacceptable output from", model);
    } catch (error) {
      console.warn("structure-text: model failed", model, (error as Error)?.message);
    }
  }
  return json(502, { error: "The AI could not read this text. The built-in formatter will be used." });
}

Deno.serve(handler);

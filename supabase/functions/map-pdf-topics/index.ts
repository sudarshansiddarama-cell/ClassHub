/**
 * ClassHub map-pdf-topics Edge Function.
 *
 * After a notes PDF is uploaded, this reads the book (already extracted into
 * public.pdfs.content_text) and uses AI to match each NCISM syllabus topic to
 * the page where it appears. Results are written to
 * public.syllabus_topics.linked_pdf_id / linked_page so tapping a topic in the
 * Progress Tracker opens the PDF at exactly that page.
 *
 * Request:  POST { pdfId: number, subject: string }
 * Auth:     signed-in user's Supabase access token, or service-role key.
 * Secrets:  GROQ_API_KEY (required), GROQ_MODEL (optional)
 */

import { createClient } from "npm:@supabase/supabase-js@2";

const SUPABASE_URL = Deno.env.get("SUPABASE_URL") ?? "";
const SUPABASE_ANON_KEY =
  Deno.env.get("SUPABASE_ANON_KEY")
  ?? Deno.env.get("SUPABASE_PUBLISHABLE_KEY")
  ?? "";
const SUPABASE_SERVICE_ROLE_KEY =
  Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "";
const GROQ_API_KEY = Deno.env.get("GROQ_API_KEY") ?? "";
const GROQ_MODEL = Deno.env.get("GROQ_MODEL") || "openai/gpt-oss-120b";
const GROQ_TIMEOUT_MS = 35_000;

const MAX_PAGE_CHARS = 2_500;   /* chars per page sent to AI */
const PAGES_PER_CALL = 5;       /* pages grouped into one AI call */
const MAX_PAGES_PER_REQUEST = 15; /* pages processed before returning progress */
const TIME_BUDGET_MS = 70_000;  /* stop before the 150s idle timeout */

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

function extractPage(contentText: string, page: number): string {
  const marker = `[[PAGE ${page}]]`;
  const start = contentText.indexOf(marker);
  if (start === -1) return "";
  const bodyStart = start + marker.length;
  const next = contentText.indexOf("[[PAGE ", bodyStart);
  return contentText.slice(bodyStart, next === -1 ? contentText.length : next).trim();
}

function pageCount(contentText: string): number {
  const matches = String(contentText || "").match(/\[\[PAGE (\d+)\]\]/g) || [];
  let max = 0;
  for (const marker of matches) {
    const n = parseInt(marker.replace(/[^0-9]/g, ""), 10);
    if (n > max) max = n;
  }
  return max;
}

async function callGroq(raw: string): Promise<string> {
  const response = await fetch("https://api.groq.com/openai/v1/chat/completions", {
    method: "POST",
    headers: {
      "Authorization": `Bearer ${GROQ_API_KEY}`,
      "Content-Type": "application/json",
    },
    body: JSON.stringify({
      model: GROQ_MODEL,
      temperature: 0,
      max_completion_tokens: 1_800,
      reasoning_effort: "low",
      include_reasoning: false,
      messages: [
        /* gpt-oss follows instructions best in the user message. */
        { role: "user", content: `${SYSTEM_PROMPT}\n\n${raw}` },
      ],
    }),
    signal: AbortSignal.timeout(GROQ_TIMEOUT_MS),
  });
  if (!response.ok) {
    const detail = await response.text().catch(() => "");
    const error = new Error(`Groq ${response.status}: ${detail.slice(0, 300)}`);
    (error as Error & { status?: number }).status = response.status;
    throw error;
  }
  const data = await response.json();
  return String(data?.choices?.[0]?.message?.content ?? "").trim();
}

const SYSTEM_PROMPT = `You map pages of an Ayurveda/Sanskrit textbook to NCISM syllabus topics.

You will receive:
1. The text of several consecutive pages (marked with [PAGE N]).
2. The NCISM topic list for one subject (each topic is a short chapter heading).

For each page, decide which topic(s) it primarily covers. A page may cover:
- exactly one topic -> return that topic name
- part of a topic -> return that topic name (the page where it starts)
- multiple topics -> return all relevant topic names
- none -> return "none"

Return ONLY a JSON object mapping page numbers to topic names, like:
{"5": "1. Introduction to Sanskrit Alphabets", "6": "2. Sangya prakarana", "7": "none"}

Rules:
- Match by meaning, not exact wording. The page may paraphrase the topic.
- If a topic starts mid-page, still map that page to the topic.
- Use the exact topic names from the list. Do not invent topics.
- If unsure, return "none" rather than guessing.
- Topics not found on any page: omit them from the output (they stay unlinked).
- Return valid JSON only, no markdown fences, no commentary.`;

// Groq can retry on 429.
async function callGroqWithRetry(raw: string): Promise<string> {
  let lastError: unknown = null;
  for (let attempt = 0; attempt < 3; attempt++) {
    try {
      return await callGroq(raw);
    } catch (error) {
      lastError = error;
      const status = (error as { status?: number })?.status;
      if (status === 429 && attempt < 2) {
        await new Promise((resolve) => setTimeout(resolve, 1500 * (attempt + 1)));
        continue;
      }
      throw error;
    }
  }
  throw lastError instanceof Error ? lastError : new Error("Groq failed.");
}

function parseMapOutput(text: string): Record<string, string> {
  try {
    const cleaned = text
      .replace(/^```(?:json)?\s*/i, "")
      .replace(/```\s*$/i, "")
      .trim();
    const parsed = JSON.parse(cleaned);
    if (parsed && typeof parsed === "object" && !Array.isArray(parsed)) {
      const out: Record<string, string> = {};
      for (const [k, v] of Object.entries(parsed)) {
        out[String(k)] = typeof v === "string" ? v : String(v ?? "");
      }
      return out;
    }
  } catch {
    /* fall through to regex salvage */
  }
  /* Salvage: extract "N: topic name" lines. */
  const out: Record<string, string> = {};
  const lineRe = /"(\d+)"\s*:?\s*"([^"]+)"/g;
  let m;
  while ((m = lineRe.exec(text))) out[m[1]] = m[2];
  return out;
}

export default async function handler(req: Request): Promise<Response> {
  if (req.method === "OPTIONS") return new Response(null, { status: 204, headers: corsHeaders });
  if (req.method !== "POST") return json(405, { error: "Method not allowed." });
  if (!(await verifyCaller(req))) {
    return json(401, { error: "Please sign in again." });
  }
  if (!GROQ_API_KEY) {
    return json(500, { error: "AI topic mapping is not configured." });
  }

  let body: { pdfId?: unknown; subject?: unknown; startPage?: unknown; skipMapped?: unknown };
  try {
    body = await req.json();
  } catch {
    return json(400, { error: "Invalid JSON body." });
  }
  const pdfId = Number(body.pdfId);
  const subject = String(body.subject || "").trim();
  const skipMapped = body.skipMapped === true;
  const startPage = Math.max(1, Number(body.startPage) || 1);
  if (!Number.isInteger(pdfId) || pdfId <= 0) {
    return json(400, { error: "A valid PDF is required." });
  }
  if (!subject) {
    return json(400, { error: "A subject is required." });
  }

  const supabase = createClient(SUPABASE_URL, SUPABASE_SERVICE_ROLE_KEY);

  /* ---- Read the PDF ---- */
  const { data: pdf, error: pdfError } = await supabase
    .from("pdfs")
    .select("id,file_name,subject,content_text")
    .eq("id", pdfId)
    .maybeSingle();
  if (pdfError) {
    return json(500, { error: "Could not read this book." });
  }
  if (!pdf) return json(404, { error: "Book not found." });

  const contentText = String(pdf.content_text || "");
  const totalPages = pageCount(contentText);
  if (totalPages === 0) {
    return json(400, { error: "This PDF has no detectable pages." });
  }

  /* ---- Read the NCISM topic list for the subject ---- */
  let topicQuery = supabase
    .from("syllabus_topics")
    .select("id,topic,chapter,chapter_section,position,linked_pdf_id,linked_page")
    .eq("subject", subject)
    .order("position", { ascending: true });
  if (skipMapped) {
    topicQuery = topicQuery.is("linked_pdf_id", null);
  }
  const { data: topics, error: topicsError } = await topicQuery;
  if (topicsError) {
    return json(500, { error: "Could not load syllabus topics." });
  }
  if (!topics || topics.length === 0) {
    return json(400, { error: `No syllabus topics found for "${subject}".` });
  }

  const topicList = topics.map((t) => t.topic).join("\n");

  /* ---- Map pages to topics in small batches, within a time budget ---- */
  const mapping: Record<string, string> = {};
  const errors: Array<{ page: number; error: string }> = [];
  const deadline = Date.now() + TIME_BUDGET_MS;
  let page = startPage;
  let pagesProcessed = 0;
  let successfulBatches = 0;
  let consecutiveErrors = 0;

  while (
    page <= totalPages &&
    pagesProcessed < MAX_PAGES_PER_REQUEST &&
    Date.now() < deadline
  ) {
    const end = Math.min(page + PAGES_PER_CALL - 1, totalPages);
    const parts: string[] = [];
    for (let p = page; p <= end; p++) {
      const pageText = extractPage(contentText, p).slice(0, MAX_PAGE_CHARS);
      if (pageText) parts.push(`[PAGE ${p}]\n${pageText}`);
    }
    const prompt =
      `NCISM topic list for "${subject}":\n${topicList}\n\n` +
      `Pages to map:\n${parts.join("\n\n")}\n\n` +
      `Return JSON mapping page number -> topic name:`;
    try {
      const result = await callGroqWithRetry(prompt);
      const pageMap = parseMapOutput(result);
      for (const [pageStr, topicName] of Object.entries(pageMap)) {
        const p = parseInt(pageStr, 10);
        if (!Number.isInteger(p) || p < page || p > end) continue;
        if (!topicName || topicName.toLowerCase() === "none") continue;
        if (!mapping[String(p)]) mapping[String(p)] = topicName;
      }
      successfulBatches++;
      consecutiveErrors = 0;
    } catch (error) {
      for (let p = page; p <= end; p++) {
        errors.push({ page: p, error: String((error as Error).message) });
      }
      consecutiveErrors++;
      if (consecutiveErrors >= 2) {
        pagesProcessed += end - page + 1;
        page = end + 1;
        break;
      }
    }
    pagesProcessed += end - page + 1;
    page = end + 1;
  }

  /* If the AI failed for every batch, let the client fall back instead of
     reporting a successful mapping with zero links. */
  if (successfulBatches === 0 && errors.length > 0) {
    return json(502, {
      error: "The AI service could not map this book right now.",
      details: errors.slice(0, 3),
    });
  }

  const nextPage = page <= totalPages ? page : null;
  const done = nextPage === null;

  /* ---- Resolve topic names to topic ids ---- */
  const normalize = (value: string) =>
    String(value || "")
      .toLowerCase()
      .replace(/^[\s\d.)(]+/, "")
      .replace(/\s+/g, " ")
      .trim();
  const topicByName = new Map<string, { id: string; topic: string; linked_pdf_id?: number; linked_page?: number }>();
  for (const t of topics) {
    topicByName.set(t.topic, t);
    const key = normalize(t.topic);
    if (!topicByName.has(key)) topicByName.set(key, t);
  }
  const findTopic = (name: string) =>
    topicByName.get(name) || topicByName.get(normalize(name));

  /* ---- Write links to syllabus_topics (earliest page wins) ---- */
  const assigned = new Set<string>();
  let linked = 0;
  for (const [pageStr, topicName] of Object.entries(mapping)) {
    const t = findTopic(topicName);
    if (!t || assigned.has(t.id)) continue;
    const page = parseInt(pageStr, 10);
    if (t.linked_pdf_id === pdfId && t.linked_page != null && t.linked_page <= page) {
      continue;
    }
    const { error } = await supabase
      .from("syllabus_topics")
      .update({ linked_pdf_id: pdfId, linked_page: page })
      .eq("id", t.id);
    if (!error) {
      assigned.add(t.id);
      linked++;
    }
  }

  return json(200, {
    ok: true,
    pdfId,
    subject,
    skipMapped,
    totalPages,
    startPage,
    nextPage,
    done,
    pagesProcessed,
    topicsTotal: topics.length,
    topicsMapped: linked,
    mapping,
    errors,
  });
}

Deno.serve(handler);

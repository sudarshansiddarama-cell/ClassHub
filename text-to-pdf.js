/* ============================================================
   ClassHub — Text to PDF Generator
   Optional helper opened from the existing PDF upload panels.
   Parses HTML-like / Markdown formatting safely (never executes it),
   recognises exam-paper structure, and builds a print-quality A4 PDF
   entirely in the browser with pdf-lib + embedded Noto fonts.
   ============================================================ */
(function(){
  "use strict";

  /* ---------- constants ---------- */
  const A4 = { width: 595.28, height: 841.89 };
  const PAGE = {
    left: 52, right: 52, top: 48, bottom: 52,
    footer: 28, runningHeader: 24,
    get contentWidth(){ return A4.width - this.left - this.right; },
    get contentBottom(){ return this.bottom; }
  };
  const PDF_LIB_URLS = [
    "https://cdn.jsdelivr.net/npm/pdf-lib@1.17.1/dist/pdf-lib.min.js",
    "https://unpkg.com/pdf-lib@1.17.1/dist/pdf-lib.min.js"
  ];
  const FONTKIT_URLS = [
    "https://cdn.jsdelivr.net/npm/@pdf-lib/fontkit@1.1.1/dist/fontkit.umd.min.js",
    "https://unpkg.com/@pdf-lib/fontkit@1.1.1/dist/fontkit.umd.min.js"
  ];
  const REGENERATOR_URLS = [
    "https://cdn.jsdelivr.net/npm/regenerator-runtime@0.14.1/runtime.min.js",
    "https://unpkg.com/regenerator-runtime@0.14.1/runtime.min.js"
  ];
  const FONT_URLS = {
    latinRegular: [
      "https://cdn.jsdelivr.net/gh/googlefonts/noto-fonts@main/hinted/ttf/NotoSerif/NotoSerif-Regular.ttf",
      "https://raw.githubusercontent.com/googlefonts/noto-fonts/main/hinted/ttf/NotoSerif/NotoSerif-Regular.ttf"
    ],
    latinBold: [
      "https://cdn.jsdelivr.net/gh/googlefonts/noto-fonts@main/hinted/ttf/NotoSerif/NotoSerif-Bold.ttf",
      "https://raw.githubusercontent.com/googlefonts/noto-fonts/main/hinted/ttf/NotoSerif/NotoSerif-Bold.ttf"
    ],
    latinItalic: [
      "https://cdn.jsdelivr.net/gh/googlefonts/noto-fonts@main/hinted/ttf/NotoSerif/NotoSerif-Italic.ttf",
      "https://raw.githubusercontent.com/googlefonts/noto-fonts/main/hinted/ttf/NotoSerif/NotoSerif-Italic.ttf"
    ],
    devaRegular: [
      "https://cdn.jsdelivr.net/gh/googlefonts/noto-fonts@main/hinted/ttf/NotoSerifDevanagari/NotoSerifDevanagari-Regular.ttf",
      "https://raw.githubusercontent.com/googlefonts/noto-fonts/main/hinted/ttf/NotoSerifDevanagari/NotoSerifDevanagari-Regular.ttf"
    ],
    devaBold: [
      "https://cdn.jsdelivr.net/gh/googlefonts/noto-fonts@main/hinted/ttf/NotoSerifDevanagari/NotoSerifDevanagari-Bold.ttf",
      "https://raw.githubusercontent.com/googlefonts/noto-fonts/main/hinted/ttf/NotoSerifDevanagari/NotoSerifDevanagari-Bold.ttf"
    ]
  };
  const DANGEROUS_TAGS = new Set(["script","style","iframe","object","embed","svg","img","video","audio","link","meta","form","input","button","select","textarea","canvas","noscript","template","base","title"]);
  const BLOCK_TAGS = new Set(["div","p","section","article","header","footer","main","aside","blockquote","h1","h2","h3","h4","h5","h6","figure","figcaption","address"]);
  const DEVANAGARI_RE = /[\u0900-\u097F\u1CD0-\u1CFF\uA8E0-\uA8FF\u200C\u200D]/;
  const SECTION_RE = /^(?:section|part|खण्ड|खंड|भाग)\b|^(?:mcq|multiple[\s-]+choice|objective|short[\s-]+(?:answer|essay|question)|long[\s-]+(?:answer|essay|question)|very[\s-]+short|one[\s-]+word|fill[\s-]+in[\s-]+the[\s-]+blanks|match[\s-]+the[\s-]+following|true[\s-]+or[\s-]+false|assertion|case[\s-]+study|बहुविकल्प|बहुविकल्पीय|वस्तुनिष्ठ|लघु[\s-]+उत्तरीय|दीर्घ[\s-]+उत्तरीय|अति[\s-]+लघु|रिक्त[\s-]+स्थान|सत्य[\s-]*\/?[\s-]*असत्य|मिलान)/i;
  const META_KEY_RE = /^(subject|batch|class|semester|year|paper|exam(?:ination)?|date|roll|name|enrol|course|branch|section|medium|time|duration|total\s*marks|maximum\s*marks|full\s*marks|m\.?m\.?|marks|instructions?|विषय|बैच|कक्षा|सेमेस्टर|वर्ष|प्रश्नपत्र|परीक्षा|दिनांक|नाम|क्रमांक|पाठ्यक्रम|शाखा|माध्यम|समय|अवधि|पूर्णांक|कुल\s*अंक|निर्देश)\s*[:：]/i;
  const RIGHT_META_RE = /(total\s*marks|maximum\s*marks|full\s*marks|m\.?m\.?|marks|time|duration|पूर्णांक|कुल\s*अंक|समय|अवधि|अंक)/i;
  const INSTITUTION_RE = /(college|university|institute|vidyapeeth|vidyalaya|mahavidyalaya|sansthan|academy|faculty|department|society|association|league|महाविद्यालय|विश्वविद्यालय|संस्थान|विद्यापीठ|आयुर्वेद|वैद्यकीय|विद्यालय)/i;
  const EXAM_TITLE_RE = /(examination|exam\b|test\b|question\s*paper|paper\b|pariksha|assessment|अर्धवार्षिक|वार्षिक|परीक्षा|प्रश्न[\s-]*पत्र|सत्र|मूल्यांकन)/i;
  const QUESTION_RE = /^(\s*(?:(?:Q(?:uestion)?|प्र(?:श्न)?)\.?\s*)?(?:\d{1,3}|[०-९]{1,3})\s*(?:[)\]:\-–—]|\.(?!\d))\s*)(.*)$/i;
  const PAREN_QUESTION_RE = /^(\s*\(\s*(?:\d{1,3}|[०-९]{1,3})\s*\)\s*)(.*)$/;
  const OPTION_RE = /^\s*(?:\(([a-dA-Dकखगघअबसद])\)|([a-dA-Dकखगघअबसद])[.)])\s*(.*)$/;
  const ROMAN_OPTION_RE = /^\s*(?:\((i|ii|iii|iv|v|vi)\)|(i|ii|iii|iv|v|vi)[.)])\s+(.*)$/i;
  const INLINE_OPTION_RE = /(^|\s)(?:\(([a-dA-Dकखगघअबसद])\)|([a-dA-Dकखगघअबसद])[.)])\s+/g;
  const MARKS_DIST_RE = /\b(\d{1,3})\s*[x×]\s*(\d{1,3})\s*[=–-]\s*(\d{1,3})\b/i;
  const MARKS_ONLY_RE = /^(?:\[\s*(\d{1,3})\s*\]|\(\s*(\d{1,3})\s*(?:marks?|अंक)?\s*\)|(\d{1,3})\s*(?:marks?|अंक))\s*$/i;
  const INSTRUCTION_RE = /^(?:answer|attempt|all\s+questions|note\b|instructions?\b|general\s+instructions?|do\s+not|write\b|use\b|सभी\s+प्रश्न|निर्देश|ध्यान\s+दें|सभी\s+प्रश्नों)/i;
  const CHOICE_RE = /^(?:or|अथवा|वा)$/i;
  const MAX_SOURCE_CHARS = 200000;

  /* ---------- tiny utilities ---------- */
  const $ = id => document.getElementById(id);
  function esc(s){ return String(s == null ? "" : s); }
  function textOfRuns(runs){
    return (runs || []).map(r => r.text || "").join("");
  }
  function cleanText(s){
    return String(s || "").replace(/\u00a0/g, " ").replace(/[\t ]+/g, " ").trim();
  }
  function isAllCaps(s){
    const t = String(s || "");
    return /[A-Z]/.test(t) && t === t.toUpperCase() && !/[a-z]/.test(t);
  }
  function isBlankLine(line){
    return !line || !textOfRuns(line.runs).trim();
  }
  function cloneStyle(style){
    return { bold:!!style.bold, italic:!!style.italic, underline:!!style.underline };
  }
  function mergeRuns(runs){
    const out = [];
    (runs || []).forEach(run=>{
      if(!run.text) return;
      const last = out[out.length - 1];
      if(last && last.bold === !!run.bold && last.italic === !!run.italic && last.underline === !!run.underline){
        last.text += run.text;
      }else{
        out.push({ text:run.text, bold:!!run.bold, italic:!!run.italic, underline:!!run.underline });
      }
    });
    return out;
  }
  function trimRuns(runs){
    const list = (runs || []).map(r=>({ text:r.text, bold:!!r.bold, italic:!!r.italic, underline:!!r.underline }));
    while(list.length && !list[0].text.trim()) list.shift();
    if(list.length) list[0].text = list[0].text.replace(/^\s+/, "");
    while(list.length && !list[list.length - 1].text.trim()) list.pop();
    if(list.length) list[list.length - 1].text = list[list.length - 1].text.replace(/\s+$/, "");
    return mergeRuns(list);
  }
  function explodeRuns(runs){
    const chars = [];
    (runs || []).forEach(run=>{
      const style = cloneStyle(run);
      for(const ch of String(run.text || "")) chars.push({ ch, ...style });
    });
    return chars;
  }
  function runsFromSlice(runs, start, end){
    const chars = explodeRuns(runs);
    return mergeRuns(chars.slice(Math.max(0,start), Math.max(0,end)).map(c=>({
      text:c.ch, bold:c.bold, italic:c.italic, underline:c.underline
    })));
  }
  function graphemes(text){
    if(typeof Intl !== "undefined" && Intl.Segmenter){
      try{
        return [...new Intl.Segmenter(undefined, { granularity:"grapheme" }).segment(String(text))].map(s=>s.segment);
      }catch(e){ /* fall through */ }
    }
    return Array.from(String(text));
  }
  function digitsOf(text){
    const deva = "०१२३४५६७८९";
    return String(text || "").replace(/[०-९]/g, ch=>String(deva.indexOf(ch))).replace(/[^\d]/g, "");
  }
  function isDevanagariChar(ch){
    if(!ch) return false;
    const cp = ch.codePointAt(0);
    return (cp >= 0x0900 && cp <= 0x097F) ||
      (cp >= 0x1CD0 && cp <= 0x1CFF) ||
      (cp >= 0xA8E0 && cp <= 0xA8FF) ||
      cp === 0x200C || cp === 0x200D;
  }
  function styleAlign(el){
    const style = (el && el.getAttribute && el.getAttribute("style")) || "";
    const m = style.match(/text-align\s*:\s*(left|center|right|justify)/i);
    return m ? m[1].toLowerCase() : "";
  }
  function styleFlag(el, prop){
    const style = (el && el.getAttribute && el.getAttribute("style")) || "";
    if(prop === "bold") return /font-weight\s*:\s*(bold|600|700|800|900)/i.test(style);
    if(prop === "italic") return /font-style\s*:\s*italic/i.test(style);
    if(prop === "underline") return /text-decoration[^;]*underline/i.test(style);
    return false;
  }

  /* ============================================================
     1. SAFE HTML FLATTENER
     Parses HTML into inert DOM, strips active/unsafe elements,
     and keeps only text + a whitelist of formatting instructions.
     ============================================================ */
  function flattenHtml(source){
    const parser = new DOMParser();
    const doc = parser.parseFromString(String(source || ""), "text/html");
    const elements = [];
    let current = null;

    function blankLine(align){
      return { kind:"line", runs:[], align:align || "left", headingLevel:0, listItem:null, bold:false, italic:false, underline:false };
    }
    function ensureLine(ctx){
      if(!current){
        current = {
          kind:"line", runs:[], align:ctx.align || "left",
          headingLevel:ctx.headingLevel || 0, listItem:null,
          bold:!!ctx.bold, italic:!!ctx.italic, underline:!!ctx.underline
        };
      }
      return current;
    }
    function flushLine(force){
      if(current){
        if(current.runs.length || force) elements.push(current);
        current = null;
      }else if(force){
        elements.push(blankLine());
      }
    }
    function addText(text, ctx){
      const raw = String(text || "").replace(/\r\n?/g, "\n");
      if(!raw) return;
      if(!raw.trim()){
        /* A run of spaces between inline tags is meaningful (for example
           "Class: ...&nbsp;&nbsp;Time: ..."); indentation that contains a
           newline is just pretty-printed HTML and is ignored. */
        if(!/[\r\n]/.test(raw) && current && current.runs.length){
          const last = current.runs[current.runs.length - 1];
          last.text = String(last.text || "") + raw.replace(/\u00a0/g, " ");
        }
        return;
      }
      const parts = raw.split("\n");
      parts.forEach((part, idx)=>{
        if(idx > 0) flushLine(true);
        if(part){
          const line = ensureLine(ctx);
          line.runs.push({ text:part, bold:!!ctx.bold, italic:!!ctx.italic, underline:!!ctx.underline });
        }
      });
    }
    function collectLines(root, ctx){
      /* temporarily redirect the line collector into a local array */
      const backup = elements.slice();
      elements.length = 0;
      const outerCurrent = current;
      current = null;
      try{
        for(const child of [...root.childNodes]) walk(child, ctx);
        flushLine(false);
        return elements.splice(0, elements.length);
      }finally{
        current = outerCurrent;
        elements.length = 0;
        backup.forEach(x=>elements.push(x));
      }
    }
    function walk(node, ctx){
      if(!node) return;
      if(node.nodeType === 3){
        addText(node.nodeValue, ctx);
        return;
      }
      if(node.nodeType !== 1) return;
      const tag = String(node.tagName || "").toLowerCase();
      if(DANGEROUS_TAGS.has(tag)) return;
      if(tag === "br"){ flushLine(true); return; }
      if(tag === "hr"){
        flushLine(false);
        elements.push({ kind:"separator" });
        return;
      }
      if(tag === "table"){
        flushLine(false);
        const table = parseTable(node);
        if(table) elements.push(table);
        return;
      }
      if(tag === "ul" || tag === "ol"){
        flushLine(false);
        const list = parseList(node, 0);
        if(list && list.items.length) elements.push(list);
        return;
      }
      if(tag === "pre"){
        flushLine(false);
        const text = node.textContent || "";
        text.split(/\r?\n/).forEach((line, i)=>{
          if(i > 0) flushLine(true);
          if(line){
            const ln = ensureLine({ ...ctx, align:"left" });
            ln.runs.push({ text:line, bold:false, italic:false, underline:false });
          }
        });
        flushLine(false);
        return;
      }
      const isBlock = BLOCK_TAGS.has(tag);
      if(isBlock) flushLine(false);
      const next = { ...ctx };
      if(tag === "b" || tag === "strong") next.bold = true;
      if(tag === "i" || tag === "em") next.italic = true;
      if(tag === "u" || tag === "ins") next.underline = true;
      if(tag === "center") next.align = "center";
      if(/^h[1-6]$/.test(tag)){ next.headingLevel = Number(tag[1]) || 1; next.bold = true; }
      const align = node.getAttribute("align") || styleAlign(node);
      if(align) next.align = align;
      if(styleFlag(node, "bold")) next.bold = true;
      if(styleFlag(node, "italic")) next.italic = true;
      if(styleFlag(node, "underline")) next.underline = true;
      for(const child of [...node.childNodes]) walk(child, next);
      if(isBlock) flushLine(false);
    }
    function parseTable(tableEl){
      const rows = [];
      const trs = [...tableEl.querySelectorAll("tr")];
      trs.forEach(tr=>{
        if(tr.closest("table") !== tableEl) return;
        const cells = [...tr.children].filter(c=>/^(td|th)$/i.test(c.tagName));
        if(!cells.length) return;
        rows.push({
          header: cells.some(c=>/^th$/i.test(c.tagName)),
          cells: cells.map(cell=>{
            const lines = collectLines(cell, { align: cell.getAttribute("align") || styleAlign(cell) || "" });
            return {
              lines: lines.filter(l=>l.kind === "line").map(l=>trimRuns(l.runs)),
              align: cell.getAttribute("align") || styleAlign(cell) || "",
              header: /^th$/i.test(cell.tagName)
            };
          })
        });
      });
      return rows.length ? { kind:"table", rows } : null;
    }
    function parseList(listEl, level){
      const ordered = String(listEl.tagName).toLowerCase() === "ol";
      const start = Number(listEl.getAttribute("start") || 1) || 1;
      const items = [];
      const lis = [...listEl.children].filter(c=>String(c.tagName).toLowerCase() === "li");
      lis.forEach((li, idx)=>{
        const content = collectLines(li, {});
        const lines = content.filter(l=>l.kind === "line" && textOfRuns(l.runs).trim());
        const first = lines[0] || { runs:[] };
        items.push({
          runs: trimRuns(first.runs),
          extraLines: lines.slice(1).map(l=>trimRuns(l.runs)).filter(r=>textOfRuns(r).trim()),
          ordered, index: start + idx, level,
          marker: ordered ? String(start + idx) + "." : "•"
        });
        [...li.children].filter(c=>/^(ul|ol)$/i.test(c.tagName)).forEach(nested=>{
          const sub = parseList(nested, level + 1);
          if(sub) items.push(...sub.items);
        });
      });
      return { kind:"list", items };
    }

    const root = doc.body;
    walk(root, { align:"left", bold:false, italic:false, underline:false, headingLevel:0 });
    flushLine(false);

    /* collapse excessive blank lines and trim the ends */
    const cleaned = [];
    let blankRun = 0;
    elements.forEach(el=>{
      if(el.kind === "line" && isBlankLine(el)){
        blankRun++;
        if(blankRun <= 1) cleaned.push(el);
      }else{
        blankRun = 0;
        cleaned.push(el);
      }
    });
    while(cleaned.length && cleaned[0].kind === "line" && isBlankLine(cleaned[0])) cleaned.shift();
    while(cleaned.length && cleaned[cleaned.length - 1].kind === "line" && isBlankLine(cleaned[cleaned.length - 1])) cleaned.pop();
    return cleaned;
  }

  /* ============================================================
     2. MARKDOWN PASS (block markers + inline emphasis)
     ============================================================ */
  function applyInlineMarkdown(runs){
    const out = [];
    (runs || []).forEach(run=>{
      const text = String(run.text || "");
      if(!text) return;
      /* split on **bold**, __bold__, *italic*, _italic_ — only balanced markers */
      const re = /(\*\*|__)(.+?)\1|(\*|_)([^*_]+?)\3/g;
      let last = 0, m;
      while((m = re.exec(text)) !== null){
        if(m.index > last) out.push({ text:text.slice(last, m.index), bold:!!run.bold, italic:!!run.italic, underline:!!run.underline });
        if(m[1]){
          out.push({ text:m[2], bold:true, italic:!!run.italic, underline:!!run.underline });
        }else{
          out.push({ text:m[4], bold:!!run.bold, italic:true, underline:!!run.underline });
        }
        last = m.index + m[0].length;
      }
      if(last < text.length) out.push({ text:text.slice(last), bold:!!run.bold, italic:!!run.italic, underline:!!run.underline });
    });
    return mergeRuns(out);
  }

  function stripPrefixFromLine(line, count){
    const runs = line.runs;
    const text = textOfRuns(runs);
    if(count <= 0) return line;
    return { ...line, runs: trimRuns(runsFromSlice(runs, count, text.length)) };
  }
  /* Text between the two marker symbols, keeping the original run styles. */
  function markerRuns(line, text, inner){
    const start = text.indexOf(inner);
    if(start < 0) return line.runs;
    return trimRuns(runsFromSlice(line.runs, start, start + inner.length));
  }

  function markdownPass(elements){
    const out = [];
    for(let i = 0; i < elements.length; i++){
      const el = elements[i];
      if(el.kind !== "line"){
        out.push(el);
        continue;
      }
      const line = { ...el, runs:applyInlineMarkdown(el.runs) };
      const text = textOfRuns(line.runs);
      if(!text.trim()){
        out.push(line);
        continue;
      }
      /* Flowchart block: [flow] ... [/flow]
         One node per line; "? " marks a decision and a leading "-> " is
         optional decoration. Nodes are drawn top to bottom with arrows. */
      if(/^\s*\[flow\]\s*$/i.test(text)){
        const nodes = [];
        let j = i + 1;
        for(; j < elements.length; j++){
          if(elements[j].kind !== "line") break;
          const inner = textOfRuns(elements[j].runs).trim();
          if(/^\s*\[\/flow\]\s*$/i.test(inner)){ j++; break; }
          if(!inner) continue;
          let kind = "process";
          let label = inner;
          if(/^\?/.test(label)){ kind = "decision"; label = label.replace(/^\?\s*/, ""); }
          label = label.replace(/^->\s*/, "").trim();
          if(label) nodes.push({ kind, text:label });
        }
        out.push({ kind:"flow", nodes });
        i = j - 1;
        continue;
      }
      /* Markdown table: header + separator */
      if(i + 1 < elements.length && elements[i+1].kind === "line" && text.includes("|")){
        const nextText = textOfRuns(elements[i+1].runs);
        if(/^\s*\|?\s*:?-{2,}:?\s*(\|\s*:?-{2,}:?\s*)+\|?\s*$/.test(nextText)){
          const aligns = splitTableAligns(nextText);
          const rows = [{
            header:true,
            cells:splitTableRow(text, aligns).map(cell=>({ ...cell, header:true }))
          }];
          let j = i + 2;
          while(j < elements.length && elements[j].kind === "line" && textOfRuns(elements[j].runs).includes("|")){
            rows.push({ header:false, cells:splitTableRow(textOfRuns(elements[j].runs), aligns) });
            j++;
          }
          out.push({ kind:"table", rows, markdown:true });
          i = j - 1;
          continue;
        }
      }
      /* ClassHub block markers, a symbol on both sides of the line:
         === chapter ===   == section ==   = sub-heading =   ~ shloka ~ */
      let mark = text.match(/^\s*===\s*(.+?)\s*===\s*$/);
      if(mark){
        out.push({ ...line, headingLevel:1, bold:true, align:"center", markerHeading:true,
          runs:applyInlineMarkdown(markerRuns(line, text, mark[1])) });
        continue;
      }
      mark = text.match(/^\s*==\s*(.+?)\s*==\s*$/);
      if(mark){
        out.push({ ...line, headingLevel:2, bold:true, markerHeading:true,
          runs:applyInlineMarkdown(markerRuns(line, text, mark[1])) });
        continue;
      }
      mark = text.match(/^\s*=\s*(.+?)\s*=\s*$/);
      if(mark){
        out.push({ ...line, headingLevel:3, bold:true, markerHeading:true,
          runs:applyInlineMarkdown(markerRuns(line, text, mark[1])) });
        continue;
      }
      mark = text.match(/^\s*~\s*(.+?)\s*~\s*$/);
      if(mark){
        out.push({ ...line, shloka:true, blockquote:true, italic:true, align:"center", markerHeading:true,
          runs:applyInlineMarkdown(markerRuns(line, text, mark[1])) });
        continue;
      }
      /* Markdown heading */
      const h = text.match(/^\s{0,3}(#{1,6})\s+(.+)$/);
      if(h){
        const stripped = stripPrefixFromLine(line, h[0].length - h[2].length);
        out.push({ ...stripped, headingLevel:Math.min(6, h[1].length), bold:true, runs:applyInlineMarkdown(stripped.runs) });
        continue;
      }
      /* horizontal rule */
      if(/^\s{0,3}([-*_])(?:\s*\1){2,}\s*$/.test(text)){
        out.push({ kind:"separator" });
        continue;
      }
      /* blockquote */
      const q = text.match(/^\s{0,3}>\s?(.*)$/);
      if(q){
        const stripped = stripPrefixFromLine(line, text.length - q[1].length);
        out.push({ ...stripped, blockquote:true, italic:true, runs:applyInlineMarkdown(stripped.runs) });
        continue;
      }
      /* unordered list */
      const ul = text.match(/^(\s*)([-*+])\s+(.*)$/);
      if(ul){
        const stripped = stripPrefixFromLine(line, ul[0].length - ul[3].length);
        out.push({
          ...stripped, listItem:{ ordered:false, level:Math.floor(ul[1].length / 2), marker:"•" },
          runs:applyInlineMarkdown(stripped.runs)
        });
        continue;
      }
      /* ordered list */
      const ol = text.match(/^(\s*)(\d{1,3})[.)]\s+(.*)$/);
      if(ol){
        const stripped = stripPrefixFromLine(line, ol[0].length - ol[3].length);
        out.push({
          ...stripped, listItem:{ ordered:true, level:Math.floor(ol[1].length / 2), index:Number(ol[2]), marker:ol[2] + "." },
          runs:applyInlineMarkdown(stripped.runs)
        });
        continue;
      }
      out.push(line);
    }
    return out;
  }
  function splitTableRow(text, aligns){
    let s = String(text || "").trim();
    if(s.startsWith("|")) s = s.slice(1);
    if(s.endsWith("|")) s = s.slice(0, -1);
    return s.split("|").map((cell, idx)=>({
      lines:[applyInlineMarkdown([{ text:cell.trim(), bold:false, italic:false, underline:false }])].filter(r=>textOfRuns(r).trim()),
      align: aligns && aligns[idx] ? aligns[idx] : "",
      header:false
    }));
  }
  function splitTableAligns(separator){
    let s = String(separator || "").trim();
    if(s.startsWith("|")) s = s.slice(1);
    if(s.endsWith("|")) s = s.slice(0, -1);
    return s.split("|").map(cell=>{
      const c = cell.trim();
      if(/^:-+:$/.test(c)) return "center";
      if(/^-+:$/.test(c)) return "right";
      return "left";
    });
  }

  /* ============================================================
     3. STRUCTURE RECOGNITION
     ============================================================ */
  function isSectionHeading(text){
    const t = cleanText(text);
    if(!t || t.length > 130) return false;
    const noNumber = t.replace(/^\s*(?:\d{1,3}|[०-९]{1,3})[.)]\s*/, "");
    if(SECTION_RE.test(noNumber)) return true;
    if(/\b(?:multiple\s+choice|short\s+essay|long\s+answer|objective)\s+questions?\b/i.test(t) && t.length < 110) return true;
    return false;
  }
  function questionMatch(text){
    return String(text || "").match(QUESTION_RE) || String(text || "").match(PAREN_QUESTION_RE);
  }
  function isMarksDistribution(text){
    return MARKS_DIST_RE.test(String(text || ""));
  }
  function isMarksOnly(text){
    return MARKS_ONLY_RE.test(cleanText(text));
  }
  function isInstructionLine(text){
    const t = cleanText(text);
    return !!t && t.length < 220 && INSTRUCTION_RE.test(t);
  }
  function isChoiceLine(text){
    return CHOICE_RE.test(cleanText(text));
  }
  function isInstitutionLine(text){
    const t = cleanText(text);
    return !!t && t.length < 180 && INSTITUTION_RE.test(t) && !/[:：]/.test(t);
  }
  function isSocietyLine(text){
    return /\b(?:society|association|league)\b/i.test(cleanText(text || ""));
  }
  function isExamTitleLine(text){
    const t = cleanText(text);
    return !!t && t.length < 180 && EXAM_TITLE_RE.test(t);
  }
  function isMetaLine(text){
    const t = cleanText(text);
    if(!t) return false;
    if(META_KEY_RE.test(t)) return true;
    const pairs = splitMetaPairs(t);
    return pairs.length > 1 && pairs.filter(p=>/[:：]/.test(p)).length >= 2;
  }
  function isRightMeta(text){
    return RIGHT_META_RE.test(String(text || ""));
  }
  function splitMetaPairs(text){
    const t = String(text || "").trim();
    if(!t) return [];
    if(t.includes("|")){
      const parts = t.split("|").map(s=>s.trim()).filter(Boolean);
      if(parts.length > 1) return parts;
    }
    const parts = t.split(/\t+|\s{2,}/).map(s=>s.trim()).filter(Boolean);
    if(parts.length > 1 && parts.filter(p=>/[:：]/.test(p)).length >= 2) return parts;
    return [t];
  }
  function extractMarksDistribution(text){
    const t = String(text || "");
    const m = t.match(MARKS_DIST_RE);
    return m ? { text:m[0], index:m.index, length:m[0].length } : null;
  }
  function extractTrailingMarks(runs){
    const text = textOfRuns(runs);
    const patterns = [
      /\s*\[\s*\d{1,3}\s*\]\s*$/,
      /\s*\(\s*\d{1,3}\s*(?:marks?|अंक)\s*\)\s*$/i,
      /\s*(?:[-–—]\s*)?\d{1,3}\s*(?:marks?|अंक)\s*$/i,
      /\s*\(\s*\d{1,3}\s*\)\s*$/
    ];
    for(const re of patterns){
      const m = text.match(re);
      if(!m) continue;
      const token = m[0].trim();
      if(!token) continue;
      if(re === patterns[3] && text.slice(0, m.index).trim().length < 8) continue;
      const cut = m.index;
      return { runs:trimRuns(runsFromSlice(runs, 0, cut)), marks:token };
    }
    return { runs, marks:"" };
  }
  function optionFromText(text){
    const t = String(text || "");
    const m = t.match(OPTION_RE);
    if(m){
      return { label:(m[1] ? "(" + m[1] + ")" : (m[2] || "") + ")"), text:m[3] || "" };
    }
    const r = t.match(ROMAN_OPTION_RE);
    if(r){
      return { label:(r[1] ? "(" + r[1] + ")" : (r[2] || "") + ")"), text:r[3] || "" };
    }
    return null;
  }
  function splitInlineOptions(runs){
    const text = textOfRuns(runs);
    const matches = [];
    let m;
    INLINE_OPTION_RE.lastIndex = 0;
    while((m = INLINE_OPTION_RE.exec(text)) !== null){
      const markerStart = m.index + (m[1] ? m[1].length : 0);
      matches.push({
        markerStart,
        contentStart:m.index + m[0].length,
        label:(m[2] ? "(" + m[2] + ")" : (m[3] || "") + ")")
      });
      if(m[0].length === 0) INLINE_OPTION_RE.lastIndex++;
    }
    if(matches.length < 2) return null;
    const before = trimRuns(runsFromSlice(runs, 0, matches[0].markerStart));
    const options = matches.map((match, idx)=>{
      const end = idx + 1 < matches.length ? matches[idx + 1].markerStart : text.length;
      return {
        label:match.label,
        runs:trimRuns(runsFromSlice(runs, match.contentStart, end))
      };
    });
    return { before, options };
  }
  function parseQuestionLine(line){
    const text = textOfRuns(line.runs);
    const match = questionMatch(text);
    if(!match) return null;
    const prefix = match[1] || "";
    let bodyRuns = trimRuns(runsFromSlice(line.runs, prefix.length, text.length));
    const trailing = extractTrailingMarks(bodyRuns);
    bodyRuns = trailing.runs;
    let questionRuns = bodyRuns;
    let options = [];
    const inline = splitInlineOptions(bodyRuns);
    if(inline){
      questionRuns = inline.before;
      options = inline.options;
    }
    return {
      kind:"question",
      label:prefix.trim() || "•",
      number:digitsOf(prefix),
      runs:questionRuns,
      options,
      marks:trailing.marks,
      extra:[],
      align:line.align || "left"
    };
  }
  function parseOptionsFromLine(line, question){
    const text = textOfRuns(line.runs);
    const one = optionFromText(text);
    if(one){
      const bodyStart = text.length - one.text.length;
      let bodyRuns = trimRuns(runsFromSlice(line.runs, bodyStart, text.length));
      const inline = splitInlineOptions(bodyRuns);
      if(inline){
        if(inline.before.length && textOfRuns(inline.before).trim()){
          question.extra.push({ kind:"line", runs:inline.before, align:"left" });
        }
        question.options.push(...inline.options);
      }else{
        question.options.push({ label:one.label, runs:bodyRuns });
      }
      return true;
    }
    return false;
  }
  function parseSection(line){
    let runs = line.runs;
    let text = textOfRuns(runs);
    let marks = "";
    const dist = extractMarksDistribution(text);
    if(dist){
      marks = dist.text;
      runs = trimRuns(runsFromSlice(runs, 0, dist.index));
      text = textOfRuns(runs);
    }
    if(!text.trim()) return null;
    const centered = line.align === "center" || /^(?:section|part|खण्ड|खंड|भाग)/i.test(text) || isAllCaps(text);
    return {
      kind:"section", runs, marks, instruction:null,
      align:centered ? "center" : (line.align || "left")
    };
  }
  function buildHeader(headerLines){
    const header = { institutions:[], titles:[], subtitles:[], meta:[] };
    headerLines.forEach(line=>{
      const text = textOfRuns(line.runs);
      if(!text.trim()) return;
      if(isInstitutionLine(text)){
        if(isSocietyLine(text) && header.institutions.some(l => !isSocietyLine(textOfRuns(l.runs)))){
          header.institutions.unshift(line);
        }else{
          header.institutions.push(line);
        }
        return;
      }
      const pairs = splitMetaPairs(text);
      const metaPairs = pairs.filter(p=>META_KEY_RE.test(p) || (pairs.length > 1 && /[:：]/.test(p)));
      if(metaPairs.length && isMetaLine(text)){
        metaPairs.forEach(pair=>header.meta.push({ text:pair, right:isRightMeta(pair) }));
        return;
      }
      if(isExamTitleLine(text)){
        header.titles.push(line);
        return;
      }
      if(isRightMeta(text) || line.align === "right"){
        header.meta.push({ text, right:true });
        return;
      }
      if(line.align === "center" || line.headingLevel || line.bold || isAllCaps(text)){
        header.subtitles.push(line);
        return;
      }
      header.subtitles.push(line);
    });
    if(!header.institutions.length && !header.titles.length && header.subtitles.length){
      header.titles.push(header.subtitles.shift());
    }
    if(header.titles.length > 1){
      /* keep the first strong line as the institution/title, rest as subtitles */
      const extra = header.titles.splice(1);
      header.subtitles.unshift(...extra);
    }
    return header;
  }
  function analyze(elements){
    const headerLines = [];
    let i = 0;
    while(i < elements.length && elements[i].kind === "line" && isBlankLine(elements[i])) i++;
    const first = elements[i];
    const firstText = first && first.kind === "line" ? textOfRuns(first.runs) : "";
    const firstIsHeader = !!first && first.kind === "line" && (
      isInstitutionLine(firstText) || isExamTitleLine(firstText) || isMetaLine(firstText) ||
      isRightMeta(firstText) || first.align === "center" || first.align === "right" ||
      first.headingLevel || first.bold || isAllCaps(firstText)
    );
    if(firstIsHeader){
      while(i < elements.length && headerLines.length < 14){
        const el = elements[i];
        if(el.kind !== "line") break;
        if(isBlankLine(el)){ i++; continue; }
        const text = textOfRuns(el.runs);
        if(questionMatch(text) || isSectionHeading(text) || el.listItem || el.markerHeading) break;
        if(headerLines.length > 0 && text.length > 150) break;
        if(headerLines.length > 0 && !(
          isInstitutionLine(text) || isExamTitleLine(text) || isMetaLine(text) ||
          isRightMeta(text) || el.align === "center" || el.align === "right" ||
          el.headingLevel || el.bold || isAllCaps(text) ||
          (text.length < 90 && !/[.!?]$/.test(text))
        )) break;
        headerLines.push(el);
        i++;
      }
    }
    const header = buildHeader(headerLines);
    const blocks = [];
    let currentQuestion = null;
    let currentSection = null;
    let lastQuestionNumber = 0;
    let listMode = false;

    function closeQuestion(){ currentQuestion = null; }
    function addBlock(block){
      if(!block) return;
      blocks.push(block);
    }

    for(; i < elements.length; i++){
      const el = elements[i];
      if(el.kind === "separator"){
        closeQuestion(); listMode = false;
        addBlock({ kind:"separator" });
        continue;
      }
      if(el.kind === "table"){
        closeQuestion(); listMode = false;
        addBlock({ kind:"table", rows:el.rows });
        continue;
      }
      if(el.kind === "flow"){
        closeQuestion(); listMode = false;
        addBlock({ kind:"flow", nodes:el.nodes });
        continue;
      }
      if(el.kind === "list"){
        closeQuestion(); listMode = false;
        addBlock({ kind:"list", items:el.items });
        continue;
      }
      const text = textOfRuns(el.runs);
      if(!text.trim()){
        listMode = false;
        continue;
      }
      if(isSectionHeading(text)){
        closeQuestion(); listMode = false;
        const section = parseSection(el);
        if(section){
          /* attach a following marks-only / instruction line */
          let j = i + 1;
          while(j < elements.length && elements[j].kind === "line" && isBlankLine(elements[j])) j++;
          if(j < elements.length && elements[j].kind === "line"){
            const nextText = textOfRuns(elements[j].runs);
            if(!section.marks && (isMarksDistribution(nextText) || isMarksOnly(nextText))){
              section.marks = cleanText(nextText);
              i = j;
            }else if(isInstructionLine(nextText) && !questionMatch(nextText)){
              section.instruction = elements[j];
              i = j;
            }
          }
          addBlock(section);
          currentSection = section;
        }
        continue;
      }
      const qm = questionMatch(text);
      const qNumber = qm ? Number(digitsOf(qm[1])) || 0 : 0;
      const examContext = header.titles.length > 0 || header.institutions.length > 0 || header.meta.length > 0;
      const questionLike = qm && !listMode && (
        /^(?:q|question|प्रश्न)/i.test(text) ||
        examContext || currentSection ||
        /\?/.test(text) || isMarksDistribution(text) || isMarksOnly(text) ||
        (lastQuestionNumber > 0 && qNumber === lastQuestionNumber + 1) ||
        text.length > 55
      );
      if(questionLike){
        closeQuestion(); listMode = false;
        const q = parseQuestionLine(el);
        if(q){
          addBlock(q);
          currentQuestion = q;
          if(q.number) lastQuestionNumber = q.number;
          continue;
        }
      }
      if(currentQuestion){
        if(parseOptionsFromLine(el, currentQuestion)) continue;
        if(isMarksOnly(text)){
          if(!currentQuestion.marks) currentQuestion.marks = cleanText(text);
          else currentQuestion.extra.push({ kind:"line", runs:el.runs, align:el.align || "left" });
          continue;
        }
        if(isMarksDistribution(text)){
          addBlock({ kind:"marks", runs:el.runs, align:"right" });
          continue;
        }
        if(isChoiceLine(text)){
          currentQuestion.extra.push({ kind:"choice", runs:el.runs, align:"center" });
          continue;
        }
        if(isInstructionLine(text)){
          currentQuestion.extra.push({ kind:"line", runs:el.runs, align:el.align || "left", italic:true });
          continue;
        }
        if(isSectionHeading(text) || questionMatch(text)) continue;
        currentQuestion.extra.push({ kind:"line", runs:el.runs, align:el.align || "left" });
        continue;
      }
      if(isMarksDistribution(text)){
        addBlock({ kind:"marks", runs:el.runs, align:"right" });
        continue;
      }
      if(isInstructionLine(text) && !el.listItem){
        addBlock({ kind:"instruction", runs:el.runs, align:el.align || "left" });
        continue;
      }
      if(el.listItem){
        const items = [];
        let j = i;
        while(j < elements.length && elements[j].kind === "line" && elements[j].listItem){
          const item = elements[j];
          items.push({
            runs:item.runs, extraLines:[], ordered:item.listItem.ordered,
            index:item.listItem.index, level:item.listItem.level, marker:item.listItem.marker
          });
          j++;
        }
        addBlock({ kind:"list", items });
        i = j - 1;
        continue;
      }
      if(el.shloka){
        addBlock({ kind:"shloka", runs:el.runs, align:el.align || "center" });
        continue;
      }
      const endsWithColon = /[:：]\s*$/.test(text);
      if(endsWithColon || /\b(?:following|below|steps?|instructions?)\b/i.test(text)) listMode = true;
      if(el.headingLevel || isAllCaps(text) || (el.bold && text.length < 90) || (endsWithColon && text.length < 90)){
        addBlock({
          kind:"heading", runs:el.runs,
          level:el.headingLevel || (isAllCaps(text) ? 1 : 2),
          align:el.align || (isAllCaps(text) && text.length < 65 ? "center" : "left")
        });
        continue;
      }
      if(isChoiceLine(text)){
        addBlock({ kind:"choice", runs:el.runs, align:"center" });
        continue;
      }
      addBlock({ kind:"paragraph", runs:el.runs, align:el.align || "left", blockquote:!!el.blockquote });
    }
    return { header, blocks };
  }

  /* ============================================================
     4. ENGINE + FONTS (loaded only when the feature is opened)
     ============================================================ */
  const state = {
    enginePromise:null, fontPromise:null, fontBytes:null,
    context:null, lastText:"", lastResult:null, finalResult:null,
    previewPdf:null, previewPage:1, previewTotal:0, previewBytes:null,
    renderToken:0, generating:false, saving:false, saved:false, mobileTab:"edit",
    lastFocus:null, ready:false, draftTimer:0
  };

  function loadScript(urls){
    return new Promise((resolve, reject)=>{
      let idx = 0;
      function next(){
        if(idx >= urls.length){ reject(new Error("Could not load the PDF engine.")); return; }
        const src = urls[idx++];
        const script = document.createElement("script");
        script.src = src;
        script.async = true;
        script.onload = ()=>resolve();
        script.onerror = ()=>{ script.remove(); next(); };
        document.head.appendChild(script);
      }
      next();
    });
  }
  function ensureEngine(){
    if(state.enginePromise) return state.enginePromise;
    state.enginePromise = (async()=>{
      if(!window.regeneratorRuntime) await loadScript(REGENERATOR_URLS);
      if(!window.PDFLib) await loadScript(PDF_LIB_URLS);
      if(!window.fontkit) await loadScript(FONTKIT_URLS);
      if(!window.PDFLib || !window.fontkit) throw new Error("The PDF engine could not start.");
      return { PDFLib:window.PDFLib, fontkit:window.fontkit };
    })().catch(err=>{ state.enginePromise = null; throw err; });
    return state.enginePromise;
  }
  async function fetchFont(urls){
    let lastError = null;
    for(const url of urls){
      try{
        const res = await fetch(url, { cache:"force-cache" });
        if(!res.ok) throw new Error("HTTP " + res.status);
        return await res.arrayBuffer();
      }catch(err){ lastError = err; }
    }
    throw lastError || new Error("Could not load a document font.");
  }
  function ensureFonts(){
    if(state.fontPromise) return state.fontPromise;
    state.fontPromise = (async()=>{
      const keys = Object.keys(FONT_URLS);
      const buffers = await Promise.all(keys.map(k=>fetchFont(FONT_URLS[k])));
      const out = {};
      keys.forEach((k, i)=>{ out[k] = buffers[i]; });
      state.fontBytes = out;
      return out;
    })().catch(err=>{ state.fontPromise = null; throw err; });
    return state.fontPromise;
  }
  async function embedFonts(pdf){
    const bytes = await ensureFonts();
    /* Subsetting keeps shaped Devanagari glyphs (conjuncts and matras) in the
       width table. Embedding the full font leaves them out, so Sanskrit gets
       wrong spacing and appears broken. */
    const opts = { subset:true };
    const latinRegular = await pdf.embedFont(bytes.latinRegular, opts);
    const latinBold = await pdf.embedFont(bytes.latinBold, opts);
    const latinItalic = await pdf.embedFont(bytes.latinItalic, opts);
    const devaRegular = await pdf.embedFont(bytes.devaRegular, opts);
    const devaBold = await pdf.embedFont(bytes.devaBold, opts);
    return {
      latin:{ regular:latinRegular, bold:latinBold, italic:latinItalic },
      deva:{ regular:devaRegular, bold:devaBold }
    };
  }
  function tick(){ return new Promise(resolve=>setTimeout(resolve, 0)); }

  /* ============================================================
     5. TEXT MEASUREMENT + LINE LAYOUT
     ============================================================ */
  function fontForChar(ch, style, fonts){
    if(isDevanagariChar(ch)) return style.bold ? fonts.deva.bold : fonts.deva.regular;
    if(style.bold && style.italic) return fonts.latin.bold;
    if(style.bold) return fonts.latin.bold;
    if(style.italic) return fonts.latin.italic;
    return fonts.latin.regular;
  }
  function segmentsForText(text, style, size, fonts){
    const out = [];
    let buf = "", font = null;
    for(const ch of String(text || "")){
      const f = fontForChar(ch, style, fonts);
      if(font && f !== font){
        if(buf) out.push({ text:buf, font });
        buf = "";
      }
      font = f;
      buf += ch;
    }
    if(buf && font) out.push({ text:buf, font });
    return out;
  }
  function measureStyledText(text, style, size, fonts){
    return segmentsForText(text, style, size, fonts)
      .reduce((sum, seg)=>sum + seg.font.widthOfTextAtSize(seg.text, size), 0);
  }
  function applyForce(style, force){
    const s = cloneStyle(style);
    if(!force) return s;
    if(force.bold) s.bold = true;
    if(force.italic) s.italic = true;
    if(force.underline) s.underline = true;
    return s;
  }
  function tokenizeRuns(runs, force){
    const tokens = [];
    (runs || []).forEach(run=>{
      const style = applyForce(run, force);
      const parts = String(run.text || "").split(/(\s+)/);
      parts.forEach(part=>{
        if(!part) return;
        if(/^\s+$/.test(part)) tokens.push({ type:"space", text:part, style });
        else tokens.push({ type:"word", text:part, style });
      });
    });
    return tokens;
  }
  function mergeSegments(segments){
    const out = [];
    segments.forEach(seg=>{
      if(!seg.text) return;
      const last = out[out.length - 1];
      if(last && last.bold === seg.bold && last.italic === seg.italic && last.underline === seg.underline){
        last.text += seg.text;
      }else{
        out.push({ text:seg.text, bold:!!seg.bold, italic:!!seg.italic, underline:!!seg.underline });
      }
    });
    return out;
  }
  function lineWidth(segments, size, fonts){
    return segments.reduce((sum, seg)=>sum + measureStyledText(seg.text, seg, size, fonts), 0);
  }
  function layoutParagraph(runs, maxWidth, size, fonts, force){
    const tokens = tokenizeRuns(runs, force);
    const lines = [];
    let line = [], width = 0, pending = null;
    const pushLine = ()=>{
      while(line.length && line[line.length - 1].type === "space") line.pop();
      if(line.length){
        const segments = mergeSegments(line.map(t=>({ text:t.text, ...t.style })));
        lines.push({ segments, width:lineWidth(segments, size, fonts) });
      }
      line = []; width = 0; pending = null;
    };
    const addToken = (token)=>{
      const w = measureStyledText(token.text, token.style, size, fonts);
      if(token.type === "space"){
        if(line.length) pending = { ...token, width:w };
        return;
      }
      const spaceW = pending ? pending.width : 0;
      if(line.length && width + spaceW + w > maxWidth) pushLine();
      if(pending && line.length){
        line.push({ ...pending });
        width += pending.width;
      }
      pending = null;
      if(w > maxWidth && line.length === 0){
        /* break an over-long word by grapheme cluster */
        for(const g of graphemes(token.text)){
          const gw = measureStyledText(g, token.style, size, fonts);
          if(line.length && width + gw > maxWidth) pushLine();
          line.push({ type:"word", text:g, style:token.style });
          width += gw;
        }
        return;
      }
      line.push({ ...token });
      width += w;
    };
    tokens.forEach(addToken);
    pushLine();
    return lines;
  }
  function fitText(text, style, size, fonts, maxWidth){
    if(measureStyledText(text, style, size, fonts) <= maxWidth) return text;
    let s = String(text || "");
    const ell = "…";
    while(s.length > 1 && measureStyledText(s + ell, style, size, fonts) > maxWidth) s = s.slice(0, -1);
    return s + ell;
  }

  /* ============================================================
     6. PDF BUILDER — A4 pagination, headings, questions, tables
     ============================================================ */
  class PdfBuilder {
    constructor(pdf, fonts, PDFLib, analysis, meta){
      this.pdf = pdf;
      this.fonts = fonts;
      this.rgb = PDFLib.rgb;
      this.analysis = analysis;
      this.meta = meta || {};
      this.tableStyle = this.meta.tableStyle === "striped" || this.meta.tableStyle === "compact"
        ? this.meta.tableStyle : "bordered";
      this.pages = [];
      this.pageTexts = [];
      this.page = null;
      this.y = 0;
      this.headerInfo = { institution:"", title:"", footerLeft:"" };
      this.black = this.rgb(0.08,0.08,0.09);
      this.gray = this.rgb(0.42,0.42,0.45);
      this.lightGray = this.rgb(0.94,0.94,0.94);
      this.borderGray = this.rgb(0.55,0.55,0.58);
      this.newPage();
    }
    get contentWidth(){ return PAGE.contentWidth; }
    get contentHeight(){ return (A4.height - PAGE.top - (this.pages.length > 1 ? PAGE.runningHeader : 0)) - PAGE.bottom; }
    newPage(){
      this.page = this.pdf.addPage([A4.width, A4.height]);
      this.pages.push(this.page);
      this.pageTexts.push([]);
      this.y = A4.height - PAGE.top - (this.pages.length > 1 ? PAGE.runningHeader : 0);
      if(this.pages.length > 1) this.drawRunningHeader();
    }
    ensureSpace(height){
      if(this.y - Math.max(1, height) < PAGE.bottom){
        this.newPage();
        return true;
      }
      return false;
    }
    addPageText(text){
      if(!text) return;
      const bucket = this.pageTexts[this.pageTexts.length - 1];
      if(bucket) bucket.push(String(text));
    }
    drawRawText(text, x, baselineY, size, style, color){
      let cx = x;
      const s = style || {};
      for(const piece of segmentsForText(text, s, size, this.fonts)){
        this.page.drawText(piece.text, {
          x:cx, y:baselineY, size, font:piece.font, color:color || this.black
        });
        cx += piece.font.widthOfTextAtSize(piece.text, size);
      }
    }
    drawSimple(text, x, yTop, size, style, align, maxWidth, color){
      const runs = [{ text:String(text || ""), bold:!!style.bold, italic:!!style.italic, underline:!!style.underline }];
      const lines = layoutParagraph(runs, maxWidth, size, this.fonts);
      if(lines.length) this.drawLine(lines[0], x, yTop, maxWidth, size, align, color);
    }
    drawLine(line, x, yTop, maxWidth, size, align, color){
      const baseline = yTop - size * 0.80;
      const total = line.width;
      let cx = x;
      if(align === "right") cx = x + maxWidth - total;
      else if(align === "center") cx = x + (maxWidth - total) / 2;
      for(const seg of line.segments){
        const pieces = segmentsForText(seg.text, seg, size, this.fonts);
        for(const piece of pieces){
          this.page.drawText(piece.text, {
            x:cx, y:baseline, size, font:piece.font,
            color:color || this.black
          });
          const w = piece.font.widthOfTextAtSize(piece.text, size);
          if(seg.underline){
            this.page.drawLine({
              start:{ x:cx, y:baseline - size * 0.16 },
              end:{ x:cx + w, y:baseline - size * 0.16 },
              thickness:0.5, color:color || this.black
            });
          }
          cx += w;
        }
      }
    }
    drawParagraph(runs, opts){
      opts = opts || {};
      const size = opts.size || 11;
      const lineHeight = opts.lineHeight || size * 1.45;
      const align = opts.align || "left";
      const indent = opts.indent || 0;
      const x = opts.x != null ? opts.x : PAGE.left + indent;
      const maxWidth = opts.maxWidth != null ? opts.maxWidth : PAGE.contentWidth - indent;
      const lines = layoutParagraph(runs, maxWidth, size, this.fonts, opts.force);
      if(!lines.length) return;
      if(opts.spaceBefore) this.y -= opts.spaceBefore;
      const totalHeight = lines.length * lineHeight;
      if(opts.keepTogether){
        this.ensureSpace(Math.min(totalHeight, this.contentHeight));
      }else if(lines.length > 1){
        this.ensureSpace(Math.min(totalHeight, lineHeight * 2));
      }else{
        this.ensureSpace(lineHeight);
      }
      for(const line of lines){
        this.ensureSpace(lineHeight);
        this.drawLine(line, x, this.y, maxWidth, size, align, opts.color);
        this.addPageText(line.segments.map(s=>s.text).join(""));
        this.y -= lineHeight;
      }
      if(opts.spaceAfter) this.y -= opts.spaceAfter;
    }
    drawHeader(header){
      const institutions = header.institutions || [];
      const titles = header.titles || [];
      const subtitles = header.subtitles || [];
      const meta = header.meta || [];
      this.headerInfo.institution = institutions.length ? textOfRuns(institutions[0].runs) : "";
      this.headerInfo.title = titles.length ? textOfRuns(titles[0].runs) : "";
      const subjectPair = meta.find(m=>/^(?:subject|विषय)\s*[:：]/i.test(m.text));
      const batchPair = meta.find(m=>/^(?:batch|class|बैच|कक्षा)\s*[:：]/i.test(m.text));
      this.headerInfo.footerLeft = [subjectPair ? subjectPair.text : "", batchPair ? batchPair.text : ""].filter(Boolean).join("  ·  ");
      if(!this.headerInfo.footerLeft) this.headerInfo.footerLeft = this.headerInfo.title;

      institutions.forEach(line=>{
        this.drawParagraph(line.runs, {
          size:16, lineHeight:20, align:"center", force:{bold:true}, spaceAfter:2
        });
      });
      titles.forEach(line=>{
        this.drawParagraph(line.runs, {
          size:13.5, lineHeight:17, align:"center", force:{bold:true}, spaceAfter:2
        });
      });
      subtitles.forEach(line=>{
        this.drawParagraph(line.runs, {
          size:11.5, lineHeight:15, align:"center", spaceAfter:1
        });
      });
      if(meta.length){
        this.y -= 5;
        this.drawMetaGrid(meta);
      }
      if(institutions.length || titles.length || subtitles.length || meta.length){
        this.ensureSpace(18);
        this.page.drawLine({
          start:{ x:PAGE.left, y:this.y - 3 },
          end:{ x:PAGE.left + PAGE.contentWidth, y:this.y - 3 },
          thickness:0.8, color:this.gray
        });
        this.y -= 13;
      }
    }
    metaRuns(pair){
      const text = String(pair.text || "");
      const m = text.match(/^([^:：]{1,40})([:：])([\s\S]*)$/);
      if(!m) return [{ text, bold:false, italic:false, underline:false }];
      return [
        { text:m[1] + m[2], bold:true, italic:false, underline:false },
        { text:m[3] ? " " + m[3].trim() : "", bold:false, italic:false, underline:false }
      ];
    }
    drawMetaGrid(meta){
      const leftItems = meta.filter(m=>!m.right);
      const rightItems = meta.filter(m=>m.right);
      const size = 10.5, lineHeight = 13.5;
      if(leftItems.length && rightItems.length){
        const leftWidth = PAGE.contentWidth * 0.62;
        const rightWidth = PAGE.contentWidth * 0.34;
        const rows = Math.max(leftItems.length, rightItems.length);
        for(let i=0;i<rows;i++){
          const leftLines = leftItems[i] ? layoutParagraph(this.metaRuns(leftItems[i]), leftWidth, size, this.fonts) : [];
          const rightLines = rightItems[i] ? layoutParagraph(this.metaRuns(rightItems[i]), rightWidth, size, this.fonts) : [];
          const h = Math.max(1, leftLines.length, rightLines.length) * lineHeight;
          this.ensureSpace(h);
          const top = this.y;
          leftLines.forEach((line, idx)=>{
            this.drawLine(line, PAGE.left, top - idx*lineHeight, leftWidth, size, "left", this.black);
            this.addPageText(line.segments.map(s=>s.text).join(""));
          });
          rightLines.forEach((line, idx)=>{
            this.drawLine(line, PAGE.left + PAGE.contentWidth - rightWidth, top - idx*lineHeight, rightWidth, size, "right", this.black);
            this.addPageText(line.segments.map(s=>s.text).join(""));
          });
          this.y -= h;
        }
      }else{
        const items = leftItems.length ? leftItems : rightItems;
        const align = leftItems.length ? "left" : "right";
        items.forEach(item=>{
          this.drawParagraph(this.metaRuns(item), {
            size, lineHeight, align, spaceAfter:1
          });
        });
      }
    }
    drawRunningHeader(){
      const inst = this.headerInfo.institution;
      const title = this.headerInfo.title;
      let text = [inst, title].filter(Boolean).join("  —  ");
      if(!text) return;
      text = fitText(text, {}, 8, this.fonts, PAGE.contentWidth * 0.9);
      const width = measureStyledText(text, {}, 8, this.fonts);
      this.drawRawText(text, PAGE.left + (PAGE.contentWidth - width) / 2, A4.height - 26, 8, {}, this.gray);
    }
    drawFooter(){
      this.pages.forEach(page=>{
        const oldPage = this.page;
        this.page = page;
        if(this.headerInfo.footerLeft){
          const left = fitText(this.headerInfo.footerLeft, {}, 8, this.fonts, PAGE.contentWidth);
          this.drawRawText(left, PAGE.left, 26, 8, {}, this.gray);
        }
        this.page = oldPage;
      });
    }
    drawBlock(block){
      switch(block.kind){
        case "heading": return this.drawHeading(block);
        case "section": return this.drawSection(block);
        case "question": return this.drawQuestion(block);
        case "paragraph": return this.drawParagraph(block.runs, {
          size:11, lineHeight:16, align:block.align || "left",
          indent:block.blockquote ? 14 : 0, force:block.blockquote ? {italic:true} : null,
          spaceAfter:6
        });
        case "instruction": return this.drawParagraph(block.runs, {
          size:10.5, lineHeight:14.5, align:block.align || "left",
          force:{italic:true}, spaceAfter:5
        });
        case "choice": return this.drawParagraph(block.runs, {
          size:11, lineHeight:16, align:"center", force:{bold:true},
          spaceBefore:3, spaceAfter:3
        });
        case "shloka": {
          if(block.image){
            const width = Math.min(PAGE.contentWidth, block.imageWidthPt || PAGE.contentWidth);
            const height = width * (block.imageRatio || 0.2);
            this.y -= 3;
            this.ensureSpace(Math.min(this.contentHeight, height + 10));
            const x = PAGE.left + (PAGE.contentWidth - width) / 2;
            this.page.drawImage(block.image, { x, y:this.y - height, width, height });
            this.addPageText(textOfRuns(block.runs));
            this.y -= height + 7;
            return;
          }
          return this.drawParagraph(block.runs, {
            size:10.5, lineHeight:15.5, align:block.align || "center",
            force:{italic:true}, spaceBefore:3, spaceAfter:7
          });
        }
        case "marks": return this.drawParagraph(block.runs, {
          size:10.5, lineHeight:14, align:"right", force:{bold:true},
          spaceBefore:2, spaceAfter:5
        });
        case "separator": {
          this.ensureSpace(14);
          this.page.drawLine({
            start:{ x:PAGE.left, y:this.y - 4 },
            end:{ x:PAGE.left + PAGE.contentWidth, y:this.y - 4 },
            thickness:0.6, color:this.borderGray
          });
          this.y -= 14;
          return;
        }
        case "list": return this.drawList(block.items);
        case "table": return this.drawTable(block.rows);
        case "flow": return this.drawFlow(block.nodes);
        default: return;
      }
    }
    drawHeading(block){
      const level = block.level || 1;
      const size = level === 1 ? 12.5 : 11;
      const lineHeight = level === 1 ? 16.5 : 15;
      const lines = layoutParagraph(block.runs, PAGE.contentWidth, size, this.fonts, {bold:true});
      const height = lines.length * lineHeight;
      this.y -= level === 1 ? 10 : 7;
      this.ensureSpace(Math.min(this.contentHeight, height + 22));
      for(const line of lines){
        this.ensureSpace(lineHeight);
        this.drawLine(line, PAGE.left, this.y, PAGE.contentWidth, size, block.align || "left", this.black);
        this.addPageText(line.segments.map(s=>s.text).join(""));
        this.y -= lineHeight;
      }
      this.y -= 4;
    }
    drawSection(block){
      const size = 12.5, lineHeight = 16.5;
      const marks = block.marks || "";
      const marksWidth = marks ? measureStyledText(marks, {bold:true}, 10.5, this.fonts) + 8 : 0;
      const maxWidth = PAGE.contentWidth - marksWidth;
      const lines = layoutParagraph(block.runs, maxWidth, size, this.fonts, {bold:true});
      const height = Math.max(1, lines.length) * lineHeight;
      this.y -= 12;
      this.ensureSpace(Math.min(this.contentHeight, height + 28));
      const top = this.y;
      lines.forEach((line, idx)=>{
        this.drawLine(line, PAGE.left, top - idx*lineHeight, maxWidth, size, block.align || "left", this.black);
        this.addPageText(line.segments.map(s=>s.text).join(""));
      });
      if(marks){
        const width = measureStyledText(marks, {bold:true}, 10.5, this.fonts);
        this.drawSimple(marks, PAGE.left + PAGE.contentWidth - width, top, 10.5, {bold:true}, "left", width);
        this.addPageText(marks);
      }
      this.y -= height + 4;
      if(block.instruction){
        this.drawParagraph(block.instruction.runs, {
          size:10.5, lineHeight:14.5, align:block.align === "center" ? "center" : "left",
          force:{italic:true}, spaceAfter:5
        });
      }
    }
    drawQuestion(block){
      const labelStyle = { bold:true };
      const labelWidth = Math.min(48, Math.max(20, measureStyledText(block.label, labelStyle, 11.5, this.fonts) + 6));
      const marksWidth = block.marks ? measureStyledText(block.marks, {bold:true}, 10.5, this.fonts) + 6 : 0;
      const textX = PAGE.left + labelWidth + 6;
      const textWidth = PAGE.contentWidth - labelWidth - 6 - marksWidth;
      const mainLines = layoutParagraph(block.runs, textWidth, 11, this.fonts);
      const mainHeight = mainLines.length * 16;
      const extras = (block.extra || []).map(extra=>{
        if(extra.kind === "choice"){
          return { kind:"choice", runs:extra.runs, lines:layoutParagraph(extra.runs, textWidth, 11, this.fonts, {bold:true}), height:16 };
        }
        const lines = layoutParagraph(extra.runs, textWidth, 10.5, this.fonts, extra.italic ? {italic:true} : null);
        return { kind:"line", runs:extra.runs, lines, align:extra.align || "left", height:lines.length * 15 };
      });
      const extraHeight = extras.reduce((sum,e)=>sum + e.height + (e.kind === "choice" ? 4 : 2), 0);
      const optionsLayout = this.layoutOptions(block.options || [], PAGE.contentWidth - labelWidth - 6);
      const totalHeight = mainHeight + extraHeight + optionsLayout.height + 7;
      if(totalHeight <= this.contentHeight){
        this.ensureSpace(totalHeight);
      }else{
        this.ensureSpace(Math.min(this.contentHeight, Math.max(mainHeight, 32)));
      }
      const top = this.y;
      const firstBaseline = top - 11 * 0.80;
      /* question number */
      this.drawSimple(block.label, PAGE.left, top, 11.5, labelStyle, "right", labelWidth);
      this.addPageText(block.label);
      /* marks on the first line, right edge */
      if(block.marks){
        const mw = measureStyledText(block.marks, {bold:true}, 10.5, this.fonts);
        this.drawSimple(block.marks, PAGE.left + PAGE.contentWidth - mw, top, 10.5, {bold:true}, "left", mw);
        this.addPageText(block.marks);
      }
      /* question text */
      mainLines.forEach((line, idx)=>{
        this.ensureSpace(16);
        this.drawLine(line, textX, top - idx*16, textWidth, 11, block.align || "left", this.black);
        this.addPageText(line.segments.map(s=>s.text).join(""));
      });
      this.y = top - Math.max(mainHeight, 16);
      /* continuation / instruction / OR lines */
      extras.forEach(extra=>{
        if(extra.kind === "choice"){
          this.y -= 2;
          this.drawParagraph(extra.runs, {
            size:11, lineHeight:16, align:"center", force:{bold:true}, spaceAfter:2
          });
          return;
        }
        extra.lines.forEach(line=>{
          this.ensureSpace(15);
          this.drawLine(line, textX, this.y, textWidth, 10.5, extra.align, this.black);
          this.addPageText(line.segments.map(s=>s.text).join(""));
          this.y -= 15;
        });
        this.y -= 2;
      });
      /* options */
      this.drawOptions(block.options || [], textX, labelWidth);
      this.y -= 7;
    }
    layoutOptions(options, availableWidth){
      if(!options.length) return { rows:[], height:0, twoColumn:false, labelWidth:0, textWidth:0, cellWidth:0, gap:0 };
      const size = 11, lineHeight = 15.5, gap = 16;
      let labelWidth = 0;
      options.forEach(o=>{ labelWidth = Math.max(labelWidth, measureStyledText(o.label || "", {}, size, this.fonts)); });
      labelWidth = Math.min(34, Math.max(18, labelWidth + 5));
      const canTwo = (options.length === 4 || options.length === 2);
      const cellWidth = (availableWidth - gap) / 2;
      const cellTextWidth = cellWidth - labelWidth - 4;
      let twoColumn = canTwo;
      if(twoColumn){
        for(const o of options){
          const lines = layoutParagraph(o.runs, cellTextWidth, size, this.fonts);
          if(lines.length > 2){ twoColumn = false; break; }
        }
      }
      const rows = [];
      if(twoColumn){
        for(let i=0;i<options.length;i+=2){
          const cells = [options[i], options[i+1]].filter(Boolean).map(o=>{
            const lines = layoutParagraph(o.runs, cellTextWidth, size, this.fonts);
            return { option:o, lines };
          });
          const rowLines = Math.max(1, ...cells.map(c=>c.lines.length));
          rows.push({ cells, height:rowLines * lineHeight });
        }
      }else{
        const textWidth = availableWidth - labelWidth - 4;
        options.forEach(o=>{
          const lines = layoutParagraph(o.runs, textWidth, size, this.fonts);
          rows.push({ cells:[{ option:o, lines }], height:Math.max(1, lines.length) * lineHeight });
        });
      }
      const height = rows.reduce((sum,r)=>sum + r.height, 0) + Math.max(0, rows.length - 1) * 2;
      return { rows, height, twoColumn, labelWidth, textWidth:availableWidth - labelWidth - 4, cellWidth, gap };
    }
    drawOptions(options, startX, questionLabelWidth){
      if(!options.length) return;
      const available = PAGE.contentWidth - questionLabelWidth - 6;
      const layout = this.layoutOptions(options, available);
      const size = 11, lineHeight = 15.5;
      layout.rows.forEach(row=>{
        this.ensureSpace(row.height);
        row.cells.forEach((cell, col)=>{
          const cellX = startX + col * (layout.cellWidth + layout.gap);
          const label = cell.option.label || "";
          this.drawSimple(label, cellX, this.y, size, {}, "right", layout.labelWidth);
          this.addPageText(label);
          cell.lines.forEach((line, idx)=>{
            const textX = cellX + layout.labelWidth + 4;
            const maxW = layout.twoColumn ? layout.cellWidth - layout.labelWidth - 4 : available - layout.labelWidth - 4;
            this.drawLine(line, textX, this.y - idx*lineHeight, maxW, size, "left", this.black);
            this.addPageText(line.segments.map(s=>s.text).join(""));
          });
        });
        this.y -= row.height + 2;
      });
    }
    drawList(items){
      const size = 11, lineHeight = 15.5;
      items.forEach(item=>{
        const indent = 10 + (item.level || 0) * 16;
        const marker = item.marker || (item.ordered ? (item.index || 1) + "." : "•");
        const markerWidth = Math.min(34, Math.max(16, measureStyledText(marker, {}, size, this.fonts) + 8));
        const markerGap = 4;
        const textX = PAGE.left + indent + markerWidth + markerGap;
        const textWidth = PAGE.contentWidth - indent - markerWidth - markerGap;
        const lines = layoutParagraph(item.runs, textWidth, size, this.fonts);
        const extraLines = (item.extraLines || []).map(r=>layoutParagraph(r, textWidth, 10.5, this.fonts));
        const height = Math.max(1, lines.length) * lineHeight + extraLines.reduce((s,l)=>s + l.length * 15, 0);
        this.ensureSpace(Math.min(this.contentHeight, Math.max(height, lineHeight * 2)));
        this.drawSimple(marker, PAGE.left + indent, this.y, size, {}, "right", markerWidth);
        this.addPageText(marker);
        lines.forEach((line, idx)=>{
          this.drawLine(line, textX, this.y - idx*lineHeight, textWidth, size, "left", this.black);
          this.addPageText(line.segments.map(s=>s.text).join(""));
        });
        this.y -= Math.max(1, lines.length) * lineHeight;
        extraLines.forEach(lines2=>{
          lines2.forEach(line=>{
            this.ensureSpace(15);
            this.drawLine(line, textX, this.y, textWidth, 10.5, "left", this.black);
            this.addPageText(line.segments.map(s=>s.text).join(""));
            this.y -= 15;
          });
        });
        this.y -= 3;
      });
    }
    tableLayout(rows){
      const compact = this.tableStyle === "compact";
      const size = compact ? 9 : 9.5, lineHeight = compact ? 11.5 : 12.5;
      const padX = compact ? 2.5 : 4, padY = compact ? 2 : 3.5;
      const cols = Math.max(1, ...rows.map(r=>r.cells.length));
      const natural = new Array(cols).fill(34);
      rows.forEach(row=>{
        row.cells.forEach((cell, idx)=>{
          const lines = (cell.lines || []).map(r=>layoutParagraph(r, 10000, size, this.fonts));
          let max = 0;
          lines.forEach(ls=>ls.forEach(l=>{ max = Math.max(max, l.width); }));
          natural[idx] = Math.max(natural[idx], Math.min(220, max + padX * 2));
        });
      });
      let total = natural.reduce((a,b)=>a+b, 0);
      let widths = natural.slice();
      if(total < PAGE.contentWidth){
        const extra = PAGE.contentWidth - total;
        widths = widths.map(w=>w + extra * (w / total));
      }else if(total > PAGE.contentWidth){
        const scale = PAGE.contentWidth / total;
        widths = widths.map(w=>Math.max(30, w * scale));
        let diff = widths.reduce((a,b)=>a+b, 0) - PAGE.contentWidth;
        if(diff > 0){
          const adjustable = widths.map(w=>w > 30);
          const count = adjustable.filter(Boolean).length || 1;
          widths = widths.map((w,i)=>adjustable[i] ? Math.max(30, w - diff/count) : w);
        }
      }
      const laidRows = rows.map((row, rIdx)=>{
        const cells = [];
        for(let c=0;c<cols;c++){
          const cell = row.cells[c] || { lines:[], align:"" };
          const w = widths[c] - padX * 2;
          const lines = (cell.lines || []).map(r=>layoutParagraph(r, Math.max(10, w), size, this.fonts));
          const flat = [];
          lines.forEach(ls=>flat.push(...ls));
          cells.push({ lines:flat, align:cell.align || "", header:!!cell.header });
        }
        const maxLines = Math.max(1, ...cells.map(c=>c.lines.length));
        return {
          cells, header:!!row.header || (rIdx === 0 && cells.some(c=>c.header)),
          height:maxLines * lineHeight + padY * 2
        };
      });
      return { widths, rows:laidRows, size, lineHeight, padX, padY, cols };
    }
    drawTableRow(row, layout, startLine, lineCount, header, stripe){
      const height = lineCount * layout.lineHeight + layout.padY * 2;
      let x = PAGE.left;
      const top = this.y;
      const bordered = this.tableStyle === "bordered";
      const filled = header || (this.tableStyle === "striped" && stripe);
      row.cells.forEach((cell, idx)=>{
        const w = layout.widths[idx];
        if(bordered || filled){
          const rectOpts = { x, y:top - height, width:w, height };
          if(bordered){ rectOpts.borderColor = this.borderGray; rectOpts.borderWidth = 0.5; }
          if(filled) rectOpts.color = header ? this.lightGray : this.rgb(0.965,0.965,0.97);
          this.page.drawRectangle(rectOpts);
        }
        const lines = cell.lines.slice(startLine, startLine + lineCount);
        lines.forEach((line, li)=>{
          this.drawLine(line, x + layout.padX, top - layout.padY - li*layout.lineHeight,
            w - layout.padX*2, layout.size, cell.align || "left", this.black);
        });
        const text = lines.map(l=>l.segments.map(s=>s.text).join("")).join(" ");
        if(text) this.addPageText(text);
        x += w;
      });
      if(header && !bordered){
        this.page.drawLine({
          start:{ x:PAGE.left, y:top - height },
          end:{ x:PAGE.left + PAGE.contentWidth, y:top - height },
          thickness:0.6, color:this.borderGray
        });
      }
      this.y = top - height;
    }
    drawTable(rows){
      if(!rows || !rows.length) return;
      const layout = this.tableLayout(rows);
      this.y -= 4;
      let headerRow = layout.rows[0] && layout.rows[0].header ? layout.rows[0] : null;
      layout.rows.forEach((row, idx)=>{
        if(row.height > this.contentHeight){
          /* split a very tall row across pages */
          let start = 0;
          const maxLines = Math.max(1, ...row.cells.map(c=>c.lines.length));
          while(start < maxLines){
            const available = this.y - PAGE.bottom - layout.padY * 2;
            let fit = Math.max(1, Math.floor(available / layout.lineHeight));
            fit = Math.min(fit, maxLines - start);
            if(fit < 1) fit = 1;
            this.drawTableRow(row, layout, start, fit, row.header, idx % 2 === 1);
            start += fit;
            if(start < maxLines){
              this.newPage();
              if(headerRow && !row.header) this.drawTableRow(headerRow, layout, 0, Math.max(1, ...headerRow.cells.map(c=>c.lines.length)), true);
            }
          }
          return;
        }
        if(this.y - row.height < PAGE.bottom){
          this.newPage();
          if(headerRow && !row.header){
            this.drawTableRow(headerRow, layout, 0, Math.max(1, ...headerRow.cells.map(c=>c.lines.length)), true);
          }
        }
        this.drawTableRow(row, layout, 0, Math.max(1, ...row.cells.map(c=>c.lines.length)), row.header, idx % 2 === 1);
      });
      this.y -= 6;
    }
    drawArrowHead(cx, tipY){
      this.page.drawLine({ start:{ x:cx - 4, y:tipY + 5 }, end:{ x:cx, y:tipY }, thickness:0.9, color:this.black });
      this.page.drawLine({ start:{ x:cx + 4, y:tipY + 5 }, end:{ x:cx, y:tipY }, thickness:0.9, color:this.black });
    }
    drawFlow(nodes){
      if(!nodes || !nodes.length) return;
      const maxW = Math.min(PAGE.contentWidth * .78, 360);
      const size = 10.5, lineHeight = 14, padX = 12, padY = 8, arrowGap = 18;
      const cx = PAGE.left + PAGE.contentWidth / 2;
      const white = this.rgb(1,1,1);
      let hasPrev = false;
      this.y -= 6;
      for(const node of nodes){
        const text = String(node.text || "").trim();
        if(!text) continue;
        const runs = [{ text, bold:false, italic:false, underline:false }];
        const lines = layoutParagraph(runs, maxW - padX * 2, size, this.fonts);
        const widest = Math.max(20, ...lines.map(l=>l.width));
        const w = Math.min(maxW, widest + padX * 2);
        const h = Math.max(1, lines.length) * lineHeight + padY * 2;
        const arrow = hasPrev ? arrowGap : 0;
        const newPage = this.ensureSpace(h + arrow + 4);
        if(newPage) hasPrev = false;
        if(hasPrev){
          const top = this.y;
          this.page.drawLine({ start:{ x:cx, y:top }, end:{ x:cx, y:top - arrowGap + 4 }, thickness:0.9, color:this.black });
          this.drawArrowHead(cx, top - arrowGap + 4);
          this.y -= arrowGap;
        }
        const x = cx - w / 2;
        if(node.kind === "decision"){
          const dh = h + 8;
          this.page.drawSvgPath(`M ${w / 2} 0 L ${w} ${dh / 2} L ${w / 2} ${dh} L 0 ${dh / 2} Z`, {
            x: x, y: this.y, borderColor:this.black, borderWidth:0.9, color: white
          });
          lines.forEach((line, idx)=>{
            const top = this.y - dh / 2 + (idx - (lines.length - 1) / 2) * lineHeight;
            this.drawLine(line, x + padX, top, w - padX * 2, size, "center", this.black);
            this.addPageText(line.segments.map(s=>s.text).join(""));
          });
          this.y -= dh;
        }else{
          this.page.drawRectangle({
            x, y:this.y - h, width:w, height:h,
            borderColor:this.black, borderWidth:0.9, color: white
          });
          lines.forEach((line, idx)=>{
            this.drawLine(line, x + padX, this.y - padY - idx * lineHeight, w - padX * 2, size, "center", this.black);
            this.addPageText(line.segments.map(s=>s.text).join(""));
          });
          this.y -= h;
        }
        hasPrev = true;
      }
      this.y -= 8;
    }
    finalize(){
      this.drawFooter();
    }
  }

  /* ============================================================
     7. DOCUMENT BUILD + PREVIEW
     ============================================================ */
  function headerField(header, re){
    const item = (header.meta || []).find(m=>re.test(m.text));
    if(!item) return "";
    const m = item.text.match(/^[^:：]{1,40}[:：]\s*([\s\S]*)$/);
    return m ? m[1].trim() : item.text;
  }
  function deriveTitle(result){
    const h = result && result.header;
    if(!h) return "Examination Paper";
    const title = h.titles && h.titles.length ? textOfRuns(h.titles[0].runs) : "";
    const inst = h.institutions && h.institutions.length ? textOfRuns(h.institutions[0].runs) : "";
    return (title || inst || "Examination Paper").trim();
  }

  /* Shlokas are embedded as images, not text: canvas shaping keeps
     Devanagari conjuncts and matras exactly right, while pdf-lib's simple
     text layout cannot run the font's shaping tables. */
  async function embedShlokaImages(pdf, blocks){
    const targets = (blocks || []).filter(b=>b && b.kind === "shloka");
    if(!targets.length || typeof document === "undefined") return;
    const scale = 3;                        /* canvas pixels per PDF point */
    const fontPt = 10.5;
    const fontPx = Math.round(fontPt * scale);
    const lineHeight = Math.round(fontPx * 1.55);
    const padX = 6 * scale, padY = 3 * scale;
    const maxWidthPx = Math.floor(PAGE.contentWidth * scale);
    const family = '"Noto Serif Devanagari","Noto Sans Devanagari","Nirmala UI","Mangal",serif';
    const measure = document.createElement("canvas").getContext("2d");
    if(!measure) return;
    for(const block of targets){
      const text = textOfRuns(block.runs).replace(/\s+/g, " ").trim();
      if(!text) continue;
      measure.font = fontPx + "px " + family;
      const words = text.split(" ");
      const lines = [];
      let line = "";
      for(const word of words){
        const next = line ? line + " " + word : word;
        if(line && measure.measureText(next).width > maxWidthPx - padX * 2){
          lines.push(line);
          line = word;
        }else{
          line = next;
        }
      }
      if(line) lines.push(line);
      if(!lines.length) continue;
      let widest = 0;
      for(const l of lines) widest = Math.max(widest, measure.measureText(l).width);
      const widthPx = Math.min(maxWidthPx, Math.ceil(widest) + padX * 2);
      const heightPx = lines.length * lineHeight + padY * 2;
      if(widthPx < 8 || heightPx < 8) continue;
      const canvas = document.createElement("canvas");
      canvas.width = widthPx;
      canvas.height = heightPx;
      const ctx = canvas.getContext("2d");
      if(!ctx) continue;
      ctx.font = fontPx + "px " + family;
      ctx.fillStyle = "#161616";
      ctx.textAlign = "center";
      ctx.textBaseline = "middle";
      lines.forEach((l, idx)=> ctx.fillText(l, widthPx / 2, padY + lineHeight * (idx + 0.5)));
      const dataUrl = canvas.toDataURL("image/png");
      const base64 = dataUrl.split(",")[1] || "";
      if(!base64) continue;
      const binary = atob(base64);
      const bytes = new Uint8Array(binary.length);
      for(let i=0;i<binary.length;i++) bytes[i] = binary.charCodeAt(i);
      try{
        block.image = await pdf.embedPng(bytes);
        block.imageRatio = heightPx / widthPx;
        block.imageWidthPt = Math.min(PAGE.contentWidth, widthPx / scale);
      }catch(error){
        console.warn("Shloka image embed failed:", error && error.message);
      }
    }
  }

  function applyPageMargins(value){
    const narrow = value === "narrow";
    const wide = value === "wide";
    PAGE.left = PAGE.right = narrow ? 34 : wide ? 72 : 52;
    PAGE.top = narrow ? 34 : wide ? 60 : 48;
    PAGE.bottom = narrow ? 38 : wide ? 60 : 52;
  }
  async function buildPdf(source, onStatus, options){
    options = options || {};
    const status = typeof onStatus === "function" ? onStatus : ()=>{};
    status("Preparing the PDF engine…");
    const engine = await ensureEngine();
    status("Loading document fonts…");
    await ensureFonts();
    await tick();
    status("Reading the document structure…");
    applyPageMargins(options.margins);
    const analysis = analyze(markdownPass(flattenHtml(source)));
    await tick();
    status("Formatting pages…");
    const pdf = await engine.PDFLib.PDFDocument.create();
    pdf.registerFontkit(engine.fontkit);
    const fonts = await embedFonts(pdf);
    await embedShlokaImages(pdf, analysis.blocks);
    const title = deriveTitle({ header:analysis.header });
    const subject = headerField(analysis.header, /^(?:subject|विषय)\s*[:：]/i);
    const batch = headerField(analysis.header, /^(?:batch|class|बैच|कक्षा)\s*[:：]/i);
    const builder = new PdfBuilder(pdf, fonts, engine.PDFLib, analysis, {
      title, subject, batch, tableStyle:options.tableStyle
    });
    builder.drawHeader(analysis.header);
    for(const block of analysis.blocks){
      builder.drawBlock(block);
    }
    builder.finalize();
    pdf.setTitle(title);
    pdf.setAuthor("ClassHub");
    pdf.setSubject(subject || "Examination paper");
    pdf.setCreator("ClassHub Text to PDF");
    pdf.setProducer("ClassHub");
    status("Writing the PDF…");
    const bytes = await pdf.save();
    const contentText = builder.pageTexts.map((lines, idx)=>{
      return "\n[[PAGE " + (idx + 1) + "]]\n" + lines.join("\n");
    }).join("").replace(/\u0000/g, "").slice(0, 9000000);
    return {
      bytes, pageCount:builder.pages.length, contentText,
      header:analysis.header, title, subject, batch,
      generatedAt:Date.now()
    };
  }

  async function loadPreviewPdf(bytes){
    if(typeof ensurePdfJs !== "function") throw new Error("The PDF preview engine is unavailable.");
    const pdfjsLib = await ensurePdfJs();
    pdfjsLib.GlobalWorkerOptions.workerSrc = "https://cdnjs.cloudflare.com/ajax/libs/pdf.js/3.11.174/pdf.worker.min.js";
    if(state.previewPdf){
      try{ await state.previewPdf.destroy(); }catch(e){ /* ignore */ }
      state.previewPdf = null;
    }
    /* PDF.js transfers the buffer to its worker, so give it a copy and keep
       the original bytes intact for Download / Save. */
    state.previewPdf = await pdfjsLib.getDocument({ data:bytes.slice() }).promise;
    state.previewTotal = state.previewPdf.numPages;
    state.previewPage = 1;
    updatePageNav();
  }
  function updatePageNav(){
    const input = $("t2pPageInput");
    const total = $("t2pPageTotal");
    const prev = $("t2pPrevPage");
    const next = $("t2pNextPage");
    if(input) input.value = String(state.previewPage || 1);
    if(total) total.textContent = "/ " + (state.previewTotal || "–");
    if(prev) prev.disabled = !state.previewTotal || state.previewPage <= 1;
    if(next) next.disabled = !state.previewTotal || state.previewPage >= state.previewTotal;
  }
  async function renderPreviewPage(pageNum){
    if(!state.previewPdf) return;
    const pageNumber = Math.max(1, Math.min(state.previewTotal || 1, Number(pageNum) || 1));
    state.previewPage = pageNumber;
    updatePageNav();
    const token = ++state.renderToken;
    const canvas = $("t2pCanvas");
    const wrap = $("t2pPaperWrap");
    const empty = $("t2pPreviewEmpty");
    const loading = $("t2pPreviewLoading");
    if(!canvas || !wrap) return;
    if(loading) loading.hidden = false;
    if(empty) empty.style.display = "none";
    try{
      const page = await state.previewPdf.getPage(pageNumber);
      if(token !== state.renderToken) return;
      const base = page.getViewport({ scale:1 });
      const available = Math.max(180, wrap.clientWidth - 14);
      const scale = Math.max(0.35, Math.min(2.4, available / base.width));
      const dpr = Math.min(2, window.devicePixelRatio || 1);
      const viewport = page.getViewport({ scale: scale * dpr });
      canvas.width = Math.max(1, Math.floor(viewport.width));
      canvas.height = Math.max(1, Math.floor(viewport.height));
      canvas.style.width = Math.floor(base.width * scale) + "px";
      canvas.style.height = "auto";
      const ctx = canvas.getContext("2d", { alpha:false });
      await page.render({ canvasContext:ctx, viewport }).promise;
      if(token !== state.renderToken) return;
      canvas.classList.add("show");
      if(loading) loading.hidden = true;
    }catch(err){
      if(token !== state.renderToken) return;
      console.error("Text PDF preview:", err);
      if(loading) loading.hidden = true;
      if(empty){
        empty.style.display = "";
        empty.textContent = "Could not render the preview. Try updating the preview again.";
      }
      setStatus("Could not render the preview: " + (err && err.message ? err.message : "unknown error"), "error");
    }
  }
  function showPreviewCanvas(show){
    const canvas = $("t2pCanvas");
    const empty = $("t2pPreviewEmpty");
    if(canvas) canvas.classList.toggle("show", !!show);
    if(empty && show) empty.style.display = "none";
  }

  /* ============================================================
     8. MODAL UI + SAVE FLOW
     ============================================================ */
  const EXAMPLE_TEXT = `<div align="center">
<h1>Shri Ganesh Ayurvedic Mahavidyalaya</h1>
<b>Department of Ayurveda</b><br>
<i>Affiliated to Ayush University</i>
</div>

<div align="center">
<h2>Annual Examination 2026</h2>
<strong>Subject: Sanskrit &amp; Ayurveda Itihas</strong><br>
<b>Class: BAMS First Year</b> &nbsp;&nbsp; <b>Time: 3 Hours</b> &nbsp;&nbsp; <b>Total Marks: 100</b>
</div>

<hr>

<b>General Instructions:</b>
1. Attempt all questions.
2. Write answers in Sanskrit or English.
3. Marks are indicated against each question.

<table>
<tr><th>Section</th><th>Question Type</th><th>Marks</th></tr>
<tr><td>A</td><td>Multiple Choice</td><td>6</td></tr>
<tr><td>B</td><td>Short Answer</td><td>09</td></tr>
<tr><td>C</td><td>Long Answer</td><td>20</td></tr>
</table>

<div align="center"><b>Section A — Multiple Choice Questions</b><br>1 × 6 = 6</div>

1. The author of <i>Ashtanga Hridaya</i> is:
   (a) Charaka (b) Sushruta (c) Vagbhata (d) Patanjali [1]
2. "अथातो ब्रह्मजिज्ञासा" — this sutra belongs to:
   (a) Charaka Samhita (b) Brahma Sutra (c) Sushruta Samhita (d) Ashtanga Sangraha [1]
3. The number of <u>Mahakashaya</u> described in Charaka Samhita is:
   (a) 40 (b) 50 (c) 60 (d) 70 [1]

<div align="center"><b>Section B — Short Answer Questions</b><br>3 × 3 = 09</div>

4. Define <b>Ayurveda</b> and explain its two main aims. [3]
5. Write the names of the <i>Panchamahabhuta</i> with one example each. [3]
6. Explain the concept of <u>Tridosha</u> in brief. [3]

<div align="center"><b>Section C — Long Answer Questions</b><br>2 × 10 = 20</div>

7. Describe the <b>eight branches of Ayurveda</b> (Ashtanga Ayurveda) and their scope. [10]
8. Explain the life and contribution of <b>Acharya Sushruta</b> to surgery. [10]

<div align="right"><i>— End of Question Paper —</i></div>`;

  const TEMPLATES = {
    exam: `=== Final Examination ===
Test Paper

== Section A: Long Essays ==
1. Write in detail about ... (10)

== Section B: Short Essays ==
2. Explain ... (5)

== Section C: MCQ ==
3. Choose the correct answer. (1)
A. Option one
B. Option two

| Question | Marks |
| --- | --- |
| 1 | 10 |
| 2 | 5 |
`,
    notes: `=== Chapter 1: Topic ===
== Introduction ==
Write your notes here.

= Key points =
- Point one
- Point two

~ shloka line ~

[flow]
Concept
-> Sub concept
? Understand
-> Answer
[/flow]
`,
    mcq: `=== MCQ Paper ===
1. Question text?
A. Option one
B. Option two
C. Option three
D. Option four
`
  };
  const DRAFT_KEY = "classhub_t2p_drafts_v1";

  const els = {};
  let modalBuilt = false;
  let resizeTimer = 0;

  function contextLabel(context){
    if(!context) return "ClassHub PDF library";
    if(context.mode === "notes"){
      return "Save to " + ["Notes", context.subject, context.subcategory].filter(Boolean).join(" › ");
    }
    return "Save to " + ["Test Papers", context.category, context.folder && context.folder.folder_name].filter(Boolean).join(" › ");
  }

  /* ---- draft autosave per destination ---- */
  function draftKey(context){
    if(!context) return "default";
    if(context.mode === "notes") return "notes:" + (context.subject || "") + ":" + (context.subcategory || "");
    if(context.mode === "test") return "test:" + (context.category || "") + ":" + (context.folder && context.folder.id || "");
    return "default";
  }
  function draftMap(){
    try{
      const raw = JSON.parse(localStorage.getItem(DRAFT_KEY) || "{}");
      return raw && typeof raw === "object" ? raw : {};
    }catch(e){ return {}; }
  }
  function readDraft(context){
    const draft = draftMap()[draftKey(context)];
    return draft && typeof draft.text === "string" && draft.text.trim() ? draft : null;
  }
  function saveDraft(context, text, fileName){
    try{
      const map = draftMap();
      const key = draftKey(context);
      if(!text.trim()) delete map[key];
      else map[key] = { text, fileName:fileName || "", at:Date.now() };
      const entries = Object.entries(map).sort((a,b)=>(b[1].at||0)-(a[1].at||0)).slice(0,20);
      localStorage.setItem(DRAFT_KEY, JSON.stringify(Object.fromEntries(entries)));
    }catch(e){ /* ignore */ }
  }
  function clearDraft(context){
    try{
      const map = draftMap();
      delete map[draftKey(context)];
      localStorage.setItem(DRAFT_KEY, JSON.stringify(map));
    }catch(e){ /* ignore */ }
  }
  function scheduleDraftSave(){
    clearTimeout(state.draftTimer);
    state.draftTimer = setTimeout(()=>{
      if(els.source && state.context) saveDraft(state.context, els.source.value, els.fileName ? els.fileName.value : "");
    }, 600);
  }

  function cleanFileName(name, fallback){
    let base = String(name || "").trim().replace(/\.pdf$/i, "");
    base = base.replace(/[\\/:*?"<>|\u0000-\u001f]+/g, " ").replace(/\s+/g, " ").trim();
    if(!base) base = fallback || "exam-paper";
    return base.slice(0, 120) + ".pdf";
  }

  function storageSafeName(fileName){
    return String(fileName || "exam-paper.pdf").replace(/[^\w.\-]/g, "_");
  }

  function slugifyTitle(title){
    const ascii = String(title || "")
      .normalize("NFKD")
      .replace(/[\u0300-\u036f]/g, "")
      .replace(/[^\x20-\x7e]/g, " ")
      .replace(/[^A-Za-z0-9\s-]/g, " ")
      .replace(/\s+/g, "-")
      .replace(/-+/g, "-")
      .replace(/^-|-$/g, "")
      .toLowerCase();
    return (ascii || "exam-paper").slice(0, 64);
  }

  function setT2pStatus(message, type){
    if(!els.status) return;
    els.status.textContent = message || "";
    els.status.className = "t2p-status" + (type ? " " + type : "");
  }

  function setPreviewEmpty(message){
    if(!els.empty) return;
    els.empty.innerHTML = '<svg class="ic"><use href="#i-file"/></svg><br>';
    els.empty.appendChild(document.createTextNode(message));
    els.empty.style.display = "";
  }

  function clearPreview(message){
    state.renderToken++;
    if(state.previewPdf){
      const old = state.previewPdf;
      state.previewPdf = null;
      try{ old.destroy(); }catch(e){ /* ignore */ }
    }
    state.previewBytes = null;
    state.previewTotal = 0;
    state.previewPage = 1;
    showPreviewCanvas(false);
    updatePageNav();
    setPreviewEmpty(message || "Choose Update preview to see the formatted pages.");
  }

  function insertAtCursor(textarea, text){
    if(!textarea) return;
    const start = Number.isFinite(textarea.selectionStart) ? textarea.selectionStart : textarea.value.length;
    const end = Number.isFinite(textarea.selectionEnd) ? textarea.selectionEnd : start;
    textarea.value = textarea.value.slice(0, start) + text + textarea.value.slice(end);
    const pos = start + text.length;
    textarea.selectionStart = textarea.selectionEnd = pos;
    textarea.dispatchEvent(new Event("input"));
    textarea.focus();
  }

  function updateCount(){
    if(!els.count || !els.source) return;
    const n = els.source.value.length;
    els.count.textContent = n.toLocaleString() + " / " + MAX_SOURCE_CHARS.toLocaleString() + " chars";
    els.count.style.color = n > MAX_SOURCE_CHARS ? "var(--red)" : "";
  }

  function updateBadge(){
    if(!els.badge) return;
    const text = els.source ? els.source.value : "";
    let label = "Draft";
    let cls = "";
    if(state.saving){
      label = "Saving…"; cls = "dirty";
    }else if(state.generating){
      label = "Working…"; cls = "dirty";
    }else if(state.saved && state.finalResult && text === state.lastText){
      label = "Saved"; cls = "saved";
    }else if(state.finalResult && text === state.lastText){
      label = "PDF ready"; cls = "ready";
    }else if(state.lastResult && text !== state.lastText){
      label = "Changes not previewed"; cls = "dirty";
    }else if(state.lastResult){
      label = "Preview ready"; cls = "ready";
    }
    els.badge.textContent = label;
    els.badge.className = "t2p-badge" + (cls ? " " + cls : "");
  }

  function refreshActions(){
    if(!els.source) return;
    const text = els.source.value;
    const hasText = !!text.trim();
    const tooLong = text.length > MAX_SOURCE_CHARS;
    const busy = state.generating || state.saving;
    const finalFresh = !!(state.lastResult && text === state.lastText);
    els.previewBtn.disabled = busy || !hasText || tooLong;
    els.generateBtn.disabled = busy || !hasText || tooLong;
    els.downloadBtn.disabled = busy || !finalFresh;
    els.saveBtn.disabled = busy || !finalFresh || state.saved;
    els.previewBtn.textContent = state.generating ? "Working…" : "Update preview";
    els.generateBtn.textContent = state.generating ? "Generating…" : "Generate PDF";
    els.saveBtn.textContent = state.saved ? "Saved to ClassHub" : "Save to ClassHub";
    els.shell.setAttribute("aria-busy", busy ? "true" : "false");
  }

  function switchTab(tab){
    const body = $("t2pBody");
    if(!body) return;
    const next = tab === "preview" ? "preview" : "edit";
    state.mobileTab = next;
    body.dataset.tab = next;
    (els.tabs || []).forEach(btn=>{
      const on = btn.dataset.tab === next;
      btn.classList.toggle("active", on);
      btn.setAttribute("aria-selected", on ? "true" : "false");
      btn.tabIndex = on ? 0 : -1;
    });
    if(next === "preview" && state.previewPdf){
      requestAnimationFrame(()=>{ renderPreviewPage(state.previewPage); });
    }
  }

  function autoNameFromResult(result){
    if(!els.fileName || els.fileName.dataset.auto === "false") return;
    els.fileName.value = slugifyTitle(result && result.title);
    els.fileName.dataset.auto = "true";
  }

  async function generateDocument(isFinal){
    if(state.generating || state.saving) return;
    const text = els.source.value;
    if(!text.trim()){
      setT2pStatus("Paste or type the paper first.", "error");
      els.source.focus();
      return;
    }
    if(text.length > MAX_SOURCE_CHARS){
      setT2pStatus("This text is over the " + MAX_SOURCE_CHARS.toLocaleString() + " character limit. Shorten it before generating.", "error");
      return;
    }
    const sourceChanged = state.lastText !== text;
    state.generating = true;
    if(isFinal || sourceChanged) state.saved = false;
    refreshActions();
    updateBadge();
    setT2pStatus(isFinal ? "Generating the final PDF…" : "Building the preview…");
    let result = null;
    try{
      result = await buildPdf(text, message=>setT2pStatus(message), {
        tableStyle: els.tableStyle ? els.tableStyle.value : "bordered",
        margins: els.margins ? els.margins.value : "normal"
      });
      state.lastResult = result;
      state.lastText = text;
      if(isFinal || sourceChanged){
        state.finalResult = isFinal ? result : null;
      }
      autoNameFromResult(result);
      switchTab("preview");
      await tick();
      try{
        await loadPreviewPdf(result.bytes);
        state.previewBytes = result.bytes;
        await tick();
        await renderPreviewPage(1);
      }catch(previewError){
        console.error("Text PDF preview:", previewError);
        clearPreview("The PDF is ready, but the preview could not be drawn. You can still download it.");
      }
      if(isFinal){
        setT2pStatus("PDF generated — " + result.pageCount + (result.pageCount === 1 ? " page" : " pages") + ". Download it or save it to ClassHub.", "success");
        showToast("PDF generated");
      }else{
        setT2pStatus("Preview ready — " + result.pageCount + (result.pageCount === 1 ? " page" : " pages") + ". Generate the PDF, save it, or download it.", "success");
      }
    }catch(error){
      console.error("Text to PDF generation failed:", error);
      const message = error && error.message ? error.message : "Could not generate the PDF.";
      setT2pStatus(/could not load|failed to fetch|network/i.test(message)
        ? "Could not load the PDF engine or fonts. Check your connection and try again."
        : "Could not generate the PDF: " + message, "error");
      if(!state.previewPdf && !state.lastResult) setPreviewEmpty("The preview will appear here after a successful build.");
    }finally{
      state.generating = false;
      refreshActions();
      updateBadge();
    }
    return result;
  }

  function downloadGeneratedPdf(){
    const result = state.finalResult || state.lastResult;
    if(!result) return;
    const fileName = cleanFileName(els.fileName.value, "exam-paper");
    const blob = new Blob([result.bytes], { type:"application/pdf" });
    const url = URL.createObjectURL(blob);
    const link = document.createElement("a");
    link.href = url;
    link.download = fileName;
    link.rel = "noopener";
    document.body.appendChild(link);
    link.click();
    link.remove();
    setTimeout(()=>{ try{ URL.revokeObjectURL(url); }catch(e){ /* ignore */ } }, 5000);
    setT2pStatus("Downloaded " + fileName + ".", "success");
    showToast("PDF downloaded");
  }

  async function saveGeneratedPdf(){
    if(state.saving || state.generating) return;
    const result = state.finalResult || state.lastResult;
    if(!result || state.lastText !== els.source.value){
      setT2pStatus("Generate or preview the PDF first, then save it to ClassHub.", "error");
      return;
    }
    if(typeof currentUser === "undefined" || !currentUser){
      setT2pStatus("Please sign in to save this PDF to ClassHub. You can still download it.", "error");
      showToast("Sign in to save");
      return;
    }
    const context = state.context;
    if(!context){
      setT2pStatus("This editor was opened without a destination. Close it and open it from an upload panel.", "error");
      return;
    }
    if(context.mode === "notes" && (!context.subject || !context.subcategory)){
      setT2pStatus("Choose a subject and subcategory before saving.", "error");
      return;
    }
    if(context.mode === "test" && (!context.category || !context.folder || !context.folder.id)){
      setT2pStatus("Open a test-paper folder before saving.", "error");
      return;
    }

    const fileName = cleanFileName(els.fileName.value, "exam-paper");
    const safeName = storageSafeName(fileName);
    let path = null;
    let saved = false;
    state.saving = true;
    refreshActions();
    updateBadge();
    setT2pStatus("Saving " + fileName + " to ClassHub…");
    try{
      if(context.mode === "notes"){
        path = `notes/${Date.now()}_${crypto.randomUUID()}_${safeName}`;
      }else{
        path = `test-papers/${context.category}/${context.folder.id}/${Date.now()}_${crypto.randomUUID()}_${safeName}`;
      }
      const blob = new Blob([result.bytes], { type:"application/pdf" });
      const { error:uploadError } = await db.storage.from("pdfs").upload(path, blob, {
        cacheControl:"3600", upsert:false, contentType:"application/pdf"
      });
      if(uploadError){
        console.error("Text PDF storage upload error:", uploadError);
        throw new Error("Storage upload failed: " + (uploadError.message || uploadError.error || String(uploadError)));
      }
      const overwriteId = state.overwriteFileId || null;
      const { data:urlData } = db.storage.from("pdfs").getPublicUrl(path);
      const contentText = String(result.contentText || "").replace(/\u0000/g, "");
      const row = context.mode === "notes"
        ? {
            file_name:fileName, file_url:urlData.publicUrl,
            subject:context.subject, subcategory:context.subcategory,
            collection_type:null, folder_id:null,
            content_text:contentText || null
          }
        : {
            file_name:fileName, file_url:urlData.publicUrl,
            subject:null, subcategory:null,
            collection_type:context.category, folder_id:context.folder.id,
            content_text:contentText || null
          };
      let inserted = null;
      if(overwriteId){
        const {error:updError} = await db.from("pdfs").update(row).eq("id",overwriteId);
        if(updError) throw updError;
        saved = true;
        state.saved = true;
        state.finalResult = Object.assign({}, result, { savedId:overwriteId });
        if(typeof formatPdfBook === "function" && typeof hasSearchableText === "function" && hasSearchableText(contentText)){
          formatPdfBook(overwriteId, { contentText }).catch(error=>console.warn("Background book formatting failed:", error && error.message));
        }
      }else{
        const { data:ins, error:insertError } = await db.from("pdfs").insert(row).select("id").single();
        if(insertError){
          console.error("Text PDF database insert error:", insertError);
          throw new Error("Database save failed: " + (insertError.message || insertError.details || String(insertError)));
        }
        inserted = ins;
        saved = true;
        state.saved = true;
        state.finalResult = Object.assign({}, result, { savedId:inserted && inserted.id });
        if(inserted && inserted.id && typeof formatPdfBook === "function" && typeof hasSearchableText === "function" && hasSearchableText(contentText)){
          formatPdfBook(inserted.id, { contentText }).catch(error=>console.warn("Background book formatting failed:", error && error.message));
        }
      }
      setT2pStatus("Saved " + fileName + " to " + contextLabel(context).replace(/^Save to /, "") + ".", "success");
      showToast("PDF saved to ClassHub");
      clearDraft(context);
      if(context.mode === "notes" && selectedNoteSubject === context.subject && selectedNoteSubcategory === context.subcategory){
        await loadCategorizedNotePDFs();
      }else if(context.mode === "test" && selectedTestFolder && selectedTestFolder.id === context.folder.id){
        await loadTestFolderPDFs();
      }
    }catch(error){
      if(path && !saved){
        try{ await db.storage.from("pdfs").remove([path]); }catch(cleanupError){ console.error("Cleanup failed:", cleanupError); }
      }
      console.error("Text PDF save failed:", error);
      const fallback = error && error.message ? error.message : "Please try again.";
      const friendly = typeof friendlyError === "function" ? friendlyError(error, fallback) : fallback;
      setT2pStatus("Could not save: " + friendly, "error");
      showToast("Save failed");
    }finally{
      state.saving = false;
      refreshActions();
      updateBadge();
    }
  }

  function closeTextToPdf(){
    if(!els.overlay || !els.overlay.classList.contains("open")) return;
    if(state.generating || state.saving){
      showToast("Please wait for the current job to finish");
      return;
    }
    if(els.source.value.trim() && !state.saved){
      if(!confirm("Close without saving this PDF?\n\nYour pasted text will be lost.")) return;
    }
    els.overlay.classList.remove("open");
    document.body.classList.remove("t2p-open");
    clearPreview("Choose Update preview to see the formatted pages.");
    state.context = null;
    state.lastText = "";
    state.lastResult = null;
    state.finalResult = null;
    state.saved = false;
    state.overwriteFileId = null;
    state.generating = false;
    state.saving = false;
    if(state.lastFocus && typeof state.lastFocus.focus === "function"){
      setTimeout(()=>{ try{ state.lastFocus.focus(); }catch(e){ /* ignore */ } }, 20);
    }
  }

  function buildModal(){
    if(modalBuilt) return;
    const overlay = document.createElement("div");
    overlay.id = "textPdfOverlay";
    overlay.setAttribute("role", "presentation");
    overlay.innerHTML = `
      <div class="t2p-shell" role="dialog" aria-modal="true" aria-labelledby="t2pTitle">
        <div class="t2p-head">
          <div class="t2p-icon-btn" aria-hidden="true"><svg class="ic"><use href="#i-spark"/></svg></div>
          <div class="t2p-head-copy">
            <h2 class="t2p-title" id="t2pTitle">Text to PDF</h2>
            <p class="t2p-destination" id="t2pDestination"></p>
          </div>
          <span class="t2p-badge" id="t2pBadge">Draft</span>
          <button type="button" class="t2p-icon-btn" id="t2pClose" aria-label="Close text to PDF editor">
            <svg class="ic"><use href="#i-close"/></svg>
          </button>
        </div>
        <div class="t2p-tabs" role="tablist" aria-label="Editor and preview">
          <button type="button" class="t2p-tab active" data-tab="edit" role="tab" aria-selected="true" aria-controls="t2pEditorPane">Edit text</button>
          <button type="button" class="t2p-tab" data-tab="preview" role="tab" aria-selected="false" aria-controls="t2pPreviewPane">Preview</button>
        </div>
        <div class="t2p-body" id="t2pBody" data-tab="edit">
          <div class="t2p-editor" id="t2pEditorPane" role="tabpanel">
            <div class="t2p-pane-head">
              <span class="t2p-pane-label">Original text</span>
              <button type="button" class="t2p-link" id="t2pExample">Load example</button>
            </div>
            <textarea id="t2pSource" class="t2p-source" spellcheck="false" autocapitalize="sentences" placeholder="Paste your exam paper or notes here…&#10;&#10;HTML tags like <div align=&quot;center&quot;>, <br>, <b>, <i> and Markdown headings, lists and tables are formatted. Nothing is executed."></textarea>
            <p class="t2p-hint">Formatting tags are read, never run. Wording, numbering, Sanskrit and Devanagari are preserved. Use <code>1x6=6</code> or <code>[3]</code> for marks.</p>
            <p class="t2p-hint">Mark blocks with a symbol on both sides: <code>=== chapter ===</code>, <code>== section ==</code>, <code>= sub-heading =</code>, <code>~ shloka ~</code>.</p>
            <div class="t2p-insert-row">
              <span class="t2p-pane-label">Insert</span>
              <button type="button" class="t2p-link" id="t2pInsertTable">Table</button>
              <button type="button" class="t2p-link" id="t2pInsertFlow">Flowchart</button>
              <button type="button" class="t2p-link" id="t2pInsertShloka">Shloka</button>
              <button type="button" class="t2p-link" id="t2pInsertMarks">Marks</button>
            </div>
            <div class="t2p-insert-row">
              <span class="t2p-pane-label">Style</span>
              <select id="t2pTableStyle" class="t2p-select" aria-label="Table style">
                <option value="bordered">Table: bordered</option>
                <option value="striped">Table: striped</option>
                <option value="compact">Table: compact</option>
              </select>
              <select id="t2pMargins" class="t2p-select" aria-label="Page margins">
                <option value="normal">Margins: normal</option>
                <option value="narrow">Margins: narrow</option>
                <option value="wide">Margins: wide</option>
              </select>
              <select id="t2pTemplate" class="t2p-select" aria-label="Insert a paper template">
                <option value="">Template…</option>
                <option value="exam">Exam paper</option>
                <option value="notes">Study notes</option>
                <option value="mcq">MCQ paper</option>
              </select>
            </div>
            <div class="t2p-file-row">
              <label for="t2pFileName">File name</label>
              <input id="t2pFileName" type="text" inputmode="text" autocomplete="off" value="exam-paper" aria-label="PDF file name">
            </div>
            <div class="t2p-editor-actions">
              <button type="button" class="btn secondary" id="t2pPreviewBtn">Update preview</button>
              <span class="t2p-count" id="t2pCount">0 / 200,000 chars</span>
            </div>
          </div>
          <div class="t2p-preview" id="t2pPreviewPane" role="tabpanel">
            <div class="t2p-preview-head">
              <span class="t2p-pane-label">PDF preview</span>
              <button type="button" class="t2p-link" id="t2pEditOriginal">Edit original</button>
              <div class="t2p-page-nav" aria-label="Preview pages">
                <button type="button" class="t2p-page-btn" id="t2pPrevPage" aria-label="Previous page"><svg class="ic"><use href="#i-left"/></svg></button>
                <input id="t2pPageInput" class="t2p-page-input" type="number" min="1" value="1" inputmode="numeric" aria-label="Page number">
                <span class="t2p-page-total" id="t2pPageTotal">/ –</span>
                <button type="button" class="t2p-page-btn" id="t2pNextPage" aria-label="Next page"><svg class="ic"><use href="#i-right"/></svg></button>
              </div>
            </div>
            <div class="t2p-paper-wrap" id="t2pPaperWrap">
              <canvas id="t2pCanvas" class="t2p-canvas" aria-label="PDF page preview"></canvas>
              <div class="t2p-empty" id="t2pPreviewEmpty"><svg class="ic"><use href="#i-file"/></svg><br>Choose Update preview to see the formatted pages.</div>
              <div class="t2p-loading" id="t2pPreviewLoading" hidden>Preparing preview…</div>
            </div>
          </div>
        </div>
        <div class="t2p-foot">
          <div class="t2p-status" id="t2pStatus" role="status" aria-live="polite"></div>
          <div class="t2p-actions">
            <button type="button" class="btn secondary" id="t2pDownload" disabled>Download PDF</button>
            <button type="button" class="btn secondary" id="t2pSave" disabled>Save to ClassHub</button>
            <button type="button" class="btn" id="t2pGenerate">Generate PDF</button>
          </div>
        </div>
      </div>`;
    document.body.appendChild(overlay);

    els.overlay = overlay;
    els.shell = overlay.querySelector(".t2p-shell");
    els.destination = $("t2pDestination");
    els.badge = $("t2pBadge");
    els.source = $("t2pSource");
    els.fileName = $("t2pFileName");
    els.count = $("t2pCount");
    els.status = $("t2pStatus");
    els.example = $("t2pExample");
    els.insertTable = $("t2pInsertTable");
    els.insertFlow = $("t2pInsertFlow");
    els.insertShloka = $("t2pInsertShloka");
    els.insertMarks = $("t2pInsertMarks");
    els.tableStyle = $("t2pTableStyle");
    els.margins = $("t2pMargins");
    els.template = $("t2pTemplate");
    els.previewBtn = $("t2pPreviewBtn");
    els.generateBtn = $("t2pGenerate");
    els.downloadBtn = $("t2pDownload");
    els.saveBtn = $("t2pSave");
    els.empty = $("t2pPreviewEmpty");
    els.pageInput = $("t2pPageInput");
    els.pageTotal = $("t2pPageTotal");
    els.prevPage = $("t2pPrevPage");
    els.nextPage = $("t2pNextPage");
    els.tabs = [...overlay.querySelectorAll(".t2p-tab")];

    $("t2pClose").addEventListener("click", closeTextToPdf);
    $("t2pEditOriginal").addEventListener("click", ()=>{
      switchTab("edit");
      els.source.focus();
    });
    els.insertTable.addEventListener("click", ()=>insertAtCursor(els.source,
      "\n| Column 1 | Column 2 |\n| --- | --- |\n| Value 1 | Value 2 |\n"));
    els.insertFlow.addEventListener("click", ()=>insertAtCursor(els.source,
      "\n[flow]\nStart\n-> Step 1\n? Decision\n-> Step 2\n[/flow]\n"));
    els.insertShloka.addEventListener("click", ()=>insertAtCursor(els.source, "\n~ shloka ~\n"));
    els.insertMarks.addEventListener("click", ()=>insertAtCursor(els.source, "\n(10)\n"));
    els.template.addEventListener("change", ()=>{
      const key = els.template.value;
      els.template.value = "";
      const body = TEMPLATES[key];
      if(body) insertAtCursor(els.source, "\n" + body);
    });
    els.example.addEventListener("click", ()=>{
      if(els.source.value.trim() && !confirm("Replace the current text with the example paper?")) return;
      els.source.value = EXAMPLE_TEXT;
      els.fileName.value = "exam-paper";
      els.fileName.dataset.auto = "true";
      state.lastText = "";
      state.lastResult = null;
      state.finalResult = null;
      state.saved = false;
      clearPreview("Example loaded. Choose Update preview to see the formatted pages.");
      updateCount();
      updateBadge();
      refreshActions();
      switchTab("edit");
      setT2pStatus("Example loaded. Choose Update preview to see the formatted pages.");
      els.source.focus();
    });
    els.previewBtn.addEventListener("click", ()=>generateDocument(false));
    els.generateBtn.addEventListener("click", ()=>generateDocument(true));
    els.downloadBtn.addEventListener("click", downloadGeneratedPdf);
    els.saveBtn.addEventListener("click", saveGeneratedPdf);
    els.source.addEventListener("input", ()=>{
      if(state.finalResult || state.lastResult) state.saved = false;
      updateCount();
      updateBadge();
      refreshActions();
      scheduleDraftSave();
      if(els.source.value.length > MAX_SOURCE_CHARS){
        setT2pStatus("This text is over the " + MAX_SOURCE_CHARS.toLocaleString() + " character limit. Shorten it before generating.", "error");
      }
    });
    els.fileName.addEventListener("input", ()=>{
      els.fileName.dataset.auto = els.fileName.value.trim() ? "false" : "true";
    });
    els.prevPage.addEventListener("click", ()=>renderPreviewPage(state.previewPage - 1));
    els.nextPage.addEventListener("click", ()=>renderPreviewPage(state.previewPage + 1));
    els.pageInput.addEventListener("change", ()=>renderPreviewPage(els.pageInput.value));
    els.pageInput.addEventListener("keydown", event=>{
      if(event.key === "Enter"){ event.preventDefault(); renderPreviewPage(els.pageInput.value); }
    });
    els.tabs.forEach(btn=>{
      btn.addEventListener("click", ()=>switchTab(btn.dataset.tab));
      btn.addEventListener("keydown", event=>{
        if(event.key !== "ArrowLeft" && event.key !== "ArrowRight") return;
        event.preventDefault();
        const next = state.mobileTab === "edit" ? "preview" : "edit";
        switchTab(next);
        const target = els.tabs.find(t=>t.dataset.tab === next);
        if(target) target.focus();
      });
    });
    overlay.addEventListener("mousedown", event=>{
      if(event.target === overlay) closeTextToPdf();
    });
    document.addEventListener("keydown", event=>{
      if(!overlay.classList.contains("open")) return;
      if(event.key === "Escape"){
        event.preventDefault();
        closeTextToPdf();
        return;
      }
      if(event.key === "Tab" && typeof trapFocus === "function") trapFocus(event, els.shell);
    });
    window.addEventListener("resize", ()=>{
      if(!overlay.classList.contains("open") || !state.previewPdf) return;
      clearTimeout(resizeTimer);
      resizeTimer = setTimeout(()=>renderPreviewPage(state.previewPage), 180);
    });

    modalBuilt = true;
  }

  function openTextToPdf(context, initialText, overwriteFileId){
    if(state.generating || state.saving){
      showToast("Please wait for the current job to finish");
      return;
    }
    buildModal();
    if(els.overlay.classList.contains("open")) return;
    state.context = context;
    state.lastText = "";
    state.lastResult = null;
    state.finalResult = null;
    state.saved = false;
    state.overwriteFileId = overwriteFileId || null;
    state.lastFocus = document.activeElement;
    els.source.value = initialText || "";
    els.fileName.value = "exam-paper";
    els.fileName.dataset.auto = "true";
    els.destination.textContent = contextLabel(context);
    clearPreview("Choose Update preview to see the formatted pages.");
    const draft = !initialText ? readDraft(context) : null;
    if(draft){
      els.source.value = draft.text;
      if(draft.fileName){
        els.fileName.value = draft.fileName;
        els.fileName.dataset.auto = "false";
      }
      setT2pStatus("Restored your unsaved draft.");
    }else{
      setT2pStatus("Paste the paper, then choose Update preview.");
    }
    updateCount();
    updateBadge();
    refreshActions();
    switchTab("edit");
    els.overlay.classList.add("open");
    document.body.classList.add("t2p-open");
    setTimeout(()=>{ try{ els.source.focus(); }catch(e){ /* ignore */ } }, 60);
  }

  window.openTextToPdf = openTextToPdf;
  window.closeTextToPdf = closeTextToPdf;
})();

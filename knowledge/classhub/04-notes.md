---
id: notes
title: Notes section
status: verified
keywords: notes, subject, subcategory, pdf, upload, library, book, file, 50 MB, storage, content_text, text extraction, OCR, re-scan, rescan, searchable text, Sanskrit, Padarth Vijnana, Samhita Adhyayan, Rachana Sharira, Kriya Sharira, reading mode, reader, headings, contents, clean up
---

## What the Notes section does

Notes is a subject-wise PDF library. Students choose a subject, optionally choose a subcategory, then browse, search by filename, open, or upload PDFs. Uploaded books are also made searchable by Topic Search.

The Notes UI does not use the legacy `notes` table. It reads and writes the `pdfs` table. The `notes` table exists but has no rows and no active UI.

## Subjects and subcategories

The subject list is hard-coded in the front end:

- Sanskrit (no subcategories)
- Padarth Vijnana (no subcategories)
- Samhita Adhyayan-1 (subcategories: AstangaHrudai, Charak Samhita)
- Rachana Sharira (subcategories: Modern, Ayurveda)
- Kriya Sharira (subcategories: Modern, Ayurveda)

For subjects without subcategories, the app opens the PDF library directly with `subcategory = null`. For subjects with subcategories, it shows a category chooser first.

## Browsing PDFs

The list is loaded from `pdfs` where:

- `subject` equals the selected subject, and
- `subcategory` equals the selected subcategory, or is null when the subject has no subcategory.

Files are ordered by `created_at` descending. The search box above the list filters by filename on the client. Each item shows the filename and upload date and has an "Open" link that opens the public file URL in a new tab.

If a file has not been re-scanned, a "Re-scan" button appears.

## Uploading a notes PDF
<!-- keywords: upload notes pdf, notes section, subject pdf, pdf upload -->

Upload is limited to one PDF at a time, maximum 50 MB. The workflow is:

1. Validate that the file is a PDF and is not over 50 MB.
2. Upload it to the public `pdfs` storage bucket at a path like `notes/<timestamp>_<uuid>_<sanitized-name>`.
3. Get the public URL with `getPublicUrl`.
4. Extract searchable text from the whole PDF in the browser.
5. Insert a row into `pdfs` with `file_name`, `file_url`, `subject`, `subcategory`, `collection_type = null`, `folder_id = null`, and `content_text`.
6. Refresh the current subject's list.

If the database insert fails after the storage upload, the app tries to remove the uploaded storage object so no orphan file is left. If extraction finds no useful text, the PDF is still saved but the student is warned that Topic Search cannot find anything inside it.

Only one heavy PDF job can run at a time. A progress bar shows upload and extraction progress, and the job can be cancelled. Leaving the page while a job is running triggers a browser warning.

## Text extraction and OCR

The app reads PDF text with PDF.js, page by page, up to 2,000 pages and about 9 million characters per book. It inserts page markers in the form `[[PAGE n]]` so Topic Search can report page numbers later.

If a page has little or no text layer, the app falls back to OCR with Tesseract.js. OCR is configured for English by default (`OCR_LANGS = "eng"`); the code comments note that `eng+hin` or `eng+san` could be used for Devanagari books but would be slower. OCR can be slow and can produce imperfect text.

The upload flow waits for extraction before inserting the database row, so large scanned books can take minutes.

## Re-scanning older PDFs

A re-scan downloads the existing public PDF, extracts its text again with the current reader, and updates `content_text` plus `rescanned = true`. If no readable text is found, the old text is kept and the student is told. Re-scans are available only for files where `rescanned` is false.

## Reading mode

The book icon in the PDF viewer opens a text-first reading mode built from the PDF's own text layer. It keeps its own position per book in `localStorage` (`classhub_reader_positions_v1`) and its text size, line spacing, page width, and light/sepia/dark theme in `classhub_reader_settings_v1` (falling back to the app theme).

- Text is rebuilt page by page. Tables, rotated pages, damaged or Devanagari text pages, and pages that are almost entirely graphics keep a layout-aware raw view or the original page image; other pages (including pages with a diagram plus real text) can use AI-cleaned Markdown cached in `pdfs.formatted_pages`. Any page's original image can still be toggled with the Original button.
- Pinching the text (or Ctrl+wheel on desktop) magnifies the reading column up to 2.5x like zooming a photo: the layout and line breaks stay identical, the view scales around the pinch point, and it pans sideways when wider than the screen. It does not change the text-size setting saved by the Aa panel, and it resets when reading mode closes.
- Page boundaries are a quiet rule; the page number itself lives in the small section bar and the footer controls.
- Shloka lines (Devanagari with a danda or double danda) are shown as a boxed crop of the rendered page even when the text layer is intact, because plain-text Devanagari loses conjunct shaping. Consecutive verse lines are kept in one image, and a very wide image is fitted to the column width. Text that the PDF itself draws as an image (common for Devanagari fonts without a ToUnicode map) is located from the page's image operations and shown the same way. This is done at read time, so it applies to every note, including ones uploaded earlier.
- Headings use a strong visual hierarchy: `#`/`##`/`###` have distinct sizes, an accent rule, and larger spacing before a heading than between a heading and its own content.
- Heading detection uses PDF font size and bold flags, all-caps lines, numbering patterns (`1.2`, `Chapter`, `Unit`, `अध्याय`, etc.), extra vertical gaps, and PDF bookmarks/outline titles.
- A section bar above the text shows the current heading and page, with previous/next heading buttons and a Contents sheet. Contents combines PDF outline entries, cached AI headings, and headings found on built pages; tapping an entry jumps to that heading.
- The Clean up button asks the `format-pdf` Edge Function to re-clean the current page with `force: true`, replacing the cached `formatted_pages` entry and improving heading Markdown. The AI prompt requires every chapter/section/subsection title to be marked as a Markdown heading.
- Find in book (Ctrl+F or the search icon in the reading header) searches the book's stored page text, shows a match count, and jumps between matches with previous/next, flashing the matching block.
- The bookmark icon saves the current page (with its heading) per book in `classhub_reader_bookmarks_v1`; saved pages are listed at the top of the Contents sheet.
- Selecting text shows a small Copy/Share toolbar.
- Reading positions are also synced to the signed-in account in the `reader_positions` table (one row per user and book, with the furthest page read), so a student can continue on another device. The Progress section shows a "Continue reading" card from those rows.
- The original-page toggle, report button, CR edit actions, and Topic Search highlight still apply on top of reading mode.

## Text to PDF

Upload panels include a Text to PDF helper: paste exam-paper or notes text, preview it, then download or save the generated PDF into Notes or Test Papers. The generator parses HTML-like/Markdown formatting safely (never executes it), recognises exam structure (institution, title, meta pairs, sections, questions, options, lists, tables), and lays out A4 pages with pdf-lib and embedded Noto fonts, so Sanskrit/Devanagari is preserved.

Blocks can also be marked by hand with a symbol on both sides of a line: `=== chapter ===` becomes a chapter heading (h1, centred), `== section ==` a section heading (h2), `= sub-heading =` a sub-heading (h3), and `~ shloka ~` a shloka. Shlokas are embedded in the PDF as images rendered on a canvas rather than as plain text, because canvas font shaping keeps Devanagari conjuncts and matras exact while pdf-lib's text layout cannot run the font's shaping tables; the shloka text is still written to the page's searchable text. The markers are stripped from the output text and the content keeps its original styling. Normal Markdown (`#`, `>`, lists, tables) and HTML tags still work alongside them.

`[flow] … [/flow]` draws a vertical flowchart (one box per line, `? ` for a decision diamond, arrows between them). The Insert row adds table, flowchart, shloka and marks snippets, a Template menu loads exam/notes/MCQ starters, and Style selects a bordered, striped or compact table plus narrow/normal/wide page margins. Unsaved editor text is autosaved per destination in `classhub_t2p_drafts_v1` and restored next time; it is cleared once the PDF is saved to ClassHub.

## Permissions and limits

- The `pdfs` bucket is public, so anyone with the file URL can read a PDF.
- Reading PDFs is allowed to anonymous and authenticated users.
- Inserting PDFs and uploading to the `pdfs` storage bucket is currently allowed to anonymous and authenticated users by RLS.
- Updating PDFs (used by Re-scan) is allowed by the "anyone can rescan pdfs" policy.
- CR-only delete policies exist for the table and storage bucket, but the Notes UI has no delete button.

Status: verified for browsing, uploading, extracting, opening, and re-scanning. Partial for lifecycle management: there is no delete, rename, move, or edit-subject flow in the UI.

## Common errors

- "Please select a PDF file." The chosen file is not a PDF.
- "This file is over 50 MB." Choose a smaller file.
- "PDF uploaded, but no readable text was found..." The file is saved but not searchable until a better scan or OCR result is available.
- "Upload failed" or "Could not load PDFs" usually means a storage, network, or RLS problem.
- "No readable text found — old text kept" means a re-scan did not improve the file.

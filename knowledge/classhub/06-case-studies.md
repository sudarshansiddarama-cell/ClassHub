---
id: case-studies
title: Case Studies section
status: verified
keywords: case studies, case, patient, photos, images, photo, picture, folder, new folder, new case, upload, case_folders, parent_folder_id, photos table, case_papers, case paper, pdf, image, description, storage, gallery, realtime
---

## What the Case Studies section does

Case Studies is a two-level library: **folders** contain **cases**, and each case contains photos and image-or-PDF case papers.

- The landing view shows only the top-level folder list and a **+ New folder** option above it.
- Opening a folder shows a **Cases** list and a **+ New case** option. There are no photo or case-paper upload panels at folder level.
- **+ New case** opens a unified form with Title of the case, Description, Case photos, and Case papers (images or PDFs, multi-select). Uploading creates the case inside the open folder and opens the case view.
- The case view shows the case description, photo cards (with per-photo description editing and an in-app photo viewer), and case-paper cards with previews that open in-app (image viewer or PDF viewer). It has no upload panels.

The page ID is `photos`, while the visible title is Case Studies. There is no "Unfiled photos" pseudo-folder; all content lives inside folders and cases.

## Data model used by the UI

Folders and cases both live in `case_folders`; the `parent_folder_id` column separates them:

- `id` uuid primary key
- `folder_name` text: folder name for a top-level folder, or case title for a case row
- `description` text nullable: case description for a case row (folder rows normally leave it null)
- `parent_folder_id` uuid nullable, references `case_folders(id)` on delete cascade: null for a top-level folder, folder id for a case
- `created_at` timestamptz
- `class_id` uuid, defaults to `current_class_id()`

Migrations: `20261217030000_add_case_folder_description.sql` adds `description`; `20261217040000_add_case_folder_parent.sql` adds `parent_folder_id` and index `case_folders_parent_created_idx`.

Photos live in `photos`:

- `id` bigint identity primary key
- `file_name` text
- `file_url` text
- `created_at` timestamptz
- `folder_id` uuid, nullable in the schema; the UI sets it to the case row's id
- `class_id` uuid, defaults to `current_class_id()`
- `description` text nullable, optional caption below the photo (UI limit 600 characters)

Case papers live in `case_papers`:

- `id` uuid primary key, default `gen_random_uuid()`
- `folder_id` uuid not null, references `case_folders(id)` on delete cascade; in the UI this is the case row's id
- `file_name` text
- `file_url` text
- `created_at` timestamptz, default now
- `class_id` uuid, defaults to `current_class_id()`

Migration: `supabase/migrations/20261217020000_add_case_papers.sql`.

## Landing view: folder list and New folder

The landing view shows a breadcrumb (`Home / Case Studies`), a **Case studies** heading with a **+ New folder** toggle on the same row, and the folder list. The toggle opens a one-line form with a folder-name input and **Create** button (max 100 characters). Creating a folder inserts `{ folder_name }` into `case_folders`, clears the form, shows "Folder created.", and silently reloads the list.

Top-level folders are queried with `parent_folder_id is null`, newest first. Each folder card shows the folder icon, folder name, optional description snippet, and "Open folder". With no folders, the list shows "No case folders yet. Tap + New folder above to create the first one." Long folder and case names wrap inside their own grid column (`minmax(0,1fr)`) with `min-width:0`/`overflow-wrap:anywhere` so they never overlap the "Open folder" / "Open case" label on narrow phones.

`loadCaseFolders()` uses a request token (`caseFoldersRequest`) so stale responses are ignored and overlapping local/realtime refreshes do not duplicate cards. There is no rename, delete, reorder, or cover image UI for folders.

## Folder view: case list and New case

Opening a folder shows breadcrumb `Home / Case Studies / <folder name>`, a **Cases** heading with a **+ New case** button, and the folder's cases (`parent_folder_id = folder.id`, newest first). Case cards show the title, a one-line description snippet when set, and "Open case". With no cases, the list shows "No cases yet. Tap + New case to upload the first one."

`loadCaseItems()` uses its own request token (`caseItemsRequest`) to avoid duplicate cards. There are no Add photos or Add case paper upload panels in the folder view; uploads happen through **+ New case**.

## New case screen and unified upload

Tapping **+ New case** opens breadcrumb `Home / Case Studies / <folder name> / New case` with the expanded-by-default collapsible **Add case study** panel:

- **Title of the case** (`caseTitleInput`, text input, max 100 characters)
- **Description** (`caseDescriptionInput`, textarea, max 600 characters)
- **Case photos** (`casePhotoFiles`, multi-image picker)
- **Case papers** (`casePaperFile`, multi image-or-PDF picker with accept `.pdf,application/pdf,image/*`; the input has `multiple`)
- **Upload case study** button

The pickers never mention a 4-file cap in their static labels or metadata (photo meta is "Images · select one or more"; case papers meta is "Image or PDF · up to 50 MB"). Users can select any number of photos and any number of papers; a friendly error appears only once more than 4 photos or more than 4 papers are selected (checked on `input`/`change` and again when uploading).

Validation before uploading:

1. Title is required and must be 100 characters or fewer.
2. Description must be 600 characters or fewer (it may be empty).
3. At least one case photo or case paper must be chosen.
4. More than 4 selected photos or more than 4 selected papers is rejected by `caseSelectionCountError()`: "Too many case photos: choose 4 or fewer (you selected N)." or "Too many case papers: choose 4 or fewer (you selected N)."
5. If any case papers are chosen, each must be an image or a PDF (resolved via MIME type, filename extension, or magic bytes) and 50 MB or smaller.

Upload flow (`uploadNewCaseStudy`):

1. Resolve each selected photo's MIME type using `resolveCasePhotos()` (`File.type`, filename extension, then magic bytes). Non-images are counted as skipped.
2. If no valid photos remain and there is no case paper, stop with "Selected photos are not images."
3. Insert `{ folder_name: title, description: description || null, parent_folder_id: <open folder id> }` into `case_folders` and read back the new case row.
4. Upload valid photos through `uploadCasePhotoItems()` with `folder_id = case row id`, seeding each photo's `description` with the case description when provided.
5. Resolve every selected paper's MIME type with `casePaperMimeType()` before creating the case, then upload papers sequentially through `uploadCasePaperFile()` with `folder_id = case row id` (progress reads "Uploading case paper i of N…" when more than one). Image and PDF case papers both use the public `pdfs` bucket under `case-studies/<caseId>/papers/...`, with the resolved content type preserved on the stored object so images open inline.
6. If nothing was uploaded (no photo succeeded and no case paper succeeded), delete the newly created case row and show an error while staying on the New case form.
7. If at least one item uploaded, keep the case, clear the form, open the case view, and show a summary such as "Case uploaded with 2 photos and 2 case papers." Partial photo and paper failures are counted separately and appended, as are skipped non-images; a toast confirms the upload.

## Case view: photos, descriptions, and case papers

The case view shows breadcrumb `Home / Case Studies / <folder name> / <case title>`, the full case description when set, a search field, a **Photos** gallery, and a **Case papers** list. There are no upload panels here.

Photos are shown as responsive cards (`.case-photo-grid` / `.case-photo-card`) with thumbnail, filename, relative upload date, and description. Photo, folder, and case descriptions use the normal readable text color (`var(--text)`), not muted gray. A search field filters photos by filename or description. Each card has an "Add description" / "Edit description" action; when a photo has no description, that action opens the in-app viewer directly in description-edit mode. Tapping a thumbnail or "Open photo" opens the in-app `#casePhotoViewer`: back button, image, prev/next arrows with `1 / N` counter when there are multiple photos, date, description card, and Edit description / Add description with Save and Cancel. Saving updates `photos.description` (empty input clears it to null), re-renders the gallery and viewer, and shows "Description saved." Escape closes the viewer.

Case papers are shown as cards in the same grid layout (`.case-photo-card case-paper-card`), newest first, with filename, relative date, and actions:

- Image case papers show a thumbnail preview and an "Image case paper" description; clicking the thumbnail or "Open paper" opens the image in the in-app `#casePhotoViewer` in `papers` mode (prev/next across the case's image papers; description card and edit button hidden).
- PDF case papers render page 1 as a preview via pdf.js (`ensurePdfJs`, queued one at a time and cached by URL), show a `PDF` badge, and update their description to `PDF · N page(s)`. Clicking opens the existing in-app `#pdfViewer` with `backLabel: "Back"`.
- `openPdfViewer()` accepts an optional `backLabel` (defaults to "Results"); the viewer's back buttons use `#pvBackLabel` / `#rdBackLabel` so normal test-paper opens still say "Results".
- Missing or invalid paper URLs show a placeholder icon and a disabled Open button.

There is no delete UI for folders, cases, photos, or case papers, and no edit UI for the case or folder description.

## Storage and helpers

- Photos upload to the public `photos` bucket at `case-studies/<caseId>/<timestamp>_<unique-id>_<sanitized-name>`.
- Case papers (images or PDFs) upload to the public `pdfs` bucket at `case-studies/<caseId>/papers/<timestamp>_<unique-id>_<sanitized-name>`.
- `resolveCasePhotos()` resolves image MIME with extension and magic-byte fallback (PNG, JPEG, GIF, WebP, BMP, AVIF, HEIC) because Android file providers can return an empty MIME type. `uploadCasePhotoItems()` re-wraps the upload in a `File` carrying the resolved MIME type when the original `File.type` is missing, so photos are served as `image/...`.
- The photo and case-paper pickers keep a real native `<input type="file">` stretched invisibly over the whole `.file-picker` box (`position:absolute; inset:0; width:100%; height:100%; opacity:0; z-index:2`) so taps hit and activate the native file input directly in Android WebView instead of relying on a `<label>` wrapper or programmatic `input.click()`. The selected file name or photo count, size, accent styling, and "Change" action update on both `change` and `input` events.
- The Android `WebActivity` appends a cache-busting timestamp (`freshPageUrl`) to the live page URL on each launch so the WebView does not keep serving stale HTML/picker code. Its file chooser requests multi-select with `EXTRA_ALLOW_MULTIPLE` and `FLAG_GRANT_READ_URI_PERMISSION`, parses returned `ClipData` or a single `Uri` directly in `onActivityResult` before falling back to `FileChooserParams.parseResult`, and delivers the URI array to the WebView file callback.
- `casePaperMimeType()` accepts `application/pdf`, image MIME types, `.pdf` filenames, PDF magic bytes (`%PDF-`), and falls back to `photoMimeType()` for images. `uploadCasePaperFile()` re-wraps the upload in a `File` carrying the resolved MIME type when the original `File.type` is missing, so the public object is served as `image/...` or `application/pdf` instead of `application/octet-stream`.
- `uniqueFileId()` uses `crypto.randomUUID()` when available and falls back to `crypto.getRandomValues()` or `Math.random()`.
- If a database insert fails after a storage upload, the app tries to remove that storage object.
- The status at the top of the Case Studies page shows progress ("Creating case…", "Uploading case photo 1 of 2…", "Uploading case paper…") and a final summary; a toast confirms success.

## Realtime updates

Realtime subscriptions exist for `photos`, `pdfs`, and `case_papers` with a 600 ms debounce. Case Studies refreshes quietly:

- On the folder list, photo changes trigger a silent folder reload.
- Inside a folder, photo changes trigger a silent case-list reload.
- Inside a case, photo changes trigger a silent photo reload, skipped while a description editor is open so unsaved text is not interrupted. If the photo viewer is open in `photos` mode, it stays on the same photo (or closes if that photo was removed).
- `case_papers` changes trigger a silent reload of the open case's case paper list. If the viewer is open in `papers` mode, it refreshes to the same image paper or closes if it was removed.
- Silent reloads keep the status message and do not replace the view with skeletons.

## Permissions and limits

- The `photos` and `pdfs` buckets are public for reads.
- `case_folders`: authenticated class-scoped select, insert, and delete; no update policy.
- `photos`: authenticated class-scoped select, insert, and update; no delete policy. The update policy powers description editing.
- `case_papers`: authenticated class-scoped select and insert; the insert check also requires the parent `case_folders` row to belong to the caller's class. No update or delete policy.
- Storage cleanup delete policies let authenticated uploaders remove their own objects under `photos/case-studies/...` and `pdfs/case-studies/...` if a database insert fails.
- RLS requires a signed-in class member even though the UI does not gate the upload buttons behind a sign-in prompt.

Status: verified for folder creation, folder-to-case hierarchy, unified New case upload with multiple photos and multiple image-or-PDF case papers, >4 selection validation, card-grid case papers with image thumbnails and PDF first-page previews, in-app photo/paper/PDF viewers, readable description colors, narrow-phone wrapping, and realtime refreshes. Partial for management: no delete, rename, reorder, or description editing for folders/cases.

## Common errors

- "Enter a folder name first." The New folder form was submitted empty.
- "Folder name must be 100 characters or fewer." The folder name exceeds the limit.
- "Could not create folder: …" Folder insert failed.
- "Enter a title for the case." The unified New case form has no title.
- "Case title must be 100 characters or fewer." The title exceeds the limit.
- "Description must be 600 characters or fewer." The description exceeds the limit.
- "Choose at least one case photo or case paper." Neither a photo nor a paper was selected.
- "Selected photos are not images." No valid image remained and no case paper was selected.
- "Could not create case: …" The case insert or all uploads failed; the empty case row is cleaned up.
- "Each case paper must be an image or PDF file." At least one selected case paper is neither an image nor a PDF.
- "Each case paper must be 50 MB or smaller." A selected image or PDF case paper exceeds the 50 MB limit.
- "Too many case photos: choose 4 or fewer (you selected N)." More than 4 case photos are selected.
- "Too many case papers: choose 4 or fewer (you selected N)." More than 4 case papers are selected.
- "Could not load folders", "Could not load cases", "Could not load photos", or "Could not load case papers" usually means a network or permission problem.
- "You don't have permission to do that." usually means the signed-in account is not a member of the class.

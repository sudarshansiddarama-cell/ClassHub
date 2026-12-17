---
id: case-studies
title: Case Studies section
status: verified
keywords: case studies, case, patient, photos, images, photo, picture, folder, upload, new case, case_folders, photos table, case_papers, case paper, pdf, description, storage, gallery, realtime
---

## What the Case Studies section does

Case Studies is a folder-based case library. The landing view shows only the case folder list and a **+ New case** button. Tapping **+ New case** opens a dedicated **New case** screen where the student uploads the case title, a case description, one or more case photos, and a PDF case paper in a single form. That upload creates the case folder and attaches everything to it, then opens the new folder. Inside a folder, students can add more photos, edit a description below each photo, and attach more PDF case papers. The page ID is `photos`, while the visible title is Case Studies.

All case-study content lives inside folders. There is no "Unfiled photos" pseudo-folder in the UI; all uploads target a real case folder.

## Data model used by the UI

Folders live in `case_folders`:

- `id` uuid primary key
- `folder_name` text, set to the case title from the unified upload form
- `description` text, nullable, set to the case description from the unified upload form
- `created_at` timestamptz
- `class_id` uuid, defaults to `current_class_id()`

Migration: `supabase/migrations/20261217030000_add_case_folder_description.sql` adds `description`.

Photos live in `photos`:

- `id` bigint identity primary key
- `file_name` text
- `file_url` text
- `created_at` timestamptz
- `folder_id` uuid, nullable in the schema; the UI always sets it to a real case folder id
- `class_id` uuid, defaults to `current_class_id()`
- `description` text, nullable

`description` is an optional caption written below the photo (UI limit 600 characters). Photos uploaded in the unified upload form are seeded with the case description.

Case papers live in `case_papers`:

- `id` uuid primary key, default `gen_random_uuid()`
- `folder_id` uuid not null, references `case_folders(id)` on delete cascade
- `file_name` text
- `file_url` text
- `created_at` timestamptz, default now
- `class_id` uuid, defaults to `current_class_id()`

Migration: `supabase/migrations/20261217020000_add_case_papers.sql`.

## Landing view: folder list and New case button

The landing view shows a breadcrumb (`Home / Case Studies`), a **Case studies** heading styled like the Notes and Test Papers lists with a **+ New case** button on the same row, and the folder list. The unified upload form is not shown on the landing page.

The folder list is ordered by creation date, newest first. Each folder card shows the folder icon, title, a one-line description snippet when `description` is set, and "Open case". With no folders, the list shows "No case studies yet. Tap + New case above to create the first one."

There is no rename, delete, reorder, or cover image UI for case folders, and no edit UI for the folder description.

`loadCaseFolders()` fetches the folder list before rendering and uses a request token (`caseFoldersRequest`) so stale responses are ignored. This prevents duplicate folder cards when a local reload and a realtime reload overlap.

## New case screen and unified upload

Tapping **+ New case** sets `selectedCaseFolder = "new"` and renders a breadcrumb (`Home / Case Studies / New case`) with the expanded-by-default collapsible **Add case study** panel. The panel contains, in one place:

- **Title of the case** (`caseTitleInput`, text input, max 100 characters)
- **Description** (`caseDescriptionInput`, textarea, max 600 characters)
- **Case photos** (`casePhotoFiles`, multi-image picker)
- **Case paper** (`casePaperFile`, single PDF picker)
- **Upload case study** button

Validation before uploading:

1. Title is required and must be 100 characters or fewer.
2. Description must be 600 characters or fewer (it may be empty).
3. At least one case photo or the case paper must be chosen.
4. If a case paper is chosen, it must be a PDF (MIME type `application/pdf` or a `.pdf` filename) and 50 MB or smaller.

Upload flow (`uploadNewCaseStudy`):

1. Resolve each selected photo's MIME type using the shared `resolveCasePhotos()` helper (`File.type`, then filename extension, then magic bytes). Non-images are counted as skipped.
2. If no valid photos remain and there is no case paper, stop with "Selected photos are not images."
3. Insert `{ folder_name: title, description: description || null }` into `case_folders` and read back the new folder row.
4. Upload valid photos through the shared `uploadCasePhotoItems()` helper with that `folder_id`, setting each photo's initial `description` to the case description when provided.
5. If a case paper was chosen, upload it through the shared `uploadCasePaperFile()` helper into the same folder.
6. If nothing was uploaded (no photo succeeded and the case paper failed), delete the newly created empty `case_folders` row and show an error while staying on the New case screen.
7. If at least one item uploaded, keep the folder, clear the form and pickers, select the created folder, render its folder view, and show a summary such as "Case study uploaded with 2 photos and case paper." Partial photo/paper failures and skipped non-images are appended to the message; a toast confirms the upload.

## Photo uploads inside a folder

Inside a folder, a collapsible **Add photos** panel accepts multiple image files at once and starts open automatically when a folder has no photos yet. This uses the same `uploadCasePhotos()` flow and shared helpers:

1. Resolve the MIME type from `File.type`, then the filename extension, then file magic bytes (PNG, JPEG, GIF, WebP, BMP, AVIF, HEIC) because Android file providers can return an empty MIME type.
2. Skip anything that is still not an image.
3. Upload to the public `photos` bucket at `case-studies/<folderId>/<timestamp>_<unique-id>_<sanitized-name>`.
4. Get the public URL.
5. Insert `{ file_name, file_url, folder_id }` into `photos`.
6. Count success or failure for each file.

`uniqueFileId()` uses `crypto.randomUUID()` when available and falls back to `crypto.getRandomValues()` or `Math.random()` on older Android WebViews.

If the database insert fails after a storage upload, the app tries to remove that storage object. The status at the top of the Case Studies page shows per-file progress ("Uploading photo 2 of 3…" or "Uploading case photo 1 of 2…") and a final summary of uploaded, failed, and skipped photos. A toast confirms successful uploads, and the gallery refreshes silently instead of showing a skeleton.

## Viewing photos, descriptions, and case description

Inside a folder, the full case description appears at the top of the folder view when set.

Photos are shown as a responsive card gallery with a thumbnail, filename, relative upload date, and description below the image. A search field filters the folder by filename or description.

Each card has an "Add description" / "Edit description" action that opens an inline textarea with Save and Cancel. While the editor is open, the description text and edit button are hidden so the editor stays visible. Opening the editor and focusing the field scrolls it into view, including after the phone keyboard resizes the viewport. Saving updates `photos.description` for that photo row (empty input clears it to `null`), re-renders the gallery, and shows "Description saved." in the status line.

There is no in-app lightbox, swipe viewer, zoom, download button, or tag. Tapping a thumbnail opens the public URL in a new tab.

## Case papers

Inside every case folder, below the photos, a "Case papers" section lists the PDFs attached to that folder. It has its own collapsible "Add case paper" panel with the shared custom PDF picker, plus an "Upload case paper" button. Case papers can also be attached when the case is created via the unified **Add case study** form; both paths share `isCasePaperFile()` and `uploadCasePaperFile()`.

Uploading a case paper inside a folder:

1. Validates that a file is selected, the MIME type is `application/pdf` or the name ends in `.pdf`, and the file is 50 MB or smaller.
2. Uploads to the public `pdfs` bucket at `case-studies/<folderId>/papers/<timestamp>_<unique-id>_<sanitized-name>`.
3. Inserts `{ folder_id, file_name, file_url }` into `case_papers`.
4. Clears the picker, silently reloads the list, and shows "Case paper uploaded." plus a toast.

If the insert fails, the app tries to remove the uploaded storage object. Each listed paper shows a file icon, name, "PDF · date", and an **Open** link that opens the public URL in a new tab. There is no delete UI for case papers.

## Realtime updates

Realtime subscriptions exist for `photos`, `pdfs`, and `case_papers` with a 600 ms debounce. Case Studies refreshes quietly:

- While viewing the folder list, photo changes trigger a silent folder reload.
- While viewing a folder, photo changes trigger a silent photo reload, skipped while a description editor is open so unsaved text is not interrupted.
- `case_papers` changes trigger a silent reload of the open folder's case paper list.
- Silent reloads keep the status message and do not replace the view with skeletons.
- `loadCaseFolders()` ignores stale responses via `caseFoldersRequest`, so overlapping local and realtime refreshes do not duplicate cards.

## Permissions and limits

- The `photos` and `pdfs` buckets are public for reads.
- `case_folders`: authenticated class-scoped select, insert, and delete; no update policy.
- `photos`: authenticated class-scoped select, insert, and update; no delete policy. The update policy powers description editing.
- `case_papers`: authenticated class-scoped select and insert; the insert check also requires the parent folder to belong to the caller's class. No update or delete policy.
- Storage cleanup delete policies let authenticated uploaders remove their own objects under `photos/case-studies/...` and `pdfs/case-studies/...` if a database insert fails.
- There is no delete UI for folders, photos, or case papers.
- RLS requires a signed-in class member even though the UI does not gate the upload buttons behind a sign-in prompt.

Status: verified for the New case unified upload, folders with descriptions, multi-image uploads with MIME fallback, gallery viewing, photo descriptions, case paper uploads, and realtime refreshes. Partial for management: no delete, rename, reorder, or folder-description editing.

## Common errors

- "Enter a title for the case." The unified upload has no case title.
- "Case title must be 100 characters or fewer." The title exceeds the limit.
- "Description must be 600 characters or fewer." The description exceeds the limit.
- "Choose at least one case photo or case paper." Neither a photo nor a paper was selected in the unified form.
- "Selected photos are not images." No valid image remained and no case paper was selected.
- "Could not create case study: …" The folder insert or all uploads failed; the empty folder is cleaned up.
- "Choose at least one photo." No photo file was selected inside a folder.
- "Choose a folder first." The photo upload ran without an open folder.
- The final photo message can include "N failed" or "N skipped (not an image)."
- "Choose a PDF case paper first." No case paper file was selected.
- "Please choose a PDF file for the case paper." The selected case paper is not a PDF.
- "Case paper must be 50 MB or smaller." The PDF exceeds the 50 MB limit.
- "Could not load folders", "Could not load photos", or "Could not load case papers" usually means a network or permission problem.
- "You don't have permission to do that." usually means the signed-in account is not a member of the class.

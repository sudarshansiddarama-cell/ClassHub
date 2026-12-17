---
id: case-studies
title: Case Studies section
status: verified
keywords: case studies, case, patient, photos, images, photo, picture, folder, upload, unfiled, case_folders, photos table, case_papers, case paper, pdf, description, storage, gallery, realtime
---

## What the Case Studies section does

Case Studies is a folder-based case library. Students create a folder per case, upload one or more photos into it, add a description below each photo, and attach one or more PDF case papers to the same folder. The page ID is `photos`, while the visible title is Case Studies.

## Data model used by the UI

Folders live in `case_folders`:

- `id` uuid primary key
- `folder_name` text
- `created_at` timestamptz
- `class_id` uuid, defaults to `current_class_id()`

Photos live in `photos`:

- `id` bigint identity primary key
- `file_name` text
- `file_url` text
- `created_at` timestamptz
- `folder_id` uuid, nullable
- `class_id` uuid, defaults to `current_class_id()`
- `description` text, nullable

A null `folder_id` means the photo is "unfiled". `description` is an optional caption written below the photo (UI limit 600 characters).

Case papers live in `case_papers`:

- `id` uuid primary key, default `gen_random_uuid()`
- `folder_id` uuid not null, references `case_folders(id)` on delete cascade
- `file_name` text
- `file_url` text
- `created_at` timestamptz, default now
- `class_id` uuid, defaults to `current_class_id()`

Migration: `supabase/migrations/20261217020000_add_case_papers.sql`.

## Folder list and unfiled photos

The folder list is ordered by creation date, newest first. If any photos have `folder_id = null`, the page also shows an "Unfiled photos" card with the count. Selecting it opens a pseudo-folder that lists those photos.

There is no rename, delete, reorder, or cover image UI for case folders. Case papers are only available inside real folders, not in the "Unfiled photos" pseudo-folder.

## Creating a folder and uploading photos

The student creates a folder with a name. The app inserts `{ folder_name }` into `case_folders`, then silently reloads the folder list.

Upload accepts multiple image files at once. The "Add photos" upload panel is collapsible and starts open automatically when a folder has no photos yet. For each image:

1. Resolve the MIME type from `File.type`, then the filename extension, then file magic bytes (PNG, JPEG, GIF, WebP, BMP, AVIF, HEIC) because Android file providers can return an empty MIME type.
2. Skip anything that is still not an image.
3. Upload to the public `photos` bucket at `case-studies/<folderId or "unfiled">/<timestamp>_<unique-id>_<sanitized-name>`.
4. Get the public URL.
5. Insert `{ file_name, file_url }` into `photos`, adding `folder_id` only when the folder is a real folder.
6. Count success or failure for each file.

`uniqueFileId()` uses `crypto.randomUUID()` when available and falls back to `crypto.getRandomValues()` or `Math.random()` on older Android WebViews.

If the database insert fails after a storage upload, the app tries to remove that storage object. The status at the top of the Case Studies page shows per-file progress ("Uploading photo 2 of 3…") and a final summary of uploaded, failed, and skipped photos. A toast confirms successful uploads, and the gallery refreshes silently instead of showing a skeleton.

## Viewing photos and descriptions

Photos are shown as a responsive card gallery with a thumbnail, filename, relative upload date, and description below the image. A search field filters the folder by filename or description.

Each card has an "Add description" / "Edit description" action that opens an inline textarea with Save and Cancel. While the editor is open, the description text and edit button are hidden so the editor stays visible. Opening the editor and focusing the field scrolls it into view, including after the phone keyboard resizes the viewport. Saving updates `photos.description` for that photo row (empty input clears it to `null`), re-renders the gallery, and shows "Description saved." in the status line.

There is no in-app lightbox, swipe viewer, zoom, download button, or tag. Tapping a thumbnail opens the public URL in a new tab.

## Case papers

Inside every real case folder, below the photos, a "Case papers" section lists the PDFs attached to that folder. It has its own collapsible "Add case paper" panel with the shared custom PDF picker, plus an "Upload case paper" button.

Uploading a case paper:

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

## Permissions and limits

- The `photos` and `pdfs` buckets are public for reads.
- `case_folders`: authenticated class-scoped select, insert, and delete; no update policy.
- `photos`: authenticated class-scoped select, insert, and update; no delete policy. The update policy powers description editing.
- `case_papers`: authenticated class-scoped select and insert; the insert check also requires the parent folder to belong to the caller's class. No update or delete policy.
- Storage cleanup delete policies let authenticated uploaders remove their own objects under `photos/case-studies/...` and `pdfs/case-studies/...` if a database insert fails.
- There is no delete UI for folders, photos, or case papers.
- RLS requires a signed-in class member even though the UI does not gate the upload buttons behind a sign-in prompt.

Status: verified for folders, multi-image uploads with MIME fallback, unfiled photos, gallery viewing, photo descriptions, case paper uploads, and realtime refreshes. Partial for management: no delete, rename, or reorder.

## Common errors

- "Choose at least one photo." No photo file was selected.
- "Choose a folder first." The photo upload ran without an open folder.
- The final photo message can include "N failed" or "N skipped (not an image)."
- "Choose a PDF case paper first." No case paper file was selected.
- "Please choose a PDF file for the case paper." The selected case paper is not a PDF.
- "Case paper must be 50 MB or smaller." The PDF exceeds the 50 MB limit.
- "Could not load folders", "Could not load photos", or "Could not load case papers" usually means a network or permission problem.
- "You don't have permission to do that." usually means the signed-in account is not a member of the class.

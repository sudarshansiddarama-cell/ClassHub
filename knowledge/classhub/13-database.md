---
id: database
title: Database structure and relationships
status: verified
keywords: database, supabase, postgres, schema, tables, columns, relationships, foreign keys, indexes, triggers, functions, RPC, view, profiles, pdfs, notes, notices, photos, case_folders, case_papers, chat_messages, community_posts, post_likes, post_comments, ai_conversations, ai_messages, storage buckets, RLS
---

## Overview

The Supabase project uses the `public` schema for app data and `auth.users` for accounts. Storage has three buckets: `pdfs`, `photos`, and `community-media`.

The live schema was inspected directly. This document describes the tables that exist, not just the tables the UI uses.

## profiles table

- `id` uuid primary key, references `auth.users(id)` on delete cascade.
- `display_name` text not null, default `Student`.
- `avatar_url` text nullable.
- `bio` text not null, default empty string.
- `status` text not null, default empty string.
- `created_at` timestamptz not null, default now.
- `role` text not null, default `student`.

Used by the profile page, accounts directory, community author names, and the auth trigger.

## pdfs

- `id` bigint identity primary key.
- `file_name` text not null.
- `file_url` text not null.
- `created_at` timestamptz default now.
- `subject` text nullable.
- `subcategory` text nullable.
- `collection_type` text nullable.
- `folder_id` bigint nullable, references `test_paper_folders(id)` on delete set null.
- `content_text` text nullable.
- `search_vector` tsvector generated always as `to_tsvector('english', coalesce(content_text, ''))`.
- `rescanned` boolean not null, default true.
- `hidden` boolean not null, default false. Hidden books stay in the database and open by link, but are left out of the Notes/Test Papers lists, Topic Search and the MCQ source list. Added by `supabase/migrations/20261219010000_add_pdf_hidden_flag.sql`.

Used by both Notes and Test Papers. A GIN index `pdfs_search_idx` supports full-text search.

## test_paper_folders

- `id` bigint identity primary key.
- `category` text not null, checked to `pyqs` or `current_year`.
- `folder_name` text not null, 1–100 characters.
- `created_at` timestamptz not null, default now.

## case_folders

Stores both top-level case folders (`parent_folder_id` null) and case studies inside a folder (`parent_folder_id` = folder id).

- `id` uuid primary key, default gen_random_uuid.
- `folder_name` text not null. Folder name for a top-level folder, or case title for a case row.
- `created_at` timestamptz nullable, default now.
- `class_id` uuid not null, default `current_class_id()`.
- `description` text nullable. Case description for a case row; shown on the case card and at the top of the case view. Migration: `supabase/migrations/20261217030000_add_case_folder_description.sql`.
- `parent_folder_id` uuid nullable, references `case_folders(id)` on delete cascade. Null for top-level folders, folder id for cases. Index: `case_folders_parent_created_idx` on `(parent_folder_id, created_at desc)`. Migration: `supabase/migrations/20261217040000_add_case_folder_parent.sql`.

## case_papers

- `id` uuid primary key, default gen_random_uuid.
- `folder_id` uuid not null, references `case_folders(id)` on delete cascade.
- `file_name` text not null.
- `file_url` text not null.
- `created_at` timestamptz nullable, default now.
- `class_id` uuid not null, default `current_class_id()`.

Stores image or PDF case papers attached to a case row. Index: `case_papers_folder_id_idx` on `(folder_id)`. In the `supabase_realtime` publication.

## photos

- `id` bigint identity primary key.
- `file_name` text not null.
- `file_url` text not null.
- `created_at` timestamptz default now.
- `folder_id` uuid nullable.
- `class_id` uuid not null, default `current_class_id()`.
- `description` text nullable.

`folder_id` is logically a case row id, but the live schema has no foreign key from `photos.folder_id` to `case_folders.id`. The UI relies on matching ids only and always sets `folder_id` to a real case row id. `description` stores the caption shown below each case-study photo; photos uploaded through the unified New case form start with the case description and can be edited per photo afterward. In the `supabase_realtime` publication.

## notices

- `id` bigint identity primary key.
- `title` text not null.
- `content` text nullable.
- `created_at` timestamptz default now.

## chat_messages

- `id` bigint identity primary key.
- `sender_name` text not null.
- `message` text nullable.
- `created_at` timestamptz not null, default now.
- `message_type` text not null, default `text`.
- `media_url` text nullable.
- `reply_to_id` bigint nullable, references `chat_messages(id)` on delete set null.

Only `sender_name`, `message`, `created_at`, and `id` are used by the current chat UI. `message_type`, `media_url`, and `reply_to_id` are schema-only from the UI's perspective.

## community_posts

- `id` uuid primary key, default gen_random_uuid.
- `author_id` uuid not null, references `auth.users(id)` on delete cascade.
- `content` text not null.
- `is_anonymous` boolean not null, default true.
- `created_at` timestamptz not null, default now.
- `media_url` text nullable.
- `media_type` text nullable.

Media columns exist, but the UI has no media upload flow.

## post_likes

- `post_id` uuid, references `community_posts(id)` on delete cascade.
- `user_id` uuid, references `auth.users(id)` on delete cascade.
- `created_at` timestamptz not null, default now.
- Primary key is `(post_id, user_id)`, so one like per student per post.

## post_comments

- `id` uuid primary key, default gen_random_uuid.
- `post_id` uuid not null, references `community_posts(id)` on delete cascade.
- `user_id` uuid not null, references `auth.users(id)` on delete cascade.
- `content` text not null.
- `created_at` timestamptz not null, default now.

The UI displays every comment as "Anonymous", but the row still stores `user_id`.

## ai_conversations

- `id` uuid primary key, default gen_random_uuid.
- `user_id` uuid not null, references `auth.users(id)` on delete cascade.
- `title` text not null, default `New chat`, 1–120 characters.
- `last_interaction_id` text nullable. Legacy column; not read or written by the current function.
- `created_at` timestamptz not null, default now.
- `updated_at` timestamptz not null, default now.

Index: `(user_id, updated_at desc)`.

## ai_messages

- `id` uuid primary key, default gen_random_uuid.
- `conversation_id` uuid not null, references `ai_conversations(id)` on delete cascade.
- `user_id` uuid not null, references `auth.users(id)` on delete cascade.
- `role` text not null, checked to `user` or `assistant`.
- `content` text not null, 1–20,000 characters.
- `created_at` timestamptz not null, default now.

Indexes: `(conversation_id, created_at)` and `(user_id, created_at desc)`.

## reader_positions

Added by `supabase/migrations/20261219000000_add_reader_positions.sql` for syncing reading-mode positions across devices.

- `user_id` uuid not null, references `auth.users(id)` on delete cascade.
- `book_key` text not null (the PDF's public file URL).
- `page` integer not null default 1.
- `scroll_offset` real not null default 0 (0–0.95 fraction of the page).
- `max_page` integer not null default 1 (furthest page read).
- `updated_at` timestamptz not null default now.

Primary key `(user_id, book_key)`. Index `(user_id, updated_at desc)`. RLS lets each user select, insert, update and delete only their own rows (`auth.uid() = user_id`). The Progress section reads the user's rows for its "Continue reading" card.

## mcq_* tables

MCQ Practice tables were added by `supabase/migrations/20261118000000_add_mcq_practice.sql`; shared ready sessions were enabled by `supabase/migrations/20261217050000_share_ready_mcq_sessions.sql`.

- `mcq_sessions`: `id` uuid primary key, `user_id` uuid referencing `auth.users(id)`, `source_pdf_id` bigint referencing `pdfs(id)`, `title` text, `status` checked to `generating`/`ready`/`failed`, `total_questions` int, `created_at`, `updated_at`. Topic and pasted-text sessions use a hidden placeholder PDF titled `__TOPIC_BASED_MCQS__`.
- `mcq_questions`: `id` uuid primary key, `session_id` uuid referencing `mcq_sessions(id)` on delete cascade, `question_text`, `options` jsonb (four `{index, text}` entries, no answer), `subject_topic`, `source_page`, `difficulty`, `order_index`, unique `(session_id, order_index)`.
- `mcq_answer_keys`: `id` uuid primary key, `question_id` uuid unique referencing `mcq_questions(id)` on delete cascade, `correct_option_index` 0–3, `explanation`. Server-only: no RLS policy and no grant for `anon` or `authenticated`.
- `mcq_attempts`: `id` uuid primary key, `session_id` referencing `mcq_sessions(id)`, `user_id` referencing `auth.users(id)`, `score`, `total`, `started_at`, `completed_at`, `time_taken_seconds`.
- `mcq_responses`: `id` uuid primary key, `attempt_id` referencing `mcq_attempts(id)` on delete cascade, `question_id` referencing `mcq_questions(id)`, `selected_option_index` (-1 means unanswered), `is_correct`, `answered_at`, unique `(attempt_id, question_id)`.

The `mcq` Edge Function handles generation, pasted uploads, explanations, deletion, validation and feedback through the service role. The browser only reads sessions/questions, starts an empty attempt, and reads its own attempts and responses.

## Legacy, unused, or schema-only objects

- `notes`: `id`, `title`, `content`, `created_at`. No active UI and no rows. Notes uses `pdfs` instead.
- `community_comments`: older comment table with `post_id`, `parent_id`, `author_id`, `content`, `media_type`, `media_url`, `created_at`. The UI uses `post_comments`.
- `community_reactions`: `post_id`, `user_id`, `kind`, `value`, `created_at`. No UI use.
- `chat_reactions`: `message_id`, `reactor_name`, `emoji`, `created_at`. No UI use.
- `community_feed` view: joins `community_posts` and `profiles` to show a display name/avatar while hiding anonymous authors. The UI uses the `community_get_feed` RPC instead.
- `community_posts.media_url` and `media_type`: displayed if present, but no composer upload path.
- `community-media` bucket: private, authenticated upload/read policies, but no UI flow.

## Database functions

- `current_class_id()`: stable security-definer function returning the caller's `profiles.class_id` for the current `auth.uid()`; used as the `class_id` default and in class-scoped RLS policies.
- `community_get_feed()`: security-definer RPC used by the community page. Requires authentication, returns posts with safe author fields, like state, comments, and delete permission.
- `community_toggle_like(p_post_id uuid)`: security-definer RPC that toggles a like. Exists, but the UI writes `post_likes` directly.
- `cr_get_account_emails()`: security-definer RPC that returns user ids and emails only when the caller is the CR.
- `cr_get_post_authors()`: security-definer RPC that returns anonymous-post authors only when the caller is the CR.
- `create_classhub_profile()`: trigger function on `auth.users` insert; creates a profile with a display name.
- `prevent_self_role_change()`, `protect_profile_role()`, `protect_profile_role_insert()`: trigger functions protecting `profiles.role`.

## Triggers

- `auth.users` after insert: `on_classhub_student_created` calls `create_classhub_profile()`.
- `profiles` before update: `protect_profile_role` calls `prevent_self_role_change()`. This blocks a user from changing their own role.
- `profiles` before update of role: `protect_profile_role_trigger` calls `protect_profile_role()`. Only the CR can change a role.
- `profiles` before insert: `protect_profile_role_insert_trigger` requires new profiles to start as `student`.

## Storage buckets

- `pdfs`: public. Holds notes at `notes/...`, test papers at `test-papers/<category>/<folderId>/...`, and image or PDF case papers at `case-studies/<caseId>/papers/...` (stored with their resolved image or PDF MIME type).
- `photos`: public. Holds case photos at `case-studies/<caseId>/...`.
- `community-media`: private. Authenticated users can upload into a folder named after their user id and read community media. No UI uses it.

## RLS summary

- `profiles`: authenticated read; own insert/update; role protected by triggers.
- `pdfs`: public read; anonymous and authenticated insert; update allowed for re-scan; CR-only delete.
- `test_paper_folders`: public read and insert with category/name checks; no update/delete policy.
- `case_folders`: authenticated class-scoped read, insert, and delete policies; no update policy.
- `case_papers`: authenticated class-scoped read and insert policies; insert also requires the parent folder to be in the caller's class via `current_class_id()`; no update/delete policy.
- `photos`: authenticated class-scoped read, insert, and update policies; no delete policy.
- `storage.objects`: authenticated cleanup delete policies for case-study objects let uploaders remove their own objects under `photos/case-studies/...` and `pdfs/case-studies/...`.
- `notices`: public read; CR-only insert/delete.
- `chat_messages`: public read; anonymous and authenticated insert with length checks; no update/delete policy.
- `chat_reactions`: public read; anonymous and authenticated insert/delete.
- `community_posts`: authenticated read; own insert; author or CR delete.
- `post_likes`: authenticated read/write of own likes.
- `post_comments`: authenticated read; own insert/delete.
- `community_comments` and `community_reactions`: authenticated policies exist but the UI does not use them.
- `ai_conversations` and `ai_messages`: authenticated only; each row owned by `auth.uid()`, with insert checks linking messages to an owned conversation.
- `mcq_sessions`: authenticated read of all `ready` sessions plus the caller's own generating/failed rows. `mcq_questions`: readable when the parent session is ready or owned by the caller. `mcq_attempts` and `mcq_responses`: own rows only; attempts can be started only as an empty own attempt. `mcq_answer_keys`: no browser access.
- `notes`: anonymous read/insert/delete policies exist on the legacy table.

Status: verified against the live project schema. The schema may change over time; this document should be updated with the code.

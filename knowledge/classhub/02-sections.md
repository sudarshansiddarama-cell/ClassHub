---
id: sections
title: ClassHub sections and navigation
status: verified
keywords: sections, pages, navigation, home, topic search, notes, test papers, case studies, notices, community, profile, accounts, class chat, ai assistant, menu, more sheet, bottom nav
---

## Available sections
<!-- keywords: what sections are available, list of sections, pages, navigation, features -->

ClassHub has fourteen sections: Home, Topic Search, Notes, Test Papers, Case Studies, Notices, Assignments, Timetable, Class Community, Student Profile, Accounts, Class Chat, ClassHub AI, and MCQ Practice. The main navigation also includes a More sheet on mobile and a top bar with notices, theme, and account controls.

The page IDs are `home`, `search`, `notes`, `pdfs`, `photos`, `notices`, `assignments`, `timetable`, `community`, `profile`, `accounts`, `chat`, `ai`, and `mcq-practice`. The `pdfs` page is Test Papers; the `photos` page is Case Studies.

## Home

Home is the launcher. It shows a personalised greeting when signed in, a large search button that opens Topic Search, featured actions for Topic Search and AI Assistant, and a numbered action list for Notes, Test Papers, Notices, Class Chat, Community, Case Studies, Accounts, and MCQ Practice.

Home does not show a dashboard of recent content or unread counts beyond the notices bell badge in the top bar.

## Top bar and navigation
<!-- keywords: dark mode, light mode, theme toggle, notices bell, avatar button, bottom navigation -->

The top bar contains the ClassHub brand, a connection status pill, a notices bell with an unread badge, a light/dark theme toggle, and an avatar button. The avatar opens the profile when signed in, or starts Google sign-in when signed out.

On mobile, a bottom navigation bar has Home, Notes, Search, Chat, and More. The More sheet links to Test Papers, Case Studies, Notices, AI Assistant, Community, Accounts, and My Profile.

Navigation is client-side: all pages are sections of the same `index.html`, and `openSection(pageId)` shows one page at a time. The page IDs are `home`, `search`, `notes`, `pdfs`, `photos`, `notices`, `assignments`, `timetable`, `community`, `profile`, `accounts`, `chat`, `ai`, and `mcq-practice`.

Two IDs are easy to confuse:

- The `pdfs` page is the Test Papers section.
- The `photos` page is the Case Studies section.

## Topic Search

Searches the extracted text of every notes PDF and test-paper PDF, lists matches by book and page number, and opens an in-app PDF viewer at the matching page. It is not a search of notices, chat, community posts, or the AI history. Status: verified, with limits around OCR quality and extracted-text size.

## Notes

A subject-wise PDF library. Five subjects are hard-coded, two of them have subcategories. Students can upload PDFs, open them, and re-scan older files to improve searchable text. Status: verified. There is no PDF delete, rename, or move UI.

## Test Papers

A folder-based library with two collections: PYQs and Current Year. Students create folders and upload PDFs into them. Status: verified. There is no rename, delete, or reorder UI.

## Case Studies

A folder-based case library. The landing view shows top-level case folders plus a "+ New folder" option. Opening a folder shows its cases and a "+ New case" option; New case collects title, description, multiple photos, and multiple image-or-PDF case papers in one unified upload, creates the case inside that folder, and opens it. Case view shows the description, photo cards with readable descriptions and an in-app photo viewer, and case-paper cards (image thumbnails or PDF first-page previews) that open in-app (image viewer or PDF viewer). More than 4 selected photos or 4 selected papers is rejected only after exceeding the limit. There is no "Unfiled photos" pseudo-folder and no upload panels inside the folder/case view. Status: verified but partial: there is no rename or delete UI for folders, cases, photos, or case papers.

## Notices

A list of class announcements, newest first. The CR can publish and delete notices; everyone can read them. New notices arrive through Supabase Realtime while the page is open, with an in-app toast, a sound, and an optional browser notification. Status: verified. There is no notice editing, scheduling, rich text, or attachment support in the UI.

## Timetable

A weekly class schedule grouped by day. A **Today** summary card at the top shows the current class if one is running and the next upcoming class today when present, otherwise "No classes today." The CR sees an add-slot form (Day, Start, End, Subject, optional Room) and Delete buttons on every slot; the form allows unlimited slots, defaults Day to today, and keeps Day selected after each add so multiple current/upcoming classes can be added quickly. Home's Today card uses the same logic and lists both Current and Upcoming class lines when both exist. Status: verified.

## Class Community

A signed-in feed where students publish text posts, optionally anonymously, like posts, and add anonymous comments. The CR can see anonymous authors and delete any post. Status: verified for posts, likes, and comments. Media columns exist but no community media upload UI is implemented.

## Student Profile

Lets a signed-in student edit display name, bio, and status. The avatar comes from the Google account; there is no avatar upload. Status: verified.

## Accounts

A signed-in directory of class profiles with search by name, status, and bio. The CR also sees account emails. Status: verified. There is no individual profile detail page and no follow/message action.

## Class Chat

One shared chat room for signed-in students. It shows the latest 100 messages and receives new messages in realtime. Status: verified. It has no direct messages, threads, attachments, editing, or reaction UI, even though a reaction table exists.

## ClassHub AI

A private study assistant with saved conversations. Each student has their own conversation history. Replies stream into the page, can be stopped, and are saved. Status: verified. It is study help; it is not connected to class PDFs, notes, marks, or student records.

## MCQ Practice

Ready MCQ sessions are shared with every signed-in student. The start view has a New practice area (10/20/30 question count and a topic field to generate a quiz), a searchable PDF chapters list where each PDF either offers Practice/Start practice when a ready session exists or Generate MCQs, and a Previous practice list of all ready sessions. Each student's attempts, answers and scores stay private to their own account, and answer keys remain server-side. The + button on the breadcrumb opens the Upload MCQs notepad for pasting Q/A blocks under a topic. Practice shows one question at a time with Check Answer, explanations, Prev/Next, Finish, and result/review screens. Status: verified.

## Authentication banner

A sign-in panel explains that Google sign-in is needed to join the class space. It displays the signed-in student's name and email, a sign-out button, and a dismiss control. Students can hide the banner; the avatar button remains available.

## Status labels used in this knowledge base

- `verified`: implemented in the source and used by the UI.
- `partial`: implemented but with important limits or missing related actions.
- `schema-only`: a table, column, or policy exists, but no active UI feature uses it.
- `planned`: described as future work but not implemented.
- `unknown`: not verified from the repository or live project.

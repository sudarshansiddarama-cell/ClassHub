-- Share ready MCQ practice sessions with every signed-in student.
--
-- * mcq_sessions: any authenticated student can read ready sessions; owners
--   can still read their own generating/failed rows.
-- * mcq_questions: readable whenever the parent session is readable.
-- * mcq_answer_keys stays server-only (no grants, no policies).
-- * mcq_attempts and mcq_responses stay scoped to the student's own attempts.

drop policy if exists "Students read their own mcq sessions" on public.mcq_sessions;
drop policy if exists "Students read ready mcq sessions" on public.mcq_sessions;
create policy "Students read ready mcq sessions"
  on public.mcq_sessions for select to authenticated
  using (
    status = 'ready'
    or user_id = (select auth.uid())
  );

drop policy if exists "Students read questions for their own sessions" on public.mcq_questions;
drop policy if exists "Students read questions for shared ready sessions" on public.mcq_questions;
create policy "Students read questions for shared ready sessions"
  on public.mcq_questions for select to authenticated
  using (
    exists (
      select 1 from public.mcq_sessions s
      where s.id = mcq_questions.session_id
        and (
          s.status = 'ready'
          or s.user_id = (select auth.uid())
        )
    )
  );

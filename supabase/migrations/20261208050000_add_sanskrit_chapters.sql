-- ClassHub Sanskrit syllabus (chapters only)
--
-- Sanskrit has no sub-topic breakdown in the NCISM list, so each chapter is
-- stored as a directly markable row under its paper section. The UI groups
-- chapter-less rows by chapter_section when a section is present.
-- Re-running deletes and re-inserts the Sanskrit rows.

delete from public.syllabus_topics where subject = 'Sanskrit';

insert into public.syllabus_topics
  (subject, chapter_section, chapter, chapter_position, topic, position)
values
  ('Sanskrit', 'Paper I', null, 0, '1. Introduction to Sanskrit Alphabets', 1),
  ('Sanskrit', 'Paper I', null, 0, '2. Sangya prakarana', 2),
  ('Sanskrit', 'Paper I', null, 0, '3. Upasargas', 3),
  ('Sanskrit', 'Paper I', null, 0, '4. Avyayas', 4),
  ('Sanskrit', 'Paper I', null, 0, '5. Karaka Prakarana', 5),
  ('Sanskrit', 'Paper I', null, 0, '6. Sandhi', 6),
  ('Sanskrit', 'Paper I', null, 0, '7. Samasa', 7),
  ('Sanskrit', 'Paper I', null, 0, '8. Shabda Roopani', 8),
  ('Sanskrit', 'Paper I', null, 0, '9. Dhatu Roopani', 9),
  ('Sanskrit', 'Paper I', null, 0, '10. Pratyayas', 10),
  ('Sanskrit', 'Paper I', null, 0, '11. Visheshana Visheshya', 11),
  ('Sanskrit', 'Paper II · Part A', null, 0, '1. Nirukta and Paryaya Padani', 12),
  ('Sanskrit', 'Paper II · Part A', null, 0, '2. Paribhasha Padani', 13),
  ('Sanskrit', 'Paper II · Part A', null, 0, '3. Anvaya Lekhanam', 14),
  ('Sanskrit', 'Paper II · Part A', null, 0, '4. Panchatantra - Aparikshitakarakam', 15),
  ('Sanskrit', 'Paper II · Part B', null, 0, '1. Derivation, definition, necessity, and study methods of Itihasa', 16),
  ('Sanskrit', 'Paper II · Part B', null, 0, '2. Origin and lineage of Ayurveda and its references', 17),
  ('Sanskrit', 'Paper II · Part B', null, 0, '3. Structure, Specialities, Time period of Ayurveda Samhitas and their commentaries', 18),
  ('Sanskrit', 'Paper II · Part B', null, 0, '4. Structure, Contributions and importance of Laghutrayee and Commentaries', 19),
  ('Sanskrit', 'Paper II · Part B', null, 0, '5. Origin and period of different systems of medicine in the world', 20),
  ('Sanskrit', 'Paper II · Part B', null, 0, '6. Introduction to Vrukshayurveda, Hastyayurveda and Ashwayurveda', 21),
  ('Sanskrit', 'Paper II · Part B', null, 0, '7. Status of Ayurveda during the period of Ashoka, Mughal and British rule', 22),
  ('Sanskrit', 'Paper II · Part B', null, 0, '8. Contribution of Scholars of modern era', 23),
  ('Sanskrit', 'Paper II · Part B', null, 0, '9. Globalization of Ayurveda', 24),
  ('Sanskrit', 'Paper II · Part B', null, 0, '10. Developmental activities in Ayurveda in the post-independence period', 25);

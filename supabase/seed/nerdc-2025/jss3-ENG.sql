-- JSS3 English Studies (draft)
insert into public.curriculum_week (subject_id, term, week, kind)
select (select id from public.subject where curriculum_id = 'NERDC-2025' and class_level = 'JSS3' and code = 'ENG'), v.term, v.week, v.kind from (values
(1,1,'lesson'),
(1,2,'lesson'),
(1,3,'lesson'),
(1,4,'lesson'),
(1,5,'lesson'),
(1,6,'midterm_break'),
(1,7,'lesson'),
(1,8,'lesson'),
(1,9,'lesson'),
(1,10,'lesson'),
(1,11,'lesson'),
(1,12,'revision'),
(1,13,'exam'),
(2,1,'lesson'),
(2,2,'lesson'),
(2,3,'lesson'),
(2,4,'lesson'),
(2,5,'lesson'),
(2,6,'midterm_break'),
(2,7,'lesson'),
(2,8,'lesson'),
(2,9,'lesson'),
(2,10,'lesson'),
(2,11,'lesson'),
(2,12,'revision'),
(2,13,'exam'),
(3,1,'lesson'),
(3,2,'lesson'),
(3,3,'lesson'),
(3,4,'lesson'),
(3,5,'lesson'),
(3,6,'midterm_break'),
(3,7,'lesson'),
(3,8,'lesson'),
(3,9,'lesson'),
(3,10,'lesson'),
(3,11,'lesson'),
(3,12,'revision'),
(3,13,'exam')
) as v(term, week, kind)
on conflict (subject_id, term, week) do update set kind = excluded.kind;
insert into public.topic (subject_id, term, week, ord, title, subtopics, status)
select (select id from public.subject where curriculum_id = 'NERDC-2025' and class_level = 'JSS3' and code = 'ENG'), v.term, v.week, v.ord, v.title, v.subtopics, v.status from (values
(1,1,1,'Speech work and review of JSS2 grammar',array['Revision of vowels and consonants','Revision of parts of speech and tenses']::text[],'draft'),
(1,1,2,'Main ideas, narrative essay and prose',array['Finding main and supporting ideas','Planning and writing a narrative essay','Elements of prose: plot, setting and character']::text[],'draft'),
(1,2,1,'Speech work and the order of adjectives',array['Long and short vowel contrasts (ship/sheep, full/fool)','Order of adjectives before a noun','Adjectives of colour, size and origin']::text[],'draft'),
(1,2,2,'Words in context, informal letter and poetry',array['Working out word meanings from context','Informal letter to a friend: format and tone','What a poem is: stanza and rhyme scheme']::text[],'draft'),
(1,3,1,'Speech work and comparison of adjectives and adverbs',array['The weak vowel in unstressed syllables (as in ''about'')','Comparative and superlative forms','Irregular comparison (good, better, best)']::text[],'draft'),
(1,3,2,'Summary skills, formal letter and prose',array['Picking key points from a passage','Formal letter of application','Prose: characterisation']::text[],'draft'),
(1,4,1,'Speech work and phrases',array['Diphthongs (as in ''day'', ''go'', ''my'')','Noun phrases','Verb, adjectival and adverbial phrases']::text[],'draft'),
(1,4,2,'Inference, expository essay and drama',array['Reading between the lines','Expository essay explaining a process','Types of drama: tragedy and comedy']::text[],'draft'),
(1,5,1,'Speech work and clauses I',array['The ''th'' sounds (think, this)','Main and subordinate clauses','Noun clauses']::text[],'draft'),
(1,5,2,'Note-taking, speech writing and poetry',array['Making notes from a passage','Writing a speech for a school occasion','Imagery, simile and metaphor in poems']::text[],'draft'),
(1,7,1,'Speech work and clauses II',array['The ''sh'' and ''ch'' sounds (ship, chip)','Adjectival clauses with who, which and that','Adverbial clauses of time, reason and condition']::text[],'draft'),
(1,7,2,'Reading for detail, article writing and drama',array['Answering detail questions','Article for a school magazine','Plot, conflict and dialogue in drama']::text[],'draft'),
(1,8,1,'Speech work and sentence types',array['Word stress in two-syllable words','Simple, compound and complex sentences','Joining sentences with conjunctions and relative pronouns']::text[],'draft'),
(1,8,2,'Comprehension, argumentative essay and prose',array['Comprehension passage practice','Argumentative essay for or against a motion','Themes in prose']::text[],'draft'),
(1,9,1,'Speech work and concord',array['Word stress in longer words','Subject-verb agreement','Concord with collective nouns, either and neither']::text[],'draft'),
(1,9,2,'Tone, report writing and poetry',array['The writer''s tone and mood','Report of a school event','Personification, hyperbole and alliteration']::text[],'draft'),
(1,10,1,'Speech work and modal verbs',array['Sentence stress','Can, could, may, might, must and should','Modals for permission, possibility and obligation']::text[],'draft'),
(1,10,2,'Summary practice, debate and set prose text',array['Summarising in a given number of sentences','Writing for a debate','Setting and plot of the recommended prose text']::text[],'draft'),
(1,11,1,'Consolidation: speech work and grammar',array['Revision of sounds and stress','Revision of phrases, clauses and concord']::text[],'draft'),
(1,11,2,'Consolidation: reading, writing and literature',array['BECE-style comprehension and summary','Timed essay practice','Review of literary terms']::text[],'draft'),
(2,1,1,'Speech work and conditional sentences',array['Falling intonation in statements and commands','Open conditions (if + present)','Unlikely and impossible conditions']::text[],'draft'),
(2,1,2,'Main ideas, descriptive essay and prose',array['Topic sentences','Descriptive essay about a person or place','Point of view in prose (first and third person)']::text[],'draft'),
(2,2,1,'Speech work and phrasal verbs',array['Rising intonation in yes/no questions','Common phrasal verbs (look after, give up, put off)','Using phrasal verbs in sentences']::text[],'draft'),
(2,2,2,'Vocabulary of fields, letter of complaint and drama',array['Words used in medicine, law and banking','Formal letter of complaint','Characterisation and stage directions']::text[],'draft'),
(2,3,1,'Speech work and idioms',array['Emphatic stress','Common English idioms and their meanings','Using idioms correctly']::text[],'draft'),
(2,3,2,'Inference, narrative essay and poetry',array['Drawing conclusions from a passage','Narrative essay about a memorable experience','Types of poetry: lyric, narrative, ballad and elegy']::text[],'draft'),
(2,4,1,'Speech work and gerunds and participles',array['Consonant clusters at the end of words (asked, texts)','Gerunds used as nouns','Present and past participles used as adjectives']::text[],'draft'),
(2,4,2,'Note-making, minutes of a meeting and prose',array['Note-making with headings','Writing minutes of a club meeting','Setting and plot in the recommended novel']::text[],'draft'),
(2,5,1,'Speech work and pronouns II',array['Silent letters (knife, debt)','Reflexive and emphatic pronouns','Relative and demonstrative pronouns']::text[],'draft'),
(2,5,2,'Comprehension, occasion speech and drama',array['Comprehension passage practice','Welcome address or farewell speech','Themes of the recommended play']::text[],'draft'),
(2,7,1,'Speech work and the infinitive',array['Homophones (pair, pear)','The infinitive with and without ''to''','Verbs followed by an infinitive or a gerund']::text[],'draft'),
(2,7,2,'Writer''s purpose, expository essay and poetry',array['Identifying the writer''s purpose','Expository essay on a social issue','Tone, mood and theme in poems']::text[],'draft'),
(2,8,1,'Speech work and question forms',array['Intonation in wh- questions','Wh- and yes/no questions','Indirect questions']::text[],'draft'),
(2,8,2,'Summary writing, letter of advice and oral literature',array['One-paragraph summary','Informal letter giving advice','Proverbs, riddles and folk songs']::text[],'draft'),
(2,9,1,'Speech work and articles and determiners',array['Stress shift (PHOtograph, phoTOgraphy)','Definite and indefinite articles','Quantifiers: much, many, few and little']::text[],'draft'),
(2,9,2,'Tables and charts, incident report and drama',array['Reading tables, charts and notices','Report of an accident or incident','Character study in the recommended play']::text[],'draft'),
(2,10,1,'Speech work and auxiliary verbs',array['Rhyming words','Primary auxiliaries be, have and do','Auxiliaries in negatives and questions']::text[],'draft'),
(2,10,2,'Comprehension, argumentative essay and literary devices',array['Comprehension passage practice','Argumentative essay on a debate topic','Irony, satire, flashback and suspense']::text[],'draft'),
(2,11,1,'Consolidation: speech work and grammar',array['Revision of intonation and stress','Revision of conditionals, phrasal verbs and idioms']::text[],'draft'),
(2,11,2,'Consolidation: reading, writing and literature',array['BECE-style comprehension and summary','Timed letter and essay practice','Review of set texts']::text[],'draft'),
(3,1,1,'Speech work and sentence patterns',array['Revision of vowel sounds','Basic sentence patterns (subject, verb, object, complement)','Identifying parts of a sentence']::text[],'draft'),
(3,1,2,'Main ideas review, letter writing review and prose',array['Main and supporting ideas practice','Formal and informal letters compared','Revision of prose elements']::text[],'draft'),
(3,2,1,'Speech work and common errors in English',array['Revision of consonant sounds','Common errors (borrow/lend, advice/advise)','Nigerian expressions and standard English']::text[],'draft'),
(3,2,2,'Vocabulary building, speech writing review and poetry',array['Words nearest and opposite in meaning','Speech and address writing practice','Revision of poetic devices']::text[],'draft'),
(3,3,1,'Speech work and lexis and structure practice',array['Revision of stress and intonation','BECE lexis and structure questions','Choosing the right word in context']::text[],'draft'),
(3,3,2,'Comprehension and summary practice and drama',array['Timed comprehension practice','Summary practice','Revision of drama terms']::text[],'draft'),
(3,4,1,'Speech work and tense review',array['Rhymes and sound discrimination','Revision of tenses','Sequence of tenses']::text[],'draft'),
(3,4,2,'Narrative and descriptive essays and prose review',array['Planning in five minutes','Writing a narrative or descriptive essay','Prose set text review']::text[],'draft'),
(3,5,1,'Speech work and register',array['Revision of diphthongs','Register of sports, banking and agriculture','Formal and informal language']::text[],'draft'),
(3,5,2,'Argumentative and expository essays and poetry review',array['Paragraphing and linking words','Writing an argumentative or expository essay','Poetry review']::text[],'draft'),
(3,7,1,'Speech work and clause and phrase review',array['Revision of consonant clusters','Identifying phrases and clauses','Functions of clauses']::text[],'draft'),
(3,7,2,'Articles, reports and oral literature review',array['Article writing practice','Report writing practice','Oral literature review']::text[],'draft'),
(3,8,1,'Speech work and figures of speech in everyday language',array['Emphatic stress practice','Common figures of speech in daily speech','Explaining figures of speech']::text[],'draft'),
(3,8,2,'Reports and set texts review',array['Writing a report from notes','Set prose and drama texts review','Answering literature questions']::text[],'draft'),
(3,9,1,'Oral English practice for the BECE',array['Sound discrimination questions','Stress and intonation questions']::text[],'draft'),
(3,9,2,'Timed reading, writing and literature practice',array['Timed comprehension','Timed composition','Literature objective questions']::text[],'draft'),
(3,10,1,'BECE practice: grammar and vocabulary',array['Mixed grammar questions','Mixed vocabulary questions']::text[],'draft'),
(3,10,2,'BECE practice: composition and literature',array['Full composition practice','Literature practice questions','Marking and feedback']::text[],'draft'),
(3,11,1,'Consolidation: speech work and grammar',array['Review of all speech work','Review of all grammar']::text[],'draft'),
(3,11,2,'Consolidation: reading, writing and literature',array['Review of reading and summary skills','Review of writing and literature']::text[],'draft')
) as v(term, week, ord, title, subtopics, status)
on conflict (subject_id, term, week, ord) do update set title = excluded.title, subtopics = excluded.subtopics;
do $topics$
declare r record;
begin
  for r in select t.id, t.term, t.week, t.ord, t.title from public.topic t
   where t.subject_id = (select id from public.subject where curriculum_id = 'NERDC-2025' and class_level = 'JSS3' and code = 'ENG')
     and (t.term, t.week, t.ord) not in (values (1,1,1),(1,1,2),(1,2,1),(1,2,2),(1,3,1),(1,3,2),(1,4,1),(1,4,2),(1,5,1),(1,5,2),(1,7,1),(1,7,2),(1,8,1),(1,8,2),(1,9,1),(1,9,2),(1,10,1),(1,10,2),(1,11,1),(1,11,2),(2,1,1),(2,1,2),(2,2,1),(2,2,2),(2,3,1),(2,3,2),(2,4,1),(2,4,2),(2,5,1),(2,5,2),(2,7,1),(2,7,2),(2,8,1),(2,8,2),(2,9,1),(2,9,2),(2,10,1),(2,10,2),(2,11,1),(2,11,2),(3,1,1),(3,1,2),(3,2,1),(3,2,2),(3,3,1),(3,3,2),(3,4,1),(3,4,2),(3,5,1),(3,5,2),(3,7,1),(3,7,2),(3,8,1),(3,8,2),(3,9,1),(3,9,2),(3,10,1),(3,10,2),(3,11,1),(3,11,2))
  loop
    if exists (select 1 from public.lesson where topic_id = r.id) or exists (select 1 from public.question where topic_id = r.id) then
      raise notice 'topic seed: kept % % term % week % topic % (%): no longer in the topic list but it has lessons or questions', 'JSS3', 'ENG', r.term, r.week, r.ord, r.title;
    else
      begin
        delete from public.topic where id = r.id;
      exception when foreign_key_violation then
        raise notice 'topic seed: kept % % term % week % topic % (%): no longer in the topic list but other rows refer to it', 'JSS3', 'ENG', r.term, r.week, r.ord, r.title;
      end;
    end if;
  end loop;
end
$topics$;

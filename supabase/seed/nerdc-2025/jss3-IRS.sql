-- JSS3 Islamic Studies (draft)
insert into public.curriculum_week (subject_id, term, week, kind)
select (select id from public.subject where curriculum_id = 'NERDC-2025' and class_level = 'JSS3' and code = 'IRS'), v.term, v.week, v.kind from (values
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
select (select id from public.subject where curriculum_id = 'NERDC-2025' and class_level = 'JSS3' and code = 'IRS'), v.term, v.week, v.ord, v.title, v.subtopics, v.status from (values
(1,1,1,'Suratul-Mulk (Q. 67:1-5)',array['Reading and memorisation','Meaning of the verses','Lessons on Allah''s power and creation']::text[],'draft'),
(1,2,1,'Hadith 11 of An-Nawawi''s collection',array['Text and translation','Leaving what is doubtful','Lessons for daily life']::text[],'draft'),
(1,3,1,'Zakat: meaning and importance',array['Meaning of Zakat','Zakat as a pillar of Islam','Benefits of Zakat to the giver and society']::text[],'draft'),
(1,4,1,'Zakat: payers, items and recipients',array['Conditions for paying Zakat and the Nisab','Items on which Zakat is due','The eight groups of recipients (Q. 9:60)','Zakat and Sadaqah compared']::text[],'draft'),
(1,5,1,'Suratul-Mulk (Q. 67:6-10)',array['Reading and memorisation','Meaning of the verses','Lessons on accountability']::text[],'draft'),
(1,7,1,'Hadith 12 of An-Nawawi''s collection',array['Text and translation','Leaving what does not concern you','Lessons for daily life']::text[],'draft'),
(1,8,1,'Abu Bakr As-Siddiq, the first Caliph',array['Early life and acceptance of Islam','His caliphate and achievements','Lessons from his life']::text[],'draft'),
(1,9,1,'Hadith 13 of An-Nawawi''s collection',array['Text and translation','Loving for others what you love for yourself','Lessons for daily life']::text[],'draft'),
(1,10,1,'Umar ibn al-Khattab, the second Caliph',array['Early life and acceptance of Islam','His caliphate and achievements','Lessons from his life']::text[],'draft'),
(1,11,1,'Hadith 14 of An-Nawawi''s collection',array['Text and translation','The sanctity of human life','Lessons for daily life']::text[],'draft'),
(2,1,1,'Suratul-Mulk (Q. 67:11-15)',array['Reading and memorisation','Meaning of the verses','Lessons learnt']::text[],'draft'),
(2,2,1,'Hadith 15 and 16 of An-Nawawi''s collection',array['Hadith 15: good speech and kindness to neighbours and guests','Hadith 16: controlling anger','Lessons for daily life']::text[],'draft'),
(2,3,1,'Hajj: meaning and conditions',array['Hajj as a pillar of Islam','Conditions for performing Hajj','Types of Hajj']::text[],'draft'),
(2,4,1,'Hajj: the rites',array['Ihram and Tawaf','Sa''i, Arafat and Muzdalifah','Stoning, sacrifice and Eid al-Adha']::text[],'draft'),
(2,5,1,'Uthman ibn Affan, the third Caliph',array['Early life and acceptance of Islam','His caliphate and the compilation of the Qur''an','Lessons from his life']::text[],'draft'),
(2,7,1,'Suratul-Mulk (Q. 67:16-20)',array['Reading and memorisation','Meaning of the verses','Lessons learnt']::text[],'draft'),
(2,8,1,'Ali ibn Abi Talib, the fourth Caliph',array['Early life and acceptance of Islam','His caliphate and achievements','Lessons from his life']::text[],'draft'),
(2,9,1,'Hadith 17 of An-Nawawi''s collection',array['Text and translation','Doing everything well (Ihsan)','Kindness to animals']::text[],'draft'),
(2,10,1,'Umrah',array['Meaning of Umrah','Rites of Umrah','Differences between Hajj and Umrah']::text[],'draft'),
(2,11,1,'Hadith 18 of An-Nawawi''s collection',array['Text and translation','Following a bad deed with a good one','Good character towards people']::text[],'draft'),
(3,1,1,'Suratul-Mulk (Q. 67:21-25)',array['Reading and memorisation','Meaning of the verses','Lessons learnt']::text[],'draft'),
(3,2,1,'The spread of Islam in Nigeria',array['Islam in Kanem-Borno','Islam in Hausaland','Islam in Yorubaland and other parts of Nigeria']::text[],'draft'),
(3,3,1,'Shaykh Uthman dan Fodio: life and teaching',array['Birth, family and education','His preaching and teaching','His writings']::text[],'draft'),
(3,4,1,'Shaykh Uthman dan Fodio and the Sokoto Caliphate',array['The reform movement of 1804','Founding and organisation of the Sokoto Caliphate','His contribution to learning in Nigeria']::text[],'draft'),
(3,5,1,'Hadith 19 of An-Nawawi''s collection',array['Text and translation','Being mindful of Allah','Trust in Allah']::text[],'draft'),
(3,7,1,'Suratul-Mulk (Q. 67:26-30)',array['Reading and memorisation','Meaning of the verses','Lessons from the whole surah']::text[],'draft'),
(3,8,1,'Hadith 20 of An-Nawawi''s collection',array['Text and translation','Modesty (Al-Haya'')','Lessons for daily life']::text[],'draft'),
(3,9,1,'Hadith 21 of An-Nawawi''s collection',array['Text and translation','Faith and steadfastness (Istiqamah)','Lessons for daily life']::text[],'draft'),
(3,10,1,'Honesty and trustworthiness in Islam',array['Honesty (As-Sidq)','Trustworthiness (Al-Amanah)','Examples from the life of the Prophet (SAW)']::text[],'draft'),
(3,11,1,'BECE revision: Islamic studies',array['Key topics from JSS1 to JSS3','Past question practice','Qur''an and Hadith recitation review']::text[],'draft')
) as v(term, week, ord, title, subtopics, status)
on conflict (subject_id, term, week, ord) do update set title = excluded.title, subtopics = excluded.subtopics;
do $topics$
declare r record;
begin
  for r in select t.id, t.term, t.week, t.ord, t.title from public.topic t
   where t.subject_id = (select id from public.subject where curriculum_id = 'NERDC-2025' and class_level = 'JSS3' and code = 'IRS')
     and (t.term, t.week, t.ord) not in (values (1,1,1),(1,2,1),(1,3,1),(1,4,1),(1,5,1),(1,7,1),(1,8,1),(1,9,1),(1,10,1),(1,11,1),(2,1,1),(2,2,1),(2,3,1),(2,4,1),(2,5,1),(2,7,1),(2,8,1),(2,9,1),(2,10,1),(2,11,1),(3,1,1),(3,2,1),(3,3,1),(3,4,1),(3,5,1),(3,7,1),(3,8,1),(3,9,1),(3,10,1),(3,11,1))
  loop
    if exists (select 1 from public.lesson where topic_id = r.id) or exists (select 1 from public.question where topic_id = r.id) then
      raise notice 'topic seed: kept % % term % week % topic % (%): no longer in the topic list but it has lessons or questions', 'JSS3', 'IRS', r.term, r.week, r.ord, r.title;
    else
      begin
        delete from public.topic where id = r.id;
      exception when foreign_key_violation then
        raise notice 'topic seed: kept % % term % week % topic % (%): no longer in the topic list but other rows refer to it', 'JSS3', 'IRS', r.term, r.week, r.ord, r.title;
      end;
    end if;
  end loop;
end
$topics$;

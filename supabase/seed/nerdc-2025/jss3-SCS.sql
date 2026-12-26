-- JSS3 Social and Citizenship Studies (draft)
insert into public.curriculum_week (subject_id, term, week, kind)
select (select id from public.subject where curriculum_id = 'NERDC-2025' and class_level = 'JSS3' and code = 'SCS'), v.term, v.week, v.kind from (values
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
select (select id from public.subject where curriculum_id = 'NERDC-2025' and class_level = 'JSS3' and code = 'SCS'), v.term, v.week, v.ord, v.title, v.subtopics, v.status from (values
(1,1,1,'Values and value systems',array['Meaning and types of values','Nigerian core values','How values shape behaviour']::text[],'draft'),
(1,2,1,'Decision making',array['Steps in making decisions','Peer pressure and decisions','Consequences of decisions']::text[],'draft'),
(1,3,1,'Goal setting and life planning',array['Setting SMART goals','Choosing subjects and careers after JSS3','Planning for senior school']::text[],'draft'),
(1,4,1,'Illiteracy',array['Causes of illiteracy','Consequences for the individual and society','Solutions and adult literacy programmes']::text[],'draft'),
(1,5,1,'Drug abuse and society',array['Effects of drug abuse on the community','Laws and agencies such as NDLEA','Rehabilitation and support']::text[],'draft'),
(1,7,1,'Law and order',array['Meaning and sources of law','Types of law','Why we obey laws']::text[],'draft'),
(1,8,1,'Separation of powers',array['Legislature, executive and judiciary','Checks and balances','Examples from Nigeria']::text[],'draft'),
(1,9,1,'The legislature at work',array['Functions of the National Assembly','How a bill becomes law','State Houses of Assembly']::text[],'draft'),
(1,10,1,'Political parties',array['Meaning and functions of political parties','Features of a political party','Party systems']::text[],'draft'),
(1,11,1,'Pressure groups and public opinion',array['Types of pressure groups','Methods pressure groups use','How public opinion is formed']::text[],'draft'),
(2,1,1,'Good governance',array['Features of good governance','Transparency and accountability','Citizen participation']::text[],'draft'),
(2,2,1,'Elections and voting',array['Types of elections','Voting procedure','Free and fair elections']::text[],'draft'),
(2,3,1,'The National Population Commission and the census',array['Functions of the NPC','Importance of a census','Problems of census taking']::text[],'draft'),
(2,4,1,'The national economy',array['Sectors of the economy','Agriculture, industry and services','How citizens contribute']::text[],'draft'),
(2,5,1,'Entrepreneurship and self-reliance',array['Meaning of entrepreneurship','Starting a small business','Government support schemes']::text[],'draft'),
(2,7,1,'Water supply and management',array['Sources of water','Safe water and sanitation','Conserving water']::text[],'draft'),
(2,8,1,'Transport and communication in national development',array['Modes of transport and communication','Role in national development','Problems and solutions']::text[],'draft'),
(2,9,1,'Responsible citizenship in the digital age',array['Rights and responsibilities online','Misinformation and fact-checking','Respectful online communication']::text[],'draft'),
(2,10,1,'Cultism and youth violence',array['Meaning of cultism','Dangers of cultism','Prevention and safe choices']::text[],'draft'),
(2,11,1,'Gender equality',array['Gender roles in society','Gender discrimination','Promoting equality']::text[],'draft'),
(3,1,1,'The African Charter on Human and Peoples'' Rights',array['Origin of the African Charter','Rights and duties in the Charter','The African Commission and Court']::text[],'draft'),
(3,2,1,'The Universal Declaration of Human Rights',array['History of the UDHR','Key rights in the Declaration','The UDHR and the Nigerian Constitution']::text[],'draft'),
(3,3,1,'Regional cooperation: the AU and ECOWAS',array['Aims of the AU and ECOWAS','Main organs','Benefits to Nigerians']::text[],'draft'),
(3,4,1,'Sustainable Development Goals I',array['What the SDGs are','Goals on people and well-being','Nigeria''s progress']::text[],'draft'),
(3,5,1,'Sustainable Development Goals II',array['Goals on planet, prosperity and peace','Role of young people','A school SDG project']::text[],'draft'),
(3,7,1,'Health and social welfare',array['Primary health care','Health insurance','Social welfare programmes']::text[],'draft'),
(3,8,1,'Leadership and followership',array['Qualities of a good leader','Responsibilities of followers','Leadership in school']::text[],'draft'),
(3,9,1,'Community development projects',array['Identifying community needs','Self-help projects','Planning a class project']::text[],'draft'),
(3,10,1,'BECE revision I: values, governance and citizenship',array['Values and citizenship','Government and elections','Past question practice']::text[],'draft'),
(3,11,1,'BECE revision II: economy and global issues',array['Economy and social issues','Human rights and international cooperation','Past question practice']::text[],'draft')
) as v(term, week, ord, title, subtopics, status)
on conflict (subject_id, term, week, ord) do update set title = excluded.title, subtopics = excluded.subtopics;
do $topics$
declare r record;
begin
  for r in select t.id, t.term, t.week, t.ord, t.title from public.topic t
   where t.subject_id = (select id from public.subject where curriculum_id = 'NERDC-2025' and class_level = 'JSS3' and code = 'SCS')
     and (t.term, t.week, t.ord) not in (values (1,1,1),(1,2,1),(1,3,1),(1,4,1),(1,5,1),(1,7,1),(1,8,1),(1,9,1),(1,10,1),(1,11,1),(2,1,1),(2,2,1),(2,3,1),(2,4,1),(2,5,1),(2,7,1),(2,8,1),(2,9,1),(2,10,1),(2,11,1),(3,1,1),(3,2,1),(3,3,1),(3,4,1),(3,5,1),(3,7,1),(3,8,1),(3,9,1),(3,10,1),(3,11,1))
  loop
    if exists (select 1 from public.lesson where topic_id = r.id) or exists (select 1 from public.question where topic_id = r.id) then
      raise notice 'topic seed: kept % % term % week % topic % (%): no longer in the topic list but it has lessons or questions', 'JSS3', 'SCS', r.term, r.week, r.ord, r.title;
    else
      begin
        delete from public.topic where id = r.id;
      exception when foreign_key_violation then
        raise notice 'topic seed: kept % % term % week % topic % (%): no longer in the topic list but other rows refer to it', 'JSS3', 'SCS', r.term, r.week, r.ord, r.title;
      end;
    end if;
  end loop;
end
$topics$;

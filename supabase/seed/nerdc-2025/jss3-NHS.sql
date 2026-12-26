-- JSS3 Nigerian History (draft)
insert into public.curriculum_week (subject_id, term, week, kind)
select (select id from public.subject where curriculum_id = 'NERDC-2025' and class_level = 'JSS3' and code = 'NHS'), v.term, v.week, v.kind from (values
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
select (select id from public.subject where curriculum_id = 'NERDC-2025' and class_level = 'JSS3' and code = 'NHS'), v.term, v.week, v.ord, v.title, v.subtopics, v.status from (values
(1,1,1,'Historical skills: working with evidence',array['Primary and secondary sources revisited','Oral tradition, archives and museums','Asking good historical questions']::text[],'draft'),
(1,2,1,'Constitutional development I: colonial constitutions',array['Clifford Constitution 1922','Richards Constitution 1946','Macpherson Constitution 1951']::text[],'draft'),
(1,3,1,'Constitutional development II: towards the republic',array['Lyttelton Constitution 1954','Independence Constitution 1960','Republican Constitution 1963']::text[],'draft'),
(1,4,1,'Constitutional development III: 1979 to the present',array['1979 Constitution and the presidential system','1989 Constitution','1999 Constitution and its amendments']::text[],'draft'),
(1,5,1,'Evolution of Nigerian federalism',array['Why Nigeria chose federalism','From regions to 36 states','Debates on restructuring and devolution']::text[],'draft'),
(1,7,1,'History of elections in Nigeria',array['Elections before independence','Elections from 1959 to 1983','Elections since 1999']::text[],'draft'),
(1,8,1,'Electoral bodies in Nigerian history',array['ECN, FEDECO, NEC, NECON and INEC','Reforms in election management','Technology in elections']::text[],'draft'),
(1,9,1,'Political parties in Nigerian history',array['Parties of the First Republic','Parties of the Second Republic','Parties since 1999']::text[],'draft'),
(1,10,1,'Leadership in Nigerian history',array['Pre-colonial rulers','Nationalist leaders','Qualities of good leadership']::text[],'draft'),
(1,11,1,'Heads of government since independence',array['Prime minister and presidents','Military heads of state','Lessons from changes of government']::text[],'draft'),
(2,1,1,'Nigeria in the 21st century: an overview',array['Civilian rule since 1999','Population and urban growth','Major changes since 2000']::text[],'draft'),
(2,2,1,'Peaceful transfers of power',array['The 2007 handover','The 2015 handover to an opposition party','Why peaceful transitions matter']::text[],'draft'),
(2,3,1,'Economic reforms since 1999',array['Privatisation and deregulation','Banking and telecommunication reforms','Efforts to diversify the economy']::text[],'draft'),
(2,4,1,'Security challenges in modern Nigeria',array['Insurgency in the North-East','Farmer-herder conflicts','Kidnapping and banditry','Government and community responses']::text[],'draft'),
(2,5,1,'Young people and civic participation',array['Youth organisations in history','Youth activism in the 21st century','The Not Too Young To Run Act 2018']::text[],'draft'),
(2,7,1,'Women in leadership',array['Women leaders before independence','Women in politics and public service since 1999','Barriers and progress']::text[],'draft'),
(2,8,1,'Nigeria''s role in Africa',array['Support for liberation movements','ECOWAS and peacekeeping','Nigeria in the African Union']::text[],'draft'),
(2,9,1,'Nigeria and the wider world',array['United Nations and the Commonwealth','Nigerians in the diaspora','Nigeria''s global image']::text[],'draft'),
(2,10,1,'The digital revolution in Nigeria',array['The telecommunication boom since 2001','Fintech and technology hubs','Social media and society']::text[],'draft'),
(2,11,1,'Health and epidemics in Nigerian history',array['Smallpox and colonial public health','The 2014 Ebola response','COVID-19 in Nigeria']::text[],'draft'),
(3,1,1,'National unity and integration',array['NYSC and unity schools','The federal character principle','National symbols in history']::text[],'draft'),
(3,2,1,'Inter-group relations through history',array['Diversity as strength','Cooperation between groups over time','Peace-building efforts']::text[],'draft'),
(3,3,1,'Civil society and the media in democracy',array['Labour, student and professional groups','Civil society and the return to democracy','Press freedom']::text[],'draft'),
(3,4,1,'Heroes and heroines of Nigeria',array['Nationalists and statesmen','Scientists, artists and athletes','Ordinary people who made a difference']::text[],'draft'),
(3,5,1,'Local history project',array['Choosing a topic in your community','Interviewing elders','Presenting findings']::text[],'draft'),
(3,7,1,'Lessons from Nigerian history',array['Unity in diversity','The cost of conflict','The value of democracy and the rule of law']::text[],'draft'),
(3,8,1,'Democracy and the future of Nigeria',array['Strengthening institutions','The citizen''s role','A vision for Nigeria']::text[],'draft'),
(3,9,1,'BECE revision I: pre-colonial and colonial Nigeria',array['Peoples, states and trade','Colonial rule and nationalism','Past question practice']::text[],'draft'),
(3,10,1,'BECE revision II: independence to the present',array['Republics and military rule','Democracy since 1999','Past question practice']::text[],'draft'),
(3,11,1,'BECE revision III: source and essay skills',array['Reading historical sources','Writing short essays','Timed practice']::text[],'draft')
) as v(term, week, ord, title, subtopics, status)
on conflict (subject_id, term, week, ord) do update set title = excluded.title, subtopics = excluded.subtopics;
do $topics$
declare r record;
begin
  for r in select t.id, t.term, t.week, t.ord, t.title from public.topic t
   where t.subject_id = (select id from public.subject where curriculum_id = 'NERDC-2025' and class_level = 'JSS3' and code = 'NHS')
     and (t.term, t.week, t.ord) not in (values (1,1,1),(1,2,1),(1,3,1),(1,4,1),(1,5,1),(1,7,1),(1,8,1),(1,9,1),(1,10,1),(1,11,1),(2,1,1),(2,2,1),(2,3,1),(2,4,1),(2,5,1),(2,7,1),(2,8,1),(2,9,1),(2,10,1),(2,11,1),(3,1,1),(3,2,1),(3,3,1),(3,4,1),(3,5,1),(3,7,1),(3,8,1),(3,9,1),(3,10,1),(3,11,1))
  loop
    if exists (select 1 from public.lesson where topic_id = r.id) or exists (select 1 from public.question where topic_id = r.id) then
      raise notice 'topic seed: kept % % term % week % topic % (%): no longer in the topic list but it has lessons or questions', 'JSS3', 'NHS', r.term, r.week, r.ord, r.title;
    else
      begin
        delete from public.topic where id = r.id;
      exception when foreign_key_violation then
        raise notice 'topic seed: kept % % term % week % topic % (%): no longer in the topic list but other rows refer to it', 'JSS3', 'NHS', r.term, r.week, r.ord, r.title;
      end;
    end if;
  end loop;
end
$topics$;

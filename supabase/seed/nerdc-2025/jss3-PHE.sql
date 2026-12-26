-- JSS3 Physical & Health Education (draft)
insert into public.curriculum_week (subject_id, term, week, kind)
select (select id from public.subject where curriculum_id = 'NERDC-2025' and class_level = 'JSS3' and code = 'PHE'), v.term, v.week, v.kind from (values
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
select (select id from public.subject where curriculum_id = 'NERDC-2025' and class_level = 'JSS3' and code = 'PHE'), v.term, v.week, v.ord, v.title, v.subtopics, v.status from (values
(1,1,1,'Athletics: pole vault',array['History and equipment of the pole vault','Grip, run-up and pole plant','Take-off, swing and bar clearance','Rules and safety in the pole vault']::text[],'draft'),
(1,2,1,'Athletics: javelin throw',array['Grip and carry of the javelin','Approach run and cross-over steps','Release and follow-through','Rules and safety in the javelin throw']::text[],'draft'),
(1,3,1,'Athletics: high jump and long jump',array['High jump: approach, take-off and clearance','Long jump: run-up, take-off, flight and landing','Measuring and rules in jumping events']::text[],'draft'),
(1,4,1,'Combined events: pentathlon, heptathlon and decathlon',array['Meaning of combined events','Events in the pentathlon, heptathlon and decathlon','Scoring in combined events']::text[],'draft'),
(1,5,1,'Health-related and skill-related fitness',array['Components of health-related fitness','Components of skill-related fitness','Simple tests for each component']::text[],'draft'),
(1,7,1,'Gymnastics: apparatus work',array['Vaulting box and springboard','Balance beam activities','Spotting and safety in gymnastics']::text[],'draft'),
(1,8,1,'Violence in sport',array['Meaning and forms of violence in sport','Causes of violence in sport','Preventing violence in sport']::text[],'draft'),
(1,9,1,'Communicable diseases',array['Meaning and examples of communicable diseases','Modes of transmission','Signs and symptoms of common communicable diseases']::text[],'draft'),
(1,10,1,'Prevention and control of communicable diseases',array['Immunisation','Sanitation and personal hygiene','Isolation and treatment','Roles of the individual and the community']::text[],'draft'),
(1,11,1,'HIV and AIDS education',array['Meaning of HIV and AIDS','How HIV is and is not spread','Prevention, testing and care','Avoiding stigma and supporting affected people']::text[],'draft'),
(2,1,1,'Family life education',array['Meaning and importance of family life education','Changes during adolescence','Responsible behaviour and decision-making']::text[],'draft'),
(2,2,1,'Ageing',array['Meaning and stages of ageing','Physical and social changes in old age','Caring for older people']::text[],'draft'),
(2,3,1,'Death education',array['Meaning of death education','Coping with grief and loss','Supporting bereaved friends and family']::text[],'draft'),
(2,4,1,'Physical and health education agencies',array['National sports bodies','International sports bodies','Health agencies in Nigeria and the world','Functions of these agencies']::text[],'draft'),
(2,5,1,'Career opportunities in physical and health education',array['Careers in sport: coaching, officiating and management','Careers in health education and health services','Qualities and training needed']::text[],'draft'),
(2,7,1,'Swimming: water safety and basic strokes',array['Water safety rules','Floating and gliding','Front crawl and breaststroke']::text[],'draft'),
(2,8,1,'Swimming: further strokes and water rescue',array['Backstroke and butterfly','Simple water rescue methods','Swimming competitions and rules']::text[],'draft'),
(2,9,1,'Handball',array['Passing, catching and dribbling','Shooting and goalkeeping','Rules and officials in handball']::text[],'draft'),
(2,10,1,'Hockey',array['Equipment and the field','Grip, dribbling, push and hit','Rules and officials in hockey']::text[],'draft'),
(2,11,1,'Badminton',array['Equipment and the court','Serves and basic strokes','Scoring and rules in badminton']::text[],'draft'),
(3,1,1,'Martial arts: taekwondo',array['Origin and meaning of taekwondo','Basic stances, blocks and kicks','Rules, belts and safety']::text[],'draft'),
(3,2,1,'Martial arts: judo and wushu (kung fu)',array['Origin of judo and wushu','Basic falls, holds and movements','Discipline and safety in martial arts']::text[],'draft'),
(3,3,1,'Boxing',array['Equipment and the ring','Stance, guard and basic punches','Rules, scoring and safety in boxing']::text[],'draft'),
(3,4,1,'Nutrition for special groups',array['Nutrition for pregnant and nursing mothers','Nutrition for infants and older people','Nutrition for athletes']::text[],'draft'),
(3,5,1,'Nutritional deficiency diseases',array['Kwashiorkor and marasmus','Anaemia, goitre and rickets','Preventing deficiency diseases']::text[],'draft'),
(3,7,1,'Consumer health',array['Meaning of consumer health','Choosing health products and services','Fake and substandard drugs','Consumer protection agencies']::text[],'draft'),
(3,8,1,'Mental and emotional health',array['Meaning of mental and emotional health','Signs of stress and anxiety','Healthy ways to manage stress']::text[],'draft'),
(3,9,1,'The Olympic movement',array['Ancient and modern Olympic Games','Olympic symbols, motto and values','Nigeria at the Olympic and Commonwealth Games']::text[],'draft'),
(3,10,1,'Physical activity for life',array['Benefits of lifelong physical activity','Planning a weekly exercise routine','Recreation for adults and older people']::text[],'draft'),
(3,11,1,'BECE revision: physical and health education',array['Key topics from JSS1 to JSS3','Past question practice','Review of practical skills']::text[],'draft')
) as v(term, week, ord, title, subtopics, status)
on conflict (subject_id, term, week, ord) do update set title = excluded.title, subtopics = excluded.subtopics;
do $topics$
declare r record;
begin
  for r in select t.id, t.term, t.week, t.ord, t.title from public.topic t
   where t.subject_id = (select id from public.subject where curriculum_id = 'NERDC-2025' and class_level = 'JSS3' and code = 'PHE')
     and (t.term, t.week, t.ord) not in (values (1,1,1),(1,2,1),(1,3,1),(1,4,1),(1,5,1),(1,7,1),(1,8,1),(1,9,1),(1,10,1),(1,11,1),(2,1,1),(2,2,1),(2,3,1),(2,4,1),(2,5,1),(2,7,1),(2,8,1),(2,9,1),(2,10,1),(2,11,1),(3,1,1),(3,2,1),(3,3,1),(3,4,1),(3,5,1),(3,7,1),(3,8,1),(3,9,1),(3,10,1),(3,11,1))
  loop
    if exists (select 1 from public.lesson where topic_id = r.id) or exists (select 1 from public.question where topic_id = r.id) then
      raise notice 'topic seed: kept % % term % week % topic % (%): no longer in the topic list but it has lessons or questions', 'JSS3', 'PHE', r.term, r.week, r.ord, r.title;
    else
      begin
        delete from public.topic where id = r.id;
      exception when foreign_key_violation then
        raise notice 'topic seed: kept % % term % week % topic % (%): no longer in the topic list but other rows refer to it', 'JSS3', 'PHE', r.term, r.week, r.ord, r.title;
      end;
    end if;
  end loop;
end
$topics$;

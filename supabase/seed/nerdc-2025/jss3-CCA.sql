-- JSS3 Cultural & Creative Arts (draft)
insert into public.curriculum_week (subject_id, term, week, kind)
select (select id from public.subject where curriculum_id = 'NERDC-2025' and class_level = 'JSS3' and code = 'CCA'), v.term, v.week, v.kind from (values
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
select (select id from public.subject where curriculum_id = 'NERDC-2025' and class_level = 'JSS3' and code = 'CCA'), v.term, v.week, v.ord, v.title, v.subtopics, v.status from (values
(1,1,1,'Traditional art centres of Nigeria',array['Nok, Ife, Benin and Igbo-Ukwu art','Materials and styles','Functions of traditional art']::text[],'draft'),
(1,2,1,'Contemporary Nigerian artists',array['Pioneer modern artists','Present-day artists and their works','Art schools and workshops in Nigeria']::text[],'draft'),
(1,3,1,'Perspective drawing',array['One-point perspective','Two-point perspective','Drawing a street or room']::text[],'draft'),
(1,4,1,'Lettering and poster design',array['Styles of lettering','Layout of a poster','Designing a poster for a school event']::text[],'draft'),
(1,5,1,'Package design',array['Purpose of packaging','Elements of a good package','Designing a simple package']::text[],'draft'),
(1,7,1,'Embroidery',array['Tools and materials','Basic embroidery stitches','Making a simple embroidered item']::text[],'draft'),
(1,8,1,'Knitting and crocheting',array['Tools and materials','Basic knitting stitches','Basic crochet stitches']::text[],'draft'),
(1,9,1,'Batik',array['Meaning and history of batik','Materials and process','Making a simple batik']::text[],'draft'),
(1,10,1,'Exhibition and display techniques',array['Types of exhibitions','Mounting and labelling work','Planning a display']::text[],'draft'),
(1,11,1,'Class exhibition practical',array['Selecting work','Setting up the exhibition','Reviewing the exhibition']::text[],'draft'),
(2,1,1,'Marketing art work',array['Meaning of marketing in art','Pricing art work','Places and platforms to sell art']::text[],'draft'),
(2,2,1,'Funding an art business',array['Sources of funds','Simple costing and records','Running a small art business']::text[],'draft'),
(2,3,1,'Copyright and creative work',array['Meaning of copyright','Protecting your own work','Respecting other artists'' work']::text[],'draft'),
(2,4,1,'Music theory: scales and key signatures',array['The major scale','Key signatures','Intervals']::text[],'draft'),
(2,5,1,'Nigerian popular music',array['Highlife, juju, fuji and Afrobeat','Modern Nigerian popular music','Music and society']::text[],'draft'),
(2,7,1,'Careers in music',array['Performing careers','Music production and business','Training paths']::text[],'draft'),
(2,8,1,'Dance: the process of choreography',array['Meaning of choreography','Stages of creating a dance','Creating a short group dance']::text[],'draft'),
(2,9,1,'Prospects of dance in Nigeria',array['Dance as a profession','Dance companies and festivals','Studying dance']::text[],'draft'),
(2,10,1,'Play production: directing and stage management',array['Roles in play production','Stage management','Preparing a production schedule']::text[],'draft'),
(2,11,1,'Drama performance practical',array['Choosing and casting a short play','Rehearsing','Performing and reviewing']::text[],'draft'),
(3,1,1,'Unity through the arts',array['Arts that bring Nigerians together','National festivals of arts and culture','Art for peace']::text[],'draft'),
(3,2,1,'Nigerian festivals and their art forms',array['Major Nigerian festivals','Costumes, masks and music in festivals','Festivals as living heritage']::text[],'draft'),
(3,3,1,'Arts, culture and tourism',array['Cultural sites and museums','Arts and tourism income','Preserving cultural heritage']::text[],'draft'),
(3,4,1,'Careers in visual arts',array['Graphic design, fashion and photography','Fine arts and crafts careers','Training paths']::text[],'draft'),
(3,5,1,'Portfolio preparation',array['What a portfolio is','Selecting and arranging work','Presenting a portfolio']::text[],'draft'),
(3,7,1,'BECE practice: visual arts',array['Mixed visual arts questions','Drawing and design practice']::text[],'draft'),
(3,8,1,'BECE practice: music, drama and dance',array['Mixed music questions','Mixed drama and dance questions']::text[],'draft'),
(3,9,1,'Craft project: planning a souvenir',array['Choosing a craft item to make','Materials and costing','Design sketches']::text[],'draft'),
(3,10,1,'Craft project: making the souvenir',array['Making the item','Finishing and packaging']::text[],'draft'),
(3,11,1,'Project presentation and review',array['Presenting the project','Peer review','Pricing for sale']::text[],'draft')
) as v(term, week, ord, title, subtopics, status)
on conflict (subject_id, term, week, ord) do update set title = excluded.title, subtopics = excluded.subtopics;
do $topics$
declare r record;
begin
  for r in select t.id, t.term, t.week, t.ord, t.title from public.topic t
   where t.subject_id = (select id from public.subject where curriculum_id = 'NERDC-2025' and class_level = 'JSS3' and code = 'CCA')
     and (t.term, t.week, t.ord) not in (values (1,1,1),(1,2,1),(1,3,1),(1,4,1),(1,5,1),(1,7,1),(1,8,1),(1,9,1),(1,10,1),(1,11,1),(2,1,1),(2,2,1),(2,3,1),(2,4,1),(2,5,1),(2,7,1),(2,8,1),(2,9,1),(2,10,1),(2,11,1),(3,1,1),(3,2,1),(3,3,1),(3,4,1),(3,5,1),(3,7,1),(3,8,1),(3,9,1),(3,10,1),(3,11,1))
  loop
    if exists (select 1 from public.lesson where topic_id = r.id) or exists (select 1 from public.question where topic_id = r.id) then
      raise notice 'topic seed: kept % % term % week % topic % (%): no longer in the topic list but it has lessons or questions', 'JSS3', 'CCA', r.term, r.week, r.ord, r.title;
    else
      begin
        delete from public.topic where id = r.id;
      exception when foreign_key_violation then
        raise notice 'topic seed: kept % % term % week % topic % (%): no longer in the topic list but other rows refer to it', 'JSS3', 'CCA', r.term, r.week, r.ord, r.title;
      end;
    end if;
  end loop;
end
$topics$;

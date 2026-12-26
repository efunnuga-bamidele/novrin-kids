-- JSS3 Intermediate Science (draft)
insert into public.curriculum_week (subject_id, term, week, kind)
select (select id from public.subject where curriculum_id = 'NERDC-2025' and class_level = 'JSS3' and code = 'ISC'), v.term, v.week, v.kind from (values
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
select (select id from public.subject where curriculum_id = 'NERDC-2025' and class_level = 'JSS3' and code = 'ISC'), v.term, v.week, v.ord, v.title, v.subtopics, v.status from (values
(1,1,1,'Family traits and heredity',array['Meaning of heredity and family traits','Dominant and recessive traits','How traits pass from parents to children','Simple genetic crosses']::text[],'draft'),
(1,2,1,'Genetics and variation',array['Genes and chromosomes','Variation within a species','Uses of genetics in agriculture and health']::text[],'draft'),
(1,3,1,'Blood groups and genotypes',array['ABO blood groups and blood transfusion','Genotypes AA, AS and SS','Sickle cell disease and genotype testing']::text[],'draft'),
(1,4,1,'Environmental hazards: deforestation',array['Causes of deforestation','Effects on climate, soil and wildlife','Afforestation and reforestation']::text[],'draft'),
(1,5,1,'Environmental hazards: desertification',array['Causes of desertification in northern Nigeria','Effects on farming and settlement','The Great Green Wall and other control measures']::text[],'draft'),
(1,7,1,'Drug and substance abuse',array['Meaning of drugs, drug use and drug abuse','Commonly abused substances','Effects on health, school and family']::text[],'draft'),
(1,8,1,'Preventing drug abuse',array['Signs of drug abuse','Resisting peer pressure','Role of NDLEA and NAFDAC','Where to get help']::text[],'draft'),
(1,9,1,'Reproductive health',array['Changes at puberty','Personal hygiene in adolescence','Sexually transmitted infections and their prevention']::text[],'draft'),
(1,10,1,'Family life education',array['Responsible behaviour in adolescence','Abstinence and making safe choices','Healthy relationships and family values']::text[],'draft'),
(1,11,1,'Metabolism in the human body',array['Meaning of metabolism','Anabolism and catabolism','Factors affecting metabolic rate','Balanced diet and exercise']::text[],'draft'),
(2,1,1,'Sense organs I: the eye and the ear',array['Structure and function of the eye','Structure and function of the ear','Common eye and ear defects and their care']::text[],'draft'),
(2,2,1,'Sense organs II: nose, tongue and skin',array['Smell and taste','The skin as a sense organ','Care of the sense organs']::text[],'draft'),
(2,3,1,'The nervous system',array['Brain, spinal cord and nerves','Reflex and voluntary actions','Keeping the nervous system healthy']::text[],'draft'),
(2,4,1,'Atomic structure',array['Protons, neutrons and electrons','Atomic number and mass number','Electron arrangement of the first 20 elements']::text[],'draft'),
(2,5,1,'Introduction to the periodic table',array['Groups and periods','Metals, non-metals and metalloids','The first 20 elements']::text[],'draft'),
(2,7,1,'Chemical symbols and valency',array['Symbols of common elements','Valency of elements and radicals','Rules for writing symbols']::text[],'draft'),
(2,8,1,'Chemical formulae',array['Writing formulae of compounds','Naming simple compounds','Formulae of common substances']::text[],'draft'),
(2,9,1,'Chemical equations',array['Word equations','Balancing simple chemical equations','Types of chemical reaction']::text[],'draft'),
(2,10,1,'Sound energy: echoes and musical instruments',array['Reflection of sound and echoes','Pitch, loudness and quality','Musical instruments and other uses of sound']::text[],'draft'),
(2,11,1,'Electromagnetism',array['Magnetic effect of an electric current','Electromagnets and their uses','Electric bells, motors and generators']::text[],'draft'),
(3,1,1,'Electrical energy: generation and distribution',array['Sources of electrical energy','Power stations in Nigeria','Transmission and distribution of electricity']::text[],'draft'),
(3,2,1,'Electrical energy: consumption and safety',array['Electrical power and the kilowatt-hour','Calculating electricity bills','Electrical safety at home']::text[],'draft'),
(3,3,1,'Radioactivity',array['Meaning of radioactivity','Alpha, beta and gamma radiation','Uses and dangers of radioactive substances']::text[],'draft'),
(3,4,1,'Crude oil and petrochemicals',array['Formation and extraction of crude oil','Fractional distillation and its products','Petrochemicals and oil spills']::text[],'draft'),
(3,5,1,'Technical drawing: isometric and oblique drawing',array['Isometric axes and drawing a block','Oblique drawing: cabinet and cavalier','Pictorial drawing of simple objects']::text[],'draft'),
(3,7,1,'Technical drawing: orthographic projection',array['Principal planes and views','First-angle projection','Third-angle projection']::text[],'draft'),
(3,8,1,'Building construction',array['Parts of a building','Foundations, walls and roofs','Building materials and processes']::text[],'draft'),
(3,9,1,'Basic electronics',array['Resistors, capacitors and diodes','Simple electronic circuits','Electronic devices at home']::text[],'draft'),
(3,10,1,'Maintenance of tools and machines',array['Types of maintenance','Cleaning and lubrication','Maintenance schedules and records']::text[],'draft'),
(3,11,1,'BECE revision: science and technology',array['Key concepts from JSS1 to JSS3','Past question practice','Practical and examination skills']::text[],'draft')
) as v(term, week, ord, title, subtopics, status)
on conflict (subject_id, term, week, ord) do update set title = excluded.title, subtopics = excluded.subtopics;
do $topics$
declare r record;
begin
  for r in select t.id, t.term, t.week, t.ord, t.title from public.topic t
   where t.subject_id = (select id from public.subject where curriculum_id = 'NERDC-2025' and class_level = 'JSS3' and code = 'ISC')
     and (t.term, t.week, t.ord) not in (values (1,1,1),(1,2,1),(1,3,1),(1,4,1),(1,5,1),(1,7,1),(1,8,1),(1,9,1),(1,10,1),(1,11,1),(2,1,1),(2,2,1),(2,3,1),(2,4,1),(2,5,1),(2,7,1),(2,8,1),(2,9,1),(2,10,1),(2,11,1),(3,1,1),(3,2,1),(3,3,1),(3,4,1),(3,5,1),(3,7,1),(3,8,1),(3,9,1),(3,10,1),(3,11,1))
  loop
    if exists (select 1 from public.lesson where topic_id = r.id) or exists (select 1 from public.question where topic_id = r.id) then
      raise notice 'topic seed: kept % % term % week % topic % (%): no longer in the topic list but it has lessons or questions', 'JSS3', 'ISC', r.term, r.week, r.ord, r.title;
    else
      begin
        delete from public.topic where id = r.id;
      exception when foreign_key_violation then
        raise notice 'topic seed: kept % % term % week % topic % (%): no longer in the topic list but other rows refer to it', 'JSS3', 'ISC', r.term, r.week, r.ord, r.title;
      end;
    end if;
  end loop;
end
$topics$;

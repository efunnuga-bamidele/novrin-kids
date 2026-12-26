-- JSS3 Digital Technologies (draft)
insert into public.curriculum_week (subject_id, term, week, kind)
select (select id from public.subject where curriculum_id = 'NERDC-2025' and class_level = 'JSS3' and code = 'DGT'), v.term, v.week, v.kind from (values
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
select (select id from public.subject where curriculum_id = 'NERDC-2025' and class_level = 'JSS3' and code = 'DGT'), v.term, v.week, v.ord, v.title, v.subtopics, v.status from (values
(1,1,1,'Internet search engines',array['How search engines work','Using Google, Bing and other engines','Keywords and search operators','Judging search results']::text[],'draft'),
(1,2,1,'The digital divide',array['Meaning of the digital divide','Causes in Nigeria and Africa','Ways to bridge the gap']::text[],'draft'),
(1,3,1,'Programming languages',array['Machine and assembly languages','High-level languages and examples','Advantages and disadvantages of each level']::text[],'draft'),
(1,4,1,'Language translators',array['Compilers','Interpreters','Assemblers']::text[],'draft'),
(1,5,1,'Problem solving with flowcharts',array['Flowchart symbols','From algorithm to flowchart','Flowcharts for simple problems']::text[],'draft'),
(1,7,1,'Text-based programming: Python basics',array['Writing and running a first program','Input and output','Variables and data types']::text[],'draft'),
(1,8,1,'Text-based programming: operators and expressions',array['Arithmetic operators','Comparison and logical operators','Programs that calculate']::text[],'draft'),
(1,9,1,'Text-based programming: making decisions',array['if, elif and else','Nested conditions','A grading program']::text[],'draft'),
(1,10,1,'Text-based programming: repetition',array['for loops','while loops','Programs that repeat tasks']::text[],'draft'),
(1,11,1,'Text-based programming: lists and functions',array['Lists','Defining and calling functions','Mini programming project']::text[],'draft'),
(2,1,1,'Data representation in computers',array['Bits, bytes and storage units','Representing numbers in binary','Representing text, images and sound']::text[],'draft'),
(2,2,1,'Logic gates I',array['Boolean logic','AND, OR and NOT gates','Truth tables']::text[],'draft'),
(2,3,1,'Logic gates II',array['NAND and NOR gates','Combining logic gates','Logic in everyday devices']::text[],'draft'),
(2,4,1,'Spreadsheets: functions and data analysis',array['SUM, AVERAGE, MAX, MIN and IF','Sorting and filtering data','Conditional formatting']::text[],'draft'),
(2,5,1,'Data visualisation with spreadsheets',array['Line graphs','Bar charts and histograms','Pie charts','Reading and interpreting charts']::text[],'draft'),
(2,7,1,'Data collection and processing',array['Methods of data collection','Stages of data processing','Data validation and verification']::text[],'draft'),
(2,8,1,'Introduction to databases',array['Meaning and uses of databases','Tables, records and fields','Simple queries']::text[],'draft'),
(2,9,1,'Computer viruses and malware',array['Types of malware','Signs of infection','Antivirus software and prevention']::text[],'draft'),
(2,10,1,'Cybersecurity threats',array['Phishing and social engineering','Hacking and identity theft','Strong passwords and two-factor authentication']::text[],'draft'),
(2,11,1,'Digital citizenship',array['Elements of digital citizenship','Digital footprint and reputation','Rights and responsibilities online']::text[],'draft'),
(3,1,1,'Cyber laws and computer ethics',array['Overview of the Cybercrimes Act','Software piracy and licensing','Ethical use of computers']::text[],'draft'),
(3,2,1,'Computer games: benefits and risks',array['Types of computer games','Benefits of games','Disadvantages and healthy gaming habits']::text[],'draft'),
(3,3,1,'Web design I: HTML basics',array['Structure of a web page','Common HTML tags','Building a simple page']::text[],'draft'),
(3,4,1,'Web design II: links, images and style',array['Adding links and images','Basic CSS styling','How websites are hosted']::text[],'draft'),
(3,5,1,'Emerging technologies',array['Internet of Things','Virtual and augmented reality','Blockchain basics','3D printing and drones']::text[],'draft'),
(3,7,1,'Computer maintenance and troubleshooting',array['Care of hardware','Software updates and backups','Solving common problems']::text[],'draft'),
(3,8,1,'Digital entrepreneurship',array['Online business opportunities','E-commerce and digital payments','Skills for technology careers']::text[],'draft'),
(3,9,1,'Capstone digital project',array['Planning a digital solution','Building and testing','Presenting the project']::text[],'draft'),
(3,10,1,'BECE revision I: hardware, software and networks',array['Computer hardware and software','Networks and the internet','Past question practice']::text[],'draft'),
(3,11,1,'BECE revision II: programming, data and safety',array['Programming and logic','Spreadsheets and data','Online safety and cybersecurity']::text[],'draft')
) as v(term, week, ord, title, subtopics, status)
on conflict (subject_id, term, week, ord) do update set title = excluded.title, subtopics = excluded.subtopics;
do $topics$
declare r record;
begin
  for r in select t.id, t.term, t.week, t.ord, t.title from public.topic t
   where t.subject_id = (select id from public.subject where curriculum_id = 'NERDC-2025' and class_level = 'JSS3' and code = 'DGT')
     and (t.term, t.week, t.ord) not in (values (1,1,1),(1,2,1),(1,3,1),(1,4,1),(1,5,1),(1,7,1),(1,8,1),(1,9,1),(1,10,1),(1,11,1),(2,1,1),(2,2,1),(2,3,1),(2,4,1),(2,5,1),(2,7,1),(2,8,1),(2,9,1),(2,10,1),(2,11,1),(3,1,1),(3,2,1),(3,3,1),(3,4,1),(3,5,1),(3,7,1),(3,8,1),(3,9,1),(3,10,1),(3,11,1))
  loop
    if exists (select 1 from public.lesson where topic_id = r.id) or exists (select 1 from public.question where topic_id = r.id) then
      raise notice 'topic seed: kept % % term % week % topic % (%): no longer in the topic list but it has lessons or questions', 'JSS3', 'DGT', r.term, r.week, r.ord, r.title;
    else
      begin
        delete from public.topic where id = r.id;
      exception when foreign_key_violation then
        raise notice 'topic seed: kept % % term % week % topic % (%): no longer in the topic list but other rows refer to it', 'JSS3', 'DGT', r.term, r.week, r.ord, r.title;
      end;
    end if;
  end loop;
end
$topics$;

-- JSS3 Christian Religious Studies (draft)
insert into public.curriculum_week (subject_id, term, week, kind)
select (select id from public.subject where curriculum_id = 'NERDC-2025' and class_level = 'JSS3' and code = 'CRS'), v.term, v.week, v.kind from (values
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
select (select id from public.subject where curriculum_id = 'NERDC-2025' and class_level = 'JSS3' and code = 'CRS'), v.term, v.week, v.ord, v.title, v.subtopics, v.status from (values
(1,1,1,'The promise of the Holy Spirit (Acts 1:6-11; John 14:15-26)',array['Jesus promises the Holy Spirit','The Ascension of Jesus','The disciples wait in Jerusalem']::text[],'draft'),
(1,2,1,'The coming of the Holy Spirit at Pentecost (Acts 2:1-13)',array['The feast of Pentecost','Signs of the coming of the Holy Spirit','Reactions of the crowd']::text[],'draft'),
(1,3,1,'Peter''s sermon at Pentecost (Acts 2:14-42)',array['Main points of Peter''s sermon','Response of the people','Lessons for Christians today']::text[],'draft'),
(1,4,1,'The work and gifts of the Holy Spirit (John 16:7-15; 1 Corinthians 12:1-11)',array['The Holy Spirit as helper and teacher','Functions of the Holy Spirit','Gifts of the Holy Spirit']::text[],'draft'),
(1,5,1,'Fellowship in the early church (Acts 2:41-47; 4:32-5:11)',array['How the early believers lived together','Sharing of possessions','Ananias and Sapphira']::text[],'draft'),
(1,7,1,'Peter heals the lame man (Acts 3:1-26)',array['The healing at the Beautiful Gate','Peter''s speech in Solomon''s Portico','Lessons on faith']::text[],'draft'),
(1,8,1,'Peter and John before the Council (Acts 4:1-31)',array['Arrest of Peter and John','Their boldness before the Council','The prayer of the believers']::text[],'draft'),
(1,9,1,'The choosing of the seven (Acts 6:1-7)',array['The complaint of the Greek-speaking widows','Qualities of the seven chosen men','Importance of service in the church']::text[],'draft'),
(1,10,1,'Stephen, the first Christian martyr (Acts 6:8-8:1)',array['Stephen''s ministry and arrest','Stephen''s speech','Stephen''s death and forgiveness']::text[],'draft'),
(1,11,1,'Philip''s ministry (Acts 8:4-40)',array['Philip preaches in Samaria','Peter, John and Simon the magician','Philip and the Ethiopian official']::text[],'draft'),
(2,1,1,'Saul persecutes the church (Acts 7:58-8:3; 9:1-2)',array['Who Saul was','Why Saul persecuted the believers','Effects of the persecution on the church']::text[],'draft'),
(2,2,1,'The conversion of Saul (Acts 9:1-19)',array['Saul on the road to Damascus','Ananias and Saul','Lessons from Saul''s conversion']::text[],'draft'),
(2,3,1,'Saul''s early ministry (Acts 9:19-31)',array['Preaching in Damascus','Escape from Damascus','Barnabas brings Saul to the apostles']::text[],'draft'),
(2,4,1,'Peter at Lydda and Joppa (Acts 9:32-43)',array['The healing of Aeneas','Dorcas (Tabitha) raised to life','Lessons on good works']::text[],'draft'),
(2,5,1,'Peter and Cornelius (Acts 10:1-11:18)',array['Cornelius''s vision','Peter''s vision','The Holy Spirit comes on the Gentiles','Peter explains to the church in Jerusalem']::text[],'draft'),
(2,7,1,'The church in Antioch and Peter''s escape (Acts 11:19-30; 12:1-19)',array['Believers first called Christians','Barnabas and Saul in Antioch','Peter''s escape from prison']::text[],'draft'),
(2,8,1,'Paul''s first missionary journey (Acts 13-14)',array['Barnabas and Saul set apart','Cyprus and Elymas','Lystra and the return to Antioch']::text[],'draft'),
(2,9,1,'The Council of Jerusalem (Acts 15:1-35)',array['The question of circumcision','Decisions of the Council','The letter to the Gentile believers']::text[],'draft'),
(2,10,1,'Paul''s second missionary journey (Acts 15:36-18:22)',array['Paul and Silas','The call to Macedonia and Philippi','Athens and Corinth']::text[],'draft'),
(2,11,1,'Paul''s third missionary journey (Acts 18:23-21:16)',array['Paul in Ephesus','Paul''s farewell to the Ephesian elders','The journey to Jerusalem']::text[],'draft'),
(3,1,1,'Paul''s arrest and trials (Acts 21:17-26:32)',array['Paul''s arrest in Jerusalem','Paul before Felix and Festus','Paul before King Agrippa']::text[],'draft'),
(3,2,1,'Paul''s journey to Rome (Acts 27-28)',array['The voyage and shipwreck','Paul on Malta','Paul preaches in Rome']::text[],'draft'),
(3,3,1,'Justification by faith (Romans 3:21-31; 5:1-11)',array['Meaning of justification','The faith of Abraham (Romans 4)','Peace with God']::text[],'draft'),
(3,4,1,'Paul''s teaching on love (1 Corinthians 13)',array['Qualities of love','Love as the greatest gift','Showing love in daily life']::text[],'draft'),
(3,5,1,'The church as one body (1 Corinthians 12:12-31)',array['The body and its parts','Unity in diversity','Each member''s role in the church']::text[],'draft'),
(3,7,1,'Paul''s teaching on the resurrection (1 Corinthians 15)',array['The witnesses of the resurrection','The resurrection of believers','Christian hope']::text[],'draft'),
(3,8,1,'Freedom and life in the Spirit (Galatians 5)',array['Freedom in Christ','Works of the flesh','Fruit of the Spirit']::text[],'draft'),
(3,9,1,'Christian living in the family (Ephesians 5:21-6:9; Colossians 3:18-21)',array['Husbands and wives','Children and parents','Employers and workers']::text[],'draft'),
(3,10,1,'The armour of God and Christian conduct (Ephesians 6:10-18; Philippians 4:4-9)',array['The whole armour of God','Rejoicing and prayer','Thinking about what is good']::text[],'draft'),
(3,11,1,'BECE revision: Christian religious studies',array['Key themes from JSS1 to JSS3','Past question practice','Answering objective and essay questions']::text[],'draft')
) as v(term, week, ord, title, subtopics, status)
on conflict (subject_id, term, week, ord) do update set title = excluded.title, subtopics = excluded.subtopics;
do $topics$
declare r record;
begin
  for r in select t.id, t.term, t.week, t.ord, t.title from public.topic t
   where t.subject_id = (select id from public.subject where curriculum_id = 'NERDC-2025' and class_level = 'JSS3' and code = 'CRS')
     and (t.term, t.week, t.ord) not in (values (1,1,1),(1,2,1),(1,3,1),(1,4,1),(1,5,1),(1,7,1),(1,8,1),(1,9,1),(1,10,1),(1,11,1),(2,1,1),(2,2,1),(2,3,1),(2,4,1),(2,5,1),(2,7,1),(2,8,1),(2,9,1),(2,10,1),(2,11,1),(3,1,1),(3,2,1),(3,3,1),(3,4,1),(3,5,1),(3,7,1),(3,8,1),(3,9,1),(3,10,1),(3,11,1))
  loop
    if exists (select 1 from public.lesson where topic_id = r.id) or exists (select 1 from public.question where topic_id = r.id) then
      raise notice 'topic seed: kept % % term % week % topic % (%): no longer in the topic list but it has lessons or questions', 'JSS3', 'CRS', r.term, r.week, r.ord, r.title;
    else
      begin
        delete from public.topic where id = r.id;
      exception when foreign_key_violation then
        raise notice 'topic seed: kept % % term % week % topic % (%): no longer in the topic list but other rows refer to it', 'JSS3', 'CRS', r.term, r.week, r.ord, r.title;
      end;
    end if;
  end loop;
end
$topics$;

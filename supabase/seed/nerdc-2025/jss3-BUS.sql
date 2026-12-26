-- JSS3 Business Studies (draft)
insert into public.curriculum_week (subject_id, term, week, kind)
select (select id from public.subject where curriculum_id = 'NERDC-2025' and class_level = 'JSS3' and code = 'BUS'), v.term, v.week, v.kind from (values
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
select (select id from public.subject where curriculum_id = 'NERDC-2025' and class_level = 'JSS3' and code = 'BUS'), v.term, v.week, v.ord, v.title, v.subtopics, v.status from (values
(1,1,1,'Office procedures I: business documents',array['Bills, invoices and receipts','Delivery notes and credit notes','Uses of business documents']::text[],'draft'),
(1,2,1,'Office procedures II: methods of payment',array['Cash, cheques and bank transfers','Electronic payments (POS, mobile money, USSD)','Choosing a payment method']::text[],'draft'),
(1,3,1,'Store and stock taking',array['Meaning and types of store records','Stock taking and stock cards','Importance of stock control']::text[],'draft'),
(1,4,1,'Advertising',array['Meaning and purpose of advertising','Types of advertising','Advertising media']::text[],'draft'),
(1,5,1,'Advertising II: effects and ethics',array['Advantages and disadvantages of advertising','Advertising ethics and false claims','Designing a simple advert']::text[],'draft'),
(1,7,1,'Transportation',array['Meaning and importance of transport','Modes of transport (road, rail, water, air, pipeline)','Advantages and disadvantages of each mode']::text[],'draft'),
(1,8,1,'Transportation II: choosing a mode',array['Factors that affect the choice of transport','Transport documents (waybill, bill of lading)','Transport in Nigeria today']::text[],'draft'),
(1,9,1,'Communication',array['Meaning and importance of communication in business','Types of communication (oral, written, visual)','Barriers to communication']::text[],'draft'),
(1,10,1,'Modern communication services',array['Postal and courier services','Telephone, GSM and the internet','Business use of email and social media']::text[],'draft'),
(1,11,1,'Keyboarding: tabulation',array['Setting tab stops','Typing simple tables','Centring headings']::text[],'draft'),
(2,1,1,'Consumer protection',array['Meaning of consumer protection','Why consumers need protection','Consumer rights review']::text[],'draft'),
(2,2,1,'Consumer protection agencies',array['FCCPC, NAFDAC and SON','Functions of each agency','Consumer associations']::text[],'draft'),
(2,3,1,'Making complaints and seeking redress',array['How to make a complaint','Steps in seeking redress','Writing a letter of complaint']::text[],'draft'),
(2,4,1,'Personal finance I: budgeting',array['Meaning of personal finance','Making a personal budget','Needs and wants']::text[],'draft'),
(2,5,1,'Personal finance II: saving and investment',array['Reasons for saving','Ways of saving and investing','Avoiding financial scams']::text[],'draft'),
(2,7,1,'Trial balance',array['Meaning and purpose of a trial balance','Balancing ledger accounts','Preparing a simple trial balance']::text[],'draft'),
(2,8,1,'Trial balance II: errors',array['Errors revealed by a trial balance','Errors not revealed by a trial balance','Correcting simple errors']::text[],'draft'),
(2,9,1,'Final accounts: trading account',array['Meaning of final accounts','Cost of goods sold','Preparing a simple trading account']::text[],'draft'),
(2,10,1,'Profit and loss account',array['Expenses and incomes','Gross and net profit','Preparing a simple profit and loss account']::text[],'draft'),
(2,11,1,'Balance sheet',array['Assets and liabilities','Capital','Preparing a simple balance sheet']::text[],'draft'),
(3,1,1,'Setting business goals',array['Meaning of business goals','Short-term and long-term goals','SMART goals']::text[],'draft'),
(3,2,1,'The business plan',array['Meaning and importance of a business plan','Parts of a business plan','Writing a simple business plan']::text[],'draft'),
(3,3,1,'Sources of business finance',array['Personal savings and family','Banks and cooperatives','Government and microfinance schemes']::text[],'draft'),
(3,4,1,'Keyboarding: erasing and correction techniques',array['Correction methods on paper and screen','Proofreading','Printer''s correction signs review']::text[],'draft'),
(3,5,1,'Display and tabulation',array['Display of notices and menus','Ruled and unruled tables','Typing a business letter with a table']::text[],'draft'),
(3,7,1,'Filing and records management',array['Meaning and importance of filing','Methods of filing','Electronic filing']::text[],'draft'),
(3,8,1,'Business ethics and social responsibility',array['Meaning of business ethics','Social responsibility of businesses','Examples of good and bad practice']::text[],'draft'),
(3,9,1,'Careers in business',array['Careers in commerce, accounting and office work','Skills employers want','Writing a simple job application']::text[],'draft'),
(3,10,1,'BECE practice: commerce, office practice and entrepreneurship',array['Mixed questions','Exam techniques']::text[],'draft'),
(3,11,1,'BECE practice: bookkeeping and keyboarding',array['Bookkeeping practice questions','Keyboarding practice','Reviewing common mistakes']::text[],'draft')
) as v(term, week, ord, title, subtopics, status)
on conflict (subject_id, term, week, ord) do update set title = excluded.title, subtopics = excluded.subtopics;
do $topics$
declare r record;
begin
  for r in select t.id, t.term, t.week, t.ord, t.title from public.topic t
   where t.subject_id = (select id from public.subject where curriculum_id = 'NERDC-2025' and class_level = 'JSS3' and code = 'BUS')
     and (t.term, t.week, t.ord) not in (values (1,1,1),(1,2,1),(1,3,1),(1,4,1),(1,5,1),(1,7,1),(1,8,1),(1,9,1),(1,10,1),(1,11,1),(2,1,1),(2,2,1),(2,3,1),(2,4,1),(2,5,1),(2,7,1),(2,8,1),(2,9,1),(2,10,1),(2,11,1),(3,1,1),(3,2,1),(3,3,1),(3,4,1),(3,5,1),(3,7,1),(3,8,1),(3,9,1),(3,10,1),(3,11,1))
  loop
    if exists (select 1 from public.lesson where topic_id = r.id) or exists (select 1 from public.question where topic_id = r.id) then
      raise notice 'topic seed: kept % % term % week % topic % (%): no longer in the topic list but it has lessons or questions', 'JSS3', 'BUS', r.term, r.week, r.ord, r.title;
    else
      begin
        delete from public.topic where id = r.id;
      exception when foreign_key_violation then
        raise notice 'topic seed: kept % % term % week % topic % (%): no longer in the topic list but other rows refer to it', 'JSS3', 'BUS', r.term, r.week, r.ord, r.title;
      end;
    end if;
  end loop;
end
$topics$;

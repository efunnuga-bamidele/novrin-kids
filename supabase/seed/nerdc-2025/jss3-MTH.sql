-- JSS3 Mathematics (draft)
insert into public.curriculum_week (subject_id, term, week, kind)
select (select id from public.subject where curriculum_id = 'NERDC-2025' and class_level = 'JSS3' and code = 'MTH'), v.term, v.week, v.kind from (values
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
select (select id from public.subject where curriculum_id = 'NERDC-2025' and class_level = 'JSS3' and code = 'MTH'), v.term, v.week, v.ord, v.title, v.subtopics, v.status from (values
(1,1,1,'Number bases II: converting between bases',array['Converting base ten numbers to base two, five and eight','Converting other bases to base ten','Binary numbers in computers']::text[],'draft'),
(1,2,1,'Number bases III: operations in other bases',array['Addition and subtraction in base two','Multiplication in base two','Word problems on number bases']::text[],'draft'),
(1,3,1,'Word problems and numerical expressions',array['Translating word problems into numerical expressions','Expressions with brackets and fractions','Order of operations (BODMAS) in long expressions']::text[],'draft'),
(1,4,1,'Commercial arithmetic III: compound interest',array['Meaning of compound interest','Calculating compound interest year by year','Comparing simple and compound interest']::text[],'draft'),
(1,5,1,'Direct proportion',array['Meaning of direct proportion','The unitary method','Direct proportion problems with cost and distance']::text[],'draft'),
(1,7,1,'Inverse proportion',array['Meaning of inverse proportion','Workers, time and speed problems','Graphs of direct and inverse proportion']::text[],'draft'),
(1,8,1,'Rates and foreign exchange',array['Rates such as speed and fuel consumption','Converting between Naira and other currencies','Rates in daily life (electricity units, data bundles)']::text[],'draft'),
(1,9,1,'Numbers in standard form',array['Writing large and small numbers in standard form','Operations with numbers in standard form','Significant figures and standard form']::text[],'draft'),
(1,10,1,'Expansion of algebraic expressions',array['Product of two binomials','Squares of binomials','Expansions with negative terms']::text[],'draft'),
(1,11,1,'Factorisation of algebraic expressions',array['Common factors and factorisation by grouping','Difference of two squares','Factorising simple quadratic expressions']::text[],'draft'),
(2,1,1,'Change of subject of formulae',array['Rearranging formulae with addition and multiplication','Formulae with squares and square roots','Substitution after changing the subject']::text[],'draft'),
(2,2,1,'Equations with fractions',array['Clearing fractions using the LCM','Equations with algebraic fractions','Word problems leading to equations with fractions']::text[],'draft'),
(2,3,1,'Simultaneous linear equations I',array['Meaning of simultaneous equations','Elimination method','Substitution method']::text[],'draft'),
(2,4,1,'Simultaneous linear equations II',array['Graphical method','Word problems in everyday life','Checking solutions']::text[],'draft'),
(2,5,1,'Graphs of linear equations',array['Tables of values','Plotting straight-line graphs','Gradient and intercept (simple)']::text[],'draft'),
(2,7,1,'Similar shapes',array['Similar triangles','Scale factor and ratio of sides','Areas and volumes of similar shapes (simple)']::text[],'draft'),
(2,8,1,'Trigonometric ratios',array['Sine, cosine and tangent in right-angled triangles','Using tables or a calculator','Finding missing sides and angles']::text[],'draft'),
(2,9,1,'Angles of elevation and depression',array['Meaning of angles of elevation and depression','Heights of buildings and trees','Word problems with diagrams']::text[],'draft'),
(2,10,1,'Construction II: angles and lines',array['Bisecting lines and angles','Constructing angles of 90, 60, 45 and 30 degrees','Constructing parallel and perpendicular lines']::text[],'draft'),
(2,11,1,'Construction III: triangles and quadrilaterals',array['Constructing triangles from given sides and angles','Constructing quadrilaterals','Measuring the constructed figures']::text[],'draft'),
(3,1,1,'Statistics III: data presentation',array['Grouped frequency tables','Histograms and frequency polygons','Interpreting charts and tables']::text[],'draft'),
(3,2,1,'Measures of central tendency',array['Mean, median, mode and range of raw data','Averages from frequency tables','Choosing the best average']::text[],'draft'),
(3,3,1,'Probability III',array['Probability of single events','Outcomes of two events in a table','Probability in real life']::text[],'draft'),
(3,4,1,'Variation',array['Direct variation with a constant','Inverse variation','Joint variation (simple)']::text[],'draft'),
(3,5,1,'Prisms and pyramids',array['Nets of prisms and pyramids','Surface area of prisms and pyramids','Volume of prisms and pyramids']::text[],'draft'),
(3,7,1,'Circles: arcs and sectors',array['Parts of a circle','Length of an arc','Area and perimeter of a sector']::text[],'draft'),
(3,8,1,'Bearings and distances',array['Compass directions','Three-figure bearings','Scale drawing with bearings']::text[],'draft'),
(3,9,1,'Locus of points',array['Meaning of locus','Locus of points from a point, two points and two lines','Constructing simple loci']::text[],'draft'),
(3,10,1,'BECE practice: number and algebra',array['Mixed questions on number and numeration','Mixed questions on algebraic processes','Exam techniques and time management']::text[],'draft'),
(3,11,1,'BECE practice: geometry, mensuration and statistics',array['Mixed questions on geometry and mensuration','Mixed questions on statistics and probability','Reviewing common mistakes']::text[],'draft')
) as v(term, week, ord, title, subtopics, status)
on conflict (subject_id, term, week, ord) do update set title = excluded.title, subtopics = excluded.subtopics;
do $topics$
declare r record;
begin
  for r in select t.id, t.term, t.week, t.ord, t.title from public.topic t
   where t.subject_id = (select id from public.subject where curriculum_id = 'NERDC-2025' and class_level = 'JSS3' and code = 'MTH')
     and (t.term, t.week, t.ord) not in (values (1,1,1),(1,2,1),(1,3,1),(1,4,1),(1,5,1),(1,7,1),(1,8,1),(1,9,1),(1,10,1),(1,11,1),(2,1,1),(2,2,1),(2,3,1),(2,4,1),(2,5,1),(2,7,1),(2,8,1),(2,9,1),(2,10,1),(2,11,1),(3,1,1),(3,2,1),(3,3,1),(3,4,1),(3,5,1),(3,7,1),(3,8,1),(3,9,1),(3,10,1),(3,11,1))
  loop
    if exists (select 1 from public.lesson where topic_id = r.id) or exists (select 1 from public.question where topic_id = r.id) then
      raise notice 'topic seed: kept % % term % week % topic % (%): no longer in the topic list but it has lessons or questions', 'JSS3', 'MTH', r.term, r.week, r.ord, r.title;
    else
      begin
        delete from public.topic where id = r.id;
      exception when foreign_key_violation then
        raise notice 'topic seed: kept % % term % week % topic % (%): no longer in the topic list but other rows refer to it', 'JSS3', 'MTH', r.term, r.week, r.ord, r.title;
      end;
    end if;
  end loop;
end
$topics$;

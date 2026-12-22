-- Bootstrap data for local evaluation only (H2 by default, the compose/kind stacks). Run by Boot's SQL init
-- (spring.sql.init.mode=always) on every start, after the Flyway migrations. Each statement inserts only what is
-- missing, so restarts against a persistent database change nothing; seeding is skipped as soon as bm.author /
-- bm.author_publication has rows. Turn it off with SPRING_SQL_INIT_MODE=never.
-- "on conflict do nothing": several instances may start at once on an empty database (H2 needs MODE=PostgreSQL for it).

insert into bm.author (isni, name, surname, email)
select v.isni, v.name, v.surname, v.email
from (values ('0000000121000016', 'name1', 'surname1', 'surname1@test.com'),
             ('0000000121000024', 'name2', 'surname2', 'surname2@test.com'),
             ('0000000121000032', 'name3', 'surname3', 'surname3@test.com'),
             ('0000000121000040', 'name4', 'surname4', 'surname4@test.com'),
             ('0000000121000059', 'name5', 'surname5', 'surname5@test.com')) as v (isni, name, surname, email)
where not exists (select 1 from bm.author)
order by v.email
on conflict do nothing;

-- publications of publication-service: ISBN + copy of their details (as seeded there)
insert into bm.author_publication (author_id, publication_isbn, title, description, release_date)
select a.id, v.publication_isbn, p.title, p.description, p.release_date
from (values ('0000000121000016', 'isbn1'), ('0000000121000016', 'isbn3'), ('0000000121000016', 'isbn4'),
             ('0000000121000024', 'isbn1'), ('0000000121000024', 'isbn3'),
             ('0000000121000032', 'isbn1'),
             ('0000000121000040', 'isbn2'), ('0000000121000040', 'isbn5'),
             ('0000000121000059', 'isbn2')) as v (isni, publication_isbn)
join bm.author a on a.isni = v.isni
join (values ('isbn1', 'title1', 'desc1', date '2016-07-01'),
             ('isbn2', 'title2', 'desc2', date '2014-05-01'),
             ('isbn3', 'title3', 'desc3', date '2013-02-01'),
             ('isbn4', 'title4', 'desc4', date '2011-08-01'),
             ('isbn5', 'title5', 'desc5', date '2016-06-01')) as p (isbn, title, description, release_date)
     on p.isbn = v.publication_isbn
where not exists (select 1 from bm.author_publication)
on conflict do nothing;

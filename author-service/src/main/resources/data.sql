-- Bootstrap data for local evaluation only (H2 by default, the compose/kind stacks). Run by Boot's SQL init
-- (spring.sql.init.mode=always) on every start, after the Flyway migrations. Each statement inserts only what is
-- missing, so restarts against a persistent database change nothing; seeding is skipped as soon as bm.author /
-- bm.author_publication has rows. Turn it off with SPRING_SQL_INIT_MODE=never.

insert into bm.author (isni, name, surname, email)
select v.isni, v.name, v.surname, v.email
from (values ('0000000121000016', 'name1', 'surname1', 'surname1@test.com'),
             ('0000000121000024', 'name2', 'surname2', 'surname2@test.com'),
             ('0000000121000032', 'name3', 'surname3', 'surname3@test.com'),
             ('0000000121000040', 'name4', 'surname4', 'surname4@test.com'),
             ('0000000121000059', 'name5', 'surname5', 'surname5@test.com')) as v (isni, name, surname, email)
where not exists (select 1 from bm.author)
order by v.email;

-- seed authors stored before the ISNI existed (migration V3) get theirs; matches nothing once they have one
update bm.author a
set isni = (select v.isni
            from (values ('surname1@test.com', '0000000121000016'), ('surname2@test.com', '0000000121000024'),
                         ('surname3@test.com', '0000000121000032'), ('surname4@test.com', '0000000121000040'),
                         ('surname5@test.com', '0000000121000059')) as v (email, isni)
            where v.email = a.email)
where a.isni is null
  and a.email in ('surname1@test.com', 'surname2@test.com', 'surname3@test.com', 'surname4@test.com',
                  'surname5@test.com');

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
where not exists (select 1 from bm.author_publication);

-- seed references stored before the copy of the details existed (migration V7) get it; matches nothing afterwards
update bm.author_publication r
set title        = (select p.title
                    from (values ('isbn1', 'title1'), ('isbn2', 'title2'), ('isbn3', 'title3'), ('isbn4', 'title4'),
                                 ('isbn5', 'title5')) as p (isbn, title)
                    where p.isbn = r.publication_isbn),
    description  = (select p.description
                    from (values ('isbn1', 'desc1'), ('isbn2', 'desc2'), ('isbn3', 'desc3'), ('isbn4', 'desc4'),
                                 ('isbn5', 'desc5')) as p (isbn, description)
                    where p.isbn = r.publication_isbn),
    release_date = (select p.release_date
                    from (values ('isbn1', date '2016-07-01'), ('isbn2', date '2014-05-01'),
                                 ('isbn3', date '2013-02-01'), ('isbn4', date '2011-08-01'),
                                 ('isbn5', date '2016-06-01')) as p (isbn, release_date)
                    where p.isbn = r.publication_isbn)
where r.title is null
  and r.publication_isbn in ('isbn1', 'isbn2', 'isbn3', 'isbn4', 'isbn5');

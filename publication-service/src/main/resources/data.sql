-- Bootstrap data for local evaluation only (H2 by default, the compose/kind stacks). Run by Boot's SQL init
-- (spring.sql.init.mode=always) on every start, after the Flyway migrations. Each statement inserts only what is
-- missing, so restarts against a persistent database change nothing; seeding is skipped as soon as bm.publication /
-- bm.publication_author has rows. Turn it off with SPRING_SQL_INIT_MODE=never.
insert into bm.publication (isbn, title, description, release_date)
select v.isbn, v.title, v.description, v.release_date
from (values ('isbn1', 'title1', 'desc1', date '2016-07-01'),
             ('isbn2', 'title2', 'desc2', date '2014-05-01'),
             ('isbn3', 'title3', 'desc3', date '2013-02-01'),
             ('isbn4', 'title4', 'desc4', date '2011-08-01'),
             ('isbn5', 'title5', 'desc5', date '2016-06-01')) as v (isbn, title, description, release_date)
where not exists (select 1 from bm.publication)
order by v.isbn;

-- authors of author-service: ISNI + copy of their details (as seeded there)
insert into bm.publication_author (publication_id, author_isni, name, surname, email)
select p.id, v.author_isni, a.name, a.surname, a.email
from (values ('isbn1', '0000000121000016'), ('isbn1', '0000000121000024'), ('isbn1', '0000000121000032'),
             ('isbn2', '0000000121000040'), ('isbn2', '0000000121000059'),
             ('isbn3', '0000000121000016'), ('isbn3', '0000000121000024'),
             ('isbn4', '0000000121000016'),
             ('isbn5', '0000000121000040')) as v (isbn, author_isni)
join bm.publication p on p.isbn = v.isbn
join (values ('0000000121000016', 'name1', 'surname1', 'surname1@test.com'),
             ('0000000121000024', 'name2', 'surname2', 'surname2@test.com'),
             ('0000000121000032', 'name3', 'surname3', 'surname3@test.com'),
             ('0000000121000040', 'name4', 'surname4', 'surname4@test.com'),
             ('0000000121000059', 'name5', 'surname5', 'surname5@test.com')) as a (isni, name, surname, email)
     on a.isni = v.author_isni
where not exists (select 1 from bm.publication_author);

-- seed references stored before the copy of the details existed (migration V4) get it (seed author n has the ISNI
-- 00000001210000<n><check digit>; its details are namen, surnamen, surnamen@test.com); matches nothing afterwards
update bm.publication_author r
set name    = 'name' || substring(r.author_isni, 15, 1),
    surname = 'surname' || substring(r.author_isni, 15, 1),
    email   = 'surname' || substring(r.author_isni, 15, 1) || '@test.com'
where r.name is null
  and r.author_isni in ('0000000121000016', '0000000121000024', '0000000121000032', '0000000121000040',
                        '0000000121000059');

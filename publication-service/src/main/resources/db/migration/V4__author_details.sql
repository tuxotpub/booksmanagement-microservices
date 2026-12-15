-- V4: a publication's author references hold a copy of the author's details (author-service owns them; kept up to
-- date by the reference saga). Nullable: existing rows have no copy until author-service confirms or changes the
-- author.
alter table bm.publication_author add column name varchar(255);
alter table bm.publication_author add column surname varchar(255);
alter table bm.publication_author add column email varchar(255);

alter table bm_aud.publication_author_aud add column name varchar(255);
alter table bm_aud.publication_author_aud add column surname varchar(255);
alter table bm_aud.publication_author_aud add column email varchar(255);

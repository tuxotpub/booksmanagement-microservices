-- V7: an author's publication references hold a copy of the publication's details (publication-service owns them;
-- kept up to date by the reference saga). Nullable: existing rows have no copy until publication-service confirms or
-- changes the publication.
alter table bm.author_publication add column title varchar(255);
alter table bm.author_publication add column description varchar(255);
alter table bm.author_publication add column release_date date;
alter table bm.author_publication add column type varchar(255);

alter table bm_aud.author_publication_aud add column title varchar(255);
alter table bm_aud.author_publication_aud add column description varchar(255);
alter table bm_aud.author_publication_aud add column release_date date;
alter table bm_aud.author_publication_aud add column type varchar(255);

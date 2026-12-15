-- V3: the ISNI is a plain string like the ISBN (no format check, no normalization): same column size.
alter table bm.publication_author alter column author_isni set data type varchar(255);
alter table bm_aud.publication_author_aud alter column author_isni set data type varchar(255);

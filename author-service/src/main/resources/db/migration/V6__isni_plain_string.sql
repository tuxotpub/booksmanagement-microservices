-- V6: the ISNI is a plain string like the ISBN (no format check, no normalization): same column size.
alter table bm.author alter column isni set data type varchar(255);
alter table bm_aud.author_aud alter column isni set data type varchar(255);

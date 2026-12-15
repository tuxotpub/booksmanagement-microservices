-- V2: an author's login. user_id = the Keycloak user id (sub of its access tokens); null: the author has no login.
alter table bm.author add column user_id varchar(64);
alter table bm.author add constraint uk_author_user_id unique (user_id);

alter table bm_aud.author_aud add column user_id varchar(64);

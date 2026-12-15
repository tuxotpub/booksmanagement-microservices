-- V4: authors no longer have logins (only librarians sign in), so the link to the Keycloak user goes.
alter table bm.author drop constraint uk_author_user_id;
alter table bm.author drop column user_id;

alter table bm_aud.author_aud drop column user_id;

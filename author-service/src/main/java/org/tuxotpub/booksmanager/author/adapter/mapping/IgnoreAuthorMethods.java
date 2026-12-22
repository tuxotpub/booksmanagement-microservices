package org.tuxotpub.booksmanager.author.adapter.mapping;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.mapstruct.Mapping;

/**
 * For MapStruct methods that create an {@link org.tuxotpub.booksmanager.author.domain.Author}:
 * MapStruct builds the record through its canonical constructor, but also takes its one-argument
 * methods returning an {@code Author} for fluent setters (target properties). They are ignored
 * here; a new such method in {@code Author} fails the build ({@code unmappedTargetPolicy=ERROR})
 * until it is added.
 *
 * <p>Shared by the web and the persistence adapter's mappers (support code, not an adapter).
 */
@Retention(RetentionPolicy.CLASS)
@Target(ElementType.METHOD)
@Mapping(target = "withId", ignore = true)
@Mapping(target = "withPendingPublicationIsbns", ignore = true)
@Mapping(target = "removePublication", ignore = true)
@Mapping(target = "refreshPublication", ignore = true)
@Mapping(target = "confirmPublications", ignore = true)
@Mapping(target = "rejectPublications", ignore = true)
@Mapping(target = "requestedOver", ignore = true)
public @interface IgnoreAuthorMethods {}

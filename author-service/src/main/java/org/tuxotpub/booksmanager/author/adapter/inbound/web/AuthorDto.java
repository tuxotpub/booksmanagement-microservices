package org.tuxotpub.booksmanager.author.adapter.inbound.web;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

/**
 * REST representation of an author (request and response body). The author is identified by its {@code isni}
 * (required; on update it names the author to change and cannot be changed itself); the database id is not exposed.
 *
 * @param publications at least one publication
 */
public record AuthorDto(
        @NotBlank @Size(max = AuthorDto.MAX_LENGTH) String isni,
        @NotBlank @Size(max = AuthorDto.MAX_LENGTH) String name,
        @NotBlank @Size(max = AuthorDto.MAX_LENGTH) String surname,
        @NotBlank @Size(max = AuthorDto.MAX_LENGTH) String email,
        @NotEmpty @Valid List<PublicationRefDto> publications) {

    /** Column length of the text fields ({@code varchar(255)}). */
    public static final int MAX_LENGTH = 255;
}

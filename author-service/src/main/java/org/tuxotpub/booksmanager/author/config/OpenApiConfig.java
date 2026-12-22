package org.tuxotpub.booksmanager.author.config;

import static org.springframework.http.MediaType.APPLICATION_PROBLEM_JSON_VALUE;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.media.ArraySchema;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import java.util.Arrays;
import org.springdoc.core.customizers.GlobalOperationCustomizer;
import org.springdoc.core.models.GroupedOpenApi;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.info.BuildProperties;
import org.springframework.boot.security.oauth2.server.resource.autoconfigure.OAuth2ResourceServerProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.method.HandlerMethod;
import org.tuxotpub.booksmanager.author.adapter.inbound.web.AuthorAdminApi;
import org.tuxotpub.booksmanager.author.adapter.inbound.web.AuthorCatalogApi;
import org.tuxotpub.booksmanager.common.security.ApiSecurity;

/**
 * OpenAPI description of the REST API, in two groups (Swagger UI at {@code /swagger-ui.html} offers
 * both).
 *
 * <ul>
 *   <li>{@code catalog} ({@link AuthorCatalogApi#PATH}, {@code /v3/api-docs/catalog}): public, like
 *       the API itself;
 *   <li>{@code admin} ({@link AuthorAdminApi#PATH}, {@code /v3/api-docs/admin}): librarians only,
 *       like the API itself (see {@link SecurityConfig}; Swagger UI does not send its token when
 *       loading a description, so it shows this group only as a 401). The ungrouped {@code
 *       /v3/api-docs} (both) is librarians only too.
 *   <li>{@code info.version} is the build's version ({@code build-info.properties}, "dev" when run
 *       without it, e.g. from the IDE).
 *   <li>Security: Keycloak access token as HTTP bearer JWT ({@link #BEARER_JWT}). The admin group's
 *       operations carry the requirement (see {@link #securedOperations}); the catalog is public,
 *       as in {@link SecurityConfig}. Roles and ownership rules are in the operation descriptions,
 *       not in OpenAPI (which has no notion of them).
 *   <li>Errors: every error is an RFC 9457 problem ({@link #PROBLEM} schema, {@code
 *       application/problem+json}, see the common {@code RestResponseExceptionHandler}); the
 *       generic ones (400/401/403) are added to the matching operations here.
 * </ul>
 */
@Configuration
public class OpenApiConfig {

  public static final String BEARER_JWT = "bearer-jwt";
  public static final String PROBLEM = "Problem";
  private static final String FIELD_ERROR = "FieldError";

  /** The general part of the OpenAPI description. */
  @Bean
  public OpenAPI api(
      OAuth2ResourceServerProperties resourceServer,
      ObjectProvider<BuildProperties> buildProperties) {
    String issuerUri = resourceServer.getJwt().getIssuerUri();
    BuildProperties build = buildProperties.getIfAvailable();
    return new OpenAPI()
        .info(
            new Info()
                .title("Books-manager - Author service")
                .description(
                    "Authors of the Tuxotpub books-manager and their publication references.")
                .version(build != null && build.getVersion() != null ? build.getVersion() : "dev")
                .contact(
                    new Contact()
                        .name("Osman Tartoussi")
                        .url("https://tuxotpub.org")
                        .email("tuxotpub@tuxotpub.com"))
                .license(new License().name("Apache License 2.0").identifier("Apache-2.0")))
        .components(
            new Components()
                .addSecuritySchemes(
                    BEARER_JWT,
                    new SecurityScheme()
                        .type(SecurityScheme.Type.HTTP)
                        .scheme("bearer")
                        .bearerFormat("JWT")
                        .description(
                            "Keycloak access token of realm `booksmanagement` (issuer `"
                                + issuerUri
                                + "`)."))
                .addSchemas(PROBLEM, problemSchema())
                .addSchemas(FIELD_ERROR, fieldErrorSchema()));
  }

  /** The group of the public catalog API. */
  @Bean
  public GroupedOpenApi catalogApi() {
    return GroupedOpenApi.builder()
        .group(ApiSecurity.CATALOG_API_GROUP)
        .displayName("Catalog (public)")
        .pathsToMatch(AuthorCatalogApi.PATH, AuthorCatalogApi.PATH + "/**")
        .build();
  }

  /** The group of the librarians' administration API. */
  @Bean
  public GroupedOpenApi adminApi() {
    return GroupedOpenApi.builder()
        .group(ApiSecurity.ADMIN_API_GROUP)
        .displayName("Administration (librarians)")
        .pathsToMatch(AuthorAdminApi.PATH, AuthorAdminApi.PATH + "/**")
        .build();
  }

  /**
   * Adds the bearer requirement and the 401/403 problems to the operations of the administration
   * API ({@link AuthorAdminApi#PATH}, the librarians' {@code AuthorAdminController}), and the 400
   * problem to operations with a request body. Global: applied to every group.
   */
  @Bean
  public GlobalOperationCustomizer securedOperations() {
    return (operation, handlerMethod) -> {
      if (isAdmin(handlerMethod)) {
        if (operation.getSecurity() == null || operation.getSecurity().isEmpty()) {
          operation.addSecurityItem(new SecurityRequirement().addList(BEARER_JWT));
        }
        operation
            .getResponses()
            .addApiResponse("401", problem("No or invalid access token"))
            .addApiResponse("403", problem("Not allowed for this user"));
      }
      if (Arrays.stream(handlerMethod.getMethodParameters())
          .anyMatch(it -> it.hasParameterAnnotation(RequestBody.class))) {
        operation
            .getResponses()
            .addApiResponse("400", problem("Invalid request (`errors` lists invalid fields)"));
      }
      return operation;
    };
  }

  private static boolean isAdmin(HandlerMethod handlerMethod) {
    RequestMapping mapping =
        AnnotatedElementUtils.findMergedAnnotation(
            handlerMethod.getBeanType(), RequestMapping.class);
    return mapping != null && Arrays.asList(mapping.path()).contains(AuthorAdminApi.PATH);
  }

  private static ApiResponse problem(String description) {
    return new ApiResponse()
        .description(description)
        .content(
            new Content()
                .addMediaType(
                    APPLICATION_PROBLEM_JSON_VALUE, new MediaType().schema(ref(PROBLEM))));
  }

  private static Schema<?> problemSchema() {
    return new ObjectSchema()
        .description("RFC 9457 problem details")
        .addProperty("type", new StringSchema().format("uri").example("about:blank"))
        .addProperty("title", new StringSchema().example("Not Found"))
        .addProperty("status", new IntegerSchema().example(404))
        .addProperty(
            "detail",
            new StringSchema()
                .description("Client-safe explanation")
                .example("Author with ISNI 0000000121000016 not found"))
        .addProperty(
            "instance", new StringSchema().format("uri").example("/api/authors/0000000121000016"))
        .addProperty(
            "correlationId",
            new StringSchema().description("Same as the X-Request-Id response header"))
        .addProperty(
            "errors",
            new ArraySchema().items(ref(FIELD_ERROR)).description("Bean validation errors only"));
  }

  private static Schema<?> fieldErrorSchema() {
    return new ObjectSchema()
        .addProperty("field", new StringSchema().example("email"))
        .addProperty("message", new StringSchema().example("must be a well-formed email address"));
  }

  private static Schema<?> ref(String name) {
    return new Schema<>().$ref("#/components/schemas/" + name);
  }
}

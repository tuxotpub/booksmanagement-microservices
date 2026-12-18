package org.tuxotpub.booksmanager.publication.config

import io.swagger.v3.oas.models.Components
import io.swagger.v3.oas.models.OpenAPI
import io.swagger.v3.oas.models.info.Contact
import io.swagger.v3.oas.models.info.Info
import io.swagger.v3.oas.models.info.License
import io.swagger.v3.oas.models.media.ArraySchema
import io.swagger.v3.oas.models.media.Content
import io.swagger.v3.oas.models.media.IntegerSchema
import io.swagger.v3.oas.models.media.MediaType
import io.swagger.v3.oas.models.media.ObjectSchema
import io.swagger.v3.oas.models.media.Schema
import io.swagger.v3.oas.models.media.StringSchema
import io.swagger.v3.oas.models.responses.ApiResponse
import io.swagger.v3.oas.models.security.SecurityRequirement
import io.swagger.v3.oas.models.security.SecurityScheme
import org.springdoc.core.customizers.GlobalOperationCustomizer
import org.springdoc.core.models.GroupedOpenApi
import org.springframework.beans.factory.ObjectProvider
import org.springframework.boot.info.BuildProperties
import org.springframework.boot.security.oauth2.server.resource.autoconfigure.OAuth2ResourceServerProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.annotation.AnnotatedElementUtils
import org.springframework.http.MediaType.APPLICATION_PROBLEM_JSON_VALUE
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.method.HandlerMethod
import org.tuxotpub.booksmanager.common.security.ApiSecurity
import org.tuxotpub.booksmanager.publication.adapter.inbound.web.PublicationAdminApi
import org.tuxotpub.booksmanager.publication.adapter.inbound.web.PublicationCatalogApi

/**
 * OpenAPI description of the REST API, in two groups (Swagger UI at `/swagger-ui.html` offers both):
 * - `catalog` ([PublicationCatalogApi.PATH], `/v3/api-docs/catalog`): public, like the API itself;
 * - `admin` ([PublicationAdminApi.PATH], `/v3/api-docs/admin`): librarians only, like the API itself (see [SecurityConfig]; Swagger
 *   UI does not send its token when loading a description, so it shows this group only as a 401). The ungrouped `/v3/api-docs` (both) is librarians only too.
 * - `info.version` is the build's version (`build-info.properties`, "dev" when run without it, e.g. from the IDE).
 * - Security: Keycloak access token as HTTP bearer JWT ([BEARER_JWT]). The admin group's operations carry the
 *   requirement (see [securedOperations]); the catalog is public, as in [SecurityConfig]. Roles and ownership rules are
 *   in the operation descriptions, not in OpenAPI (which has no notion of them).
 * - Errors: every error is an RFC 9457 problem ([PROBLEM] schema, `application/problem+json`, see the common
 *   `RestResponseExceptionHandler`); the generic ones (400/401/403) are added to the matching operations here.
 */
@Configuration
class OpenApiConfig {

    companion object {
        const val BEARER_JWT = "bearer-jwt"
        const val PROBLEM = "Problem"
        private const val FIELD_ERROR = "FieldError"
    }

    @Bean
    fun api(
        resourceServer: OAuth2ResourceServerProperties,
        buildProperties: ObjectProvider<BuildProperties>
    ): OpenAPI = OpenAPI()
        .info(
            Info()
                .title("Books-manager - Publication service")
                .description(
                    "Books and magazines of the Tuxotpub books-manager and their author references."
                )
                .version(buildProperties.ifAvailable?.version ?: "dev")
                .contact(
                    Contact().name(
                        "Osman Tartoussi"
                    ).url("https://tuxotpub.org").email("tuxotpub@tuxotpub.com")
                )
                .license(License().name("Apache License 2.0").identifier("Apache-2.0"))
        )
        .components(
            Components()
                .addSecuritySchemes(
                    BEARER_JWT,
                    SecurityScheme()
                        .type(SecurityScheme.Type.HTTP)
                        .scheme("bearer")
                        .bearerFormat("JWT")
                        .description(
                            "Keycloak access token of realm `booksmanagement` (issuer `${resourceServer.jwt.issuerUri}`)."
                        )
                )
                .addSchemas(PROBLEM, problemSchema())
                .addSchemas(FIELD_ERROR, fieldErrorSchema())
        )

    @Bean
    fun catalogApi(): GroupedOpenApi = GroupedOpenApi.builder()
        .group(ApiSecurity.CATALOG_API_GROUP)
        .displayName("Catalog (public)")
        .pathsToMatch(PublicationCatalogApi.PATH, "${PublicationCatalogApi.PATH}/**")
        .build()

    @Bean
    fun adminApi(): GroupedOpenApi = GroupedOpenApi.builder()
        .group(ApiSecurity.ADMIN_API_GROUP)
        .displayName("Administration (librarians)")
        .pathsToMatch(PublicationAdminApi.PATH, "${PublicationAdminApi.PATH}/**")
        .build()

    /**
     * Adds the bearer requirement and the 401/403 problems to the operations of the administration API
     * ([PublicationAdminApi.PATH], the librarians' `PublicationAdminController`), and the 400 problem to operations with a request body.
     * Global: applied to every group.
     */
    @Bean
    fun securedOperations(): GlobalOperationCustomizer = GlobalOperationCustomizer {
            operation,
            handlerMethod
        ->
        if (handlerMethod.isAdmin()) {
            if (operation.security.isNullOrEmpty()) {
                operation.addSecurityItem(
                    SecurityRequirement().addList(BEARER_JWT)
                )
            }
            operation.responses
                .addApiResponse("401", problem("No or invalid access token"))
                .addApiResponse("403", problem("Not allowed for this user"))
        }
        if (handlerMethod.methodParameters.any {
                it.hasParameterAnnotation(RequestBody::class.java)
            }
        ) {
            operation.responses.addApiResponse(
                "400",
                problem("Invalid request (`errors` lists invalid fields)")
            )
        }
        operation
    }

    private fun HandlerMethod.isAdmin(): Boolean = AnnotatedElementUtils.findMergedAnnotation(
        beanType,
        RequestMapping::class.java
    )?.path.orEmpty()
        .any { it == PublicationAdminApi.PATH }

    private fun problem(description: String) = ApiResponse()
        .description(description)
        .content(
            Content().addMediaType(APPLICATION_PROBLEM_JSON_VALUE, MediaType().schema(ref(PROBLEM)))
        )

    private fun problemSchema(): Schema<*> = ObjectSchema()
        .description("RFC 9457 problem details")
        .addProperty("type", StringSchema().format("uri").example("about:blank"))
        .addProperty("title", StringSchema().example("Not Found"))
        .addProperty("status", IntegerSchema().example(404))
        .addProperty(
            "detail",
            StringSchema().description(
                "Client-safe explanation"
            ).example("Publication with ISBN 978-3-16-148410-0 not found")
        )
        .addProperty(
            "instance",
            StringSchema().format("uri").example("/api/books/978-3-16-148410-0")
        )
        .addProperty(
            "correlationId",
            StringSchema().description("Same as the X-Request-Id response header")
        )
        .addProperty(
            "errors",
            ArraySchema().items(ref(FIELD_ERROR)).description("Bean validation errors only")
        )

    private fun fieldErrorSchema(): Schema<*> = ObjectSchema()
        .addProperty("field", StringSchema().example("isbn"))
        .addProperty("message", StringSchema().example("must not be blank"))

    private fun ref(name: String): Schema<*> = Schema<Any>().`$ref`("#/components/schemas/$name")
}

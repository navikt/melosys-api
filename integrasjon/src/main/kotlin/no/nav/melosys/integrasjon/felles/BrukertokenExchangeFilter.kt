package no.nav.melosys.integrasjon.felles

import com.nimbusds.oauth2.sdk.GrantType
import no.nav.security.token.support.client.core.ClientProperties
import no.nav.security.token.support.client.core.oauth2.OAuth2AccessTokenService
import no.nav.security.token.support.client.spring.ClientConfigurationProperties
import org.springframework.http.HttpHeaders
import org.springframework.web.reactive.function.client.ClientRequest
import org.springframework.web.reactive.function.client.ClientResponse
import org.springframework.web.reactive.function.client.ExchangeFilterFunction
import org.springframework.web.reactive.function.client.ExchangeFunction
import reactor.core.publisher.Mono

/**
 * Bruker alltid den innloggede brukerens token (on-behalf-of), også under `/admin/`, der
 * [GenericContextExchangeFilter] bytter til systemtoken.
 */
class BrukertokenExchangeFilter(
    clientConfigurationProperties: ClientConfigurationProperties,
    private val oAuth2AccessTokenService: OAuth2AccessTokenService,
    clientName: String,
) : ExchangeFilterFunction {

    private val clientProperties: ClientProperties = clientConfigurationProperties.registration[clientName]
        ?: throw IllegalStateException("Fant ikke OAuth2-config for $clientName")

    init {
        // Med client_credentials ville kallet gått som systembruker uten at noe feilet.
        check(clientProperties.grantType == GrantType.JWT_BEARER) {
            "$clientName må ha grant-type jwt-bearer for å kalle med brukertoken, har ${clientProperties.grantType}"
        }
    }

    override fun filter(request: ClientRequest, next: ExchangeFunction): Mono<ClientResponse> =
        next.exchange(
            ClientRequest.from(request)
                .header(HttpHeaders.AUTHORIZATION, "Bearer ${oAuth2AccessTokenService.getAccessToken(clientProperties).access_token}")
                .build()
        )
}

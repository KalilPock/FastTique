package br.com.fasttique.payment.mercadopago;

import br.com.fasttique.catalog.domain.Organization;
import br.com.fasttique.catalog.repository.OrganizationRepository;
import br.com.fasttique.common.error.DomainErrorCode;
import br.com.fasttique.common.error.DomainException;
import br.com.fasttique.common.tenant.TenantGuard;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.util.UUID;

@RestController
public class MercadoPagoOAuthController {

    private static final Logger log = LoggerFactory.getLogger(MercadoPagoOAuthController.class);

    private final TenantGuard tenantGuard;
    private final OrganizationRepository organizationRepository;
    private final MercadoPagoOAuthStateService stateService;
    private final MercadoPagoOAuthClient oauthClient;
    private final MercadoPagoCredentialService credentialService;
    private final String authorizationUrl;
    private final String clientId;
    private final String redirectUri;
    private final String frontendUrl;

    public MercadoPagoOAuthController(TenantGuard tenantGuard,
                                      OrganizationRepository organizationRepository,
                                      MercadoPagoOAuthStateService stateService,
                                      MercadoPagoOAuthClient oauthClient,
                                      MercadoPagoCredentialService credentialService,
                                      @Value("${app.mercado-pago.oauth-authorization-url:https://auth.mercadopago.com.br/authorization}") String authorizationUrl,
                                      @Value("${app.mercado-pago.client-id:}") String clientId,
                                      @Value("${app.mercado-pago.oauth-redirect-uri:}") String redirectUri,
                                      @Value("${app.frontend-url:http://localhost:4321}") String frontendUrl) {
        this.tenantGuard = tenantGuard;
        this.organizationRepository = organizationRepository;
        this.stateService = stateService;
        this.oauthClient = oauthClient;
        this.credentialService = credentialService;
        this.authorizationUrl = authorizationUrl;
        this.clientId = clientId;
        this.redirectUri = redirectUri;
        this.frontendUrl = frontendUrl.replaceAll("/$", "");
    }

    @GetMapping("/api/v1/organizer/payment/mercadopago/oauth/start")
    public ResponseEntity<StartResponse> start() {
        if (!StringUtils.hasText(clientId) || !StringUtils.hasText(redirectUri)) {
            throw new DomainException(DomainErrorCode.GATEWAY_UNAVAILABLE,
                    "OAuth do Mercado Pago não configurado.");
        }
        UUID organizationId = tenantGuard.requireOrganizationId();
        String authorization = UriComponentsBuilder.fromUriString(authorizationUrl)
                .queryParam("client_id", clientId)
                .queryParam("response_type", "code")
                .queryParam("platform_id", "mp")
                .queryParam("redirect_uri", redirectUri)
                .queryParam("state", stateService.create(organizationId))
                .build()
                .toUriString();
        return ResponseEntity.ok(new StartResponse(authorization));
    }

    @GetMapping("/api/v1/payment/oauth/callback")
    public ResponseEntity<Void> callback(@RequestParam(required = false) String code,
                                         @RequestParam(required = false) String state,
                                         @RequestParam(required = false) String error) {
        if (StringUtils.hasText(error) || !StringUtils.hasText(code)) {
            return redirect("error");
        }
        try {
            UUID organizationId = stateService.validate(state);
            Organization organization = organizationRepository.findById(organizationId)
                    .orElseThrow(() -> new DomainException(DomainErrorCode.EVENT_NOT_FOUND,
                            "Organização não encontrada."));
            MercadoPagoCredentials credentials = oauthClient.exchangeAuthorizationCode(code);
            credentialService.store(organization, credentials);
            return redirect("connected");
        } catch (RuntimeException exception) {
            log.warn("Falha ao concluir OAuth do Mercado Pago: {}", exception.getClass().getSimpleName());
            return redirect("error");
        }
    }

    private ResponseEntity<Void> redirect(String status) {
        URI target = URI.create(frontendUrl + "/painel?mercadopago=" + status);
        return ResponseEntity.status(HttpStatus.FOUND).location(target).build();
    }

    public record StartResponse(String authorizationUrl) {
    }
}

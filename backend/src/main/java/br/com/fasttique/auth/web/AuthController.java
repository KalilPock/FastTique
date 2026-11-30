package br.com.fasttique.auth.web;

import br.com.fasttique.auth.JwtService;
import br.com.fasttique.auth.domain.User;
import br.com.fasttique.auth.repository.UserRepository;
import br.com.fasttique.catalog.domain.Event;
import br.com.fasttique.catalog.repository.EventRepository;
import br.com.fasttique.common.error.DomainErrorCode;
import br.com.fasttique.common.error.DomainException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Organizer/operator authentication (contracts/api-contracts.md §5).
 */
@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final UserRepository userRepository;
    private final EventRepository eventRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    public AuthController(UserRepository userRepository,
                          EventRepository eventRepository,
                          PasswordEncoder passwordEncoder,
                          JwtService jwtService) {
        this.userRepository = userRepository;
        this.eventRepository = eventRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
    }

    @PostMapping("/login")
    public ResponseEntity<LoginResponse> login(@Valid @RequestBody LoginRequest request) {
        User user = userRepository.findByEmailIgnoreCase(request.email())
                .filter(User::isActive)
                .orElseThrow(this::invalidCredentials);

        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw invalidCredentials();
        }

        user.setLastLoginAt(Instant.now());
        userRepository.save(user);

        String token = jwtService.generateToken(user);
        return ResponseEntity.ok(new LoginResponse(token, jwtService.expiresAt(), toView(user)));
    }

    @GetMapping("/me")
    public ResponseEntity<UserView> me(Authentication authentication) {
        UUID userId = currentUserId(authentication);
        User user = userRepository.findById(userId).orElseThrow(this::invalidCredentials);
        return ResponseEntity.ok(toView(user));
    }

    private UUID currentUserId(Authentication authentication) {
        if (authentication instanceof JwtAuthenticationToken jwt) {
            return UUID.fromString(jwt.getToken().getSubject());
        }
        throw invalidCredentials();
    }

    private UserView toView(User user) {
        List<EventView> events = user.getOrganizationId() == null
                ? List.of()
                : eventRepository.findByOrganizationIdOrderByStartsAtAsc(user.getOrganizationId()).stream()
                        .map(this::toEventView)
                        .toList();
        return new UserView(user.getId(), user.getDisplayName(), user.getRole().name(),
                user.getOrganizationId(), events);
    }

    private EventView toEventView(Event event) {
        return new EventView(event.getId(), event.getSlug(), event.getTitle());
    }

    private DomainException invalidCredentials() {
        return new DomainException(DomainErrorCode.UNAUTHENTICATED, "Credenciais inválidas.");
    }

    public record LoginRequest(
            @NotBlank @Email String email,
            @NotBlank String password) {
    }

    public record LoginResponse(
            String accessToken,
            Instant expiresAt,
            UserView user) {
    }

    public record UserView(
            UUID id,
            String displayName,
            String role,
            UUID organizationId,
            List<EventView> events) {
    }

    public record EventView(
            UUID id,
            String slug,
            String title) {
    }
}

package br.com.fasttique.organizer.service;

import br.com.fasttique.catalog.domain.Event;
import br.com.fasttique.common.error.DomainErrorCode;
import br.com.fasttique.common.error.DomainException;
import br.com.fasttique.common.tenant.TenantGuard;
import br.com.fasttique.common.util.Cpf;
import br.com.fasttique.common.util.TokenGenerator;
import br.com.fasttique.notification.TransactionalEmailService;
import br.com.fasttique.ticketing.domain.IssuanceMode;
import br.com.fasttique.ticketing.domain.Ticket;
import br.com.fasttique.ticketing.domain.TicketCategory;
import br.com.fasttique.ticketing.domain.TicketStatus;
import br.com.fasttique.ticketing.repository.TicketRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Courtesy/VIP list management (contracts/api-contracts.md §6.5). Supports a
 * free ticket with its own Magic Link/QR ({@code QR}) or a name-only entry that
 * the door team finds by search ({@code LIST_ONLY}). Every call is limited to 50
 * holders and scoped to the event's tenant.
 */
@Service
public class CourtesyService {

    private static final int MAX_HOLDERS = 50;

    private final TicketRepository ticketRepository;
    private final TransactionalEmailService transactionalEmailService;
    private final TenantGuard tenantGuard;

    public CourtesyService(TicketRepository ticketRepository,
                           TransactionalEmailService transactionalEmailService,
                           TenantGuard tenantGuard) {
        this.ticketRepository = ticketRepository;
        this.transactionalEmailService = transactionalEmailService;
        this.tenantGuard = tenantGuard;
    }

    @Transactional
    public IssueResult issue(UUID eventId, IssueCommand command, UUID issuedBy) {
        Event event = tenantGuard.requireEvent(eventId);

        if (command.holders() == null || command.holders().isEmpty()) {
            throw new DomainException(DomainErrorCode.VALIDATION_ERROR,
                    "Informe ao menos um titular.");
        }
        if (command.holders().size() > MAX_HOLDERS) {
            throw new DomainException(DomainErrorCode.VALIDATION_ERROR,
                    "Máximo de " + MAX_HOLDERS + " titulares por chamada.",
                    java.util.Map.of("maxHolders", MAX_HOLDERS));
        }
        if (command.category() == TicketCategory.MANUAL
                && (command.note() == null || command.note().isBlank())) {
            throw new DomainException(DomainErrorCode.VALIDATION_ERROR,
                    "Emissão MANUAL exige uma observação (note).");
        }

        String note = trimToNull(command.note());
        boolean sendEmail = Boolean.TRUE.equals(command.sendEmail());
        List<Ticket> saved = new ArrayList<>(command.holders().size());

        for (Holder holder : command.holders()) {
            String name = holder.name() == null ? "" : holder.name().trim();
            if (name.length() < 3 || name.length() > 120) {
                throw new DomainException(DomainErrorCode.VALIDATION_ERROR,
                        "Nome do titular deve ter entre 3 e 120 caracteres.");
            }
            String cpf = normalizeCpf(holder.cpf());
            String email = trimToNull(holder.email());
            if (email != null) {
                email = email.toLowerCase();
            }

            Ticket ticket = new Ticket();
            ticket.setOrganizationId(event.getOrganizationId());
            ticket.setEventId(event.getId());
            ticket.setCategory(command.category());
            ticket.setIssuanceMode(command.issuanceMode());
            ticket.setHolderName(name);
            ticket.setHolderCpf(cpf);
            ticket.setHolderEmail(email);
            ticket.setQrToken(TokenGenerator.newUuid());
            ticket.setAccessToken(command.issuanceMode() == IssuanceMode.QR
                    ? TokenGenerator.newToken()
                    : null);
            ticket.setStatus(TicketStatus.VALID);
            ticket.setIssuedBy(issuedBy);
            ticket.setNote(note);
            saved.add(ticketRepository.save(ticket));
        }

        List<Item> items = new ArrayList<>(saved.size());
        for (Ticket ticket : saved) {
            boolean scheduled = sendEmail && ticket.getIssuanceMode() == IssuanceMode.QR
                    && ticket.getHolderEmail() != null;
            if (scheduled) {
                transactionalEmailService.scheduleCourtesyEmail(ticket.getId(), null);
            }
            items.add(new Item(ticket.getId(), ticket.getHolderName(), ticket.getCategory().name(),
                    ticket.getIssuanceMode().name(), ticket.getStatus().name(),
                    magicLink(ticket), scheduled));
        }
        return new IssueResult(items);
    }

    private String normalizeCpf(String raw) {
        String cpf = trimToNull(raw);
        if (cpf == null) {
            return null;
        }
        String digits = Cpf.normalize(cpf);
        if (!Cpf.isValid(digits)) {
            throw new DomainException(DomainErrorCode.INVALID_CPF, "CPF inválido.");
        }
        return digits;
    }

    private String magicLink(Ticket ticket) {
        return ticket.getAccessToken() == null ? null : "/ingresso/" + ticket.getAccessToken();
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    public record IssueCommand(
            TicketCategory category,
            IssuanceMode issuanceMode,
            String note,
            Boolean sendEmail,
            List<Holder> holders) {
    }

    public record Holder(String name, String cpf, String email) {
    }

    public record IssueResult(List<Item> items) {
    }

    public record Item(
            UUID ticketId,
            String holderName,
            String category,
            String issuanceMode,
            String status,
            String magicLink,
            boolean emailSent) {
    }
}

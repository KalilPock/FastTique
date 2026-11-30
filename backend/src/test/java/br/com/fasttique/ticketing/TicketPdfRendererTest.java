package br.com.fasttique.ticketing;

import br.com.fasttique.ticketing.pdf.TicketPdfRenderer;
import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T069: the PDF has one page per ticket and carries event, holder and QR data.
 */
class TicketPdfRendererTest {

    private final TicketPdfRenderer renderer = new TicketPdfRenderer();

    @Test
    void rendersOnePagePerTicketWithEventHolderAndQr() throws Exception {
        TicketPdfRenderer.TicketBook book = new TicketPdfRenderer.TicketBook(
                "Festival Favo Sonoro",
                Instant.parse("2026-12-20T23:00:00Z"),
                "America/Sao_Paulo",
                "Casa de Shows",
                "Rua das Flores, 100",
                "Curitiba",
                "Maria da Silva",
                List.of(
                        new TicketPdfRenderer.TicketPage(1, "PAID", "qr-token-primeiro"),
                        new TicketPdfRenderer.TicketPage(2, "PAID", "qr-token-segundo")));

        byte[] pdf = renderer.render(book);

        assertTrue(pdf.length > 0);
        assertTrue(new String(pdf, 0, 4, StandardCharsets.ISO_8859_1).startsWith("%PDF"));

        PdfReader reader = new PdfReader(pdf);
        assertEquals(2, reader.getNumberOfPages());

        StringBuilder text = new StringBuilder();
        PdfTextExtractor extractor = new PdfTextExtractor(reader);
        for (int page = 1; page <= reader.getNumberOfPages(); page++) {
            text.append(extractor.getTextFromPage(page)).append('\n');
        }
        reader.close();

        String content = text.toString();
        assertTrue(content.contains("Festival Favo Sonoro"));
        assertTrue(content.contains("Maria da Silva"));
        assertTrue(content.contains("qr-token-primeiro"));
        assertTrue(content.contains("qr-token-segundo"));
    }

    @Test
    void listOnlyTicketHasNoQrButStillRendersAPage() throws Exception {
        TicketPdfRenderer.TicketBook book = new TicketPdfRenderer.TicketBook(
                "Evento VIP", Instant.parse("2026-12-20T23:00:00Z"), "America/Sao_Paulo",
                null, null, null, "João", List.of(new TicketPdfRenderer.TicketPage(1, "VIP", null)));

        byte[] pdf = renderer.render(book);
        PdfReader reader = new PdfReader(pdf);

        assertEquals(1, reader.getNumberOfPages());
        String content = new PdfTextExtractor(reader).getTextFromPage(1);
        reader.close();
        assertTrue(content.contains("Entrada por lista"));
    }
}

package br.com.fasttique.ticketing.pdf;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.Image;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.pdf.PdfWriter;
import org.springframework.stereotype.Component;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

/**
 * Renders one A6 ticket per page with a ZXing QR code (Constitution Principle VII:
 * ticket PDF/QR is mandatory in the MVP).
 */
@Component
public class TicketPdfRenderer {

    private static final DateTimeFormatter DATE_FORMAT =
            DateTimeFormatter.ofPattern("dd/MM/yyyy 'às' HH:mm");

    public byte[] render(TicketBook book) {
        Document document = new Document(PageSize.A6, 28, 28, 28, 28);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        PdfWriter.getInstance(document, output);
        document.open();

        for (int i = 0; i < book.tickets().size(); i++) {
            TicketPage ticket = book.tickets().get(i);
            if (i > 0) {
                document.newPage();
            }
            renderPage(document, book, ticket);
        }

        document.close();
        return output.toByteArray();
    }

    private void renderPage(Document document, TicketBook book, TicketPage ticket) {
        Font titleFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 15);
        Font labelFont = FontFactory.getFont(FontFactory.HELVETICA, 8, Font.BOLD);
        Font bodyFont = FontFactory.getFont(FontFactory.HELVETICA, 10);
        Font smallFont = FontFactory.getFont(FontFactory.HELVETICA, 7);

        addParagraph(document, book.eventTitle(), titleFont, Element.ALIGN_LEFT, 2);
        addParagraph(document, formatDate(book.startsAt(), book.timezone()), bodyFont,
                Element.ALIGN_LEFT, 6);

        String venue = joinVenue(book.venueName(), book.venueAddress(), book.city());
        if (!venue.isBlank()) {
            addParagraph(document, venue, smallFont, Element.ALIGN_LEFT, 10);
        }

        addParagraph(document, "PORTADOR", labelFont, Element.ALIGN_LEFT, 2);
        addParagraph(document, book.holderName(), bodyFont, Element.ALIGN_LEFT, 10);

        addParagraph(document, "INGRESSO", labelFont, Element.ALIGN_LEFT, 2);
        String type = ticket.category() + " • Nº " + ticket.index();
        addParagraph(document, type, bodyFont, Element.ALIGN_LEFT, 10);

        if (ticket.qrToken() != null && !ticket.qrToken().isBlank()) {
            try {
                Image qr = Image.getInstance(qrPng(ticket.qrToken()));
                qr.scaleToFit(150, 150);
                qr.setAlignment(Element.ALIGN_CENTER);
                document.add(qr);
            } catch (Exception exception) {
                addParagraph(document, "QR indisponível", smallFont, Element.ALIGN_CENTER, 4);
            }
            addParagraph(document, ticket.qrToken(), smallFont, Element.ALIGN_CENTER, 6);
        } else {
            addParagraph(document, "Entrada por lista — sem QR", bodyFont,
                    Element.ALIGN_CENTER, 12);
        }

        addParagraph(document, "Apresente este ingresso na entrada. Uso pessoal e intransferível.",
                smallFont, Element.ALIGN_CENTER, 0);
    }

    private void addParagraph(Document document, String text, Font font, int alignment,
                              float spacingAfter) {
        Paragraph paragraph = new Paragraph(text == null ? "" : text, font);
        paragraph.setAlignment(alignment);
        paragraph.setSpacingAfter(spacingAfter);
        document.add(paragraph);
    }

    private byte[] qrPng(String content) throws Exception {
        QRCodeWriter writer = new QRCodeWriter();
        BitMatrix matrix = writer.encode(content, BarcodeFormat.QR_CODE, 300, 300,
                Map.of(EncodeHintType.MARGIN, 1));
        BufferedImage image = MatrixToImageWriter.toBufferedImage(matrix);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        javax.imageio.ImageIO.write(image, "png", bytes);
        return bytes.toByteArray();
    }

    private String formatDate(Instant startsAt, String timezone) {
        if (startsAt == null) {
            return "";
        }
        ZoneId zone;
        try {
            zone = timezone == null || timezone.isBlank() ? ZoneId.of("America/Sao_Paulo")
                    : ZoneId.of(timezone);
        } catch (Exception exception) {
            zone = ZoneId.of("America/Sao_Paulo");
        }
        return DATE_FORMAT.withZone(zone).format(startsAt);
    }

    private String joinVenue(String name, String address, String city) {
        StringBuilder builder = new StringBuilder();
        append(builder, name);
        append(builder, address);
        append(builder, city);
        return builder.toString();
    }

    private void append(StringBuilder builder, String value) {
        if (value != null && !value.isBlank()) {
            if (!builder.isEmpty()) {
                builder.append(" • ");
            }
            builder.append(value);
        }
    }

    public record TicketBook(
            String eventTitle,
            Instant startsAt,
            String timezone,
            String venueName,
            String venueAddress,
            String city,
            String holderName,
            List<TicketPage> tickets) {
    }

    public record TicketPage(int index, String category, String qrToken) {
    }
}

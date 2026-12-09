package com.group7.minihouse.shared.export;

import com.lowagie.text.Chunk;
import com.lowagie.text.Document;
import com.lowagie.text.DocumentException;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.HeaderFooter;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.Rectangle;
import com.lowagie.text.pdf.BaseFont;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/** Dựng PDF khổ A4 từ {@link PaperDocument}: Quốc hiệu, tiêu đề, các Điều, khối chữ ký hai bên. */
public class PaperPdfWriter {

    private static final String FONT = "/fonts/NotoSans-Regular.ttf";
    private static final String FONT_BOLD = "/fonts/NotoSans-Bold.ttf";

    public byte[] write(PaperDocument document) {
        BaseFont base = loadFont(FONT);
        BaseFont boldBase = loadFont(FONT_BOLD);
        Font body = new Font(base, 10.5f);
        Font bold = new Font(boldBase, 10.5f);
        Font heading = new Font(boldBase, 11f);
        Font title = new Font(boldBase, 14.5f);
        Font italic = new Font(base, 10f, Font.ITALIC);

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document doc = new Document(PageSize.A4, 60, 60, 50, 56);
        PdfWriter.getInstance(doc, out);
        HeaderFooter footer = new HeaderFooter(new Phrase("Trang ", new Font(base, 9)), true);
        footer.setAlignment(Element.ALIGN_CENTER);
        footer.setBorder(Rectangle.NO_BORDER);
        doc.setFooter(footer);
        doc.open();
        try {
            for (PaperDocument.Block b : document.blocks()) {
                switch (b.kind()) {
                    case NATIONAL_HEADER -> {
                        doc.add(centered("CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM", bold, 0, 2));
                        Paragraph motto = new Paragraph();
                        motto.setAlignment(Element.ALIGN_CENTER);
                        Chunk c = new Chunk("Độc lập – Tự do – Hạnh phúc", bold);
                        c.setUnderline(0.6f, -2.5f);
                        motto.add(c);
                        doc.add(motto);
                    }
                    case TITLE -> doc.add(centered(b.text(), title, 20, 2));
                    case SUBTITLE -> doc.add(centered(b.text(), body, 0, 8));
                    case HEADING -> doc.add(block(new Phrase(b.text(), heading), 12, 3, 0));
                    case PARTY -> doc.add(block(new Phrase(b.text(), bold), 8, 2, 0));
                    case CLAUSE -> {
                        Phrase p = new Phrase();
                        p.add(new Chunk(b.lead() + " ", bold));
                        p.add(new Chunk(b.text(), body));
                        doc.add(block(p, 0, 3, 0));
                    }
                    case TEXT -> doc.add(block(new Phrase(b.text(), body), 0, 3, 0));
                    case BULLET -> doc.add(block(new Phrase("- " + b.text(), body), 0, 2, 14));
                    case NOTE -> doc.add(block(new Phrase(b.text(), italic), 2, 3, 0));
                    case SIGNATURES -> doc.add(signatures(b, bold, italic, body));
                }
            }
        } catch (DocumentException e) {
            throw new IllegalStateException("Không dựng được PDF", e);
        } finally {
            doc.close();
        }
        return out.toByteArray();
    }

    private static Paragraph centered(String text, Font font, float before, float after) {
        Paragraph p = new Paragraph(text, font);
        p.setAlignment(Element.ALIGN_CENTER);
        p.setSpacingBefore(before);
        p.setSpacingAfter(after);
        return p;
    }

    private static Paragraph block(Phrase phrase, float before, float after, float indent) {
        Paragraph p = new Paragraph(phrase);
        p.setAlignment(Element.ALIGN_JUSTIFIED);
        p.setLeading(0, 1.26f);
        p.setSpacingBefore(before);
        p.setSpacingAfter(after);
        p.setIndentationLeft(indent);
        return p;
    }

    private static PdfPTable signatures(PaperDocument.Block b, Font bold, Font italic, Font body) {
        PdfPTable table = new PdfPTable(2);
        table.setWidthPercentage(100);
        table.setSpacingBefore(18);
        table.setKeepTogether(true);
        table.addCell(cell(b.lead(), bold, 0));
        table.addCell(cell(b.leadRight(), bold, 0));
        table.addCell(cell("(Ký, ghi rõ họ tên)", italic, 0));
        table.addCell(cell("(Ký, ghi rõ họ tên)", italic, 0));
        table.addCell(cell(" ", body, 52));
        table.addCell(cell(" ", body, 52));
        table.addCell(cell(b.text() == null ? "" : b.text(), bold, 0));
        table.addCell(cell(b.textRight() == null ? "" : b.textRight(), bold, 0));
        return table;
    }

    private static PdfPCell cell(String text, Font font, float minHeight) {
        PdfPCell c = new PdfPCell(new Phrase(text, font));
        c.setBorder(Rectangle.NO_BORDER);
        c.setHorizontalAlignment(Element.ALIGN_CENTER);
        c.setMinimumHeight(minHeight);
        return c;
    }

    private static BaseFont loadFont(String path) {
        try (InputStream in = PaperPdfWriter.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalStateException("Không tìm thấy phông chữ PDF " + path);
            }
            return BaseFont.createFont(path, BaseFont.IDENTITY_H, BaseFont.EMBEDDED, true, in.readAllBytes(), null);
        } catch (IOException | DocumentException e) {
            throw new IllegalStateException("Không thể nạp phông chữ PDF " + path, e);
        }
    }
}
